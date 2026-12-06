# Master Agent Integration Prompt — GeoSweep Audit Remediation & Differentiators

Copy and paste the prompt below directly into your coding agent alongside your `GeoSweep` GitHub repository and this `GeoSweep-Audit-Remediation-and-Differentiators-Module/` folder.

---

```markdown
# Task: Integrate GeoSweep Audit Remediations, Differentiators & Web Visual Components

## Context
Inspect the current `GeoSweep` Android GitHub repository and read all files inside `GeoSweep-Audit-Remediation-and-Differentiators-Module/`:
- `00_README_AND_MASTER_OVERVIEW.md`
- `01_AUDIT_REMEDIATION_AND_GOTCHAS.md`
- `02_GEOSPATIAL_DIFFERENTIATORS_IMPLEMENTATION.md`
- `03_MARKETING_OPS_AND_PROTOCOL_MATRIX.md`
- `implementation-files/` (Gradle, `.gitignore`, Kotlin modules, sample GeoRecipe JSON)
- `visual-assets/` (Python generator, PNG/SVG/WebP diagrams, and Shadow DOM Web Components)

## Step-by-Step Integration Requirements

### Phase 1: Repo Hygiene, Gradle & DI Seam
1. Merge `implementation-files/.gitignore` into the repository root `.gitignore` so signing keystores (`*.jks`, `keystore.properties`) and OGC secrets can never be committed.
2. Update `app/build.gradle.kts` to match `implementation-files/app-build.gradle.kts`:
   - `namespace = "app.geosweep"`, `applicationId = "app.geosweep"`, `compileSdk = 36`, `targetSdk = 36`, `minSdk = 26`.
   - Enable `buildFeatures { compose = true; buildConfig = true }`.
   - Add `applicationIdSuffix = ".debug"` and `resValue("string", "app_name", "GeoSweep Dev")` to `debug` buildType.
   - Upgrade MapLibre Native to `org.maplibre.gl:android-sdk:11.8.0` (for native `pmtiles://`).
3. Integrate `implementation-files/kotlin/AppServicesContainer.kt` into `Application.onCreate()` so a single shared `OkHttpClient` is injected into all OGC clients AND bound to MapLibre via `HttpRequestUtil.setOkHttpClient(...)`. Remove any per-call `OkHttpClient()` instantiations.

### Phase 2: Android Auto Compliance & Compose Lifecycle Fixes
4. Update `GeoCarAppService.kt` using `implementation-files/kotlin/GeoCarAppService.kt`:
   - Gate `HostValidator.ALLOW_ALL_HOSTS_VALIDATOR` behind `BuildConfig.DEBUG || isDebuggable`; use `R.array.hosts_allowlist_sample` in release builds.
   - Remove any `RoutingInfo` / `Step(0.0 km)` misuse; keep `NavigationTemplate` passive (never call `navigationStarted()`).
   - Split state streams so 2s GPS updates go directly to the MapLibre `Surface` and `Screen.invalidate()` only runs on `CarTemplateUiState` changes via `.distinctUntilChanged()`.
5. Replace raw `MapView` instantiation in `MainActivity.kt` with `implementation-files/kotlin/MapViewLifecycleHost.kt` so `onStart/onResume/onPause/onStop/onDestroy` are properly forwarded.

### Phase 3: Geospatial Differentiators (v1.0 Core)
6. Integrate `OgcEdrCorridorClient.kt` (strictly CRS84 `LINESTRING(lon lat, ...)`) and wire optional `z` vertical level selection.
7. Integrate `GeoRecipeModels.kt`, register the `geosweep://import` intent filter in `AndroidManifest.xml`, and bundle `presets/geosweep-sample-recipe.json` into `app/src/main/assets/presets/`.
8. Integrate `LocalGeofenceEngine.kt` to evaluate loaded warning polygons on-device and surface proximity alerts via `CarTemplateUiState.activeGeofenceAlert` (`CarToast`).
9. Integrate `FieldCoordinateFormatter.kt` into the phone map tap / provenance sheet for 1-tap WGS84 DD, DMS, and OGC WKT `POINT(lon lat)` copy.

### Phase 4: Docs & Web Components
10. Copy `03_MARKETING_OPS_AND_PROTOCOL_MATRIX.md`'s Protocol Compatibility Matrix into `README.md`.
11. Copy `visual-assets/` (including `generate_audit_and_feature_visuals.py`, all `.png`, `.svg`, `.webp`, and `geosweep-visual-components.js`) into `docs/assets/` (and `geosweep-website/` if present).

## Verification & Acceptance Criteria
- Run `./gradlew testDebugUnitTest assembleDebug` under JDK 17 with zero errors.
- Add unit tests verifying:
  1. `OgcEdrCorridorClient` formats WKT `LINESTRING` with longitude first, latitude second.
  2. `GeoRecipeCodec.exportSanitizedJson()` strips `api_key` and `token` query parameters.
  3. `LocalGeofenceEngine.evaluate()` accurately detects inside-polygon and nearest-vertex distance/bearing.
  4. `FieldCoordinateFormatter.toOgcWkt()` outputs `POINT(lon lat)`.
- Confirm `BuildConfig.DEBUG` gating in `GeoCarAppService.kt` compiles cleanly for both `assembleDebug` and `assembleRelease` (unsigned dry-run).
```
