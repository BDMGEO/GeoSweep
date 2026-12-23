<p align="center">
  <img src="./site/assets/geosweep-supercell-v2-animated-256x256.gif" width="128" height="128" alt="GeoSweep Supercell v2 Radar Emblem" />
</p>

# GeoSweep

**GeoSweep** is an Android geospatial situational-awareness application built with MapLibre Native, Jetpack Compose, Jetpack Glance, and the Android for Cars App Library. It brings configurable OGC API - Tiles layers, OGC API - Environmental Data Retrieval (OGC API - EDR) point queries, 6-hour temporal playback, geodesic range rings (`1 mi, 2.5 mi, and 5 mi`), and offline map management across Android phones, home-screen widgets, and projected Android Auto displays.

- **Project website:** [https://geosweep.app/](https://geosweep.app/) (deployment setup in [GitHub Pages website guide](docs/components/github-pages-website.md))
- **Press Kit & Support:** [Press Kit](https://geosweep.app/press-kit.html) • [Support & Troubleshooting](https://geosweep.app/support.html)
- **Documentation index:** [docs/README.md](docs/README.md)
- **Authoritative verification status:** [docs/implementation-status.md](docs/implementation-status.md)
- **Build & Conda SDK setup:** [docs/development.md](docs/development.md)
- **Launch & release readiness:** [docs/launch-and-release-readiness.md](docs/launch-and-release-readiness.md)
- **Emulator quickstart:** [START-EMULATOR.md](START-EMULATOR.md)
- **Post-handoff manual steps:** [docs/manual-steps.md](docs/manual-steps.md)
- **Privacy, security & notices:** [PRIVACY.md](PRIVACY.md) • [SECURITY.md](SECURITY.md) • [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)

## Implemented surfaces and capabilities

GeoSweep targets **Android 8.0+ (API 26+)** (`minSdk = 26`, `targetSdk = 36`) as a single-module `:app` Gradle project:

- **Phone HUD (`MainActivity` & Compose sheets):** Edge-to-edge MapLibre Native 11.8.0 map with live location puck, heading fusion, antimeridian-split geodesic range rings (`1 mi, 2.5 mi, and 5 mi`), OGC layer discovery and management (`{z}/{y}/{x}` `WebMercatorQuad` tile templates), OGC API - EDR `CRS84` `POINT(lon lat)` identify requests (`f=json`), and 6-hour temporal playback (OGC observations and IEM N0Q radar) with 6-hour disk retention of downloaded radar and active imagery tiles across app restarts (isolated from persistent offline basemaps).
- **Home-screen widget (`GeoMapAppWidget`):** Jetpack Glance 1.1.1 widget backed by WorkManager snapshots, persisted viewport state, basemap attribution, and heading/range-ring overlays.
- **Android Auto (`GeoCarAppService`):** Projected Android for Cars App Library 1.7.0 experience with Day/Night `openfreemap` MapLibre styles, `CarTimelineStampView`, location/range-ring overlays, and release host allowlist validation.
- **Offline, privacy, and resilience:** Offline region management UI and style composition, Android Keystore (AES-GCM) origin-scoped credential and configuration storage, API 33+ Ed25519 signed-catalog verification with bundled asset fallback, HTTP 429/503 fair-use backoff, 3-crash-in-10-seconds safe-mode recovery, and strictly opt-in local `.geojsonl` drive-track logging (off by default, excluded from backups, with one-tap deletion).

### Verification boundaries

See [docs/implementation-status.md](docs/implementation-status.md) for the authoritative boundary between **implemented**, **build/test verified**, and **runtime verified** features:

| Surface / Path | Build & Unit Tests | Emulator (API 35) | Physical Hardware / DHU |
| :--- | :--- | :--- | :--- |
| Dual-flavor build (`play` / `sideload`), `targetSdk = 36`, 16 KB ELF alignment | Verified (`lintVitalPlayRelease`, `verify_16kb_elf_alignment.py`) | Verified (`app.geosweep.debug`, `GeoSweepSmokeTest`) | Pending 16 KB API 36 device cold launch |
| Phone HUD, FTUE, Night/Daylight theme, CUD palette, Diagnostics | Verified (JUnit + Compose smoke test) | Verified visually | Pending 1.5x–2.0x TalkBack pass |
| OGC API - EDR Point Identify | Verified (`EdrEndpointResolverAndFallbackTest`, `OgcAndTimelineRegressionTest`) | Verified error/retry UI & zero auto-500m egress | Pending live `edr.geosweep.app` / `api.weather.gov` pass |
| Offline region downloads (`127.0.0.1` loopback) | Verified (`OfflineRegionPolicyTest`, `OfflineStyleComposerTest`) | Verified download progression (`338 / 417 resources`) | Pending 100% download + Airplane Mode cutover |
| 6-hour IEM N0Q radar playback & `STALE >= 10 min` | Verified (`TemporalPlaybackControllerTest`, `StaleDataPolicyTest`, `SixHourImageryCacheTest`, `TemporalFrameCachePersistenceTest`, and `NexradHistoryWindowAndPreferencesTest`) | Verified initial live radar tiles (`48` cached, `100%` hit); close/reopen cache retention not yet run | Pending close/reopen check & 10-min continuous VRAM/thermal soak |
| Authenticated OGC endpoints (Keystore AES-GCM) | Verified (`OgcCredentialAesGcmTest`, `OgcCredentialOriginTest`) | Verified persistence across force-stop | Pending live authenticated HTTPS server pass |
| Physical GNSS / compass fusion & VPN handoff | Verified (`LiveGeoRepositoryTest`, `NetworkHardeningTest`) | Verified simulated GPS & HTTP 429 cooldown | Pending real drive, tunnel loss, & Wi-Fi/5G/VPN test |
| Android Auto (`WEATHER` + `MapWithContentTemplate`) | Verified across both `play` and `sideload` unit test suites | Emulator stub only (no head-unit server) | Pending live DHU (`desktop-head-unit.exe`) & vehicle test |
| Glance Home-Screen Widget (`SizeMode.Responsive`) | Verified (`WidgetUnitTest` per-`appWidgetId` isolation) | Zero crashes in `logcat` | Pending Pixel Launcher & Samsung One UI resize test |

## Driving safety and live data latency

GeoSweep displays third-party geospatial, weather radar, and environmental telemetry layers that depend on upstream provider cadence, HTTP caching, and network connectivity. Displayed timestamps (`UTC` and local) reflect source scan or model valid times rather than instantaneous ground-truth conditions. Never interact with phone configuration sheets while operating a vehicle, and treat phone, widget, and Android Auto overlays strictly as supplemental situational-awareness instruments rather than primary navigation or safety-critical alerting systems.

## License, Naming & Disambiguation

**GeoSweep** (`app.geosweep`) is an independent, non-commercial, open-standards, source-available weather radar and OGC telemetry viewer for **Android (API 26+)** and **Android Auto (API 30+)** built on `OGC API - Tiles`, `OGC API - EDR`, `CRS84`, and `CoverageJSON`, distributed directly via signed [GitHub Releases](https://github.com/BDMGEO/GeoSweep/releases) (not listed on Google Play or the Apple App Store; no iOS or Apple CarPlay build).

- **Source Code License:** Open-standards, source-available under the [PolyForm Noncommercial License 1.0.0](./LICENSE) (`https://polyformproject.org/licenses/noncommercial/1.0.0/`), permitting personal, educational, and noncommercial use while prohibiting commercial use without prior written permission (commercial licensing inquiries: `support@geosweep.app`).
- **Brand Assets & Non-Affiliation:** The GeoSweep name, Supercell v2 emblem, and brand assets are **All Rights Reserved** for official `BDMGEO/GeoSweep` releases and may not be used to endorse or rebrand derivative builds without permission. No federal trademark registration is currently claimed. Naming due diligence was completed prior to release (December 2026) across mobile software storefronts and U.S. software classifications (Classes 9 and 42); this project is unaffiliated with similarly named third-party iOS utilities, gaming services, or industrial products.
- **Full Notice & IP Contact:** See [`NOTICE`](./NOTICE), [`THIRD_PARTY_NOTICES.md`](./THIRD_PARTY_NOTICES.md), and the [Project Naming & Disambiguation Notice](https://geosweep.app/legal.html#naming-disambiguation), or contact `support@geosweep.app` (permissive open-source dependencies include MapLibre Native, AndroidX, Jetpack Compose, Material 3, Android for Cars App Library, Jetpack Glance, WorkManager, DataStore, OkHttp, and Kotlin Coroutines).
