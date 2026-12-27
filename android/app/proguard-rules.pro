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
# Keep class names, members, and interfaces intact in minified release builds;
# Android 10 otherwise can abort while libjingle loads its native library.
-keep class org.webrtc.** { *; }
-keep interface org.webrtc.** { *; }
-keepclasseswithmembers class org.webrtc.** {
    native <methods>;
}
