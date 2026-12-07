# ==============================================================================
# GeoSweep (com.geoauto.app) — Production R8 / ProGuard Keep Rules
# ==============================================================================
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

-keep class com.geoauto.app.data.model.** { *; }

-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.geoauto.app.**$$serializer { *; }
-keepclassmembers class com.geoauto.app.** { *** Companion; }
-keepclasseswithmembers class com.geoauto.app.** { kotlinx.serialization.KSerializer serializer(...); }

-keepattributes Signature
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken

-keep class org.maplibre.android.** { *; }
-keep class org.maplibre.geojson.** { *; }
-dontwarn org.maplibre.**

-keep class * extends androidx.car.app.CarAppService { *; }
-keep class * extends androidx.car.app.Session { *; }
-keep class * extends androidx.car.app.Screen { *; }
-keep class androidx.car.app.** { *; }
-keepclassmembers class * implements androidx.car.app.SurfaceCallback { *; }

-keep class * extends androidx.glance.appwidget.GlanceAppWidget { *; }
-keep class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver { *; }
-keep class * extends androidx.work.CoroutineWorker { *; }
-keep class * extends androidx.work.Worker { *; }

-dontwarn okhttp3.**
-dontwarn okio.**
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}

# Strip verbose and debug logging in release builds
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
}

# GeoJSON & GeoSweep domain / model / DTO classes
-keep class com.mapbox.geojson.** { *; }
-dontwarn com.mapbox.geojson.**
-keep class com.geoauto.app.ogc.** { *; }
-keep class com.geoauto.app.catalog.** { *; }
-keep class com.geoauto.app.offline.** { *; }
-keep class com.geoauto.app.widget.** { *; }
-keep class com.geoauto.app.car.** { *; }

# WorkManager classes and worker constructors
-keep class androidx.work.** { *; }
-keepclassmembers class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
