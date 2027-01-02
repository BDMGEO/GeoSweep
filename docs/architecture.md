# Architecture

## Project shape

GeoSweep is a two-module Android application: the root Gradle project
includes `:core` (pure Kotlin/JVM domain logic) and `:app` (Android UI,
Android Auto, Glance widget, and platform integration). The phone UI is Jetpack Compose with MapLibre Native, Android
Auto uses the Android for Cars App Library and a MapLibre renderer hosted by a
`Presentation`, and the home-screen widget uses Jetpack Glance with an
off-screen bitmap renderer.

Application code is under
[`app/src/main/java/com/geoauto/app/`](../app/src/main/java/com/geoauto/app/).
The main packages are:

| Package | Responsibility |
| --- | --- |
| `config/` | Persisted UI theme (`ThemeMode`), unit (`MeasurementSystem`), default NEXRAD history window (`NexradHistoryWindow`), and active radar/imagery preferences (`nexradEnabled`, `nexradOpacity`, `basemapEnabled`, `basemapOpacity`, and `activePlaybackLayerName` for `RADAR_LIVE`/`OBSERVATIONS`) via `GeoSweepPreferencesStore` |
| `data/` | Shared location/identify state, adaptive GNSS profiles, `NwsPointTelemetryClient` (`api.weather.gov` US primary), `EdrEndpointResolverAndFallback` (approximate Census-derived land boundary + legacy migration guard), `OgcEdrClient` typed `EdrResult` + `CoverageJSON` parsing, collection discovery |
| `catalog/` | Schema-v2 catalog parsing (`minSupportedAppVersion`), API 33+ Ed25519 verification, ETag cache, bundled preset fallback |
| `diagnostics/` | Crash-loop safe-mode guard, opt-in local drive-track controller, metadata-only HTTP log, track export |
| `networking/` | Shared OkHttp setup (`TileReuseInterceptor`, `SixHourImageryRequestInterceptor`, `SixHourImageryResponseInterceptor`, `SafeRedirectAndSizeInterceptor`, `ServerClockInterceptor`, and `LocalNetworkGuard`), `250 MiB` `ogc_shared_http_cache`, connectivity telemetry + pool eviction, `CacheStatsTracker`, and Keystore credentials |
| `ogc/` | Antimeridian ring splitter, HTTP 429/503 fair-use backoff (`BackoffCooldownState`), rotating `.geojsonl` writer |
| `offline/` | Layer policy/configuration, offline region management (`127.0.0.1` loopback, `filesDir/basemaps` vs `cacheDir/ogc_tiles`, `StatFs` guard, API 34+ `OfflineDownloadJobService` + battery-friendly `OfflineDownloadWorker`), style composition |
| `temporal/` | Configurable rolling NEXRAD timeline (up to 6 hours), bounded `SlidingRasterFramePool`, persistent 6-hour frame index (`TemporalFrameCacheIndex` / `FileTemporalFrameCacheIndex`), `TemporalCachePruneWorker`, per-slice telemetry (`TimeSliceHealthTracker` / `TimeSliceTelemetryInterceptor` / `TimeSliceTileUrlMatcher`), and `StaleDataPolicy` (`>= 10 min` anchored to HTTP `Date`) |
| `map/`, `location/` | Map overlays, CUD colorblind radar palette, dashed/haloed range rings, identify crosshair overlay, `ConusCoverageGuard`, heading fusion, platform location source, shared GNSS session, and receiver diagnostics |
| `car/` | Android Auto `WEATHER` service (`GeoCarAppService`, `GeoCarSession`, `GeoWeatherCarScreen` using `MapWithContentTemplate`, `GeoCarMapRendererBridge`, `ParkedPhoneSetupScreen`, `CarMotionPlaybackGate` + `CarPlaybackPolicy` dual-flavor `play`/`sideload` gate, `RenderSurfaceArbiter`), 30 fps / thermal-throttled `CarMapRenderer`, glanceable `>= 24sp` `CarTimelineStampView` |
| `widget/` | Per-`appWidgetId` isolated Glance UI (full-bleed canvas, top header with interactive `LIVE`/`PAUSED`/`LOADING...`/`Offline` status pill, no bottom control bar), `GeoWidgetConfigActivity` (`APPWIDGET_CONFIGURE`, `reconfigurable`), independent range-ring and blue-dot overlay rendering (`WidgetLocationOverlayRenderer`), `WidgetSnapshotWorker` (`NetworkType.UNMETERED` + battery-not-low + Power Saver check for periodic sync; `NetworkType.CONNECTED` for interactive refreshes; exponential backoff) |
| `ui/` | Phone activity (`MainActivity`), `MainViewModel` (`SavedStateHandle`), `GeoSweepNavHost`/`GeoSweepRoutes`, `GeoSweepTheme` Night/Daylight tokens (`tnum` numerals), HUD primitives (`HudGlassCard`, `LiveStatusPill`, `SlimZoomPill`, `SegmentedOptionRow`, `HudQuickSettingsPopup`, `NexradHistorySelector`), `MainMapHudScreen`, `MapHudEdgeStateOverlays` (`SignalLossChip`, `CudDbzLegendCard`), single-line feed status system (`HudFeedAlertModels`, `HudFeedAlertResolver`, `SingleLineFeedStatusPill`, `FeedStatusBottomSheet`, `HudFeedStatusHost`), `OgcPointIdentifySheet` (`EdrTelemetryMapper`), `OgcLayerManagerSheet`, `CustomOgcServerScreen` (external QR scanner intent via `com.google.zxing.client.android.SCAN` + paste fallback; no `CAMERA` permission), `OfflineBasemapsScreen`, `GeoSweepFtueOverlay`, `DiagnosticsSheet`, `SafeModeRecoveryScreen`, `SettingsAboutScreen`, `DeepLinkParser` |

The widget restores applied custom overlays from protected configuration and uses the default
IEM radar when radar is enabled and no custom overlay is active. Widget deletion cancels
instance work and serializes snapshot publication and cleanup; a failed overlay refresh
is marked incomplete.

The widget and location/heading/range-ring features are integrated in this
single app source tree. The [location, heading, and range rings reference](components/location-heading-range-rings.md)
documents the Android provider and lease model, heading fusion, GNSS dashboard
and integrity calculations, export behavior, and spherical ring geometry.
Standalone handoff copies are not part of the Gradle project.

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
[`GeoAutoApplication`](../app/src/main/java/com/geoauto/app/GeoAutoApplication.kt) gives MapLibre the same OkHttp client through `HttpRequestUtil`.
The optional `temporalFrameCache` indexes probe results. Tile bodies live in the HTTP cache and MapLibre's own stores.

[`LiveGeoRepository`](../app/src/main/java/com/geoauto/app/data/LiveGeoRepository.kt)
owns the canonical live location, adaptive `GnssProfile` (`DRIVING` 2 s vs `STATIONARY` 10 s, with stationary heartbeat updates),
and identify state. To avoid flashing the hardcoded fallback (`39.0707, -75.5602`) on cold starts,
`LiveGeoRepository` hydrates the last valid fix synchronously at startup from backup-excluded
`geosweep_last_location.xml` (persisted on moves `>= 250 m`) and seeds from
`PlatformLocationSource.getBestLastKnownLocation()` when location updates start (`hasCachedLocation = true`,
`hasGpsFix = false`, never overwriting a live fix or triggering EDR/drive-track writes);
`MainActivity` centers the camera on cached/seeded coordinates while respecting `FREE_PAN` for
widgets and deep links. Location updates do not initiate EDR queries; Identify requires an explicit user action. Active location consumers use a monotonic 30-second fix-age watchdog. Identify responses are associated with their request IDs so phone and car results cannot be displayed for a different request. The Identify badge uses the observation timestamp and the inclusive 10-minute freshness threshold. `LiveGeoRepository.identifyAt(...)` delegates to `PointIdentifyService`, which uses `EdrEndpointResolverAndFallback` (approximate Census-derived US state and territory land boundary) to route the default configuration to [`NwsPointTelemetryClient`](../app/src/main/java/com/geoauto/app/data/NwsPointTelemetryClient.kt) for eligible US points. A configured HTTPS collection takes precedence within its declared extent. Elsewhere the default returns a local setup prompt without transmitting coordinates. Identify responses use `no-store` and a 512 KiB cap. Phone and car consumers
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

## Temporal Playback and Tile Requests

[`TemporalPlaybackController`](../app/src/main/java/com/geoauto/app/temporal/TemporalPlaybackController.kt)
uses a separate controller per map style backed by
[`SlidingRasterFramePool`](../app/src/main/java/com/geoauto/app/temporal/SlidingRasterFramePool.kt).
It can display the OGC observations timeline or Iowa Environmental Mesonet N0Q radar frames
through the same play, pause, speed, and scrub controls. Radar frames use the five-minute WMS-T
endpoint with `maxZoom = 10f` and `rasterFadeDuration = 0`. Live radar slides a
configurable lookback window (`NexradHistoryWindow`: `-6hr`, `-5hr`, `-4hr`, `-3hr`,
`-2hr`, `-1hr`, or default `-30 min`) while retaining overlapping frames, synced from
`GeoSweepPreferencesStore` across `MainActivity` (via `MainViewModel`),
`HudQuickSettingsPopup`, `SettingsAboutScreen`, and `CarMapRenderer`. Historical
windows are selectable from one to six hours, with timestamps aligned to UTC
five-minute boundaries.

[`MainActivity`](../app/src/main/java/com/geoauto/app/ui/MainActivity.kt), [`CarMapRenderer`](../app/src/main/java/com/geoauto/app/car/CarMapRenderer.kt),
and the offline preview set the MapLibre prefetch zoom delta to zero. [`getViewportMapAsync`](../app/src/main/java/com/geoauto/app/map/ViewportTiles.kt)
reapplies it before style installation because MapLibre 13.8.1 can skip options on state restoration.
MapLibre selects whole tiles for each camera position. A tile can extend past the view, and a pan or zoom can request
intermediate views. The camera zoom can differ from the source zoom for 256 px tiles or at a source limit.
Explicit offline region downloads cover the selected region and zoom range.

Both renderers use [`MapLibreTemporalLayerPortAdapter`](../app/src/main/java/com/geoauto/app/map/MapLibreTemporalLayerPortAdapter.kt).
Neither injects the optional frame preloader. Pausing keeps one scan. Playing adds at most one upcoming scan
at near-zero opacity, including at loop wrap. Severe pressure drops that lookahead. Zero opacity releases the window.
The phone excludes the selected observation raster from static layers. Android Auto releases radar when its host stops
or radar is hidden. A retry remounts only affected scans already in the window. Others retry when shown.
[`WidgetTilePlanner`](../core/src/main/java/com/geoauto/app/tiles/WidgetTilePlanner.kt) independently computes
snapshot intersections, wraps longitude, and fetches each shared parent once for all visible crops.

1. **Requests and disk storage**. [TileReuseInterceptor](../app/src/main/java/com/geoauto/app/networking/TileReuseInterceptor.kt)
   serializes eligible GETs by full URL. A network 200 passes through the decoded 5 MiB guard
   and reaches EOF before the URL is released, even when no waiter has arrived at header time.
   Each caller goes through OkHttp's freshness and `Vary` checks. XYZ coordinates include source zoom.
   WMS uses `TIME`, `BBOX`, `WIDTH`, and `HEIGHT`. OGC observation tiles include `datetime`.
   A new URL gets a separate entry. A changed `Vary` header can replace the representation at one URL.
   The dispatcher allows six asynchronous requests per host.
   The shared `250 MiB` cache at `cacheDir/ogc_shared_http_cache` survives normal
   restarts. Eviction, Android storage pressure, or manual clearing can remove entries.
   Offline basemaps use separate storage. Identify and credentialed requests bypass reuse.
2. **Freshness and diagnostics**. [SixHourImageryCachePolicy](../app/src/main/java/com/geoauto/app/networking/SixHourImageryCacheInterceptor.kt)
   defaults eligible fixed-time imagery to seven days and other active imagery to six hours.
   Shorter `max-age` values, explicit `Expires` without `max-age`, mandatory validation, and explicit
   refresh requests take precedence. Private, cookie-setting, authenticated, and `no-store` tiles bypass storage.
   The scan's `STALE` threshold is independent of HTTP expiry. Maps and widgets never request extra stale time.
   [`FairUseBackoffInterceptor`](../core/src/main/java/com/geoauto/app/ogc/FairUseBackoffInterceptor.kt)
   uses elapsed time per host and port for HTTP 429, 502, and 503. Eligible tiles can pass a cache-only check
   while the service cools down. An expired timer admits one network probe even if Diagnostics polled the countdown.
   [Diagnostics](../app/src/main/java/com/geoauto/app/ui/diagnostics/DiagnosticsSheet.kt)
   separates HTTP disk occupancy from session bytes served. Two bounded sets track digests of the last
   4,096 distinct requested and downloaded URLs. A disk hit can be a repeat request without being a repeat download.
   Raw MapLibre 304 responses and OkHttp's merged 304 responses count as revalidations.
   Upstream 429s, local blocks, cache-only misses, errors, and cancellations have separate counters.
   MapLibre memory or native cache reads can bypass OkHttp entirely.
3. [`GeoSweepPreferencesStore`](../app/src/main/java/com/geoauto/app/config/GeoSweepPreferencesStore.kt)
   shares radar visibility, opacity, and history duration across phone and car. The phone also restores
   basemap preferences and the live radar or observations selection. Historical playback stays session-only.

## Playback, Location, and Download Ownership

`GeoAutoApplication` supplies WorkManager with job IDs 0 through 4099. The manifest removes the default WorkManager initializer so the custom configuration takes effect. `OfflineDownloadScheduler` assigns IDs starting at 4100 using the low 20 bits of each region ID. This keeps scheduled widget work and direct offline transfers in separate ranges.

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
- Keep `namespace = "com.geoauto.app"` alongside `applicationId = "app.geosweep"` (`1.1.2`, `versionCode = 10102`,
  `compileSdk = 37.2` / `targetSdk = 36`) and `useLegacyPackaging = false` with 16 KB-aligned native `.so` libraries.
- The project-level test and runtime evidence, including known limitations, is
  maintained in [implementation status](implementation-status.md).

## Basemap Recovery and PMTiles

The v1.1.2 build shares [BasemapStore](../app/src/main/java/com/geoauto/app/offline/BasemapStore.kt) between phone and projection. Open **Settings → Basemap Sources** to choose a PMTiles v3 archive or configure a fallback HTTPS style with same-origin resources. Use URLs without credentials, query parameters, or fragments. The default is OpenFreeMap. Recovery tries the optional fallback when online, a completed local region containing the camera center at the selected zoom, bundled Natural Earth boundaries at zooms 0–5, then a plain background. The last two styles have no online glyph or sprite dependencies. An outage can still interrupt live imagery.

An imported archive replaces the previous private copy in backup-excluded storage. The import limit is 256 MiB and the free-space reserve is 150 MiB. Switching away removes that copy. Remote archives must support HTTPS byte ranges. [PmTiles](../app/src/main/java/com/geoauto/app/offline/PmTiles.kt) validates the v3 header and bounded metadata before MapLibre reads tiles. Basic vector styling requires declared source layers. Raster tiles use a 256 px source. PMTiles is independent of MapLibre region downloads. Offline Maps continues to manage OpenFreeMap packs. Widgets retain their bundled map.

Rebuild the bundled map from the existing widget data with `python tools/builders/build_fallback_pmtiles.py` and Shapely 2. The archive contains coastlines, lakes, and borders. Keep the credits in [third-party notices](../THIRD_PARTY_NOTICES.md).

## Browser App

The v1.1.2 browser app is a static client under [site/app/](../site/app/) that runs on the MapLibre GL JS runtime vendored in site/app/vendor/. It has no shared runtime code with the :core or :app modules: radar, Identify, rings, heading fusion, custom services, Portable Config, and offline basemaps are separate JavaScript implementations of the Android behaviors, with browser storage (localStorage, IndexedDB, Web Crypto) in place of Android storage and Keystore. It does not provide widgets, Android Auto, background services, or native GNSS diagnostics. Requests go directly from the browser to public or configured providers, subject to CORS. See the [browser app reference](components/browser-app.md) for capabilities and boundaries, and [implementation status](implementation-status.md) for verification state.
