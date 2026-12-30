# Android Auto Developer Mode and Unknown Sources Guide

Android Auto hides sideloaded builds by default, including local debug APKs and direct GitHub Releases APKs (`app.geosweep` `sideload` flavor). Follow these steps on an Android phone with the full **Android Auto** app installed to make GeoSweep visible in the car launcher or Desktop Head Unit (DHU).

> **Note:** This guide applies to physical Android phones (and Play-enabled environments) with the full `com.google.android.projection.gearhead` app. Stub-only images cannot host Android Auto or DHU sessions.

## Prerequisites

- **GeoSweep installed and launched once:** Open GeoSweep on the phone at least once after installation and grant location permission if you want live GPS and range rings on the car display.
- **Unrestricted battery usage:** In Android **Settings > Apps > GeoSweep > Battery**, choose **Unrestricted** or **Optimized** (not **Restricted** / Deep Sleep). Restricted apps may not respond when Android Auto queries `CarAppService`.
- **Android Auto updated:** Keep Android Auto up to date on the phone. GeoSweep declares `androidx.car.app.minCarApiLevel` = `7` for the `WEATHER` category and `MapWithContentTemplate`.

## 1. Enable Android Auto Developer Mode

Menu labels vary slightly between Android versions and phone manufacturers.

1. Open Android **Settings**.
2. Go to **Connected devices > Connection preferences > Android Auto** (or search Settings for **Android Auto**).
3. Scroll to the bottom and tap **Version** (showing the version and permission info) **10 times** rapidly.
4. Confirm the prompt asking **Allow development settings?** by tapping **OK**.

## 2. Enable Unknown Sources

1. In the same **Android Auto** settings screen, tap the **three-dot menu (`⋮`)** in the top-right corner.
2. Select **Developer settings**.
3. Check **Unknown sources**.
4. *(If GeoSweep was already installed before changing this setting)* Go to Android **Settings > Apps > Android Auto** and tap **Force stop**, then reconnect to the car or restart the DHU.

## 3. Check Customize Launcher

1. Return to the main **Android Auto** settings screen.
2. Tap **Customize launcher**.
3. Confirm **GeoSweep** appears in the list and its checkbox is **enabled**.
4. Reconnect to your head unit or DHU.

## 4. Install With Play Store Attribution (ADB Testing Only)

Some newer Android Auto versions run stricter installer checks on `WEATHER` and `POI` apps. If GeoSweep still does not appear after enabling **Unknown sources**, reinstall the APK with `com.android.vending` as the installer tag during local testing:

```powershell
adb install -i "com.android.vending" -r app\build\outputs\apk\sideload\debug\app-sideload-debug.apk
```

After reinstalling, open GeoSweep once on the phone, **Force stop** Android Auto, and reconnect.

## 5. Testing With the Desktop Head Unit (DHU)

To test on a computer without a vehicle:

1. In phone **Android Auto > Developer settings**, tap the **three-dot menu (`⋮`) > Start head unit server**.
2. Forward the DHU port and launch `desktop-head-unit.exe` from the Android SDK:

```powershell
adb forward tcp:5277 tcp:5277
& "$env:ANDROID_SDK_ROOT\extras\google\auto\desktop-head-unit.exe"
```

*(On Windows with the project's Miniforge toolchain, `$env:ANDROID_SDK_ROOT` is typically `$env:USERPROFILE\miniforge3\envs\geoauto-android\Android\Sdk`.)*

See [Remaining manual steps](../manual-steps.md#3-live-android-auto-dhu-and-real-vehicle-protocol-u-21) for the full DHU verification checklist.

## Troubleshooting

| Symptom | Likely Cause | Action |
| --- | --- | --- |
| GeoSweep is missing even with **Unknown sources** enabled | Android Auto silently reset or ignored the developer toggle after an update or reconnect | Unplug the phone, toggle **Unknown sources** off and back on, **Force stop** Android Auto, and reconnect |
| GeoSweep is missing on an older phone or head unit | Host reports Car API level below `7` | Update Android Auto on the phone; GeoSweep requires `minCarApiLevel = 7` for `WEATHER` and `MapWithContentTemplate` |
| GeoSweep connects on a debug build but is rejected on a release build | Release builds enforce `androidx.car.app.R.array.hosts_allowlist_sample` in [CarHostValidators.kt](../../app/src/main/java/com/geoauto/app/car/CarHostValidators.kt) | Verify the host package signature is trusted by the release allowlist, or use a debug build only for unverified local DHU hosts |
| GeoSweep disappears after phone reboot or inactivity | OEM battery optimization put the app into Deep Sleep | Set **Battery** to **Unrestricted**, open GeoSweep once, and reconnect |
| `adb logcat` shows package or host errors | Manifest, installer, or host validation failure | Run the diagnostic command below immediately after connecting |

## Capture Diagnostic Logs

Connect the phone via USB/ADB, launch Android Auto or the DHU, and run:

```powershell
adb logcat -d | Select-String -Pattern "CarApp|gearhead|GeoCar|geosweep|PACKAGE_FAILED"
```

Look for lines mentioning `app.geosweep`, `GeoCarAppService`, `PACKAGE_FAILED`, `minCarApiLevel`, or `HostValidator`. Share only the relevant redacted lines when filing an issue or asking for debugging help.

## Related Documentation

- [Android developer verification and sideloading guide](android-developer-verification-sideloading.md)
- [Remaining manual steps (DHU protocol)](../manual-steps.md#3-live-android-auto-dhu-and-real-vehicle-protocol-u-21)
- [Implementation status](../implementation-status.md)
