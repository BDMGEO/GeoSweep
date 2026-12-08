# GeoSweep UI/UX & Branding Completion Package (`07-ui-ux-plan`)

This directory is the reconciled, screenshot-backed UI/UX and branding package for **GeoSweep** (`app.geosweep`, `v1.0.0`). Every capability claim, color token, typography rule, and visual reference here is verified against the current Android codebase (`app/src/main/java/com/geoauto/app/`), `docs/implementation-status.md`, and live captures from `GeoAuto_API_35` (`emulator-5554`).

---

## Package Contents

| Document | Purpose |
| :--- | :--- |
| [01_BRAND_AUDIT_AND_ASSET_RECONCILIATION.md](./01_BRAND_AUDIT_AND_ASSET_RECONCILIATION.md) | Full audit of existing brand assets, style guides, store copy, and `site/` files; flags placeholder mockups, stale metadata, and unverified claims. |
| [02_SUPERCELL_V2_BRAND_AND_TOKEN_SPEC.md](./02_SUPERCELL_V2_BRAND_AND_TOKEN_SPEC.md) | Supercell v2 mark geometry, clear-space rules, static-only rules for Glance & Android Auto, Night HUD / Daylight color tokens, and `tnum` typography. |
| [03_DEEP_UI_ANALYSIS.md](./03_DEEP_UI_ANALYSIS.md) | Reconciled HUD layout analysis backed by real Night HUD, Daylight, Landscape, Layers, Point Identify, Offline Basemaps, Diagnostics, and Settings screenshots. |
| [04_SCREENSHOT_AND_STORE_COPY_SPEC.md](./04_SCREENSHOT_AND_STORE_COPY_SPEC.md) | Real screenshot inventory, Google Play 2026 graphic specs, `< 140`-char Play Console alt texts, and reconciled store/web copy with zero unverified claims. |
| [05_BRANDING_COMPLETION_CHECKLIST.md](./05_BRANDING_COMPLETION_CHECKLIST.md) | Sign-off checklist across Brand Marks, Tokens, Surfaces (Phone, Landscape, Widget, Android Auto), Store/Web Copy, and remaining external hardware gates. |

---

## Real Product Screenshots (`screenshots/`)

Captured live on `GeoAuto_API_35` (`emulator-5554`, `app.geosweep.debug` v1.0.0) on **2026-12-07**:

| File | Surface | Resolution | Verified Elements |
| :--- | :--- | :---: | :--- |
| [01_hud_night_portrait.png](./screenshots/01_hud_night_portrait.png) | Night HUD (Portrait) | `1080 × 2400` | `LIVE 11:35 PM` pill, concentric `1 / 2.5 / 5 mi` dashed cyan rings, blue GPS puck + heading chevron, `-30m .. Now` scrubber, `1x` + Settings |
| [02_layers_sheet.png](./screenshots/02_layers_sheet.png) | Map Layers Sheet | `1080 × 2400` | `US NEXRAD` (75% opacity + dBZ colorbar), `NASA SatCORPS` (`10:00 PM` freshness), `OpenFreeMap` Dark Basemap, `Catalog presets` (`Bundled catalog`) |
| [03_point_identify.png](./screenshots/03_point_identify.png) | Point Identify Mode | `1080 × 2400` | `"Tap map to identify point | My GPS"` prompt banner above active map and range rings |
| [03_point_identify_sheet.png](./screenshots/03_point_identify_sheet.png) | Point Identify Sheet | `1080 × 2400` | `STALE -6m` amber pill, `POINT(-94.5245 39.3553)` (`CRS84`), `WIND 7 kt SW`, `TEMP 34.0 °F`, `DEWPOINT 24.1 °F`, `HUMIDITY 67 %`, `NOAA / NWS (KMCI)` |
| [04_settings_night.png](./screenshots/04_settings_night.png) | HUD Quick Settings Popup | `1080 × 2400` | `Offline Basemaps`, `Settings`, `Theme` (`Auto / Day / Night`), `Diagnostics` |
| [05_offline_basemaps.png](./screenshots/05_offline_basemaps.png) | Offline Basemaps Screen | `1080 × 2400` | Viewport dashed bbox preview (`39.10°N, 94.58°W`), `48 MB used / 8.3 GB free`, saved regions (`Offline Ready`), `Download Current Viewport` CTA |
| [06_settings_about.png](./screenshots/06_settings_about.png) | Settings & About Screen | `1080 × 2400` | Theme (`Auto / Night HUD / Daylight`), Units (`Imperial (mi) / Metric (km)`), opt-in RFC 8142 `.geojsonl` tracks, `Zero Ad SDKs • Zero Analytics • On-Device GPS` |
| [07_diagnostics_sheet.png](./screenshots/07_diagnostics_sheet.png) | Diagnostics Sheet | `1080 × 2400` | `Wi-Fi` (`Unmetered`), `Latency: 1340 ms`, `Bundled Catalog Active`, `Ephemeral Radar Cache: 112 MB`, `Persistent Basemaps: 48 MB`, per-layer tile cache (`85%` hit) |
| [08_hud_daylight_portrait.png](./screenshots/08_hud_daylight_portrait.png) | Daylight HUD (Portrait) | `1080 × 2400` | `#F8FAFC` / `#FFFFFF` / `#0369A1` Daylight palette, `LIVE 11:40 PM`, `2.5 mi` / `5 mi` rings, live radar |
| [09_hud_night_landscape.png](./screenshots/09_hud_night_landscape.png) | Night HUD (Landscape) | `2400 × 1080` | `WindowInsets.safeDrawing` side rails, unobstructed center `2.5 / 5 mi` rings, full-width bottom timeline bar |
| [10_layers_daylight.png](./screenshots/10_layers_daylight.png) | Map Layers Sheet (Daylight) | `1080 × 2400` | `US NEXRAD` (75% + dBZ bar), `NASA SatCORPS`, `OpenFreeMap` Bright Basemap, `Catalog presets` (`Bundled catalog`) |
| [11_point_identify_daylight.png](./screenshots/11_point_identify_daylight.png) | Point Identify Sheet (Daylight) | `1080 × 2400` | `LIVE 11:45 PM`, `POINT(-94.5245 39.3553)`, `WIND 7 kt SW`, `TEMP 34.0 °F`, `DEWPOINT 24.1 °F`, `HUMIDITY 67 %`, `NOAA / NWS (KMCI)` |
| [12_settings_popup_daylight.png](./screenshots/12_settings_popup_daylight.png) | HUD Quick Settings (Daylight) | `1080 × 2400` | `Offline Basemaps`, `Settings`, `Theme` (`Day` active), `Diagnostics` over Bright Basemap |
| [13_offline_basemaps_daylight.png](./screenshots/13_offline_basemaps_daylight.png) | Offline Basemaps (Daylight) | `1080 × 2400` | Bright viewport bbox (`39.10°N, 94.58°W`), `48 MB used / 8.3 GB free`, `Offline Ready` regions |
| [14_settings_about_daylight.png](./screenshots/14_settings_about_daylight.png) | Settings & About (Daylight) | `1080 × 2400` | `Daylight` + `Imperial (mi)` selected, opt-in `.geojsonl` tracks off, `Zero Ad SDKs • Zero Analytics • On-Device GPS` |
| [15_diagnostics_daylight.png](./screenshots/15_diagnostics_daylight.png) | Diagnostics Sheet (Daylight) | `1080 × 2400` | `Wi-Fi` (`Unmetered`), `295 ms` latency, `Bundled Catalog Active`, `OpenFreeMap Bright`, `113 MB` radar cache |
| [16_hud_daylight_landscape.png](./screenshots/16_hud_daylight_landscape.png) | Daylight HUD (Landscape) | `2400 × 1080` | Bright Basemap + radar, `2.5 / 5 mi` rings, `WindowInsets.safeDrawing` side rails, full-width Daylight scrubber |

> [!NOTE]
> **Superseded Concept Mockups:** The three root `.jpg` files ([Android.jpg](./Android.jpg), [Android-Landscape.jpg](./Android-Landscape.jpg), [Android-Auto-HUD.jpg](./Android-Auto-HUD.jpg)) were initial pre-implementation concept renders (showing an iOS-style `9:37` status bar and `-15m .. Now` timeline). They are retained solely for historical reference and **must not** be used in store listings, press kits, or documentation.
