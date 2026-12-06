# Implementation status

This page describes the current app, not the original proposed work. The
[findings register](findings.md) preserves the engineering assessment and
remediation context; this page is authoritative for current status and
verification.

## Executive summary

| Area | Current implementation | Evidence and verification | Status |
| --- | --- | --- | --- |
| Android app/build | Single `:app` Gradle project; Kotlin/Compose, MapLibre, Android for Cars, Glance widget dependencies | JDK 17 / SDK 35 compile, 67-test unit suite, and debug assembly passed; APK produced | Build verified |
| OGC map and identify | OGC tile layer configuration, encrypted persistence of applied endpoint/layers, SatCORPS cloud effective particle size raster preset, EDR identify, CoverageJSON parsing, coordinate-order safeguards | API 35 emulator rendered the basemap and SatCORPS raster; freshness request succeeded. Direct `icoads-sst` EDR returned HTTP 500 in emulator Chrome with `f=json` and `parameter-name=SST`; alternate `obs` returned `invalid provider type` | Map/network rendering verified; EDR blocked by upstream demo service |
| Network and cache diagnostics | Shared OkHttp, connectivity telemetry, cache statistics, phone diagnostics sheet | Diagnostics sheet opened on Android 35 emulator | UI smoke-tested; metrics need broader device testing |
| Offline maps | Offline layer policy, composed offline styles, region manager, phone management sheet | API 35 emulator created a region with the loopback style server, but download stayed at `0 / 1`; MapLibre reported `Unable to resolve host "localhost": No address associated with hostname` | Not runtime verified; use numeric loopback URL, then retry download/rendering/pause/resume/delete |
| Temporal playback/date stamp | Shared phone playback controls for OGC observations and IEM N0Q radar; five-minute radar frames, live two-hour window, selectable 1/3/6-hour archive window, UTC/local timestamp readout, preloaded opacity swaps | `:app:testDebugUnitTest` passed with 74 tests, including six IEM radar timeline, WMS URL, and live-refresh tests; no radar emulator/runtime check performed | Build and unit tests verified; radar network/rendering and playback runtime behavior outstanding |
| OGC discovery/layer management | Dynamic collection discovery and phone layer-management UI | API 35 emulator discovered collections from the demo endpoint; SatCORPS freshness and raster requests reached their host, and applying the updated preset visibly changed the map | Runtime verified for discovery and raster display; scientific data-value validation outstanding |
| Credentials/configuration | Android Keystore-backed AES-GCM credential storage; encrypted applied endpoint/layer configuration; portable config codec; widget viewport DataStore | Applied OGC configuration survived force-stop/relaunch on API 35. Credential UI showed encrypted storage for the demo origin; authenticated use is unverified because the available endpoint is public and no test credential endpoint was available | Persistence runtime verified; authenticated request outstanding |
| Location, heading, and rings | Shared location state, sensor fusion, location puck/heading and geodesic rings | Emulator simulated location, puck/rings, heading, and foreground service passed. Physical sensors/GNSS remain unverified | Emulator behavior verified; physical-device validation outstanding |
| Android Auto | Car service, surface/presentation renderer, stable-area handling, playback/date stamp, live location puck/heading/range-ring overlays, foreground location service wiring | Renderer changes compile and the 67-test suite passes; no DHU/physical head unit was available | Implemented; host validation outstanding |
| Home-screen widget | Glance widget, persisted viewport, background snapshot worker, bounded tile rendering, heading/rings | `GeoAutoMap` 4x2 widget was placed from the API 35 launcher and its controls appeared. Tapping Refresh left the EDR status at HTTP 500 | Launcher placement verified; successful refresh/rendering outstanding |

## Feature details and outstanding checks

### Mapping, data, and networking

The app has a shared live repository and shared OkHttp client. OGC tile
templates preserve `{z}/{y}/{x}` ordering, and EDR point requests preserve
`POINT(lon lat)`. CoverageJSON parsing and coordinate/timeline regression cases
are covered by local unit tests. Collection discovery has succeeded against the
configured demo service in an earlier emulator check. DNS and HTTPS access to
the demo and SatCORPS hosts worked during the current API 35 runtime pass.

The OGC layer manager now offers a SatCORPS `cloud_eff_particle_size` raster
preset. It uses the supplied `gcc_geo_leo_spatial` WebMercator tile route,
`{z}/{y}/{x}` order, and the supplied 0–100 white-to-magenta color scale. When
the sheet opens, it requests the latest UTC data timestamp from
`/api/datastores/gcc_geo_leo/freshness` under the `/api/zarr` base path; users
can refresh it or enter a timestamp manually. A direct freshness request returned
`latest_data_time=2026-12-06T01:00:00Z`; a tile request at that time returned
HTTP 200 and a valid 256x256 PNG. The API 35 emulator freshness request
succeeded and MapLibre displayed the raster. A previously saved layer retained
the old server-default palette; after removing it and adding the current preset,
MapLibre requests included `style=raster/custom` and the encoded colormap. A
broad pink overlay was observed at the current emulator map location, so
scientific data-value/legend validation remains outstanding.
The [SatCORPS Zarr API docs](https://satcorps.larc.nasa.gov/api/zarr/docs)
document the freshness service; the separately linked
[data-products API docs](https://satcorps.larc.nasa.gov/api/data/docs) do not.

The demo EDR identify request previously returned HTTP 400 because the app sent
`f=CoverageJSON`; the demo collection requires `f=json`. The request builder now
uses `f=json`, and a unit regression test verifies longitude-first `coords` plus
the format parameter. In the current emulator pass, `icoads-sst/position`
returned a generic HTTP 500 when requested directly in Chrome with `f=json` and
`parameter-name=SST`, confirming that the failure is upstream of the app client.
The alternate `obs` collection returned `invalid provider type`; no working
alternate EDR collection was found on the configured demo host.

### Offline maps and diagnostics

The phone includes offline-region management, offline style composition,
network diagnostics, and cache statistics. On API 35, MapLibre rejected the
original file style URL. A loopback style server now allows region creation and
survives per-client socket timeouts, but the active region remained at `0 / 1`
resources because MapLibre could not resolve `localhost` (`No address
associated with hostname`). A numeric loopback URL with a matching scoped
network-security exception is the next fix. Download, recovery, deletion, cache
eviction, and offline rendering remain unverified.

### Temporal playback and Android Auto

Phone playback and date-stamp UI are integrated. The phone's global playback
selector can switch between OGC observations and IEM N0Q radar, using discrete
preloaded raster layers with opacity swaps. Radar uses the IEM WMS-T endpoint,
five-minute UTC timestamps, a three-minute live safety offset, a rolling
two-hour window, and historical windows of one, three, or six hours from the
2012 archive start. The live refresh retains overlapping frame sources. The
timestamp overlay shows local and UTC time. Kotlin compilation passed after
these changes; the radar endpoint, rendered tiles, archive picker, and playback
have not yet been exercised on an emulator. Six radar-specific unit tests cover
five-minute flooring and live safety offset, frame counts and archive boundary,
WMS request parameters and bbox token, and incremental live-window refresh.
Historical scan gaps are classified by the HTTP preloader and skipped, but
MapLibre tile error events are not currently surfaced separately.

Car playback/date-stamp controls are present in the renderer. The car renderer
installs the shared location/range overlay on its MapLibre style and updates the
puck, heading, and rings as live repository state changes. The Android Auto
surface implementation has not been exercised on an Android Auto host. Do not
claim car map rendering, playback synchronization, touch behavior, or location
service operation works at runtime until that validation is performed.

### Credentials and configuration persistence

OGC credentials use Android Keystore-backed AES-GCM storage and origin-scoped
request handling. Applied endpoint/layer configuration is encoded with a
strict schema and stored as AES-GCM ciphertext in app-private DataStore using a
separate Android Keystore key; URL query credentials are rejected by the
configuration codec. Applied configuration restoration survived force-stop and
relaunch on API 35. The credential UI showed encrypted storage for the demo
origin, but authenticated use remains unverified because the available demo
endpoint is public and no test credential endpoint was available.

### Location, heading, rings, and widget

The integrated app contains the location foreground service, heading fusion,
range-ring overlay, and widget rendering pipeline. An API 35 launcher placed
the `GeoAutoMap` 4x2 widget and displayed its pan/zoom, GPS, identify, and
refresh controls. Refresh left the upstream EDR HTTP 500 visible. Location and
heading checks used simulated emulator state; physical sensors and car-specific
behavior still require target hardware and an Android Auto host.

## Verification record

Verified with the Conda JDK 17 / Android SDK 35 toolchain:

- Baseline: `:app:compileDebugKotlin`, `:app:testDebugUnitTest` — 25 tests,
  and `:app:assembleDebug`
- Clean integrated run:
  `:app:clean :app:compileDebugKotlin :app:testDebugUnitTest :app:assembleDebug --console=plain`
- After adding the SatCORPS preset:
  `:app:compileDebugKotlin :app:testDebugUnitTest :app:assembleDebug --console=plain`
- Install and launch on Android 35 `GeoAuto_API_35` emulator.
- Open the Offline Maps sheet and observe its empty-region state.
- Simulate location and heading; verify the puck/rings and foreground location
  service. Physical device GNSS and sensor accuracy remain unverified.

The latest integrated run reported 16 suites / 67 tests with zero failures,
errors, or skips. It produced the debug APK at
[`app/build/outputs/apk/debug/app-debug.apk`](../app/build/outputs/apk/debug/app-debug.apk).

After wiring live location and range overlays into the car renderer and adding
encrypted OGC configuration persistence, `:app:compileDebugKotlin`,
`:app:testDebugUnitTest` (67 tests), and `:app:assembleDebug` passed. An API 35
AVD was started for follow-up runtime checks, but ADB did not expose a
connected device during this session; no new phone or Android Auto runtime
claims are made from that attempt.

The emulator exposed an initialization-order requirement: call
`MapLibre.getInstance(this)` before `HttpRequestUtil.setOkHttpClient(...)` in
`GeoAutoApplication`.

The latest emulator network checks could not resolve `demo.pygeoapi.io` or the
tile hosts. Android Auto host testing was blocked because no DHU/head unit was
available. Widget placement automation and credential form automation did not
complete; neither is evidence of a feature failure or runtime pass.

These results are a recorded baseline, not evidence that every runtime path
listed above works. See [development setup](development.md) for commands and
[architecture](architecture.md) for system boundaries.

## Git Integration suite integration

Reusable material from the suite was integrated. Build and unit-test verified (:app:testDebugUnitTest 89 tests, 0 failures; :app:assembleDebug succeeded). **Not runtime verified** on emulator, DHU, or device.

**Wired into the app:**
- FairUseBackoffInterceptor is added to the shared OkHttp client (SharedOkHttpFactory): HTTP 429/503 from a host triggers a local per-host cooldown honoring Retry-After (1-300 s, default 10 s).
- GeoCarAppService.createHostValidator() now uses CarHostValidators.create: debuggable builds still allow all hosts; non-debuggable builds enforce the Android Auto allowlist (hosts_allowlist_sample). Not tested on a head unit; a release build has not been exercised.
- BootHealth.recordStart runs in GeoAutoApplication.onCreate. MainActivity shows SafeModeRecoveryScreen after 3 starts within 10 s without a healthy mark (cleared after 5 s of stable run). Actions: clear live HTTP cache (offline maps untouched), reset applied OGC configuration (OgcMapConfigurationStore.clear()), copy recent diagnostics events to the clipboard, restart normally. A crash before MainActivity (for example inside AppServicesContainer.initialize) cannot show the screen.

**Still not wired:** AntimeridianRingSplitter (not used by range rings), RotatingGeoJsonlLogger (writes location data to disk; privacy decision pending), catalog/ (no production signature verifier; JDK Ed25519 needs API 33+ and minSdk is 26). Tink was not adopted. .github/workflows/android-ci.yml exists but has not run on GitHub.

Details: [OGC utilities](components/ogc-utilities.md), [catalog and CI](components/catalog-and-ci.md), [blockers pack review](components/blockers-pack-review.md). Proposals and non-buildable reference code are under library/03-android-engineering/proposals/.