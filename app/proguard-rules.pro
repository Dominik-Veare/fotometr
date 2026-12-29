# Fotometr release R8 / ProGuard rules

# Keep Kotlinx Serialization models & generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class cz.fotometr.app.domain.model.**$$serializer { *; }
-keepclassmembers class cz.fotometr.app.domain.model.** {
    *** Companion;
}
-keepclasseswithmembers class cz.fotometr.app.domain.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class cz.fotometr.app.domain.backup.**$$serializer { *; }
-keepclassmembers class cz.fotometr.app.domain.backup.** {
    *** Companion;
}
-keepclasseswithmembers class cz.fotometr.app.domain.backup.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep ARCore native callbacks & classes
-keep class com.google.ar.core.** { *; }
-dontwarn com.google.ar.core.**
