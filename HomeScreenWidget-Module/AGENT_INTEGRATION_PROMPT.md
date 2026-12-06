# Task: Integrate HomeScreenWidget-Module into GeoAutoMap & Wire Cross-Process State

## Context
Read `ARCHITECTURE_AND_NOTES.md`, `ENGINEERING_FINDINGS_AND_REMEDIATION.md`, and the standalone module files inside `HomeScreenWidget-Module/`:
- `HomeScreenWidget-Module/WIDGET_DOCUMENTATION.md`
- `HomeScreenWidget-Module/WIDGET_INTEGRATION_INSTRUCTIONS.md`
- `HomeScreenWidget-Module/app/src/main/java/com/geoauto/app/widget/WidgetViewportStore.kt`
- `HomeScreenWidget-Module/app/src/main/java/com/geoauto/app/widget/WidgetSnapshotRenderer.kt`
- `HomeScreenWidget-Module/app/src/main/java/com/geoauto/app/widget/WidgetSnapshotWorker.kt`
- `HomeScreenWidget-Module/app/src/main/java/com/geoauto/app/widget/GeoMapAppWidget.kt`
- `HomeScreenWidget-Module/app/src/main/res/xml/geo_map_widget_info.xml`
- `HomeScreenWidget-Module/app/src/main/res/values/widget_strings.xml`

## Objective
Integrate the resizable, interactive Jetpack Glance home-screen widget into the main `GeoAutoMap` project (`com.geoauto.app`) and connect it cleanly to the existing geospatial, caching, telemetry, and playback pipelines so the phone app, Android Auto head unit, and home-screen widget share one unified source of truth.

## Integration Requirements

1. **Project & Manifest Wiring:**
   - Copy all Kotlin and XML files from `HomeScreenWidget-Module/app/src/main/` into `GeoAutoMap/app/src/main/`.
   - Add `androidx.glance:glance-appwidget:1.1.1`, `androidx.glance:glance-material3:1.1.1`, `androidx.work:work-runtime-ktx:2.9.1`, and `androidx.datastore:datastore-preferences:1.1.1` to `app/build.gradle.kts`.
   - Register `GeoMapAppWidgetReceiver` with `APPWIDGET_UPDATE` and `@xml/geo_map_widget_info` in `AndroidManifest.xml`.

2. **Connect to `LiveGeoRepository` & `OgcEdrClient`:**
   - Store an application `Context` reference safely in `LiveGeoRepository.init(context)` (or `GeoAutoApplication`).
   - Whenever `LiveGeoRepository.identifyAt(lon, lat)` completes (whether triggered from the phone UI, Android Auto `Identify Here`, or the widget's `Identify` button), invoke `GeoMapAppWidget().updateAll(appContext)` so the widget displays the latest EDR values immediately.
   - When `LocationCallback` receives a GPS fix displaced `>= 150 meters` from the last widget render and `WidgetViewportStore` has `followGps = true`, update the widget's center coordinates and trigger `WidgetSnapshotWorker.enqueueNow(appContext)`.
   - Add a **Follow GPS** toggle button to the widget's expanded control bar so after panning N/S/E/W manually on the home screen, the user can snap the widget back to live GPS tracking.

3. **Connect to Shared `OkHttpClient`, Cache Stats & Offline Tiles:**
   - Inject the app's shared `OkHttpClient` (with disk `Cache`, `TelemetryInterceptor`, and `AuthInterceptor` from `ENGINEERING_FINDINGS_AND_REMEDIATION.md` F-10/F-11/F-17) into `WidgetSnapshotRenderer` so widget tile fetches benefit from disk caching, report hits/misses to `CacheStatsTracker`, and authenticate against private OGC endpoints.
   - Ensure `WidgetSnapshotRenderer` respects **OGC API - Tiles** `{z}/{y}/{x}` (`WebMercatorQuad`) path ordering and renders all currently enabled `MapLayerConfig` overlays in z-order with their configured opacities.

4. **Connect to 6-Hour Temporal Playback & Stale-Data Indicator:**
   - If `TemporalPlaybackController` has an active timestamped layer, render the latest frame timestamp (or active playback timestamp) and stale-data badge (`LIVE` vs `STALE`) in the widget's top status bar or bottom-left corner of the rendered snapshot bitmap.

5. **Deep-Link Handling in `MainActivity.kt`:**
   - Read `lat`, `lon`, and `zoom` extras from `intent` in `MainActivity.onCreate` / `onNewIntent` so tapping the widget map opens the full MapLibre view centered on the exact widget viewport.

6. **Verification:**
   - Update `ARCHITECTURE_AND_NOTES.md` documenting the Glance widget architecture, `DataStore` state flow, and `WorkManager` refresh schedule.
   - Build cleanly with `./gradlew assembleDebug` using JDK 17 and verify widget resizing across both `Pixel_Standard_API35` and `Pixel_XL_Ultra_API35` AVDs.
