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

# libjingle's JNI bootstrap looks up this package by its literal class name.
# R8 cannot see that native lookup, so preserve the Java-side JNI Zero classes.
-keep class org.jni_zero.** { *; }
# The generated JNI companion is intentionally not packaged in this WebRTC AAR;
# it is not used by WebRTC's native registration path.
-dontwarn org.jni_zero.JniZeroJni
