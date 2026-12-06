# Implementation status

This page describes the current app, not the original proposed work. The
[findings register](findings.md) preserves the engineering assessment and
remediation context; this page is authoritative for current status and
verification.

## Executive summary

| Area | Current implementation | Evidence and verification | Status |
| --- | --- | --- | --- |
| Android app/build | Single `:app` Gradle project; Kotlin/Compose, MapLibre, Android for Cars, Glance widget dependencies | JDK 17 / SDK 35 clean compile, 59-test unit suite, and debug assembly passed; APK produced | Build verified |
| OGC map and identify | OGC tile layer configuration, EDR identify, CoverageJSON parsing, coordinate-order safeguards | Unit tests cover OGC formatting/parsing; demo EDR smoke request returned HTTP 400 and the app surfaced the error | Implemented; endpoint response needs investigation |
| Network and cache diagnostics | Shared OkHttp, connectivity telemetry, cache statistics, phone diagnostics sheet | Diagnostics sheet opened on Android 35 emulator | UI smoke-tested; metrics need broader device testing |
| Offline maps | Offline layer policy, composed offline styles, region manager, phone management sheet | Offline Maps sheet opened on emulator | UI smoke-tested; download, resume/pause, delete, and offline rendering not verified |
| Temporal playback/date stamp | Six-hour playback controller, phone controls/date stamp, car playback/date stamp integration | Baseline unit/build and phone UI checks passed; clean integration build passed 59 tests | Implemented; Android Auto host and full playback behavior not verified |
| OGC discovery/layer management | Dynamic collection discovery and phone layer-management UI | Collection discovery succeeded on Android 35 emulator | Discovery verified; applying a discovered layer end-to-end not verified |
| Credentials/configuration | Android Keystore-backed AES-GCM credential storage; portable config codec; widget viewport DataStore | Focused unit tests cover AES-GCM round-trip/tamper rejection, origin scoping, portable codec, and in-memory OGC config. Credential UI and Android Keystore behavior remain unexercised; endpoint/layer config is not process-persistent | Implemented; runtime credential flow and configuration-persistence gaps remain |
| Location, heading, and rings | Shared location state, sensor fusion, location puck/heading and geodesic rings | Source and unit-test coverage exist; physical-device behavior not recorded as verified | Implemented; device validation outstanding |
| Android Auto | Car service, surface/presentation renderer, stable-area handling, playback/date stamp, foreground location service wiring | No Android Auto host/device runtime validation | Implemented; host validation outstanding |
| Home-screen widget | Glance widget, persisted viewport, background snapshot worker, bounded tile rendering, heading/rings | Not validated in a launcher | Implemented; launcher validation outstanding |

## Feature details and outstanding checks

### Mapping, data, and networking

The app has a shared live repository and shared OkHttp client. OGC tile
templates preserve `{z}/{y}/{x}` ordering, and EDR point requests preserve
`POINT(lon lat)`. CoverageJSON parsing and coordinate/timeline regression cases
are covered by local unit tests. Collection discovery has succeeded against the
configured demo service on the emulator, but applying a discovered layer to the
map has not been verified end-to-end.

The demo EDR identify request returned HTTP 400 during the emulator smoke test.
The request failure was surfaced rather than hidden; investigate the endpoint
and request expectations if that service is expected to work. Do not interpret
the UI being available as proof of a successful EDR response.

### Offline maps and diagnostics

The phone includes offline-region management, offline style composition,
network diagnostics, and cache statistics. The sheets were opened on an
Android 35 emulator. This is not equivalent to verifying region creation,
download recovery, deletion, cache eviction, or offline map rendering; those
flows remain outstanding.

### Temporal playback and Android Auto

Phone playback and date-stamp UI are integrated, and car playback/date-stamp
controls are present in the renderer. The Android Auto surface implementation
has not been tested on an Android Auto host. Do not claim car map rendering,
playback synchronization, touch behavior, or location service operation works
at runtime until that validation is performed.

### Credentials and configuration persistence

OGC credentials use Android Keystore-backed AES-GCM storage and origin-scoped
request handling. Credential encryption and authenticated requests have not
been exercised on the emulator with a credential. OGC endpoint/layer
configuration currently remains in memory and does not survive process
restarts.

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
- Install and launch on Android 35 `GeoAuto_API_35` emulator.
- Open Network & Cache and Offline Maps sheets; discover OGC collections.

The clean integrated run reported 15 suites / 59 tests with zero failures,
errors, or skips. It produced the debug APK at
[`app/build/outputs/apk/debug/app-debug.apk`](../app/build/outputs/apk/debug/app-debug.apk).

The emulator exposed an initialization-order requirement: call
`MapLibre.getInstance(this)` before `HttpRequestUtil.setOkHttpClient(...)` in
`GeoAutoApplication`.

These results are a recorded baseline, not evidence that every runtime path
listed above works. See [development setup](development.md) for commands and
[architecture](architecture.md) for system boundaries.
