# Remaining manual steps

GitHub Pages HTTPS deployment (U-25) and the GitHub release signing pipeline with four published releases (U-26) are complete. This checklist covers remaining external, human-only, and target-hardware gates. Play Console enrollment and store submission items remain deferred; see the optional Play track pack. For verification boundaries, see [implementation status](implementation-status.md).

## 1. Completed infrastructure (`U-25`, `U-26`)

On January 1, 2027, the public site, privacy, terms, legal, `/open/`, App Links record, browser map, and service worker returned HTTP 200. All four GitHub sideload APKs passed [checksum and signature verification](operations/release-signing-runbook.md#verification-block).

## 2. Optional Hardware & DNS Gates (`U-21`–`U-23`, `U-27`, QA-33)

These checks require a host, device, external service, or delivered-email evidence. They are independent of the completed website deployment and Android sideload release pipeline.

### Hosted signed OGC catalog & live authenticated OGC server (`U-27`)

1. Generate an offline Ed25519 keypair outside the repository using [`sign_ogc_catalog.py`](../tools/release/sign_ogc_catalog.py) (never commit `*.pem`, `offline-keys/`).
2. Sign your BOM-free schema-v2 catalog JSON and publish `catalog.json` + `catalog.json.sig` to your HTTPS host.
3. Supply the 64-character hex public key at build time via `GEOSWEEP_CATALOG_PUBKEY_HEX`. Without it, builds safely fall back to [`app/src/main/assets/default_ogc_catalog.json`](../app/src/main/assets/default_ogc_catalog.json).
4. Verify Keystore-backed Bearer/API-key credential headers against a live authenticated OGC/EDR server (for example, a self-hosted `pygeoapi` instance).

### Live Android Auto DHU and real-vehicle protocol (`U-21`)

`GeoAuto_API_35` ships only `/product/priv-app/AndroidAutoStubPrebuilt` (`1.2.542030-stub`), which cannot host a DHU connection. On a physical Android 11–16 phone with full `com.google.android.projection.gearhead` (or Play-enabled emulator):

1. Enable Android Auto Developer Settings -> **Start head unit server**.
2. Forward the DHU port and launch `desktop-head-unit.exe` (`%USERPROFILE%\miniforge3\envs\geoauto-android\Android\Sdk\extras\google\auto\desktop-head-unit.exe`):

   ```powershell
   adb forward tcp:5277 tcp:5277
   & "$env:USERPROFILE\miniforge3\envs\geoauto-android\Android\Sdk\extras\google\auto\desktop-head-unit.exe"
   ```

3. Install the signed v1.1.2 sideload APK from GitHub Releases and verify `hosts_allowlist_sample` host validation, `ParkedPhoneSetupScreen` handoff, sideload playback at simulated speeds 0 and 15 m/s (the park gate applies to the deferred Play flavor), Coolwalk `stableArea` clearance, Day/Night switching, rotary focus, 10× reconnects, and 60-minute thermal soak.

### Physical GNSS, 16 KB API 36 device & field stress tests (`U-22`, `U-23`)

- **16 KB API 36 device/AVD (`U-23`)**: Install the signed v1.1.2 sideload APK from GitHub Releases on a 16 KB page-size API 36 AVD or physical Pixel and confirm cold launch + MapLibre rendering (`PT_LOAD p_align=0x4000` is already statically verified).
- **Physical GNSS, magnetometer, tunnel & VPN handoff (`U-22`)**: Execute [QA_TEST_MATRIX.csv](QA_TEST_MATRIX.csv) (`QA-01`–`QA-28`) on physical Android 11–16 phones (stationarity/driving heading transitions, 3-minute tunnel loss without `(0, 0)` jump, Wi-Fi → 5G → VPN pool eviction, multi-instance launcher widget resizing on Pixel Launcher & One UI, and 10-minute 6h radar VRAM check).

### QA-31 Location and GNSS

Use the [phone guide](guides/gnss-and-location.md) to identify the dashboard build. Record the build, device, Android version, available receiver capabilities and permission tier. Keep exact locations and raw receiver logs out of shared evidence.

For the automated accessibility subset, connect an API 36 test device and run the following from the repository root.

```powershell
.\gradlew.bat :app:connectedSideloadDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.geoauto.app.ui.diagnostics.GnssDashboardAccessibilityTest"
```

Repeat with TalkBack enabled. Check focus order and spoken readings manually at 1.5× and 2×. The automated checks use fixtures. Record spoken feedback separately.

**[!] Blocked on External Asset**. Complete the following on physical hardware, including an Android device without Play services. Use a passenger for moving trials.

1. Deny location, grant approximate access, then grant precise access. Check that map browsing remains available, the provider reflects the delivered fix, and satellite details require precise permission. Disable and restore device location. Confirm stale readings never appear current.
2. Compare open sky and a windshield, then record loss and reacquisition through a tunnel. Check fix age, accuracy, provider changes and heading at rest and in motion. Distinguish the first fix of a session from later recovery.
3. Compare channel totals with unique satellites in Overview. Select a satellite in Skyplot, change orientation, inspect Spectrum and check Lab on hardware with and without raw measurements. Record unavailable fields separately from measured zeros. Use an authorized mock source to check simulated fixes.
4. Inspect both clipboard and JSON output locally. Check default coordinate omission, enable **Include Coordinates Once** for one action, then verify the next action is redacted. Repeat after cancelling a file save. Check NMEA position masking. Leave device-wide aiding data intact unless a reset trial is explicitly authorized.
5. Compare equal-duration sessions with the sheet closed, open, and, where supported, Continuous Phase enabled. Keep brightness, movement and sky view comparable. Record battery use and receiver callbacks. Background the app and close the sheet to check diagnostic listener cleanup independently of active map tracking.

### Browser, response-header, and email checks (`QA-33`)

- [!] Blocked on External Asset — Configure the six missing homepage response headers at the hosting edge, then rerun the [live QA checklist](checklists/live-qa-checklist.md). Preserve the browser app's separate geolocation and provider policies.
- Complete QA-33 from the [QA matrix](QA_TEST_MATRIX.csv) across target browsers. Record permissions, storage persistence, and offline reload results.
- Verify SPF, DKIM, and DMARC against delivered email headers. Delivery evidence is still outstanding.

## 3. Deferred Play Store and business decisions (`U-24`, `U-28`, `U-29`, `U-30`)

Play App Signing enrollment and upload credentials (the Play portion of `U-26`) are deferred. Follow the [release-signing runbook](operations/release-signing-runbook.md) if this track resumes.

1. **Legal/business decisions (`U-29`)**: Choose Organization (LLC + EIN + D-U-N-S) vs Personal Play account (root [`LICENSE`](../LICENSE) is finalized under PolyForm Noncommercial 1.0.0, and `geosweep.app` + `support@geosweep.app` are provisioned), finalize monetization/Trader status, and reserve trademark/social handles.
2. **Demo & ASO captures (`U-24`)**: Capture 4–6 raw phone/widget screenshots (`1080×1920`, 24-bit PNG), 2 generic DHU screenshots (`1280×720`), and a 30–60 s YouTube promo/review video after hardware/DHU checks pass.
3. **Play Console declarations (`U-28`)**: Submit [play-console-declarations-pack.md](play-track/play-console-declarations-pack.md) (`Data Safety`, `ACCESS_FINE_LOCATION`, `FOREGROUND_SERVICE_LOCATION`, IARC, Non-Gov, No-Ads, Trader status) and Android developer identity verification.
4. **Closed Beta & Production Access (`U-30`)**: Run the 14-day / 12-tester rollout in [closed-beta-tracker.md](play-track/closed-beta-tracker.md), log issues in [tester-feedback-log.md](play-track/tester-feedback-log.md), and submit [play-production-access-submission.md](play-track/play-production-access-submission.md).

## 4. Optional repository mirror cleanup (`U-31`)

- Purge compiled `app/build/`, `*.dex`, `*.class`, and `*.flat` artifacts from any synced Google Drive folders and quarantine conceptual v1.1 diagrams (`geosweep-protocol-compatibility-matrix`, `geosweep-georecipe-card`, `geosweep-edr-corridor-4d`) outside active release materials.

## v1.1.2 Device and Head-Unit Evidence

[!] Blocked on External Asset — Registration confirmation and real host tests need the owner's account and hardware. Record actual versions and outcomes before claiming compatibility. The emulator stub cannot verify projection.

| Environment | Setup | Required checks | Result |
| --- | --- | --- | --- |
| Android Auto DHU | Full projection host, USB, record phone OS and host versions | Speed 0 and 15, day/night, split screen, navigation coexistence, outage recovery | Pending |
| Vehicle head unit | Record model, firmware, phone OS and Android Auto version | Wired and wireless reconnects, six-hour playback, heading, cooldown and thermal behavior | Pending |
| Phone without Play Services | Record OS, build and receiver | Coarse and precise location, GNSS status, imported PMTiles in airplane mode | Pending |

For a sideload test open Android Auto settings on the phone, tap **Version** 10 times, then enable **Unknown sources** in Developer Settings. Use `adb shell dumpsys package app.geosweep` to record the installed build and `adb shell dumpsys package com.google.android.projection.gearhead` for the host version. Run `tools/android/verify_hardware_and_dhu.ps1` and complete QA-17 through QA-21 and QA-29 through QA-32. A pass requires each expected outcome on the recorded configuration. Record any untested connection separately. Record the installed package, version, certificate digest, Android version, and host version with each result. The published release status does not substitute for these device checks.
