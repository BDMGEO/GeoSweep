# Deep Analysis of the Verified GeoSweep HUD Layout

> **Reconciled against live `GeoAuto_API_35` (`emulator-5554`) captures** in [`screenshots/`](./screenshots/). Supersedes pre-implementation concept mockups (`Android.jpg`, `Android-Landscape.jpg`, `Android-Auto-HUD.jpg`).

---

## 1. Verified Layout Summary (Night HUD & Daylight)
- **Top-Center:** Freshness status pill (`LIVE 11:35 PM` with `#10B981` green dot, or `STALE -6m` with `#F59E0B` amber pill) inside `WindowInsets.safeDrawing`, using `GeoSweepMonoStyles.timestampPill` (`tnum`).
- **Left Rail:** Vertical `+` / `−` `SlimZoomPill` (`48 dp` targets) with **Recenter on GPS** stacked directly underneath.
- **Right Rail:** Vertical **Map Layers** and **Toggle Range Rings** card stacked at the top right, with **Point Identify** detached below on the same horizontal axis as **Recenter on GPS**.
- **Center Map Core:** Unobstructed MapLibre basemap + live radar overlay (`US NEXRAD` / `NASA SatCORPS`), dashed `#38BDF8` concentric geodesic range rings at `1 mi`, `2.5 mi`, and `5 mi` with dark-haloed labels, and `#0284C7` GPS puck + directional heading chevron.
- **Bottom Playback Bar:** Circular Play/Pause button on the left, timeline scrubber (`-30m`, `-20m`, `-10m`, `Now` visible ticks across 6h window) with `systemGestureExclusion()`, and `1x` speed badge stacked above the **Settings** gear (`HudQuickSettingsPopup` → `Offline Basemaps`, `Settings`, `Theme: Auto / Day / Night`, `Diagnostics`).

---

## 2. Verified Visual Evidence

| Surface | Real Capture | Key Observations |
| :--- | :--- | :--- |
| **Night HUD (Portrait)** | [01_hud_night_portrait.png](./screenshots/01_hud_night_portrait.png) | High-contrast `#0F172A` glass pills over dark basemap + NEXRAD; `1 / 2.5 / 5 mi` rings clearly legible. |
| **Daylight HUD (Portrait & Landscape)** | [08_hud_daylight_portrait.png](./screenshots/08_hud_daylight_portrait.png), [16_hud_daylight_landscape.png](./screenshots/16_hud_daylight_landscape.png) | Crisp `#FFFFFF` glass pills (`#0369A1` accents) over `OpenFreeMap Bright` + radar with zero crash on Night ↔ Daylight roundtrip. |
| **Night HUD (Landscape)** | [09_hud_night_landscape.png](./screenshots/09_hud_night_landscape.png) | Side rails respect `WindowInsets.safeDrawing`; bottom scrubber spans cleanly without clipping rings. |
| **Map Layers Sheet (Night & Daylight)** | [02_layers_sheet.png](./screenshots/02_layers_sheet.png), [10_layers_daylight.png](./screenshots/10_layers_daylight.png) | `US NEXRAD` (75% opacity + dBZ bar), `NASA SatCORPS`, `OpenFreeMap` (Dark/Bright), `Catalog presets` (`Bundled catalog`), `Radar Palette`. |
| **Point Identify (Night & Daylight)** | [03_point_identify_sheet.png](./screenshots/03_point_identify_sheet.png), [11_point_identify_daylight.png](./screenshots/11_point_identify_daylight.png) | `POINT(-94.5245 39.3553)`, `WIND 7 kt SW`, `TEMP 34.0 °F`, `DEWPOINT 24.1 °F`, `HUMIDITY 67 %`, `NOAA / NWS (KMCI)`. |
| **Offline Basemaps (Night & Daylight)** | [05_offline_basemaps.png](./screenshots/05_offline_basemaps.png), [13_offline_basemaps_daylight.png](./screenshots/13_offline_basemaps_daylight.png) | Dashed viewport bbox (`39.10°N, 94.58°W`), `48 MB used / 8.3 GB free`, saved `Offline Ready` regions, `Z4–Z12 • Wi-Fi / Unmetered only`. |
| **Diagnostics & Settings (Night & Daylight)** | [07_diagnostics_sheet.png](./screenshots/07_diagnostics_sheet.png), [15_diagnostics_daylight.png](./screenshots/15_diagnostics_daylight.png), [06_settings_about.png](./screenshots/06_settings_about.png), [14_settings_about_daylight.png](./screenshots/14_settings_about_daylight.png) | `Wi-Fi` (`Unmetered`), latency, `Bundled Catalog Active`, tile hit rate, opt-in `.geojsonl` tracks off by default. |

---

## 3. Strengths & Mitigated Risks
- **Unobstructed Map Core:** Leaves the center viewport, concentric `1 / 2.5 / 5 mi` range rings, and heading chevron completely clear across portrait and landscape viewports.
- **Horizontal Symmetry & Muscle Memory:** Aligning **Recenter on GPS** (left) and **Point Identify** (right) on the same horizontal axis creates predictable spatial landmarks.
- **Tabular Numerals (`tnum`):** Prevents horizontal jitter on live `LIVE 11:35 PM` / `STALE -6m` timestamps, `POINT(lon lat)` badges, and `DiagnosticsSheet` telemetry counters.
- **Android Auto Safety & Compliance (Code + Unit-Tested; Live DHU `U-21` Pending):** `GeoCarAppService` uses `NavigationTemplate` passive coexistence (no `RoutingInfo`/`Step` misuse), `CarPlaybackPolicy` pauses animated radar at `> 0.5 m/s` (`Static (Driving)`), and `GeoSweepCarPalette` enforces Day/Night contrast. Live `desktop-head-unit.exe` / physical head-unit verification (`U-21`) remains an open hardware gate.
- **Edge Gesture & Cutout Collisions:** `systemGestureExclusion()` around the horizontal timeline scrubber and `WindowInsets.safeDrawing` prevent landscape camera cutouts and Android edge-back gestures from conflicting with HUD controls.
