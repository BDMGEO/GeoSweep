# Third-Party Notices & Data Attributions

GeoSweep is built on open geospatial standards from the Open Geospatial Consortium (OGC) and open-source Android libraries. This document lists the software dependencies compiled into the Android application (verified against [`app/build.gradle.kts`](app/build.gradle.kts) and aligned with [`site/notices.html`](site/notices.html)) alongside the attributions that apply to supported basemap and environmental data feeds.

> **Notice Scope:** Individual third-party library licenses below govern their respective components. Listing third-party dependencies here does not grant an open-source license to the GeoSweep application repository itself. Product licensing and distribution terms remain undecided and are tracked in [`library/05-launch-seo-and-legal/10_PROTOCOL_COMPATIBILITY_AND_ROADMAP.md`](library/05-launch-seo-and-legal/10_PROTOCOL_COMPATIBILITY_AND_ROADMAP.md).

---

## 1. Android Runtime Dependencies

| Library / Component | Artifact & Version | License / Terms | Purpose in GeoSweep |
| --- | --- | --- | --- |
| **MapLibre Native for Android** | `org.maplibre.gl:android-sdk:11.5.2` | BSD-2-Clause | Native OpenGL map rendering, vector and raster tile layers, geodesic GeoJSON overlays, and offline region caching. |
| **AndroidX Jetpack Compose / Material 3 / Activity / Lifecycle** | Compose BOM `2024.10.01` (`ui`, `material3`, `ui-tooling-preview`), `androidx.activity:activity-compose:1.9.3`, `androidx.lifecycle:lifecycle-runtime-ktx:2.8.7`, `androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7` | Apache License 2.0 | Phone HUD, Material 3 theming, 6-hour timeline Canvas scrubber, and responsive edge-to-edge sheets. |
| **Android for Cars App Library** | `androidx.car.app:app:1.4.0`, `androidx.car.app:app-projected:1.4.0` | Apache License 2.0 | Projected Android Auto `NavigationTemplate`, `SurfaceCallback`, and `ActionStrip` integration. |
| **Jetpack Glance** | `androidx.glance:glance-appwidget:1.1.1`, `androidx.glance:glance-material3:1.1.1` | Apache License 2.0 | Resizable interactive Android home-screen `AppWidget`. |
| **AndroidX WorkManager & DataStore Preferences** | `androidx.work:work-runtime-ktx:2.9.1`, `androidx.datastore:datastore-preferences:1.1.1` | Apache License 2.0 | Background widget snapshot scheduling and local configuration persistence. |
| **Google Play Services Location** | `com.google.android.gms:play-services-location:21.3.0` | Google Play Services / Android SDK Terms | Fused location provider client for on-device GPS coordinates, course-over-ground, and speed. |
| **OkHttp** | `com.squareup.okhttp3:okhttp:4.12.0` | Apache License 2.0 | Shared HTTP/2 client, 250 MB tile disk cache, latency telemetry, per-host rate-limit backoff, and origin-scoped credential interceptors. |
| **Kotlin Coroutines** | `org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0` | Apache License 2.0 | Structured concurrency for tile fetching, OGC API - EDR queries, and 6-hour playback. |

### Unit Test Dependencies (Not Packaged in Release APK)

| Library / Component | Artifact & Version | License / Terms | Purpose |
| --- | --- | --- | --- |
| **JUnit 4** | `junit:junit:4.13.2` | Eclipse Public License 1.0 | JVM unit testing (`testImplementation`). |
| **JSON-java (`org.json`)** | `org.json:json:20240303` | JSON License | JVM unit testing (`testImplementation`). |

---

## 2. Open Geospatial Standards

- **OGC API - Tiles:** Supports `WebMercatorQuad` tile matrix sets with `{z}/{y}/{x}` URL template ordering.
- **OGC API - Environmental Data Retrieval (OGC API - EDR):** Supports `CoverageJSON` position queries in `CRS84` using longitude-first `POINT(lon lat)` coordinates (with `f=json` on the configured `pygeoapi` demo endpoint).

---

## 3. Basemap & Environmental Feed Attributions

Specific attributions apply depending on the basemap style, catalog preset, or user-configured server active in GeoSweep:

- **Basemap Tiles:** `© OpenFreeMap` · `© OpenStreetMap contributors` (Open Database License, ODbL), or your configured MapLibre style provider.
- **Meteorological & Earth Observation Feeds:**
  - NOAA / National Weather Service (NWS)
  - NASA SatCORPS (`cloud_eff_particle_size` raster preset and freshness API)
  - Iowa Environmental Mesonet (IEM N0Q radar WMS-T archive and live feed)
  - User-hosted `pygeoapi` instances or agency OGC services configured in the app.

---

## Contact

Questions regarding third-party attributions or notices may be directed to [support@geosweep.app](mailto:support@geosweep.app).
