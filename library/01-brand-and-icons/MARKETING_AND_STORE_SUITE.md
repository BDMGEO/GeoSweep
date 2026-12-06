# GeoSweep — Marketing Suite, Launch Assets & Brand Integration Prompt

> **Implementation status gate:** This file contains proposed copy, screenshot storyboards, and an integration prompt. It is not evidence that every described capability is implemented or runtime verified. Before using copy publicly, reconcile each feature with [`docs/implementation-status.md`](../../docs/implementation-status.md) and [`library/03-android-engineering/APP_AND_BRAND_INTEGRATION_REVIEW.md`](../03-android-engineering/APP_AND_BRAND_INTEGRATION_REVIEW.md). In particular, Android Auto host behavior, successful offline downloads, successful EDR identify against the configured demo, and diagnostic/track-recording UI remain unverified or absent.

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
*(Use this prompt as a checklist when applying approved visual identity to the app. Package ID and SDK migration are separate engineering decisions; brand application does not imply either decision.)*

```markdown
# Task: Apply GeoSweep Brand Identity, Material 3 Theme & Adaptive Icons

## Context
Read the current repository files:
- `library/01-brand-and-icons/BRAND_AND_NAMING_GUIDE.md`
- `library/01-brand-and-icons/COLOR_PALETTE_AND_DESIGN_SYSTEM.md`
- `library/01-brand-and-icons/ICONOGRAPHY_AND_SIZING_SPEC.md`
- `library/03-android-engineering/design-tokens/Color.kt`
- `library/03-android-engineering/design-tokens/Type.kt`
- `library/03-android-engineering/design-tokens/Shape.kt`
- `library/03-android-engineering/design-tokens/Theme.kt`
- `library/03-android-engineering/android-res/`
- `library/03-android-engineering/APP_AND_BRAND_INTEGRATION_REVIEW.md`

## Requirements
1. Keep the current application ID and namespace unless a separately reviewed migration decision authorizes changing them.
2. Set the app display name to `GeoSweep`; update the widget title and foreground-service notification copy through Android string resources.
3. Adapt the supplied theme tokens to the app's current package and apply them consistently to Compose surfaces. Use tabular numerals for coordinates/timestamps/telemetry, and inspect text scaling and contrast.
4. Integrate the supplied launcher/adaptive/monochrome and notification resources from `library/03-android-engineering/android-res/`; wire manifest references and verify the actual vector/resource compatibility.
5. Audit visible hardcoded text for localization readiness and check brand use in the phone, widget, notification, and car surfaces.
6. Review the app/brand integration checklist and update implementation status only with observed build, test, or runtime evidence. A successful build does not verify icon masks, accessibility, Android Auto host behavior, attribution, or store readiness.
```
