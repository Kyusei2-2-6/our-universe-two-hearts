package com.ouruniverse.twohearts

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.webrtc.PeerConnectionFactory

/**
 * Exercises the real Android JNI load path. A missing org.jni_zero.JniZero
 * causes ART to abort the process during initialize(), so a passing test
 * confirms the bootstrap class is callable by libjingle on-device.
 */
@RunWith(AndroidJUnit4::class)
class NativeWebRtcBootstrapTest {

    @Test
    fun nativeLibraryAndPeerConnectionFactoryInitialize() {
        val context: Context =
            InstrumentationRegistry.getInstrumentation().targetContext.applicationContext

        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(context)
                .createInitializationOptions()
        )

        val factory = PeerConnectionFactory.builder().createPeerConnectionFactory()
        assertNotNull("WebRTC factory should initialize after JNI bootstrap", factory)
        factory?.dispose()
    }
}
