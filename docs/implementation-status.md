# Implementation status

**Last Updated** January 1, 2027

## v1.1.2 Maintenance Update

- **Implemented.** Android version code 10102 adds the [GNSS dashboard](#android-gnss-dashboard), separates WorkManager and offline download job IDs, respects locale and layout direction, and uses quantity-aware labels. The mobile catalog wraps its filters. The development environment pins the upstream Pillow security fix.
- **Review evidence.** [PR #23](https://github.com/BDMGEO/GeoSweep/pull/23) adds browser, Compose, accessibility, and API contract checks. Both release lint reports contained zero findings after remediation of the 106 alerts. The two debug unit suites each passed 1,184 tests before the version bump. Both v1.1.2 debug APKs report `1.1.2-debug` and version code `10102`.
- **Release evidence.** Verify the [v1.1.2 APK](https://github.com/BDMGEO/GeoSweep/releases/tag/v1.1.2) against its own checksum and signing certificate using the [release runbook](operations/release-signing-runbook.md). Record device, head-unit, and live service results in the [manual checklist](manual-steps.md).

## Android GNSS Dashboard

For v1.1.2, [commit 6ef750e](https://github.com/BDMGEO/GeoSweep/commit/6ef750e3108acd92dc9ab1e331799e4b9d6b91cb) adds the [four-view phone dashboard](guides/gnss-and-location.md), optional receiver measurements and integrity warnings, and redacted snapshot sharing. Earlier APKs may show only the satellite summary. This entry records source and local verification. It does not establish store or APK distribution.

- **Build and JVM tests** passed for core (216), Play debug (1,197), and sideload debug (1,197), with no failures, errors, or skips. Both release vital lint tasks and both debug assemblies passed. Both debug APK signatures verified and each APK passed strict 16 KB ELF alignment checks for six native libraries. [Robolectric coverage](../app/src/test/java/com/geoauto/app/ui/diagnostics/GnssDiagnosticsCardCoverageTest.kt) includes an 800 dp layout.
- **Emulator** testing used a Google APIs x86_64 API 36 Pixel 6 AVD and sideload debug. The first launch stalled with an ANR before assertions. After startup settled, package precompilation and a display override to 720 × 1600 at 280 dpi, the [accessibility test](../app/src/androidTest/java/com/geoauto/app/ui/diagnostics/GnssDashboardAccessibilityTest.kt) passed at 1.5× and 2× font scale and passed again with TalkBack enabled and bound. The test checks Compose semantics with fixture data. Spoken output and live satellite reception remain unverified.
- **[!] Blocked on External Asset**. [QA-31](manual-steps.md#qa-31-location-and-gnss) still needs a phone without Play services and a physical receiver for signal loss, recovery, heading, optional hardware measurements, and power checks.

## January 1 v1.1.1 Release, Browser Deployment, and Coverage

- **Published.** [v1.1.0](https://github.com/BDMGEO/GeoSweep/releases/tag/v1.1.0) (`0385c5c`) was released separately (January 1, 2027) and was superseded by v1.1.1 later that day. The signed APK checksum and certificate for v1.1.1 (`versionCode = 10101`) were verified against `SHA256SUMS.txt`, `apksigner`, and live `assetlinks.json`. Replaced Google Play Services location with [`PlatformLocationSource`](../app/src/main/java/com/geoauto/app/location/PlatformLocationSource.kt) and added [`GnssStatusMonitor`](../app/src/main/java/com/geoauto/app/location/GnssStatusMonitor.kt) / [`GnssDiagnosticsCard`](../app/src/main/java/com/geoauto/app/ui/diagnostics/GnssDiagnosticsCard.kt). Added PMTiles v3 support ([`PmTiles.kt`](../app/src/main/java/com/geoauto/app/offline/PmTiles.kt), [`BasemapStore.kt`](../app/src/main/java/com/geoauto/app/offline/BasemapStore.kt), [`BasemapSources.kt`](../app/src/main/java/com/geoauto/app/ui/settings/BasemapSources.kt)) and bundled `app/src/main/assets/boundaries.pmtiles`. Removed `OpenMeteoTelemetryClient` and default Open-Meteo routing so default Identify queries only NOAA/NWS within the approximate US boundary (`EdrEndpointResolverAndFallback`, `CarMapRendererBridge` passing `selectedEdrPreset`) and returns a local setup prompt elsewhere.
- **CI, QA, and Coverage.** Added `dependencyGuard`, `runtimeIntegrity`, macrobenchmark harness, web QA/E2E tooling (`playwright.config.mjs`, `tests/e2e/`, `docs/checklists/`), and specialist workflows (`a11y-check.yml`, `health-check.yml`, `link-check.yml`, `post-deploy-verify.yml`, `android-instrumentation.yml`, `android-nightly.yml`, `android-performance.yml`, `android-quality.yml`, `android-visual.yml`). Restored Robolectric unit-test coverage via `jacocoPlayDebugReport` and `jacocoSideloadDebugReport` (`isIncludeNoLocationClasses = true`) in `app/build.gradle.kts`, pointing `jacocoMergedReport` at those reports and raising the CI coverage floor from 33% to 80% (commit `348f8af` official coverage badge reports 88.99% line coverage (`23,404/26,299`); branch coverage is 76.03%).
- **Remaining evidence.** Signed v1.1.1 release artifacts are published and the APK checksum and signing certificate were verified. Physical GNSS diagnostics, live NOAA/NWS and custom EDR checks, PMTiles rendering/interruption soak, and Android Auto host/device checks remain pending.

## v1.1.1 Web Scope: No-Download Browser App

- **Implemented in repository source.** [`site/app/`](../site/app/) contains a browser map app with radar and satellite layers, browser Geolocation API integration, range rings, explicit Point Identify, custom OGC services, browser-local preferences, optional Web Crypto AES-GCM credential persistence, drive-track export/deletion, and IndexedDB-backed offline basemap regions. Browser offline storage has limits of eight regions, 20,000 tiles, 256 MiB, and 150 MiB free-space headroom; radar and forecasts require a network connection.
- **Platform boundaries.** Browser storage and permissions are independent of Android storage and Android Keystore. The browser implementation does not provide Android widgets, Android Auto, native background services, or Android GNSS diagnostics. Its car layout has no speed lockout and is for parked or passenger use.
- **Verification state.** The app is deployed at `https://geosweep.app/app/`; the page, service worker, XML feeds, and sampled Markdown mirrors returned HTTP 200 in the January 1, 2027 review. A live-header check that day found HSTS, `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`, `Permissions-Policy`, and CSP missing. HTTPS deployment is live, but response-header configuration remains unresolved. A live Edge check confirmed app startup and the `Distance rings` toggle, and observed zero cookies. Cross-browser compatibility, broader permission flows, persistence, and runtime behavior remain pending QA-33. Deployment verification does not establish those broader runtime results.

## December 29 Viewport and Cache Checks

- **Implemented**. [Tile request handling](architecture.md#temporal-playback-and-tile-requests) covers new and restored maps, single-scan retries, hidden layers, Android Auto host visibility, and widget bounds. The HTTP client finishes eligible tile reads before releasing waiters. Expired IEM archive responses now follow the same validation rules as other tiles. Diagnostics separates repeat requests and downloads.
- **Build and test verified**. The Gradle run passed 82 core tests and 455 tests per debug flavor, both debug assemblies, and both release lint checks. Both debug APKs passed the 16 KB alignment and signature checks. The local HTTP fixture in [`SixHourImageryCacheTest`](../app/src/test/java/com/geoauto/app/networking/SixHourImageryCacheTest.kt) observed one transfer for six concurrent requests. It separately tested cache reopen, origin and resolution distinctions, raw and merged 304 responses, and fresh reads during cooldown.
- **Runtime verified**. [`ViewportTilesTest`](../app/src/androidTest/java/com/geoauto/app/map/ViewportTilesTest.kt) passed on a read-only API 35 emulator. A 384 × 384 px map at camera zoom 5 requested exactly four 256 px raster tiles at source zoom 6 on initial creation and again after restoring saved state. Each pass used a separate path and an in-memory PNG fixture to isolate native tile selection.
- **Diagnostics on the same emulator**. All six tests in [the footer suite](../app/src/androidTest/java/com/geoauto/app/ui/diagnostics/DiagnosticsFooterLayoutTest.kt) and [the per-layer cache suite](../app/src/androidTest/java/com/geoauto/app/ui/diagnostics/PerLayerTileCacheRowLayoutTest.kt) passed after correcting the label measurement and cache row layout. Checks included 360 dp width, long cache values, and footer labels at 1×, 1.5×, and 2× font scale.
- **Remaining evidence**. The emulator checks did not exercise real providers, app process restarts, or moving cameras. No change in live request rates or HTTP 429 frequency has been measured. [!] Blocked on External Asset for Android Auto host and physical device checks. See the [measurement procedure](performance.md#checking-tile-requests).

## December 28 Radar Tile Reuse

- **Implemented at the time**. Phone and car maps requested the selected scan and prepared one more during playback. The December 29 change supersedes the expired-archive exception.
- **Build and test verified**. The final Gradle run passed 58 core tests and 420 tests per debug flavor, both debug assemblies, and both release lint gates. Three new regression tests cover concurrent fills and cooldowns after reopening, expired archive tiles and origin restrictions, and on-demand playback.
- **Runtime verified**. On a read-only API 35 emulator, 12 radar cache entries across two scan times retained the same filenames and modification times after a force-stop and relaunch. Each scan had six 256 by 256 tiles. This check preceded the expired-archive lookup change, which was verified against a local HTTP fixture. An Android System UI hang limited visual checks. No field throughput or rate-limit reduction was measured.

## December 27 Diagnostics Messaging Center & Two-Button Footer

Replaced the legacy flat feedback box and 3-button footer (`Export Redacted Log`, `Share`, and
`Run Endpoint Check`) in [`DiagnosticsSheet`](../app/src/main/java/com/geoauto/app/ui/diagnostics/DiagnosticsSheet.kt)
with [`DiagnosticsMessageCenter`](../app/src/main/java/com/geoauto/app/ui/diagnostics/DiagnosticsMessagingCenter.kt)
and `DiagnosticsFooterActions`.

Implemented:
- Added `DiagMessageSeverity` (`ERROR`, `WARNING`, `INFO`, and `SUCCESS`), `DiagnosticsMessage`,
  `DiagnosticsMessageCenter`, `DiagnosticsFooterActions`, and `mapDiagnosticsMessage(...)` using
  `GeoSweepThemeTokens.colors` (dual-theme Night HUD and Daylight contrast safety), existing
  `GeoSweepIcons` / `ic_hud_alert_error`, and `tnum` monospace timestamps and details.
- Mapped DNS/host failures (`UnknownHostException`, `Unable to resolve host`, `No address
  associated with hostname`, `DNS lookup failed`, `EAI_NODATA`, and `EAI_NONAME`) to
  `DiagMessageSeverity.ERROR` with the title `"DNS lookup failed"`, preserving the raw host/error
  string in `detail` after `DiagnosticsLogger.sanitizeSensitiveText(...)` redaction.
- Consolidated the footer to two equal-width `48.dp` single-line buttons (`Share Log` /
  `Exporting…` and `Run Check` / `Checking…`) with `maxLines = 1`, `softWrap = false`,
  `TextOverflow.Ellipsis`, and `BoxWithConstraints` step-down (`14.sp` -> `12.sp` below `340.dp`).
- Added `copyDiagnosticMessageToClipboard(...)` (`android.content.extra.IS_SENSITIVE = true`) with a
  `48.dp` copy target on the message card, and kept `onExportRedactedLog` on `DiagnosticsSheet`
  overloads for backward compatibility.

Verification status:
- **Build & unit verified:** `:app:testPlayDebugUnitTest`, `:app:testSideloadDebugUnitTest`,
  `:app:lintVitalPlayRelease`, and `:app:compilePlayDebugAndroidTestKotlin` passed
  (`DiagnosticsMessagingCenterMapperTest`: 4/4).
- **Runtime follow-up**. The [December 29 checks](#december-29-viewport-and-cache-checks) verified
  the footer on API 35. Visual Night HUD and Daylight checks of `DiagnosticsMessageCenter`
  expansion and copy action remain pending.

## December 27 Diagnostics Alert Messaging Redesign

Replaced the bare red `Recent failure:` text in **Network & Transport** and the colliding,
truncated `Rate-Limit Cooldown:Cooldown ... (mesonet.agron....` row in **OGC Catalog & Backoff**
with structured, dual-theme, dismissible alert banners (`DiagnosticsAlertModels.kt`,
`DiagnosticsAlertDismissStore.kt`, `DiagnosticsAlertBanners.kt`, `DiagnosticsAlertPreviews.kt`).

Implemented:
- Captured `lastFailureEpochMs`, `lastFailureHost`, and `lastFailureStatusCode` once in
  `NetworkTelemetryStore.recordRequest(...)` (populated by `TelemetryInterceptor` and cleared on
  `resetSessionStats()`).
- Added `cooldownExpiryEpochMsByHost` alongside the monotonic `cooldownUntilByHost` map in
  `FairUseBackoffInterceptor` so `BackoffCooldownState.retryUntilEpochMs` remains stable across
  1-second ticks while enforcement stays strictly monotonic (`clockElapsedMs()`).
- Hoisted `DiagnosticsAlertDismissController` in `MainActivity` beside `showNetworkDiagnostics` so
  dismissals persist across sheet close/reopen without mutating `FairUseBackoffInterceptor` timers,
  session counters, or redacted log exports. `Reset Network` and `Reset Cache Counters` clear
  dismissal state.
- Propagated `isDarkTheme = useDarkTheme` from `MainActivity` and defaulted `DiagnosticsSheet` to
  `GeoSweepThemeTokens.colors.bgCanvas == NightBgCanvas`.

Verification status:
- **Build & unit verified:** `:app:testPlayDebugUnitTest`, `:app:testSideloadDebugUnitTest`,
  `:app:lintVitalPlayRelease`, `:app:assemblePlayDebug`, and `:app:assembleSideloadDebug` passed
  (`DiagnosticsAlertStateTest`: 8/8 per flavor; `DiagnosticsHelpersTest`: 6/6 per flavor).
- **Pending runtime/device QA:** Night HUD and Daylight visual captures (active, Clear, and
  dismissed `Active (<n>s) · Show` states), `1.75x–2.0x` font-scale wrapping (`Retry` stacking and
  full hostname wrap), TalkBack pass (verifying no per-second countdown announcements), and live
  HTTP 429 cooldown dismiss/restore verification.

## December 27 Radar Time-Slice Health Diagnostics card

Integrated the top-level **Radar Time-Slice Health** card (`TimeSliceHealthCard`,
`TimeSlicePixelGraph`, `TimeSliceHealthTheme`, `TimeSliceHealthCardPreviews`) at the top of
`DiagnosticsSheet` directly above `Network & Transport`, backed by a shared
`TimeSliceHealthTracker` in `AppServicesContainer` and `TimeSliceTelemetryInterceptor` in
`SharedOkHttpFactory` (placed before `FairUseBackoffInterceptor` so both upstream HTTP 429s and
local cooldowns are recorded accurately without bypassing SSRF/size limits or backoff).

Deep-review hardening fixes applied:
- Adapted `TimeSliceTileUrlMatcher` to GeoSweep's live WMS 1.1.1 `GetMap` URLs (`TIME=`/`BBOX=`,
  skipping `32x32` preflight probes) and decoded `datetime=` / `time=` query parameters.
- Added `onTileRequestCanceled(...)` in `TimeSliceHealthTracker` and guarded
  `chain.call().isCanceled()` in `TimeSliceTelemetryInterceptor` so canceled OkHttp calls during
  rapid panning/scrubbing do not stick in `LOADING` or record false `IOException` gaps.
- Called `configureTimeline(...)` synchronously before `controller.loadTimeline(...)` in
  `MainActivity` (and added `radarHistoryHours` to the sync effect keys) to prevent cold-start
  race drops of early preflight/tile events.
- Appended sanitized `toSanitizedDiagnosticSummary()` output (zero raw URLs/tokens) to redacted
  diagnostics exports, and wired `Reset Cache Stats` / `Clear Cache` to `onResetStats()`.

Build and unit tests pass locally for both `play` and `sideload` debug variants plus
`lintVitalPlayRelease`. Device/emulator visual QA (Night HUD, Daylight, `1.5x–2.0x` font scale,
tap/drag scrubbing across the 72-slice history strip, RTL LTR-lock, and live 429 cooldown retry)
remains outstanding.

## December 23 follow-up audit

Implemented corrections for credentialed redirects and private disk caching, decoded
response limits, explicit Identify request association and observation freshness, GPS
fix-age watchdogs, widget lifecycle and radar composition, offline cancellation cleanup,
radar probe history, service-worker cache scope, diagnostic redaction, bridge response
privacy and deadlines, and release artifact naming. The HTTP cache is purged once on
upgrade to remove potentially private cached responses. Offline basemap regions are
stored separately.

The three JVM variants each passed 280 tests with zero failures, errors, or skips,
including controlled redirect/cache-isolation and gzip-limit fixtures, Identify's
inclusive 10-minute threshold, and frame-probe rechecks. The first expanded test build
failed to compile a JDK-only HTTP fixture; the socket-based replacement passed.
Sideload release vital lint and assembly passed. The unsigned APK passed
`zipalign -c -P 16 -v 4` and the strict ELF verifier for all six 64-bit native libraries.
Signing remains unverified. Site validation reported zero errors. Synthetic Worker
fixtures verified uncached point responses, omission of unknown observation time,
oversized JSON rejection, and a stalled-body deadline. Device,
launcher, Android Auto, and deployed Worker runtime verification remain outstanding.

## December 23 hardening checks

Play debug, sideload debug, and sideload release each passed 277 JVM tests
with zero failures, errors, or skips. The controlled loopback HTTPS fixture
checked an unauthenticated 401, an authenticated 200, a restricted 403, and
rejection of a redirect to a second origin before it received a connection.
This exercise used a temporary certificate and test credentials. A live
provider and the Android trust store still require separate verification.

Other regression checks covered mixed public and private DNS answers,
portable export confirmation, a loopback port conflict, bounded concurrent
style requests, and the widget's 12-hour and 24-hour status labels.

Sideload release vital lint and assembly passed. The unsigned APK passed
`zipalign -c -P 16 -v 4` and the strict 16 KB verifier for all six 64-bit
native libraries. Signing and a 16 KB device launch remain unverified.

On the read-only API 35 AVD (`emulator-5582`, network connected, no
physical GPS), the first instrumentation process timed out during startup
while the release build was running. Several system processes also timed
out. After the build finished and Android compiled the debug package with
`speed-profile`, the runner reported `OK (3 tests)` in 19.36 seconds.
The tests dismissed the safety notice and checked HUD controls, then
verified recovery after deleting isolated Android Keystore keys for the
map configuration and credentials. The cause of the first timeout is unresolved.

## Release Assessment at `c0a902b`

The follow-up build after this assessment passed Play debug, sideload debug,
and sideload release unit tests (271 per variant, zero failures, errors, or
skips), sideload release vital lint, and release assembly. Gradle reported
`BUILD SUCCESSFUL in 1m 54s` with two workers. The previously intermittent
missing-frame test now runs its in-memory preloader inline and checks the
fallback and recovery states directly. This tests selection deterministically,
without measuring production network latency.

The unsigned sideload APK (47,476,158 bytes) passed
`zipalign -c -P 16 -v 4` and the strict verifier below for all six 64-bit
libraries. The four earlier RELRO flags involved AndroidX Graphics Path and
DataStore on arm64-v8a and x86_64. Their protected ranges extend into linker
padding beyond the last byte of an isolated LOAD. The checker now accepts an
exact tail or padding to the next 4 KiB boundary on an isolated page. It rejects
writable data continuing beyond an unaligned protected range. Both verifier
regression tests passed. Native binaries were not patched. A signed APK and a
16 KB runtime launch remain unverified.

```powershell
python -m unittest discover -s tools/tests -p test_16kb_alignment.py
python tools/checks/verify_16kb_elf_alignment.py app/build/outputs/apk/sideload/release/app-sideload-release-unsigned.apk
```

The updated sideload debug smoke test passed (1/1, 16.933 seconds) on the
read-only API 35 AVD, serial `emulator-5582`, with a default network and no
location simulation or permission grants by the operator. It resets and
restores the safety acknowledgement, requires notice dismissal, verifies HUD
controls, and checks for a slider set-progress action. A TalkBack interaction
and physical GNSS checks remain outstanding.

The earlier Play API 35 AVD had 4 KB pages and Android Auto
`1.2.542030-stub`. Its pre-fix cold launch took 8,490 ms. A short sample
showed 125,888 KiB PSS and 10 janky frames out of 15. These software-rendered
observations cannot establish sustained performance, GPU use, or battery life.

See the [ten-phase assessment](findings.md#ten-phase-assessment-at-c0a902b)
for source findings, proposed acceptance checks, and hardware gaps.

## Implementation Overview

This page describes the current app, not the original proposed work. The
[findings register](findings.md) preserves the engineering assessment and
remediation context; this page is authoritative for current status and
verification.

## Executive summary

| Area | Current implementation | Evidence and verification | Status |
| --- | --- | --- | --- |
| Android app/build | Two-module Gradle project (`:core` pure Kotlin/JVM + `:app` Android) with `distribution` product flavors (`play` with `ENFORCE_CAR_PARK_GATE = true`, `sideload` with `ENFORCE_CAR_PARK_GATE = false`); `applicationId = "app.geosweep"` (`1.1.2`, `versionCode = 10102`, `.debug` suffix), `compileSdk = 37.2`, `targetSdk = 36`, `minSdk = 26`, MapLibre `13.9.0`, Car App `1.8.0`, `useLegacyPackaging = false`, R8 minification + resource shrinking (`proguard-rules.pro` stripping `Log.v`/`Log.d`), debug vs release `network_security_config.xml` split | JDK 17 / SDK 36 `:app:testPlayDebugUnitTest`, `:app:testSideloadDebugUnitTest`, `:app:lintVitalPlayRelease`, `:app:assemblePlayDebug`, and `:app:assembleSideloadDebug` passed after integrating the dual-flavor Android Auto `WEATHER` package; prior `feat/geosweep-ui-ux-integration` run also verified `verify_16kb_elf_alignment.py` (`PT_LOAD p_align=0x4000` on all 6 `.so` libraries in `app-debug.apk`). Signed release `.aab`/`.apk` build was not re-run because `keystore.properties` / release signing env vars are absent | Build, dual-flavor unit tests, and `lintVitalPlayRelease` verified; signed release build & live 16 KB API 36 device launch outstanding |
| Phone UX, FTUE & Accessibility | Night HUD / Daylight `GeoSweepTheme(ThemeMode)` (`tnum` mono numerals), `GeoSweepPreferencesStore` synced Theme, Units, and `NexradHistoryWindow` (`-6hr` to `-30 min`, default `-30 min` via `HudQuickSettingsPopup` and `SettingsAboutScreen` `RADAR PLAYBACK` `NexradHistorySelector`), `GeoSweepNavHost` (`MainMapHudScreen`, `CustomOgcServerScreen` (external QR-scan intent import + paste fallback, no `CAMERA` permission), `OfflineBasemapsScreen`, `SettingsAboutScreen`), `GeoSweepFtueOverlay` safety notice + non-blocking denied-GPS banner, `SlimZoomPill` (`48dp` target), configurable scrubber (`-30m` default up to `-6h`) with `systemGestureExclusion()`, `MapHudEdgeStateOverlays` (`SignalLossChip`, `CudDbzLegendCard`), single-line feed status capsule (`SingleLineFeedStatusPill`, `HudFeedAlertResolver`, `HudFeedStatusHost`, `FeedStatusBottomSheet` replacing stacked `RateLimitBackoffChip`, `MissingRadarDataChip`, and inline tile-error cards), `DiagnosticsSheet`, `SafeModeRecoveryScreen`, `>= 48dp` targets, TalkBack semantics, `BackHandler` | Unit-tested in `GeoSweepFtueGateTest`, `MainViewModelTest`, `NexradHistoryWindowAndPreferencesTest`, `DeepLinkParserTest`, `ConusCoverageGuardTest`, `GeoSweepThemeTest`, `EdrTelemetryMapperTest`, `HudStateAndBackoffTest`, and `HudFeedAlertResolverTest`; prior pass `:app:connectedDebugAndroidTest` ([`GeoSweepSmokeTest`](../app/src/androidTest/java/com/geoauto/app/GeoSweepSmokeTest.kt)) passed (`1/1`) on `GeoAuto_API_35` (`emulator-5554`) and live emulator visual QA verified Night/Daylight HUD, Daylight ↔ Night HUD roundtrip (zero crash), FTUE, Layers, Offline, Diagnostics, Point Identify sheet + map crosshair, and Settings | Build, unit tests, and prior Compose smoke test / API 35 emulator visual QA verified; `SingleLineFeedStatusPillTest` (`320 dp` / `2.0x` font scale single-line invariant), runtime QA for `NexradHistorySelector`, and 1.5x–2.0x TalkBack physical pass outstanding |
| OGC map and identify | Explicit phone and Auto requests use in-extent custom OGC API - EDR or NOAA/NWS for supported US points. Uncovered points prompt for setup locally. NWS checks up to three stations within 40 km for temperature and an observation under 90 minutes old, then tries an hourly forecast. | Routing and telemetry fixtures cover mocked requests. | Live NWS, custom EDR, and credentialed device tests pending. |
| Network and cache diagnostics | Shared OkHttp cache, per-URL request coordination, disk usage, per-layer hit rates, 304 responses, and separate upstream 429 and local cooldown counts. Network handoff evicts connection pools. Drive tracks remain opt-in. | `SixHourImageryCacheTest` covers concurrent fills, cache reopen, cooldown, and origin restrictions. | API 35 restart evidence above. Physical network handoff pending. |
| Offline maps | Numeric loopback `127.0.0.1` (`OfflineStyleFileServer` + legacy `localhost` URL normalization), `filesDir/basemaps` vs `cacheDir/ogc_tiles` partitioning, `StatFs` `requiredBytes + 150 MiB` pre-flight check, API 34+ `OfflineDownloadJobService` (`RUN_USER_INITIATED_JOBS`) + API < 34 battery-not-low/exponential-backoff fallback & `OfflineDownloadWorker` (`UNMETERED`, battery-not-low, Power Saver guard, exponential backoff), `mbgl-offline.db` / `basemaps/` / `cache/` backup exclusions | Unit-tested in `OfflineRegionPolicyTest` & `OfflineStyleComposerTest`; `emulator-5554` created `LoopbackRegion` via `http://127.0.0.1:8765/offline_styles/...json` and observed live download progression (`262 / 417` → `338 / 417 resources · 13.2 MB`) | Numeric loopback download progression runtime verified on API 35; Airplane Mode rendering, WorkManager deferral/Power Saver soak, & pause/resume soak outstanding |
| Temporal playback/date stamp | On-demand raster window, configurable live lookback, UTC-aligned five-minute N0Q archive, and server-adjusted `STALE >= 10 min`. | `TemporalPlaybackControllerTest` covers pause, seek, play, opacity, and live refresh. | Physical GPU soak and Android Auto validation pending. |
| OGC discovery/layer management | Dynamic collection discovery, `OgcLayerManagerSheet` (CUD radar toggle, 1-tap temporal radar, collapsed `"Advanced / Custom OGC Server"`, friendly catalog label), `CatalogRepository` (`minSupportedAppVersion`, API 33+ Ed25519 + 1-byte tamper fail-closed test, BOM-free `default_ogc_catalog.json`) | `CatalogRepositoryTest` (11 tests including 1-byte tampered Ed25519 fail-closed & `minSupportedAppVersion`); `emulator-5554` verified CUD switch, `"Using built-in verified catalog"`, and collapsed/expanded `"Advanced / Custom OGC Server"` | Runtime verified for discovery, CUD/collapsed UI, and 429 backoff; live remote signed catalog fetch outstanding |
| Credentials/configuration | Android Keystore-backed AES-GCM credential storage (`ogc_credentials.xml` excluded from backups); encrypted applied endpoint/layer configuration; portable config codec | Persistence survived force-stop/relaunch on API 35; unit-tested in `OgcCredentialAesGcmTest` & `OgcCredentialOriginTest` | Persistence runtime verified; live authenticated request outstanding |
| Location, heading, and rings | `PlatformLocationSource` supplies framework fixes to the shared session. Driving and stationary requests use 2 s and 10 s profiles. Diagnostics shows GNSS status with precise permission. Range rings use a mean Earth radius and split at the antimeridian. | [Dashboard build, JVM and emulator results](#android-gnss-dashboard). | Physical receiver, AOSP, compass, and tunnel tests pending. |
| Android Auto | `GeoCarAppService` (`androidx.car.app.category.WEATHER` passive coexistence, `minCarApiLevel = 7`, `MAP_TEMPLATES` + `CAR_SPEED` permissions, zero `NavigationTemplate`/`NavigationManager`/`RoutingInfo`/`Step`), `GeoWeatherCarScreen` (`MapWithContentTemplate` + `MapController` + 4-action strip + `+/-` zoom), `GeoCarMapRendererBridge` (`CarMapRenderer`, `TemporalPlaybackController`, `LiveGeoRepository.identifyAt` via `CarToast`), `CarMotionPlaybackGate` + `CarPlaybackPolicy` dual-flavor gate (`play`: `ENFORCE_CAR_PARK_GATE = true`, locks `>= 0.5 m/s` or unavailable speed; `sideload`: `ENFORCE_CAR_PARK_GATE = false`, continuous radar loop), `ParkedPhoneSetupScreen` (`Header.Builder` + `ParkedOnlyOnClickListener` phone handoff + `"View Map Only"`), `CarMapRenderer` (`30 fps` cap + `OnThermalStatusChangedListener` `10 fps` severe, `stableArea` inset clamping, `isCarMode = true` pool cap, deterministic teardown), `RenderSurfaceArbiter`, `>= 24sp` `CarTimelineStampView`, Day/Night `onCarConfigurationChanged`, debug `ALLOW_ALL_HOSTS_VALIDATOR` / release `hosts_allowlist_sample` | `CarAccessibilityTest`, `CarMotionPlaybackGateTest`, `CarPlaybackPolicyTest`, `CarHostValidatorsTest`, `CarMapRendererStableAreaTest`, and `CarTemplateRenderKeyTest` pass under both `:app:testPlayDebugUnitTest` and `:app:testSideloadDebugUnitTest`, alongside `:app:lintVitalPlayRelease`, `:app:assemblePlayDebug`, and `:app:assembleSideloadDebug`; `GeoAuto_API_35` ships only `AndroidAutoStubPrebuilt` (`1.2.542030-stub`) | Build, dual-flavor unit tests, and `lintVitalPlayRelease` verified; live DHU & real-vehicle protocol ([manual steps](manual-steps.md#live-android-auto-dhu-and-real-vehicle-protocol-u-21)) outstanding |
| Home-screen widget | Per-`appWidgetId` isolated `WidgetViewportStore` & `widget_frames/frame_<id>.png` (`onDeleted` cleanup; excluded from cloud/device backups), full-bleed `SizeMode.Responsive` layout via `WidgetResponsiveSizeBucketsAdapter` (`110×110` / `180×110` / `250×110` / `250×220` dp; bottom control bar and bottom timestamp/source pills removed across all sizes), interactive top-right status pill (`ToggleWidgetStatusAction`: `LIVE` → `PAUSED` cancels per-widget periodic work; `PAUSED`/`Offline` → `LOADING...` single-frame fetch staying `PAUSED`), drop-in reconfigurable `GeoWidgetConfigActivity` with interactive offline preview map (drag-to-pan, pinch/button zoom `Z6`–`Z12`, locate/center button, preview-only coordinate/zoom badge, GPS vs. pinned WGS84 coords fallback, independent `Range Rings` & `Blue Location Dot` toggles drawn **last** on top of radar and boundaries via `WidgetLocationOverlayRenderer`, `Live Background Updates`), `WidgetSnapshotWorker` (`NetworkType.UNMETERED` + battery-not-low + Power Saver guard for periodic sync, `NetworkType.CONNECTED` for interactive/single-frame refreshes, exponential backoff), static latest-frame NEXRAD (IEM `n0q`) snapshot, `#10B981` `widget_preview_geosweep.xml` | `WidgetUnitTest`, `WidgetResponsiveSizeBucketsAdapterTest`, and `WidgetStatusTransitionTest` pass under `:app:testPlayDebugUnitTest` and `:app:testSideloadDebugUnitTest`, alongside `:app:lintVitalPlayRelease` | Build, dual-flavor unit tests, and `lintVitalPlayRelease` verified; live launcher placement, preview-map gestures, reconfiguration, pill bandwidth behavior, and resize testing outstanding |
| GitHub Pages & Release Packs | Reconciled `site/` (relative `./` paths, privacy effective date January 1, 2027, Data Safety table, non-affiliation disclaimer, `legal.html` `#naming-disambiguation`, accessibility skip-link/`:focus-visible`/`prefers-reduced-motion`, `@graph` JSON-LD, 6-band Supercell v2 SVG, `app.geosweep` `assetlinks.json`, `/open/` fallback, `/llms.txt` + `/llms-full.txt`, and repository CSP rules; the retired EDR bridge is omitted from `site/` `connect-src`) + `docs/` compliance/QA/runbook packs (`QA_TEST_MATRIX.csv`, [`play-track/play-console-declarations-pack.md`](play-track/play-console-declarations-pack.md), [`operations/release-signing-runbook.md`](operations/release-signing-runbook.md), [`guides/self-hosting-ogc.md`](guides/self-hosting-ogc.md), [`operations/maintenance-runbook.md`](operations/maintenance-runbook.md), [`operations/cost-and-scaling-runbook.md`](operations/cost-and-scaling-runbook.md), closed-beta templates; retained as optional/reference docs while public distribution in `README.md`/`NOTICE` is sideload-only via GitHub Releases) | `python tools/builders/build_llms_corpus.py` + `python tools/checks/validate_site.py` (`required_files=133`, `html_files=34`, `sitemap_urls=30`, `errors=0`) | Reconciled and locally validated; live site and browser app deployment confirmed; screenshots/video and physical device/head-unit QA remain outstanding |

## Verification record (security, concurrency, privacy, and platform hardening pass)

Verified with the Miniforge JDK 17 / Android SDK 36 toolchain:

1. **Dual-flavor unit tests, release lints, and R8 release build (hardening pass)**:
   - `.\gradlew.bat --no-daemon :app:testPlayDebugUnitTest :app:testSideloadDebugUnitTest :app:testSideloadReleaseUnitTest :app:lintVitalPlayRelease :app:lintVitalSideloadRelease`: **BUILD SUCCESSFUL** (`235` unit tests passing per flavor, `0` failures, `0` errors, `0` skipped; both `lintVitalPlayRelease` and `lintVitalSideloadRelease` passed).
   - `.\gradlew.bat --no-daemon :app:assembleSideloadRelease`: **BUILD SUCCESSFUL** (verified R8 minification, resource shrinking, and tightened `proguard-rules.pro`; unsigned because `keystore.properties` / release signing env vars are absent locally).
   - **Hardened controls covered by unit tests**: deep-link HTTPS-only & non-LAN/loopback validation + explicit user confirmation, `ServerClockInterceptor` cache-hit/trusted-host/±24 h skew bounds, `SafeRedirectAndSizeInterceptor` RFC1918/link-local/ULA/unspecified SSRF redirect blocking + `512 KiB` EDR cap, `FairUseBackoffInterceptor` HTTP `502` + 3-timeout circuit breaker + `10 min` `STALE` alignment + host-map eviction, `NetworkMonitor` default-network callback & transition-only pool eviction, cancellable bounded-UTF8 reads in `OgcEdrClient`/`NwsPointTelemetryClient`/`OgcEndpointDiscoveryClient` + `CoverageJsonParser` caps, `CatalogRepository` `.sig` sidecar re-verification & `4 KiB` signature cap, `TemporalPlaybackController` atomic `_state.update` & locked preload launch, `TemporalFrameCacheStore` SHA-256 template key & `256 KiB` cap, `RotatingGeoJsonlLogger` collision-safe rotation & retention pruning, `OfflineStyleFileServer` daemon thread + bounded HTTP parser + canonical-path delete containment + atomic style write, `OfflineDownloadJobService` guarded `jobFinished` & cancellation handling, `LocationForegroundService` permission pre-check & API 31+/34+ FGS exception guards, `BootHealth.recordUiLaunch` UI-only launch tracking & clock-rollback recovery, `LiveGeoRepository` `identifyJob` cancellation + coarsened last-known persistence + `clearLastKnownLocation()`, `WidgetViewportStore` query/fragment rejection + backup exclusion, `PortableConfig` size/count/HTTPS bounds, `AndroidKeystoreOgcCredentialProvider` unrecoverable-key recovery, and `EXTRA_IS_SENSITIVE` bounded clipboard exports.
   - Runtime emulator/device verification of the new hardening changes (deep-link confirmation dialog, Android 16 FGS/permission edge cases, and 6-hour close/reopen tile retention) has **not** yet been executed.
2. **Prior dual-flavor Android Auto `WEATHER` coexistence & 16 KB ELF pass**:
   - `.\gradlew.bat :app:testPlayDebugUnitTest :app:testSideloadDebugUnitTest :app:lintVitalPlayRelease --console=plain`: **BUILD SUCCESSFUL in 17s** (`:app:testPlayDebugUnitTest`: `41` suites, `194` tests, `0` failures, `0` errors, `0` skipped; `:app:testSideloadDebugUnitTest`: `41` suites, `194` tests, `0` failures, `0` errors, `0` skipped; `:app:lintVitalPlayRelease`: passed), including `SixHourImageryCacheTest`, `TemporalFrameCachePersistenceTest`, and extended `NexradHistoryWindowAndPreferencesTest`. `:app:assemblePlayDebug` and `:app:assembleSideloadDebug` passed on the preceding Android Auto `WEATHER` pass.
   - API 35 restart checks covered cached radar entries. Physical long-duration retention and rendering checks remain pending.
   - Signed `:app:assemblePlayRelease` / `:app:bundlePlayRelease` / `:app:assembleSideloadRelease` were not run locally because `keystore.properties` / signing env vars are not present (previous `feat/remediation-all-assessments` pass verified R8, `.aab`, v2/v3 signing, and merged release manifest/network config).
3. **16 KB ELF alignment (`tools/checks/verify_16kb_elf_alignment.py`)**:
   - Verified on `app-sideload-debug.apk` and `app-play-debug.apk`: `python tools/checks/verify_16kb_elf_alignment.py` **PASSED** strict `PT_LOAD` (`p_align=0x4000`, `(vaddr-offset) mod 16KB == 0`), `PT_GNU_RELRO`, and APK `ZIP_STORED` offset checks on all 6 64-bit native libraries (`libandroidx.graphics.path.so`, `libdatastore_shared_counter.so`, `libmaplibre.so` across `arm64-v8a` and `x86_64`).
4. **Catalog integrity**:
   - `app/src/main/assets/default_ogc_catalog.json` verified UTF-8 without BOM.
5. **Live `GeoAuto_API_35` (`emulator-5554`, API 35) runtime & visual QA on `app.geosweep.debug`**:
   - **Instrumentation smoke test**: `.\gradlew.bat :app:connectedDebugAndroidTest --console=plain` (`GeoSweepSmokeTest`) **PASSED (`1/1`)**.
   - **FTUE, denied-GPS banner, and theme roundtrip**: Fresh cold start displayed `Safety & Live Data Notice`; `"GPS off - viewing map and radar"` banner rendered cleanly above the map without overlapping action rails; switching `Daylight` ↔ `Night HUD` in `SettingsAboutScreen` completed with zero crashes after style-reload lifecycle hardening.
   - **Live UI surface checks**: Verified `MainMapHudScreen` (Daylight & Night HUD), `OgcLayerManagerSheet` (`US NEXRAD`, `OpenFreeMap Dark`, `Catalog presets`), `CustomOgcServerScreen` (`Valid WebMercatorQuad`, `Bearer Token`, `Portable Configuration`), `OfflineBasemapsScreen` (viewport preview bbox, `0.0 MB used / 8.2 GB free`, CTA), `DiagnosticsSheet` (`Wi-Fi`, single `Unmetered` badge, latency, `Bundled Catalog Active`, `Clear`, cache sizes), `SettingsAboutScreen`, and `OgcPointIdentifySheet` (`POINT(-75.5602 39.0710)`, crosshair overlay above puck, bounded `EDR HTTP 400: BAD REQUEST` error state on upstream pygeoapi demo).

## Remaining external and target-hardware gates

The following gates require external accounts, live domain hosting, or physical hardware and remain unverified in this emulator/repo session (tracked in [remaining manual steps](manual-steps.md)):

- **Android Auto DHU & vehicle testing (`U-21`)**: Live `desktop-head-unit.exe` + physical Android 11–16 phone with full `com.google.android.projection.gearhead` (`hosts_allowlist_sample`, Park-only speed gate, Coolwalk `stableArea`, Day/Night, rotary focus, 10× reconnects, 60-min thermal soak).
- **Physical GNSS, 16 KB API 36 device & field stress (`U-22`, `U-23`)**: Signed `.aab` launch on a 16 KB API 36 AVD/device, physical GNSS/magnetometer tunnel/VPN handoff drive checks ([QA_TEST_MATRIX.csv](QA_TEST_MATRIX.csv)), and multi-widget launcher resize testing.
- **Live Identify** — Verify US observation and grid fallback, an uncovered point with zero outbound requests, and a real custom OGC API - EDR collection with scoped credentials.
- **Layer rendering performance instrumentation & soak**: Synchronous `android.os.Trace` sections (`PerfTrace`) are implemented across `OgcLayerStyleController`, `SlidingRasterFramePool`, and `TemporalPlaybackController` (see [Layer rendering performance](performance.md)). GPU-accelerated / physical-device `FrameTimingMetric` Macrobenchmark, 60 s radar playback capture, 10-minute thermal/memory soak, and Android Auto 30 fps / 10 fps thermal checks remain **`[!] Blocked on External Asset`**.
- **Hosting, signing secrets, & optional Play Console track (`U-24`–`U-31`)**: `geosweep.app` custom-domain HTTPS deploy (fingerprints already committed in `assetlinks.json`; update only when rotating or enrolling Play App Signing keys), release keystore & CI secrets, Ed25519 catalog keypair/remote hosting, real screenshots/promo video, legal entity/copyright-holder decisions, and (if pursuing Play Store distribution beyond GitHub Releases sideloading) Play Console declarations and 14-day/12-tester closed beta.
