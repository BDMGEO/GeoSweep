# Google Play Production Access Submission Draft

> **Status: Optional / Deferred (Play Track Not Active).** Public GeoSweep v1.0 distribution is sideload-only via signed GitHub Releases; keep this pack as reference for any future `play` flavor submission.

Preparation pack for the Google Play Console **Apply for production** questionnaire after completing the 14-day / 12-tester closed test for **GeoSweep** (`app.geosweep`, drafted at `1.0.0` baseline; current code in `app/build.gradle.kts` is `1.0.1`, `targetSdk = 36`).

**Status:** `[PENDING_BETA_EXECUTION]` — Pre-populated with verified codebase architecture facts; complete all `[PENDING_BETA_EXECUTION]` fields using recorded data from [`closed-beta-tracker.md`](closed-beta-tracker.md) and [`tester-feedback-log.md`](tester-feedback-log.md) before submitting in Play Console.

---

## 1. Pre-Submission Exit Gate Checklist

- [ ] At least **12 testers** remained continuously opted-in for **14 consecutive days** in Play Console (`Closed Beta v1`).
- [ ] At least one feedback-driven update (`v1.0.1-beta2` / `v1.0.2-rc1`) was published and exercised during the closed test.
- [ ] All `P0` and `P1` defects in [`tester-feedback-log.md`](tester-feedback-log.md) are marked `Fixed`.
- [ ] Google Play Vitals reports crash-free sessions `>= 99.5%` and ANR rate `< 0.47%`.
- [ ] All declarations in [`play-console-declarations-pack.md`](play-console-declarations-pack.md) and all 30 rows in [`QA_TEST_MATRIX.csv`](../QA_TEST_MATRIX.csv) are complete.

---

## 2. Part 1 — About Your Closed Test

### Q1. How easy was it to recruit testers for your app?
- **Draft Guidance:** Honest difficulty selection based on recruiting Android 10–16 phone/widget testers plus Android Auto vehicle/DHU testers (`[PENDING_BETA_EXECUTION]`).

### Q2. How did you recruit testers?
> Testers were recruited from personal contacts, storm-tracking and meteorology communities, and GIS / self-hosting enthusiasts across a mix of Google Pixel and Samsung Galaxy devices, including `[PENDING_BETA_EXECUTION]` testers with physical Android Auto head units. Recruitment targeted 16–20 initial opt-ins to maintain an attrition buffer above the 12-tester requirement.

### Q3. How engaged were your testers during the closed test?
> `[PENDING_BETA_EXECUTION]` testers opted in on Day 0 and `[PENDING_BETA_EXECUTION]` remained continuously opted-in across all 14 days (`[PENDING_BETA_EXECUTION]` active installs). Testers completed structured missions covering:
> - Smartphone map navigation, 6-hour radar playback, `1 / 2.5 / 5 mi` geodesic range rings, and **OGC API - EDR** tap-to-identify (`[PENDING_BETA_EXECUTION]` sessions).
> - Resizable Jetpack Glance home-screen widget placement (`2×2` to `5×4`) and app deep-linking (`[PENDING_BETA_EXECUTION]` testers).
> - Offline basemap caching and Wi-Fi / 5G / VPN network transitions (`[PENDING_BETA_EXECUTION]` testers).
> - Projected **Android Auto** passive coexistence alongside Google Maps / Waze, Coolwalk split-screen layout, Day/Night switching, and Park-only playback gating (`[PENDING_BETA_EXECUTION]` testers).

### Q4. Summarize the feedback you received from testers (and how you collected it)
> Feedback was collected via `support@geosweep.app` and our structured tester survey, and logged in our defect tracker ([`tester-feedback-log.md`](tester-feedback-log.md)). Key feedback themes included:
> - `[PENDING_BETA_EXECUTION — summarize concrete phone/radar/EDR feedback received]`
> - `[PENDING_BETA_EXECUTION — summarize concrete widget resizing/offline feedback received]`
> - `[PENDING_BETA_EXECUTION — summarize concrete Android Auto DHU/vehicle feedback received]`

---

## 3. Part 2 — About Your App

### Q5. Who is the intended audience for your app?
> GeoSweep (`app.geosweep`) is built for meteorology enthusiasts, storm trackers, GIS practitioners, self-hosters of open geospatial servers (`pygeoapi` / OGC API), and drivers who want an ad-free, glanceable weather radar and environmental telemetry viewer across Android phones, home-screen widgets, and projected Android Auto.

### Q6. Describe how your app provides value to users
> Unlike proprietary consumer weather apps locked to a single closed feed, GeoSweep is a native Kotlin and MapLibre Native client built on open **OGC API - Tiles** (`WebMercatorQuad`) and **OGC API - Environmental Data Retrieval (EDR)** standards with zero advertising or analytics SDKs. Users can view live weather radar, 6-hour temporal playback with `STALE` feed-lag warnings, `1 mi, 2.5 mi, and 5 mi` spherical great-circle range rings, offline basemaps, a resizable Glance widget, and a passive Android Auto `WEATHER` (`MapWithContentTemplate`) overlay that preserves active turn-by-turn routes in Google Maps or Waze.

### Q7. How do you expect to acquire users when your app is live?
> Organic Google Play discovery around open weather radar and Android Auto mapping keywords, technical community launches (`Show HN`, `r/gis`, `r/meteorology`, `r/AndroidAuto`, `r/selfhosted`), Product Hunt, and developer documentation on `https://geosweep.app/`.

---

## 4. Part 3 — Production Readiness

### Q8. What changes did you make to your app based on what you learned during your closed test?
> Based on closed-beta feedback, we shipped iterative updates (`v1.0.1-beta2` and `v1.0.2-rc1`) addressing:
> - `[PENDING_BETA_EXECUTION — list specific build v1.0.1-beta2 fixes with Log IDs from tester-feedback-log.md]`
> - `[PENDING_BETA_EXECUTION — list specific build v1.0.2-rc1 fixes and final Play Vitals crash-free % / ANR %]`

### Q9. How did you decide that your app is ready for production?
> All 30 test cases in our QA matrix ([`QA_TEST_MATRIX.csv`](../QA_TEST_MATRIX.csv))—covering API 36 permissions and denied-GPS fallback, 6-hour radar playback, `127.0.0.1` offline region downloads, Android Keystore AES-GCM credentials, Glance widget resizing, R8-minified signed `.aab` execution, and Android Auto passive coexistence with Park-only animation gating—passed (`[PENDING_BETA_EXECUTION]`). Google Play Vitals shows `[PENDING_BETA_EXECUTION]`% crash-free sessions (`>= 99.5%` target) and `[PENDING_BETA_EXECUTION]`% ANR rate (`< 0.47%` target) across `[PENDING_BETA_EXECUTION]` continuously opted-in testers over 14 days, with zero open P0 or P1 defects.
