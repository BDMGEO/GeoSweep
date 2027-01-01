GeoSweep Documentation Hub

# Operator Guides, Self-Hosting, & Compliance Docs

Reference documentation for GeoSweep's Android app and planned v1.1.1 browser app: OGC services, Android Auto, offline maps, widgets, range rings, and browser-based radar use.

Interactive `Ctrl/Cmd+K` documentation search requires JavaScript; all operator guides and policy references are linked directly below and in the sidebar navigation.

**Release status:** The latest signed Android APK is v1.0.1. Android v1.1.1 (`versionCode 10101`, signed APK pending) and the no-download browser app at [/app/](../app/) are the current release. Check the [Capability Matrix](../features.html#capability-matrix) or [Changelog & Roadmap](../changelog.html) for current release status.

## User & Operator Guides

### [GeoSweep Browser App](./browser-app.html)

Use the no-download browser map, request location, configure OGC services, save browser-local basemaps, and understand differences from the Android app.

### [OGC Setup & Data Feeds](./ogc-setup.html)

Configure OGC API - Tiles (`{z}/{y}/{x}`), OGC API - EDR (`POINT(lon lat)` & `f=json`), signed Ed25519 catalogs, and `PortableConfig` JSON.

### [OGC API - EDR Telemetry](./edr-telemetry.html)

Query OGC API - EDR position endpoints in `CRS84`, parse `CoverageJSON` domains and ranges, convert Imperial and Metric units, and inspect bounded HUD summaries.

### [6-Hour Radar Playback](./radar-playback.html)

On-demand MapLibre Native `RasterLayer` opacity swaps, IEM N0Q WMS-T 5-minute UTC cadence, 3-minute safety offset, 2012+ archive windows, and `STALE` lag detection.

### [Android Auto & Offline Maps](./android-auto-and-offline.html)

Passive `WEATHER` coexistence (`MapWithContentTemplate`, Car App Library 1.7.0), `play` and `sideload` speed gating, Coolwalk `stableArea` insets, release host allowlists, and `OFFLINE_CACHEABLE` vs. `REALTIME_NETWORK_ONLY` rules.

### [Widget, Range Rings & HUD](./widget-and-hud.html)

Jetpack Glance widgets, preview-map config, `1 mi, 2.5 mi, and 5 mi` geodesic rings, heading fusion, color-assist radar palette, and Safe Mode recovery.

### [Self-Hosting pygeoapi & Tailscale](./self-hosting.html)

Step-by-step Docker Compose recipe for hosting your own `pygeoapi` OGC API - Tiles and OGC API - EDR server over HTTPS or Tailscale MagicDNS, plus CORS and Android local-network notes.

### [Diagnostics, Backoff & Safe Mode](./diagnostics-and-recovery.html)

Safe-Mode Recovery, HTTP 429 and 503 fair-use cooldowns, signed catalog verification, and redacted diagnostics exports.

### [Portable Config & Keystore Auth](./portable-config.html)

Zero-secret `PortableConfig` v1 JSON and QR migration across Android devices with Keystore AES-GCM credential encryption.

### [Science & Geodesic Accuracy](./science-and-accuracy.html)

`STALE` calibration, IEM N0Q dBZ reflectivity scales, and spherical great-circle rings and antimeridian splitting.

## Engineering & Verification

### [CI/CD & Release Pipeline](./ci-cd.html)

GitHub Actions triggers, Android and site validation, release builds, coverage artifacts, and Pages deployment.

### [Coverage & Testing](./coverage-and-testing.html)

JaCoCo scope, repository thresholds, generated reports, and limits of automated verification.

## Policy, Security, & Release Resources

### [Privacy Policy](../privacy.html)

On-device GPS processing, zero ad or analytics SDKs, Keystore credential storage, optional `.geojsonl` tracks, and zero-cookie web analytics.

### [Security Architecture](../security.html)

Origin-scoped credential injection, signed catalog verification, scoped network security, and disclosure policy.

### [Open-Source Notices](../notices.html)

Third-party license disclosures for GeoSweep dependencies.
