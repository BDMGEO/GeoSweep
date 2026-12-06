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
   - Android blocks unencrypted `http://` requests by default (`CLEARTEXT communication not permitted`). If testing against a local/LAN OGC server (e.g., `pygeoapi` on Proxmox/Ubuntu), add a `network_security_config.xml` allowing cleartext for private RFC1918 / Tailscale (`100.64.0.0/10`) ranges or terminate TLS.
6. **EDR Rate-Limiting While Driving:**
   - Firing an HTTP EDR `position` request on every 1 Hz GPS tick will flood the server and drain battery. Throttle automatic vehicle EDR queries by distance moved (e.g., `>= 500 meters`) or manual action-strip trigger.
7. **Device-Specific Considerations (S22 Ultra, Pixel XL, Regular Pixel):**
   - **Samsung One UI (S22 Ultra):** Aggressive background battery optimization can kill `CarAppService` or GPS updates if the screen is off. Exempt the app from battery optimization or bind location updates inside a foreground navigation session.
   - **Screen Size & Aspect Ratio Variance:** Standard Pixel displays (~6.1"–6.3", 1080p) have narrower horizontal real estate than the S22 Ultra / Pixel XL (6.8"+, QHD+). Keep Compose HUD overlays compact using `WindowInsets` and avoid fixed pixel widths.

---

## 4. Next Steps for External Coding Agents
- [ ] Add Gradle Wrapper (`gradlew`, `gradle/wrapper/gradle-wrapper.properties`, `gradle-wrapper.jar`) or run `gradle wrapper` locally.
- [ ] Wire full `CoverageJSON` response parsing (`domain.axes`, `ranges.{param}.values`) in `OgcEdrClient.kt` so identified values render with units in both the Compose card and Android Auto `NavigationTemplate` travel/info strip.
- [ ] Connect `MapLibre` offscreen/external `Surface` rendering inside `GeoCarAppService.kt` (`SurfaceCallback`) using MapLibre's `Surface` / custom `MapRenderer` binding.
- [ ] Add dynamic OGC `/collections` discovery UI so endpoints, tile matrix sets, and EDR parameters can be switched without recompiling.
