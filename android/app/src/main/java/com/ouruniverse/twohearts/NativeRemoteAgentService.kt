package com.ouruniverse.twohearts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Activity
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Base64
import java.io.ByteArrayOutputStream
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.ComponentCallbacks
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * User-started foreground agent that can keep a verified native P2P session alive
 * while the Phone Link screen is not visible.
 *
 * The service never opens an unauthenticated listener. Every connection is rebuilt
 * through the active-pair check, pairing transcript, encrypted DataChannel and
 * authenticated signaling APIs.
 */
class NativeRemoteAgentService : Service() {
    interface ScreenFrameListener {
        fun onFrame(width: Int, height: Int, jpeg: ByteArray)
    }

    interface RemoteControlPermissionListener {
        fun onPermissionChanged(allowed: Boolean)
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var coordinator: NativeRemoteConnectionCoordinator? = null
    @Volatile private var fileTransfer: NativeRemoteFileTransferProtocol? = null
    @Volatile private var connectJob: Job? = null
    @Volatile private var reconnectJob: Job? = null
    @Volatile private var reconnectAttempts: Int = 0
    @Volatile private var mediaProjection: MediaProjection? = null
    @Volatile private var virtualDisplay: VirtualDisplay? = null
    @Volatile private var imageReader: ImageReader? = null
    @Volatile private var captureThread: HandlerThread? = null
    @Volatile private var lastScreenFrameAt = 0L
    @Volatile private var screenFrameSequence = 0L
    @Volatile private var lastControlActionAt = 0L
    @Volatile private var captureWidth = 0
    @Volatile private var captureHeight = 0
    @Volatile private var captureDensity = 0

    private val captureConfigurationCallbacks = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            val handler = captureThread?.let { Handler(it.looper) } ?: return
            handler.post { resizeScreenCaptureForCurrentConfiguration() }
        }

        override fun onLowMemory() = Unit
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        createNotificationChannel()
        registerComponentCallbacks(captureConfigurationCallbacks)
        // Keep owner-approved control consent synchronized even while the UI is
        // backgrounded. If Android disables Accessibility or screen sharing ends,
        // revoke the session permission and notify the peer immediately.
        serviceScope.launch {
            while (true) {
                delay(CONSENT_MONITOR_INTERVAL_MS)
                if (remoteControlAllowed &&
                    (!isScreenSharing || !NativeRemoteControlAccessibilityService.isAvailable())
                ) {
                    setRemoteControlAllowed(false)
                }
            }
        }
    }

    private fun startForegroundAgent(status: String) {
        val notification = buildNotification(status)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Do not implicitly activate every type declared in the manifest.
            // MediaProjection is added only after the user accepts screen-share consent.
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_SCREEN -> {
                val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
                val data = if (Build.VERSION.SDK_INT >= 33) {
                    intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent?.getParcelableExtra(EXTRA_RESULT_DATA) as? Intent
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceCompat.startForeground(
                        this, NOTIFICATION_ID, buildNotification("Memulai berbagi layar…"),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                    )
                } else {
                    startForeground(NOTIFICATION_ID, buildNotification("Memulai berbagi layar…"))
                }
                startScreenCaptureInternal(resultCode, data)
                return START_STICKY
            }
            ACTION_STOP_SCREEN -> {
                stopScreenCaptureInternal()
                updateNotification("Berbagi layar dihentikan", updateConnectionStatus = false)
                return START_STICKY
            }
            ACTION_STOP -> {
                reconnectJob?.cancel()
                reconnectJob = null
                stopScreenCaptureInternal()
                // Stopping the foreground agent is not the same as forgetting a trusted device.
                // Keep the verified pair so the next explicit agent start can restore it safely.
                disconnectInternal(clearSavedPair = false)
                isRunning = false
                connectionStatus = "Agent nonaktif"
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_DISCONNECT -> {
                reconnectJob?.cancel()
                reconnectJob = null
                reconnectAttempts = 0
                stopScreenCaptureInternal()
                // A temporary disconnect closes only the live session. Pair revocation is
                // a separate, explicit security action handled by the pairing UI.
                disconnectInternal(clearSavedPair = false)
                updateNotification("Agent aktif · tidak ada koneksi remote")
                return START_STICKY
            }
            ACTION_CONNECT -> {
                try {
                    startForegroundAgent("Menyiapkan koneksi aman…")
                    isRunning = true
                    val deviceId = intent.getStringExtra(EXTRA_DEVICE_ID).orEmpty()
                    val pairId = intent.getStringExtra(EXTRA_PAIR_ID).orEmpty()
                    if (deviceId.isBlank() || pairId.isBlank()) {
                        connectionStatus = "Identitas perangkat atau pairing tidak valid"
                        updateNotification(connectionStatus)
                        return START_NOT_STICKY
                    }
                    connectInternal(deviceId, pairId)
                    return START_STICKY
                } catch (error: Exception) {
                    // A platform foreground-service restriction must never crash the app process.
                    connectionStatus = when (error) {
                        is SecurityException -> "Izin layanan perangkat belum tersedia. Periksa izin aplikasi."
                        is IllegalStateException -> "Android belum mengizinkan layanan koneksi berjalan. Buka Deyandary lalu coba lagi."
                        else -> "Layanan koneksi tidak dapat dimulai. Coba lagi dari Deyandary."
                    }
                    isRunning = false
                    stopSelf()
                    return START_NOT_STICKY
                }
            }
            ACTION_START -> {
                startForegroundAgent("Perangkat tepercaya tersimpan · menyiapkan sesi aman baru")
                isRunning = true
                showSavedPairReadyForFreshSession()
                return START_STICKY
            }
            else -> {
                if (connectionStatus == "Agent nonaktif") {
                    connectionStatus = "Agent aktif · tidak ada koneksi remote"
                }
                startForegroundAgent(connectionStatus)
                isRunning = true
                if (intent == null) showSavedPairReadyForFreshSession()
                return START_STICKY
            }
        }
    }


    /**
     * Negotiate a fresh, two-sided transport session for an already trusted pair.
     * The long-term pair remains unchanged; ephemeral keys and proofs are unique
     * to this transport session and are consumed exactly once.
     */
    private suspend fun negotiateFreshTransport(
        deviceId: String,
        pairId: String
    ): Pair<JsonObject, java.security.KeyPair> {
        val negotiationStartedAt = SystemClock.elapsedRealtime()
        fun ensureNegotiationTime() {
            check(SystemClock.elapsedRealtime() - negotiationStartedAt < TRANSPORT_NEGOTIATION_TIMEOUT_MS) {
                "Negosiasi sesi aman melewati batas waktu. Pairing tetap tersimpan; pastikan kedua HP online lalu coba sambungkan lagi."
            }
        }
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        ensureNegotiationTime()
        val savedSessionId = prefs.getString(KEY_TRANSPORT_SESSION_ID, null)
        var session = if (savedSessionId == null) null else {
            try {
                NativeRemotePairingApi.transportStatus(savedSessionId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }?.takeIf {
            it["pair_id"]?.jsonPrimitive?.content == pairId &&
                it["state"]?.jsonPrimitive?.content in listOf("awaiting_keys", "awaiting_proofs")
        }

        ensureNegotiationTime()
        if (session == null) {
            var startError: Exception? = null
            session = try {
                NativeRemotePairingApi.beginTransport(pairId, deviceId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                startError = error
                null
            }
            ensureNegotiationTime()
            if (session == null) {
                val pending = NativeRemotePairingApi.listTransportPending(deviceId)
                ensureNegotiationTime()
                session = pending.firstOrNull { it["pair_id"]?.jsonPrimitive?.content == pairId }
                    ?: throw (startError ?: IllegalStateException("Negosiasi transport belum tersedia."))
            }
        }

        val currentSession = session ?: error("Negosiasi sesi transport tidak tersedia.")
        val sessionId = currentSession["id"]?.jsonPrimitive?.content
            ?: error("ID negosiasi transport kosong.")
        val initiatorDevice = currentSession["initiator_device_id"]?.jsonPrimitive?.content
            ?: error("Identitas pemulai transport tidak tersedia.")
        val targetDevice = currentSession["target_device_id"]?.jsonPrimitive?.content
            ?: error("Identitas tujuan transport tidak tersedia.")
        check(deviceId == initiatorDevice || deviceId == targetDevice) {
            "HP ini bukan bagian dari negosiasi transport."
        }
        if (deviceId == initiatorDevice) {
            check(prefs.edit().putString(KEY_TRANSPORT_SESSION_ID, sessionId).commit()) {
                "ID negosiasi transport tidak dapat disimpan."
            }
        }

        val ownKeyField = if (deviceId == initiatorDevice) "initiator_ephemeral_key" else "target_ephemeral_key"
        var ephemeral = NativeRemoteEphemeralStore.load(this, sessionId)
        val publishedKey = currentSession[ownKeyField]?.takeUnless { it == JsonNull }?.jsonPrimitive?.content
        if (publishedKey != null && ephemeral == null) {
            error("Kunci sementara sesi ini tidak tersedia. Tunggu sesi kedaluwarsa lalu coba lagi.")
        }
        if (publishedKey == null && ephemeral == null) {
            ephemeral = NativeRemoteSessionCrypto.createEphemeralKeyPair()
            NativeRemoteEphemeralStore.save(this, sessionId, ephemeral)
        }
        val localEphemeral = ephemeral ?: error("Kunci sementara lokal tidak tersedia.")
        val encodedLocalPublicKey = NativeRemoteSessionCrypto.encodePublicKey(localEphemeral.public)
        var keyPublishAttempts = 0
        var lastKeyPublishAt = 0L
        var lastKeyPublishError: Exception? = null

        suspend fun publishOwnEphemeralKey() {
            ensureNegotiationTime()
            keyPublishAttempts += 1
            lastKeyPublishAt = SystemClock.elapsedRealtime()
            try {
                NativeRemotePairingApi.publishTransportEphemeral(
                    sessionId, deviceId, encodedLocalPublicKey
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                lastKeyPublishError = error
            }
            ensureNegotiationTime()
        }

        if (publishedKey == null) publishOwnEphemeralKey()

        repeat(150) {
            ensureNegotiationTime()
            val latestSession = NativeRemotePairingApi.transportStatus(sessionId)
            ensureNegotiationTime()
            val state = latestSession["state"]?.jsonPrimitive?.content
            when (state) {
                "expired", "revoked" -> error("Negosiasi sesi aman kedaluwarsa atau dicabut.")
                "awaiting_keys" -> {
                    // A transient request failure must not strand a trusted pair in
                    // awaiting_keys forever. Retry the exact same persisted public key;
                    // never generate a replacement key for an existing transport.
                    val serverHasOwnKey = latestSession[ownKeyField]?.takeUnless { it == JsonNull }?.jsonPrimitive?.content != null
                    val retryDue = SystemClock.elapsedRealtime() - lastKeyPublishAt >= TRANSPORT_KEY_PUBLISH_RETRY_MS
                    if (!serverHasOwnKey && retryDue && keyPublishAttempts < MAX_TRANSPORT_KEY_PUBLISH_ATTEMPTS) {
                        publishOwnEphemeralKey()
                    }
                    if (!serverHasOwnKey &&
                        keyPublishAttempts >= MAX_TRANSPORT_KEY_PUBLISH_ATTEMPTS &&
                        SystemClock.elapsedRealtime() - lastKeyPublishAt >= TRANSPORT_KEY_PUBLISH_RETRY_MS
                    ) {
                        throw (lastKeyPublishError
                            ?: IllegalStateException("Server belum menerima kunci sesi dari HP ini."))
                    }
                }
                "active" -> {
                    val ownSignatureField = if (deviceId == initiatorDevice) "initiator_signature" else "target_signature"
                    if (latestSession[ownSignatureField]?.takeUnless { it == JsonNull }?.jsonPrimitive?.content == null) {
                        val transcript = NativeRemotePairingApi.transportCanonicalTranscript(latestSession)
                        val signature = NativeRemoteSessionCrypto.signTranscript(transcript)
                        try {
                            ensureNegotiationTime()
                            NativeRemotePairingApi.proveTransport(sessionId, deviceId, signature)
                            ensureNegotiationTime()
                        } finally {
                            signature.fill(0)
                            transcript.fill(0)
                        }
                    }
                    if (prefs.getString(KEY_TRANSPORT_SESSION_ID, null) == sessionId) {
                        prefs.edit().remove(KEY_TRANSPORT_SESSION_ID).apply()
                    }
                    NativeRemoteEphemeralStore.remove(this, sessionId)
                    return latestSession to localEphemeral
                }
                "awaiting_proofs" -> {
                    val ownSignatureField = if (deviceId == initiatorDevice) "initiator_signature" else "target_signature"
                    if (latestSession[ownSignatureField]?.takeUnless { it == JsonNull }?.jsonPrimitive?.content == null) {
                        val transcript = NativeRemotePairingApi.transportCanonicalTranscript(latestSession)
                        val signature = NativeRemoteSessionCrypto.signTranscript(transcript)
                        try {
                            ensureNegotiationTime()
                            NativeRemotePairingApi.proveTransport(sessionId, deviceId, signature)
                            ensureNegotiationTime()
                        } finally {
                            signature.fill(0)
                            transcript.fill(0)
                        }
                    }
                }
            }
            ensureNegotiationTime()
            delay(minOf(2_000L, (TRANSPORT_NEGOTIATION_TIMEOUT_MS - (SystemClock.elapsedRealtime() - negotiationStartedAt)).coerceAtLeast(1L)))
        }
        error("HP pasangan belum menyelesaikan verifikasi sesi aman. Coba lagi saat kedua HP online.")
    }

    private fun connectInternal(deviceId: String, pairId: String) {
        if (deviceId.isBlank() || pairId.isBlank()) {
            updateNotification("Identitas perangkat atau pairing tidak valid")
            return
        }
        connectJob?.cancel()
        connectJob = serviceScope.launch {
            try {
                fileTransfer?.close()
                fileTransfer = null
                activeFileTransfer = null
                coordinator?.close()
                coordinator = null
                val pair = NativeRemotePairingApi.listActivePairs(deviceId)
                    .firstOrNull { it["id"]?.jsonPrimitive?.content == pairId }
                    ?: error("Pairing tidak aktif atau sudah dicabut.")
                saveConnection(deviceId, pairId)
                updateNotification("Membuat sesi transport aman baru untuk perangkat tepercaya…")
                val (transportSession, ephemeral) = negotiateFreshTransport(deviceId, pairId)
                val transportSessionId = transportSession["id"]?.jsonPrimitive?.content
                    ?: error("ID sesi transport baru tidak tersedia.")
                NativeRemoteEphemeralStore.remove(this@NativeRemoteAgentService, transportSessionId)
                val pairForTransport = JsonObject(pair.toMutableMap().apply {
                    put("session_id", JsonPrimitive(transportSessionId))
                })
                updateNotification("Kedua identitas terverifikasi · menyiapkan WebRTC…")
                var coordinatorRef: NativeRemoteConnectionCoordinator? = null
                val transferBridge = NativeRemoteFileTransferProtocol(
                    context = this@NativeRemoteAgentService,
                    sendFrame = { frame -> coordinatorRef?.send(frame) == true },
                    listener = object : NativeRemoteFileTransferProtocol.Listener {
                        override fun onDirectory(path: String, entries: List<NativeRemoteFileAccess.Entry>) {
                            fileTransferUiListener?.onDirectory(path, entries)
                        }

                        override fun onTransferStatus(transferId: String, status: String) {
                            fileTransferUiListener?.onTransferStatus(transferId, status)
                        }

                        override fun onError(message: String) {
                            fileTransferUiListener?.onError(message)
                        }
                    }
                )
                val next = NativeRemoteConnectionCoordinator(
                    context = this@NativeRemoteAgentService,
                    deviceId = deviceId,
                    pair = pairForTransport,
                    transportSession = transportSession,
                    localEphemeralKeyPair = ephemeral,
                    listener = object : NativeRemoteConnectionCoordinator.Listener {
                        override fun onConnectionState(state: org.webrtc.PeerConnection.IceConnectionState) {
                            val text = when (state) {
                                org.webrtc.PeerConnection.IceConnectionState.CONNECTED,
                                org.webrtc.PeerConnection.IceConnectionState.COMPLETED ->
                                    "Koneksi P2P aktif · kanal terenkripsi"
                                org.webrtc.PeerConnection.IceConnectionState.CHECKING ->
                                    "Mencari jalur P2P / relay…"
                                org.webrtc.PeerConnection.IceConnectionState.DISCONNECTED ->
                                    "Koneksi terputus sementara"
                                org.webrtc.PeerConnection.IceConnectionState.FAILED ->
                                    "Koneksi gagal · coba sambungkan ulang"
                                org.webrtc.PeerConnection.IceConnectionState.CLOSED ->
                                    "Koneksi ditutup"
                                else -> "Menyiapkan jalur jaringan…"
                            }
                            updateNotification(text)
                            when (state) {
                                org.webrtc.PeerConnection.IceConnectionState.CONNECTED,
                                org.webrtc.PeerConnection.IceConnectionState.COMPLETED -> {
                                    reconnectJob?.cancel()
                                    reconnectJob = null
                                    reconnectAttempts = 0
                                }
                                org.webrtc.PeerConnection.IceConnectionState.DISCONNECTED ->
                                    scheduleTrustedReconnect(deviceId, pairId, DISCONNECTED_GRACE_PERIOD_MS)
                                else -> Unit
                            }
                        }

                        override fun onMessage(plaintext: ByteArray) {
                            routeIncomingPayload(plaintext, transferBridge)
                        }

                        override fun onFailure(message: String) {
                            stopScreenCaptureInternal()
                            transferBridge.close()
                            if (activeCoordinator === coordinatorRef) activeCoordinator = null
                            if (fileTransfer === transferBridge) fileTransfer = null
                            if (activeFileTransfer === transferBridge) activeFileTransfer = null
                            updateNotification("Remote Access gagal: ${message.take(100)}")
                            scheduleTrustedReconnect(deviceId, pairId)
                        }
                    }
                )
                coordinatorRef = next
                activeCoordinator = next
                fileTransfer = transferBridge
                activeFileTransfer = transferBridge
                coordinator = next
                updateNotification("Menghubungkan ke perangkat pasangan…")
                next.start()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // A temporary network/ICE/relay failure must not erase the trusted
                // device relationship. Only clear the saved target after the server
                // confirms that this exact pair is no longer authorized.
                disconnectInternal(clearSavedPair = false)
                val authorization = try {
                    NativeRemotePairingApi.listActivePairs(deviceId).any { active ->
                        active["id"]?.jsonPrimitive?.content == pairId
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                if (authorization == false) {
                    getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                        .remove(KEY_DEVICE_ID)
                        .remove(KEY_PAIR_ID)
                        .apply()
                }
                // Expose only the exception class: never tokens, keys, response
                // bodies, or server internals in a user-visible notification.
                val failureType = error.javaClass.simpleName.take(32).ifBlank { "Error" }
                updateNotification(
                    if (authorization == false) {
                        "Akses perangkat sudah dicabut. Hubungkan ulang hanya jika pemilik menyetujuinya."
                    } else {
                        "Negosiasi gagal ($failureType). Pairing tetap tepercaya; mencoba ulang."
                    }
                )
                // Handshake, signaling, or temporary network failures can happen
                // before ICE callbacks exist. Continue the same bounded retry path
                // only when the server has not confirmed that trust was revoked.
                if (authorization != false) {
                    scheduleTrustedReconnect(deviceId, pairId)
                }
            }
        }
    }

    /**
     * Retry an already trusted pair only. Each attempt negotiates fresh ephemeral
     * keys and a fresh server-approved transport session; no old channel key or
     * sequence state is reused. Attempts are bounded to protect battery and data.
     */
    private fun scheduleTrustedReconnect(
        deviceId: String,
        pairId: String,
        gracePeriodMs: Long = 0L
    ) {
        if (!isRunning || reconnectJob?.isActive == true) return
        reconnectAttempts = (reconnectAttempts + 1).coerceAtMost(Int.MAX_VALUE)
        val attempt = reconnectAttempts
        // Keep retrying a still-trusted pair while the foreground agent is active.
        // Backoff is capped to avoid a hot loop and excessive battery/data use.
        val exponent = (attempt - 1).coerceAtMost(6)
        val backoffMs = (RECONNECT_BASE_DELAY_MS * (1L shl exponent)).coerceAtMost(RECONNECT_MAX_DELAY_MS)
        reconnectJob = serviceScope.launch {
            delay(gracePeriodMs + backoffMs)
            if (!isRunning) return@launch
            val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (prefs.getString(KEY_DEVICE_ID, null) != deviceId ||
                prefs.getString(KEY_PAIR_ID, null) != pairId
            ) return@launch

            val stillTrusted = try {
                NativeRemotePairingApi.listActivePairs(deviceId).any { active ->
                    active["id"]?.jsonPrimitive?.content == pairId
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (stillTrusted == false) {
                prefs.edit().remove(KEY_DEVICE_ID).remove(KEY_PAIR_ID).apply()
                reconnectAttempts = 0
                updateNotification("Akses perangkat sudah dicabut. Pairing ulang memerlukan persetujuan pemilik.")
                return@launch
            }
            if (stillTrusted == null) {
                updateNotification("Jaringan belum tersedia · mencoba kembali otomatis.")
                reconnectJob = null
                scheduleTrustedReconnect(deviceId, pairId)
                return@launch
            }
            updateNotification("Mencoba sesi aman baru (percobaan $attempt)…")
            // Release this delay job before starting the asynchronous handshake,
            // so a handshake failure can enqueue the next attempt.
            reconnectJob = null
            connectInternal(deviceId, pairId)
        }
    }

    /**
     * A saved trusted pair is durable identity state, not a reusable transport session.
     * Reusing its old pairing transcript would reset the secure-channel sequence space
     * after process death. Until the fresh transport-session handshake is available,
     * keep the trust record but do not silently rebuild a channel from stale keys.
     */
    private fun showSavedPairReadyForFreshSession() {
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val deviceId = prefs.getString(KEY_DEVICE_ID, null)
        val pairId = prefs.getString(KEY_PAIR_ID, null)
        if (!deviceId.isNullOrBlank() && !pairId.isNullOrBlank()) {
            updateNotification("Perangkat tepercaya ditemukan · negosiasi sesi aman baru…")
            connectInternal(deviceId, pairId)
        } else {
            updateNotification("Agent aktif · belum ada perangkat tertaut")
        }
    }

    private fun saveConnection(deviceId: String, pairId: String) {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_DEVICE_ID, deviceId)
            .putString(KEY_PAIR_ID, pairId)
            .apply()
    }

    private fun disconnectInternal(clearSavedPair: Boolean) {
        connectJob?.cancel()
        connectJob = null
        stopScreenCaptureInternal()
        fileTransfer?.close()
        fileTransfer = null
        activeFileTransfer = null
        coordinator?.close()
        coordinator = null
        activeCoordinator = null
        remotePeerControlAllowed = false
        remoteControlPermissionUiListener?.onPermissionChanged(false)
        if (clearSavedPair) {
            getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .remove(KEY_DEVICE_ID)
                .remove(KEY_PAIR_ID)
                .apply()
        }
    }

    private fun startScreenCaptureInternal(resultCode: Int, data: Intent?) {
        if (resultCode != Activity.RESULT_OK || data == null) {
            updateNotification("Izin berbagi layar tidak diberikan", updateConnectionStatus = false)
            return
        }
        if (coordinator == null || !connectionStatus.startsWith("Koneksi P2P aktif")) {
            updateNotification("Sambungkan perangkat pasangan sebelum berbagi layar", updateConnectionStatus = false)
            return
        }
        stopScreenCaptureInternal()
        try {
            val manager = getSystemService(MediaProjectionManager::class.java)
            val projection = manager.getMediaProjection(resultCode, data)
                ?: error("MediaProjection tidak dapat dimulai.")
            mediaProjection = projection

            val thread = HandlerThread("DeyandaryScreenCapture").apply { start() }
            captureThread = thread
            val handler = Handler(thread.looper)
            val metrics = resources.displayMetrics
            val width = metrics.widthPixels.coerceAtLeast(1)
            val height = metrics.heightPixels.coerceAtLeast(1)
            val density = metrics.densityDpi
            val reader = createScreenImageReader(width, height, handler)
            imageReader = reader
            captureWidth = width
            captureHeight = height
            captureDensity = density

            // Android 14+ requires the callback to be registered before creating the virtual display.
            projection.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    if (mediaProjection === projection) {
                        stopScreenCaptureInternal(stopProjection = false)
                        updateNotification("Berbagi layar dihentikan", updateConnectionStatus = false)
                    }
                }
            }, handler)

            virtualDisplay = projection.createVirtualDisplay(
                "Deyandary Remote Screen",
                width,
                height,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler
            ) ?: error("VirtualDisplay tidak dapat dibuat.")
            isScreenSharing = true
            updateNotification("Membagikan layar secara terenkripsi", updateConnectionStatus = false)
        } catch (error: Exception) {
            stopScreenCaptureInternal()
            updateNotification(error.message ?: "Gagal memulai berbagi layar.", updateConnectionStatus = false)
        }
    }

    private fun createScreenImageReader(width: Int, height: Int, handler: Handler): ImageReader {
        return ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2).also { reader ->
            reader.setOnImageAvailableListener({ source ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastScreenFrameAt < SCREEN_FRAME_INTERVAL_MS) {
                    source.acquireLatestImage()?.close()
                    return@setOnImageAvailableListener
                }
                lastScreenFrameAt = now
                val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    encodeAndSendScreenFrame(image)
                } catch (error: Exception) {
                    updateNotification("Berbagi layar terganggu: ${error.message ?: "frame gagal"}", updateConnectionStatus = false)
                } finally {
                    image.close()
                }
            }, handler)
        }
    }

    /** Resize the existing projection surface after rotation; do not create a second projection. */
    private fun resizeScreenCaptureForCurrentConfiguration() {
        val display = virtualDisplay ?: return
        val handlerThread = captureThread ?: return
        if (!isScreenSharing || !handlerThread.isAlive) return
        val metrics = resources.displayMetrics
        val width = metrics.widthPixels.coerceAtLeast(1)
        val height = metrics.heightPixels.coerceAtLeast(1)
        val density = metrics.densityDpi
        if (width == captureWidth && height == captureHeight && density == captureDensity) return

        val handler = Handler(handlerThread.looper)
        val nextReader = runCatching { createScreenImageReader(width, height, handler) }
            .getOrElse {
                updateNotification("Gagal menyesuaikan ukuran berbagi layar", updateConnectionStatus = false)
                return
            }
        val previousReader = imageReader
        try {
            display.resize(width, height, density)
            display.setSurface(nextReader.surface)
            imageReader = nextReader
            captureWidth = width
            captureHeight = height
            captureDensity = density
            previousReader?.setOnImageAvailableListener(null, null)
            previousReader?.close()
        } catch (error: Exception) {
            nextReader.setOnImageAvailableListener(null, null)
            nextReader.close()
            updateNotification("Gagal menyesuaikan ukuran berbagi layar: ${error.message ?: "perubahan orientasi"}", updateConnectionStatus = false)
        }
    }

    private fun encodeAndSendScreenFrame(image: Image) {
        val plane = image.planes.firstOrNull() ?: return
        val pixelStride = plane.pixelStride
        val rowPadding = plane.rowStride - pixelStride * image.width
        val paddedWidth = image.width + rowPadding / pixelStride
        val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
        try {
            padded.copyPixelsFromBuffer(plane.buffer)
            val cropped = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
            try {
                val scale = minOf(
                    1f,
                    MAX_SCREEN_WIDTH.toFloat() / image.width.toFloat(),
                    MAX_SCREEN_HEIGHT.toFloat() / image.height.toFloat()
                )
                val targetWidth = (image.width * scale).toInt().coerceAtLeast(1)
                val targetHeight = (image.height * scale).toInt().coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(cropped, targetWidth, targetHeight, true)
                try {
                    val output = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, SCREEN_JPEG_QUALITY, output)
                    var jpeg = output.toByteArray()
                    var frameWidth = scaled.width
                    var frameHeight = scaled.height
                    if (jpeg.size > MAX_SCREEN_FRAME_BYTES) {
                        val smallerWidth = (scaled.width * 0.72f).toInt().coerceAtLeast(1)
                        val smallerHeight = (scaled.height * 0.72f).toInt().coerceAtLeast(1)
                        val smaller = Bitmap.createScaledBitmap(scaled, smallerWidth, smallerHeight, true)
                        try {
                            val retry = ByteArrayOutputStream()
                            smaller.compress(Bitmap.CompressFormat.JPEG, 35, retry)
                            jpeg.fill(0)
                            jpeg = retry.toByteArray()
                            frameWidth = smaller.width
                            frameHeight = smaller.height
                        } finally {
                            if (smaller !== scaled) smaller.recycle()
                        }
                    }
                    if (jpeg.size <= MAX_SCREEN_FRAME_BYTES) {
                        sendScreenFrame(frameWidth, frameHeight, jpeg)
                    }
                    jpeg.fill(0)
                } finally {
                    if (scaled !== cropped) scaled.recycle()
                }
            } finally {
                if (cropped !== padded) cropped.recycle()
            }
        } finally {
            padded.recycle()
        }
    }

    private fun sendScreenFrame(width: Int, height: Int, jpeg: ByteArray) {
        val payload = buildJsonObject {
            put("type", "screen.frame")
            put("sequence", screenFrameSequence++)
            put("width", width)
            put("height", height)
            put("jpeg", Base64.encodeToString(jpeg, Base64.NO_WRAP))
        }.toString().toByteArray(Charsets.UTF_8)
        try {
            runCatching { coordinator?.send(payload) }
        } finally {
            payload.fill(0)
        }
    }

    private fun routeIncomingPayload(plaintext: ByteArray, transferBridge: NativeRemoteFileTransferProtocol) {
        val type = runCatching {
            Json.parseToJsonElement(plaintext.decodeToString()).jsonObject["type"]?.jsonPrimitive?.content
        }.getOrNull()
        if (type == "control.permission") {
            val allowed = runCatching {
                Json.parseToJsonElement(plaintext.decodeToString()).jsonObject["allowed"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
            }.getOrDefault(false)
            remotePeerControlAllowed = allowed
            remoteControlPermissionUiListener?.onPermissionChanged(allowed)
            return
        }
        if (type?.startsWith("control.") == true) {
            handleRemoteControl(plaintext)
            return
        }
        if (type != "screen.frame") {
            transferBridge.onMessage(plaintext)
            return
        }
        runCatching {
            val message = Json.parseToJsonElement(plaintext.decodeToString()).jsonObject
            val width = message["width"]?.jsonPrimitive?.content?.toIntOrNull()
                ?: error("Lebar frame tidak valid.")
            val height = message["height"]?.jsonPrimitive?.content?.toIntOrNull()
                ?: error("Tinggi frame tidak valid.")
            val jpeg = Base64.decode(message["jpeg"]?.jsonPrimitive?.content ?: error("Frame kosong."), Base64.NO_WRAP)
            try {
                require(width in 1..MAX_SCREEN_WIDTH && height in 1..MAX_SCREEN_HEIGHT) {
                    "Dimensi frame layar tidak valid."
                }
                if (jpeg.size <= MAX_SCREEN_FRAME_BYTES) {
                    screenFrameUiListener?.onFrame(width, height, jpeg)
                }
            } finally {
                jpeg.fill(0)
            }
        }.onFailure {
            updateNotification("Frame layar pasangan tidak valid", updateConnectionStatus = false)
        }
    }

    private fun handleRemoteControl(plaintext: ByteArray) {
        if (!remoteControlAllowed || !isScreenSharing || !NativeRemoteControlAccessibilityService.isAvailable()) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastControlActionAt < CONTROL_ACTION_INTERVAL_MS) return
        lastControlActionAt = now
        runCatching {
            val message = Json.parseToJsonElement(plaintext.decodeToString()).jsonObject
            fun coordinate(key: String): Float =
                message[key]?.jsonPrimitive?.content?.toFloatOrNull()
                    ?.takeIf { it.isFinite() && it in 0f..1f }
                    ?: error("Koordinat remote control tidak valid.")
            when (message["type"]?.jsonPrimitive?.content) {
                "control.tap" -> NativeRemoteControlAccessibilityService.tap(
                    coordinate("x"), coordinate("y")
                )
                "control.swipe" -> NativeRemoteControlAccessibilityService.swipe(
                    coordinate("start_x"),
                    coordinate("start_y"),
                    coordinate("end_x"),
                    coordinate("end_y"),
                    message["duration_ms"]?.jsonPrimitive?.content?.toLongOrNull() ?: 300L
                )
                "control.back" -> NativeRemoteControlAccessibilityService.back()
                "control.home" -> NativeRemoteControlAccessibilityService.home()
                "control.recents" -> NativeRemoteControlAccessibilityService.recents()
                "control.text" -> {
                    val value = message["text"]?.jsonPrimitive?.content.orEmpty()
                    require(value.length <= 500) { "Teks remote terlalu panjang." }
                    NativeRemoteControlAccessibilityService.setFocusedText(value)
                }
                else -> error("Perintah remote control tidak dikenal.")
            }
        }.onFailure {
            updateNotification("Perintah remote control ditolak", updateConnectionStatus = false)
        }
    }

    private fun stopScreenCaptureInternal(stopProjection: Boolean = true) {
        isScreenSharing = false
        if (remoteControlAllowed) {
            remoteControlAllowed = false
            sendControlPermission(false)
        }
        val projection = mediaProjection
        mediaProjection = null
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.setOnImageAvailableListener(null, null)
        imageReader?.close()
        imageReader = null
        captureWidth = 0
        captureHeight = 0
        captureDensity = 0
        captureThread?.quitSafely()
        captureThread = null
        if (stopProjection) runCatching { projection?.stop() }
    }

    private fun updateNotification(status: String, updateConnectionStatus: Boolean = true) {
        if (updateConnectionStatus) connectionStatus = status
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(status))
    }

    override fun onDestroy() {
        stopScreenCaptureInternal()
        disconnectInternal(clearSavedPair = false)
        unregisterComponentCallbacks(captureConfigurationCallbacks)
        serviceScope.cancel()
        isRunning = false
        connectionStatus = "Agent nonaktif"
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Deyandary Remote Access",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Menunjukkan status layanan Remote Access Deyandary."
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(status: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("Deyandary Remote Access")
            .setContentText(status)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

    companion object {
        const val ACTION_START = "com.ouruniverse.twohearts.remote.START"
        const val ACTION_STOP = "com.ouruniverse.twohearts.remote.STOP"
        const val ACTION_CONNECT = "com.ouruniverse.twohearts.remote.CONNECT"
        const val ACTION_DISCONNECT = "com.ouruniverse.twohearts.remote.DISCONNECT"
        const val ACTION_START_SCREEN = "com.ouruniverse.twohearts.remote.START_SCREEN"
        const val ACTION_STOP_SCREEN = "com.ouruniverse.twohearts.remote.STOP_SCREEN"
        const val EXTRA_DEVICE_ID = "remote_device_id"
        const val EXTRA_PAIR_ID = "remote_pair_id"
        const val EXTRA_RESULT_CODE = "screen_result_code"
        const val EXTRA_RESULT_DATA = "screen_result_data"
        private const val CHANNEL_ID = "deyandary_remote_agent"
        private const val NOTIFICATION_ID = 8201
        private const val PREFS = "deyandary_remote_agent"
        private const val KEY_DEVICE_ID = "active_device_id"
        private const val KEY_PAIR_ID = "active_pair_id"
        private const val KEY_TRANSPORT_SESSION_ID = "pending_transport_session_id"
        private const val SCREEN_FRAME_INTERVAL_MS = 250L
        private const val MAX_SCREEN_WIDTH = 720
        private const val MAX_SCREEN_HEIGHT = 1600
        private const val SCREEN_JPEG_QUALITY = 45
        private const val MAX_SCREEN_FRAME_BYTES = 700 * 1024
        private const val CONTROL_ACTION_INTERVAL_MS = 40L
        private const val CONSENT_MONITOR_INTERVAL_MS = 1_000L
        private const val RECONNECT_BASE_DELAY_MS = 1_000L
        private const val RECONNECT_MAX_DELAY_MS = 60_000L
        private const val DISCONNECTED_GRACE_PERIOD_MS = 8_000L
        private const val TRANSPORT_NEGOTIATION_TIMEOUT_MS = 60_000L
        private const val TRANSPORT_KEY_PUBLISH_RETRY_MS = 8_000L
        private const val MAX_TRANSPORT_KEY_PUBLISH_ATTEMPTS = 6

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        var connectionStatus: String = "Agent nonaktif"
            private set

        @Volatile
        var isScreenSharing: Boolean = false
            private set

        @Volatile private var activeFileTransfer: NativeRemoteFileTransferProtocol? = null
        @Volatile private var fileTransferUiListener: NativeRemoteFileTransferProtocol.Listener? = null
        @Volatile private var activeCoordinator: NativeRemoteConnectionCoordinator? = null
        @Volatile private var remoteControlPermissionUiListener: RemoteControlPermissionListener? = null
        @Volatile var remotePeerControlAllowed: Boolean = false
            private set
        @Volatile var remoteControlAllowed: Boolean = false
            private set

        internal fun setRemoteControlPermissionListener(listener: RemoteControlPermissionListener?) {
            remoteControlPermissionUiListener = listener
            listener?.onPermissionChanged(remotePeerControlAllowed)
        }

        fun setRemoteControlAllowed(allowed: Boolean): Boolean {
            remoteControlAllowed = allowed && isScreenSharing && NativeRemoteControlAccessibilityService.isAvailable()
            sendControlPermission(remoteControlAllowed)
            return remoteControlAllowed
        }

        private fun sendControlPermission(allowed: Boolean) {
            val bytes = buildJsonObject {
                put("type", "control.permission")
                put("allowed", allowed)
            }.toString().toByteArray(Charsets.UTF_8)
            try {
                runCatching { activeCoordinator?.send(bytes) }
            } finally {
                bytes.fill(0)
            }
        }

        private fun sendControl(message: kotlinx.serialization.json.JsonObject): Boolean {
            if (!connectionStatus.startsWith("Koneksi P2P aktif")) return false
            val bytes = message.toString().toByteArray(Charsets.UTF_8)
            return try {
                runCatching { activeCoordinator?.send(bytes) == true }.getOrDefault(false)
            } finally {
                bytes.fill(0)
            }
        }

        fun sendRemoteTap(x: Float, y: Float): Boolean = sendControl(buildJsonObject {
            put("type", "control.tap")
            put("x", x)
            put("y", y)
        })

        fun sendRemoteSwipe(startX: Float, startY: Float, endX: Float, endY: Float, durationMs: Long = 300L): Boolean =
            sendControl(buildJsonObject {
                put("type", "control.swipe")
                put("start_x", startX)
                put("start_y", startY)
                put("end_x", endX)
                put("end_y", endY)
                put("duration_ms", durationMs.coerceIn(100L, 1200L))
            })

        fun sendRemoteBack(): Boolean = sendControl(buildJsonObject { put("type", "control.back") })
        fun sendRemoteHome(): Boolean = sendControl(buildJsonObject { put("type", "control.home") })
        fun sendRemoteRecents(): Boolean = sendControl(buildJsonObject { put("type", "control.recents") })
        fun sendRemoteText(text: String): Boolean {
            if (text.length > 500) return false
            return sendControl(buildJsonObject {
                put("type", "control.text")
                put("text", text)
            })
        }
        @Volatile private var screenFrameUiListener: ScreenFrameListener? = null

        internal fun setScreenFrameListener(listener: ScreenFrameListener?) {
            screenFrameUiListener = listener
        }

        fun startScreenCapture(context: Context, resultCode: Int, resultData: Intent) {
            val intent = Intent(context, NativeRemoteAgentService::class.java)
                .setAction(ACTION_START_SCREEN)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_RESULT_DATA, resultData)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stopScreenCapture(context: Context) {
            val intent = Intent(context, NativeRemoteAgentService::class.java).setAction(ACTION_STOP_SCREEN)
            context.startService(intent)
        }

        internal fun setFileTransferListener(listener: NativeRemoteFileTransferProtocol.Listener?) {
            fileTransferUiListener = listener
        }

        fun requestRemoteDirectory(path: String = ""): String? =
            activeFileTransfer?.requestDirectory(path)

        fun downloadRemoteFile(path: String): String? =
            activeFileTransfer?.downloadRemoteFile(path)

        fun uploadLocalFile(path: String, remoteDestinationPath: String): String? =
            activeFileTransfer?.uploadLocalFile(path, remoteDestinationPath)

        fun start(context: Context) {
            val intent = Intent(context, NativeRemoteAgentService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        fun connect(context: Context, deviceId: String, pairId: String) {
            val intent = Intent(context, NativeRemoteAgentService::class.java)
                .setAction(ACTION_CONNECT)
                .putExtra(EXTRA_DEVICE_ID, deviceId)
                .putExtra(EXTRA_PAIR_ID, pairId)
            ContextCompat.startForegroundService(context, intent)
        }

        fun disconnect(context: Context) {
            val intent = Intent(context, NativeRemoteAgentService::class.java).setAction(ACTION_DISCONNECT)
            context.startService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, NativeRemoteAgentService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}
