-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep,includedescriptorclasses class com.khereba1.app.data.**$$serializer { *; }
-keepclassmembers class com.khereba1.app.data.** {
    *** Companion;
}
-keepclasseswithmembers class com.khereba1.app.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.khereba1.app.data.** { *; }
