# GeoAutoMap — Architecture Decisions, Gotchas & Agent Handoff Notes

## 1. Project Overview & Goals
- **Objective:** Build a native Android mapping application (`com.geoauto.app`) that renders real-time geospatial data (vector/raster tiles via **OGC API - Tiles**, live GPS tracking, and point-identify telemetry via **OGC API - EDR**) on both a smartphone screen (Jetpack Compose + MapLibre Native) and an **Android Auto** head unit (`androidx.car.app` `NavigationTemplate`).
- **Target Devices:**
  - **Samsung Galaxy S22 Ultra** (current primary device; high-DPI WQHD+ display, Snapdragon/Exynos, Android 14/15/16)
  - **Google Pixel 11 Pro XL** (upcoming upgrade; large LTPO OLED display, Tensor G6, Android 16/17)
  - **Regular Google Pixel Series** (e.g., Pixel 8/9/10/11 standard non-XL form factors; smaller 6.1"–6.3" screens requiring responsive Compose layouts and safe Android Auto DPI scaling)
- **Deployment Model:** Local build via Gradle/ADB sideloading onto personal devices (no Google Play Store submission required).

---

## 2. Core Architectural Decisions

| Layer | Choice | Rationale |
| :--- | :--- | :--- |
| **Phone UI** | Jetpack Compose + `AndroidView` wrapping MapLibre `MapView` | Modern declarative UI; cleanly handles portrait/landscape transitions across standard Pixel and XL/Ultra screen sizes. |
| **Car UI** | Android for Cars App Library (`androidx.car.app:app`) with `NavigationTemplate` | Google strictly prohibits mirroring arbitrary Compose screens to Android Auto. Only `androidx.car.app.category.NAVIGATION` apps can draw onto a car-hosted `Surface` via `SurfaceCallback`. |
| **Map Rendering Engine** | **MapLibre Native for Android** (`org.maplibre.gl:android-sdk`) | Open-source, zero per-tile API fees, direct control over `RasterSource`, `VectorSource`, and `GeoJsonSource`, and supports rendering onto an external Android Auto `Surface`. |
| **Reactive Data Pipeline** | Kotlin Coroutines + `StateFlow` | Shared singleton/repository streams (`LiveGeoRepository`) feed both `MainActivity` (phone) and `GeoCarAppService` (car) simultaneously without duplicate polling. |
| **OGC API - Tiles** | Templated `RasterSource` / `VectorSource` (`WebMercatorQuad`) | Directly consumes OGC tile matrices without middleware reprojection. |
| **OGC API - EDR** | `OkHttp` querying `/collections/{id}/position` | Performs both interactive tap-identify on the phone and distance-throttled "under-vehicle" identify while driving on Android Auto. |

---

## 3. Critical Bugs, Gotchas & Platform Constraints Found

1. **OGC API - Tiles Axis/Path Order (`{z}/{y}/{x}` vs `{z}/{x}/{y}`):**
   - Standard XYZ tile servers use `{z}/{x}/{y}` (`zoom/col/row`).
   - **OGC API - Tiles** defines paths as `.../tiles/{tileMatrixSetId}/{tileMatrix}/{tileRow}/{tileCol}`, which corresponds to **`{z}/{y}/{x}`** (`row` before `col`).
   - **Fix:** Always configure MapLibre `TileSet` templates with `{z}/{y}/{x}` when targeting OGC API - Tiles endpoints, and enforce `WebMercatorQuad` (`EPSG:3857`) so MapLibre does not attempt unsupported on-the-fly raster reprojection from `WorldCRS84Quad` (`EPSG:4326`).
2. **OGC API - EDR WKT Coordinate Order (`POINT(lon lat)`):**
   - OGC EDR `coords=POINT(x y)` in `CRS84` strictly requires **longitude first, latitude second**.
   - Android `Location` and MapLibre `LatLng` expose `latitude` first. Swapping them silently queries the wrong hemisphere or triggers HTTP 400 out-of-bounds errors.
3. **Android Auto Sideloading Hidden by Default:**
   - Apps installed via `adb install` will **not** appear on Android Auto unless **Unknown sources** is enabled in Android Auto Developer Settings on the phone (Settings -> Android Auto -> tap Version 10 times -> 3-dot menu -> Developer settings -> check *Unknown sources*).
4. **Android Auto `Surface` Lifecycle & DPI Scaling:**
   - The car head unit creates, resizes, and destroys the `Surface` independently of `MainActivity`. `SurfaceCallback` must safely initialize `MapRenderer` / `MapLibre` on `onSurfaceAvailable`, handle `onSurfaceChanged(width, height)`, and tear down GL resources on `onSurfaceDestroyed` to avoid `EGL_BAD_SURFACE` crashes.
   - Use `SurfaceContainer.dpi` to scale map symbols and text legibly across compact dashboard screens and widescreen head units.
5. **Android Cleartext HTTP & Local/Tailscale Endpoints:**
   - Android blocks unencrypted `http://` requests by default (`CLEARTEXT communication not permitted`). The app now keeps cleartext disabled by default and allows only emulator loopback (`localhost`, `10.0.2.2`). Use HTTPS for LAN/Tailscale OGC servers; add a narrowly scoped exact development hostname only when necessary.
6. **EDR Rate-Limiting While Driving:**
   - Firing an HTTP EDR `position` request on every 1 Hz GPS tick will flood the server and drain battery. Throttle automatic vehicle EDR queries by distance moved (e.g., `>= 500 meters`) or manual action-strip trigger.
7. **Device-Specific Considerations (S22 Ultra, Pixel XL, Regular Pixel):**
   - **Samsung One UI (S22 Ultra):** Aggressive background battery optimization can kill `CarAppService` or GPS updates if the screen is off. Exempt the app from battery optimization or bind location updates inside a foreground navigation session.
   - **Screen Size & Aspect Ratio Variance:** Standard Pixel displays (~6.1"–6.3", 1080p) have narrower horizontal real estate than the S22 Ultra / Pixel XL (6.8"+, QHD+). Keep Compose HUD overlays compact using `WindowInsets` and avoid fixed pixel widths.

---

## 4. Verified Status & Next Steps for External Coding Agents

- [x] Add the Gradle 8.9 wrapper, AndroidX Gradle settings, VS Code tasks, and
  Conda JDK 17 / Android SDK 35 setup.
- [x] Verify `:app:compileDebugKotlin`, `:app:testDebugUnitTest` (25 tests), and
  `:app:assembleDebug`; the debug APK is
  `app/build/outputs/apk/debug/app-debug.apk`.
- [x] Parse `CoverageJSON` axes, parameter units, range arrays, and missing
  values in `OgcEdrClient.kt`.
- [x] Implement the Android Auto `CarMapRenderer` surface / `Presentation`
  lifecycle and stable-area layout; runtime validation on an actual car host is
  still required.
- [x] Expose offline-region management and network/cache diagnostics in the
  phone UI. The offline sheet opened on emulator; region downloading and
  offline rendering have not been tested.
- [x] Add OGC `/collections` discovery and layer-management UI. Collection
  discovery succeeded on emulator; map application of a configured layer still
  needs end-to-end verification.
- [x] Add phone temporal playback/date-stamp UI and car playback/date-stamp
  controls. Car behavior and phone/car state synchronization need Android Auto
  host validation.
- [x] Add Android Keystore-backed AES-GCM credential storage/UI and connect
  origin-scoped credentials to OGC requests. Runtime credential use has not
  been exercised on emulator.
- [x] Add a non-exported location foreground service and connect it to the car
  screen lifecycle. Validate service startup, notification, and location
  behavior with an Android Auto host before relying on it.
- [x] Integrate the home-screen widget with configurable basemap, bounded tile
  fetching, heading, and range-ring rendering. Launcher runtime validation
  remains outstanding.
- [x] Run `:app:compileDebugKotlin`, `:app:testDebugUnitTest` (25 tests), and
  `:app:assembleDebug` successfully with JDK 17 / Android SDK 35.
- [x] Install and launch the app on the Android 35 `GeoAuto_API_35` emulator;
  open the Network & Cache and Offline Maps sheets and confirm OGC collection
  discovery.

The emulator smoke test fixed an initialization-order crash: initialize
MapLibre with `MapLibre.getInstance(this)` before registering the shared OkHttp
client with `HttpRequestUtil.setOkHttpClient(...)` in `GeoAutoApplication`.
The demo EDR request returned HTTP 400 during smoke testing and the app surfaced
the error; investigate the demo request if that endpoint is expected to work.
OGC endpoint/layer configuration is currently in memory only. Do not claim
Android Auto rendering, car playback, location-service behavior, offline-region
downloads, or widget rendering were runtime-verified.
