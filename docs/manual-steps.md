# Remaining manual steps

This checklist covers the remaining **external, human-only, and target-hardware gates** (`U-21`–`U-31`) that cannot be completed autonomously in a local emulator or repository session. For full implementation and verification boundaries, see [implementation status](implementation-status.md).

## 1. Release upload keystore, Play App Signing & GitHub CI/CD secrets (`U-26`)

1. Generate the dedicated Play upload keystore (`geosweep-upload.jks`) offline following [release-signing-runbook.md](operations/release-signing-runbook.md) and store an encrypted backup in two independent vaults.
2. Confirm [`.github/workflows/android-ci.yml`](../.github/workflows/android-ci.yml) passes on GitHub after pushing.
3. In GitHub repository settings, the `production-release` environment (required reviewer: `BDMGEO`) and active rulesets (**Protect main** `30951114` and **Protect release tags** `30951115`; see [release-signing-runbook.md](operations/release-signing-runbook.md)) are configured. Ensure the four secrets used by [`.github/workflows/release.yml`](../.github/workflows/release.yml) are set:
   - `GEOSWEEP_RELEASE_KEYSTORE_BASE64`
   - `GEOSWEEP_KEYSTORE_PASSWORD` (or `GEOSWEEP_STORE_PASSWORD`)
   - `GEOSWEEP_KEY_ALIAS`
   - `GEOSWEEP_KEY_PASSWORD`
4. Run a manual `workflow_dispatch` dry-run of `release.yml`, verify the signed `.aab` (`jarsigner -verify -verbose -certs`), and enroll in Google Play App Signing.

## 2. Hosted signed OGC catalog & live authenticated OGC server (`U-27`)

1. Generate an offline Ed25519 keypair outside the repository using [`sign_ogc_catalog.py`](../tools/release/sign_ogc_catalog.py) (never commit `*.pem`, `offline-keys/`).
2. Sign your BOM-free schema-v2 catalog JSON and publish `catalog.json` + `catalog.json.sig` to your HTTPS host.
3. Supply the 64-character hex public key at build time via `GEOSWEEP_CATALOG_PUBKEY_HEX`. Without it, builds safely fall back to [`app/src/main/assets/default_ogc_catalog.json`](../app/src/main/assets/default_ogc_catalog.json).
4. Verify Keystore-backed Bearer/API-key credential headers against a live authenticated OGC/EDR server (for example, a self-hosted `pygeoapi` instance).

## 3. Live Android Auto DHU and real-vehicle protocol (`U-21`)

`GeoAuto_API_35` ships only `/product/priv-app/AndroidAutoStubPrebuilt` (`1.2.542030-stub`), which cannot host a DHU connection. On a physical Android 11–16 phone with full `com.google.android.projection.gearhead` (or Play-enabled emulator):

1. Enable Android Auto Developer Settings -> **Start head unit server**.
2. Forward the DHU port and launch `desktop-head-unit.exe` (`%USERPROFILE%\miniforge3\envs\geoauto-android\Android\Sdk\extras\google\auto\desktop-head-unit.exe`):

   ```powershell
   adb forward tcp:5277 tcp:5277
   & "$env:USERPROFILE\miniforge3\envs\geoauto-android\Android\Sdk\extras\google\auto\desktop-head-unit.exe"
   ```

3. Install the signed release `.aab` via `bundletool` and verify `hosts_allowlist_sample` host validation, `ParkedPhoneSetupScreen` handoff, Park-only `CarPlaybackPolicy` speed gating (`> 0.5 m/s` -> static), Coolwalk `stableArea` clearance, Day/Night switching, rotary focus, 10× reconnects, and 60-minute thermal soak.

## 4. Physical GNSS, 16 KB API 36 device & field stress tests (`U-22`, `U-23`)

- **16 KB API 36 device/AVD (`U-23`)**: Install signed `app-release.aab` via `bundletool` on a 16 KB page-size API 36 AVD or physical Pixel and confirm cold launch + MapLibre rendering (`PT_LOAD p_align=0x4000` is already statically verified).
- **Physical GNSS, magnetometer, tunnel & VPN handoff (`U-22`)**: Execute [QA_TEST_MATRIX.csv](QA_TEST_MATRIX.csv) (`QA-01`–`QA-28`) on physical Android 11–16 phones (stationarity/driving heading transitions, 3-minute tunnel loss without `(0, 0)` jump, Wi-Fi → 5G → VPN pool eviction, multi-instance launcher widget resizing on Pixel Launcher & One UI, and 10-minute 6h radar VRAM check).

## 5. Live `geosweep.app` HTTPS deployment, email & analytics (`U-25`)

1. Enable **Settings → Pages → GitHub Actions** for [`site/`](../site/) with [`site/CNAME`](../site/CNAME) (`geosweep.app`) and **Enforce HTTPS**.
2. Confirm HTTP 200 on `https://geosweep.app/privacy.html`, `https://geosweep.app/terms.html`, `https://geosweep.app/legal.html`, `https://geosweep.app/open/`, and `https://geosweep.app/.well-known/assetlinks.json` (which already contains committed SHA-256 fingerprints; update only if rotating or enrolling Play App Signing keys).
3. Verify `support@geosweep.app` delivery (SPF/DKIM/DMARC); the cookie-free Cloudflare Web Analytics beacon is already wired across all content pages under `site/`.

## 6. Store screenshots, promo video, legal decisions & Play Console (`U-24`, `U-28`, `U-29`, `U-30`)

1. **Legal/business decisions (`U-29`)**: Choose Organization (LLC + EIN + D-U-N-S) vs Personal Play account (root [`LICENSE`](../LICENSE) is finalized under PolyForm Noncommercial 1.0.0, and `geosweep.app` + `support@geosweep.app` are provisioned), finalize monetization/Trader status, and reserve trademark/social handles.
2. **Demo & ASO captures (`U-24`)**: Capture 4–6 raw phone/widget screenshots (`1080×1920`, 24-bit PNG), 2 generic DHU screenshots (`1280×720`), and a 30–60 s YouTube promo/review video after hardware/DHU checks pass.
3. **Play Console declarations (`U-28`)**: Submit [play-console-declarations-pack.md](play-track/play-console-declarations-pack.md) (`Data Safety`, `ACCESS_FINE_LOCATION`, `FOREGROUND_SERVICE_LOCATION`, IARC, Non-Gov, No-Ads, Trader status) and Android developer identity verification.
4. **Closed Beta & Production Access (`U-30`)**: Run the 14-day / 12-tester rollout in [closed-beta-tracker.md](play-track/closed-beta-tracker.md), log issues in [tester-feedback-log.md](play-track/tester-feedback-log.md), and submit [play-production-access-submission.md](play-track/play-production-access-submission.md).

## 7. Google Drive mirror cleanup (`U-31`)

- Purge compiled `app/build/`, `*.dex`, `*.class`, and `*.flat` artifacts from any synced Google Drive folders and quarantine conceptual v1.1 diagrams (`geosweep-protocol-compatibility-matrix`, `geosweep-georecipe-card`, `geosweep-edr-corridor-4d`) outside active v1.0 launch kits.

## v1.1.0 Device and Head-Unit Evidence

[!] Blocked on External Asset — Registration, signing, and real host tests need the owner's account and hardware. Record actual versions and outcomes before claiming compatibility. The emulator stub cannot verify projection.

| Environment | Setup | Required checks | Result |
| --- | --- | --- | --- |
| Android Auto DHU | Full projection host, USB, record phone OS and host versions | Speed 0 and 15, day/night, split screen, navigation coexistence, outage recovery | Pending |
| Vehicle head unit | Record model, firmware, phone OS and Android Auto version | Wired and wireless reconnects, six-hour playback, heading, cooldown and thermal behavior | Pending |
| Phone without Play Services | Record OS, build and receiver | Coarse and precise location, GNSS status, imported PMTiles in airplane mode | Pending |

For a sideload test open Android Auto settings on the phone, tap **Version** 10 times, then enable **Unknown sources** in Developer Settings. Use `adb shell dumpsys package app.geosweep` to record the installed build and `adb shell dumpsys package com.google.android.projection.gearhead` for the host version. Run `tools/android/verify_hardware_and_dhu.ps1` and complete QA-17 through QA-21 and QA-29 through QA-32. A pass requires each expected outcome on the recorded configuration. Record any untested connection separately. Confirm package and signing certificate registration in Android Developer Console before changing the release status.
