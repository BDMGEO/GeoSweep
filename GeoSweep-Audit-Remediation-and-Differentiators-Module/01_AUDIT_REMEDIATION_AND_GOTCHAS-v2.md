# 01 — Audit Remediation Specifications, Gotchas & Device Verification (v2)

## 1. Android Auto `HostValidator` Blocker (`GeoCarAppService.kt`)
* **What Was Broken:** `GeoCarAppService.kt` unconditionally returned `HostValidator.ALLOW_ALL_HOSTS_VALIDATOR`.
* **Why It Fails:** Google Play rejects production Android Auto builds that allow arbitrary hosts. Conversely, removing it breaks personal ADB sideloading and Desktop Head Unit (DHU) testing.
* **Exact Fix:**
  1. Enable `buildFeatures { buildConfig = true }` in `app/build.gradle.kts` (AGP 8+ disables it by default).
  2. In `GeoCarAppService.createHostValidator()`, return `ALLOW_ALL_HOSTS_VALIDATOR` ONLY when `BuildConfig.DEBUG || isDebuggable`.
  3. For `release`, return `HostValidator.Builder(applicationContext).addAllowedHosts(R.array.hosts_allowlist_sample).build()`.

## 2. Android Auto `RoutingInfo` Template Misuse
* **What Was Broken:** `GeoMapCarScreen.onGetTemplate()` placed EDR telemetry strings inside `RoutingInfo` / `Step` with `Distance.create(0.0, UNIT_KILOMETERS)`.
* **Why It Fails:** Google's Car App Quality review rejects non-routing telemetry placed inside turn-by-turn navigation steps.
* **Exact Fix:** Use `NavigationTemplate` solely for the MapLibre `Surface`, `ActionStrip` (Play/Pause 6h, Identify), and `MapActionStrip` (`Action.PAN`). Show EDR results and geofence proximity alerts via `CarToast` (readable in < 2 seconds) or a `stableArea`-padded read-only overlay inside the `Presentation` view. Never invoke `NavigationManager.navigationStarted()` during passive viewing so Google Maps / Waze routes continue undisturbed.

## 3. High-Frequency `Screen.invalidate()` Storm
* **What Was Broken:** `GeoMapCarScreen` called `invalidate()` on every 2-second GPS emission.
* **Why It Fails:** Android Auto hosts throttle rapid template refreshes, causing frame drops or disconnects.
* **Exact Fix:** Split state into two streams:
  * **High-Frequency Stream (2s GPS/Heading):** Consumed directly by `CarMapRenderer` to move the blue dot, heading arrow, and geodesic range rings on the OpenGL Surface.
  * **Low-Frequency `CarTemplateUiState`:** Collected with `.distinctUntilChanged()` so `invalidate()` only fires when `isOffline`, `isPlaying6h`, `lastEdrSummary`, or `activeGeofenceAlert` changes.

## 4. Per-Call `OkHttpClient` Leak & Unbounded Auto-EDR (`AppServicesContainer.kt`)
* **What Was Broken:** `LiveGeoRepository.kt` created a new `OgcEdrClient(OkHttpClient())` on every `identifyAt()` call and auto-queried every 500 m.
* **Why It Fails:** Each `OkHttpClient` spawns its own thread pool and connection pool. At 70 mph, 500 m fires ~1 HTTP request every 16 seconds.
* **Exact Fix:** Instantiate ONE `DefaultGeoSweepServices` in `Application.onCreate()`, inject `services.okHttpClient` everywhere, call `HttpRequestUtil.setOkHttpClient(okHttpClient)` so MapLibre shares the same HTTP/2 pool + auth/telemetry interceptors, and make Auto-EDR **opt-in** with a floor of `>= 2 miles` or `>= 3 minutes`.

## 5. MapLibre `11.8.0` & Tiered PMTiles Storage
* **Gotcha:** MapLibre Native `11.7.0+` supports `pmtiles://`, **but `OfflineManager` does NOT cache `pmtiles://` sources**.
* **Exact Fix:** Upgrade to `11.8.0`. Save user-downloaded `.pmtiles` files in **Tier 1** (`context.filesDir/basemaps/`) so Android never evicts them under low-storage pressure, and load them via `pmtiles://file:///...`. Keep dynamic OGC tile HTTP caches in **Tier 2** (`context.cacheDir/ogc-http-cache/`, 150 MB LRU).

## 6. `MapView` Compose Lifecycle Wiring (`MapViewLifecycleHost.kt`)
* **Gotcha:** Missing `onStart/onResume/onPause/onStop/onDestroy` forwarding inside `AndroidView` causes black screens after unlocking the phone and OpenGL context leaks on Samsung One UI (S22 Ultra) and Pixel devices.
* **Exact Fix:** Drop in `MapViewLifecycleHost.kt` with `DisposableEffect` + `LifecycleEventObserver`.

## 7. Phone Hardware Verification Checklist (S22 Ultra, Pixel XL, Standard Pixel)
* **Samsung S22 Ultra (One UI):** Exempt **GeoSweep Dev** from *Sleeping / Deep Sleeping Apps* so Glance widget workers and Android Auto `CarAppService` survive screen-off driving.
* **Standard Pixel (6.1"–6.3"):** Confirm `Modifier.safeDrawingPadding()` keeps the bottom-left `-6h → Now` timeline card (`190–240dp` max width) clear of gesture navigation pills and bottom HUD cards.
* **Adaptive Icon Check:** Verify `ic_launcher_foreground.xml` (Supercell v2) shows all 6 stepped NEXRAD bands cleanly inside both One UI squircle and Pixel circular masks without clipping.
