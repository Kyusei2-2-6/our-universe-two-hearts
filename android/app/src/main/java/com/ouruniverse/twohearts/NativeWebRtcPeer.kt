package com.ouruniverse.twohearts

import android.content.Context
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Native WebRTC data transport. Signaling is deliberately injected by the caller:
 * this class never trusts a peer merely because an SDP offer or ICE candidate arrived.
 *
 * Construct only after NativeRemotePairingApi reports a verified active pair and the
 * caller has authenticated the session transcript. The application-layer secure frame
 * codec must be applied before send()/after onBinaryMessage().
 */
internal class NativeWebRtcPeer(
    context: Context,
    iceServers: List<PeerConnection.IceServer> = defaultIceServers(),
    private val listener: Listener
) : AutoCloseable {

    interface Listener {
        fun onLocalDescription(description: SessionDescription)
        fun onLocalIceCandidate(candidate: IceCandidate)
        fun onConnectionState(state: PeerConnection.IceConnectionState)
        fun onBinaryMessage(bytes: ByteArray)
        fun onFailure(message: String)
    }

    private val closed = AtomicBoolean(false)
    private val factory = factoryFor(context.applicationContext)
    private val peer: PeerConnection
    private var dataChannel: DataChannel? = null

    init {
        val configuration = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            iceTransportsType = PeerConnection.IceTransportsType.ALL
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }
        peer = factory.createPeerConnection(configuration, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
                listener.onConnectionState(state)
            }
            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit
            override fun onIceCandidate(candidate: IceCandidate) {
                if (!closed.get()) listener.onLocalIceCandidate(candidate)
            }
            override fun onIceCandidatesRemoved(candidates: Array<IceCandidate>) = Unit
            override fun onAddStream(stream: org.webrtc.MediaStream) = Unit
            override fun onRemoveStream(stream: org.webrtc.MediaStream) = Unit
            override fun onDataChannel(channel: DataChannel) {
                attachDataChannel(channel)
            }
            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(receiver: org.webrtc.RtpReceiver, streams: Array<out org.webrtc.MediaStream>) = Unit
            override fun onTrack(transceiver: org.webrtc.RtpTransceiver) = Unit
        }) ?: error("WebRTC tidak dapat membuat PeerConnection.")
    }

    /** Create the ordered, reliable data channel on the offerer before createOffer(). */
    fun createReliableDataChannel() {
        checkOpen()
        check(dataChannel == null) { "DataChannel sudah dibuat." }
        val init = DataChannel.Init().apply {
            ordered = true
            negotiated = false
        }
        val channel = peer.createDataChannel(CHANNEL_LABEL, init)
            ?: error("WebRTC gagal membuat DataChannel.")
        attachDataChannel(channel)
    }

    suspend fun createOffer(): SessionDescription = createDescription { observer ->
        peer.createOffer(observer, MediaConstraints())
    }

    suspend fun createAnswer(): SessionDescription = createDescription { observer ->
        peer.createAnswer(observer, MediaConstraints())
    }

    suspend fun setLocalDescription(description: SessionDescription) {
        setDescription { observer -> peer.setLocalDescription(observer, description) }
        listener.onLocalDescription(description)
    }

    suspend fun setRemoteDescription(description: SessionDescription) {
        setDescription { observer -> peer.setRemoteDescription(observer, description) }
    }

    fun addRemoteIceCandidate(candidate: IceCandidate): Boolean {
        checkOpen()
        return peer.addIceCandidate(candidate)
    }

    /** Sends an already-authenticated/encrypted frame, never raw screen or file data. */
    fun send(frame: ByteArray): Boolean {
        checkOpen()
        require(frame.isNotEmpty() && frame.size <= MAX_FRAME_BYTES) {
            "Frame harus berukuran 1 byte sampai 1 MiB."
        }
        val channel = dataChannel ?: return false
        if (channel.state() != DataChannel.State.OPEN) return false
        if (channel.bufferedAmount() + frame.size > MAX_BUFFERED_BYTES) return false
        val buffer = ByteBuffer.allocateDirect(frame.size)
        buffer.put(frame)
        buffer.flip()
        return channel.send(DataChannel.Buffer(buffer, true))
    }

    private fun attachDataChannel(channel: DataChannel) {
        if (closed.get()) {
            channel.close()
            channel.dispose()
            return
        }
        dataChannel?.takeIf { it !== channel }?.let {
            it.unregisterObserver()
            it.close()
            it.dispose()
        }
        dataChannel = channel
        channel.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) = Unit
            override fun onStateChange() = Unit
            override fun onMessage(buffer: DataChannel.Buffer) {
                if (closed.get() || !buffer.binary) return
                val source = buffer.data.slice()
                if (source.remaining() !in 1..MAX_FRAME_BYTES) {
                    listener.onFailure("Frame WebRTC ditolak karena ukuran tidak valid.")
                    return
                }
                val bytes = ByteArray(source.remaining())
                source.get(bytes)
                try {
                    listener.onBinaryMessage(bytes)
                } finally {
                    // The coordinator consumes the encrypted frame synchronously.
                    // Clear this transport-owned copy as soon as delivery returns.
                    bytes.fill(0)
                }
            }
        })
    }

    private suspend fun createDescription(
        invoke: (SdpObserver) -> Unit
    ): SessionDescription = suspendCancellableCoroutine { continuation ->
        invoke(object : SdpObserver {
            override fun onCreateSuccess(description: SessionDescription) {
                if (continuation.isActive) continuation.resume(description)
            }
            override fun onSetSuccess() = Unit
            override fun onCreateFailure(error: String) {
                if (continuation.isActive) continuation.resumeWithException(
                    IllegalStateException("Pembuatan SDP gagal: $error")
                )
            }
            override fun onSetFailure(error: String) = Unit
        })
    }

    private suspend fun setDescription(
        invoke: (SdpObserver) -> Unit
    ) = suspendCancellableCoroutine<Unit> { continuation ->
        invoke(object : SdpObserver {
            override fun onCreateSuccess(description: SessionDescription) = Unit
            override fun onSetSuccess() {
                if (continuation.isActive) continuation.resume(Unit)
            }
            override fun onCreateFailure(error: String) = Unit
            override fun onSetFailure(error: String) {
                if (continuation.isActive) continuation.resumeWithException(
                    IllegalStateException("Pemasangan SDP gagal: $error")
                )
            }
        })
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        dataChannel?.let {
            it.unregisterObserver()
            it.close()
            it.dispose()
        }
        dataChannel = null
        peer.close()
        peer.dispose()
    }

    private fun checkOpen() = check(!closed.get()) { "PeerConnection sudah ditutup." }

    companion object {
        private const val CHANNEL_LABEL = "deyandary-secure-v1"
        private const val MAX_FRAME_BYTES = 1024 * 1024 + 64
        private const val MAX_BUFFERED_BYTES = 4L * 1024L * 1024L

        private val factoryLock = Any()
        @Volatile private var sharedFactory: PeerConnectionFactory? = null

        private fun factoryFor(context: Context): PeerConnectionFactory =
            sharedFactory ?: synchronized(factoryLock) {
                sharedFactory ?: run {
                    PeerConnectionFactory.initialize(
                        PeerConnectionFactory.InitializationOptions.builder(context)
                            .createInitializationOptions()
                    )
                    PeerConnectionFactory.builder().createPeerConnectionFactory()
                        .also { sharedFactory = it }
                }
            }

        fun defaultIceServers(): List<PeerConnection.IceServer> = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302")
                .createIceServer()
        )
    }
}
