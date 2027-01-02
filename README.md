<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="./site/assets/geosweep-lockup-horizontal-dark.svg" />
    <source media="(prefers-color-scheme: light)" srcset="./site/assets/geosweep-lockup-horizontal-light.svg" />
    <img alt="GeoSweep — Live Radar, Cloud, and OGC Maps for Android and Android Auto" src="./site/assets/geosweep-lockup-horizontal-light.svg" width="440" />
  </picture>
</p>

<p align="center">
  <a href="https://github.com/BDMGEO/GeoSweep/releases"><img alt="Latest Release" src="https://img.shields.io/github/v/release/BDMGEO/GeoSweep?include_prereleases&amp;label=release&amp;color=0284C7" /></a>
  <a href="./LICENSE"><img alt="License: PolyForm Noncommercial 1.0.0" src="https://img.shields.io/badge/license-PolyForm%20Noncommercial%201.0.0-0F172A" /></a>
  <a href="https://github.com/BDMGEO/GeoSweep"><img alt="Top Language" src="https://img.shields.io/github/languages/top/BDMGEO/GeoSweep?color=7F52FF" /></a>
  <a href="https://github.com/BDMGEO/GeoSweep/actions/workflows/android-ci.yml"><img alt="Android CI" src="https://github.com/BDMGEO/GeoSweep/actions/workflows/android-ci.yml/badge.svg?branch=main&amp;event=push" /></a>
  <a href="https://github.com/BDMGEO/GeoSweep/actions/workflows/android-ci.yml"><img alt="Unit test line coverage" src="https://raw.githubusercontent.com/BDMGEO/GeoSweep/badges/coverage.svg" /></a>
  <a href="https://github.com/BDMGEO/GeoSweep/actions/workflows/codeql.yml"><img alt="CodeQL" src="https://github.com/BDMGEO/GeoSweep/actions/workflows/codeql.yml/badge.svg?branch=main&amp;event=push" /></a>
</p>

<p align="center">
  <strong>Open-standards, source-available weather radar, satellite cloud, and OGC API (Tiles &amp; EDR) viewer for Android, Android Auto, and the browser.</strong><br />
  Use the Android app or open the no-download browser map at <a href="https://geosweep.app/app/">geosweep.app/app</a>.
</p>

<p align="center">
  <a href="https://github.com/BDMGEO/GeoSweep/releases">Download APK</a> &bull;
  <a href="https://geosweep.app/">Website</a> &bull;
  <a href="https://geosweep.app/support.html">Support &amp; Log Scrubber</a> &bull;
  <a href="https://github.com/BDMGEO/GeoSweep/discussions">Discussions</a> &bull;
  <a href="docs/README.md">Documentation</a>
</p>

---

## Screenshots

These five captures from v1.0.1 over Dover, Delaware, show the core Night HUD, Layer Manager, Identify, and Offline Basemaps flows. They do not depict the v1.1.2 GNSS Diagnostics or Basemap Sources screens.

<table>
  <tr>
    <td align="center" width="25%">
      <img src="./site/assets/screenshots/01_hud_night_portrait.png" alt="GeoSweep Night HUD portrait view with live radar and geodesic range rings" width="220" /><br />
      <sub><strong>Night HUD (Portrait)</strong></sub>
    </td>
    <td align="center" width="25%">
      <img src="./site/assets/screenshots/02_layers_sheet.png" alt="GeoSweep OGC Layer Manager sheet showing catalog presets and active layers" width="220" /><br />
      <sub><strong>OGC Layer Manager</strong></sub>
    </td>
    <td align="center" width="25%">
      <img src="./site/assets/screenshots/03_point_identify.png" alt="GeoSweep explicit OGC API - EDR Point Identify sheet" width="220" /><br />
      <sub><strong>OGC API - EDR Identify</strong></sub>
    </td>
    <td align="center" width="25%">
      <img src="./site/assets/screenshots/05_offline_basemaps.png" alt="GeoSweep Offline Basemap Regions manager with quota bar" width="220" /><br />
      <sub><strong>Offline Basemaps</strong></sub>
    </td>
  </tr>
</table>

<p align="center">
  <img src="./site/assets/screenshots/09_hud_night_landscape.png" alt="GeoSweep Night HUD landscape view with 6-hour radar playback bar" width="760" /><br />
  <sub><strong>Night HUD (Landscape)</strong> — 6-hour temporal radar playback, heading fusion, and antimeridian-split geodesic range rings.</sub>
</p>

---

## What Changed in v1.1.2

The [Android location dashboard](docs/guides/gnss-and-location.md) adds four GNSS views, distinguishes satellites from signal channels, and preserves the first-fix time across visits to Diagnostics. Snapshots omit coordinates by default.

Android reserves separate job IDs for offline maps and scheduled work such as widget refreshes. Time labels follow changes to the device locale, Android Auto places the timeline label on the leading edge, and alert counts use singular and plural forms. On narrow browser screens, catalog filters wrap onto additional lines.

See the [release notes](https://geosweep.app/changelog.html#v1.1.2) for dependency updates, security fixes in development tools, and test coverage.

## Download, Install, and Verify APK

GeoSweep (`app.geosweep`) is distributed directly via signed [GitHub Releases](https://github.com/BDMGEO/GeoSweep/releases) (not listed on Google Play or the Apple App Store; no iOS or Apple CarPlay build).

<p>
  <a href="https://apps.obtainium.imranr.dev/redirect.html?r=obtainium://add/https://github.com/BDMGEO/GeoSweep"><img alt="Get it on Obtainium" src="https://img.shields.io/badge/Obtainium-track%20releases-0284C7?logo=obtainium&amp;logoColor=white" /></a>
  <a href="https://github.com/BDMGEO/GeoSweep/releases"><img alt="GitHub Release Downloads" src="https://img.shields.io/github/downloads/BDMGEO/GeoSweep/total?label=release%20downloads&amp;color=0369A1" /></a>
</p>

- **Official distributed APK (`sideload` flavor):** Built with `BuildConfig.ENFORCE_CAR_PARK_GATE = false`, keeping 6-hour radar playback unlocked on Android Auto with driver safety warnings.
- **Source-only `play` flavor:** Built with `BuildConfig.ENFORCE_CAR_PARK_GATE = true`, pausing Android Auto playback and snapping to the latest static frame at speeds `>= 0.5 m/s`. The `play` flavor is not published on Google Play or GitHub Releases.
- **Automatic updates:** Users who want update notifications from GitHub Releases can track `https://github.com/BDMGEO/GeoSweep` using Obtainium.

### Verify Checksum and Signing Certificate

Download `geosweep-v1.1.2-sideload-release.apk` and `SHA256SUMS.txt` from [GitHub Releases](https://github.com/BDMGEO/GeoSweep/releases), then verify both the file digest and the APK signing certificate before installing:

```bash
sha256sum -c --ignore-missing SHA256SUMS.txt
apksigner verify --verbose --print-certs geosweep-v1.1.2-sideload-release.apk
```

Confirm that the SHA-256 certificate digest printed by `apksigner` matches the active `app.geosweep` fingerprint in [`assetlinks.json`](https://geosweep.app/.well-known/assetlinks.json). The v1.1.2 APK and checksum file are published on [GitHub Releases](https://github.com/BDMGEO/GeoSweep/releases/tag/v1.1.2).

### Enable Android Auto for Sideloaded APKs

1. Open **Android Auto** settings on your Android phone.
2. Scroll to **Version** and tap it **10 times** to unlock Developer Settings.
3. Open **Developer Settings** (top-right menu) and enable **Unknown sources**.

> **Android Developer Verification:** Registration status must be confirmed through the project's Android Developer account. The repository and release publication do not establish registration status.

---

## Capabilities and Architecture

GeoSweep includes a no-download browser app in the repository at [`site/app/`](site/app/) since v1.1.1. It provides an interactive radar map, browser-granted location and heading, range rings, Point Identify, custom OGC services, local drive-track recording, and saved offline basemaps where browser storage permits. Browser offline regions cover basemap tiles; radar and forecasts still need a network connection. The browser app is deployed at [geosweep.app/app/](https://geosweep.app/app/). Browser storage and permissions are controlled by the browser and are separate from the Android app. Cross-browser compatibility, permission flows, and persistence still need runtime QA (QA-33). See the [browser app reference](docs/components/browser-app.md) and [privacy policy](PRIVACY.md).

GeoSweep targets **Android 8.0+ (API 26+)** for phone and widget surfaces, and **Android 11+ (API 30+)** for Android Auto (`minSdk = 26`, `targetSdk = 36`, `compileSdk = 37.2`) as a two-module Gradle project (`:core` pure Kotlin/JVM + `:app` Android):

<p>
  <a href="#capabilities-and-architecture"><img alt="Platform: Android 8.0+ (API 26–36) | Auto API 30+" src="https://img.shields.io/badge/Android-8.0%2B%20%7C%20Auto%2011%2B-10B981" /></a>
  <a href="docs/guides/android-auto-developer-mode.md"><img alt="Android Auto: Car App 1.7.0 (WEATHER)" src="https://img.shields.io/badge/Android%20Auto-Car%20App%201.7.0-38BDF8" /></a>
  <a href="docs/implementation-status.md"><img alt="Standards: OGC API - Tiles &amp; EDR" src="https://img.shields.io/badge/OGC%20API-Tiles%20%26%20EDR-0369A1" /></a>
</p>

- **Phone HUD (`MainActivity` & Compose sheets):** Edge-to-edge MapLibre Native `13.9.0` map with live location puck, heading fusion, antimeridian-split spherical great-circle range rings (`1 mi, 2.5 mi, and 5 mi` with metric labels `1.6 km, 4.0 km, and 8.0 km`), `OGC API - Tiles` (`WebMercatorQuad {z}/{y}/{x}`) layers, explicit-only `OGC API - EDR` (`CRS84 POINT(lon lat)`, `f=json` returning `CoverageJSON`) point queries, and 6-hour temporal playback (IEM N0Q 5-minute UTC cadence and `STALE >= 10 min` warning anchored to server HTTP `Date` headers). In v1.1.2, Identify uses a matching custom collection or NOAA/NWS within the approximate US boundary. Uncovered points show a local setup prompt. Open-Meteo was used by the v1.0.1 default path and was removed from default Identify routing in v1.1.1; see [privacy disclosures](PRIVACY.md).
- **Home-screen widgets (`GeoMapAppWidget`):** Jetpack Glance `1.2.0` responsive size buckets (`110x110`, `180x110`, `250x110`, and `250x220 dp`) backed by WorkManager snapshots, isolated per-`appWidgetId` viewport state, basemap attribution, range rings, and a blue location dot. On-device launcher placement and resize behavior remain pending.
- **Android Auto (`GeoCarAppService`):** Projected Android for Cars App Library `1.8.0` (`androidx.car.app.category.WEATHER` / `MapWithContentTemplate`) for passive coexistence alongside Google Maps and Waze, with Day/Night MapLibre styles, `CarTimelineStampView`, location/range-ring overlays, and release host allowlist validation.
- **Android location and GNSS**. Open **Diagnostics** on the phone to check which provider supplied the position and how many satellites contributed to the fix. The [v1.1.2 dashboard](docs/guides/gnss-and-location.md) adds Overview, Skyplot, Spectrum, and Lab. Check [build and field verification](docs/implementation-status.md#android-gnss-dashboard) for availability and test limits.
- **Radar tile reuse**. Pause to load only the selected scan. Playback prepares at most one upcoming scan. The shared 250 MiB disk cache keeps eligible tiles across normal restarts, subject to service expiry and eviction. [Diagnostics](site/docs/diagnostics-and-recovery.md) separates repeat requests, repeat downloads, disk hits, revalidations, and cooldowns.
- **Offline, accessibility, privacy, and resilience:** Up to `8` saved offline regions (`256 MiB / 20,000 tiles` persistent cap with `+150 MiB` free-space guard, isolated from the `250 MiB` ephemeral tile cache), Colorblind-Safe (Okabe-Ito CUD) reflectivity palette paired with solid/dashed/dotted range rings, Android Keystore AES-GCM origin-scoped credential storage (secrets stripped from Portable Config exports), API 33+ Ed25519 signed-catalog verification with bundled fallback, HTTP `429`/`502`/`503` fair-use backoff, 3-crash-in-10-seconds safe-mode recovery, and opt-in local RFC 8142 `.geojsonl` drive-track logging (off by default, excluded from backups, with one-tap deletion).

### Verification Boundaries

See [docs/implementation-status.md](docs/implementation-status.md) for the authoritative boundary between **implemented**, **build/test verified**, and **runtime verified** features.

- **Published Android v1.0.1 scope (baseline carried into v1.1.2):** Phone HUD (Night and Daylight), Glance widgets, Android Auto `WEATHER` coexistence, 6-hour IEM N0Q playback (`STALE >= 10 min`), `OGC API - Tiles`, explicit `OGC API - EDR` Point Identify, offline basemaps (`127.0.0.1` loopback), Ed25519-signed catalogs, and Android Keystore AES-GCM credential storage.
- **v1.1.1 (published January 1, 2027):** Includes native Android location, GNSS diagnostics, NOAA/NWS and custom Identify routing, and [PMTiles basemaps](docs/architecture.md#basemap-recovery-and-pmtiles). The no-download browser app is deployed at [geosweep.app/app/](https://geosweep.app/app/). Cross-browser compatibility and physical-device/head-unit QA remain pending; see [implementation status](docs/implementation-status.md).
- **v1.1.2 (version code 10102):** Maintenance update for Android scheduling, localization, and the mobile catalog.
- **Maintenance policy.** GeoSweep v1.1.2 is in [maintenance mode](docs/operations/maintenance-runbook.md#6-v112-maintenance-mode) for critical security fixes, feed repairs, documentation, and required platform registration. New feature proposals and Google Play distribution are paused.

<details>
<summary><strong>Detailed Build, Emulator, and Hardware Verification Matrix</strong></summary>

| Surface / Path | Build & Unit Tests | Emulator (API 35) | Physical Hardware / DHU |
| :--- | :--- | :--- | :--- |
| Dual-flavor build (`play` / `sideload`), `targetSdk = 36`, 16 KB ELF alignment | Verified (`lintVitalPlayRelease`, `verify_16kb_elf_alignment.py`) | Verified (`app.geosweep.debug`, `GeoSweepSmokeTest`) | Pending 16 KB API 36 device cold launch |
| Phone HUD, FTUE, Night/Daylight theme, CUD palette, Diagnostics | Verified (JUnit + Compose smoke test) | Verified visually | Pending 1.5x–2.0x TalkBack pass |
| `OGC API - EDR` Point Identify | Verified (`EdrEndpointResolverAndFallbackTest`, `OgcAndTimelineRegressionTest`) | Verified error/retry UI & zero auto-500m egress | Pending live `api.weather.gov` / controlled endpoint pass |
| Offline region downloads (`127.0.0.1` loopback) | Verified (`OfflineRegionPolicyTest`, `OfflineStyleComposerTest`) | Verified download progression (`338 / 417 resources`) | Pending 100% download + Airplane Mode cutover |
| 6-hour IEM N0Q radar playback & `STALE >= 10 min` | Controller, cache reopen, and cooldown tests passed against local fixtures | API 35 controlled fresh and restored map coverage passed. See [verification scope](docs/implementation-status.md). | Pending close/reopen check and 10-minute thermal soak |
| Authenticated OGC endpoints (Keystore AES-GCM) | Verified (`OgcCredentialAesGcmTest`, `OgcCredentialOriginTest`) | Verified persistence across force-stop | Pending live authenticated HTTPS server pass |
| Physical GNSS / compass fusion & VPN handoff | Verified (`LiveGeoRepositoryTest`, `NetworkHardeningTest`) | Verified simulated GPS & HTTP 429 cooldown | Pending real drive, tunnel loss, & Wi-Fi/5G/VPN test |
| Android Auto (`WEATHER` + `MapWithContentTemplate`) | Verified across both `play` and `sideload` unit test suites | Emulator stub only (no head-unit server) | Pending live DHU (`desktop-head-unit.exe`) & vehicle test |
| Glance Home-Screen Widget (`SizeMode.Responsive`) | Verified (`WidgetUnitTest` per-`appWidgetId` isolation) | Zero crashes in `logcat` | Pending Pixel Launcher & Samsung One UI resize test |

</details>

---

## Building and Maintainer Docs

<p>
  <a href="./CITATION.cff"><img alt="Citation: CITATION.cff" src="https://img.shields.io/badge/cite-CITATION.cff-0F172A" /></a>
  <a href="https://github.com/BDMGEO/GeoSweep/discussions"><img alt="GitHub Discussions" src="https://img.shields.io/github/discussions/BDMGEO/GeoSweep?color=0284C7" /></a>
  <a href="https://github.com/BDMGEO/GeoSweep/commits/main"><img alt="Last Commit" src="https://img.shields.io/github/last-commit/BDMGEO/GeoSweep/main?color=0369A1" /></a>
</p>

- **Documentation index:** [docs/README.md](docs/README.md)
- **Build & Conda SDK setup:** [docs/development.md](docs/development.md)
- **Authoritative verification status:** [docs/implementation-status.md](docs/implementation-status.md)
- **Emulator quickstart:** [START-EMULATOR.md](START-EMULATOR.md)
- **Android Auto sideload & DHU guide:** [docs/guides/android-auto-developer-mode.md](docs/guides/android-auto-developer-mode.md)
- **Self-hosting OGC endpoints:** [docs/guides/self-hosting-ogc.md](docs/guides/self-hosting-ogc.md)
- **Local website preview:** [docs/components/github-pages-website.md](docs/components/github-pages-website.md#run-the-website-locally)
- **Post-handoff manual steps:** [docs/manual-steps.md](docs/manual-steps.md)
- **Optional/deferred Play track readiness:** [docs/play-track/launch-and-release-readiness.md](docs/play-track/launch-and-release-readiness.md)
- **Repository tooling index:** [tools/README.md](tools/README.md)
- **Community, privacy, security, & notices:** [CONTRIBUTING.md](CONTRIBUTING.md) &bull; [.github/CODE_OF_CONDUCT.md](.github/CODE_OF_CONDUCT.md) &bull; [.github/SUPPORT.md](.github/SUPPORT.md) &bull; [PRIVACY.md](PRIVACY.md) &bull; [SECURITY.md](SECURITY.md) &bull; [.github/ACCESSIBILITY.md](.github/ACCESSIBILITY.md) &bull; [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) &bull; [CITATION.cff](CITATION.cff)

## Driving Safety and Live Data Latency

GeoSweep displays third-party geospatial, weather radar, and environmental telemetry layers that depend on upstream provider cadence, HTTP caching, and network connectivity. Displayed timestamps (`UTC` and local) reflect source scan or model valid times rather than instantaneous ground-truth conditions. Never interact with phone configuration sheets while operating a vehicle, and treat phone, widget, and Android Auto overlays strictly as supplemental situational-awareness instruments rather than primary navigation, official NOAA/NWS warnings, or life-safety alerting systems.

## License, Naming, and Disambiguation

**GeoSweep** (`app.geosweep`) is an independent, noncommercial, open-standards, source-available weather radar and OGC telemetry viewer for the **native Android app (API 26+)**, **Android Auto (API 30+)**, and the no-download [browser web app](https://geosweep.app/app/), built on `OGC API - Tiles`, `OGC API - EDR`, `CRS84`, and `CoverageJSON`.

- **Official Repository:** [`https://github.com/BDMGEO/GeoSweep`](https://github.com/BDMGEO/GeoSweep) is the **sole official GitHub repository** for GeoSweep (`app.geosweep`). This project is unaffiliated with any other similarly named GitHub accounts or organizations.
- **Source Code License:** Open-standards, source-available under the [PolyForm Noncommercial License 1.0.0](./LICENSE) (`https://polyformproject.org/licenses/noncommercial/1.0.0/`), permitting personal, educational, research, and noncommercial use while prohibiting commercial use without prior written permission (commercial licensing inquiries: `support@geosweep.app`).
- **Brand Assets & Non-Affiliation:** The GeoSweep name, Supercell v2 emblem, and brand assets are **All Rights Reserved** for official `BDMGEO/GeoSweep` releases and may not be used to endorse or rebrand derivative builds without permission. No federal trademark registration is currently claimed. Naming due diligence was completed prior to release (December 2026) across mobile software storefronts and U.S. software classifications (Classes 9 and 42); this project is unaffiliated with NOAA, NWS, NASA, or similarly named third-party iOS utilities, gaming services, or industrial products.
- **Full Notice & IP Contact:** See [`NOTICE`](./NOTICE), [`THIRD_PARTY_NOTICES.md`](./THIRD_PARTY_NOTICES.md), and the [Project Naming & Disambiguation Notice](https://geosweep.app/legal.html#naming-disambiguation), or contact `support@geosweep.app`.
