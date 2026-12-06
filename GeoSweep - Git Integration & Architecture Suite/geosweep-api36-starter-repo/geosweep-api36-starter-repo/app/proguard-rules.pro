# GeoSweep Production R8 Keep Rules
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod

# kotlinx.serialization
-keep,includedescriptorclasses class app.geosweep.**$$serializer { *; }
-keepclassmembers class app.geosweep.** {
    *** Companion;
}

# MapLibre Native JNI callbacks
-keep class org.maplibre.android.** { *; }
-dontwarn org.maplibre.android.**

# Android for Cars App Library
-keep class androidx.car.app.** { *; }
-keep class app.geosweep.auto.** { *; }

# Jetpack Glance & WorkManager
-keep class app.geosweep.widget.** { *; }

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
