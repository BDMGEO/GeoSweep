# Windows Development Setup (VS Code + Conda)

The app uses Android Gradle Plugin 8.7.2, Kotlin 2.0.21, Gradle wrapper 8.9,
JDK 17, and Android SDK Platform 35. Miniforge/Conda keeps the JDK and Android
SDK isolated from system-wide installs; Android Studio is not required.

On this workstation, `geoauto-android` already contains OpenJDK 17 and the
Android command-line tools, Platform 35, Build-Tools 35.0.0, and Platform-Tools.
The SDK license was accepted for this local setup.

## 1. Create/activate the Conda environment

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
by this project with the bundled Android CLI:

```powershell
$android = "$env:ANDROID_HOME\cmdline-tools\latest\bin\android.exe"
& $android --no-metrics --sdk="$env:ANDROID_HOME" sdk install `
  platform-tools `
  platforms/android-35 `
  build-tools/35.0.0
```

Review and accept any Android SDK license prompts yourself. For emulator
testing, also install `emulator` and
`system-images/android-35/google_apis_playstore/x86_64`, list available
profiles with `android emulator create --list-profiles`, and create a Pixel AVD
with `android emulator create <profile>`.

## 3. Open and build in VS Code

Open this project folder in VS Code and accept the recommended Java, Gradle,
and Kotlin extensions. The included tasks provide:

- **Android: Build debug APK** (`Ctrl+Shift+B`)
- **Android: Install debug APK** (builds, then installs on a connected device)

The VS Code tasks use the default Miniforge location above. If Miniforge was
installed elsewhere, update the paths in `.vscode/tasks.json`. To build from an
activated Conda terminal:

```powershell
.\gradlew.bat :app:assembleDebug
```

The first build downloads Gradle and Maven dependencies. The APK is written to
`app\build\outputs\apk\debug\app-debug.apk`.

## 4. Run on a phone or emulator

- For a phone, enable **Developer options** and **USB debugging**, connect it,
  and approve the debugging prompt.
- Start an API 35 AVD if using an emulator.
- Confirm the device with `adb devices`, then run **Android: Install debug APK**
  from the VS Code task picker. Or install manually:

```powershell
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

Allow location access when requested. The map style, tiles, and EDR requests
need internet access.

## Android Auto note

Desktop Head Unit (DHU) setup is optional and separate from the phone build.
The Android Auto map surface is still a known implementation gap; see
`ARCHITECTURE_AND_NOTES.md` and `ENGINEERING_FINDINGS_AND_REMEDIATION_v2.md`.
