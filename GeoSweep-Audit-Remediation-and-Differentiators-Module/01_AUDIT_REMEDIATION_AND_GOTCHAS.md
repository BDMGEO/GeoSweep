# 01 — Audit Remediation Specifications & Critical Gotchas

## 1. Android Auto `HostValidator` Blocker (`GeoCarAppService.kt`)
* **Problem in Draft:** `GeoCarAppService.kt` returned `HostValidator.ALLOW_ALL_HOSTS_VALIDATOR` unconditionally.
* **Gotcha:** Google Play's Car App checks typically reject production APKs/AABs that allow arbitrary hosts, even though `ALLOW_ALL_HOSTS_VALIDATOR` is required for personal sideloading and Desktop Head Unit (DHU) testing.
* **Fix:** Gate `ALLOW_ALL_HOSTS_VALIDATOR` behind `BuildConfig.DEBUG || isDebuggable`, and use `HostValidator.Builder(applicationContext).addAllowedHosts(R.array.hosts_allowlist_sample).build()` for release builds. Ensure `buildFeatures { buildConfig = true }` is enabled in `app/build.gradle.kts` (AGP 8+ disables `BuildConfig` by default).

## 2. Android Auto `RoutingInfo` Template Misuse
* **Problem in Draft:** `GeoMapCarScreen.onGetTemplate()` placed EDR telemetry strings inside `RoutingInfo` / `Step` with `Distance.create(0.0, UNIT_KILOMETERS)`.
* **Gotcha:** Google's Car App quality guidelines prohibit using turn-by-turn navigation steps for non-routing text.
* **Fix:** Use `NavigationTemplate` strictly for the map surface + `ActionStrip` / `MapActionStrip` (with `Action.PAN`). Surface EDR readings and local geofence alerts via `CarToast` or a `stableArea`-padded read-only overlay inside the `Presentation` view. Never call `NavigationManager.navigationStarted()` so passive coexistence with Google Maps / Waze remains intact.

## 3. High-Frequency `Screen.invalidate()` Storm
* **Problem in Draft:** `GeoMapCarScreen` called `invalidate()` on every `LiveGeoRepository.state` emission (every 2-second GPS tick).
* **Gotcha:** Android Auto hosts rate-limit template refreshes; continuous 0.5 Hz invalidations can cause dropped frames or host disconnects.
* **Fix:** Split state into two streams: high-frequency GPS/heading directly to the MapLibre `Surface` renderer, and low-frequency `CarTemplateUiState` collected with `.distinctUntilChanged()` before calling `invalidate()`.

## 4. Per-Call `OkHttpClient` Leak & Unbounded Auto-EDR
* **Problem in Draft:** `LiveGeoRepository.kt` instantiated `OgcEdrClient(OkHttpClient())` on every `identifyAt()` call, and auto-queried every 500 m.
* **Gotcha:** Each `OkHttpClient` creates its own dispatcher thread pool and connection pool. At highway speeds, 500 m polling fires ~1 request every 16 seconds.
* **Fix:** Create one shared `OkHttpClient` in `DefaultGeoSweepServices`, bind it to MapLibre via `HttpRequestUtil.setOkHttpClient(okHttpClient)`, and make Auto-EDR opt-in with a configurable floor (default: 2 miles or 3 minutes).

## 5. MapLibre Native `11.8.0` & PMTiles Storage Boundary
* **Gotcha:** MapLibre Native `11.7.0+` added native `pmtiles://` support, **but MapLibre's `OfflineManager` does not natively cache `pmtiles://` URLs**.
* **Fix:** Upgrade to `11.8.0+`. Store downloaded `.pmtiles` basemaps in **Tier 1 storage** (`context.filesDir/basemaps/`) so Android never auto-evicts them, and load via `pmtiles://file:///...`. Keep dynamic OGC tile HTTP caches in **Tier 2** (`context.cacheDir/ogc-http-cache/`).

## 6. `MapView` Compose Lifecycle Wiring (`MapViewLifecycleHost.kt`)
* **Gotcha:** Without forwarding `onStart()`, `onResume()`, `onPause()`, `onStop()`, and `onDestroy()`, MapLibre leaks OpenGL ES contexts and frequently renders a black screen on resume on Samsung One UI and Pixel devices.
* **Fix:** Use `MapViewLifecycleHost.kt` with `DisposableEffect` + `LifecycleEventObserver`.

## 7. Canonical Repo Unification & Side-by-Side Installs
* **Fix:** Standardize on `applicationId = "app.geosweep"`, `compileSdk = 36`, `targetSdk = 36`, `minSdk = 26` (noting Android Auto's host floor is Android 11 / API 30). Add `applicationIdSuffix = ".debug"` to the `debug` build type for side-by-side dev/release installs.
