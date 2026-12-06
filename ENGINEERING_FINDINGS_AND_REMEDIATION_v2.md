# GeoAutoMap — Master Engineering Findings, Architectural Decisions & Remediation Guide (v2)

> **Scope:** Complete consolidated record of all **44 findings** across three assessment passes—Core Architecture & Platform Findings (**F-01** to **F-24**), Cross-Module Gap Assessment (**G-01** to **G-10**), and Deep Code-Level, Lifecycle & Concurrency Assessment (**D-01** to **D-10**)—together with the **Architectural Decisions Log** and a **Master Consolidation Agent Prompt** for merging `GeoAutoMap`, `HomeScreenWidget-Module`, and `LocationHeadingAndRangeRings-Module`.
>
> **Target Devices:** Samsung Galaxy S22 Ultra (One UI), Google Pixel 11 Pro XL, and standard Google Pixel series (6.1"–6.3" displays).

> **Workspace verification update:** With the Conda JDK 17 / Android SDK 35
> toolchain, `:app:compileDebugKotlin`, `:app:testDebugUnitTest` (25 tests), and
> `:app:assembleDebug` pass. The current debug APK is
> `app/build/outputs/apk/debug/app-debug.apk`. The app was installed and opened
> on the Android 35 `GeoAuto_API_35` emulator; Network & Cache and Offline Maps
> sheets opened, and OGC collection discovery succeeded. This does not verify
> offline-region downloads, applying a discovered layer, credential use,
> launcher widget rendering, or Android Auto host behavior.

> **Implementation status:** The original findings below document the
> assessment and target remediations, not a current list of unimplemented work.
> Phone offline-region management, network/cache diagnostics, temporal/date
> stamp controls, OGC discovery/layer management, Keystore-backed credential
> storage, and the foreground location service have since been integrated.
> Car playback/date-stamp controls and the widget are implemented but still
> require host/launcher runtime validation. Remaining limitations include
> in-memory OGC configuration, no end-to-end offline download verification, and
> an HTTP 400 from the demo EDR request during emulator testing. See `AGENTS.md`
> and `ARCHITECTURE_AND_NOTES.md` for the detailed handoff.

---

## 1. Consolidated Executive Summary Tables

### 1A. Core Architecture & Platform Findings (F-01 – F-24)

| ID | Category | Finding / Perceived Gap | Severity | Target Components | Summary of Remediation |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **F-01** | OGC Standards | **OGC API - Tiles Path Order (`{z}/{y}/{x}` vs. `{z}/{x}/{y}`)** | Critical | `LiveGeoRepository.kt`, `MainActivity.kt` | Enforce `{z}/{y}/{x}` (`tileMatrix/tileRow/tileCol`) and `WebMercatorQuad` (`EPSG:3857`) in MapLibre `TileSet` templates. |
| **F-02** | OGC Standards | **OGC API - EDR WKT Axis Order (`POINT(lon lat)`)** | Critical | `OgcEdrClient.kt` | Format WKT `coords=POINT($lon $lat)` in `CRS84` with longitude first, latitude second. |
| **F-03** | Android Auto | **Sideloaded APK Hidden on Android Auto Head Units** | Critical | Device / Manifest / `GeoCarAppService.kt` | Enable Android Auto Developer Mode -> *Unknown sources* on phone; return `ALLOW_ALL_HOSTS_VALIDATOR` for personal sideloading. |
| **F-04** | Android Auto | **Missing MapLibre Offscreen/External `Surface` Binding** | Critical | `GeoCarAppService.kt`, `CarMapRenderer.kt` | Attach a MapLibre `MapView` / renderer to `SurfaceContainer.surface` with `EGL` lifecycle guards (see **D-04** for display-context fix). |
| **F-05** | Android Auto | **Split-Screen (Coolwalk) & `stableArea` Clipping** | High | `GeoCarAppService.kt` | Listen to `onSurfaceChanged` and `onStableAreaChanged` to dynamically pad MapLibre camera and anchor overlays inside `stableArea`. |
| **F-06** | Android Auto | **Coexistence Collision with Google Maps / Waze** | High | `GeoCarAppService.kt` | Omit `NavigationManager.navigationStarted()` during passive geospatial overlay viewing so active turn-by-turn routes in other apps continue uninterrupted. |
| **F-07** | Android Auto | **Head Unit Pan, Zoom & Rotary Gesture Support** | Medium | `GeoCarAppService.kt` | Implement `SurfaceCallback.onScroll`, `onScale`, and `MapActionStrip` zoom/recenter controls. |
| **F-08** | Offline & Caching | **No Offline Basemap or Static OGC Tile Caching** | High | `OfflineCacheManager.kt`, `MainActivity.kt` | Partition layers into `OFFLINE_CACHEABLE` vs. `REALTIME_NETWORK_ONLY` and use MapLibre `OfflineManager` for bounding-box regions. |
| **F-09** | Offline & Caching | **Missing Offline MapLibre Glyphs & Sprites** | High | `app/src/main/assets/`, style JSON | Bundle fallback local PBF glyphs and sprite sheets or ensure `OfflineManager` caches remote font/sprite endpoints. |
| **F-10** | Telemetry & Stats | **No Live Network Transport or Latency Monitoring** | High | `NetworkMonitor.kt`, `OkHttp` | Use `ConnectivityManager.NetworkCallback` + `OkHttp` interceptor to track Wi-Fi/5G/VPN/Offline, metered status, latency, and session bytes. |
| **F-11** | Telemetry & Stats | **No Per-Layer Cache Hit/Miss & Disk Size Statistics** | Medium | `CacheStatsTracker.kt` | Track disk footprint (MB), cached tile count, session hit/miss ratio, and per-layer cache clearing. |
| **F-12** | Temporal Playback | **No 6-Hour Temporal Tile Playback Engine** | High | `TemporalPlaybackController.kt` | Implement a rolling 6-hour timeline with preloaded MapLibre raster layer opacity swapping (`0f` vs. active opacity) to prevent frame flicker. |
| **F-13** | UI / Visualization | **No Bottom-Left Date Stamp & Moving-Dot Timeline Chart** | High | `TemporalDateStampOverlay.kt`, `GeoCarAppService.kt` | Render a bottom-left date/time card with a Canvas line chart (`-6h` to `Now`) and smoothly animated position dot on phone and car displays. |
| **F-14** | Telemetry & Safety | **Stale-Data / Feed-Lag Indicator Missing** | Medium | `TemporalDateStampOverlay.kt` | Flag the date stamp badge amber/red when the newest frame lags wall-clock time by >20–30 minutes. |
| **F-15** | Configuration | **Hardcoded OGC Endpoints & Lack of `/collections` Discovery** | High | `OgcDiscoveryClient.kt`, `LayerManagerSheet.kt` | Query `/collections` dynamically to discover tile matrix sets and EDR parameters; add UI for layer toggling, opacity, and z-ordering. |
| **F-16** | Portability | **No JSON Config Export / Import Across Devices** | Medium | `ConfigPortabilityManager.kt` | Export/import OGC endpoints, layer presets, and unit preferences as portable JSON for S22 Ultra -> Pixel XL migration. |
| **F-17** | Security & Auth | **No Authenticated OGC Endpoint Support** | High | `AuthInterceptor.kt` | Store API keys / Bearer tokens in `EncryptedSharedPreferences` and inject headers automatically on tile and EDR requests. |
| **F-18** | OGC EDR | **Single-Scalar EDR Only (No Time-Series or Vertical `z`)** | Medium | `OgcEdrClient.kt` | Support `datetime` interval queries for 6-hour point sparklines on the phone and optional vertical `z` level parameters. |
| **F-19** | Driving UX | **No Camera Follow Modes or Stationary Bearing Lock** | High | `CameraController.kt` | Support Heading-Up vs. North-Up modes, speed-based zoom, 1-tap Recenter, and lock bearing when `speed < 2.0 m/s`. |
| **F-20** | Driving UX | **No Automatic Day / Night Basemap Switching** | High | `MainActivity.kt`, `GeoCarAppService.kt` | Observe `carContext.isDarkMode` and system dark theme to automatically switch between light and night MapLibre styles. |
| **F-21** | OS Lifecycle | **Background GPS Throttling on Screen Lock (One UI / Pixel)** | High | `GeoForegroundLocationService.kt`, `AndroidManifest.xml` | Run `FusedLocationProvider` inside a `foregroundServiceType="location"` service while active on Android Auto. |
| **F-22** | Driving UX | **Missing Colorbar Legend, Unit Conversion & Threshold Alerts** | Medium | `LegendOverlay.kt`, `UnitConverter.kt` | Display continuous raster color ramps, convert SI units (m/s, K, °C) to Imperial/Metric, and trigger `CarToast` alerts on threshold entry. |
| **F-23** | Data & Diagnostics | **No Drive Track Recording or In-App HTTP/JSON Log Inspector** | Low–Med | `TrackRecorder.kt`, `DiagnosticsLogger.kt` | Record GPS + sampled EDR values to `.geojson`/`.gpx` and retain an in-memory ring buffer of recent HTTP events. |
| **F-24** | Build & Thermal | **Debug Keystore Wipe Risk & Thermal FPS Throttling** | Medium | `app/build.gradle.kts`, `CarMapRenderer.kt` | Configure a persistent local `release.jks` signing key so upgrades preserve offline caches, and cap Car `Surface` rendering at 30 fps. |

---

### 1B. Cross-Module Integration & Gap Assessment (G-01 – G-10)

| ID | Area | Remaining Gap | Risk Level | Target Components | Summary of Decision & Remediation |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **G-01** | Cross-Module Wiring | Standalone modules (`HomeScreenWidget-Module`, `LocationHeadingAndRangeRings-Module`) are unmerged from `GeoAutoMap` | High | Whole Project / `AppServicesContainer.kt` | Consolidate into one Gradle app with a canonical `LiveGeoState` and `AppServicesContainer` shared across Phone, Car, and Widget. |
| **G-02** | Build System | Wrapper and VS Code tasks are present and a Conda JDK 17 environment is installed; Android SDK package installation and compilation remain pending | Medium | `gradle/`, `gradle.properties`, `.vscode/` | Use the Gradle 8.9 wrapper and `android.useAndroidX=true`; install/accept Android SDK 35 packages, then verify `:app:assembleDebug`. |
| **G-03** | OGC EDR | `OgcEdrClient` only parses `values.opt(0)` without `domain.axes`, units, or `null` sentinel handling | Medium–High | `OgcEdrClient.kt` | Implement full `CoverageJSON` parser reading `parameters.<key>.unit`, `domain.axes`, `null` -> `--`, and `datetime`/`z` params. |
| **G-04** | Offline Cache | Runtime-added static OGC API - Tiles overlays are not baked into pre-existing MapLibre style offline regions | High | `OfflineCacheManager.kt` | Dynamically compose offline style JSON combining basemap + enabled `OFFLINE_CACHEABLE` OGC sources before calling `OfflineManager.createOfflineRegion()`. |
| **G-05** | 6-Hour Playback | Missing server lag anchoring, non-uniform cadence handling, and HTTP 404/204 frame skipping | Medium–High | `TemporalPlaybackController.kt` | Anchor 6h window to `/collections/{id}` temporal extent when available, bound frame pool size, and skip missing frames gracefully. |
| **G-06** | Android Auto | `CarMapRenderer` `Presentation` needs an explicit `stableArea`-padded view layer for the bottom-left `-6h -> Now` timeline | Medium | `CarMapRenderer.kt`, `CarTimelineStampView.kt` | Wrap `MapView` + `CarTimelineStampView` inside a `FrameLayout` in the `Presentation` and update padding on `onStableAreaChanged`. |
| **G-07** | Home Widget | Nested click targets (`Box.clickable` + inner `Button`s) can feel cramped on compact `2x2` / `3x2` widgets | Medium | `GeoMapAppWidget.kt` | Restrict `actionStartActivity` to the top header/map region and keep bottom action buttons isolated with explicit `Spacer` padding. |
| **G-08** | Home Widget | Hardcoded `tile.openstreetmap.org` basemap risks OSM tile usage policy rate limits | Medium | `WidgetSnapshotRenderer.kt`, `WidgetViewportStore.kt` | Make widget basemap template configurable (self-hosted/OGC/MapTiler/cached) and send an identifying `User-Agent`. |
| **G-09** | Heading & Rings | No manual heading mode override (`AUTO`, `GPS_ONLY`, `COMPASS_ONLY`) or magnetometer accuracy indicator | Low–Med | `HeadingSensorFusion.kt`, HUD | Add `HeadingMode` enum and expose active source (`GPS` vs. `CMP`) + sensor accuracy status in the HUD. |
| **G-10** | Quality Assurance | No JUnit (`src/test`) or instrumentation tests for OGC URLs, WKT axis order, geodesic rings, or `CoverageJSON` | Medium | `app/src/test/java/com/geoauto/app/` | Add unit test suite covering `{z}/{y}/{x}`, `POINT(lon lat)`, `1 / 2.5 / 5 mi` ring radii, and 6h timestamp progress math. |

---

### 1C. Deep Code-Level, Lifecycle & Concurrency Assessment (D-01 – D-10)

| ID | Category | Concrete Defect / Leak | Severity | Affected File(s) | Summary of Fix |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **D-01** | Compile Bug | Jetpack Glance API mismatches: `ImageProvider(File)` and `Arrangement.spacedBy(...)` do not exist in Glance 1.1.1 | Critical | `GeoMapAppWidget.kt` | Decode PNG via `BitmapFactory.decodeFile(...)` -> `ImageProvider(bitmap)` and replace `spacedBy` with `Spacer(GlanceModifier.width(...))`. |
| **D-02** | Runtime Bug | `LocationAndRangeOverlayManager` is a singleton `object` with shared `lastRingCenterLat/Lon`, starving the second active map (Phone vs. Car) | Critical | `LocationAndRangeOverlayManager.kt` | Convert from `object` to a regular `class` instantiated once per `MapLibreMap` / `Style` lifecycle. |
| **D-03** | Lifecycle Leak | `MainActivity.kt` `MapView` lacks lifecycle forwarding (`onStart`/`onResume`/`onPause`/`onStop`/`onDestroy`) and reactive `update` wiring | Critical | `MainActivity.kt` | Attach `DisposableEffect(lifecycleOwner)` forwarding all lifecycle events and `LaunchedEffect(state)` for reactive updates. |
| **D-04** | Runtime Crash | `Presentation(context, vd.display)` from `CarAppService` can throw `BadTokenException` on API 33+, and `onSurfaceChanged` omits `virtualDisplay.resize` | High | `CarMapRenderer.kt` | Use `context.createDisplayContext(vd.display)` for `Presentation` and call `virtualDisplay?.resize(w, h, dpi)` in `onSurfaceChanged`. |
| **D-05** | Resource Leak | `LiveGeoRepository.identifyAt()` instantiates a fresh `OkHttpClient()` per call, leaking thread pools and bypassing cache | High | `LiveGeoRepository.kt`, `OgcEdrClient.kt` | Share one `OkHttpClient` singleton across `OgcEdrClient`, `WidgetSnapshotRenderer`, and MapLibre `HttpRequestUtil`. |
| **D-06** | Battery Leak | `LiveGeoRepository.startLocationUpdates()` has no `stopLocationUpdates()` or reference counting—GPS stays locked indefinitely | High | `LiveGeoRepository.kt` | Implement reference-counted `acquireLocationUpdates()` / `releaseLocationUpdates()` tied to `MainActivity` and `GeoMapCarScreen` lifecycles. |
| **D-07** | Functional Bug | Widget resize bounds (`LocalSize.current` / `OPTION_APPWIDGET_*`) are never persisted to `WidgetViewportStore`, causing aspect-ratio clipping | Medium–High | `GeoMapAppWidget.kt`, `WidgetSnapshotRenderer.kt` | Persist resized pixel dimensions in `onAppWidgetOptionsChanged` (and `provideGlance`) and trigger immediate snapshot re-render. |
| **D-08** | Performance | Sequential blocking `for (tx) for (ty)` HTTP tile downloads in `WidgetSnapshotRenderer` stall large `4x4` widgets | Medium | `WidgetSnapshotRenderer.kt` | Fetch tiles concurrently via `coroutineScope` + `async` bounded by `Semaphore(permits = 6)` on `Dispatchers.IO`. |
| **D-09** | Permissions | Missing `POST_NOTIFICATIONS` (Android 13+) and two-step `ACCESS_BACKGROUND_LOCATION` flow | Medium | `AndroidManifest.xml`, `MainActivity.kt` | Declare `POST_NOTIFICATIONS`; request foreground location first and background location only as a separate opt-in step. |
| **D-10** | OGC Interop | Unencoded ISO-8601 `datetime` colons and missing `Accept: image/png` / `f=png` on temporal OGC tile requests | Medium | `TemporalPlaybackController.kt`, `WidgetSnapshotRenderer.kt` | Build URLs with `OkHttp`'s `HttpUrl.Builder.addQueryParameter(...)` and send `Accept: image/png, image/webp`. |

---

## 2. Consolidated Architectural Decisions Log

1. **Single Unified State & Service Container (`AppServicesContainer`):** Phone (`MainActivity`), Android Auto (`GeoCarAppService`), and Home-Screen Widget (`GeoMapAppWidget`) will read from one canonical `LiveGeoState` and share one `OkHttpClient` (disk cache + `TelemetryInterceptor` + `AuthInterceptor`), `NetworkMonitor`, `CacheStatsTracker`, `TemporalPlaybackController`, `HeadingSensorFusion`, and `OfflineCacheManager`.
2. **MapLibre Native + Dual-Surface Rendering:** MapLibre Native (`org.maplibre.gl:android-sdk`) is chosen over Google Maps SDK for direct vector/raster/GeoJSON control, offline region caching, zero per-tile API fees, and external Android Auto `Surface` rendering.
3. **Android Auto Passive Coexistence:** The app declares `androidx.car.app.category.NAVIGATION` for `NavigationTemplate` `Surface` access, but intentionally omits `NavigationManager.navigationStarted()` during passive geospatial viewing so Google Maps or Waze turn-by-turn navigation can stay active simultaneously.
4. **Offscreen Tile Compositing for Home-Screen Widget:** Because Android `AppWidget`s run in the launcher process and cannot embed live OpenGL `MapView` surfaces, the resizable Jetpack Glance widget composites basemap + OGC API - Tiles (`{z}/{y}/{x}`) + geodesic range rings + blue dot/arrow onto a cached PNG (`cacheDir/widget_map_frame.png`) on `Dispatchers.IO` with zero GL contention.
5. **Hybrid Heading Sensor Fusion (`HeadingSensorFusion`):** Uses `Sensor.TYPE_ROTATION_VECTOR` compensated to True North via `GeomagneticField` when stationary/handheld (`speed < 2.0 m/s`), and switches to interference-free GPS course-over-ground (`location.bearing`) when driving (`speed >= 2.0 m/s`), with a user override (`AUTO` / `GPS_ONLY` / `COMPASS_ONLY`).
6. **True Geodesic Range Rings (`1.0 mi`, `2.5 mi`, `5.0 mi`):** Computed as 72-vertex WGS84 spherical polygons around the live GPS fix (re-generated only on `>= 25 m` movement) so distances stay accurate across all latitudes and zoom levels on Phone, Car, and Widget.
7. **Strict Offline vs. Real-Time Layer Partitioning:** Layers are classified as `OFFLINE_CACHEABLE` (basemap + select static OGC tiles, baked into dynamic offline style JSON for `OfflineManager`) vs. `REALTIME_NETWORK_ONLY` (live radar, storm tracks, OGC EDR), which degrade gracefully offline without blocking map rendering.
8. **Flicker-Free 6-Hour Temporal Playback:** Pre-creates a bounded MapLibre `RasterSource` / `RasterLayer` pool and animates via `rasterOpacity(0f -> userOpacity)` rather than mutating a single source URL, paired with a bottom-left date stamp + moving-dot `-6h -> Now` timeline chart and stale-data lag indicator.
9. **Persistent Release Keystore (`release.jks`):** Sideloaded personal installs use one persistent local release keystore so `adb install -r` upgrades across the S22 Ultra, Pixel 11 Pro XL, and standard Pixels never wipe offline tile caches or saved OGC server configs.
10. **Portable JSON Configuration:** OGC server URLs, layer presets, opacities, and unit preferences export/import as JSON via Android's Storage Access Framework for seamless device migration.

---

## 3. Detailed Core Findings & Implementation (F-01 – F-24)

### F-01: OGC API - Tiles Path Order (`{z}/{y}/{x}` vs. `{z}/{x}/{y}`)
* **Finding:** Standard XYZ tile templates use `{z}/{x}/{y}`, whereas **OGC API - Tiles** uses `.../tiles/{tileMatrixSetId}/{tileMatrix}/{tileRow}/{tileCol}` (`{z}/{y}/{x}`). MapLibre Native does not reproject raster tiles on the fly from `WorldCRS84Quad` (`EPSG:4326`).
* **Implementation:** Normalize OGC tile templates to `WebMercatorQuad` (`EPSG:3857`) and `{z}/{y}/{x}`.
```kotlin
object OgcTileUrlNormalizer {
    fun normalizeOgcTemplate(rawHref: String): String {
        return rawHref
            .replace("{tileMatrixSetId}", "WebMercatorQuad")
            .replace("{tileMatrix}", "{z}")
            .replace("{tileRow}", "{y}")
            .replace("{tileCol}", "{x}")
    }
}
```

### F-02: OGC API - EDR WKT Axis Order (`POINT(lon lat)`)
* **Finding:** Android `Location` and MapLibre `LatLng` expose `(lat, lon)`, whereas OGC EDR `CRS84` strictly expects `POINT(lon lat)`.
* **Implementation:** Centralize WKT formatting with range validation and `Locale.US` decimal formatting.
```kotlin
fun formatCrs84Point(lon: Double, lat: Double): String {
    require(lon in -180.0..180.0 && lat in -90.0..90.0) {
        "Invalid CRS84 coordinates: lon=$lon, lat=$lat"
    }
    return "POINT(%.6f %.6f)".format(java.util.Locale.US, lon, lat)
}
```

### F-03: Sideloaded APK Hidden on Android Auto Head Units
* **Finding:** Android Auto hides non-Play-Store APKs unless Developer Mode *Unknown sources* is enabled on the phone, and rejects unrecognized head unit signatures unless `HostValidator` permits them.
* **Implementation:** Enable Android Auto Developer Mode -> *Unknown sources* on each device and return `HostValidator.ALLOW_ALL_HOSTS_VALIDATOR` in `GeoCarAppService.createHostValidator()`.

### F-04: Missing MapLibre External `Surface` Binding for Android Auto
* **Finding:** `SurfaceCallback` requires an active MapLibre renderer bound to `SurfaceContainer.surface` with synchronized GL lifecycle calls. *(See **D-04** for the updated API 33+ `createDisplayContext` + `onSurfaceChanged` resize implementation.)*

### F-05: Split-Screen (Coolwalk) & `stableArea` Clipping
* **Finding:** Android Auto dynamically transitions between full-screen and Coolwalk split-screen and draws navigation cards over surface edges.
* **Implementation:** Override `onStableAreaChanged(stableArea: Rect)` to call `mapLibreMap?.setPadding(left, top, rightInset, bottomInset)` and pad custom overlays inside `stableArea`.

### F-06: Coexistence Collision with Google Maps / Waze
* **Finding:** Calling `NavigationManager.navigationStarted()` cancels active turn-by-turn routes in Google Maps or Waze.
* **Implementation:** Do not call `navigationStarted()` during passive geospatial overlay viewing.

### F-07: Head Unit Pan, Zoom & Rotary Gesture Support
* **Finding:** Head units require touch-pinch/scroll gestures and rotary-accessible zoom controls.
* **Implementation:** Wire `SurfaceCallback.onScroll` / `onScale` to `MapLibreMap.moveCamera` and add a `MapActionStrip` (`+`, `-`, Recenter) to `NavigationTemplate`.

### F-08 & F-09: Offline Basemap / Static OGC Tile Caching & Glyphs/Sprites
* **Finding:** Rural dead zones break basemap and static reference layers, and missing PBF glyphs/sprites cause road labels to vanish offline.
* **Implementation:** Classify layers via `CachePolicy` (`OFFLINE_CACHEABLE` vs. `REALTIME_NETWORK_ONLY`), use MapLibre `OfflineManager` with bounding-box `OfflineTilePyramidRegionDefinition`, and include local fallback glyphs/sprites in `app/src/main/assets/`. *(See **G-04** for dynamic offline style JSON composition.)*

### F-10 & F-11: Live Network Telemetry & Per-Layer Cache Statistics
* **Finding:** Drivers need visibility into active transport (`WIFI`, `CELLULAR`, `VPN`, `OFFLINE`), metered state, HTTP latency, session MB, and per-layer cache hit rates.
* **Implementation:** Combine `ConnectivityManager.NetworkCallback` with a shared `OkHttp` `TelemetryInterceptor` and 250 MB `okhttp3.Cache` inspecting `response.cacheResponse` vs. `response.networkResponse`.

### F-12, F-13 & F-14: 6-Hour Temporal Playback, Bottom-Left Date Stamp & Stale-Data Indicator
* **Finding:** Meteorological/satellite OGC tile layers need smooth 6-hour playback without blank-tile flashing, a bottom-left date stamp with a `-6h -> Now` moving-dot line chart, and a stale-feed warning if upstream ingestion lags >25 minutes.
* **Implementation:** Pre-create a bounded pool of MapLibre `RasterSource`/`RasterLayer` pairs and animate opacity (`0f` vs. `userOpacity`), render `TemporalDateStampOverlay` with Compose `Canvas` + `animateFloatAsState`, and flag `isStale` amber/red when `Duration.between(latestFrame, Instant.now()).toMinutes() > 25`.

### F-15, F-16, F-17 & F-18: Dynamic OGC Discovery, JSON Config Portability, Auth & Time-Series EDR
* **Finding:** Endpoints should not be hardcoded; private OGC servers require auth headers; migrating between S22 Ultra and Pixel XL needs portable config; and atmospheric EDR supports `datetime` intervals and vertical `z`.
* **Implementation:** Query `/collections?f=json` dynamically, store credentials in `EncryptedSharedPreferences` injected via `OkHttp` (`HttpRequestUtil.setOkHttpClient`), export/import JSON via Storage Access Framework, and add optional `datetime` / `z` params to `OgcEdrClient`.

### F-19, F-20, F-21, F-22, F-23 & F-24: Driving UX, Foreground Service, Alerts, Logging & Keystore
* **Finding:** Driving maps require Heading-Up/North-Up with stationary bearing lock (`< 2.0 m/s`), automatic Day/Night basemap switching (`carContext.isDarkMode`), a `foregroundServiceType="location"` service for One UI screen-lock survival, colorbar legends + SI-to-Imperial/Metric conversion + `CarToast` threshold alerts, optional `.geojson` drive logging + 50-entry HTTP log ring buffer, a persistent `release.jks` keystore, and 30 fps car thermal capping (`mapView.setMaximumFps(30)`).

---

## 4. Detailed Cross-Module Gap Assessment & Remedies (G-01 – G-10)

### G-01: Cross-Module Wiring (`AppServicesContainer`)
* **Gap:** `GeoAutoMap-v1-draft.zip`, `HomeScreenWidget-Module`, and `LocationHeadingAndRangeRings-Module` currently exist as separate trees.
* **Decision & Implementation:** Create `AppServicesContainer.kt` initialized from `GeoAutoApplication : Application()` holding singletons for `sharedHttpClient`, `networkMonitor`, `cacheStatsTracker`, `temporalPlaybackController`, `headingSensorFusion`, `offlineCacheManager`, and `liveGeoRepository`.

### G-02: Gradle Wrapper & Build Verification
* **Original gap:** The draft archive had no Gradle wrapper.
* **Workspace setup:** Added the Gradle 8.9 wrapper, `gradle.properties` with `android.useAndroidX=true`, and VS Code build/install tasks.
* **Verified:** OpenJDK 17 and Android SDK Platform 35 / Build-Tools 35.0.0 are installed and licensed in the `geoauto-android` Conda environment. `:app:compileDebugKotlin`, `:app:testDebugUnitTest` (25 tests), and `:app:assembleDebug` pass. Emulator phone-UI smoke checks were performed; Android Auto host validation remains outstanding.

### G-03: Full `CoverageJSON` Parsing & Unit Metadata
* **Gap:** `OgcEdrClient` currently reads only `ranges.<key>.values.opt(0)`.
* **Decision & Implementation:** Parse `parameters.<key>.unit.symbol` (or `label.en`), handle `null` / `NaN` as `"--"`, and preserve full time-series arrays when `datetime` is an interval (`start/end`).
```kotlin
private fun parseCoverageJsonDetailed(raw: String): String {
    val root = JSONObject(raw)
    val ranges = root.optJSONObject("ranges") ?: return "CoverageJSON received"
    val params = root.optJSONObject("parameters")
    val parts = mutableListOf<String>()
    val keys = ranges.keys()
    while (keys.hasNext()) {
        val key = keys.next()
        val values = ranges.optJSONObject(key)?.optJSONArray("values")
        val latest = if (values != null && values.length() > 0) {
            val v = values.opt(values.length() - 1)
            if (v == null || v == JSONObject.NULL) "--" else v.toString()
        } else "--"
        val unitObj = params?.optJSONObject(key)?.optJSONObject("unit")
        val symbol = unitObj?.optString("symbol")?.takeIf { it.isNotBlank() }
            ?: unitObj?.optJSONObject("symbol")?.optString("value")?.takeIf { it.isNotBlank() }
            ?: ""
        parts.add("$key: $latest${if (symbol.isNotEmpty()) " $symbol" else ""}")
    }
    return if (parts.isEmpty()) "No parameter values" else parts.joinToString(" | ")
}
```

### G-04: Offline Caching for Runtime-Added Static OGC API - Tiles Layers
* **Gap:** MapLibre `OfflineManager` caches sources declared inside the style JSON passed to `OfflineTilePyramidRegionDefinition`, not layers added imperatively later.
* **Decision & Implementation:** Before downloading an offline region, synthesize a local JSON style file in `context.filesDir/offline_styles/{regionId}.json` merging the base style JSON with all enabled `OFFLINE_CACHEABLE` OGC `RasterSource`/`VectorSource` definitions, then pass `file://...` as the `styleUrl` to `OfflineTilePyramidRegionDefinition`.

### G-05: 6-Hour Temporal Tile Preloading & Cadence Edge Cases
* **Gap:** Upstream OGC tile servers often lag wall-clock time by 5–20 minutes and may return HTTP 404/204 for individual missing frames.
* **Decision & Implementation:** Query `/collections/{id}?f=json` for `extent.temporal.interval` to anchor the latest available frame timestamp; bound the preloaded layer pool to `<= 36` frames (10–15 min cadence, or 20–30 min when `NetworkMonitor.isMetered == true`); and skip missing/errored frames smoothly during playback.

### G-06: Android Auto `stableArea` Overlay Inside `Presentation`
* **Gap:** `CarMapRenderer` renders `MapView` inside a `Presentation`, while `NavigationTemplate` does not allow arbitrary Compose widgets over the map.
* **Decision & Implementation:** Host a `FrameLayout` inside `CarMapRenderer`'s `Presentation` containing `MapView` as the base child and a lightweight custom `View` (`CarTimelineStampView`) anchored at `Gravity.BOTTOM or Gravity.START`, updating its margins whenever `onStableAreaChanged(stableArea: Rect)` fires.

### G-07: Widget Touch-Target Isolation in Jetpack Glance
* **Gap:** Outer `Box.clickable` combined with inner `Button`s can cause accidental app launches on small `2x2` widgets.
* **Decision & Implementation:** Attach `clickable(actionStartActivity(openMapIntent))` only to the top status bar and map image area, leaving the bottom interactive button bar cleanly separated.

### G-08: Configurable Widget Basemap Source (OSM Fair-Use Compliance)
* **Gap:** Hardcoding `tile.openstreetmap.org` in `WidgetSnapshotRenderer` risks rate-limiting on frequent refreshes.
* **Decision & Implementation:** Store `basemapTileTemplateUrl` in `WidgetViewportStore` / `AppConfigProfile` so users can point the widget to their own tile server, MapTiler, or OGC endpoint with a descriptive `User-Agent`.

### G-09: Heading Mode Override (`AUTO`, `GPS_ONLY`, `COMPASS_ONLY`)
* **Gap:** Magnetic phone mounts inside vehicles can perturb compass heading while stopped at traffic lights.
* **Decision & Implementation:** Add `enum class HeadingMode { AUTO, GPS_ONLY, COMPASS_ONLY }` to `HeadingSensorFusion`, track `onAccuracyChanged` (`SENSOR_STATUS_UNRELIABLE`), and display a subtle `GPS` / `CMP` indicator in the HUD.

### G-10: Automated Unit Test Suite (`src/test`)
* **Gap:** No automated tests currently verify geospatial math or OGC string formatting.
* **Decision & Implementation:** Add JUnit 4/5 tests in `app/src/test/java/com/geoauto/app/` covering `OgcTileUrlNormalizer` (`{z}/{y}/{x}`), `formatCrs84Point` (`POINT(lon lat)`), `RangeRingGeometryBuilder` (`1.0`, `2.5`, `5.0 mi` haversine distance checks), `buildSixHourTimestamps` (`progress` bounds), and `parseCoverageJsonDetailed`.

---

## 5. Detailed Deep Code-Level Assessment & Fixes (D-01 – D-10)

### D-01: Jetpack Glance API Mismatches (`GeoMapAppWidget.kt`)
* **Root Cause:** In `androidx.glance:glance-appwidget:1.1.1`, `ImageProvider` does not have a `File` overload, and `androidx.glance.layout.Arrangement` does not define `spacedBy(...)`.
* **Fix (applied and compile-verified):** Decode the cached PNG to a `Bitmap` (keeping max dimensions <= `720x540` or JPEG/PNG under ~400 KB to stay safely below the 1 MB `RemoteViews` binder ceiling), use `components.FilledButton`, resolve `GlanceAppWidgetManager` from `androidx.glance.appwidget`, and use explicit `Spacer` composables. `defaultWeight` is available only as a `RowScope`/`ColumnScope` member extension; Glance `Column` does not accept Compose's `verticalArrangement`:
```kotlin
val bitmap = remember(snapshotFile.lastModified()) {
    if (snapshotFile.exists()) android.graphics.BitmapFactory.decodeFile(snapshotFile.absolutePath) else null
}
if (bitmap != null) {
    Image(
        provider = ImageProvider(bitmap),
        contentDescription = "Real-time geospatial map",
        contentScale = ContentScale.Crop,
        modifier = GlanceModifier.fillMaxSize()
    )
}

// Replace Arrangement.spacedBy(6.dp) with explicit Spacers:
Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Button(text = "Identify", onClick = actionRunCallback<IdentifyWidgetLocationAction>())
    Spacer(modifier = GlanceModifier.width(6.dp))
    Button(text = "Refresh", onClick = actionRunCallback<RefreshWidgetMapAction>())
}
```

### D-02: Singleton State Collision in `LocationAndRangeOverlayManager`
* **Root Cause:** `LocationAndRangeOverlayManager` was declared as an `object` storing `lastRingCenterLat` / `lastRingCenterLon`. When both Phone and Android Auto maps are active, the first map updates those shared fields and draws its rings; the second map sees `movedMeters == 0f` (`< 25f`) and skips ring generation.
* **Fix:** Change `object LocationAndRangeOverlayManager` to `class LocationAndRangeOverlayManager` and instantiate one instance per `MapLibreMap` (`phoneOverlayManager` in `MainActivity` and `carOverlayManager` in `CarMapRenderer`).

### D-03: `MapView` Lifecycle Forwarding & Reactive Updates (`MainActivity.kt`)
* **Root Cause:** `MainActivity.kt` created `MapView` inside `AndroidView` without forwarding Activity lifecycle events (`onStart`/`onResume`/`onPause`/`onStop`/`onDestroy`) and without observing `LiveGeoState` changes to update layers/camera.
* **Fix:** Forward lifecycle via `DisposableEffect(lifecycleOwner)` and react to state changes via `LaunchedEffect`:
```kotlin
val lifecycleOwner = LocalLifecycleOwner.current
val mapView = remember { MapView(context) }
var mapLibreRef by remember { mutableStateOf<MapLibreMap?>(null) }
val overlayManager = remember { LocationAndRangeOverlayManager() }

DisposableEffect(lifecycleOwner, mapView) {
    val observer = LifecycleEventObserver { _, event ->
        when (event) {
            Lifecycle.Event.ON_START -> mapView.onStart()
            Lifecycle.Event.ON_RESUME -> mapView.onResume()
            Lifecycle.Event.ON_PAUSE -> mapView.onPause()
            Lifecycle.Event.ON_STOP -> mapView.onStop()
            Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
            else -> Unit
        }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
        lifecycleOwner.lifecycle.removeObserver(observer)
        mapView.onDestroy()
    }
}

LaunchedEffect(state.latitude, state.longitude, state.fusedHeadingDegrees, state.showRangeRings) {
    mapLibreRef?.getStyle { style ->
        overlayManager.updateLocationAndRings(
            style = style,
            latitude = state.latitude,
            longitude = state.longitude,
            headingDegrees = state.fusedHeadingDegrees,
            showRings = state.showRangeRings
        )
    }
}
```

### D-04: `Presentation` Display Context & `onSurfaceChanged` Resize (`CarMapRenderer.kt`)
* **Root Cause:** Creating `Presentation(carServiceContext, vd.display)` on API 33+ without a display-scoped context can throw `WindowManager.BadTokenException`, and omitting `virtualDisplay.resize(...)` in `onSurfaceChanged` stretches the map on Coolwalk split-screen transitions.
* **Fix:**
```kotlin
val displayContext = context.createDisplayContext(vd.display)
val pres = android.app.Presentation(displayContext, vd.display)
// ...
fun onSurfaceChanged(width: Int, height: Int, dpi: Int) {
    virtualDisplay?.resize(width, height, dpi)
    surfaceWidth = width
    surfaceHeight = height
}
```

### D-05: Shared `OkHttpClient` Singleton (`LiveGeoRepository.kt` & `OgcEdrClient.kt`)
* **Root Cause:** Constructing `OgcEdrClient(baseUrl = ...)` with a default `OkHttpClient()` on every `identifyAt()` call leaks connection/thread pools and bypasses HTTP disk caching.
* **Fix:** Build one `sharedHttpClient` in `AppServicesContainer` (with `Cache`, `TelemetryInterceptor`, and `AuthInterceptor`), register it with `HttpRequestUtil.setOkHttpClient(sharedHttpClient)`, and inject it into `OgcEdrClient` and `WidgetSnapshotRenderer`.

### D-06: Reference-Counted GPS & Sensor Lifecycle (`LiveGeoRepository.kt`)
* **Root Cause:** `startLocationUpdates()` never unregistered `LocationCallback`, keeping high-accuracy GPS active indefinitely after closing the app and disconnecting Android Auto.
* **Fix:**
```kotlin
private var activeConsumers = 0
private var locationCallback: LocationCallback? = null

fun acquireLocationUpdates(context: Context) {
    activeConsumers++
    if (activeConsumers == 1) {
        startInternalLocationUpdates(context.applicationContext)
        headingSensorFusion?.start()
    }
}

fun releaseLocationUpdates(context: Context) {
    activeConsumers = (activeConsumers - 1).coerceAtLeast(0)
    if (activeConsumers == 0) {
        locationCallback?.let {
            LocationServices.getFusedLocationProviderClient(context.applicationContext)
                .removeLocationUpdates(it)
        }
        locationCallback = null
        headingSensorFusion?.stop()
    }
}
```

### D-07: Persist Widget Resize Dimensions (`GeoMapAppWidgetReceiver`)
* **Root Cause:** `WidgetViewportStore.updateDimensions(...)` was never invoked when the user resized the home-screen widget.
* **Fix:** Override `onAppWidgetOptionsChanged` in `GeoMapAppWidgetReceiver`:
```kotlin
override fun onAppWidgetOptionsChanged(
    context: Context,
    appWidgetManager: android.appwidget.AppWidgetManager,
    appWidgetId: Int,
    newOptions: android.os.Bundle
) {
    super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
    val minW = newOptions.getInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250)
    val maxH = newOptions.getInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 180)
    val density = context.resources.displayMetrics.density
    val widthPx = (minW * density).toInt().coerceIn(240, 720)
    val heightPx = (maxH * density).toInt().coerceIn(180, 540)
    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
        WidgetViewportStore.updateDimensions(context, widthPx, heightPx)
        WidgetSnapshotWorker.enqueueNow(context)
    }
}
```

### D-08: Concurrent Bounded Tile Fetching (`WidgetSnapshotRenderer.kt`)
* **Root Cause:** Sequential `for (tx) for (ty)` downloads block large widgets for several seconds.
* **Fix:** Use `coroutineScope` + `Semaphore(permits = 6)` + `async(Dispatchers.IO)` to fetch tile bitmaps in parallel, then draw them onto the `Canvas` sequentially in z-order.

### D-09: Android 13–16+ Permissions (`POST_NOTIFICATIONS` & Two-Step Background Location)
* **Root Cause:** Foreground location services and alert notifications require `POST_NOTIFICATIONS` on Android 13+, and requesting `ACCESS_BACKGROUND_LOCATION` simultaneously with `ACCESS_FINE_LOCATION` is silently denied by Android.
* **Fix:** Add `<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />` to `AndroidManifest.xml`, request foreground location first, and only request `ACCESS_BACKGROUND_LOCATION` in a separate opt-in prompt when background widget tracking is enabled.

### D-10: URL-Encoded Temporal `datetime` & `Accept: image/png`
* **Root Cause:** Unencoded ISO-8601 colons (`:`) in `?datetime=...` and missing `Accept` headers can fail on strict OGC proxies.
* **Fix:** Always construct OGC tile and EDR URLs with `OkHttp`'s `HttpUrl.Builder.addQueryParameter(...)` and attach `.header("Accept", "image/png, image/webp")` on raster tile requests.

---

## 6. Historical Master Consolidation & Gap-Closure Agent Prompt

> This is the original consolidation request and checklist, retained as
> historical context. It is not a current work queue; see the workspace
> verification update at the top and the project handoff documents for current
> implementation status and outstanding runtime checks.

```markdown
# Task: Consolidate GeoAutoMap Modules & Close All 44 Findings (F-01–F-24, G-01–G-10, D-01–D-10)

## Context
Read `ENGINEERING_FINDINGS_AND_REMEDIATION_v2.md`, `ARCHITECTURE_AND_NOTES.md`, `LOCAL_DEV_CONDA_VSCODE_SETUP.md`, and the two standalone module folders (`HomeScreenWidget-Module/` and `LocationHeadingAndRangeRings-Module/`).

## Objective
Produce a single, unified, compile-ready Android project (`com.geoauto.app`) targeting JDK 17 / AGP 8.7+ / API 35 (minSdk 26) that merges all three modules and resolves every finding in `ENGINEERING_FINDINGS_AND_REMEDIATION_v2.md`.

## Execution Checklist
1. **Unify Architecture (G-01, D-05, D-06):**
   - Create `GeoAutoApplication` + `AppServicesContainer` holding one shared `OkHttpClient` (250 MB disk cache, `TelemetryInterceptor`, `AuthInterceptor`, registered via `HttpRequestUtil.setOkHttpClient`), `LiveGeoRepository` (with reference-counted `acquireLocationUpdates`/`releaseLocationUpdates`), `HeadingSensorFusion`, `NetworkMonitor`, `CacheStatsTracker`, `TemporalPlaybackController`, and `OfflineCacheManager`.
2. **Fix All Critical Compile & Lifecycle Defects (D-01 – D-04, D-07 – D-10):**
   - Fix Glance `BitmapFactory.decodeFile` + `Spacer` layout in `GeoMapAppWidget.kt` (D-01) and persist widget resize dimensions in `onAppWidgetOptionsChanged` (D-07) with bounded parallel tile fetching (`Semaphore(6)`) in `WidgetSnapshotRenderer.kt` (D-08).
   - Convert `LocationAndRangeOverlayManager` from `object` to `class` instantiated per map surface (D-02).
   - Add `DisposableEffect` lifecycle forwarding and `LaunchedEffect(state)` reactive updates to `MainActivity.kt`'s `MapView` (D-03).
   - Use `createDisplayContext(vd.display)` in `CarMapRenderer` + `virtualDisplay?.resize` in `onSurfaceChanged` + `FrameLayout` with `stableArea`-padded `CarTimelineStampView` (D-04, F-05, G-06).
   - Add `POST_NOTIFICATIONS` and two-step background location handling (D-09), plus `HttpUrl.Builder` encoding and `Accept: image/png, image/webp` headers (D-10).
3. **Close Functional Gaps (G-02 – G-05, G-07 – G-10, F-08 – F-24):**
   - Generate Gradle wrapper (`gradle/wrapper/`) and `gradle.properties` (G-02).
   - Upgrade `OgcEdrClient` to full `CoverageJSON` unit/null/interval parsing (G-03, F-18).
   - Implement dynamic offline style JSON synthesis for `OFFLINE_CACHEABLE` basemap + static OGC layers (G-04, F-08, F-09).
   - Implement 6-hour temporal playback with opacity-swapping layer pool, bottom-left date stamp + moving-dot Canvas chart, and stale-feed lag badge (F-12, F-13, F-14, G-05).
   - Make widget basemap template configurable (G-08), isolate widget click targets (G-07), and add `HeadingMode` override (`AUTO`/`GPS_ONLY`/`COMPASS_ONLY`) (G-09).
   - Add JUnit tests in `app/src/test/java/com/geoauto/app/` covering `{z}/{y}/{x}`, `POINT(lon lat)`, `1 / 2.5 / 5 mi` geodesic rings, `CoverageJSON` parsing, and 6h timeline progress (G-10).
4. **Verify Build:**
   - Run `./gradlew testDebugUnitTest assembleDebug` under JDK 17 and report any warnings or errors.
```
