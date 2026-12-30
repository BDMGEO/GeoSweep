# GeoSweep — Multi-Channel Launch Posts, Press Kit, & FAQ Bank

## 1. Platform-Native Launch Posts

### A. Hacker News (`Show HN`)
* **Title:** `Show HN: GeoSweep – Native Android & Android Auto OGC API Tiles/EDR Radar Viewer`
* **Body:**
```text
Hi HN,

I built GeoSweep, a native Kotlin + Jetpack Compose + MapLibre Native app for viewing real-time Earth observation feeds (weather radar, satellite cloud properties, and environmental telemetry) across three surfaces: smartphone, a resizable Jetpack Glance home-screen widget, and Android Auto.

Why I built it:
Most mobile weather apps lock you into a single proprietary feed, bundle ad trackers, and cancel your active Google Maps/Waze route if you open them on Android Auto. I wanted an open-standards client that speaks OGC API - Tiles (WebMercatorQuad {z}/{y}/{x}) and OGC API - EDR (CRS84 POINT(lon lat) CoverageJSON) directly—including self-hosted pygeoapi or agency endpoints.

Key technical details:
- Passive Android Auto coexistence: Uses Android for Cars MapWithContentTemplate (WEATHER category) for Surface rendering without calling navigationStarted(), so active Google Maps/Waze turn-by-turn routes keep running.
- Flicker-free 6-hour playback: Preloads a bounded pool of MapLibre RasterLayers and animates opacity rather than mutating a single source URL, paired with a bottom-left -6h -> Now timeline and STALE lag indicator.
- Hybrid heading + geodesic range rings: Fuses TYPE_ROTATION_VECTOR (declination-corrected) when stationary with GPS course-over-ground (>= 2.0 m/s) when driving, surrounded by 72-vertex WGS84 geodesic rings at 1, 2.5, and 5 miles.
- Offline basemaps + portable JSON config: Pre-cache basemaps and static OGC layers for cellular dead zones, and export/import server presets as JSON.

Happy to answer questions about MapLibre Native on Android Auto, OGC API quirks, or Jetpack Glance offscreen tile compositing!
```

---

### B. LinkedIn Build Story
```text
I built GeoSweep—a native Android and Android Auto application for streaming real-time Earth observation data (weather radar, satellite cloud properties, and atmospheric telemetry) using open geospatial standards.

Instead of relying on locked-in consumer weather feeds, GeoSweep connects directly to standard OGC API - Tiles (WebMercatorQuad) and OGC API - EDR (CoverageJSON) endpoints—whether public, agency-hosted, or self-hosted.

A few engineering highlights from the build:
• Flicker-free 6-hour temporal playback with a bottom-left -6h → Now moving-dot timeline and automatic stale-feed lag warnings
• Passive Android Auto coexistence—view live radar on your dashboard without cancelling active turn-by-turn routes in Google Maps or Waze
• True geodesic 1 mi, 2.5 mi, and 5 mi range rings paired with hybrid compass/GPS heading fusion
• Offline MapLibre basemap caching for rural cellular dead zones
• A resizable Jetpack Glance home-screen widget with offscreen Web Mercator tile compositing and 1-tap EDR point identify

Everything is designed around open standards, zero ad trackers, and portable JSON configuration.

More details at https://geosweep.app
#GIS #EarthObservation #OGC #MapLibre #AndroidAuto #Meteorology #Geospatial
```

---

### C. X / Bluesky / Mastodon (5-Part Launch Thread)
* **Post 1/5 (Attach `og-image-1200x630.png` or `geosweep-supercell-v2-animated-512x512.gif`):**
  > Built **GeoSweep** — a native Android + Android Auto app for real-time weather radar, satellite cloud properties, and open OGC environmental telemetry. Zero ads, open standards, and works on your phone, home screen, and car dash. 🧵👇
* **Post 2/5 (Attach 6-hour playback screenshot):**
  > 2/5 Watch storms and cloud decks evolve over the past 6 hours with flicker-free MapLibre layer animation. A compact bottom-left date stamp + moving-dot timeline (`-6h → Now`) flags upstream feed lag (`STALE`) automatically.
* **Post 3/5 (Attach Android Auto DHU screenshot):**
  > 3/5 On Android Auto, GeoSweep runs passively alongside Google Maps or Waze—so checking live radar or tapping *Identify* for OGC EDR values never cancels your active turn-by-turn route. Supports Coolwalk split-screen + auto Day/Night maps.
* **Post 4/5 (Attach phone map with range rings):**
  > 4/5 Built-in hybrid compass + GPS course heading arrow with true WGS84 geodesic range rings at `1 mi`, `2.5 mi`, and `5 mi`—plus offline basemap caching for rural dead zones.
* **Post 5/5 (Attach home-screen widget screenshot):**
  > 5/5 Includes a resizable Jetpack Glance home-screen widget (pan/zoom, GPS follow, 1-tap EDR identify), encrypted auth headers for private OGC servers, and JSON config export/import. Learn more: https://geosweep.app

---

### D. Community-Specific Reddit Drafts
* **`r/gis`:** Focus on open standards (`OGC API - Tiles` `{z}/{y}/{x}` vs XYZ `{z}/{x}/{y}`, `OGC API - EDR` `CRS84` `POINT(lon lat)` `CoverageJSON`, dynamic `/collections` discovery, MapLibre Native offline regions, and JSON config portability).
* **`r/meteorology`:** Focus on 6-hour flicker-free radar & satellite cloud-property loops, `-6h → Now` moving-dot timeline, automatic `STALE` feed-lag alerts, vertical `z` EDR point sampling, and true `1 / 2.5 / 5 mi` geodesic range rings.
* **`r/AndroidAuto`:** Focus on passive coexistence with Google Maps / Waze (doesn't kill active navigation), Coolwalk split-screen `stableArea` padding, automatic Day/Night basemap switching, and offline highway caching.
* **`r/selfhosted`:** Focus on connecting self-hosted `pygeoapi` / OGC tile servers over Tailscale/VPN with Android Keystore (AES-GCM) encrypted headers, live VPN/latency diagnostics, and zero third-party telemetry.

---

## 2. One-Page Press & Media Fact Sheet

| Attribute | Details |
| :--- | :--- |
| **Product Name** | **GeoSweep** |
| **Tagline** | *Real-time Earth observation on your phone, home screen, and dash.* |
| **Website & Package** | `https://geosweep.app` • Android `applicationId`: `app.geosweep` |
| **Platforms** | Android 8.0+ (API 26–36), Android Auto (`MapWithContentTemplate`, `WEATHER` category), Jetpack Glance Home-Screen Widget (`SizeMode.Responsive`, `110×110` to `250×220 dp`) |
| **Core Standards** | `OGC API - Tiles` (`WebMercatorQuad`), `OGC API - EDR` (`CoverageJSON` / `CRS84`), GeoJSON |
| **Tech Stack** | Kotlin, Jetpack Compose, MapLibre Native, Android for Cars App Library, Jetpack Glance, OkHttp, WorkManager |
| **Privacy Stance** | On-device GPS only; zero third-party ad SDKs or location brokers; optional Android Keystore credential encryption |
| **License & Brand** | **Source-Available (PolyForm Noncommercial 1.0.0)** for GeoSweep source code (`LICENSE`); built on open OGC standards and permissive open-source libraries (`THIRD_PARTY_NOTICES.md`). Commercial licensing via `support@geosweep.app`. GeoSweep name and Supercell v2 brand assets are **All Rights Reserved**. |
| **Press / Support Contact** | `support@geosweep.app` |

---

## 3. Public FAQ Bank
1. **What data sources work with GeoSweep?** Any standard `OGC API - Tiles` (`WebMercatorQuad`) or `OGC API - EDR` (`f=json`, `CoverageJSON`) endpoint—public, agency-hosted (IEM / NOAA NWS), or self-hosted (`pygeoapi`).
2. **Does GeoSweep cancel Google Maps or Waze on Android Auto?** No. GeoSweep operates as a passive geospatial viewer so active turn-by-turn navigation in other apps continues uninterrupted.
3. **Why are the range rings 1 mi, 2.5 mi, and 5 mi?** Those three concentric geodesic rings give immediate short- and mid-range storm proximity awareness across city and highway driving scales without cluttering the map.
4. **How do I move my saved servers to a new phone?** Use **Export Config JSON** to save your server URLs, layer presets, opacities, and unit preferences, then tap **Import Config JSON** on your new device.
5. **Can I use GeoSweep without an internet connection?** Yes—pre-download basemaps and static OGC layers via Offline Maps before entering cellular dead zones. Real-time radar and EDR queries pause cleanly until connectivity returns.
