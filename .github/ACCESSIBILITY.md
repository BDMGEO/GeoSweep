# Accessibility Statement

**GeoSweep** (`app.geosweep`) is designed as a readable, high-contrast geospatial instrument across phones, Jetpack Glance home-screen widgets, and projected Android Auto displays.

## Implemented Accessibility Features

- **Colorblind-Safe (Okabe-Ito CUD) Radar Ramp:** In addition to the classic 6-band NEXRAD reflectivity ramp, GeoSweep includes an Okabe-Ito Color Universal Design (CUD) palette paired with non-color redundant geodesic range rings—**solid (`1 mi`), dashed (`2.5 mi`), and dotted (`5 mi`)**—so severity and distance cues do not rely on hue alone.
- **High-Contrast Daylight and Night HUD Themes:**
  - **Daylight Mode:** Crisp `#F8FAFC` canvas with `#0F172A` primary text and `DayActionBlue` (`#0369A1`) interactive controls calibrated for WCAG AA (`>= 4.5:1`) contrast in bright sunlight.
  - **Night HUD (Default):** Deep navy `#090F1A` canvas with frosted `#0F172A` cards and `#38BDF8` radar instrumentation tuned for low-glare cockpit viewing.
- **Tabular Numerals (`tnum`):** Applied across timestamps, playback offsets, range-ring labels, coordinates, storage quotas, and speed badges so numbers remain visually stable during live updates.
- **Touch Targets & Automotive Checks:** Primary HUD rail, zoom, and playback controls target `>= 48 x 48 dp`, and Android Auto templates are covered by unit tests including `CarAccessibilityTest`.

## Known Verification Gaps

- **1.5x–2.0x System Font Scaling & TalkBack Pass:** Full physical-device verification of `1.5x–2.0x` system font scaling and TalkBack navigation across all sheets and widgets remains pending (tracked in [docs/implementation-status.md](../docs/implementation-status.md)).

## Reporting Accessibility Barriers

If you encounter a contrast, screen-reader, font-scaling, keyboard, or rotary-input barrier on any GeoSweep surface, please open an issue via [GitHub Issues](https://github.com/BDMGEO/GeoSweep/issues/new/choose) or email **[support@geosweep.app](mailto:support@geosweep.app)**. Include the surface (Phone HUD, Glance Widget, or Android Auto), Android version, and assistive technology settings in use.
