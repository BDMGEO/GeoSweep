# GeoSweep — Full Marketing Suite, Launch Assets & Brand Integration Prompt

## 1. Screenshot Storyboard (Phone, Widget & Android Auto)
Use these 6 frames when capturing emulator/device screenshots (1080×2400 on standard Pixel, 1440×3088 on S22 Ultra / Pixel XL, and 1280×720 on Android Auto DHU):

| Slot | Screen / Surface | Headline Overlay | Visual Focus |
| :--- | :--- | :--- | :--- |
| **1** | Phone Map (Dark Mode) | **Real-Time Radar & Cloud Properties** | Live OGC raster overlay + blue dot/heading arrow + `1 / 2.5 / 5 mi` range rings + bottom-left `-6h -> Now` date stamp. |
| **2** | Android Auto (DHU) | **Live Earth Observation on Your Dash** | `NavigationTemplate` with live radar, `Identify Here` + `Play 6h` action strip, and Coolwalk split-screen view. |
| **3** | Phone 6-Hour Playback | **Watch Storms & Clouds Move** | Active 6-hour timeline scrubber with moving dot at `-2h 10m` and smooth radar loop. |
| **4** | Phone OGC EDR Identify | **Tap Anywhere for Live Telemetry** | Bottom HUD card displaying parsed `CoverageJSON` values with units (`°F`, `mph`, `mm/hr`). |
| **5** | Phone Home Screen | **Interactive Resizable Map Widget** | `4x3` Jetpack Glance widget showing live map, range rings, pan/zoom pad, and 1-tap `Identify`. |
| **6** | Phone Offline & Diagnostics | **Offline Maps & Network Telemetry** | Offline bounding-box download sheet + live `5G / VPN / Cache Hit Rate` diagnostics. |

---

## 2. Social & Community Launch Copy

### Short Launch Post (X / Mastodon / Bluesky / LinkedIn)
> Built **GeoSweep**—a native Android + Android Auto mapping app for streaming real-time Earth observation data (weather radar, satellite cloud properties, and environmental feeds) using open **OGC API - Tiles** and **OGC API - EDR** standards. Features 6-hour playback, offline basemap caching, geodesic 1/2.5/5 mi range rings, and a resizable home-screen widget.

### Technical / GIS Community Blurb (Reddit r/gis, r/meteorology, GitHub README)
> **GeoSweep** is a native Kotlin + Jetpack Compose + MapLibre Native Android application designed for real-time Earth observation and atmospheric situational awareness across three surfaces: smartphone, resizable Jetpack Glance home-screen widget, and Android Auto (`NavigationTemplate`). It connects directly to standard **OGC API - Tiles** (`WebMercatorQuad/{z}/{y}/{x}`) and **OGC API - EDR** (`POINT(lon lat)` `CoverageJSON`) endpoints—with offline basemap caching, 6-hour temporal animation, hybrid compass/GPS heading fusion, and portable JSON configuration.

---

## 3. Privacy & Google Play Data Safety Framing
- **Location Data:** Used strictly on-device to center the map, compute geodesic `1 / 2.5 / 5 mi` range rings, and issue user-configured OGC API - EDR `position` queries. Never sold or sent to third-party ad/analytics brokers.
- **Credentials & Config:** Optional private OGC API keys/tokens are stored locally using Android Keystore (`EncryptedSharedPreferences`).

---

## 4. Brand & Rename Integration Prompt (For External Coding Agents)
*(Use this prompt whenever you are ready to apply the **GeoSweep** brand, package ID, theme, and icons to the application codebase without altering your earlier draft docs.)*

```markdown
# Task: Apply GeoSweep Brand Identity, Material 3 Theme & Adaptive Icons

## Context
Read the files inside `GeoSweep-Brand-and-Marketing-Suite/`:
- `BRAND_AND_NAMING_GUIDE.md`
- `COLOR_PALETTE_AND_DESIGN_SYSTEM.md`
- `ICONOGRAPHY_AND_SIZING_SPEC.md`
- `design-tokens/Color.kt`
- `icons/geosweep-app-icon-adaptive-bg.svg`
- `icons/geosweep-app-icon-adaptive-fg.svg`
- `icons/geosweep-app-icon-monochrome.svg`

## Requirements
1. Update the Android `applicationId` and `namespace` to `app.geosweep` (or keep `com.geoauto.app` if preserving existing sideloaded installs—confirm before changing).
2. Set `android:label="GeoSweep"` in `AndroidManifest.xml` and update `widget_strings.xml` to `"GeoSweep Live Map"`.
3. Import `design-tokens/Color.kt` (`GeoSweepDarkColorScheme` and `GeoSweepLightColorScheme`) into the Compose theme and apply `fontFeatureSettings = "tnum"` on coordinate/timestamp/EDR text styles.
4. Convert the adaptive background, foreground, and monochrome SVGs into Android VectorDrawables (`ic_launcher_background.xml`, `ic_launcher_foreground.xml`, `ic_launcher_monochrome.xml`) and wire `res/mipmap-anydpi-v26/ic_launcher.xml` and `ic_launcher_round.xml`.
5. Verify clean compilation with `./gradlew assembleDebug` under JDK 17.
```
