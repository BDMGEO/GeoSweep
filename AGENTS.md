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
  are in the architecture/status guides. Standalone source handoffs remain
  outside `docs/`.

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
- With that toolchain, `:app:compileDebugKotlin`, `:app:testDebugUnitTest`
  (60 tests), and `:app:assembleDebug` have passed. The debug APK is written to
  `app/build/outputs/apk/debug/app-debug.apk`.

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
- The Android 35 `GeoAuto_API_35` emulator launched the app and verified
  simulated location, heading/rings, and foreground location service. This is
  not physical GNSS/sensor validation. Emulator DNS failed for demo and tile
  hosts during the latest runtime checks; do not treat those network failures
  as successful discovery, EDR, tile, or offline-download verification.
- No Android Auto DHU/head unit was available. Widget launcher placement,
  offline downloads/rendering, and authenticated credential use also remain
  runtime-unverified; check
  [docs/implementation-status.md](docs/implementation-status.md) before
  claiming otherwise.
- Do not log credentials or store them in plaintext. Keep network security
  scoped; never enable cleartext globally to work around TLS issues.
- In `GeoAutoApplication`, initialize MapLibre with `MapLibre.getInstance(this)`
  before registering the shared OkHttp client with
  `HttpRequestUtil.setOkHttpClient(...)`.
