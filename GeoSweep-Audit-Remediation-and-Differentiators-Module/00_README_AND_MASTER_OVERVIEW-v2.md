# GeoSweep — Audit Remediation, Android Resources & Geospatial Differentiators (v2 Complete Handoff)

This self-contained package is built for **direct handoff to a coding agent** working on your `GeoSweep` GitHub repository and for **clean deployment to your physical phones** (Samsung Galaxy S22 Ultra, Google Pixel XL, and standard 6.1"–6.3" Pixel series) plus Android Auto.

## 1. Master Overview Table (All 18 Deliverables)

| # | Deliverable / Area | Category | Priority | Files in This Package | Key Gotcha Prevented |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **1** | Supercell v2 Adaptive Foreground | Brand / Android | **High** | `android-res/drawable/ic_launcher_foreground.xml` | Aligns live phone & Auto adaptive icon with approved 6-band NEXRAD Supercell v2 inside `66dp` safe circle |
| **2** | Consolidated `strings.xml` | Brand / UX | **High** | `android-res/values/strings.xml` | Centralizes HUD microcopy, safety modal, CarToast (<2s), attribution & accessibility labels |
| **3** | `HostValidator` Release Gating | Android Auto | **Critical** | `implementation-files/kotlin/GeoCarAppService.kt` | Play Store rejects `ALLOW_ALL_HOSTS_VALIDATOR` in release builds |
| **4** | Remove `RoutingInfo` Misuse | Android Auto | **Critical** | `implementation-files/kotlin/GeoCarAppService.kt` | Fake `0.0 km` turn-by-turn steps trigger Car App review rejection |
| **5** | Split `CarTemplateUiState` | Android Auto | **High** | `implementation-files/kotlin/GeoCarAppService.kt` | Calling `invalidate()` on every 2s GPS tick triggers host throttling |
| **6** | Shared `OkHttpClient` + DI Seam | Architecture | **Critical** | `implementation-files/kotlin/AppServicesContainer.kt` | Eliminates per-call socket/thread leaks & binds MapLibre to shared auth/telemetry |
| **7** | `MapView` Compose Lifecycle | Phone UI | **High** | `implementation-files/kotlin/MapViewLifecycleHost.kt` | Prevents black screens on resume and GL memory leaks on One UI & Pixel |
| **8** | MapLibre `11.8.0` + PMTiles Tier 1 | Offline / Tiles | **High** | `implementation-files/app-build.gradle.kts`, `AppServicesContainer.kt` | `OfflineManager` does NOT cache `pmtiles://` — store `.pmtiles` in `filesDir/basemaps/` |
| **9** | API 36 + `.debug` Suffix + `.gitignore` | Repo / Ops | **High** | `app-build.gradle.kts`, `.gitignore` | Side-by-side `GeoSweep Dev` + `GeoSweep` installs on your phone; blocks `.jks` leaks |
| **10** | Protocol Compatibility Matrix | Marketing / Docs | **Medium** | `03_MARKETING_OPS_AND_PROTOCOL_MATRIX.md` | Prevents 1-star reviews from users pasting unsupported Esri/WMS URLs |
| **11** | OSS vs. Monetization Policy | Marketing / Docs | **Medium** | `03_MARKETING_OPS_AND_PROTOCOL_MATRIX.md` | Avoids community friction on `r/gis`, `r/selfhosted`, and Show HN |
| **12** | Explicit Legend & Color-Ramp Schema | OGC / UX | **Medium** | `GeoRecipeModels.kt`, `geosweep-sample-recipe.json` | OGC `/collections` rarely embeds color ramps — explicit stops + WMS fallback |
| **13** | OGC API - EDR Corridor-Ahead & 4D | Differentiator | **High** | `OgcEdrCorridorClient.kt` | Strictly CRS84 `LINESTRING(lon lat, ...)` — never swap lat/lon |
| **14** | Cloud-Native Trio (STAC/COG/PMTiles/FGB) | Differentiator | **Roadmap** | `02_GEOSPATIAL_DIFFERENTIATORS_IMPLEMENTATION.md` | HTTP Range streaming for PMTiles/FGB; TiTiler for dynamic COG colormaps |
| **15** | Multi-Layer Temporal + Swipe Curtain | Differentiator | **Roadmap** | `02_GEOSPATIAL_DIFFERENTIATORS_IMPLEMENTATION.md` | Unified UTC master clock syncs heterogeneous cadences; swipe is phone-only |
| **16** | Zero-Friction GeoRecipe QR / Deep Links | Differentiator | **High** | `GeoRecipeModels.kt`, `geosweep-sample-recipe.json` | Automatically strips `api_key`, `token`, `key`, and `auth` before sharing |
| **17** | Zero-Cloud On-Device Geofencing | Differentiator | **High** | `LocalGeofenceEngine.kt` | Local ray-casting + Haversine preserves zero-tracker privacy guarantee |
| **18** | Scientific Provenance & Field Coords | Differentiator | **Medium** | `FieldCoordinateFormatter.kt` | 1-tap WGS84 DD, DMS, and OGC WKT `POINT(lon lat)` copy |

## 2. Quick-Start Deployment to Your Phone (S22 Ultra / Pixel XL / Standard Pixel)
1. **Extract** `GeoSweep-Audit-Remediation-and-Differentiators-Module-v2.zip` next to your local GitHub repo.
2. **Paste** `AGENT_INTEGRATION_PROMPT.md` into your coding agent so it executes Phases 1–4 and runs `./gradlew testDebugUnitTest assembleDebug`.
3. **Install Side-by-Side on Your Phone:**
   ```bash
   adb devices
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
   Because `debug` uses `applicationIdSuffix = ".debug"`, it installs as **GeoSweep Dev** without overwriting your stable release build or wiping your offline basemaps.
4. **Verify Android Auto:** On your phone, confirm **Settings → Android Auto → Version (tap 10×) → Developer settings → Unknown sources** is enabled, then connect to your car or run `adb forward tcp:5277 tcp:5277 && desktop-head-unit`.
