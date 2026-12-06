# GeoSweep — Google Play 2026–2027 Compliance & Release Readiness Playbook

This playbook covers all external Google Play Console, Android 16 (API 36), Location Permission, Closed Testing, and Android Auto requirements verified for late-2026 / 2027 submissions.

---

## 1. Mandatory Target SDK Update — Android 16 (API Level 36)
Since **August 31, 2026**, Google Play requires all new apps and updates to target **Android 16 (API level 36)** or higher.

### Action Checklist (`app/build.gradle.kts`)
1. Update `compileSdk = 36` and `targetSdk = 36` (keeping `minSdk = 26`).
2. Verify edge-to-edge display compliance on API 35–36 (already handled via `enableEdgeToEdge()` and `Modifier.safeDrawingPadding()`).
3. Verify `foregroundServiceType="location"` in `AndroidManifest.xml` along with `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION`, and `POST_NOTIFICATIONS`.
4. Build a signed **Android App Bundle (`.aab`)** for Play Console via `./gradlew bundleRelease` (Google Play requires `.aab` for store submissions; keep `./gradlew assembleRelease` with your persistent `release.jks` for direct ADB sideloading).

---

## 2. `ACCESS_FINE_LOCATION` Play Console Declaration (Effective Jan 27, 2027)
Starting **January 27, 2027**, Google Play requires apps declaring `ACCESS_FINE_LOCATION` to justify why coarse location or a one-time location button is insufficient.

### Ready-to-Paste Play Console Declaration Text
> **Why precise location (`ACCESS_FINE_LOCATION`) is required for core functionality:**
> GeoSweep is a real-time geospatial and meteorological situational-awareness viewer for Android smartphones and Android Auto. Precise location is strictly required for three core user-facing features that cannot function with coarse (city-block) location:
> 1. **Real-Time Vehicle Heading & Bearing Fusion:** While driving on Android Auto (`speed >= 2.0 m/s`), GeoSweep reads GPS course-over-ground and speed to orient the directional heading arrow and prevent map spin when stopped.
> 2. **Geodesic Distance Range Rings (`1 mi`, `2.5 mi`, `5 mi`):** GeoSweep computes true WGS84 geodesic concentric rings centered on the user's exact coordinates so drivers and storm trackers can judge approaching weather radar cells accurately.
> 3. **OGC API - EDR Point Telemetry (`POINT(lon lat)`):** When the user taps "Identify" on the phone, home-screen widget, or Android Auto dashboard, GeoSweep queries user-configured OGC API - EDR servers at the user's exact coordinates.
>
> Precise location is never used for advertising, analytics, or third-party data brokerage.

*(Note: If you also request `ACCESS_BACKGROUND_LOCATION` for background home-screen widget GPS tracking, you must also submit the Play Console Background Location declaration and a short screen recording showing the in-app prominent disclosure + two-step opt-in prompt. If you want a faster initial Play review, ship v1.0 with foreground + Android Auto `foregroundServiceType="location"` only, and make widget refreshes manual/periodic without `ACCESS_BACKGROUND_LOCATION`.)*

---

## 3. Trader Status & Play App Signing Checklist
* **Trader Status Declaration (Required Nov 2026+):** In Play Console under **Developer Account → About you / Trader status**, declare whether you are a *Non-trader* (personal/free non-commercial app) or *Trader* (commercial/monetized app requiring public business contact verification).
* **Play App Signing:** Enroll `app.geosweep` in Play App Signing when creating the app in Play Console, then copy the **Play App Signing SHA-256 fingerprint** into `https://geosweep.app/.well-known/assetlinks.json`.

---

## 4. 12 Testers / 14 Consecutive Days Closed Testing Kit (Personal Accounts)
Personal Google Play Developer accounts created after November 13, 2023 must complete a **Closed testing** run with at least **12 opted-in testers** continuously for **14 consecutive days** before applying for Production access.

### Closed Testing Execution Plan
1. **Recruit 16–18 Testers** (provides a 4–6 person buffer in case anyone opts out mid-window).
2. **Track Setup:** Play Console → **Testing → Closed testing → Create track (`Closed Beta v1`)** → add testers via Email list or Google Group → upload signed `.aab`.
3. **Day 1 Onboarding Message (Copy-Paste):**
   > Thanks for helping test **GeoSweep**! To help us clear Google Play's 14-day closed testing requirement:
   > 1. Click the opt-in link: `[PLAY_CLOSED_TEST_OPT_IN_URL]` and tap **Become a tester**.
   > 2. Install **GeoSweep** from Google Play and keep it installed for at least **14 consecutive days** (please don't opt out early).
   > 3. Try panning the map, running the 6-hour radar playback, tapping a point to run OGC EDR Identify, adding the resizable home-screen widget, and (if you have Android Auto) opening GeoSweep on your car screen.
   > 4. Drop any feedback or bugs in our quick 2-minute form: `[FEEDBACK_FORM_URL]`
4. **Tester Feedback Survey Questions (Google Form):**
   - Device model & Android version (e.g., Pixel, Galaxy S22 Ultra)
   - Did the 6-hour radar playback and `-6h → Now` timeline animate smoothly?
   - Did the blue dot, heading arrow, and `1 / 2.5 / 5 mi` range rings align accurately?
   - If you tested Android Auto or the Home-Screen Widget, did anything clip or fail to resize?
   - What is one thing you would improve before public launch?
5. **Mid-Test Release (Day 7–10):** Push at least one small bug-fix update (`v1.0.1`) based on tester feedback—Google's Production Access review explicitly looks for evidence that you gathered feedback and iterated during the 14-day window.
6. **Production Access Questionnaire Prompts (Prep Notes):**
   - *How did you recruit testers?* Friends, family, and fellow GIS/weather enthusiasts across diverse Android hardware (Samsung One UI, Google Pixel).
   - *How engaged were testers?* Summarize install count, days active, and specific surfaces tested (phone, widget, Android Auto).
   - *What feedback did you receive and what did you change?* Cite concrete v1.0.1 fixes (e.g., compact screen spacing, widget resize refresh, OGC timeout messaging).

---

## 5. Android Auto Form Factor Opt-In & Play Review Checklist
1. In Play Console: **Setup → Advanced settings → Form factors → Add form factor → Android Auto**.
2. Confirm `AndroidManifest.xml` includes `<meta-data android:name="com.google.android.gms.car.application" android:resource="@xml/automotive_app_desc" />` and `<service android:name=".car.GeoCarAppService">` with `androidx.car.app.category.NAVIGATION`.
3. **Screenshots:** Upload generic Android Auto Desktop Head Unit (DHU) screenshots—**never** include OEM car logos or branded infotainment bezels.
4. **Demo Video (Recommended for Review):** Record a 30–60 second DHU screen capture showing:
   - Launching GeoSweep on Android Auto without cancelling an active route.
   - Smooth map display with `1 / 2.5 / 5 mi` rings, tapping *Identify*, toggling *Play 6h*, and resizing into Coolwalk split-screen.
   - Zero keyboard input or dense text lists while driving.
5. **Reviewer Notes:** Note that GeoSweep works immediately with pre-configured public OGC demo/radar endpoints (no login required to test core functionality).
