# Keep runtime metadata used by Kotlin serialization and Android components.
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Kotlinx Serialization generates serializers that are referenced by generated code.
-keep class **$$serializer { *; }
-keepclassmembers class ** {
    @kotlinx.serialization.Serializable *;
}

# Preserve enum constants serialized by name.
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# WebRTC's Java wrapper is called from libjingle through JNI and reflection.
# Keep class names, members, and interfaces intact in minified release builds.
-keep class org.webrtc.** { *; }
-keep interface org.webrtc.** { *; }
-keepclasseswithmembers class org.webrtc.** {
    native <methods>;
}

# libjingle resolves org.jni_zero.JniZero by its literal name during
# System.loadLibrary(). Deyandary packages the matching JNI Zero bootstrap
# shim because this WebRTC AAR does not provide the class in the final APK.
-keep class org.jni_zero.JniZero { *; }
-keep class org.jni_zero.** { *; }
# The generated JNI companion is not needed for native bootstrap registration.
-dontwarn org.jni_zero.JniZeroJni
