package com.ouruniverse.twohearts

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.webrtc.IceCandidate
import org.webrtc.PeerConnection
import org.webrtc.SessionDescription
import java.security.KeyPair
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Orchestrates a verified native peer session over WebRTC DataChannel.
 *
 * The caller must supply the ephemeral private key created during the two-sided
 * pairing ceremony. This coordinator re-checks the active pair and paired session
 * before obtaining TURN credentials or opening the peer transport.
 */
internal class NativeRemoteConnectionCoordinator(
    context: Context,
    private val deviceId: String,
    private val pair: JsonObject,
    private val transportSession: JsonObject,
    private val localEphemeralKeyPair: KeyPair,
    private val listener: Listener
) : AutoCloseable {

    interface Listener {
        fun onConnectionState(state: PeerConnection.IceConnectionState)
        fun onMessage(plaintext: ByteArray)
        fun onFailure(message: String)
    }

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val closed = AtomicBoolean(false)
    private val started = AtomicBoolean(false)
    private val remoteDescriptionSet = AtomicBoolean(false)
    private val pendingCandidates = Collections.synchronizedList(mutableListOf<IceCandidate>())
    private val seenSignals = Collections.synchronizedSet(LinkedHashSet<String>())

    private val pairId = pair["id"]?.jsonPrimitive?.contentOrNull
        ?: error("ID pairing aktif tidak tersedia.")
    private val sessionId = transportSession["id"]?.jsonPrimitive?.contentOrNull
        ?: error("ID sesi transport tidak tersedia.")
    private val deviceA = pair["device_a_id"]?.jsonPrimitive?.contentOrNull
        ?: error("Perangkat A tidak tersedia.")
    private val deviceB = pair["device_b_id"]?.jsonPrimitive?.contentOrNull
        ?: error("Perangkat B tidak tersedia.")
    private val peerDeviceId = when (deviceId) {
        deviceA -> deviceB
        deviceB -> deviceA
        else -> error("Perangkat ini bukan bagian dari pairing aktif.")
    }
    private val isOfferer = deviceId == deviceA

    @Volatile private var peer: NativeWebRtcPeer? = null
    @Volatile private var secureChannel: NativeRemoteSecureChannel? = null
    @Volatile private var connectionWatchdog: Job? = null
    @Volatile private var connectionEstablished = false

    fun start() {
        check(started.compareAndSet(false, true)) { "Koneksi sudah dimulai." }
        scope.launch {
            try {
                prepareAuthenticatedTransport()
                if (isOfferer) createAndSendOffer()
                pollSignaling()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                fail(error.message ?: "Koneksi native gagal disiapkan.")
            }
        }
    }

    /** Encrypts application payloads before they enter the WebRTC DataChannel. */
    @Synchronized
    fun send(plaintext: ByteArray): Boolean {
        check(!closed.get()) { "Koneksi sudah ditutup." }
        require(plaintext.isNotEmpty() && plaintext.size <= MAX_PLAINTEXT_BYTES) {
            "Pesan harus berukuran 1 byte sampai 1 MiB."
        }
        val channel = secureChannel ?: return false
        val encrypted = channel.seal(plaintext)
        val accepted = runCatching { peer?.send(encrypted) == true }.getOrDefault(false)
        if (!accepted) runCatching { channel.rollbackLastSeal() }
        return accepted
    }

    private suspend fun prepareAuthenticatedTransport() {
        val activePairs = NativeRemotePairingApi.listActivePairs(deviceId)
        check(activePairs.any {
            it["id"]?.jsonPrimitive?.contentOrNull == pairId &&
                it["active_transport_session_id"]?.jsonPrimitive?.contentOrNull == sessionId
        }) {
            "Pairing sudah tidak aktif atau akses perangkat telah dicabut."
        }

        val session = NativeRemotePairingApi.transportStatus(sessionId)
        check(session["state"]?.jsonPrimitive?.contentOrNull == "active") {
            "Verifikasi sesi transport kedua perangkat belum selesai."
        }
        val sessionInitiator = session["initiator_device_id"]?.jsonPrimitive?.contentOrNull
            ?: error("Perangkat pemulai sesi tidak tersedia.")
        val sessionTarget = session["target_device_id"]?.jsonPrimitive?.contentOrNull
            ?: error("Perangkat tujuan sesi tidak tersedia.")
        check((sessionInitiator == deviceA || sessionInitiator == deviceB) &&
            (sessionTarget == deviceA || sessionTarget == deviceB) && sessionInitiator != sessionTarget) {
            "Identitas sesi tidak cocok dengan pairing aktif."
        }

        val isPairingInitiator = sessionInitiator == deviceId
        val peerEphemeralField = if (isPairingInitiator) {
            "target_ephemeral_key"
        } else {
            "initiator_ephemeral_key"
        }
        val peerEphemeral = session[peerEphemeralField]?.jsonPrimitive?.contentOrNull
            ?: error("Kunci sementara perangkat pasangan tidak tersedia.")

        val transcript = NativeRemotePairingApi.transportCanonicalTranscript(session)
        val transcriptHash = MessageDigest.getInstance("SHA-256").digest(transcript)
        val keys = NativeRemoteSessionCrypto.deriveSessionKeys(
            localEphemeralPrivateKey = localEphemeralKeyPair.private,
            peerEphemeralPublicKeyBase64 = peerEphemeral,
            transcriptHash = transcriptHash
        )
        secureChannel = NativeRemoteSecureChannel(keys, transcriptHash, isPairingInitiator)
        keys.initiatorToResponder.fill(0)
        keys.responderToInitiator.fill(0)

        val iceConfig = NativeRemoteIceConfigApi.fetch(deviceId, pairId)
        check(!iceConfig.shouldRefresh()) { "Kredensial TURN hampir kedaluwarsa. Coba sambungkan lagi." }

        peer = NativeWebRtcPeer(
            context = appContext,
            iceServers = iceConfig.servers,
            listener = object : NativeWebRtcPeer.Listener {
                override fun onLocalDescription(description: SessionDescription) = Unit

                override fun onLocalIceCandidate(candidate: IceCandidate) {
                    if (closed.get()) return
                    scope.launch {
                        try {
                            sendIceCandidate(candidate)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            if (!closed.get()) fail(error.message ?: "Kandidat ICE gagal dikirim.")
                        }
                    }
                }

                override fun onConnectionState(state: PeerConnection.IceConnectionState) {
                    if (closed.get()) return
                    listener.onConnectionState(state)
                    when (state) {
                        PeerConnection.IceConnectionState.CONNECTED,
                        PeerConnection.IceConnectionState.COMPLETED -> {
                            connectionEstablished = true
                            connectionWatchdog?.cancel()
                            connectionWatchdog = null
                        }
                        PeerConnection.IceConnectionState.FAILED -> {
                            // ICE FAILED is terminal for this transport instance. Do not
                            // leave the foreground agent advertising a usable remote session.
                            fail("Jalur WebRTC gagal. Pairing tetap tersimpan; sesi aman akan dicoba ulang.")
                        }
                        else -> Unit
                    }
                }

                override fun onBinaryMessage(bytes: ByteArray) {
                    if (closed.get()) return
                    try {
                        val plaintext = secureChannel?.open(bytes)
                            ?: error("Kanal enkripsi belum siap.")
                        try {
                            listener.onMessage(plaintext)
                        } finally {
                            plaintext.fill(0)
                        }
                    } catch (error: Exception) {
                        fail(error.message ?: "Frame terenkripsi tidak dapat diverifikasi.")
                    }
                }

                override fun onFailure(message: String) {
                    if (!closed.get()) fail(message)
                }
            }
        )

        if (isOfferer) peer?.createReliableDataChannel()

        // ICE can remain in CHECKING forever on restrictive mobile networks.
        // Bound this transport attempt so the agent can rebuild a fresh session.
        if (!connectionEstablished) {
            connectionWatchdog = scope.launch {
                delay(CONNECTION_ESTABLISHMENT_TIMEOUT_MS)
                if (!connectionEstablished && !closed.get()) {
                    fail("Jalur P2P/relay belum terbentuk dalam batas waktu. Pairing tetap tersimpan; mencoba sesi baru.")
                }
            }
            if (connectionEstablished) {
                connectionWatchdog?.cancel()
                connectionWatchdog = null
            }
        }
    }

    private suspend fun createAndSendOffer() {
        val transport = peer ?: error("Transport WebRTC belum siap.")
        val offer = transport.createOffer()
        transport.setLocalDescription(offer)
        NativeRemoteSignalingApi.send(
            deviceId, pairId, peerDeviceId, NativeRemoteSignalingApi.Kind.OFFER,
            buildJsonObject {
                put("type", offer.type.canonicalForm())
                put("sdp", offer.description)
            }
        )
    }

    private suspend fun sendIceCandidate(candidate: IceCandidate) {
        NativeRemoteSignalingApi.send(
            deviceId, pairId, peerDeviceId, NativeRemoteSignalingApi.Kind.ICE,
            buildJsonObject {
                put("candidate", candidate.sdp)
                if (candidate.sdpMid == null) put("sdpMid", JsonNull) else put("sdpMid", candidate.sdpMid)
                put("sdpMLineIndex", candidate.sdpMLineIndex)
            }
        )
    }

    private suspend fun pollSignaling() {
        var lastAuthorizationCheckAt = SystemClock.elapsedRealtime()
        var consecutiveAuthorizationFailures = 0
        var consecutiveSignalingFailures = 0
        while (scope.isActive && !closed.get()) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastAuthorizationCheckAt >= AUTHORIZATION_RECHECK_INTERVAL_MS) {
                lastAuthorizationCheckAt = now
                try {
                    val activePairStillExists = NativeRemotePairingApi.listActivePairs(deviceId)
                        .any {
                            it["id"]?.jsonPrimitive?.contentOrNull == pairId &&
                                it["session_id"]?.jsonPrimitive?.contentOrNull == sessionId
                        }
                    if (!activePairStillExists) {
                        fail("Akses remote dicabut atau keanggotaan Universe berubah.")
                        return
                    }
                    val currentSession = NativeRemotePairingApi.transportStatus(sessionId)
                    if (currentSession["state"]?.jsonPrimitive?.contentOrNull != "active") {
                        fail("Sesi transport tidak lagi aktif.")
                        return
                    }
                    consecutiveAuthorizationFailures = 0
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    consecutiveAuthorizationFailures += 1
                    if (consecutiveAuthorizationFailures >= MAX_AUTHORIZATION_CHECK_FAILURES) {
                        fail("Verifikasi akses remote gagal berulang kali. Koneksi ditutup demi keamanan.")
                        return
                    }
                }
            }
            val signals = try {
                NativeRemoteSignalingApi.poll(deviceId, pairId).also {
                    consecutiveSignalingFailures = 0
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                consecutiveSignalingFailures += 1
                if (consecutiveSignalingFailures >= MAX_SIGNALING_POLL_FAILURES) {
                    fail("Jaringan signaling tidak dapat dijangkau setelah beberapa percobaan. Koneksi ditutup demi keamanan.")
                    return
                }
                // A brief network handoff or mobile-data interruption should not
                // immediately destroy an otherwise authenticated peer session.
                val backoff = SIGNAL_RETRY_BASE_DELAY_MS shl (consecutiveSignalingFailures - 1)
                delay(backoff.coerceAtMost(SIGNAL_RETRY_MAX_DELAY_MS))
                continue
            }
            val acknowledged = mutableListOf<String>()
            for (signal in signals) {
                val signalId = signal["id"]?.jsonPrimitive?.contentOrNull ?: continue
                val signalPairId = signal["pair_id"]?.jsonPrimitive?.contentOrNull
                val senderId = signal["sender_device_id"]?.jsonPrimitive?.contentOrNull
                // A device can have more than one active pair. Leave other pairs'
                // inbox messages untouched for their own connection coordinator.
                if (signalPairId != pairId || senderId != peerDeviceId) continue
                val isDuplicate = synchronized(seenSignals) {
                    if (seenSignals.contains(signalId)) {
                        true
                    } else {
                        seenSignals.add(signalId)
                        while (seenSignals.size > MAX_SEEN_SIGNAL_IDS) {
                            val oldest = seenSignals.firstOrNull() ?: break
                            seenSignals.remove(oldest)
                        }
                        false
                    }
                }
                if (isDuplicate) {
                    acknowledged += signalId
                    continue
                }
                try {
                    val kind = signal["kind"]?.jsonPrimitive?.contentOrNull
                    val payload = signal["payload"]?.jsonObject
                        ?: error("Payload signaling kosong.")
                    when (kind) {
                        "offer" -> receiveOffer(payload)
                        "answer" -> receiveAnswer(payload)
                        "ice" -> receiveIceCandidate(payload)
                        else -> error("Jenis signaling tidak dikenal.")
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    if (!closed.get()) fail(error.message ?: "Pesan signaling tidak dapat diproses.")
                } finally {
                    acknowledged += signalId
                }
            }
            if (acknowledged.isNotEmpty()) {
                try {
                    NativeRemoteSignalingApi.acknowledge(deviceId, acknowledged)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Unacknowledged signals are safe to receive again; duplicate IDs
                    // are filtered locally and acknowledged on the next poll.
                }
            }
            delay(SIGNAL_POLL_INTERVAL_MS)
        }
    }

    private suspend fun receiveOffer(payload: JsonObject) {
        check(!isOfferer) { "Perangkat offerer menerima offer yang tidak diharapkan." }
        check(!remoteDescriptionSet.get()) { "Offer WebRTC duplikat ditolak." }
        val sdp = payload["sdp"]?.jsonPrimitive?.contentOrNull
            ?: error("SDP offer kosong.")
        require(sdp.length in 1..MAX_SDP_CHARS) { "SDP offer melebihi batas ukuran." }
        val type = payload["type"]?.jsonPrimitive?.contentOrNull
        check(type == "offer") { "Jenis SDP offer tidak cocok." }
        val transport = peer ?: error("Transport WebRTC belum siap.")
        transport.setRemoteDescription(SessionDescription(SessionDescription.Type.OFFER, sdp))
        remoteDescriptionSet.set(true)
        flushPendingCandidates()

        val answer = transport.createAnswer()
        transport.setLocalDescription(answer)
        NativeRemoteSignalingApi.send(
            deviceId, pairId, peerDeviceId, NativeRemoteSignalingApi.Kind.ANSWER,
            buildJsonObject {
                put("type", answer.type.canonicalForm())
                put("sdp", answer.description)
            }
        )
    }

    private suspend fun receiveAnswer(payload: JsonObject) {
        check(isOfferer) { "Perangkat responder menerima answer yang tidak diharapkan." }
        check(!remoteDescriptionSet.get()) { "Answer WebRTC duplikat ditolak." }
        val sdp = payload["sdp"]?.jsonPrimitive?.contentOrNull
            ?: error("SDP answer kosong.")
        require(sdp.length in 1..MAX_SDP_CHARS) { "SDP answer melebihi batas ukuran." }
        check(payload["type"]?.jsonPrimitive?.contentOrNull == "answer") {
            "Jenis SDP answer tidak cocok."
        }
        val transport = peer ?: error("Transport WebRTC belum siap.")
        transport.setRemoteDescription(SessionDescription(SessionDescription.Type.ANSWER, sdp))
        remoteDescriptionSet.set(true)
        flushPendingCandidates()
    }

    private fun receiveIceCandidate(payload: JsonObject) {
        val candidate = payload["candidate"]?.jsonPrimitive?.contentOrNull
            ?: error("Kandidat ICE kosong.")
        require(candidate.length in 1..MAX_ICE_CANDIDATE_CHARS) {
            "Kandidat ICE melebihi batas ukuran."
        }
        val mid = payload["sdpMid"]?.jsonPrimitive?.contentOrNull
        val lineIndex = payload["sdpMLineIndex"]?.jsonPrimitive?.intOrNull
            ?: error("Indeks media ICE tidak valid.")
        val iceCandidate = IceCandidate(mid, lineIndex, candidate)
        if (remoteDescriptionSet.get()) {
            check(peer?.addRemoteIceCandidate(iceCandidate) == true) {
                "Kandidat ICE remote ditolak WebRTC."
            }
        } else {
            synchronized(pendingCandidates) {
                check(pendingCandidates.size < MAX_PENDING_ICE_CANDIDATES) {
                    "Antrean kandidat ICE penuh. Tunggu deskripsi remote sebelum mengirim kandidat tambahan."
                }
                pendingCandidates.add(iceCandidate)
            }
        }
    }

    private fun flushPendingCandidates() {
        val queued = synchronized(pendingCandidates) {
            pendingCandidates.toList().also { pendingCandidates.clear() }
        }
        queued.forEach { candidate ->
            check(peer?.addRemoteIceCandidate(candidate) == true) {
                "Kandidat ICE tertunda ditolak WebRTC."
            }
        }
    }

    private fun fail(message: String) {
        if (!closed.compareAndSet(false, true)) return
        listener.onFailure(message)
        secureChannel?.close()
        secureChannel = null
        peer?.close()
        peer = null
        scope.cancel()
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        secureChannel?.close()
        secureChannel = null
        peer?.close()
        peer = null
        scope.cancel()
    }

    private companion object {
        const val CONNECTION_ESTABLISHMENT_TIMEOUT_MS = 60_000L
        const val SIGNAL_POLL_INTERVAL_MS = 800L
        const val SIGNAL_RETRY_BASE_DELAY_MS = 1_000L
        const val SIGNAL_RETRY_MAX_DELAY_MS = 8_000L
        const val MAX_SIGNALING_POLL_FAILURES = 5
        const val AUTHORIZATION_RECHECK_INTERVAL_MS = 10_000L
        const val MAX_AUTHORIZATION_CHECK_FAILURES = 3
        const val MAX_PLAINTEXT_BYTES = 1024 * 1024
        const val MAX_SEEN_SIGNAL_IDS = 512
        const val MAX_PENDING_ICE_CANDIDATES = 256
        const val MAX_SDP_CHARS = 128 * 1024
        const val MAX_ICE_CANDIDATE_CHARS = 4 * 1024
    }
}
