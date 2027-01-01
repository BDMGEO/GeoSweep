# Development setup (Windows, VS Code, and Conda)

The app uses Android Gradle Plugin 9.5.3, Kotlin 2.4.21, Gradle wrapper 9.9.4,
JDK 17, and Android SDK Platform 37.2 (`compileSdk = 37.2`, `targetSdk = 36`,
`minSdk = 26`, `applicationId = "app.geosweep"`, `debug` suffix `.debug`).
Miniforge/Conda keeps the JDK and Android SDK isolated from system-wide installs;
Android Studio is not required.

On the configured workstation, `geoauto-android` contains OpenJDK 17 and the
Android command-line tools, Platform 35/36/37.2, Build-Tools 34.0.0/35.0.0/36.0.0, and Platform-Tools.
SDK package availability and accepted licenses may differ on a new machine.

The Conda environment definition is in
[`environment.yml`](../environment.yml). VS Code build/install tasks are in
[`.vscode/tasks.json`](../.vscode/tasks.json).

## 1. Create or activate the Conda environment

Miniforge is installed at `%USERPROFILE%\miniforge3`. In a VS Code PowerShell
terminal, initialize Conda and create the environment once:

```powershell
$conda = "$env:USERPROFILE\miniforge3\Scripts\conda.exe"
(& $conda shell.powershell hook) | Out-String | Invoke-Expression
conda env create -f environment.yml
conda activate geoauto-android

$env:ANDROID_HOME = "$env:CONDA_PREFIX\Android\Sdk"
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:Path = "$env:ANDROID_HOME\cmdline-tools\latest\bin;$env:ANDROID_HOME\platform-tools;$env:ANDROID_HOME\emulator;$env:Path"
java -version
```

If the environment already exists, skip `conda create`. The Conda OpenJDK
package sets `JAVA_HOME` on activation.

## 2. Install Android SDK packages

The Android command-line tools belong under
`%CONDA_PREFIX%\Android\Sdk\cmdline-tools\latest`. Install the packages used
by this project with the Android SDK Manager:

```powershell
$sdkmanager = "$env:ANDROID_HOME\cmdline-tools\latest\bin\sdkmanager.bat"
& $sdkmanager --sdk_root="$env:ANDROID_HOME" `
  "platform-tools" `
  "platforms;android-37.2" `
  "platforms;android-36" `
  "build-tools;36.0.0" `
  "platforms;android-35" `
  "build-tools;35.0.0"
& $sdkmanager --sdk_root="$env:ANDROID_HOME" --licenses
```

For emulator testing, also install `emulator` and the desired API 35 system
image with `sdkmanager`; create an AVD with Android Studio's Device Manager or
the SDK's `avdmanager`.

## 3. Open and build in VS Code

Open this project folder in VS Code and accept the recommended Java, Gradle,
and Kotlin extensions. The included tasks provide:

- **Android: Build debug APK** (`Ctrl+Shift+B`) — runs `:app:clean :app:assembleDebug --no-build-cache`
- **Android: Start all** — runs a full clean sideload build, starts `GeoAuto_API_35` if needed, installs `app-sideload-debug.apk`, and launches GeoSweep
- **Android Auto: Start all** — sets up `GeoAuto_Play_API_35`, runs a full clean sideload build, installs `app-sideload-debug.apk`, forwards `tcp:5277`, and launches DHU

The VS Code tasks use the default Miniforge location above. If Miniforge was
installed elsewhere, update the paths in `.vscode/tasks.json`. To build from an
activated Conda terminal (`distribution` flavors: `play` with `ENFORCE_CAR_PARK_GATE = true`,
`sideload` with `ENFORCE_CAR_PARK_GATE = false`):

```powershell
.\gradlew.bat :app:assemblePlayDebug :app:assembleSideloadDebug
```

To run the dual-flavor unit-test, Play release lint, and debug APK checks:

```powershell
.\gradlew.bat :app:testPlayDebugUnitTest :app:testSideloadDebugUnitTest :app:lintVitalPlayRelease :app:assemblePlayDebug :app:assembleSideloadDebug --console=plain
python tools/checks/verify_16kb_elf_alignment.py app/build/outputs/apk/play/debug/app-play-debug.apk
.\gradlew.bat :app:connectedPlayDebugAndroidTest --console=plain
python tools/checks/validate_site.py
python3 tools/run_checks.py
```

The first build downloads Gradle and Maven dependencies. Flavor debug APKs are written under
`app\build\outputs\apk\play\debug\` and `app\build\outputs\apk\sideload\debug\`.

## 4. Run on a phone or emulator

- For a phone, enable **Developer options** and **USB debugging**, connect it,
  and approve the debugging prompt.
- Start an API 35 AVD if using an emulator, or let **Android: Start all** start `GeoAuto_API_35` for you (see [START-EMULATOR.md](../START-EMULATOR.md)).
- To preview the static website locally, see [Run the website locally](components/github-pages-website.md#run-the-website-locally).
- Confirm the device with `adb devices`, then run **Android: Start all**
  from the VS Code task picker. Or install manually:

```powershell
adb install -r app\build\outputs\apk\play\debug\app-play-debug.apk
```

Allow location access when requested. The map style, tiles, and EDR requests
need internet access.

## Android Auto note

Desktop Head Unit (DHU) setup is optional and separate from the phone build.
`extras;google;auto` (v2.0.0) installs `desktop-head-unit.exe` under
`%CONDA_PREFIX%\Android\Sdk\extras\google\auto\`. Connecting to DHU requires a
Play-enabled emulator or physical phone with the full Android Auto companion app
(`com.google.android.projection.gearhead`); `GeoAuto_API_35` ships only
`AndroidAutoStubPrebuilt` (`1.2.542030-stub`). Do not treat a successful phone
build or emulator launch as car-host verification; see
[`implementation status`](implementation-status.md) for all outstanding
runtime checks.

## Release signing and secrets

Release builds in [`app/build.gradle.kts`](../app/build.gradle.kts) read signing
settings from `keystore.properties` at the repository root (gitignored) or from
environment variables when all four values are present:

- `storeFile` / `GEOSWEEP_STORE_FILE`
- `storePassword` / `GEOSWEEP_STORE_PASSWORD`
- `keyAlias` / `GEOSWEEP_KEY_ALIAS`
- `keyPassword` / `GEOSWEEP_KEY_PASSWORD`

An optional 64-character hex Ed25519 catalog verification key can be supplied via
Gradle property or environment variable `GEOSWEEP_CATALOG_PUBKEY_HEX` (defaults
to empty, which falls back to the bundled catalog asset).

The GitHub Actions release workflow
[`.github/workflows/release.yml`](../.github/workflows/release.yml) uses the
`production-release` environment and expects four repository/environment secrets:

- `GEOSWEEP_RELEASE_KEYSTORE_BASE64` — Base64-encoded release `.jks`/PKCS12 keystore
- `GEOSWEEP_KEYSTORE_PASSWORD` (or `GEOSWEEP_STORE_PASSWORD`) — keystore password
- `GEOSWEEP_KEY_ALIAS` — signing key alias
- `GEOSWEEP_KEY_PASSWORD` — key password

See [release signing runbook](operations/release-signing-runbook.md) for upload-key escrow, v2/v3 signing, and Play App Signing reset steps. Never commit `*.jks`, `*.keystore`, `*.pem`, `offline-keys/`, or `keystore.properties`.

## Automation and Coverage

PR checks cover browser screenshots and accessibility, Android HUD rendering, and API contracts. Inspect the artifacts for the exact commit under review. The browser tests use controlled responses, so live provider checks remain part of [manual QA](manual-steps.md).

The development requirements pin the upstream Pillow fix for CVE-2026-137940 by commit and SHA-256. Building it from source requires JPEG and zlib headers on Linux (`libjpeg-dev` and `zlib1g-dev` on Ubuntu). Windows builds need Microsoft C++ Build Tools and the native libraries. Pillow is used by the artwork tools and is absent from the Android APK.

See the [CI/CD guide](../site/docs/ci-cd.html) for workflow triggers, release checks, and artifacts. The [testing and coverage guide](../site/docs/coverage-and-testing.html) covers the combined report and badge. Run both debug test variants and `:core:test` before `:jacocoMergedReport` (which merges `:core:jacocoTestReport`, `:app:jacocoPlayDebugReport`, and `:app:jacocoSideloadDebugReport` with Robolectric `isIncludeNoLocationClasses = true`). The CI line coverage threshold is the greater of 80% and the previous badge percentage minus one percentage point. Hardware checks remain separate in the [manual checklist](manual-steps.md).

## Browser app (site/app/)

The v1.1.2 browser app is static and needs no Android toolchain. Serve site/ with the steps in [GitHub Pages website](components/github-pages-website.md#run-the-website-locally) and open /app/. Geolocation and Web Crypto require a secure context (https:// or http://localhost). Browser module tests live in `tools/tests/webapp/*.test.mjs` and run with `node --test tools/tests/webapp/*.test.mjs`. The site validation and contrast checks are `python tools/checks/validate_site.py` and `python tools/checks/check_contrast.py`. Browser runtime verification is tracked in QA-33 and remains pending. See the [browser app reference](components/browser-app.md).