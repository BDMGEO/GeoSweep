# GeoSweep 14-Day Closed Beta Tracker

> **Status: Optional / Deferred (Play Track Not Active).** Public GeoSweep v1.0 distribution is sideload-only via signed GitHub Releases; keep this tracker as reference for any future `play` flavor beta.

Tracker for the Google Play **Closed testing** track (`app.geosweep`, drafted at `1.0.0` baseline; current code in `app/build.gradle.kts` is `1.1.1`, `targetSdk = 36`, `minSdk = 26`). Personal Google Play developer accounts created after November 13, 2023 require **at least 12 opted-in testers continuously for 14 consecutive days** before applying for Production Access.

**Status:** `[PENDING_BETA_EXECUTION]` — Do not start Day 0 until all P0 release gates in [`launch-and-release-readiness.md`](launch-and-release-readiness.md) and [`QA_TEST_MATRIX.csv`](../QA_TEST_MATRIX.csv) (`bundlePlayRelease` R8 `.aab`, 16 KB alignment, `127.0.0.1` offline download, reliable default EDR, and Android Auto DHU verification) pass.

---

## 1. Track Metadata & Recruitment Targets

| Field | Value / Target |
| :--- | :--- |
| **Package ID / Version** | `app.geosweep` / `1.0.0-beta1` (`versionCode = 10000` baseline) |
| **Target SDK / Min SDK** | `compileSdk = 37.2`, `targetSdk = 36`, `minSdk = 26` |
| **Play Track Name** | `Closed Beta v1` |
| **Closed Test Opt-In URL** | `[PENDING_BETA_EXECUTION]` |
| **Tester Feedback Form / Log** | `support@geosweep.app` / [`tester-feedback-log.md`](tester-feedback-log.md) / `[PENDING_BETA_EXECUTION]` |
| **Privacy Policy URL** | `https://geosweep.app/privacy.html` |
| **Recruitment Target (with attrition buffer)** | **16–20 testers** (target cohort: 6–8 Android Auto drivers, 6 weather/GIS users, 6 general Android 10–16 phone/widget users) |
| **Day 0 Opt-In Gate** | `>= 15` opted-in installs confirmed in Play Console before Day 1 starts |
| **Play Vitals Exit Gate** | Crash-free sessions `>= 99.5%`, ANR rate `< 0.47%`, `>= 12` opted-in testers all 14 days, `>= 1` feedback-driven beta update shipped |

---

## 2. Day 0–14 Execution Schedule

| Window | Target Opt-In | Actual Opt-In | Active Build | Mission Focus | Play Vitals Crash-Free % | ANR % | Notes / Blockers |
| :--- | :---: | :---: | :--- | :--- | :---: | :---: | :--- |
| **Day 0** | `>= 15` | `[PENDING_BETA_EXECUTION]` | `1.0.0-beta1` | Verify Play opt-in gate, Safety Notice, & denied-GPS fallback (`QA-01`–`QA-03`) | `[PENDING_BETA_EXECUTION]` | `[PENDING_BETA_EXECUTION]` | `[PENDING_BETA_EXECUTION]` |
| **Days 1–2** | `>= 14` | `[PENDING_BETA_EXECUTION]` | `1.0.0-beta1` | **Mission 1:** Phone radar playback, range rings, & EDR Identify (`QA-04`–`QA-11`) | `[PENDING_BETA_EXECUTION]` | `[PENDING_BETA_EXECUTION]` | `[PENDING_BETA_EXECUTION]` |
| **Days 3–4** | `>= 14` | `[PENDING_BETA_EXECUTION]` | `1.0.0-beta1` | **Mission 2:** Glance widget resizing (`2×2`–`5×4`), multi-widget isolation, & deep-link (`QA-22`–`QA-24`) | `[PENDING_BETA_EXECUTION]` | `[PENDING_BETA_EXECUTION]` | `[PENDING_BETA_EXECUTION]` |
| **Days 5–6** | `>= 13` | `[PENDING_BETA_EXECUTION]` | `1.0.0-beta1` | **Mission 3:** Offline region download, Airplane Mode cutover, & Wi-Fi/5G/VPN diagnostics (`QA-12`–`QA-16`) | `[PENDING_BETA_EXECUTION]` | `[PENDING_BETA_EXECUTION]` | `[PENDING_BETA_EXECUTION]` |
| **Days 7–8** | `>= 13` | `[PENDING_BETA_EXECUTION]` | `1.0.1-beta2` | **Mission 4:** Ship mid-test fix build (`v1.0.1-beta2`) + Android Auto Cohort A passive coexistence (`QA-17`–`QA-19`) | `[PENDING_BETA_EXECUTION]` | `[PENDING_BETA_EXECUTION]` | `[PENDING_BETA_EXECUTION]` |
| **Days 9–10** | `>= 12` | `[PENDING_BETA_EXECUTION]` | `1.0.1-beta2` | **Mission 5:** Real-vehicle Android Auto Day/Night, Coolwalk `stableArea`, & reconnect soak (`QA-20`–`QA-21`) | `[PENDING_BETA_EXECUTION]` | `[PENDING_BETA_EXECUTION]` | `[PENDING_BETA_EXECUTION]` |
| **Days 11–12** | `>= 12` | `[PENDING_BETA_EXECUTION]` | `1.0.2-rc1` | **Mission 6:** Ship Release Candidate (`v1.0.2-rc1`), run regression sweep, & collect exit survey | `[PENDING_BETA_EXECUTION]` | `[PENDING_BETA_EXECUTION]` | `[PENDING_BETA_EXECUTION]` |
| **Days 13–14** | `>= 12` | `[PENDING_BETA_EXECUTION]` | `1.0.2-rc1` | **Mission 7:** Final 14-day opt-in continuity audit & compile [`play-production-access-submission.md`](play-production-access-submission.md) | `[PENDING_BETA_EXECUTION]` | `[PENDING_BETA_EXECUTION]` | `[PENDING_BETA_EXECUTION]` |

---

## 3. Tester Roster & Device Diversity (`[PENDING_BETA_EXECUTION]`)

| Tester ID | Device Model | Android API | Surfaces Tested (Phone / Widget / Auto) | Opt-In Date | Continuous 14-Day Status |
| :--- | :--- | :---: | :--- | :--- | :--- |
| `T-01` | `[PENDING_BETA_EXECUTION]` | `[PENDING_BETA_EXECUTION]` | `[PENDING_BETA_EXECUTION]` | `[PENDING_BETA_EXECUTION]` | `[PENDING_BETA_EXECUTION]` |
| `T-02` | `[PENDING_BETA_EXECUTION]` | `[PENDING_BETA_EXECUTION]` | `[PENDING_BETA_EXECUTION]` | `[PENDING_BETA_EXECUTION]` | `[PENDING_BETA_EXECUTION]` |

---

## 4. Day 1 Onboarding Message Template

Replace `[PENDING_BETA_EXECUTION]` with the live Play Console opt-in URL and feedback form link before sending:

> Thanks for helping test **GeoSweep** (`app.geosweep`)! To help us complete Google Play's 14-day closed testing requirement:
>
> 1. Open the Play Closed Test opt-in link (`[PENDING_BETA_EXECUTION]`) and tap **Become a tester**.
> 2. Install **GeoSweep** from Google Play and keep it installed for at least **14 consecutive days** (please do not opt out early).
> 3. Test panning the map, running the 6-hour radar playback, tapping a point to run **OGC API - EDR** Identify, adding and resizing the home-screen widget, and (if you have **Android Auto**, while parked safely) opening GeoSweep on your car display alongside Google Maps or Waze.
> 4. Send bug reports or suggestions to `support@geosweep.app` or our tester form (`[PENDING_BETA_EXECUTION]`)—including your device model, Android version, and **Copy Sanitized Diagnostics** output if you hit an error.
