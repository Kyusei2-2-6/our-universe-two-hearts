package com.ouruniverse.twohearts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonPrimitive

/**
 * User-started foreground agent that can keep a verified native P2P session alive
 * while the Phone Link screen is not visible.
 *
 * The service never opens an unauthenticated listener. Every connection is rebuilt
 * through the active-pair check, pairing transcript, encrypted DataChannel and
 * authenticated signaling APIs.
 */
class NativeRemoteAgentService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var coordinator: NativeRemoteConnectionCoordinator? = null
    @Volatile private var fileTransfer: NativeRemoteFileTransferProtocol? = null
    @Volatile private var connectJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                disconnectInternal(clearSavedPair = true)
                isRunning = false
                connectionStatus = "Agent nonaktif"
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_DISCONNECT -> {
                disconnectInternal(clearSavedPair = true)
                updateNotification("Agent aktif · tidak ada koneksi remote")
                return START_STICKY
            }
            ACTION_CONNECT -> {
                startForeground(NOTIFICATION_ID, buildNotification("Menyiapkan koneksi aman…"))
                isRunning = true
                val deviceId = intent.getStringExtra(EXTRA_DEVICE_ID).orEmpty()
                val pairId = intent.getStringExtra(EXTRA_PAIR_ID).orEmpty()
                connectInternal(deviceId, pairId)
                return START_STICKY
            }
            else -> {
                if (connectionStatus == "Agent nonaktif") {
                    connectionStatus = "Agent aktif · tidak ada koneksi remote"
                }
                startForeground(NOTIFICATION_ID, buildNotification(connectionStatus))
                isRunning = true
                if (intent == null) restoreSavedConnection()
                return START_STICKY
            }
        }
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
                val sessionId = pair["session_id"]?.jsonPrimitive?.content
                    ?: error("Sesi pairing tidak ditemukan.")
                val ephemeral = NativeRemoteEphemeralStore.load(this@NativeRemoteAgentService, sessionId)
                    ?: error("Kunci sesi aman tidak tersedia. Ulangi pairing di kedua HP.")
                saveConnection(deviceId, pairId)
                updateNotification("Memverifikasi pairing dan menyiapkan WebRTC…")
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
                    pair = pair,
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
                        }

                        override fun onMessage(plaintext: ByteArray) {
                            transferBridge.onMessage(plaintext)
                        }

                        override fun onFailure(message: String) {
                            transferBridge.close()
                            if (fileTransfer === transferBridge) fileTransfer = null
                            if (activeFileTransfer === transferBridge) activeFileTransfer = null
                            updateNotification("Remote Access gagal: ${message.take(100)}")
                        }
                    }
                )
                coordinatorRef = next
                fileTransfer = transferBridge
                activeFileTransfer = transferBridge
                coordinator = next
                updateNotification("Menghubungkan ke perangkat pasangan…")
                next.start()
            } catch (error: Exception) {
                disconnectInternal(clearSavedPair = true)
                updateNotification(error.message ?: "Koneksi remote gagal.")
            }
        }
    }

    private fun restoreSavedConnection() {
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val deviceId = prefs.getString(KEY_DEVICE_ID, null)
        val pairId = prefs.getString(KEY_PAIR_ID, null)
        if (!deviceId.isNullOrBlank() && !pairId.isNullOrBlank()) {
            connectInternal(deviceId, pairId)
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
        fileTransfer?.close()
        fileTransfer = null
        activeFileTransfer = null
        coordinator?.close()
        coordinator = null
        if (clearSavedPair) {
            getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .remove(KEY_DEVICE_ID)
                .remove(KEY_PAIR_ID)
                .apply()
        }
    }

    private fun updateNotification(status: String) {
        connectionStatus = status
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(status))
    }

    override fun onDestroy() {
        disconnectInternal(clearSavedPair = false)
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
        const val EXTRA_DEVICE_ID = "remote_device_id"
        const val EXTRA_PAIR_ID = "remote_pair_id"
        private const val CHANNEL_ID = "deyandary_remote_agent"
        private const val NOTIFICATION_ID = 8201
        private const val PREFS = "deyandary_remote_agent"
        private const val KEY_DEVICE_ID = "active_device_id"
        private const val KEY_PAIR_ID = "active_pair_id"

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        var connectionStatus: String = "Agent nonaktif"
            private set

        @Volatile private var activeFileTransfer: NativeRemoteFileTransferProtocol? = null
        @Volatile private var fileTransferUiListener: NativeRemoteFileTransferProtocol.Listener? = null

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
