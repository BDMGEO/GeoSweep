# Google Play Console Declarations Pack

> **Status: Optional / Deferred (Play Track Not Active).** Public GeoSweep v1.0 distribution is sideload-only via signed GitHub Releases; keep this pack as reference for any future `play` flavor submission.

This pack provides ready-to-paste Play Console declaration responses for **GeoSweep** (`app.geosweep`, drafted at the `1.0.0` / `versionCode = 10000` baseline; current code in `app/build.gradle.kts` is `1.1.1` / `versionCode = 10101`, `compileSdk = 37.2`, `targetSdk = 36`, `minSdk = 26`). All live Play Console form submissions, uploads, and reviews are **Pending external execution**.

---

## 1. App Identity & Target SDK Baseline

- **Package ID (`applicationId`):** `app.geosweep` (from [`app/build.gradle.kts`](../../app/build.gradle.kts))
- **Target SDK / Min SDK:** `targetSdk = 36` (Android 16) / `minSdk = 26` (Android 8.0+)
- **Artifact Format:** Signed Android App Bundle (`.aab`) via `./gradlew :app:bundlePlayRelease`
- **Play App Signing:** Enroll `app.geosweep` in Play App Signing on initial console creation, then update [`site/.well-known/assetlinks.json`](../../site/.well-known/assetlinks.json) with the Play App Signing SHA-256 fingerprint (**Pending external execution**).
- **Canonical URLs:**
  - **Developer Website:** `https://geosweep.app/`
  - **Privacy Policy URL:** `https://geosweep.app/privacy.html`
  - **Terms & Safety URL:** `https://geosweep.app/terms.html`
  - **Support Email:** `support@geosweep.app`

---

## 2. Data Safety Form Responses

Aligned with [`site/privacy.html`](../../site/privacy.html) and current repository code:

### Overview & Collection Posture

| Play Console Prompt | Selected Answer | Verification Basis |
| :--- | :--- | :--- |
| Does your app collect or share any of the required user data types? | **Yes** | User-triggered **OGC API - EDR** `Identify` queries (or explicit user opt-in) and direct tile/OGC requests transmit coordinates to configured geospatial endpoints. |
| Is all of the user data collected by your app encrypted in transit? | **Yes** | [`network_security_config.xml`](../../app/src/main/res/xml/network_security_config.xml) sets global `cleartextTrafficPermitted="false"`; only local loopback (`127.0.0.1` in production) is permitted locally. |
| Do you provide a way for users to request that their data is deleted? | **No account / local deletion** | GeoSweep operates zero user accounts and stores zero location data on GeoSweep-operated servers. Users can tap **Settings & About → Delete All Tracks**, delete offline regions in **Offline Basemaps**, or clear app storage / uninstall. |

### Data Type Breakdown

| Data Type | Collected? | Shared (Third-Party Brokers / Ads)? | Processed Ephemerally? | Required or Optional? | Purpose |
| :--- | :---: | :---: | :---: | :---: | :--- |
| **Location → Precise location** | **Yes** | **No** | **Yes** | **Optional** (non-blocking denied-GPS fallback keeps map and radar usable) | **App functionality** (map centering, heading fusion, `1 mi, 2.5 mi, and 5 mi` range rings, and user-triggered OGC API - EDR `POINT(lon lat)` queries) |
| **Location → Approximate location** | Covered by Precise location (or **No** separate collection) | **No** | **Yes** | **Optional** | Fallback map centering when only coarse permission is granted |
| **Personal info / Financial / Health / Messages / Photos / Audio / Files / Calendar / Contacts** | **No** | **No** | N/A | N/A | Not accessed or collected off-device |
| **App activity / Web browsing / App info & performance / Device or other IDs** | **No** | **No** | N/A | N/A | Zero advertising SDKs, zero analytics SDKs, zero Crashlytics/Sentry trackers |

**Local-only storage note (disclosed in Privacy Policy):**
- Optional `.geojsonl` drive-track logging is **off by default**, writes only to app-private `files/drive_tracks/`, has an in-app **Settings & About → Delete All Tracks** action, and is excluded from cloud backups and device transfers via [`backup_rules.xml`](../../app/src/main/res/xml/backup_rules.xml) and [`data_extraction_rules.xml`](../../app/src/main/res/xml/data_extraction_rules.xml).
- Optional OGC API keys and Bearer tokens are encrypted locally via **Android Keystore (AES-GCM)** (`ogc_credentials.xml` excluded from backups) and sent only to the matching HTTPS origin configured by the user.

---

## 3. `ACCESS_FINE_LOCATION` Declaration (Effective January 27, 2027)

Note: GeoSweep v1.0 declares `ACCESS_FINE_LOCATION` and `ACCESS_COARSE_LOCATION` in [`AndroidManifest.xml`](../../app/src/main/AndroidManifest.xml) and intentionally does **not** declare `ACCESS_BACKGROUND_LOCATION`.

### Ready-to-Paste Play Console Justification

> GeoSweep is a real-time weather radar and open geospatial situational-awareness viewer for Android smartphones, home-screen widgets, and projected Android Auto. Precise location (`ACCESS_FINE_LOCATION`) is required strictly for three core user-facing features that cannot function accurately with coarse (city-block) location:
>
> 1. **Real-Time Vehicle Heading and Course Fusion:** While driving (`speed >= 2.0 m/s`), GeoSweep reads GNSS course-over-ground and speed to orient the directional heading indicator and prevent compass spin when stationary.
> 2. **Geodesic Storm Range Rings (`1 mi`, `2.5 mi`, and `5 mi`):** GeoSweep computes spherical great-circle concentric rings centered on the user's exact coordinates so drivers and field observers can judge approaching storm cells accurately.
> 3. **User-Triggered OGC API - EDR Point Telemetry (`POINT(lon lat)`):** When the user taps **Identify** on the phone, home-screen widget, or Android Auto dashboard, GeoSweep queries user-configured OGC API - EDR servers at the selected or current coordinate.
>
> GeoSweep does not request `ACCESS_BACKGROUND_LOCATION`, automatically disables background driving EDR polling by default, includes zero advertising or analytics SDKs, and allows full map browsing and radar playback if location permission is denied.

---

## 4. `FOREGROUND_SERVICE_LOCATION` Declaration & Review Video Script

- **Declared Permission & Service ([`AndroidManifest.xml`](../../app/src/main/AndroidManifest.xml)):**
  - `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION`, `POST_NOTIFICATIONS`
  - `LocationForegroundService` with `android:foregroundServiceType="location"` (`android:exported="false"`)
- **Review Screen-Recording Script (25–40 seconds, Pending external execution):**
  1. **0:00–0:08:** Launch GeoSweep (`app.geosweep`), accept the one-shot **Safety & Live Data Notice**, and show the pre-permission location rationale dialog before granting `ACCESS_FINE_LOCATION` (and `POST_NOTIFICATIONS` on Android 13+).
  2. **0:08–0:20:** Show the persistent Android notification (`"GeoSweep Active"`) while the blue GPS puck, heading arrow, and `1 mi, 2.5 mi, and 5 mi` range rings track live or simulated movement across an active map / Android Auto session.
  3. **0:20–0:32:** Tap **Identify** to demonstrate user-initiated OGC API - EDR point lookup, then switch away or stop the session to show `LocationForegroundService` terminating cleanly when no active session remains.

---

## 5. Android Auto Form Factor Opt-In Checklist

1. In Play Console: **Setup → Advanced settings → Form factors → Add form factor → Android Auto**.
2. Verify [`AndroidManifest.xml`](../../app/src/main/AndroidManifest.xml) includes:
   - `<meta-data android:name="com.google.android.gms.car.application" android:resource="@xml/automotive_app_desc" />`
   - `<service android:name=".car.GeoCarAppService" android:exported="true">` with `androidx.car.app.CarAppService` and `androidx.car.app.category.WEATHER` (`minCarApiLevel = 7`, `MAP_TEMPLATES`, `ACCESS_SURFACE`, `CAR_SPEED`).
3. **Compliance Verification Gates (`Pending external execution`):**
   - Confirm zero `NavigationTemplate`, `NavigationManager`, `RoutingInfo`, or `Step` usage (passive `WEATHER` coexistence alongside Google Maps / Waze).
   - Confirm 6-hour radar playback animates **only in Park / stationary** and pauses/snaps to the latest static frame when `speed > 0.5 m/s`.
   - Confirm non-debuggable release builds enforce `hosts_allowlist_sample`.
4. **Submission Evidence (`Pending external execution`):**
   - Upload at least 2 **generic Desktop Head Unit (DHU)** screenshots (`1280 × 720` or `1920 × 1080`, 24-bit RGB, zero OEM logos or bezels).
   - Upload a **30–60 second DHU review video** showing passive coexistence alongside active navigation, `1 / 2.5 / 5 mi` rings, Coolwalk `stableArea` resizing, *Identify* telemetry, and Park-only playback gating.
   - **Reviewer Notes:** State clearly that no login or paid subscription is required to test core map, radar, and Android Auto features.

---

## 6. App Content & Developer Account Checklist (`Pending external execution`)

| Play Console Section | Target Selection / Action | Notes & Alignment |
| :--- | :--- | :--- |
| **Privacy Policy** | `https://geosweep.app/privacy.html` | Matches [`site/privacy.html`](../../site/privacy.html) canonical URL and in-app About link. |
| **App Access** | All functionality is accessible without login / special credentials | Custom private OGC servers support optional user-supplied credentials, not required for core review. |
| **Ads** | **No, my app does not contain ads** | Zero ad SDKs in [`app/build.gradle.kts`](../../app/build.gradle.kts). |
| **IARC Content Rating** | Utility / Weather; no user-generated social feeds, no violence, no gambling, no adult content | Complete questionnaire in Play Console to generate IARC certificate. |
| **Target Audience & Content** | `18+` (or `13+`, excluding under-13; not designed for children) | Matches general-audience / driver safety scope and [`site/privacy.html`](../../site/privacy.html). |
| **Government Apps** | **No** (not a government app or official agency client) | Paired with explicit non-affiliation disclaimer in [`site/terms.html`](../../site/terms.html) and Store Listing: not affiliated with NOAA, NWS, NASA, OpenStreetMap, or any government agency. |
| **News / Financial / Health** | **No** for all three | Utility meteorological/geospatial visualization instrument only. |
| **Trader Status (Nov 2026+)** | *Non-trader* (if free/non-commercial) or *Trader* (if monetized/commercial) | **Pending human decision** under **Developer Account → About you / Trader status**. |

**QR configuration import (no `CAMERA` permission):** `AndroidManifest.xml` does **not** declare or request `android.permission.CAMERA` or `android.hardware.camera`. It declares a `<queries>` entry for `com.google.zxing.client.android.SCAN` so tapping the QR scan button on `CustomOgcServerScreen` can delegate to an installed external QR scanner app (with a manual paste fallback). No camera frames or photos are accessed, stored, or transmitted by GeoSweep.
