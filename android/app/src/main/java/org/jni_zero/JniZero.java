package org.jni_zero;

import java.util.Collections;

/**
 * Minimal JNI Zero bootstrap expected by the libwebrtc native library.
 *
 * The published WebRTC AAR used by Deyandary contains libjingle's native
 * bootstrap but does not expose this Java bootstrap class in the final APK.
 * JNI resolves this class by its literal binary name while System.loadLibrary
 * is running, so it must be present before PeerConnectionFactory initializes.
 *
 * Keep the method name, visibility, static modifier, and Object[] return
 * descriptor in sync with Chromium's JNI Zero JniZero.init() contract.
 */
public final class JniZero {
    private JniZero() {}

    private static Object[] init() {
        return new Object[] {
            Collections.emptyList(),
            Collections.emptyMap(),
            JniZero.class.getClassLoader()
        };
    }

    private static void crashIfMultiplexingMisaligned(
            long nativeWholeHash,
            long nativePriorityHash
    ) {
        try {
            Class<?> generated = Class.forName("J.N");
            long javaWholeHash = generated.getField("WHOLE_HASH").getLong(null);
            long javaPriorityHash = generated.getField("PRIORITY_HASH").getLong(null);
            if (javaWholeHash != nativeWholeHash
                    && javaWholeHash != nativePriorityHash
                    && javaPriorityHash != nativeWholeHash) {
                throw new IllegalStateException(
                    "JNI Zero multiplexing hashes do not align."
                );
            }
        } catch (ReflectiveOperationException ignored) {
            // The hash check is a diagnostic guard in upstream JNI Zero.
            // The native bootstrap does not depend on it for initialization.
        }
    }
}
