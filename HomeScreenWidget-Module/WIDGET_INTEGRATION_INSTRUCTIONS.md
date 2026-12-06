# Step-by-Step Integration Instructions — HomeScreenWidget-Module

Follow these steps to integrate the **HomeScreenWidget-Module** into your existing `GeoAutoMap` Android project (`com.geoauto.app`).

---

## Step 1: Add Gradle Dependencies (`app/build.gradle.kts`)
Add **Jetpack Glance**, **WorkManager**, and **Preferences DataStore** to the `dependencies { ... }` block in `GeoAutoMap/app/build.gradle.kts`:

```kotlin
// Jetpack Glance (Home Screen AppWidget)
implementation("androidx.glance:glance-appwidget:1.1.1")
implementation("androidx.glance:glance-material3:1.1.1")

// Background Snapshot Scheduling & Widget Viewport Persistence
implementation("androidx.work:work-runtime-ktx:2.9.1")
implementation("androidx.datastore:datastore-preferences:1.1.1")
```

---

## Step 2: Copy Source & Resource Files into `GeoAutoMap/app/src/main/`
Copy the files from `HomeScreenWidget-Module/app/src/main/` into matching paths in your main project:
- `java/com/geoauto/app/widget/WidgetViewportStore.kt`
- `java/com/geoauto/app/widget/WidgetSnapshotRenderer.kt`
- `java/com/geoauto/app/widget/WidgetSnapshotWorker.kt`
- `java/com/geoauto/app/widget/GeoMapAppWidget.kt`
- `res/xml/geo_map_widget_info.xml`
- `res/values/widget_strings.xml`

---

## Step 3: Register the Widget Receiver in `AndroidManifest.xml`
Inside `<application ...>` in `GeoAutoMap/app/src/main/AndroidManifest.xml`, add:

```xml
<receiver
    android:name=".widget.GeoMapAppWidgetReceiver"
    android:exported="true"
    android:label="@string/widget_geo_map_name">
    <intent-filter>
        <action android:name="android.appwidget.action.APPWIDGET_UPDATE" />
    </intent-filter>
    <meta-data
        android:name="android.appwidget.provider"
        android:resource="@xml/geo_map_widget_info" />
</receiver>
```

---

## Step 4: Wire `LiveGeoRepository.kt` to Push Live Updates to the Widget
1. **Sync GPS Fixes to Widget:** Inside `LiveGeoRepository.kt`'s `LocationCallback`, when GPS moves `>= 150 meters` and `WidgetViewportStore` is in `followGps = true` mode, update the widget viewport and enqueue `WidgetSnapshotWorker.enqueueNow(context)`.
2. **Sync OGC EDR Identify Results:** At the end of `LiveGeoRepository.identifyAt(...)`, call `GeoMapAppWidget().updateAll(appContext)` so the widget's telemetry readout updates immediately after any phone, car, or widget identify query.
3. **Share `OkHttpClient` Cache & Auth:** Pass your shared `OkHttpClient` (configured with disk cache, `TelemetryInterceptor`, and `AuthInterceptor`) into `WidgetSnapshotRenderer` so widget tile fetches count toward `CacheStatsTracker` and inherit private OGC endpoint credentials.

---

## Step 5: Handle Deep-Link Coordinates in `MainActivity.kt`
When a user taps the map image on the home-screen widget, `GeoMapAppWidget` launches `MainActivity` with `lat`, `lon`, and `zoom` intent extras. In `MainActivity.onCreate(...)`, read those extras and center the MapLibre camera if present:

```kotlin
val targetLat = intent?.getDoubleExtra("lat", Double.NaN) ?: Double.NaN
val targetLon = intent?.getDoubleExtra("lon", Double.NaN) ?: Double.NaN
val targetZoom = intent?.getDoubleExtra("zoom", 10.0) ?: 10.0
```

---

## Step 6: Build, Deploy & Test Resizing
1. Run `./gradlew assembleDebug` and `adb install -r app/build/outputs/apk/debug/app-debug.apk`.
2. Long-press your home screen on your **S22 Ultra**, **Pixel 11 Pro XL**, or **standard Pixel** emulator -> **Widgets** -> **GeoAutoMap** -> drag **GeoAutoMap Live Map** onto your home screen.
3. Long-press the placed widget and drag its resize handles from `2x2` up to `4x4` or `5x3` to verify both Compact and Expanded layouts re-render crisp maps.
