<!-- GENERATED FROM CHANGELOG.json BY maintaining-metrics-changelog — DO NOT EDIT MANUALLY. -->
<!-- Update CHANGELOG.json (or changelog.d/*.json) via scripts/changelog_manager.py and re-render. -->

# Changelog

All notable changes to **GeoSweep** are recorded canonically in `CHANGELOG.json` and rendered deterministically here.

This changelog follows structured Fixes, Changes, and Improvements sections inspired by [Keep a Changelog](https://keepachangelog.com/en/2.0.0/) and uses [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [1.1.2] - 2027-01-01

Add Android location diagnostics with four GNSS views, session timing, and redacted snapshots. Separate Android job IDs for offline maps and scheduled work, improve localized labels, and keep catalog filters visible on narrow screens. Update Android libraries and pin the upstream Pillow fix in development tools.

### Fixes

- **Release verification**: Align the published release history and APK checks in `README.md`, `CHANGELOG.json`, and `site/beta.html` with GitHub Releases. Performance: N/A (documentation only). (`d9da81b`)
- **Mobile catalog overflow**: Wrap feed filters in `site/styles.css`. Performance: N/A (responsive layout fix). (`c20fe8c`)
- **Android lint**: Address 106 findings in `app/`, including overlapping job IDs, locale handling, resource usage, logging and trace cleanup. Performance: N/A (correctness and lint compliance). (`e44794e`)
- **Pillow advisory**: Pin the upstream fix for CVE-2026-137940 by commit and archive digest in `requirements-dev.txt`. Performance: N/A (development dependency security fix). (`e44794e`)
- **Daylight HUD**: Restore the established Live green in `Color.kt` so the accessible status badge matches the trusted reference image. Performance: N/A (color token). (`f6c8322`)
- **Android lint**: Remove redundant API 26 checks in `DiagnosticsGnssMonitor.kt` and use the preferences edit extension in `Theme.kt`. Performance: N/A (API cleanup). (`f6c8322`)
- **Sharing guidance**: Document one-time coordinate consent in `PRIVACY.md`. Performance: N/A (privacy documentation). (`4fbb6aa`)
- **Satellite counts**: Distinguish spacecraft from frequency channels in `GnssDiagnosticsMath.kt` and retain session time to first fix in `GnssStatusMonitor.kt` when Diagnostics opens after acquisition. Performance: N/A (correctness change). (`6ef750e`)

### Changes

- **Browser guidance**: Update the operator guides, navigation, policy disclosures, and generated mirrors under `site/`. Record remaining external checks in `docs/implementation-status.md`. Performance: N/A (static content and metadata only). (`d9da81b`)
- **Hermetic review coverage**: Add browser and Android tests in `tests/e2e` and `app/src/test`. Performance: N/A (test coverage). (`c20fe8c`)
- **API contracts**: Add provider and consumer checks in `contracts`. Performance: N/A (contract testing). (`c20fe8c`)
- **Parallel review jobs**: Run independent checks and publish galleries in `.github/workflows`. Performance: N/A (CI orchestration). (`c20fe8c`)
- **Dependency catalog**: Centralize Android versions in `gradle/libs.versions.toml` and refresh release inventories, notices and compatibility tests. Performance: N/A (dependency maintenance). (`e44794e`)
- **Dashboard structure**: Separate displayed metrics in `GnssMetric.kt`, isolate height conversion in `DiagnosticsSheet.kt` and name signal bands in `GnssLensCommon.kt`. Scope Detekt exceptions to UI and protocol conventions. Performance: N/A (presentation refactor). (`f6c8322`)
- **Phone guide**: Explain location providers and all four receiver views in `docs/guides/gnss-and-location.md` and the website guides. Performance: N/A (documentation only). (`4fbb6aa`)
- **Receiver diagnostics**: Add lock scoring, skyplot, spectrum and Lab views in `GnssDiagnosticsCard.kt`. Scope raw measurement and NMEA listeners to the active diagnostics sheet in `DiagnosticsSheet.kt`. Performance: N/A (new telemetry has no equivalent baseline). (`6ef750e`)
- **Snapshot privacy**: Exclude coordinates by default from clipboard and JSON snapshots in `GnssActions.kt` and limit coordinate consent to one export. Performance: N/A (user-initiated export). (`6ef750e`)

### Improvements

- **Regression coverage**: Exercise receiver callbacks, session timing, Lab readings and snapshot actions in `DiagnosticsGnssMonitorTest.kt`, `GnssStatusMonitorCoverageTest.kt` and `GnssDiagnosticsCardCoverageTest.kt`. Performance: N/A (tests only). (`f6c8322`)
- **Field testing**: Separate emulator results from hardware checks in `docs/manual-steps.md` and the QA matrix. Performance: N/A (test instructions). (`4fbb6aa`)
- **Accessibility**: Exercise large text and skyplot accessibility actions in `GnssDashboardAccessibilityTest.kt` on Android 16. Performance: N/A (instrumentation coverage). (`6ef750e`)

## [1.1.1] - 2027-01-01

The signed Android APK and [browser web app](https://geosweep.app/app/) are available. This release supersedes 1.1.0 and includes platform location, GNSS diagnostics, and PMTiles basemaps. Default Point Identify uses NOAA/NWS within supported US areas. Earlier Open-Meteo experiments do not describe the final routing. Cross-browser and physical hardware QA remain open.

### Fixes

- **Live weather tiles**: Use the direct IEM tile host in `site/app/catalog.js` to avoid a redirect blocked by browser cross-origin checks. Performance: N/A (endpoint correction). (`22a57d8`)
- **Identify state**: Keep the current request in `LiveGeoRepository.kt` when delayed location or configuration updates arrive. Performance: N/A (state consistency fix). (`c3cd66a`)
- **Location Direction Glyph**: Replace the location marker with a crosshair around a filled direction triangle in `site/app/index.html`; style it in `site/app/hud.css`. Performance: N/A (static SVG and CSS). (`b5053dc`)
- **Identify Information Dot**: Fill the center dot so the crosshair reads as an information i in `site/app/hud.css`. Performance: N/A (static icon styling). (`b5053dc`)
- **Playback Icon Centering**: Center the 22px play/pause SVG inside the 48px button using flexbox in `site/app/hud.css`. Performance: N/A (static CSS). (`b5053dc`)
- **Radar history**: Request timestamped IEM mosaics in `site/app/tiles.js` and fall back to WMS on transport failures. Keep `site/app/catalog.js` aligned with the phone catalog. Performance: N/A (provider compatibility). (`a2d3808`)
- **Range Ring Geometry**: Update `site/app/rings.js` and `site/app/main.js` with fixed geodesic dashes, labels, and antimeridian handling. Performance: `site/app/rings.js` ring_generation 21.0273 -> 81.9177 us (+289.58%, 0.26x slower, n=20, p=0). (`72490b3`)
- **Recenter Behavior**: Preserve camera orientation when recentering in `app/src/main/java/com/geoauto/app/ui/MainActivity.kt` and update the icon. Performance: N/A (interaction control). (`72490b3`)
- **Control icons**: Update location, identify and playback icons in `site/app/index.html` and `site/app/hud.css`, preserving playback labels in `site/app/main.js`. Performance: N/A (visual controls outside hot paths). (`72bee25`)
- **Cached shell**: Increment the version in `site/app/sw.js` to refresh changed assets. Performance: N/A (cache version update). (`72bee25`)
- **Label collisions**: Hide crowded ring labels and configure map label placement in `site/app/main.js`, `site/app/rings.js`, `site/app/map-labels.js`, and `site/app/offline.js`. Performance: N/A (bounded label visibility checks). (`8bcd2da`)
- **Cached assets**: Update the web app shell cache in `site/app/sw.js`. Performance: N/A (cache configuration). (`8bcd2da`)

### Changes

- **App cache**: Refresh the shell cache in `site/app/sw.js` and update the host in `tools/checks/check_webapp_browser.py` and `tools/tests/webapp/tiles.test.mjs`. Performance: N/A (cache version and tests). (`22a57d8`)
- **Device-Zone Timestamps**: Render radar, playback, diagnostics, and forecast timestamps in the current device time zone in `site/app/local-time.js`, `site/app/radar.js`, `site/app/playback.js`, `site/app/diagnostics.js`, and `site/app/identify.js`. Performance: N/A (user-facing time formatting). (`feea4bb`)
- **Archive Time Zone**: Add device-time and UTC archive input modes, update bounds after device-zone changes, and reject nonexistent daylight-saving times in `site/app/index.html` and `site/app/main.js`. Performance: N/A (archive input handling). (`feea4bb`)
- **Freshness pill**: Show the displayed frame time and distinguish live, stale and paused states in `site/app/radar.js` and `site/app/hud.css`. Keep distance labels clear of the reticle in `site/app/rings.js` and refresh the shell in `site/app/sw.js`. Performance: N/A (display and cache version changes). (`a2d3808`)
- **Map Controls**: Update location, heading, playback, and settings controls in `site/app/index.html`, `site/app/location-panel.js`, and `site/app/hud.css`. Performance: N/A (interface controls). (`72490b3`)
- **Editor Hook Compatibility**: Run the repository hook checks through Python in `.claude/settings.json` and update `.vscode/settings.json`. Performance: N/A (developer configuration). (`72490b3`)
- **Collections Browser Removal**: Remove the GeoMet browser and its supporting code from `site/app/index.html` and `site/app/main.js`. Performance: N/A (interface removal). (`b559a57`)

### Improvements

- **Radar status**: Restore the 48px touch target and theme colors in `site/app/hud.css` while retaining an amber warning for stale frames. Performance: N/A (visual styling). (`22a57d8`)
- **Playback continuity**: Share overlapping tile requests in `site/app/tiles.js`, select the next lower radar zoom in `site/app/playback.js` and skip an isolated gap in `site/app/main.js`. Cover playback controls in `tools/checks/check_webapp_browser.py`. Performance: N/A (request sharing verified with a fixture, live timings vary by provider). (`a2d3808`)

## [1.1.0] - 2027-01-01

Published at 02:53 UTC and superseded by 1.1.1 at 06:19 UTC. The following development entries include intermediate routing and cache changes. Open-Meteo was removed from default Identify routing before 1.1.1 shipped.

### Fixes

- **Synchronize Radar Playback With Rendering**: Wait for MapLibre rendering before advancing radar playback, preserve the visible frame while upcoming tiles load, pause after a 30-second rendering timeout, prioritize radar metadata without bypassing shared rate limits, preserve failed tile diagnostics until retries succeed, and isolate widget cache misses from radar health reporting (`app/src/main/java/com/geoauto/app/temporal/TemporalPlaybackController.kt`, `app/src/main/java/com/geoauto/app/widget/WidgetSnapshotWorker.kt`). Performance: N/A (Historical commit without .perf-evidence benchmark artifact.). (`e045988`)
- **Prioritize Latest Radar and Prevent Startup Bursts**: Resolve live NEXRAD timestamps from published IEM metadata, enforce shared request pacing and concurrency limits, prioritize recent imagery over queued historical requests, respect HTTP 429 cooldowns while preserving cached tiles, and align OGC requests with source-specific temporal metadata (`core/src/main/java/com/geoauto/app/temporal/`, `app/src/main/java/com/geoauto/app/network/`). Performance: N/A (Historical commit without .perf-evidence benchmark artifact.). (`7ae3bbe`)
- **Limit Viewport Tile Requests and Reuse Cache**: Prevent redundant zoom, overlay, and playback tile requests, coordinate concurrent downloads while honoring service cache rules, serve eligible cached tiles during rate-limit cooldowns, and expand Diagnostics traffic counters (`app/src/main/java/com/geoauto/app/network/TileReuseInterceptor.kt`, `app/src/main/java/com/geoauto/app/ui/diagnostics/`). Performance: N/A (Historical commit without .perf-evidence benchmark artifact.). (`9a7ab68`)
- **Persist Historical Radar Tiles Across Restarts**: Disable lower-zoom prefetching and unnecessary timeline probes, limit paused rendering to the selected scan, coordinate duplicate tile downloads across phone and Android Auto, reuse eligible historical radar tiles across app restarts, and preserve cached tile access during rate-limit cooldowns (`app/src/main/java/com/geoauto/app/network/`, `app/src/main/java/com/geoauto/app/temporal/`). Performance: N/A (Historical commit without .perf-evidence benchmark artifact.). (`989eec0`)
- **Point Telemetry Routing and Open-Meteo Fallback**: Match legacy EDR endpoints by exact HTTPS origin and path, route NWS 5xx responses to Open-Meteo with hardened telemetry parsing, use Census-derived boundaries for default provider selection, expose built-in telemetry sources in catalog presets, and update privacy disclosures (`core/src/main/java/com/geoauto/app/data/`, `workers/edr-bridge/edr-bridge-worker.js`). Performance: N/A (Historical commit without .perf-evidence benchmark artifact.). (`b984787`)
- **Require Service Setup Before Endpoint Checks**: Display a muted Set Up Service button when no custom OGC service is configured, open Custom OGC Server settings when tapped, and enable Run Check only after service configuration (`app/src/main/java/com/geoauto/app/ui/diagnostics/`, `app/src/main/java/com/geoauto/app/ui/ogc/CustomOgcServerScreen.kt`). Performance: N/A (UI state guard outside benchmarked hot path.). (`2212a15`)
- **Stabilize Async Android Tests and Coverage Runs**: Stabilize asynchronous assertions in LocationAndRangeOverlayManager and TemporalPlaybackController behavior tests and synchronize the EDR cancellation assertion in CoreClientsAndCacheEdgeCasesTest so coverage badge runs pass reliably (`app/src/main/java/com/geoauto/app/map/LocationAndRangeOverlayManager.kt`, `app/src/main/java/com/geoauto/app/temporal/TemporalPlaybackController.kt`, `core/src/test/java/com/geoauto/app/data/CoreClientsAndCacheEdgeCasesTest.kt`). Performance: N/A (Test synchronization and async stabilization.). (`e49ae5d`)

### Changes

- **Replace Boolean Flags With Sealed State Machines**: Eliminate invalid flag combinations across GeoSweepFtueGate (FtueStep/NotificationPrompt/FtueEffect), LiveGeoRepository (LocationState/IdentifyState), TemporalPlaybackController (PlaybackPhase/RefreshDecision), OfflineCacheManager (OfflineRegionPhase), DiagnosticsSheet (typed status sealed types), and HeadingFusionState (MotionMode) (`app/src/main/java/com/geoauto/app/ui/ftue/`, `app/src/main/java/com/geoauto/app/data/`, `app/src/main/java/com/geoauto/app/temporal/`, `app/src/main/java/com/geoauto/app/offline/`, `app/src/main/java/com/geoauto/app/ui/diagnostics/`). Performance: N/A (Architectural refactor without runtime benchmark.). (`36f46e7`)
- **Extract Cohesive Modules and Add Property Tests**: Split LiveGeoRepository, TemporalPlaybackController, CatalogRepository, CarMapRenderer, OfflineCacheManager, OgcEdrClient, HeadingSensorFusion, and MainActivity into focused modules; add KeystoreAesGcmBox; cache Open-Meteo lookups in Cloudflare edge cache (180 s TTL) with optional RATE_LIMITER; recover orphaned keepPausedAfterLoad widget state; and add 9 mock-free property tests in StateMachineAndSyncPropertyTest (`app/src/main/java/com/geoauto/app/`, `core/src/main/java/com/geoauto/app/`, `workers/edr-bridge/edr-bridge-worker.js`). Performance: N/A (Modular extraction and reliability hardening without perf_compare artifact.). (`6c1ac31`)
- **Extract Shared Core/UI/Widget Modules**: Add DefaultEndpoints, WebMercator, and Formatters to :core; split WidgetSnapshotWorker, CarMapRenderer, TemporalPlaybackController, MainActivity, DiagnosticsSheet, OfflineBasemapsScreen, CustomOgcServerScreen, and SettingsAboutScreen; move URL SHA-256 hashing out of TileTraffic.record lock; and add a fast-path check in SlidingRasterFramePool before allocations (`core/src/main/java/com/geoauto/app/`, `app/src/main/java/com/geoauto/app/`). Performance: N/A (Refactor and hot-path cleanup without .perf-evidence artifact.). (`63db363`)
- **Extract Temporal, Offline, and Widget Policies**: Add focused planning, metadata, and publication modules across temporal playback, offline regions, and widget snapshots, while tightening network and validation helpers (`app/src/main/java/com/geoauto/app/temporal/`, `app/src/main/java/com/geoauto/app/offline/`, `app/src/main/java/com/geoauto/app/widget/`). Performance: N/A (Architectural refactor without runtime benchmark.). (`de8526a`)
- **Consolidate Networking Helpers and NWS Edge Cache**: Extract Response.isPureCacheHit(), HttpUrl.hasSameOrigin(), and SixHourImageryCachePolicy helpers; reuse MAX_TILE_RESPONSE_BYTES in OkHttpTemporalFramePreloader; skip CacheStatsTracker for local cooldown responses; add Cloudflare edge caching for NWS station observations; and tighten CI artifact retention (`app/src/main/java/com/geoauto/app/network/`, `workers/edr-bridge/edr-bridge-worker.js`, `.github/workflows/android-ci.yml`). Performance: N/A (Consolidation and edge-cache wiring without perf_compare artifact.). (`01bc2bd`)
- **Reorganize Scripts, Tools, and Docs Layout**: Reorganize tools/ scripts into checks/, builders/, android/, release/, and tests/ subfolders (with hardened hardware/release scripts and BOM cleanup); group docs/ into guides/, operations/, and play-track/ with updated links; align generators and print pack with v1.0.1; remove obsolete website prototypes; regenerate site/docs mirrors and llms-full.txt; and document active GitHub rulesets (Protect main 30951114, Protect release tags 30951115) and the production-release reviewer (`tools/README.md`, `docs/README.md`, `docs/operations/release-signing-runbook.md`, `AGENTS.md`). Performance: N/A (Tooling, repository layout, and documentation updates.). (`c2dda9f`)
- **Configs, Git Hooks, and Local CI**: Add `.pre-commit-config.yaml`, `pyproject.toml`, `.htmlvalidate.json`, `biome.json`, `.markdownlint-cli2.jsonc`, `.typos.toml`, `.lighthouserc.json`, `.githooks/`, `.claude/hooks/`, and `tools/automation/run-ci-local.ps1` to standardize local and agent checks. Performance: N/A (tooling, hooks, and CI configuration). (`67690f3`)
- **QA Checklists and Markdown Hygiene**: Add `docs/checklists/` (a11y, live QA, media pipeline, screenshot sanitization), update `docs/README.md` and `tools/README.md`, and normalize bullet markers and trailing newlines in 5 existing docs. Performance: N/A (documentation only). (`67690f3`)

### Improvements

- **Modernize Cache & Storage Diagnostics Card**: Redesign the Cache & Storage diagnostics card with clearer visual cache breakdowns, storage status cues, and updated layout styling (`app/src/main/java/com/geoauto/app/ui/diagnostics/`). Performance: N/A (UI presentation enhancement with no runtime benchmark.). (`328f97c`)
- **Expand Test Suite Coverage and Self-Hosted Badge**: Add 40+ unit and behavior test suites across :core and :app (raising measured coverage at commit time), fix 4 bugs in GeoWeatherCarScreen, MainActivity, CustomOgcServerScreen, and DriveTrackExporter, and add tools/builders/build_coverage_badge.py with CI badge publishing (`app/src/test/`, `core/src/test/`). Performance: N/A (Test expansion and CI badge tooling.). (`d95c016`)
- **Expand Android CI, Verification, and Monitoring**: Align Android CI, CodeQL, and release workflows with compile SDK 37.2; run both flavor unit tests, full release lint, and unsigned release APK builds on PRs; add API 35 instrumentation plus nightly API 26, API 36, and 16 KB emulator jobs; add Roborazzi HUD screenshots, Spotless, Detekt, Dependency Guard, CycloneDX SBOMs, Macrobenchmark schedules, 64 MiB APK size budget, and 33% combined line-coverage floor; and resolve 32 full-lint errors per flavor. Local run recorded 2,128 unit tests passed and 33.26% combined line coverage (`.github/workflows/android-ci.yml`, `.github/workflows/codeql.yml`, `.github/workflows/release.yml`, `app/build.gradle.kts`). Performance: N/A (CI pipeline and lint remediation without perf_compare artifact.). (`0ce6bc0`)
- **Automated Checks and CI Workflows**: Add `check_docs_hygiene.py`, `check_web_hygiene.py`, `check_changes.py`, `check_icons.mjs`, unit tests under `tools/tests/`, and GitHub Actions workflows (`link-check.yml`, `health-check.yml`, `a11y-check.yml`, `post-deploy-verify.yml`). Performance: N/A (CI and static verification tooling). (`67690f3`)
- **Site Resilience and Playwright E2E**: Wrap `:hover` rules in `@media (hover: hover)` and add skeleton/degraded utilities in `site/styles.css`; add `safeStorage`, `fetchJson` (`timedOut`-aware `AbortController`), and `runViewTransition` in `site/app.js`; harden `site/status.js` and `site/hero-map.js`; add `playwright.config.mjs` and `tests/e2e/`. Performance: N/A (resilience guards and E2E test suite). (`67690f3`)

## [1.0.1] - 2026-12-28

Widget freshness and rendering fixes, smoother temporal playback, Diagnostics upgrades, Android Auto listing compliance, :core extraction, dependency updates, and 8 audit rounds of security/reliability hardening.

### Security

- **Audit Remediations Across 8 Rounds**: Harden domain, security, temporal, retry, and concurrency invariants across implicit state machines and eight audit rounds; remediate web, worker, CI, and Android audit findings; and add deterministic property tests plus executable repo policy guardrails (`core/src/main/java/com/geoauto/app/`, `app/src/main/java/com/geoauto/app/`, `tools/checks/validate_repo_policy.py`). Performance: N/A (Security and reliability hardening without perf_compare artifact.). (`fd5baa9`)

### Fixes

- **Widget Freshness, Rendering, and Config UX**: Align the Glance widget LIVE timestamp with upstream tile headers and enforce the 10-minute STALE threshold; refine widget UI with drop-in configuration and status-pill bandwidth control; fix overlay z-order, drop bottom pills, add a preview map, improve raster basemap tiles and latest NEXRAD fallback, and bump widget User-Agent to GeoSweep/1.0.1 (`app/src/main/java/com/geoauto/app/widget/`). Performance: N/A (Release summary compiled from git history without perf_compare artifact.). (`772038d`)
- **Temporal Playback Sync and Frame-Swap Stability**: Sync newly available frames into the pool, load the latest frame before starting backfill to avoid rate limits, eliminate frame-swap flash and preload activation race conditions, refresh timelines immediately on history-window changes, anchor live progress to real time with 15 s HUD clock ticks, and clear Kotlin/M3 warnings (`app/src/main/java/com/geoauto/app/temporal/`). Performance: N/A (Release summary compiled from git history without perf_compare artifact.). (`01b4296`)
- **Diagnostics Crash Fix, Alerts, and Export Upgrades**: Prevent a crash when opening Diagnostics and add all-pages render smoke tests; add the Radar Time-Slice Health card, dismissible failure/rate-limit banners, DiagnosticsMessageCenter, and Clear Cache action; standardize readable labels (replacing n=); and enrich redacted exports with UTC timestamps, backoff hosts, hints, and system share (`app/src/main/java/com/geoauto/app/ui/diagnostics/`). Performance: N/A (Release summary compiled from git history without perf_compare artifact.). (`2baab42`)
- **Android Auto Listing and Content Template Compliance**: Add the required content template, guard native map initialization, surface a location notice, add a POI fallback category so Android Auto lists GeoSweep, and add the Developer Mode and Unknown sources guide (`app/src/main/java/com/geoauto/app/car/`, `docs/guides/`). Performance: N/A (Release summary compiled from git history without perf_compare artifact.). (`a39f702`)

### Changes

- **Upgrade Toolchain, SDK 37.2, and Dependencies**: Align Gradle 9.6.0 / 9.9.4, AGP 9.5.3, Kotlin 2.4.21 (pinned for CodeQL), MapLibre 13.8.1, OkHttp 5.5.1, Compose BOM 2026.12.00, Coroutines 1.11.0, WorkManager 2.12.0, Location 21.4.0, org.json 20261213, and compileSdk 37.2; switch Dependabot to monthly grouped updates; and upgrade GitHub Actions to Node.js 24 versions (`gradle/libs.versions.toml`, `app/build.gradle.kts`, `.github/workflows/`). Performance: N/A (Dependency and toolchain upgrade.). (`655057c`)
- **Release v1.0.1 Metadata, Site, and Docs Refresh**: Bump version to 1.0.1 (versionCode 10001), fix release build memory limits, register ComponentActivity for release Robolectric smoke tests, refresh Dover, DE app screenshots and gallery copy, update privacy/security docs, OGC form, maskable icon, and LLM corpus, and publish v1.0.1 release notes and Atom feed (`app/build.gradle.kts`, `site/changelog.html`, `site/changelog.xml`). Performance: N/A (Release packaging and documentation update.). (`1a2a06d`)

### Improvements

- **Extract Pure-JVM Core Module and Speed Up Builds**: Extract the pure-JVM :core module, remove dead code and unused resources, optimize Gradle builds, validation tooling, CI, web, worker, and app hot paths, enforce battery-friendly WorkManager constraints with exponential backoff, and reduce Compose recompositions and draw-phase allocations (`core/`, `app/`, `build.gradle.kts`). Performance: N/A (Historical commit without .perf-evidence benchmark artifact.). (`33f8c60`)
- **Single-Line Feed Pill, Layer Sync, and Offline UI**: Replace stacked radar alert banners with a single-line feed status pill; enforce a single active catalog layer with wired temporal presets; hide the MapLibre logo and compass rose on phone and Android Auto maps; add offline region boundary previews and selected-row highlighting; and replace Default History toggle with a slider (`app/src/main/java/com/geoauto/app/ui/`). Performance: N/A (UI improvement outside benchmarked hot path.). (`42561f7`)

## [1.0.0] - 2026-12-24

Initial public signed release of GeoSweep (app.geosweep) for Android 16 (API 36), featuring 6-hour radar persistence, OGC API - EDR routing, Glance home-screen widget, 16 KB ELF verification, and geosweep.app compliance.

### Security

- **Security, Privacy, and Offline Recovery Hardening**: Remediate P0-P3 and Round 2 audit findings across network security, SSRF/payload caps, credential isolation, location privacy, deep-link validation, LocalNetworkGuard, backup exclusions, loopback style server restarts, and offline recovery; resolve MapLibre and memory-pressure deprecations (`app/src/main/java/com/geoauto/app/`, `app/src/main/res/xml/`). Performance: N/A (Security and reliability remediation without perf_compare artifact.). (`241060e`)
- **geosweep.app CSP, Legal Disambiguation, and GEO**: Publish legal.html naming disambiguation, enforce zero 'unsafe-inline' CSP and HTTP security headers across _headers and all HTML pages, eliminate innerHTML from app.js and status.js, add OpenFreeMap to VersaTiles failover and antimeridian ring splitting to hero-map.js, add live probes on status.html, and sync PolyForm Noncommercial 1.0.0 notices and docs (`site/`, `tools/checks/validate_site.py`). Performance: N/A (Website security, accessibility, and compliance updates.). (`33bdc18`)

### Fixes

- **OGC API - EDR Routing and Bridge Worker Hardening**: Route US coordinates directly to NOAA/NWS (api.weather.gov) via EdrEndpointResolverAndFallback, prepare the Cloudflare Worker EDR bridge (edr-bridge-worker.js) with split US coverage boxes and NWS wind-unit conversion, add VersaTiles Eclipse/Colorful failover basemaps, update GOES-East Band 13 to goes_east_conus_ch13, and normalize sentinel CoverageJSON values (`core/src/main/java/com/geoauto/app/data/`, `workers/edr-bridge/edr-bridge-worker.js`). Performance: N/A (Release summary compiled from git history without perf_compare artifact.). (`9999c0c`)

### Improvements

- **Persistent 6-Hour Radar and Imagery Tile Retention**: Add SixHourImageryCachePolicy and FileTemporalFrameCacheIndex to retain downloaded radar and active imagery tiles in the 250 MiB ogc_shared_http_cache across app restarts within the rolling 6-hour window, persist active layer visibility/opacity/playback mode, and add Probed Scans (6h) to DiagnosticsSheet (`app/src/main/java/com/geoauto/app/network/`, `app/src/main/java/com/geoauto/app/ui/diagnostics/`). Performance: N/A (Release summary compiled from git history without perf_compare artifact.). (`3620f90`)
- **API 36 Support, Last-Location Seed, and Widget**: Eliminate cold-start white flash via Night HUD windowBackground, persist last-known location (>= 250 m throttle, backup-excluded) and seed cold starts from lastLocation, enable predictive back and resizeableActivity on MainActivity, add driving-speed hysteresis (2.2 / 1.2 m/s), force LTR scrubber progression under RTL, and wire WidgetResponsiveSizeBucketsAdapter with updatePeriodMillis=0 (`app/src/main/java/com/geoauto/app/data/`, `app/src/main/AndroidManifest.xml`, `app/src/main/java/com/geoauto/app/widget/`). Performance: N/A (Release summary compiled from git history without perf_compare artifact.). (`af80545`)
- **16 KB Alignment Verification and Release Automation**: Upgrade the 16 KB ELF verifier for strict PT_LOAD 0x4000 alignment, congruence, PT_GNU_RELRO, and ZIP_STORED APK offsets; standardize sideload release naming (geosweep-v1.0.0-sideload-release.apk and SHA256SUMS.txt); verify tag matches versionName and auto-publish signed GitHub Releases; and upgrade actions/checkout to v6 (`.github/workflows/release.yml`, `tools/`). Performance: N/A (Release verification and CI automation.). (`c97e57b`)

[Unreleased]: https://github.com/BDMGEO/GeoSweep/compare/v1.1.2...HEAD
[1.1.2]: https://github.com/BDMGEO/GeoSweep/compare/v1.1.1...v1.1.2
[1.1.1]: https://github.com/BDMGEO/GeoSweep/compare/v1.0.1...v1.1.1
[1.1.0]: https://github.com/BDMGEO/GeoSweep/compare/v1.0.1...v1.1.0
[1.0.1]: https://github.com/BDMGEO/GeoSweep/compare/v1.0.0...v1.0.1
[1.0.0]: https://github.com/BDMGEO/GeoSweep/releases/tag/v1.0.0
