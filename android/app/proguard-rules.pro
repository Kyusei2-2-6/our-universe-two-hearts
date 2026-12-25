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
