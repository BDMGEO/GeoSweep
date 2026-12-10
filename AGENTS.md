# Agent handoff

## Specialized Agent Guardrails (Read Before Editing)

Every coding, documentation, design, web, or QA agent working in this repository **must** read the relevant specialist module(s) in `.agents/` before making changes:

| Task Domain | Mandatory Module | Enforces |
| :--- | :--- | :--- |
| Copy, UI strings, docs, store text, print copy | [`.agents/01_TONE_LANGUAGE_AND_EDITORIAL.md`](.agents/01_TONE_LANGUAGE_AND_EDITORIAL.md) | Calm instrument-grade voice, Oxford commas, `OGC API - Tiles` / `OGC API - EDR`, PolyForm Noncommercial 1.0.0 (`open-standards, source-available`), banned-word blocklist |
| UI themes, CSS, Compose, SVG marks, graphics, print | [`.agents/02_BRAND_CONSISTENCY_AND_COLOR_SYSTEM.md`](.agents/02_BRAND_CONSISTENCY_AND_COLOR_SYSTEM.md) | Supercell v2 6-band mark (`>= 0.25x` clear space), Night HUD & Daylight HEX/CMYK tokens, Okabe-Ito CUD palette, `tnum`, WCAG AA contrast (`>= 4.5:1`), approved HUD layout |
| Specs, READMEs, feature lists, release notes, CTAs | [`.agents/03_PRODUCT_SCOPE_AND_SIDELOAD_TRUTH.md`](.agents/03_PRODUCT_SCOPE_AND_SIDELOAD_TRUTH.md) | `app.geosweep`, `targetSdk 36`, MapLibre `11.8.0`, Car App `1.7.0+` (`WEATHER`), `STALE >= 10 min`, GitHub Releases sideload-only CTAs, v1.1+ feature quarantine |
| Kotlin, Compose, Glance, Android Auto, XML, Gradle | [`.agents/04_ANDROID_ENGINEERING_SECURITY_API36.md`](.agents/04_ANDROID_ENGINEERING_SECURITY_API36.md) | `16 KB` ELF alignment, APK v3 signing, `127.0.0.1`-only cleartext, SSRF/payload caps, Android Keystore AES-GCM, backup exclusions, API 36 runtime hardening |
| `site/`, `tools/`, `.github/workflows/site-ci.yml` | [`.agents/05_WEB_SECURITY_CSP_GEO_ZERO_COOKIE.md`](.agents/05_WEB_SECURITY_CSP_GEO_ZERO_COOKIE.md) | Strict CSP (zero inline executable `<script>`, zero `'unsafe-inline'`), exact-1 Cloudflare beacon (`b8aab094006b4e148442457b24854258`), zero cookies, `https://geosweep.app/` canonicals, `/llms.txt` |
| Tests, QA matrices, release readiness, screenshots | [`.agents/06_QA_EVIDENCE_AND_ANTI_FABRICATION.md`](.agents/06_QA_EVIDENCE_AND_ANTI_FABRICATION.md) | Zero fabricated hashes/logs/captures, `[!] Blocked on External Asset` tagging, `-debug` screenshot rejection, 3-tier verification, 2-strike escape hatch |

### Universal Non-Negotiables (Always Active)
- **Identity & Licensing:** Brand is `GeoSweep`, public package ID is `app.geosweep`, and license is **PolyForm Noncommercial 1.0.0** (always **"open-standards, source-available"**—never `"open source"` or `"license undecided"`).
- **Truth Boundaries:** `STALE` threshold is `>= 10 min` (`StaleDataPolicy`); never present quarantined v1.1+ features (`PMTiles`, `GeoRecipe`, `EDR /corridor`, `4D z-levels`, native `GeoJSON / OGC API - Features`) as shipping v1.0.
- **Privacy & Security:** Zero ad SDKs, zero analytics SDKs, zero website cookies, explicit-only EDR Identify, Android Keystore AES-GCM (never `EncryptedSharedPreferences`), and strict CSP with zero inline executable `<script>` tags on `site/`.
- **Verification & Honesty:** Separate **implemented**, **build/test verified**, and **runtime verified** claims; never fabricate SHA-256 fingerprints, hardware captures, or pass logs; stop after two failed verification attempts and ask the owner.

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
  Java 17, and Android SDK Platform 36.
- The Windows development environment is Miniforge at
  `%USERPROFILE%\miniforge3`; the `geoauto-android` environment contains
  OpenJDK 17 and the Android SDK. See [docs/development.md](docs/development.md)
  for setup and build commands.
- With that toolchain, `:app:compileDebugKotlin`, `:app:testDebugUnitTest`
  (36 suites, 159 tests, 0 failures/errors/skips), `:app:assembleDebug`,
  and `:app:lintVitalRelease` have passed in documented runs (and signed
  `:app:assembleRelease` passed on prior release-secret runs). The debug APK is
  written to `app/build/outputs/apk/debug/app-debug.apk`.
- Release builds read signing config from `keystore.properties` (root project,
  gitignored) or environment variables (`GEOSWEEP_STORE_FILE`,
  `GEOSWEEP_STORE_PASSWORD`, `GEOSWEEP_KEY_ALIAS`, `GEOSWEEP_KEY_PASSWORD`),
  and expose an optional 64-char hex Ed25519 catalog public key via
  `GEOSWEEP_CATALOG_PUBKEY_HEX` (`BuildConfig.CATALOG_ED25519_PUBKEY_HEX`).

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

### Emulator automation & SDK notes

- **PowerShell `sdkmanager.bat` semicolon quoting**: Windows PowerShell 5.1
  splits semicolon-delimited SDK package IDs passed directly to
  `sdkmanager.bat`. Wrap the invocation in `cmd /c`, e.g.
  `cmd /c "echo y | \`"$sdk\cmdline-tools\latest\bin\sdkmanager.bat\`" --sdk_root=\`"$sdk\`" \`"extras;google;auto\`""`.
- **DHU vs `GeoAuto_API_35` image**: `extras;google;auto`
  (`desktop-head-unit.exe` v2.0.0) is installed under
  `%USERPROFILE%\miniforge3\envs\geoauto-android\Android\Sdk\extras\google\auto\`,
  but the `GeoAuto_API_35` (`google_apis`) image ships only
  `/product/priv-app/AndroidAutoStubPrebuilt` (`1.2.542030-stub`), which lacks a
  head-unit server. Live DHU testing requires a Play-enabled emulator or
  physical device with the full `com.google.android.projection.gearhead` app.
- **`uiautomator dump` & Compose automation**:
  - `rm -f` the remote `/sdcard/*.xml` file before running `uiautomator dump`
    and retry if it fails, because MapLibre GL continuously renders frames and
    can leave stale XML behind on transient idle-state timeouts.
  - Check `adb shell dumpsys input_method` for `mInputShown=true` and dismiss
    the IME before tapping lower-sheet buttons (`uiautomator` reports nodes
    sitting behind the soft keyboard).
  - Compose Material3 `Switch` nodes report `checkable="true"` on
    `android.view.View` rather than `class="android.widget.Switch"`.
  - `ModalBottomSheet` opens half-expanded (`y ~ 1348..2400`); scroll the
    inner `Column` inside sheet bounds so buttons and feedback messages are
    within the viewport.
  - When polling `shared_prefs/geoauto_boot_health.xml` to test the 3-starts-in-10s
    Safe Mode trigger, match `start_timestamps_ms">[0-9]{10,}` rather than
    bare `[0-9]` (which false-matches `<?xml version='1.0'`).
  - Multi-parameter `icoads-sst` CoverageJSON responses (`SST`, `AIRT`, `UWND`,
    `VWND`) can expand the bottom HUD card and push the `Offline | Network | OGC
    Layers` row off-screen; use inland test coordinates (e.g. `-105.0, 40.0`)
    when automating bottom-bar actions until `lastIdentifySummary` is bounded.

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
  `parameter-name=SST` (and during one coastal check at `39.0707, -75.5602`
  intermittently returned a multi-parameter CoverageJSON whose long summary
  expanded the bottom HUD card); the alternate `obs` collection returned
  `invalid provider type`. Treat live EDR identify as unreliable/upstream-dependent
  unless verified against a controlled endpoint.
- On `GeoAuto_API_35` (`emulator-5554`), runtime checks also verified:
  - `SafeModeRecoveryScreen`: 3 rapid `force-stop`/start cycles within 10 s
    triggered safe mode and all 4 recovery actions worked, clearing after 5 s
    of healthy startup.
  - `FairUseBackoffInterceptor`: an HTTP 429 (`Retry-After: 30`) from a local
    `10.0.2.2` server triggered local per-host cooldown with zero extra network
    calls on repeat taps.
  - `CatalogRepository` + `Ed25519CatalogSignatureVerifier` (API 33+ gated):
    `OgcLayerManagerSheet` displayed `"Catalog presets"` in bundled fallback
    mode alongside the preserved SatCORPS preset.
  - Opt-in `RotatingGeoJsonlLogger` (`DriveTrackLoggingController`): off by
    default (`files/drive_tracks` absent); enabling via `Network & Cache` +
    simulated GPS wrote `drive_track_active.geojsonl`, and `"Delete all drive
    tracks"` removed it.
- Keep `app/src/main/assets/default_ogc_catalog.json` UTF-8 **without** a BOM:
  `library/03-android-engineering/default_ogc_catalog.schema-v2.json` contains a
  UTF-8 BOM, which causes `tools/sign_ogc_catalog.py` to fail with
  `Unexpected UTF-8 BOM`. Keep `CatalogLayerMapper` restricted to `{z}/{y}/{x}`
  layers (`ZXY` temporal layers belong in the playback selector).
- Keep `AntimeridianRingSplitter` wired into both `RangeRingGeometryBuilder`
  (`MultiLineString` GeoJSON) and `WidgetLocationAndRingsDrawer`.
- Keep `DriveTrackLoggingController` off by default, keep its in-app disclosure
  and delete-all control in `SettingsAboutScreen`, and keep its
  paths excluded in `backup_rules.xml` and `data_extraction_rules.xml`.
- Launcher placement of the `GeoAutoMap` 4x2 widget succeeded and its controls
  appeared; tapping Refresh left the widget's EDR status at HTTP 500. The
  offline sheet opened and created a region, but download remains at `0 / 1`
  resources because MapLibre cannot resolve the loopback host `localhost`
  (`No address associated with hostname`). Use a numeric loopback style URL
  and keep `includeSubdomains="false"` on scoped cleartext domains (`127.0.0.1`,
  `10.0.2.2`) in `network_security_config.xml` (`:app:lintVitalRelease` enforces
  `includeSubdomains`). Android Auto DHU (`extras;google;auto`) is installed in
  the SDK, but `GeoAuto_API_35` has only the Android Auto stub APK so live
  head-unit validation remains unverified. The existing credential indicator
  showed encrypted storage for the demo origin, but authenticated credential
  use remains unverified because the demo endpoint is public and no test
  credential endpoint was available. Check
  [docs/implementation-status.md](docs/implementation-status.md) before
  claiming otherwise.
- Do not log credentials or store them in plaintext. Keep network security
  scoped; never enable cleartext globally to work around TLS issues.
- In `GeoAutoApplication`, initialize MapLibre with `MapLibre.getInstance(this)`
  before registering the shared OkHttp client with
  `HttpRequestUtil.setOkHttpClient(...)`.
