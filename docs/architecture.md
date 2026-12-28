# Architecture

## Project shape

GeoSweep is a single-module Android application: the root Gradle project
contains `:app`. The phone UI is Jetpack Compose with MapLibre Native, Android
Auto uses the Android for Cars App Library and a MapLibre renderer hosted by a
`Presentation`, and the home-screen widget uses Jetpack Glance with an
off-screen bitmap renderer.

Application code is under
[`app/src/main/java/com/geoauto/app/`](../app/src/main/java/com/geoauto/app/).
The main packages are:

| Package | Responsibility |
| --- | --- |
| `config/` | Persisted UI theme (`ThemeMode`), unit (`MeasurementSystem`), default NEXRAD history window (`NexradHistoryWindow`), and active radar/imagery preferences (`nexradEnabled`, `nexradOpacity`, `basemapEnabled`, `basemapOpacity`, and `activePlaybackLayerName` for `RADAR_LIVE`/`OBSERVATIONS`) via `GeoSweepPreferencesStore` |
| `data/` | Shared location/identify state, adaptive GNSS profiles, `NwsPointTelemetryClient` (`api.weather.gov` US + `https://edr.geosweep.app/collections/surface-weather` global/404 fallback), OGC EDR `EdrResult` + `CoverageJSON` parsing, collection discovery |
| `catalog/` | Schema-v2 catalog parsing (`minSupportedAppVersion`), API 33+ Ed25519 verification, ETag cache, bundled preset fallback |
| `diagnostics/` | Crash-loop safe-mode guard, opt-in local drive-track controller, metadata-only HTTP log, track export |
| `networking/` | Shared OkHttp setup (`SixHourImageryRequestInterceptor`, `SixHourImageryResponseInterceptor`, `SafeRedirectAndSizeInterceptor`, `ServerClockInterceptor`, and `LocalNetworkGuard`), `250 MiB` `ogc_shared_http_cache`, connectivity telemetry + pool eviction, `CacheStatsTracker`, and Keystore credentials |
| `ogc/` | Antimeridian ring splitter, HTTP 429/503 fair-use backoff (`BackoffCooldownState`), rotating `.geojsonl` writer |
| `offline/` | Layer policy/configuration, offline region management (`127.0.0.1` loopback, `filesDir/basemaps` vs `cacheDir/ogc_tiles`, `StatFs` guard, API 34+ `OfflineDownloadJobService` + battery-friendly `OfflineDownloadWorker`), style composition |
| `temporal/` | Configurable rolling NEXRAD timeline (up to 6 hours), bounded `SlidingRasterFramePool`, persistent 6-hour frame index (`TemporalFrameCacheIndex` / `FileTemporalFrameCacheIndex`), `TemporalCachePruneWorker`, per-slice telemetry (`TimeSliceHealthTracker` / `TimeSliceTelemetryInterceptor` / `TimeSliceTileUrlMatcher`), and `StaleDataPolicy` (`>= 10 min` anchored to HTTP `Date`) |
| `map/`, `location/` | Map overlays, CUD colorblind radar palette, dashed/haloed range rings, identify crosshair overlay, `ConusCoverageGuard`, heading fusion |
| `car/` | Android Auto `WEATHER` service (`GeoCarAppService`, `GeoCarSession`, `GeoWeatherCarScreen` using `MapWithContentTemplate`, `GeoCarMapRendererBridge`, `ParkedPhoneSetupScreen`, `CarMotionPlaybackGate` + `CarPlaybackPolicy` dual-flavor `play`/`sideload` gate, `RenderSurfaceArbiter`), 30 fps / thermal-throttled `CarMapRenderer`, glanceable `>= 24sp` `CarTimelineStampView` |
| `widget/` | Per-`appWidgetId` isolated Glance UI (full-bleed canvas, top header with interactive `LIVE`/`PAUSED`/`LOADING...`/`Offline` status pill, no bottom control bar), `GeoWidgetConfigActivity` (`APPWIDGET_CONFIGURE`, `reconfigurable`), independent range-ring and blue-dot overlay rendering (`WidgetLocationOverlayRenderer`), `WidgetSnapshotWorker` (`NetworkType.UNMETERED` + battery-not-low + Power Saver check for periodic sync; `NetworkType.CONNECTED` for interactive refreshes; exponential backoff) |
| `ui/` | Phone activity (`MainActivity`), `MainViewModel` (`SavedStateHandle`), `GeoSweepNavHost`/`GeoSweepRoutes`, `GeoSweepTheme` Night/Daylight tokens (`tnum` numerals), HUD primitives (`HudGlassCard`, `LiveStatusPill`, `SlimZoomPill`, `SegmentedOptionRow`, `HudQuickSettingsPopup`, `NexradHistorySelector`), `MainMapHudScreen`, `MapHudEdgeStateOverlays` (`SignalLossChip`, `CudDbzLegendCard`), single-line feed status system (`HudFeedAlertModels`, `HudFeedAlertResolver`, `SingleLineFeedStatusPill`, `FeedStatusBottomSheet`, `HudFeedStatusHost`), `OgcPointIdentifySheet` (`EdrTelemetryMapper`), `OgcLayerManagerSheet`, `CustomOgcServerScreen` (with optional `CAMERA` QR-scan import + paste fallback), `OfflineBasemapsScreen`, `GeoSweepFtueOverlay`, `DiagnosticsSheet`, `SafeModeRecoveryScreen`, `SettingsAboutScreen`, `DeepLinkParser` |

The widget restores applied custom overlays from protected configuration and uses the default
IEM radar when radar is enabled and no custom overlay is active. Widget deletion cancels
instance work and serializes snapshot publication and cleanup; a failed overlay refresh
is marked incomplete.

The widget and location/heading/range-ring features are integrated in this
single app source tree. Their maintained component guides link to the canonical
files; standalone handoff copies are not part of the Gradle project.

## Shared services and state

[`GeoAutoApplication`](../app/src/main/java/com/geoauto/app/GeoAutoApplication.kt)
initializes `BootHealth` and MapLibre first, then
[`AppServicesContainer`](../app/src/main/java/com/geoauto/app/AppServicesContainer.kt)
constructs the shared HTTP client via [`SharedOkHttpFactory`](../app/src/main/java/com/geoauto/app/networking/SharedOkHttpFactory.kt)
(with [`SixHourImageryRequestInterceptor`](../app/src/main/java/com/geoauto/app/networking/SixHourImageryCacheInterceptor.kt),
`TimeSliceTelemetryInterceptor`, `FairUseBackoffInterceptor`, `LocalNetworkGuard`, `ServerClockInterceptor`,
`SafeRedirectAndSizeInterceptor`, `OgcCredentialInterceptor`,
`SixHourImageryResponseInterceptor`, `CacheTrackingInterceptor`, and `GeoSweep` `User-Agent`
backed by the `250 MiB` `cacheDir/ogc_shared_http_cache`),
shared `timeSliceHealthTracker` ([`TimeSliceHealthTracker`](../app/src/main/java/com/geoauto/app/temporal/TimeSliceHealthTracker.kt)
backing the top-level **Radar Time-Slice Health** card in `DiagnosticsSheet`),
telemetry/cache services (`cacheStats` triggering `temporalFrameCache.clear()` on eviction),
credential provider, network monitor (registering `httpClient` so transport/VPN changes evict stale connections),
offline cache manager, `temporalFrameCache` ([`FileTemporalFrameCacheIndex`](../core/src/main/java/com/geoauto/app/temporal/TemporalFrameCacheStore.kt)
at `cacheDir/ogc_tiles/temporal_frame_cache_v1.json`, pruned on startup), `preferencesStore`
([`GeoSweepPreferencesStore`](../app/src/main/java/com/geoauto/app/config/GeoSweepPreferencesStore.kt),
persisting `nexradEnabled`, `nexradOpacity`, `basemapEnabled`, `basemapOpacity`, and
`activePlaybackLayerName` across restarts while keeping `RADAR_HISTORICAL` session-only),
`catalogRepository` (with API 33+ Ed25519 verification and bundled asset fallback),
`renderSurfaceArbiter`, `LiveGeoRepository.initializePersistence(appContext)` (hydrating the locally
persisted last valid fix from `geosweep_last_location.xml`), and opt-in `driveTrackLogging` (off by
default, excluded from backups alongside `geosweep_last_location.xml`, `ogc_credentials.xml`,
`mbgl-offline.db`, `basemaps/`, and `cache/` in
[`backup_rules.xml`](../app/src/main/res/xml/backup_rules.xml) and
[`data_extraction_rules.xml`](../app/src/main/res/xml/data_extraction_rules.xml)).
MapLibre receives that same OkHttp client through `HttpRequestUtil`, and `temporalFrameCache`
is shared across both phone (`MainActivity`) and Android Auto (`CarMapRenderer`).

[`LiveGeoRepository`](../app/src/main/java/com/geoauto/app/data/LiveGeoRepository.kt)
owns the canonical live location, adaptive `GnssProfile` (`DRIVING` 2 s vs `STATIONARY` 10 s, with stationary heartbeat updates),
and identify state. To avoid flashing the hardcoded fallback (`39.0707, -75.5602`) on cold starts,
`LiveGeoRepository` hydrates the last valid fix synchronously at startup from backup-excluded
`geosweep_last_location.xml` (persisted on moves `>= 250 m`) and seeds from
`FusedLocationProviderClient.lastLocation` when location updates start (`hasCachedLocation = true`,
`hasGpsFix = false`, never overwriting a live fix or triggering EDR/drive-track writes);
`MainActivity` centers the camera on cached/seeded coordinates while respecting `FREE_PAN` for
widgets and deep links. Location updates do not initiate EDR queries; Identify requires an explicit user action. Active location consumers use a monotonic 30-second fix-age watchdog. Identify responses are associated with their request IDs so phone and car results cannot be displayed for a different request. The Identify badge uses the observation timestamp and the inclusive 10-minute freshness threshold. `LiveGeoRepository.identifyAt(...)` routes the default EDR endpoint through [`NwsPointTelemetryClient`](../app/src/main/java/com/geoauto/app/data/NwsPointTelemetryClient.kt) (`https://api.weather.gov` stations/hourly forecast for US coordinates with `https://edr.geosweep.app/collections/surface-weather` global / 404 CoverageJSON fallback) and uses `OgcEdrClient` for custom EDR servers. Phone and car consumers
acquire/release location updates; the widget consumes per-`appWidgetId` persisted viewport state
and refreshes snapshots through WorkManager (`NetworkType.CONNECTED`). Avoid adding parallel polling or
duplicating mutable location state in a presentation layer.

## Mapping and OGC conventions

- MapLibre Native renders the phone and Android Auto maps.
- OGC API - Tiles URLs must keep the standard tile matrix, row, column order:
  `{z}/{y}/{x}`. Layer configuration validates this order.
- OGC EDR CRS84 point requests use `POINT(lon lat)` (longitude first).
- Offline-capable layers are distinguished from real-time/network-only layers
  through `MapLayerConfig` and `CachePolicy`. EDR identify requests remain
  network operations.
- Shared OkHttp configuration handles the app's network telemetry and
  origin-scoped credentials. Never bypass it with a per-request client or log
  secrets.

## Temporal playback

[`TemporalPlaybackController`](../app/src/main/java/com/geoauto/app/temporal/TemporalPlaybackController.kt)
owns the phone's shared temporal playback model backed by
[`SlidingRasterFramePool`](../app/src/main/java/com/geoauto/app/temporal/SlidingRasterFramePool.kt).
It can display the OGC observations timeline or Iowa Environmental Mesonet N0Q radar frames
through the same play, pause, speed, and scrub controls, while capping mounted MapLibre
`RasterSource`/`RasterLayer` slots at `<= 6` on phone (`<= 3` in car mode or under memory/thermal
pressure) and evicting out-of-window frames cleanly. Radar frames use the five-minute WMS-T
endpoint with `maxZoom = 10f` and `rasterFadeDuration = 0`. Live radar slides a
configurable lookback window (`NexradHistoryWindow`: `-6hr`, `-5hr`, `-4hr`, `-3hr`,
`-2hr`, `-1hr`, or default `-30 min`) while retaining overlapping frames, synced from
`GeoSweepPreferencesStore` across `MainActivity` (via `MainViewModel`),
`HudQuickSettingsPopup`, `SettingsAboutScreen`, and `CarMapRenderer`. Historical
windows are selectable from one to six hours, with timestamps aligned to UTC
five-minute boundaries. Frame preloads classify unavailable scans so the
controller can skip them, and tile-load errors surface via a dismissible HUD chip.
Each controller remains scoped to its map style and is closed when that style is replaced.
The Android Auto renderer owns its separate `isCarMode = true` presentation timeline while
sharing `AppServicesContainer.temporalFrameCache` and `GeoSweepPreferencesStore` with the phone HUD.

Across app restarts, downloaded radar and active imagery tiles still within the 6-hour window
survive close and reopen through three coordinated layers while automatically expiring past
6 hours and remaining strictly isolated from persistent offline basemaps (`filesDir/basemaps/`
and `mbgl-offline.db`):

1. **HTTP tile retention ([`SixHourImageryCachePolicy`](../app/src/main/java/com/geoauto/app/networking/SixHourImageryCacheInterceptor.kt)):**
   `SharedOkHttpFactory` wires `SixHourImageryRequestInterceptor` (application interceptor) and
   `SixHourImageryResponseInterceptor` (network interceptor after `SafeRedirectAndSizeInterceptor`
   and `OgcCredentialInterceptor`), anchored to `serverClockInterceptor.estimatedServerNow()`,
   into the `250 MiB` `cacheDir/ogc_shared_http_cache`. Eligible HTTP `200` `image/*` radar and
   active imagery tile responses can be retained for the remaining 6-hour window
   (up to `21,600` seconds), subject to upstream cache restrictions. Credentialed requests
   and Identify requests bypass the shared disk cache. Cross-origin redirects to configured
   credentialed destinations are rejected, and response limits apply before and after
   HTTP content decoding. Explicit request revalidation directives are retained.
   Loopback hosts, EDR queries, catalog files, and MapLibre style, glyph, and sprite requests are
   excluded, while `CacheTrackingInterceptor` infers `"temporal-iem-nexrad-n0q"` and
   `"active-imagery-tiles"` for direct MapLibre image tile requests without `X-GeoAuto-Layer-Id`.
2. **Temporal frame index ([`FileTemporalFrameCacheIndex`](../core/src/main/java/com/geoauto/app/temporal/TemporalFrameCacheStore.kt)):**
   Persists successful in-window endpoint probe timestamps atomically at
   `cacheDir/ogc_tiles/temporal_frame_cache_v1.json` (excluded from cloud and device backups via
   `cache/`), prunes frames older than 6 hours, validates that `ogc_shared_http_cache` is
   non-empty, and clears when ephemeral caches are evicted (`CacheStatsTracker.onCacheCleared`
   or `DiagnosticsSheet`). `TemporalPlaybackController` checks frame probes through the shared
   HTTP cache at each timeline load and records successful probes in `onFramePreloaded`.
   Probe history does not establish whether viewport imagery is retained.
   [`DiagnosticsSheet`](../app/src/main/java/com/geoauto/app/ui/diagnostics/DiagnosticsSheet.kt)
   reports the count as `"Probed Scans (6h)"` (`retainedSixHourFrames`) in Card 3 and in
   redacted diagnostics exports. It also renders [`TimeSliceHealthCard`](../app/src/main/java/com/geoauto/app/ui/diagnostics/TimeSliceHealthCard.kt)
   as the first card above `Network & Transport`, backed by `TimeSliceHealthTracker` and
   `TimeSliceTelemetryInterceptor` (placed before `FairUseBackoffInterceptor` so local 429
   cooldowns, cache hits, and canceled OkHttp requests are tracked accurately without storing raw
   URLs/tokens or counting `32x32` preflight probes as viewport tiles). `TimeSliceTileUrlMatcher`
   supports WMS 1.1.1 `GetMap` (`TIME=`/`BBOX=`), URL-encoded `datetime=`/`time=` query parameters,
   ISO-8601 path tokens, compact 12-digit UTC tokens, and IEM relative/live NEXRAD layers.
3. **Active radar and imagery preferences ([`GeoSweepPreferencesStore`](../app/src/main/java/com/geoauto/app/config/GeoSweepPreferencesStore.kt)):**
   `MainActivity` and `CarMapRenderer` restore `nexradEnabled`, `nexradOpacity`,
   `basemapEnabled`, `basemapOpacity`, and `activePlaybackLayerName` (`RADAR_LIVE` /
   `OBSERVATIONS`, while `RADAR_HISTORICAL` stays session-only) on reopen.

## Playback, Location, and Download Ownership

Phone and Android Auto live timelines apply the trusted server clock offset
before the publication delay and UTC cadence. Until a trusted date arrives the
offset is zero. The phone pauses playback on stop and limits periodic timeline
refresh to the started lifecycle. The car renderer refreshes while the host is
started. The session supplies one motion decision to the controls and renderer.

Location and heading use monotonic sample times. Live position callbacks older
than 30 seconds, more than two seconds ahead, or older than the accepted fix
are ignored. With fine permission and an existing fix, horizontal uncertainty
above 250 m retains the previous position and marks it stale. Approximate
permission does not apply that precision threshold.

Offline creation schedules an inactive region under its saved network
constraint. Failed scheduling attempts native rollback before style deletion.
The job pauses a region after 30 seconds without activation or five minutes
without resource progress. A user can resume it. Widget renders serialize per
widget, use separate temporary files, and follow the latest usable local
position only when follow mode is enabled. They do not acquire background GPS.

MapLibre persists the loopback style URL with each region. The server keeps
`127.0.0.1:8765` stable across launches and reports a bind conflict without
rewriting saved URLs. Two workers handle requests with up to eight more
clients queued. Removing the last region closes the listener and its clients.

## Android Auto lifecycle

[`GeoCarAppService`](../app/src/main/java/com/geoauto/app/car/GeoCarAppService.kt)
is registered under `androidx.car.app.category.WEATHER` (`androidx.car.app.minCarApiLevel = 7`,
`androidx.car.app.MAP_TEMPLATES`, `androidx.car.app.ACCESS_SURFACE`, and `com.google.android.gms.permission.CAR_SPEED`).
`createHostValidator()` uses `HostValidator.ALLOW_ALL_HOSTS_VALIDATOR` in debuggable builds and
`androidx.car.app.R.array.hosts_allowlist_sample` in release builds via
[`CarHostValidators`](../app/src/main/java/com/geoauto/app/car/CarHostValidators.kt).

`GeoCarSession` gates unconfigured sessions with [`ParkedPhoneSetupScreen`](../app/src/main/java/com/geoauto/app/car/ParkedPhoneSetupScreen.kt)
(using `Header.Builder()`, `ParkedOnlyOnClickListener` phone handoff, and `"View Map Only"` fallback)
and otherwise shows [`GeoWeatherCarScreen`](../app/src/main/java/com/geoauto/app/car/GeoWeatherCarScreen.kt),
built on `MapWithContentTemplate` and `MapController`. It operates in Passive Coexistence
without `NavigationTemplate`, `NavigationManager`, `RoutingInfo`, or `Step`, allowing Google Maps
or Waze to retain turn-by-turn navigation ownership in Coolwalk split-screen.

[`GeoCarMapRendererBridge`](../app/src/main/java/com/geoauto/app/car/CarMapRendererBridge.kt) connects
`GeoWeatherCarScreen` and `GeoCarSession` to [`CarMapRenderer`](../app/src/main/java/com/geoauto/app/car/CarMapRenderer.kt),
`TemporalPlaybackController`, and `LiveGeoRepository.identifyAt(...)` (surfacing EDR identify
results via `CarToast`). [`CarMotionPlaybackGate`](../app/src/main/java/com/geoauto/app/car/CarMotionPlaybackGate.kt)
and [`CarPlaybackPolicy`](../core/src/main/java/com/geoauto/app/car/CarPlaybackPolicy.kt) enforce the
`distribution` flavor flag (`BuildConfig.ENFORCE_CAR_PARK_GATE`): `play` (`true`) pauses radar
animation and snaps to the latest static frame whenever speed `>= 0.5 m/s` or speed telemetry is
unavailable, while `sideload` (`false`) permits continuous 6-hour radar playback while driving.
`CarMapRenderer` owns the surface, virtual display (`"GeoSweep"`), presentation, `MapView` (capped at
`30 fps` with `PowerManager.OnThermalStatusChangedListener` stepping down to `10 fps` on
`THERMAL_STATUS_SEVERE`), day/night style (`onCarConfigurationChanged`), `RenderSurfaceArbiter`,
`>= 24sp` `CarTimelineStampView`, and `isCarMode = true` sliding frame pool. Surface size and
`stableArea` inset clamping must be respected, and GL/display resources are released deterministically
when the surface is destroyed. Implementation is unit-tested across both flavors, while live Android
Auto host behavior remains unverified (see [implementation status](implementation-status.md)).

## Cross-cutting constraints

- `GeoAutoApplication` must call `MapLibre.getInstance(this)` before
  `HttpRequestUtil.setOkHttpClient(...)`; reversing this order can crash startup.
- `LiveGeoRepository`, `AppServicesContainer`, `MainActivity`,
  `GeoCarAppService`/`CarMapRenderer`, manifest, and Gradle files are shared
  integration points.
- Keep network security scoped: production [`network_security_config.xml`](../app/src/main/res/xml/network_security_config.xml)
  trusts system CAs only with a single cleartext `127.0.0.1` (`includeSubdomains="false"`) for the
  local offline style server; `10.0.2.2` and user CAs belong strictly in
  [`src/debug/res/xml/network_security_config.xml`](../app/src/debug/res/xml/network_security_config.xml).
- The shared HTTP client checks all addresses returned by each OkHttp DNS
  lookup. A public hostname with any private address fails the whole lookup.
  Configure LAN services with an explicit LAN address or a `.local` name.
- Credentials stay scoped to their HTTPS origin. Both portable export screens
  require confirmation for long, opaque path segments containing letters and
  digits. This heuristic cannot identify every possible path secret.
- Keep `namespace = "com.geoauto.app"` alongside `applicationId = "app.geosweep"` (`1.0.1`, `versionCode = 10001`,
  `compileSdk = 37.2` / `targetSdk = 36`) and `useLegacyPackaging = false` with 16 KB-aligned native `.so` libraries.
- The project-level test and runtime evidence, including known limitations, is
  maintained in [implementation status](implementation-status.md).
