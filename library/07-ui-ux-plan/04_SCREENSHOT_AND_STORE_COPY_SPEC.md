# GeoSweep Real Screenshot Specs & Reconciled Store/Web Copy

All visual specs and copy below are aligned with **GeoSweep v1.0.0** (`app.geosweep`), `docs/implementation-status.md`, and the real captures in [`screenshots/`](./screenshots/). Zero placeholder graphics or unverified claims.

---

## 1. Graphic & Screenshot Specifications (Google Play 2026 Compliant)

| Asset | Exact Dimensions | Format & Alpha Rules | Source File / Status |
| :--- | :---: | :--- | :--- |
| **Play Store App Icon** | `512 × 512 px` | 32-bit PNG, full opaque square, `<= 1024 KB` | `library/01-brand-and-icons/geosweep-supercell-v2-icon-512x512.png` (Verified) |
| **Feature Graphic** | `1024 × 500 px` | **24-bit RGB PNG (NO alpha)** or JPEG | `library/01-brand-and-icons/geosweep-supercell-v2-feature-graphic-1024x500.png` (Verified; Alt Text: *"GeoSweep radar sweep emblem with concentric range rings next to the GeoSweep title and a live six-hour Earth observation timeline."* — 126 chars) |
| **Phone Portrait Screenshots (Night & Daylight)** | `1080 × 2400 px` | 24-bit PNG or JPEG, **no alpha**, **no device frames** | Captured live in `screenshots/01`–`08` (Night) & `10`–`15` (Daylight) (strip alpha / convert to 24-bit PNG or JPEG at Play upload) |
| **Landscape Screenshots (Night & Daylight)** | `2400 × 1080 px` | 24-bit PNG or JPEG, **no alpha**, **no device frames** | Captured live in `screenshots/09_hud_night_landscape.png` & `16_hud_daylight_landscape.png` |
| **Android Auto DHU Screenshot** | `1280 × 720 px` / `1920 × 1080 px` | Generic DHU frame, **no vehicle branding** | **PENDING (`U-21`)** — Do **not** upload `Android-Auto-HUD.jpg` mockup; capture after live DHU/head-unit pass. |
| **Home-Screen Widget Screenshot** | `1080 × 2400 px` | Launcher capture showing resized Glance widget | **PENDING** — Capture after multi-widget launcher resize QA. |

---

## 2. Play Console Screenshot Captions & Alt Text (`< 140` chars)

| Slot | Real File | Overlay Headline | Play Console Alt Text (`< 140` chars) |
| :---: | :--- | :--- | :--- |
| **1** | `01_hud_night_portrait.png` | **Live Radar & Range Rings** | `Night HUD map showing live NEXRAD radar over concentric 1, 2.5, and 5 mile range rings with a blue GPS heading arrow.` (118 chars) |
| **2** | `08_hud_daylight_portrait.png` | **High-Contrast Daylight HUD** | `Daylight mode map with crisp white HUD controls, live radar overlay, blue GPS puck, and 2.5 and 5 mile range rings.` (115 chars) |
| **3** | `02_layers_sheet.png` | **OGC Layers & CUD Radar** | `Map Layers sheet showing US NEXRAD reflectivity, NASA SatCORPS cloud particle size, OpenFreeMap basemap, and catalog presets.` (125 chars) |
| **4** | `03_point_identify_sheet.png` | **Tap for Point Telemetry** | `Point Identify sheet showing CRS84 coordinates, wind, temperature, dewpoint, and humidity from NOAA NWS telemetry.` (114 chars) |
| **5** | `05_offline_basemaps.png` | **Offline Viewport Caching** | `Offline Basemaps screen showing a dashed viewport bounding box, saved offline regions, and storage usage.` (106 chars) |
| **6** | `07_diagnostics_sheet.png` | **Network & Cache Diagnostics** | `Diagnostics sheet displaying Wi-Fi transport, latency, bundled catalog status, and per-layer tile cache hit rate.` (113 chars) |
| **7** | `09_hud_night_landscape.png` | **Safe-Inset Landscape HUD** | `Landscape Night HUD showing unobstructed center range rings, side control rails, and full-width timeline scrubber.` (114 chars) |

---

## 3. Reconciled Store & Web Copy (Zero Unverified Claims)

- **App Title (`30 / 30` chars):** `GeoSweep: Live Radar & OGC Map`
- **Short Description (`77 / 80` chars):** `Live radar, cloud, & Earth observation maps for phone, widget, & Android Auto`
- **Verified Boilerplate Paragraph (Website / Press / Store):**
  > **GeoSweep** is a native Android geospatial HUD built on MapLibre Native and open **OGC API - Tiles** (`WebMercatorQuad` `{z}/{y}/{x}`) and **OGC API - EDR** (`CRS84` `POINT(lon lat)`) standards. It combines live weather radar and NASA SatCORPS cloud overlays, concentric **1 / 2.5 / 5 mi** geodesic range rings, **6-hour temporal playback** with `LIVE` / `STALE` status indicators, **offline viewport basemap caching**, **network/cache diagnostics**, a **resizable static Jetpack Glance widget**, and **Android Auto `NavigationTemplate` support** (passive coexistence with active navigation; live DHU hardware verification in progress)—with zero advertising or analytics SDKs.
- **Required Safety & Data Disclaimer:**
  > Never interact with your phone while driving. Radar, satellite, and point telemetry feeds depend on upstream servers and may lag real-time conditions; never rely on GeoSweep as a substitute for official government weather warnings.
