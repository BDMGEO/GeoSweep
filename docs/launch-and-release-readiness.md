# Launch and release readiness

This guide consolidates the non-app launch, Play Store compliance, QA evidence gates, and marketing assets under [`library/`](../library/) and reconciles them against the implemented codebase and [`implementation-status.md`](implementation-status.md).

**Authority boundary:** [`app/build.gradle.kts`](../app/build.gradle.kts) and [`implementation-status.md`](implementation-status.md) remain authoritative for current build configuration and verified runtime behavior. Playbooks in `library/` document target launch workflows and must not be treated as proof that unverified runtime paths work.

---

## 1. Identity, target SDK, and product policy gaps

Before submitting to Google Play or publishing store-linked web metadata, reconcile these current build/policy differences against [`10_PROTOCOL_COMPATIBILITY_AND_ROADMAP.md`](../library/05-launch-seo-and-legal/10_PROTOCOL_COMPATIBILITY_AND_ROADMAP.md):

| Item | Current codebase state | Play Store / launch target | Required action before release |
| :--- | :--- | :--- | :--- |
| Android `applicationId` / `namespace` | `com.geoauto.app` ([`app/build.gradle.kts`](../app/build.gradle.kts)) | `app.geosweep` (used in Play playbooks and [`site/.well-known/assetlinks.json`](../site/.well-known/assetlinks.json)) | Decide whether to migrate `applicationId` to `app.geosweep` and align `assetlinks.json` + signing fingerprints |
| App version | `versionCode = 1`, `versionName = "0.1.0-draft"` | Production release versioning (e.g., `1.0.0`) | Bump `versionCode` and `versionName` for Closed Beta and Production tracks |
| `compileSdk` / `targetSdk` | `compileSdk = 35`, `targetSdk = 35` (`minSdk = 26`, Android 8.0+ / API 26+) | `compileSdk = 36`, `targetSdk = 36` (required by Google Play since August 31, 2026) | Upgrade SDK target to API 36 and verify edge-to-edge and foreground service behavior on API 36 |
| R8 / release shrinking | `isMinifyEnabled = false` in `release` build type | `minifyEnabled = true` with [`app/proguard-rules.pro`](../app/proguard-rules.pro) | Validate signed `.aab` (`./gradlew bundleRelease`) with minification enabled across MapLibre JNI, `CoverageJSON`, `GeoCarAppService`, and Glance (`QA-25`) |
| Product license & distribution model | Undecided; built on open OGC standards and open-source Android libraries | Explicit repo/product license and store pricing model | Select product license/business model; do not claim the `GeoSweep` app itself is open source until finalized |
| Play Console Trader status | Not declared | Required declaration (Nov 2026+): *Non-trader* vs. *Trader* | Complete **Developer Account → About you / Trader status** before publishing |
| Vehicle platform scope | Projected Android Auto (`GeoCarAppService`) | Projected Android Auto in v1.0; AAOS deferred | Do not claim Android Automotive OS (AAOS) support |

---

## 2. Google Play ASO and compliance summary

The Play Store copy and compliance templates live in [`03_GOOGLE_PLAY_ASO_AND_STORE_PACK.md`](../library/05-launch-seo-and-legal/03_GOOGLE_PLAY_ASO_AND_STORE_PACK.md), [`06_GOOGLE_PLAY_COMPLIANCE_AND_CLOSED_TESTING.md`](../library/05-launch-seo-and-legal/06_GOOGLE_PLAY_COMPLIANCE_AND_CLOSED_TESTING.md), and [`01_EDITORIAL_STYLE_GUIDE.md`](../library/05-launch-seo-and-legal/01_EDITORIAL_STYLE_GUIDE.md).

### Store listing metadata and editorial rules

- **App Title (30-char limit):** Primary option `GeoSweep: Live Radar & OGC Map` (30/30), with weather-first (`GeoSweep: Radar & Cloud Maps`) and auto-first (`GeoSweep: Radar for Auto & Map`) alternatives.
- **Short Description (80-char limit):** Primary option `Live radar, cloud, & Earth observation maps for phone, widget, & Android Auto` (77/80). Do not duplicate the short description verbatim inside the long description.
- **Full Description & Metadata:** ~2,550-character long description (4,000-char limit), primary category `Weather`, up to 5 store tags (`Weather`, `Radar`, `Maps`, `Navigation`, `Tools`), and a 500-character release-notes template.
- **Editorial & policy guardrails:** Use camelCase `GeoSweep`, the Oxford comma, `OGC API - Tiles`, `OGC API - Environmental Data Retrieval` (`OGC API - EDR` after first mention), `WebMercatorQuad`, `CRS84`, `POINT(lon lat)`, `CoverageJSON`, `MapLibre Native`, `Android Auto`, `1 mi, 2.5 mi, and 5 mi`, and `6-hour`. Omit banned superlatives, pricing triggers, and buzzwords (`#1`, `Best`, `Free`, `Download Now`, `Revolutionary`, `AI-Powered`, `Guaranteed`).

### Play Console compliance checklists

- **`ACCESS_FINE_LOCATION` declaration (effective January 27, 2027):** Justify precise location for three core capabilities—real-time vehicle heading/course fusion (`>= 2.0 m/s`), WGS84 geodesic `1 mi, 2.5 mi, and 5 mi` range rings, and `OGC API - EDR` `POINT(lon lat)` point queries. Keeping v1.0 on foreground + `foregroundServiceType="location"` without `ACCESS_BACKGROUND_LOCATION` avoids background-location disclosure video review.
- **Android Auto form factor opt-in:** Enable **Setup → Advanced settings → Form factors → Android Auto** in Play Console, verify `<meta-data android:name="com.google.android.gms.car.application" ...>` and `GeoCarAppService` (`androidx.car.app.category.NAVIGATION`) in [`AndroidManifest.xml`](../app/src/main/AndroidManifest.xml), and supply generic Desktop Head Unit (DHU) screenshots (no OEM car logos) plus a 30–60 second DHU review video.
- **12-tester / 14-day closed testing kit:** Personal developer accounts created after November 13, 2023 require at least 12 opted-in testers continuously for 14 consecutive days. The playbook provides a 16–18 tester recruitment target (including Android Auto/DHU testers), Day 1 onboarding copy, a feedback survey, a Day 7–10 `v1.0.1` iteration milestone, and Production Access questionnaire notes. Schedule closed testing only after a distributable `.aab` and core runtime gates pass.
- **Play App Signing & App Links:** Enroll the release package in Play App Signing via `./gradlew bundleRelease` and update [`site/.well-known/assetlinks.json`](../site/.well-known/assetlinks.json) with real Play App Signing and release keystore SHA-256 fingerprints.

---

## 3. Demo capture, QA, and release evidence gates

All public claims, store screenshots, and demo videos are governed by [`08_DEMO_CAPTURE_GUIDE.md`](../library/06-marketing-and-promo/08_DEMO_CAPTURE_GUIDE.md), [`QA_TEST_MATRIX.csv`](../library/03-android-engineering/QA_TEST_MATRIX.csv), and [`implementation-status.md`](implementation-status.md).

### Current verification boundary

- **Build & unit-test verified (SDK 35):** `:app:compileDebugKotlin`, `:app:testDebugUnitTest` (24 suites, 104 tests), `:app:assembleDebug`, `:app:lintVitalRelease`, signed `:app:assembleRelease`, and `aapt2 dump badging` passed.
- **Emulator runtime verified (`GeoAuto_API_35`):** Basemap and SatCORPS `cloud_eff_particle_size` rendering/freshness, `/collections` discovery, bundled catalog UI fallback, HTTP 429 `Retry-After` backoff, simulated GPS puck/rings/foreground service, encrypted applied-config persistence across force-stop, opt-in `.geojsonl` drive-track logging and deletion, and 3-crash-in-10-seconds safe-mode recovery.

### Blocking gates before capture or Production submission

Do **not** capture, stage, or claim the following flows in screenshots, promo videos, or store copy until they pass on target devices/hosts:

| Gate | QA IDs | Current status & blocker |
| :--- | :--- | :--- |
| **Live Android Auto DHU / head unit** | `QA-17` to `QA-21` | **Unverified.** `GeoAuto_API_35` ships only `AndroidAutoStubPrebuilt` (`1.2.542030-stub`); test on a Play-enabled emulator or physical phone with full `com.google.android.projection.gearhead`. |
| **Offline region downloads & cutover** | `QA-12`, `QA-13` | **Unverified.** Emulator region download stayed at `0 / 1` because MapLibre could not resolve `localhost`; re-test download, pause/resume, delete, and offline rendering with a numeric loopback or HTTPS style URL. |
| **IEM N0Q 6-hour radar playback** | `QA-06`, `QA-07` | **Unit-test verified only.** Six timeline/WMS-T tests pass, but live/archive radar network fetch, tile rendering, and scrubber playback have not been exercised on an emulator or device. |
| **OGC API - EDR & authenticated endpoints** | `QA-09`, `QA-16` | **Blocked / unverified.** Configured demo `icoads-sst` returned HTTP 500 (and intermittent multi-parameter payloads) and `obs` returned `invalid provider type`; authenticated Bearer/API-key headers remain unverified against a live credentialed server. *(Note: `QA_TEST_MATRIX.csv` row `QA-16` still mentions legacy encrypted preferences, whereas the app implements Android Keystore AES-GCM encryption.)* |
| **Physical GNSS & compass sensors** | `QA-10`, `QA-11` | **Unverified.** Only simulated emulator coordinates and headings have been tested; stationary compass vs. `>= 2.0 m/s` driving course transitions require physical hardware. |
| **Refreshed UI, Glance widget, R8, & web** | `QA-22` to `QA-28` | **Outstanding.** Refreshed Compose brand UI and `GeoMapAppWidget` launcher rendering need post-integration visual checks, R8/ProGuard `.aab` testing (`isMinifyEnabled` is currently `false`), and live GitHub Pages / App Links verification. |

### Capture rules

- Capture **24-bit PNG or JPEG** screenshots with **no alpha channel and no device frames** (`1080 × 1920` portrait for phone/widget; `1920 × 1080` or `1280 × 720` generic DHU for Android Auto without OEM car logos).
- Never use concept diagrams in [`library/03-android-engineering/visual-assets/`](../library/03-android-engineering/visual-assets/) or proposed `GeoRecipe` import/QR mockups as app screenshots.
- Follow the YouTube upload rules in [`01_PROMO_VIDEO_AND_SHORTS_SCRIPT.md`](../library/06-marketing-and-promo/01_PROMO_VIDEO_AND_SHORTS_SCRIPT.md) (Public or Unlisted, embedding enabled, monetization disabled).

---

## 4. Marketing, localization, and press-kit asset map

### Ready asset inventory under `library/` and `site/`

| Category | Exact assets & guides | Notes / constraints |
| :--- | :--- | :--- |
| **Brand & Icons** | [`library/01-brand-and-icons/`](../library/01-brand-and-icons/): Supercell v2 icons, horizontal/stacked lockups, `geosweep-supercell-v2-feature-graphic-1024x500.png`, [`06_BRAND_CLEARSPACE_AND_CMYK_PRINT_SPEC.md`](../library/01-brand-and-icons/06_BRAND_CLEARSPACE_AND_CMYK_PRINT_SPEC.md), [`geosweep-brand-clearspace-guide.png`](../library/01-brand-and-icons/geosweep-brand-clearspace-guide.png) | Maintain `0.25×` emblem clear space; follow official Google Play badge sizing rules |
| **Animated Logos** | [`library/02-animated-logos/`](../library/02-animated-logos/): [`ANIMATED_LOGO_USAGE_AND_INSTRUCTIONS.md`](../library/02-animated-logos/ANIMATED_LOGO_USAGE_AND_INSTRUCTIONS.md), `geosweep-supercell-v2-animated-256x256.gif` (README), `geosweep-supercell-v2-animated-512x512.gif`, `geosweep-supercell-v2-animated-512x512.webp`, `geosweep-supercell-v2-animated-preview-strip.png` | Prohibited on Android Auto and Jetpack Glance widgets; honor reduced-motion preferences |
| **Launch, SEO & Legal** | [`library/05-launch-seo-and-legal/`](../library/05-launch-seo-and-legal/): [`README_LAUNCH_PACKAGE.md`](../library/05-launch-seo-and-legal/README_LAUNCH_PACKAGE.md), [`04_WEB_SEO_AND_METADATA_PACK.md`](../library/05-launch-seo-and-legal/04_WEB_SEO_AND_METADATA_PACK.md), [`05_MULTI_CHANNEL_LAUNCH_POSTS_AND_PRESS_KIT.md`](../library/05-launch-seo-and-legal/05_MULTI_CHANNEL_LAUNCH_POSTS_AND_PRESS_KIT.md), [`07_PRIVACY_POLICY.md`](../library/05-launch-seo-and-legal/07_PRIVACY_POLICY.md), [`08_TERMS_OF_USE_AND_SAFETY_DISCLAIMER.md`](../library/05-launch-seo-and-legal/08_TERMS_OF_USE_AND_SAFETY_DISCLAIMER.md), [`09_THIRD_PARTY_NOTICES.md`](../library/05-launch-seo-and-legal/09_THIRD_PARTY_NOTICES.md), [`github-social-preview-1280x640.png`](../library/05-launch-seo-and-legal/github-social-preview-1280x640.png), [`social-header-banner-1500x500.png`](../library/05-launch-seo-and-legal/social-header-banner-1500x500.png) | Reconcile all copy against [`10_PROTOCOL_COMPATIBILITY_AND_ROADMAP.md`](../library/05-launch-seo-and-legal/10_PROTOCOL_COMPATIBILITY_AND_ROADMAP.md); note that the app uses Android Keystore (AES-GCM), not legacy encrypted preferences |
| **Play LiveOps (Text-Free)** | [`play-liveops-1920x1080.png`](../library/06-marketing-and-promo/play-liveops-1920x1080.png), [`play-liveops-1080x1080.png`](../library/06-marketing-and-promo/play-liveops-1080x1080.png) | Strictly text-free, logo-free, and UI-free 24-bit RGB atmospheric artwork |
| **Product Hunt** | [`02_PRODUCT_HUNT_LAUNCH_COPY.md`](../library/06-marketing-and-promo/02_PRODUCT_HUNT_LAUNCH_COPY.md), [`producthunt-thumbnail-240x240.png`](../library/06-marketing-and-promo/producthunt-thumbnail-240x240.png), [`producthunt-gallery-01-hero-1270x760.png`](../library/06-marketing-and-promo/producthunt-gallery-01-hero-1270x760.png), [`producthunt-gallery-02-surfaces-1270x760.png`](../library/06-marketing-and-promo/producthunt-gallery-02-surfaces-1270x760.png), [`producthunt-gallery-03-ogc-standards-1270x760.png`](../library/06-marketing-and-promo/producthunt-gallery-03-ogc-standards-1270x760.png) | Pair with verified phone and generic DHU screenshots |
| **YouTube, Social & QR** | [`youtube-promo-thumbnail-1280x720.png`](../library/06-marketing-and-promo/youtube-promo-thumbnail-1280x720.png), [`social-card-square-1080x1080.png`](../library/06-marketing-and-promo/social-card-square-1080x1080.png), [`social-card-portrait-1080x1350.png`](../library/06-marketing-and-promo/social-card-portrait-1080x1350.png), [`geosweep-qr-code.svg`](../library/06-marketing-and-promo/geosweep-qr-code.svg), [`geosweep-qr-code-dark-1024x1024.png`](../library/06-marketing-and-promo/geosweep-qr-code-dark-1024x1024.png), [`geosweep-qr-code-light-1024x1024.png`](../library/06-marketing-and-promo/geosweep-qr-code-light-1024x1024.png) | QR codes resolve to `https://geosweep.app`; see [`README_MARKETING_EXPANSION.md`](../library/06-marketing-and-promo/README_MARKETING_EXPANSION.md) |
| **Review & Support Macros** | [`05_REVIEW_RESPONSE_AND_SUPPORT_MACROS.md`](../library/06-marketing-and-promo/05_REVIEW_RESPONSE_AND_SUPPORT_MACROS.md) | Instrument-grade Play review and `support@geosweep.app` response templates |
| **Web Press Kit Bundle** | [`site/press-kit.zip`](../site/press-kit.zip) built by [`tools/build_press_kit.py`](../tools/build_press_kit.py) | Copies 11 web assets into [`site/assets/`](../site/assets/) and packages `logos/`, `animated/`, `social-and-qr/`, `docs/FACT_SHEET.md`, `docs/BRAND_CLEARSPACE_AND_CMYK_PRINT_SPEC.md`, `docs/geosweep-brand-clearspace-guide.png`, and `screenshots/README.txt` |

### Localization priority, rollout calendar, and A/B experiments

- **Localization priority ([`07_LOCALIZATION_AND_PRESS_KIT_GUIDE.md`](../library/06-marketing-and-promo/07_LOCALIZATION_AND_PRESS_KIT_GUIDE.md)):** Expand after `en-US` stabilizes in order: **`en-CA` & `en-GB`** (Metric defaults: `km`, `°C`, `km/h`, `1.5 / 4 / 8 km`) → **`de-DE`** → **`fr-FR`** → **`ja-JP`**.
- **30-day launch calendar ([`03_30_DAY_LAUNCH_CALENDAR.md`](../library/06-marketing-and-promo/03_30_DAY_LAUNCH_CALENDAR.md)):** Stages **Days 1–3** (web & Play pre-flight) → **Days 4–17** (14-day closed test + `v1.0.1` iteration) → **Days 18–20** (Production release) → **Days 21–24** (`Show HN`, `r/gis`, `r/meteorology`, social, `r/AndroidAuto`, `r/selfhosted`) → **Day 27** (Product Hunt & YouTube) → **Days 28–30** (SEO articles & A/B optimization).
- **Play Store A/B experiments ([`04_PLAY_STORE_AB_EXPERIMENTS_PLAN.md`](../library/06-marketing-and-promo/04_PLAY_STORE_AB_EXPERIMENTS_PLAN.md)):** Sequential single-variable 50/50 tests (`AB-01` app icon, `AB-02` opening screenshot, `AB-03` short description, `AB-04` promo video) run for 7–14 days optimizing for retained first-time installers.
