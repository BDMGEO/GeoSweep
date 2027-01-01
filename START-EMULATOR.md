# Start GeoSweep on the Android emulator

These steps use the configured API 35 `GeoAuto_API_35` virtual device on
Windows. Android Studio is not required.

## Quick start (VS Code tasks)

From **Terminal -> Run Task...** in VS Code (defined in [`.vscode/tasks.json`](.vscode/tasks.json)):

All three Android tasks run a full clean Gradle build (`:app:clean` with `--no-build-cache`) so the emulator receives the latest changes:

- **Android: Start all** ([`tools/android/start_android_emulator.ps1`](tools/android/start_android_emulator.ps1)) —
  runs `:app:clean :app:assembleSideloadDebug --no-build-cache`, starts
  `GeoAuto_API_35` if no device is connected (or reuses an active device),
  installs `app-sideload-debug.apk`, and launches GeoSweep.
- **Android Auto: Start all** ([`tools/android/start_android_auto.ps1`](tools/android/start_android_auto.ps1)) —
  sets up `GeoAuto_Play_API_35` (Google Play API 35 image) if missing, runs
  `:app:clean :app:assembleSideloadDebug --no-build-cache`, starts the emulator
  (or reuses a connected device), installs `app-sideload-debug.apk`, forwards
  `tcp:5277`, and launches Desktop Head Unit (DHU). Requires a Play-enabled
  emulator or physical phone with the full Android Auto app and **Start head
  unit server** enabled in Android Auto Developer settings.
- **Android: Build debug APK** (`Ctrl+Shift+B`) — build-only full clean check
  (`:app:clean :app:assembleDebug --no-build-cache` for both `play` and
  `sideload` flavors).

## 1. Build the debug APK

Run `.\gradlew.bat :app:assembleSideloadDebug` (or `:app:assemblePlayDebug`
for the Google Play flavor with Park-only Android Auto radar gating enabled)
and wait for it to finish. The APK will be at
`app\build\outputs\apk\sideload\debug\app-sideload-debug.apk`
(or `app\build\outputs\apk\play\debug\app-play-debug.apk`).

## 2. Start the emulator

Open an interactive PowerShell terminal on your desktop in the project folder
and run:

```powershell
$sdk = "$env:USERPROFILE\miniforge3\envs\geoauto-android\Android\Sdk"
& "$sdk\emulator\emulator.exe" -avd GeoAuto_API_35 -no-snapshot -no-audio -gpu swiftshader_indirect
```

> [!NOTE]
> `-gpu swiftshader_indirect` avoids a black MapLibre map surface caused by
> `glClientWaitSync failed` on the default Intel host GLES translator.
> `-no-snapshot -no-audio` prevents snapshot-callback and audio-init exits on
> Windows.

Leave this terminal open while using the emulator. Wait for the Android home
screen to appear.

## 3. Install and open GeoSweep

Open a second PowerShell terminal in the project folder:

```powershell
$adb = "$env:USERPROFILE\miniforge3\envs\geoauto-android\Android\Sdk\platform-tools\adb.exe"
& $adb devices -l
```

Use the emulator serial shown in the output below, commonly `emulator-5554`,
in the following commands:

```powershell
$serial = "emulator-5554"
& $adb -s $serial wait-for-device
do {
    Start-Sleep -Seconds 2
    $boot = ("$(& $adb -s $serial shell getprop sys.boot_completed)").Trim()
} while ($boot -ne "1")

& $adb -s $serial install -r "app\build\outputs\apk\sideload\debug\app-sideload-debug.apk"
& $adb -s $serial shell am start -n app.geosweep.debug/com.geoauto.app.ui.MainActivity
```

Grant the requested permissions in the emulator. To stop it, close the
emulator window.

## Troubleshooting

- **Black map (basemap, rings, and radar missing):** Relaunch the emulator with
  `-gpu swiftshader_indirect`. On Windows, the default `Intel(R) Graphics`
  OpenGL ES translator can fail with `glClientWaitSync failed` in `logcat`,
  leaving the MapLibre GL surface black even when tiles download normally.
- **Emulator exits or stalls on snapshot load:** Keep `-no-snapshot -no-audio`
  in the launch command. If it fails with lock-file access-denied errors, use
  the `-read-only` + `ANDROID_USER_HOME` recovery steps in
  [AGENTS.md](AGENTS.md).
- **No internet / DNS behind VPN:** Toggle Wi-Fi with
  `& $adb -s $serial shell "svc wifi disable; svc wifi enable"`, or add
  `-dns-server 8.8.8.8,1.1.1.1` to the `emulator.exe` command.
- **Stale or archive radar view:** Use the timeline controls to return to the
  latest radar frame if an older archive frame is selected. Make sure your Windows clock is set to the current
  date so live timestamps match current feeds.

## Share test results

When reporting a runtime check, include the feature tested, exact steps and
permissions, emulator serial and Android/API version, network state, and
expected versus observed behavior. Attach a screenshot or a short,
redacted `logcat` excerpt if useful. Never include credentials, tokens, or
unredacted logs.
