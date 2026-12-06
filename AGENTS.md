# Agent handoff

## Documentation

- Start at [docs/README.md](docs/README.md) for the current documentation index.
- Follow [docs/AGENTS.md](docs/AGENTS.md) when changing documentation. Keep
  implementation status and verification claims aligned with the code and
  observed test/runtime results.
- Current architecture and known validation gaps are documented in
  [docs/architecture.md](docs/architecture.md) and
  [docs/implementation-status.md](docs/implementation-status.md).
- The consolidated assessment history is in
  [docs/findings.md](docs/findings.md); current implementation and validation
  are in the architecture/status guides. Integrated code belongs in the
  `app/` source tree; do not retain duplicate standalone source handoffs.

## Project layout and build

- The Gradle Android application is the root project with one `:app` module.
- Android code belongs under `app/src/main/java/com/geoauto/app/`; resources
  belong under `app/src/main/res/`.
- The app uses Android Gradle Plugin 8.7.2, Kotlin 2.0.21, Gradle wrapper 8.9,
  Java 17, and Android SDK Platform 35.
- The Windows development environment is Miniforge at
  `%USERPROFILE%\miniforge3`; the `geoauto-android` environment contains
  OpenJDK 17 and the Android SDK. See [docs/development.md](docs/development.md)
  for setup and build commands.
- With that toolchain, `:app:compileDebugKotlin`, `:app:testDebugUnitTest`, and
  `:app:assembleDebug` have passed in documented runs. The debug APK is written to
  `app/build/outputs/apk/debug/app-debug.apk`.

## Manual emulator handoff

For user-facing instructions to build, start the emulator, install the APK,
and launch GeoSweep, see [START-EMULATOR.md](START-EMULATOR.md).

### Windows ADB recovery notes

The API 35 AVD is named `GeoAuto_API_35` and is stored under
`%USERPROFILE%\.android\avd`. If a normal launch fails with access-denied
errors creating files such as `snapshot.lock.lock` or
`emu-last-feature-flags.protobuf.lock`, ADB may never list the emulator and
the SDK's `crashpad_handler.exe` may show an application-error dialog. Keep
the AVD and its user data; do not delete its files or wipe its data to fix
host-side lock access.

Use the Miniforge SDK and a separate writable emulator user directory, then
start the AVD read-only. In PowerShell from the repository root:

```powershell
$envRoot = "$env:USERPROFILE\miniforge3\envs\geoauto-android"
$sdk = "$envRoot\Android\Sdk"
$env:JAVA_HOME = "$envRoot\Library"
$env:ANDROID_HOME = $sdk
$env:ANDROID_SDK_ROOT = $sdk
$env:ANDROID_USER_HOME = (Join-Path (Get-Location) ".emulator-user")
$env:ANDROID_EMULATOR_HOME = $env:ANDROID_USER_HOME
$env:Path = "$env:JAVA_HOME\bin;$sdk\platform-tools;$sdk\emulator;$env:Path"
New-Item -ItemType Directory -Force -Path $env:ANDROID_USER_HOME | Out-Null
& "$sdk\emulator\emulator.exe" -avd GeoAuto_API_35 `
  -read-only -no-snapshot -no-window -no-audio -gpu swiftshader_indirect
```

Omit `-no-window` when the emulator UI should be visible; it is not required
for the ADB device to be usable.

The protected AVD definition still needs to be readable, and the emulator may
need an approved elevated launch to access the profile lock files. Do not run
multiple writable instances of this AVD. In another terminal, set the same
SDK path and confirm it booted:

```powershell
$adb = "$env:USERPROFILE\miniforge3\envs\geoauto-android\Android\Sdk\platform-tools\adb.exe"
& $adb devices -l
& $adb -s emulator-5554 wait-for-device
do {
    Start-Sleep -Seconds 2
    $boot = (& $adb -s emulator-5554 shell getprop sys.boot_completed).Trim()
} while ($boot -ne "1")
& $adb -s emulator-5554 shell getprop ro.build.version.sdk
```

The verified recovery produced serial `emulator-5554`, API level 35, and a
working GeoSweep launch. Keep the emulator process running while delegated
agents perform device checks; share the serial and observed boot/API state.

To pass runtime results back to Copilot or a delegated agent, include:

- The feature tested and exact UI steps, including any permissions granted.
- Device serial, Android/API version, network state, and whether location was
  simulated or from physical hardware.
- Expected versus observed behavior, including the exact error text.
- A screenshot attachment or a short, redacted `logcat` excerpt when useful.
- Whether the result reproduced and any constraints (DNS, unavailable host,
  launcher automation, or missing test credentials).

Give an agent the active emulator serial if it should run ADB checks. If it
cannot access the live device, attach or paste the observations and evidence;
do not assume it can see the emulator UI. Never share credentials, tokens, or
unredacted logs.

## Integration constraints

- `LiveGeoRepository`, `AppServicesContainer`, `MainActivity`,
  `GeoCarAppService`/`CarMapRenderer`, the app manifest, and Gradle files are
  shared integration points; avoid parallel edits to them.
- Read [docs/architecture.md](docs/architecture.md) and the relevant
  [implementation-status details](docs/implementation-status.md) before
  changing shared state, lifecycle, caching, or car rendering.
- Preserve OGC API - Tiles `{z}/{y}/{x}` order and EDR `POINT(lon lat)` order.
- The configured pygeoapi demo EDR endpoint accepts `f=json`; requesting
  `f=CoverageJSON` returns HTTP 400 (`Invalid format requested`). Keep the
  request-format regression test when changing `OgcEdrClient`.
- SatCORPS `cloud_eff_particle_size` is configured as a raster tile layer in
  the OGC layer manager, using the supplied `gcc_geo_leo_spatial` endpoint,
  `{z}/{y}/{x}` order, and URL-encoded query values. Preserve its tile-template
  regression test when changing the preset. Fetch its latest timestamp from
  `/api/datastores/gcc_geo_leo/freshness` under the `/api/zarr` base path; do
  not hardcode a current data time. The `/api/zarr/docs` Swagger page documents
  this service; `/api/data/docs` documents a separate data-products API. On
  the current API 35 emulator, the freshness request succeeded and the
  SatCORPS raster was visibly rendered after applying the preset. Its default
  palette appeared as a blue overlay; a custom white-to-magenta palette was
  added and exercised with the generated tile request. Do not treat older
  saved layer URLs as the updated preset; remove and re-add a preset to exercise
  its current URL.
- The Android 35 `GeoAuto_API_35` emulator launched the app and verified
  simulated location, heading/rings, foreground location service, basemap
  rendering, and Wi-Fi network metrics. This is not physical GNSS/sensor
  validation. DNS and HTTPS access to the demo and SatCORPS hosts worked on
  this emulator. The demo `icoads-sst` EDR position route returned HTTP 500
  when requested directly in emulator Chrome with `f=json` and
  `parameter-name=SST`; the alternate `obs` collection returned `invalid
  provider type`. Treat EDR identify as blocked by the upstream demo service,
  not verified as successful.
- Launcher placement of the `GeoAutoMap` 4x2 widget succeeded and its controls
  appeared; tapping Refresh left the widget's EDR status at HTTP 500. The
  offline sheet opened and created a region, but download remains at `0 / 1`
  resources because MapLibre cannot resolve the loopback host `localhost`
  (`No address associated with hostname`). Use a numeric loopback style URL
  and keep cleartext permission scoped to that address. No Android
  Auto DHU/head unit was available. The existing credential indicator showed
  encrypted storage for the demo origin, but authenticated credential use
  remains unverified because the demo endpoint is public and no test credential
  endpoint was available. Check
  [docs/implementation-status.md](docs/implementation-status.md) before
  claiming otherwise.
- Do not log credentials or store them in plaintext. Keep network security
  scoped; never enable cleartext globally to work around TLS issues.
- In `GeoAutoApplication`, initialize MapLibre with `MapLibre.getInstance(this)`
  before registering the shared OkHttp client with
  `HttpRequestUtil.setOkHttpClient(...)`.
