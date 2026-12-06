# Start GeoSweep on the Android emulator

These steps use the configured API 35 `GeoAuto_API_35` virtual device on
Windows. Android Studio is not required.

## 1. Build the debug APK

In VS Code, run **Android: Build debug APK** (`Ctrl+Shift+B`) and wait for it
to finish. The APK will be at
`app\build\outputs\apk\debug\app-debug.apk`.

## 2. Start the emulator

Open a PowerShell terminal in the project folder and run:

```powershell
$sdk = "$env:USERPROFILE\miniforge3\envs\geoauto-android\Android\Sdk"
& "$sdk\emulator\emulator.exe" -avd GeoAuto_API_35
```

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
    $boot = (& $adb -s $serial shell getprop sys.boot_completed).Trim()
} while ($boot -ne "1")

& $adb -s $serial install -r "app\build\outputs\apk\debug\app-debug.apk"
& $adb -s $serial shell am start -n com.geoauto.app/.ui.MainActivity
```

Grant the requested permissions in the emulator. To stop it, close the
emulator window.

## Share test results

When reporting a runtime check, include the feature tested, exact steps and
permissions, emulator serial and Android/API version, network state, and
expected versus observed behavior. Attach a screenshot or a short,
redacted `logcat` excerpt if useful. Never include credentials, tokens, or
unredacted logs.
