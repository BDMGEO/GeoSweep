# Agent handoff

## Project layout

- The Gradle Android application is the root project with one `:app` module.
- Android code belongs under `app/src/main/java/com/geoauto/app/`; resources
  belong under `app/src/main/res/`.
- `HomeScreenWidget-Module/` and `LocationHeadingAndRangeRings-Module/` are
  standalone source handoffs, not Gradle modules. Their files were supplied flat
  at each module root; verify actual paths before relying on old prompts.
- The standalone prompts in `PROMPT_01_OFFLINE_TILE_CACHE.md`,
  `PROMPT_02_NETWORK_CACHE_STATS_AND_6H_PLAYBACK.md`, and
  `PROMPT_03_DATE_STAMP_AND_TIMELINE_CHART.md` describe requested product work.

## Build and local environment

- Root build uses Android Gradle Plugin 8.7.2, Kotlin 2.0.21, Gradle wrapper
  8.9, Java 17, and Android SDK Platform 35.
- The Windows workspace has Miniforge at `%USERPROFILE%\miniforge3`; its
  `geoauto-android` environment contains OpenJDK 17 and Android SDK Platform 35,
  Build-Tools 35.0.0, Platform-Tools, and command-line tools under
  `%USERPROFILE%\miniforge3\envs\geoauto-android\Android\Sdk`.
- Use `.\gradlew.bat :app:assembleDebug` from PowerShell after setting
  `JAVA_HOME`, `ANDROID_HOME`, and `ANDROID_SDK_ROOT` for the Conda environment
  and installing/accepting the required Android SDK packages.
- Verified with the Conda JDK 17 / SDK 35 toolchain:
  `:app:compileDebugKotlin`, `:app:testDebugUnitTest` (25 tests), and
  `:app:assembleDebug` pass. The debug APK is
  `app/build/outputs/apk/debug/app-debug.apk`. The app was installed and opened
  on the Android 35 `GeoAuto_API_35` emulator; the diagnostics and offline-map
  sheets opened, and OGC collection discovery succeeded.
- Runtime smoke-test AVD: `GeoAuto_API_35` (`emulator-5554`), Android 15/API 35,
  1080x2400 at 420 dpi. When using screenshots scaled to 900x2000, multiply
  screenshot tap coordinates by about 1.2 before sending them through ADB.
- If the emulator's foreground-location permission prompt does not dismiss
  after a tap, grant the app's declared foreground location permission with
  `adb shell pm grant` and verify the resulting permission state before
  continuing the smoke test.
- VS Code's build/install tasks are in `.vscode/tasks.json`. If Miniforge is
  installed in a non-default location, update the task environment paths.

## Integration constraints and known gaps

- `LiveGeoRepository`, `MainActivity`, `GeoCarAppService`, the app manifest, and
  Gradle files are shared integration points; avoid parallel edits to them.
- Android Auto map rendering has a `CarMapRenderer`/`Presentation`
  implementation with surface lifecycle, stable-area handling, and car
  playback/date-stamp UI. It has not been tested on an Android Auto host; do not
  claim runtime rendering, playback, or location-service behavior works there.
- `OfflineCacheManager` and style composition are exposed through the phone's
  offline-region UI. The UI was opened on the emulator, but region download,
  pause/resume, deletion, and offline rendering were not runtime-tested.
- Phone temporal playback/date-stamp UI and dynamic OGC collection/layer
  management are integrated. Collection discovery succeeded on the emulator;
  applying a discovered layer to the map was not verified end-to-end.
- OGC credentials are encrypted with an AES-GCM key held in Android Keystore
  and can be managed through the phone UI. Credential encryption/use has not
  been exercised on the emulator with a credential. OGC endpoint/layer
  configuration remains in memory and does not survive process restarts.
- A non-exported location foreground service is declared and connected to the
  Android Auto screen lifecycle. Runtime behavior and any background-location
  permission flow still require validation on an Android Auto host/device.
- The integrated home-screen widget has not been validated in a launcher.
- The emulator startup order is significant: call `MapLibre.getInstance(this)`
  before `HttpRequestUtil.setOkHttpClient(...)` in `GeoAutoApplication`, or
  initialization can crash before the activity opens.
- Preserve OGC tile `{z}/{y}/{x}` order and EDR `POINT(lon lat)` order.
- Avoid logging credentials or storing them in plaintext. Keep network
  security scoped; never enable cleartext globally to work around TLS issues.
- Glance 1.1.1 API notes: `GlanceAppWidgetManager` is in
  `androidx.glance.appwidget`; use `components.FilledButton`; `defaultWeight`
  is a `RowScope`/`ColumnScope` member extension, not a top-level import; and
  Glance `Column` has no Compose-style `verticalArrangement` parameter.
- The EDR URL helper must return `HttpUrl.Builder` until path/query parameters
  are added, then call `build()`.
- Read `ARCHITECTURE_AND_NOTES.md` and the relevant sections of
  `ENGINEERING_FINDINGS_AND_REMEDIATION_v2.md` before changing shared state,
  lifecycle, caching, or car rendering.
