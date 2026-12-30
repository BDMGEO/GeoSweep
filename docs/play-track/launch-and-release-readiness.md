# Launch and release readiness

> **Status: Optional / Deferred (Play Track Not Active).** Public GeoSweep v1.0 distribution is sideload-only via signed GitHub Releases; keep this guide as reference for any future `play` flavor submission.

This guide consolidates GeoSweep's Google Play compliance, ASO store metadata, QA evidence gates, and release readiness runbooks, reconciled against [`app/build.gradle.kts`](../../app/build.gradle.kts), [`AndroidManifest.xml`](../../app/src/main/AndroidManifest.xml), and [`implementation-status.md`](../implementation-status.md).

**Authority boundary:** [`app/build.gradle.kts`](../../app/build.gradle.kts) and [`implementation-status.md`](../implementation-status.md) remain authoritative for current build configuration and verified runtime behavior. Playbooks in [`library/`](../../library/) and the templates below must not be treated as proof that unverified runtime or external Play Console paths have passed.

---

## 1. Identity, target SDK, and release baseline

[`app/build.gradle.kts`](../../app/build.gradle.kts) already configures the production package identity and API 36 targets; remaining release-hardening and external gates are tracked below:

| Item | Current codebase state | Play Store / launch target | Status & required action |
| :--- | :--- | :--- | :--- |
| Android `applicationId` / `namespace` | `applicationId = "app.geosweep"` (`namespace = "com.geoauto.app"`, `.debug` suffix on debug builds) | `app.geosweep` (aligned with [`site/.well-known/assetlinks.json`](../../site/.well-known/assetlinks.json)) | **Code aligned.** Keep `app.geosweep` locked before first Play Console upload. |
| App version | `versionCode = 10001`, `versionName = "1.0.1"` | `1.0.1` current release baseline | **Code aligned.** Increment `versionCode` for future (`1.0.2+`) iterations. |
| `compileSdk` / `targetSdk` | `compileSdk = 37.2`, `targetSdk = 36`, `minSdk = 26` (Android 8.0+ / API 26+) | `compileSdk = 36`, `targetSdk = 36` (mandatory since August 31, 2026) | **Code aligned.** Runtime API 36 device/emulator verification (`RESTRICT_LOCAL_NETWORK`, edge-to-edge, FGS): **Pending external execution**. |
| MapLibre & Car App dependencies | `org.maplibre.gl:android-sdk:13.8.1`, `androidx.car.app:app:1.7.0`, `app-projected:1.7.0` | 16 KB ELF `LOAD` / `GNU_RELRO` page alignment (`0x4000`) & Car App 1.7.0+ | **Dependencies updated.** Inspect `.aab` `.so` alignment with `llvm-readelf` and verify on 16 KB AVD/device: **Pending external execution**. |
| R8 / release shrinking | `isMinifyEnabled = true` and `isShrinkResources = true` in `release` build type with [`app/proguard-rules.pro`](../../app/proguard-rules.pro) | `isMinifyEnabled = true` with [`app/proguard-rules.pro`](../../app/proguard-rules.pro) | **Code aligned.** Validate signed `play` `.aab` (`:app:bundlePlayRelease`, `QA-25`) on target hardware: **Pending external execution**. |
| Product license & distribution model | Root [`LICENSE`](../../LICENSE) committed under **PolyForm Noncommercial License 1.0.0** (source-available; commercial licensing via `support@geosweep.app`; brand assets All Rights Reserved) | Explicit repo/product license, finalized copyright holder, and store pricing alignment | **License committed.** Describe GeoSweep as **open-standards, source-available** (never "open source") and finalize Play Store pricing/distribution model. |
| Play Console Trader status | Not declared | Required declaration (Nov 2026+): *Non-trader* vs. *Trader* | **Pending external execution.** Complete **Developer Account → About you / Trader status** in Play Console. |
| Vehicle platform scope | Projected Android Auto (`GeoCarAppService`) | Projected Android Auto in v1.0; AAOS deferred | **Scoped.** Do not claim Android Automotive OS (AAOS) support. |

---

## 2. Google Play ASO and store listing pack

Primary store copy and compliance rules are reconciled below against v1.0 implemented capabilities (no unbuilt v1.1 claims such as `vertical levels`, `PMTiles`, `GeoRecipe`, or `EDR /corridor`, and no banned superlatives such as `#1`, `Best`, `Free`, `Download now`, `Revolutionary`, `AI-Powered`, or `Guaranteed`).

### App Title & Short Description

- **App Title (30-char limit):**
  - Primary: `GeoSweep: Live Radar & OGC Map` (30 / 30 chars)
  - Weather-first variant: `GeoSweep: Radar & Cloud Maps` (28 / 30 chars)
  - Auto-first variant: `GeoSweep: Radar for Auto & Map` (30 / 30 chars)
- **Short Description (80-char limit — do not duplicate verbatim inside Full Description):**
  - `Ad-free radar, 6-hour loops, and range rings for phone, widget, and Auto.` (74 / 80 chars)

### Full Description (Title Case Headers, Oxford Commas, Zero v1.1 Claims)

```text
GeoSweep brings open-standards weather radar, satellite cloud properties, and environmental telemetry to your smartphone, home screen, and vehicle dashboard.

Powered by MapLibre Native and built directly on OGC API - Tiles and OGC API - Environmental Data Retrieval (EDR), GeoSweep gives meteorologists, storm trackers, GIS developers, and data-minded drivers direct access to live Earth observation layers—without ad trackers or locked-in weather silos.

Stream Open Geospatial Feeds
• Connect to public, agency, or self-hosted OGC API - Tiles endpoints (WebMercatorQuad) to overlay weather radar, satellite cloud composites, and custom vector or raster layers.
• Discover available layers dynamically via /collections with adjustable opacity and z-ordering.
• Store optional API keys or Bearer tokens securely on-device using Android Keystore (AES-GCM).

6-Hour Temporal Playback
• Animate radar reflectivity, storm cells, and cloud decks over the past 6 hours with smooth layer transitions.
• Read frame timing at a glance using the bottom-left date stamp and moving-dot timeline chart (-6h to Now).
• Spot upstream feed delays immediately with automatic STALE lag warnings.

Tap-to-Identify OGC EDR Telemetry
• Tap any point on the map—or press Identify on Android Auto—to query OGC API - EDR CoverageJSON observations such as temperature, wind, and precipitation.
• Toggle effortlessly between Imperial and Metric units.

Designed for Android Auto
• View live geospatial overlays on your head unit using the Android for Cars Weather category (`MapWithContentTemplate`).
• Runs passively alongside Google Maps or Waze so checking radar never cancels your active turn-by-turn route.
• Supports Coolwalk split-screen resizing, pan/zoom controls, and automatic Day/Night basemap switching.

Precision Location & Geodesic Range Rings
• Track your live position with a blue location dot and directional heading arrow that fuses device compass orientation (when stationary) with GPS travel course (when driving).
• Judge storm proximity accurately at any zoom level with true geodesic concentric rings at 1 mi, 2.5 mi, and 5 mi.

Offline Maps & Interactive Home-Screen Widget
• Pre-download basemaps and static OGC reference layers by viewport and zoom range to stay oriented through rural cellular dead zones.
• Place a resizable Jetpack Glance map widget on your home screen with pan/zoom buttons, GPS follow toggle, and 1-tap EDR point identify.

Diagnostics & Portability
• Inspect active network transport (5G, Wi-Fi, VPN/Tailscale, and Offline), HTTP latency, metered-network guardrails, and per-layer cache hit rates.
• Export and import your OGC servers, layer presets, and unit preferences as sanitized portable JSON.

Independent App & Safety Notice: GeoSweep is an independent app and is not affiliated with, endorsed by, or an official app of NOAA, NWS, NASA, OpenStreetMap, or any government agency. Never interact with your phone while driving. Radar and satellite feeds may lag real-time conditions and are not a substitute for official government weather warnings.
```

### Category, Store Tags, & Policy URLs

- **Primary Category:** `Weather`
- **Recommended Store Tags (5 max):** `Weather`, `Radar`, `Maps`, `Navigation`, `Tools`
- **Website:** `https://geosweep.app/`
- **Support Email:** `support@geosweep.app`
- **Canonical Privacy Policy URL:** `https://geosweep.app/privacy.html` (aligned across [`site/privacy.html`](../../site/privacy.html), [`site/sitemap.xml`](../../site/sitemap.xml), and Play Console)
- **Terms & Safety URL:** `https://geosweep.app/terms.html`

### Screenshot Alt-Text Templates (`<= 140 chars` each — Capture Pending External Execution)

Upload **24-bit PNG or JPEG** captures with **no alpha channel and no device frames** (`1080 × 1920` portrait phone/widget; `1920 × 1080` or `1280 × 720` generic DHU without OEM car logos). Do not use concept diagrams from [`library/03-android-engineering/visual-assets/`](../../library/03-android-engineering/visual-assets/) as screenshots.

| Slot | Surface | Status | Play Console Alt Text (`<= 140 chars`) | Char Count |
| :---: | :--- | :--- | :--- | :---: |
| **1** | Phone (Dark) | Pending external execution | `Dark mode map showing live weather radar over concentric 1 mi, 2.5 mi, and 5 mi range rings with a blue GPS heading arrow.` | 122 |
| **2** | Android Auto (DHU) | Pending external execution | `Generic Android Auto display showing GeoSweep live radar overlay with Identify and Play 6h action buttons.` | 106 |
| **3** | Phone (Playback) | Pending external execution | `Map playing a 6-hour radar loop with a bottom-left date stamp and moving-dot timeline indicator.` | 96 |
| **4** | Phone (EDR) | Pending external execution | `Phone map with bottom telemetry card displaying temperature, wind speed, and precipitation from OGC API - EDR.` | 110 |
| **5** | Phone Home Screen | Pending external execution | `Android home screen showing a resized GeoSweep live radar widget with directional pan, zoom, and Identify buttons.` | 114 |
| **6** | Phone (Offline/Diagnostics) | Pending external execution | `Offline map region download sheet and network diagnostics showing active transport, latency, and per-layer cache size.` | 118 |

### Staged Post-Launch Play Store A/B Experiments (`Pending external execution`)

Run sequentially for 7–14 days per experiment after organic install traffic stabilizes, optimizing for retained first-time installers:

| ID | Variable Tested | Control (A) | Variant (B) | Status |
| :--- | :--- | :--- | :--- | :--- |
| **`AB-01`** | App Icon | 6-band Supercell v2 emblem (`#090F1A` canvas) | High-legibility cyan radar sweep emblem without dense inner storm bands | Pending external execution |
| **`AB-02`** | Opening Screenshot (Slot 1) | Dark phone radar + `1 / 2.5 / 5 mi` range rings | Generic Android Auto DHU split-screen coexistence capture | Pending external execution |
| **`AB-03`** | Short Description | `Ad-free radar, 6-hour loops, and range rings for phone, widget, and Auto.` (74/80) | `Ad-free OGC radar, clouds, and 6h loops on phone, widget, and Android Auto.` (75/80) | Pending external execution |

---

## 3. Play Console compliance, QA, and operations packs

Use the dedicated operational and compliance packs under `docs/`:

- **Play Console Declarations:** [`play-console-declarations-pack.md`](play-console-declarations-pack.md) — complete Data Safety answers, `ACCESS_FINE_LOCATION` (Jan 27, 2027) justification, `FOREGROUND_SERVICE_LOCATION` review script, Android Auto form-factor opt-in checklist, and IARC / Non-Gov / No-Ads / Trader declarations (`Pending external execution`).
- **QA Verification Matrix:** [`QA_TEST_MATRIX.csv`](../QA_TEST_MATRIX.csv) — all 30 rows (`QA-01`–`QA-28`, incl. `QA-06b`, `QA-19a`/`QA-19b`), reconciled on Phone/Widget-only Pixel XL (`QA-05`), `>= 10 min` server-clock stale lag (`QA-07`), Android Keystore AES-GCM + backup exclusions (`QA-16`), and Park-only Android Auto animation gated at `> 0.5 m/s` (`QA-19`).
- **Closed Beta & Production Access Packs (`Pending external execution`):**
  - [`closed-beta-tracker.md`](closed-beta-tracker.md) — 14-day / 12-tester (16–20 recruited buffer) closed-test tracker and Day 1–14 mission schedule.
  - [`tester-feedback-log.md`](tester-feedback-log.md) — structured defect and tester feedback log (`v1.0.0-beta1` → `v1.0.1` → `v1.0.2-rc1`).
  - [`play-production-access-submission.md`](play-production-access-submission.md) — Play Console Production Access questionnaire draft.
- **Operator & Maintenance Runbooks:**
  - [`self-hosting-ogc.md`](../guides/self-hosting-ogc.md) — `WebMercatorQuad` `{z}/{y}/{x}`, `CRS84` `POINT(lon lat)`, `f=json`, HTTPS/Tailscale, and Keystore auth headers.
  - [`maintenance-runbook.md`](../operations/maintenance-runbook.md) — quarterly endpoint, SDK/16 KB ABI, Play Vitals (`>= 99.5%` crash-free, `< 0.47%` ANR), and legal/web validation cadence.
  - [`cost-and-scaling-runbook.md`](../operations/cost-and-scaling-runbook.md) — v1.1 roadmap boundaries and Tier 0 / Tier 1 / Tier 2 hosting cost thresholds.

---

## 4. Blocking release gates (`Pending external execution`)

Do **not** capture store screenshots, publish promo videos, or submit to Production until the blocking runtime and compliance gates in [`implementation-status.md`](../implementation-status.md) and [`QA_TEST_MATRIX.csv`](../QA_TEST_MATRIX.csv) pass:

| Gate | QA IDs | Current status & required verification |
| :--- | :--- | :--- |
| **Live Android Auto DHU / head unit** | `QA-17`–`QA-21` | **Pending external execution.** `GeoAuto_API_35` ships only `AndroidAutoStubPrebuilt`; test on a Play-enabled emulator or physical phone with full `com.google.android.projection.gearhead`, verify passive coexistence (`RoutingInfo` clean), and verify Park-only playback gating (`> 0.5 m/s`). |
| **Offline region downloads & cutover** | `QA-12`, `QA-13` | **Pending external execution.** Verify numeric `127.0.0.1` loopback offline download reaches `100%`, pauses/resumes cleanly, and renders in Airplane Mode. |
| **IEM N0Q 6-hour radar playback** | `QA-06`, `QA-07` | **Unit-test verified only.** Visually verify live 2-hour and 1/3/6-hour archive tile rendering, scrubbing, and `>= 10 min` server-clock `STALE` badge on hardware. |
| **OGC API - EDR & authenticated endpoints** | `QA-09`, `QA-16` | **Upstream / credential verification pending.** Verify live `NwsPointTelemetryClient` (`api.weather.gov` primary), direct `OpenMeteoTelemetryClient` (`api.open-meteo.com/v1/forecast` non-US & 404/5xx fallback), and custom EDR handling (`HTTP 200`, `429` backoff, `500` retry UX), plus live Bearer/API-key request headers against a credentialed server. |
| **Physical GNSS & compass sensors** | `QA-10`, `QA-11` | **Pending external execution.** Validate stationary compass vs. `>= 2.0 m/s` driving course transitions and `1 / 2.5 / 5 mi` rings on physical hardware. |
| **R8 `.aab`, 16 KB alignment, Glance widget, & web deployment** | `QA-22`–`QA-28` | **Pending external execution.** Validate signed `:app:bundlePlayRelease`, verify `0x4000` ELF alignment, test multi-widget/resizing on Pixel Launcher and One UI, deploy `geosweep.app` over HTTPS with real `assetlinks.json` fingerprints, and complete Play Console declarations + 14-day Closed Beta. |
