# Third-Party Notices & Data Attributions

GeoSweep is built on open geospatial standards from the Open Geospatial Consortium (OGC) and open-source Android libraries. This document lists the software dependencies compiled into the Android application (listed in [the version catalog](gradle/libs.versions.toml) and [app build](app/build.gradle.kts) and aligned with [`site/notices.html`](site/notices.html)) alongside the attributions that apply to supported basemap and environmental data feeds.

> **Notice Scope:** Individual third-party open-source library licenses below govern their respective components only. GeoSweep's own application source code is **source-available** under the [PolyForm Noncommercial License 1.0.0](LICENSE) (commercial licensing inquiries: `support@geosweep.app`), and the GeoSweep name, Supercell v2 emblem, and brand assets are **All Rights Reserved**.

---

## 1. Android Runtime Dependencies

| Library / Component | Artifact & Version | License / Terms | Purpose in GeoSweep |
| --- | --- | --- | --- |
| **MapLibre Native for Android** | `org.maplibre.gl:android-sdk:13.9.0` | BSD-2-Clause | Native OpenGL map rendering, vector and raster tile layers, geodesic GeoJSON overlays, 16 KB page alignment, and offline region caching. |
| **AndroidX Jetpack Compose / Material 3 / Activity / Lifecycle** | Compose BOM `2026.12.00` (`ui`, `material3`, `ui-tooling-preview`), `androidx.activity:activity-compose:1.13.1`, `androidx.lifecycle:lifecycle-runtime-ktx:2.11.1`, `androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1` | Apache License 2.0 | Phone HUD, Material 3 theming, 6-hour timeline Canvas scrubber, and responsive edge-to-edge sheets. |
| **Android for Cars App Library** | `androidx.car.app:app:1.8.0`, `androidx.car.app:app-projected:1.8.0` | Apache License 2.0 | Projected Android Auto `WEATHER` category passive coexistence (`MapWithContentTemplate`, `MapController`, `SurfaceCallback`, and `ActionStrip`). |
| **Jetpack Glance** | `androidx.glance:glance-appwidget:1.2.0` | Apache License 2.0 | Resizable interactive Android home-screen `AppWidget`. |
| **AndroidX WorkManager & DataStore Preferences** | `androidx.work:work-runtime-ktx:2.12.0`, `androidx.datastore:datastore-preferences:1.3.0` | Apache License 2.0 | Background widget snapshot scheduling and local configuration persistence. |
| **Google Play Services Location (v1.0.1 only)** | `com.google.android.gms:play-services-location:21.4.0` | Google Play Services / Android SDK Terms | Fused location provider client for on-device GPS coordinates, course-over-ground, and speed. |
| **OkHttp** | `com.squareup.okhttp3:okhttp:5.5.1` | Apache License 2.0 | Shared HTTP/2 client, 250 MB tile disk cache, latency telemetry, per-host rate-limit backoff, and origin-scoped credential interceptors. |
| **Okio** | `com.squareup.okio:okio-jvm:3.18.1` | Apache License 2.0 | Buffered I/O for networking and storage. |
| **Gson** | `com.google.code.gson:gson:2.10.1` | Apache License 2.0 | JSON serialization used by MapLibre. |
| **MapLibre Turf and GeoJSON** | `org.maplibre.gl:android-sdk-turf:6.0.1`, `org.maplibre.gl:android-sdk-geojson:6.0.1` | Apache License 2.0 | Geometry calculations and data models. |
| **MapLibre Android Gestures** | `org.maplibre.gl:maplibre-android-gestures:0.0.3` | BSD | Map gesture recognition. |
| **Guava** | `com.google.guava:guava:31.1-android`, `com.google.guava:failureaccess:1.0.1` | Apache License 2.0 | Collection utilities and asynchronous task support. |
| **Timber** | `com.jakewharton.timber:timber:5.0.1` | Apache License 2.0 | Debug logging for GeoSweep and its dependencies. |
| **Java annotations** | `com.google.code.findbugs:jsr305:3.0.2`, `com.google.errorprone:error_prone_annotations:2.11.0`, `com.google.j2objc:j2objc-annotations:1.3`, `org.jspecify:jspecify:1.0.0` | Apache License 2.0 | Static analysis and nullability annotations. |
| **Checker Framework qualifiers** | `org.checkerframework:checker-qual:3.12.0` | MIT | Type annotations used by dependencies. |
| **Kotlin Coroutines** | `org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0` | Apache License 2.0 | Structured concurrency for tile fetching, OGC API - EDR queries, and 6-hour playback. |

- **Kotlin Standard Library:** `org.jetbrains.kotlin:kotlin-stdlib:2.4.21` (Apache License 2.0) — Kotlin runtime compiled into the release APK.
- **QR Configuration Import:** Delegates to an installed external QR scanner app via Android `Intent` (`com.google.zxing.client.android.SCAN`) with manual JSON paste fallback; GeoSweep does not declare or request `android.permission.CAMERA`, and no third-party camera or QR scanning SDK is bundled in `sideloadReleaseRuntimeClasspath`.

## 1.1 Browser Web App Runtime Dependencies

The no-download browser app at [`site/app/`](site/app/) vendors MapLibre GL JS `6.23.1` under the BSD-3-Clause license. The complete bundled license, including notices for upstream code, is [`site/app/vendor/LICENSE.txt`](site/app/vendor/LICENSE.txt). The browser app loads this runtime locally rather than from a third-party CDN. Basemap display includes `© OpenFreeMap`, OpenMapTiles, and `© OpenStreetMap contributors` attribution.

### Unit Test Dependencies (Not Packaged in Release APK)

| Library / Component | Artifact & Version | License / Terms | Purpose |
| --- | --- | --- | --- |
| **JUnit 4** | `junit:junit:4.13.2` | Eclipse Public License 1.0 | JVM unit testing (`testImplementation`). |
| **JSON-java (`org.json`)** | `org.json:json:20261213` | JSON License | JVM unit testing (`testImplementation`). |

---

## 2. Open Geospatial Standards

- **OGC API - Tiles:** Supports `WebMercatorQuad` tile matrix sets with `{z}/{y}/{x}` URL template ordering.
- **OGC API - Environmental Data Retrieval (OGC API - EDR):** Supports `CoverageJSON` position queries in `CRS84` using longitude-first `POINT(lon lat)` coordinates (`f=json`).

---

## 3. Basemap & Environmental Feed Attributions

Specific attributions apply depending on the basemap style, catalog preset, or user-configured server active in GeoSweep:

- **Basemap Tiles:** `© OpenFreeMap` · `© OpenStreetMap contributors` (Open Database License, ODbL), or your configured MapLibre style provider.
- **Offline reference map** — The v1.1.2 bundled boundaries archive derives from the Natural Earth coastlines, lakes, and borders in the widget data. Imported archives retain their providers’ attribution requirements.
- **Identify routing boundary:** Derived from the [U.S. Census Bureau's 2024 1:500,000 cartographic state boundary files](https://www.census.gov/geographies/mapping-files/2024/geo/carto-boundary-file.html), simplified for on-device use. This approximate boundary is not an NWS service-area map.
- **Meteorological & Earth Observation Feeds:**
  - NOAA / National Weather Service (NWS)
  - Environment and Climate Change Canada (ECCC MSC GeoMet OGC API)
  - Open-Meteo Global Surface Model (v1.0.1 only). The v1.1.2 default uses NOAA/NWS.
  - Iowa Environmental Mesonet (IEM N0Q radar and GOES-East Band 13 feeds)
  - User-hosted `pygeoapi` instances or agency OGC services configured in the app.

---

## Contact

Questions regarding third-party attributions or notices may be directed to [support@geosweep.app](mailto:support@geosweep.app).
