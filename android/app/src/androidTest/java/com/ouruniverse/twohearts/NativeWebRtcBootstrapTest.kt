package com.ouruniverse.twohearts

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.runner.RunWith
import org.webrtc.IceCandidate
import org.webrtc.PeerConnection
import org.webrtc.SessionDescription

/**
 * Exercises the same WebRTC wrapper used by the native remote connection.
 * A missing org.jni_zero.JniZero can abort ART during native bootstrap.
 */
@RunWith(AndroidJUnit4::class)
class NativeWebRtcBootstrapTest {

    @Test
    fun nativePeerAndReliableDataChannelInitialize() {
        val context: Context =
            InstrumentationRegistry.getInstrumentation().targetContext.applicationContext

        val peer = NativeWebRtcPeer(
            context = context,
            listener = object : NativeWebRtcPeer.Listener {
                override fun onLocalDescription(description: SessionDescription) = Unit
                override fun onLocalIceCandidate(candidate: IceCandidate) = Unit
                override fun onConnectionState(state: PeerConnection.IceConnectionState) = Unit
                override fun onBinaryMessage(bytes: ByteArray) = Unit
                override fun onFailure(message: String) = Unit
            }
        )
        try {
            peer.createReliableDataChannel()
        } finally {
            peer.close()
        }
    }
}
