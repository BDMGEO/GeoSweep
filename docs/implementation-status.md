# Implementation status

This page describes the current app, not the original proposed work. The
[findings register](findings.md) preserves the engineering assessment and
remediation context; this page is authoritative for current status and
verification.

## Executive summary

| Area | Current implementation | Evidence and verification | Status |
| --- | --- | --- | --- |
| Android app/build | Single `:app` Gradle project; Kotlin/Compose, MapLibre, Android for Cars, Glance widget dependencies | JDK 17 / SDK 35 compile, 67-test unit suite, and debug assembly passed; APK produced | Build verified |
| OGC map and identify | OGC tile layer configuration, encrypted persistence of applied endpoint/layers, SatCORPS cloud effective particle size raster preset, EDR identify, CoverageJSON parsing, coordinate-order safeguards | Freshness service returned the latest time and a host-side tile request returned a 256x256 PNG. Emulator DNS prevented MapLibre in-app verification; EDR format fix is unit-tested (`f=json`) | Implemented; in-app network verification outstanding |
| Network and cache diagnostics | Shared OkHttp, connectivity telemetry, cache statistics, phone diagnostics sheet | Diagnostics sheet opened on Android 35 emulator | UI smoke-tested; metrics need broader device testing |
| Offline maps | Offline layer policy, composed offline styles, region manager, phone management sheet | Offline Maps sheet and zero-region state opened on emulator | UI smoke-tested; DNS blocked download/rendering; pause/resume/delete not verified |
| Temporal playback/date stamp | Six-hour playback controller, phone controls/date stamp, car playback/date stamp integration | Latest integration build passed 67 tests | Implemented; Android Auto host and full playback behavior not verified |
| OGC discovery/layer management | Dynamic collection discovery and phone layer-management UI | Emulator app and OGC tile/style code launched; DNS blocked collection discovery and tile rendering | UI partially verified; applying a discovered layer end-to-end not verified |
| Credentials/configuration | Android Keystore-backed AES-GCM credential storage; encrypted applied endpoint/layer configuration; portable config codec; widget viewport DataStore | Unit tests cover credential crypto/origin scoping, portable config, and applied OGC configuration codec. Credential UI and restored configuration have not been exercised on-device | Implemented; runtime verification outstanding |
| Location, heading, and rings | Shared location state, sensor fusion, location puck/heading and geodesic rings | Emulator simulated location, puck/rings, heading, and foreground service passed. Physical sensors/GNSS remain unverified | Emulator behavior verified; physical-device validation outstanding |
| Android Auto | Car service, surface/presentation renderer, stable-area handling, playback/date stamp, live location puck/heading/range-ring overlays, foreground location service wiring | Renderer changes compile and the 67-test suite passes; no DHU/physical head unit was available | Implemented; host validation outstanding |
| Home-screen widget | Glance widget, persisted viewport, background snapshot worker, bounded tile rendering, heading/rings | Widget receiver/catalog were discovered; launcher automation could not place an instance, and DNS blocked snapshot rendering | Implementation/unit verified; launcher/device validation outstanding |

## Feature details and outstanding checks

### Mapping, data, and networking

The app has a shared live repository and shared OkHttp client. OGC tile
templates preserve `{z}/{y}/{x}` ordering, and EDR point requests preserve
`POINT(lon lat)`. CoverageJSON parsing and coordinate/timeline regression cases
are covered by local unit tests. Collection discovery has succeeded against the
configured demo service in an earlier emulator check. In the latest runtime
pass, emulator DNS failed for the demo and tile hosts, so discovery and applying
a discovered layer were not verified.

The OGC layer manager now offers a SatCORPS `cloud_eff_particle_size` raster
preset. It uses the supplied `gcc_geo_leo_spatial` WebMercator tile route,
`{z}/{y}/{x}` order, and the supplied 0–100 white-to-magenta color scale. When
the sheet opens, it requests the latest UTC data timestamp from
`/api/datastores/gcc_geo_leo/freshness` under the `/api/zarr` base path; users
can refresh it or enter a timestamp manually. A direct freshness request returned
`latest_data_time=2026-12-06T01:00:00Z`; a tile request at that time returned
HTTP 200 and a valid 256x256 PNG. URL/time handling is unit-tested. Emulator DNS
still prevents verifying the in-app freshness request and MapLibre rendering.
The [SatCORPS Zarr API docs](https://satcorps.larc.nasa.gov/api/zarr/docs)
document the freshness service; the separately linked
[data-products API docs](https://satcorps.larc.nasa.gov/api/data/docs) do not.

The demo EDR identify request previously returned HTTP 400 because the app sent
`f=CoverageJSON`; the demo collection requires `f=json`. The request builder now
uses `f=json`, and a unit regression test verifies longitude-first `coords` plus
the format parameter. A later emulator attempt was blocked by DNS, so live
CoverageJSON retrieval is not yet recorded as successful.

### Offline maps and diagnostics

The phone includes offline-region management, offline style composition,
network diagnostics, and cache statistics. The sheets were opened on an
Android 35 emulator. This is not equivalent to verifying region creation,
download recovery, deletion, cache eviction, or offline map rendering; those
flows remain outstanding.

### Temporal playback and Android Auto

Phone playback and date-stamp UI are integrated, and car playback/date-stamp
controls are present in the renderer. The car renderer installs the shared
location/range overlay on its MapLibre style and updates the puck, heading, and
rings as live repository state changes. This is compile/test verified, but the
Android Auto surface implementation has not been exercised on an Android Auto
host. Do not claim car map rendering, playback synchronization, touch behavior,
or location service operation works at runtime until that validation is
performed.

### Credentials and configuration persistence

OGC credentials use Android Keystore-backed AES-GCM storage and origin-scoped
request handling. Applied endpoint/layer configuration is encoded with a
strict schema and stored as AES-GCM ciphertext in app-private DataStore using a
separate Android Keystore key; URL query credentials are rejected by the
configuration codec. Credential encryption, authenticated requests, and
configuration restoration have not been exercised on-device.

### Location, heading, rings, and widget

The integrated app contains the location foreground service, heading fusion,
range-ring overlay, and widget rendering pipeline. The widget has not been
validated in a launcher. Foreground service behavior and heading/ring
presentation should be checked on target physical devices; car-specific
behavior also requires an Android Auto host.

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
