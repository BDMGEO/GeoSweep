<p align="center">
  <img src="./site/assets/geosweep-supercell-v2-animated-256x256.gif" width="128" height="128" alt="GeoSweep Supercell v2 Radar Emblem" />
</p>

# GeoSweep

**GeoSweep** is an Android geospatial situational-awareness application built with MapLibre Native, Jetpack Compose, Jetpack Glance, and the Android for Cars App Library. It brings configurable OGC API - Tiles layers, OGC API - Environmental Data Retrieval (OGC API - EDR) point queries, 6-hour temporal playback, geodesic range rings (`1 mi, 2.5 mi, and 5 mi`), and offline map management across Android phones, home-screen widgets, and projected Android Auto displays.

- **Project website:** [https://bdmgeo.github.io/GeoSweep/](https://bdmgeo.github.io/GeoSweep/) (deployment setup in [GitHub Pages website guide](docs/components/github-pages-website.md))
- **Press Kit & Support:** [Press Kit](https://bdmgeo.github.io/GeoSweep/press-kit.html) • [Support & Troubleshooting](https://bdmgeo.github.io/GeoSweep/support.html)
- **Documentation index:** [docs/README.md](docs/README.md)
- **Authoritative verification status:** [docs/implementation-status.md](docs/implementation-status.md)
- **Build & Conda SDK setup:** [docs/development.md](docs/development.md)
- **Launch & release readiness:** [docs/launch-and-release-readiness.md](docs/launch-and-release-readiness.md)
- **Emulator quickstart:** [START-EMULATOR.md](START-EMULATOR.md)
- **Post-handoff manual steps:** [docs/manual-steps.md](docs/manual-steps.md)
- **Privacy, security & notices:** [PRIVACY.md](PRIVACY.md) • [SECURITY.md](SECURITY.md) • [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)

## Implemented surfaces and capabilities

GeoSweep targets **Android 8.0+ (API 26+)** (`minSdk = 26`, `targetSdk = 35`) as a single-module `:app` Gradle project:

- **Phone HUD (`MainActivity` & Compose sheets):** Edge-to-edge MapLibre Native 11.5.2 map with live location puck, heading fusion, antimeridian-split geodesic range rings (`1 mi, 2.5 mi, and 5 mi`), OGC layer discovery and management (`{z}/{y}/{x}` `WebMercatorQuad` tile templates plus SatCORPS `cloud_eff_particle_size` freshness lookup), OGC API - EDR `CRS84` `POINT(lon lat)` identify requests (`f=json`), and 6-hour temporal playback (OGC observations and IEM N0Q radar).
- **Home-screen widget (`GeoMapAppWidget`):** Jetpack Glance 1.1.1 widget backed by WorkManager snapshots, persisted viewport state, basemap attribution, and heading/range-ring overlays.
- **Android Auto (`GeoCarAppService`):** Projected Android for Cars App Library 1.4.0 experience with Day/Night `openfreemap` MapLibre styles, `CarTimelineStampView`, location/range-ring overlays, and release host allowlist validation.
- **Offline, privacy, and resilience:** Offline region management UI and style composition, Android Keystore (AES-GCM) origin-scoped credential and configuration storage, API 33+ Ed25519 signed-catalog verification with bundled asset fallback, HTTP 429/503 fair-use backoff, 3-crash-in-10-seconds safe-mode recovery, and strictly opt-in local `.geojsonl` drive-track logging (off by default, excluded from backups, with one-tap deletion).

### Verification boundaries

See [docs/implementation-status.md](docs/implementation-status.md) for the exact boundary between **implemented**, **unit-test/build verified**, and **runtime verified** features. Notably, live OGC API - EDR `icoads-sst` identification is blocked by upstream HTTP 500 errors on the configured demo endpoint, offline region downloads, IEM N0Q radar playback, authenticated OGC endpoints, physical GNSS/compass sensors, and live Android Auto Desktop Head Unit (DHU) binding remain unverified at runtime.

## Driving safety and live data latency

GeoSweep displays third-party geospatial, weather radar, and environmental telemetry layers that depend on upstream provider cadence, HTTP caching, and network connectivity. Displayed timestamps (`UTC` and local) reflect source scan or model valid times rather than instantaneous ground-truth conditions. Never interact with phone configuration sheets while operating a vehicle, and treat phone, widget, and Android Auto overlays strictly as supplemental situational-awareness instruments rather than primary navigation or safety-critical alerting systems.

## License & Brand

GeoSweep is an open-standards, source-available application built on `OGC API - Tiles`, `OGC API - EDR`, `CRS84`, and `CoverageJSON`.

- **Source Code License:** GeoSweep's source code is **source-available** under the [PolyForm Noncommercial License 1.0.0](./LICENSE), permitting personal, educational, and noncommercial use while prohibiting commercial use without permission.
- **Commercial Licensing:** For commercial, enterprise, or workplace licensing inquiries, contact `support@geosweep.app`.
- **Brand & Trademarks:** The GeoSweep name, Supercell v2 emblem, and brand assets are **All Rights Reserved** and may not be used to endorse or rebrand derivative builds without permission.
- **Third-Party Notices:** See [THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md) for permissive open-source dependencies (including MapLibre Native, AndroidX, Jetpack Compose, Material 3, Android for Cars App Library, Jetpack Glance, WorkManager, DataStore, OkHttp, and Kotlin Coroutines) and data attributions.
