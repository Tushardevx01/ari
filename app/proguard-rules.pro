# Keep application entry points and Compose metadata intact.
-dontwarn kotlin.Metadata

# Preserve line numbers for debuggable crash diagnostics without secrets.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# OkHttp / Okio optional JVM platform classes not shipped on Android runtime.
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.animal_sniffer.**

# Preserve kotlinx.serialization helpers if linked transitively.
-keepattributes *Annotation*,InnerClasses
-dontnote kotlinx.serialization.SerializationKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep BuildConfig fields read via reflection/tests.
-keep class tech.tushardevx01.ari.BuildConfig { *; }
