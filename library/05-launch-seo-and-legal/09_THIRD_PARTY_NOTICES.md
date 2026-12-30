# GeoSweep — Open-Source Licenses & Data Attributions

GeoSweep is built with permissive open-source libraries and open geospatial standards (`OGC API - Tiles` and `OGC API - EDR`). Canonical notices live in [`THIRD_PARTY_NOTICES.md`](../../THIRD_PARTY_NOTICES.md) and [`site/notices.html`](../../site/notices.html).

> **Notice Scope:** Individual third-party open-source library licenses below govern their respective components only. GeoSweep's own application source code is **source-available** under the [PolyForm Noncommercial License 1.0.0](../../LICENSE) (commercial licensing inquiries: `support@geosweep.app`), and the GeoSweep name, Supercell v2 emblem, and brand assets are **All Rights Reserved**.

---

## 1. Open-Source Software Libraries

| Library | License | Purpose in GeoSweep |
| :--- | :--- | :--- |
| **MapLibre Native for Android** (`org.maplibre.gl:android-sdk`) | BSD-2-Clause | Native OpenGL map rendering, vector/raster tile layers, GeoJSON rings, and offline tile caching. |
| **AndroidX / Jetpack Compose / Material 3** | Apache License 2.0 | Phone UI, theming, Canvas timeline chart, and responsive layouts. |
| **Android for Cars App Library** (`androidx.car.app`) | Apache License 2.0 | Android Auto `MapWithContentTemplate` (`WEATHER` category), `SurfaceCallback`, and `ActionStrip` integration. |
| **Jetpack Glance** (`androidx.glance`) | Apache License 2.0 | Resizable interactive Android home-screen `AppWidget` (`SizeMode.Responsive`, `110×110` to `250×220 dp`). |
| **AndroidX WorkManager & DataStore** | Apache License 2.0 | Background widget snapshot scheduling and viewport persistence. |
| **OkHttp** (`com.squareup.okhttp3:okhttp`) | Apache License 2.0 | Shared HTTP/2 client, tile disk cache, latency telemetry, and auth interceptors. |
| **Kotlin Coroutines** (`kotlinx-coroutines-android`) | Apache License 2.0 | Structured concurrency for tile fetching, EDR queries, and 6-hour playback. |
| **Coil** (`io.coil-kt.coil3`, if used for animated WebP) | Apache License 2.0 | Hardware-accelerated animated WebP rendering for in-app loading/about visuals. |

---

## 2. Open Geospatial Standards & Data Provider Attributions
* **Open Geospatial Consortium (OGC):** Implements `OGC API - Tiles` (`WebMercatorQuad`) and `OGC API - Environmental Data Retrieval (EDR)` (`CoverageJSON`, `CRS84`).
* **Basemap & Environmental Feeds:** Specific data attributions apply per user-configured endpoint—for example:
  * Basemap tiles: `© OpenStreetMap contributors` (ODbL), OpenFreeMap, VersaTiles, or user-configured MapLibre style provider.
  * Meteorological & Earth observation feeds: Iowa Environmental Mesonet (IEM / ISU), NOAA / National Weather Service (NWS), or user-hosted `pygeoapi` services. GeoSweep is not affiliated with NOAA, NWS, or NASA.
