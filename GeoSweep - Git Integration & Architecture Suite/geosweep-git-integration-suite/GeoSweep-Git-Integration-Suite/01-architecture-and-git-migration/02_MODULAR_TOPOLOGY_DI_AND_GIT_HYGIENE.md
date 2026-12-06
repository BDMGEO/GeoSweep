# Modular Topology, Dependency Injection & Git Repo Hygiene

## 1. Gradle Multi-Module Architecture

Partition `app.geosweep` into strict compile boundaries so pure geospatial math and OGC parsers run in fast JVM unit tests (`./gradlew testDebugUnitTest`) with zero Android SDK dependencies:

| Module | Dependencies | Responsibilities |
| :--- | :--- | :--- |
| `:core-ogc` | Pure Kotlin, `kotlinx.serialization`, `OkHttp` | OGC API - Tiles `{z}/{y}/{x}` normalizer, OGC API - EDR (`/position`, `/corridor`, `z`, `datetime`), CoverageJSON parser, STAC/COG/FlatGeobuf models, GeoRecipe schema. |
| `:core-location` | Android SDK, Play Services Location | `HeadingSensorFusion`, WGS84 geodesic `1 / 2.5 / 5 mi` range rings, velocity-adaptive GPS intervals, local point-in-polygon geofence engine, MGRS/USNG/WKT formatters. |
| `:core-database` | Room, DataStore, AndroidX Security | Tier 1 offline `.pmtiles` / MBTiles metadata store, Tier 2 volatile cache tracker, `EncryptedSharedPreferences` credential vault, remote catalog ETag cache. |
| `:feature-map` | MapLibre Native `13.5.5`, Jetpack Compose | Phone `MapView` (`DisposableEffect` lifecycle), `TemporalDateStampOverlay`, synchronized multi-layer playback, split-screen swipe curtain, offline manager sheet, diagnostics UI. |
| `:feature-auto` | `androidx.car.app:1.7.0`, MapLibre Native | `GeoCarAppService`, `CarMapRenderer` (`createDisplayContext` + `stableArea`), passive coexistence `NavigationTemplate`, `CarToast` geofence alerts. |
| `:feature-widget` | Jetpack Glance `1.1.1`, WorkManager | Resizable `GeoMapAppWidget`, `WidgetSnapshotRenderer` (`Semaphore(6)` parallel tile fetch, `BitmapFactory` decoding), `onAppWidgetOptionsChanged` persistence. |
| `:app` | All modules | `GeoSweepApplication`, `AppServicesContainer` (DI root), `MainActivity`, build variants (`sideload` / `play`, `debug` / `release`), R8 rules. |

---

## 2. Dependency Injection Seam (Replacing `object` Singletons)

* **Why:** Hardcoded Kotlin `object` singletons (`LiveGeoRepository`, `LocationAndRangeOverlayManager`) caused cross-surface state collisions (D-02) and prevented injecting fake clocks, mock HTTP servers, or deterministic GPS tracks in tests.
* **Pattern:** Use an interface-backed `AppServicesContainer` (or Hilt `@Singleton` bindings) created once in `GeoSweepApplication.onCreate()`.
  * **Shared Singletons:** `OkHttpClient` (1 shared pool + 250 MB cache + `TelemetryInterceptor` + `AuthInterceptor` + `RateLimitInterceptor`, registered via `HttpRequestUtil.setOkHttpClient`), `NetworkMonitor`, `CacheStatsTracker`, `CatalogRepository`, `LiveGeoRepository`, `TemporalPlaybackController`, `PmtilesStorageManager`.
  * **Per-Surface Instances:** `LocationAndRangeOverlayManager` (one instance per `MapLibreMap` — never shared between Phone and Car!).

---

## 3. Git Hygiene & Side-by-Side Device Installs

1. **Side-by-Side Debug & Release (`applicationIdSuffix = ".debug"`):**
   * Keeps your stable `release`-signed `app.geosweep` (with downloaded offline basemaps and saved OGC servers) untouched on your S22 Ultra or Pixel while you sideload experimental `app.geosweep.debug` ("GeoSweep Dev") builds.
2. **Commit-1 Secrets Protection (`.gitignore`):**
   * Ignore `*.jks`, `*.keystore`, `keystore.properties`, `local.properties`, `google-services.json`, and `*.secret.json`.
   * Store release signing credentials in local `keystore.properties` (dev) and GitHub Actions Secrets (`SIGNING_KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) for tag-triggered `.aab` builds.
3. **Canonical Source of Truth:**
   * Once pushed to Git, mark the older Drive `GeoAutoMap - Android Native App Draft` code files as archived so no coding agent accidentally re-introduces `com.geoauto.app` or `targetSdk = 35`.
