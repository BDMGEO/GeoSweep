# GeoSweep — Master Engineering, Brand, & Launch Merge Bridge

**Single-Pass Architectural Handoff & Consolidation Playbook: From Engineering Prototype to Production Release**

## 1. Purpose & Scope

This merge bridge establishes an unambiguous, definitive protocol to synthesize the raw GeoAutoMap engineering codebase (`com.geoauto.app`, API 35 baseline, 44 findings in `ENGINEERING_FINDINGS_AND_REMEDIATION_v2.md`) with the finalized GeoSweep production identity (`app.geosweep`, Supercell v2 iconography, Material 3 and Android Auto Design Tokens, Target SDK 36, and the comprehensive release deployment kit).

By strictly adhering to this playbook, an external coding agent or systems integrator can execute an end-to-end, single-pass consolidation without divergent architectural decisions, broken dependencies, or lingering transitional artifacts.

## 2. Ordered Consolidation Sequence (7-Step Merge Plan)

| Step | Milestone | Execution Target & Deliverables | Verification Criteria |
| --- | --- | --- | --- |
| 01 | Namespace & Target SDK Cutover | • Refactor namespace and applicationId to `app.geosweep`.<br>• Bump `compileSdk = 36` and `targetSdk = 36` (enforce `minSdk = 26`).<br>• Set `android:label="GeoSweep"` in root manifests.<br>• Update `widget_strings.xml` title string to `GeoSweep Live Map`.<br>• **Migration Note:** Export Config JSON prior to uninstalling legacy `com.geoauto.app` sideloads. | Clean build sync with zero references to `com.geoauto.app`. App installs under unified `app.geosweep` identifier. |
| 02 | Core Engineering & Module Hardening | • Execute all 44 remediation points from `ENGINEERING_FINDINGS_AND_REMEDIATION_v2.md`.<br>• Enforce lifecycle and concurrency mitigations D-01 through D-10.<br>• Resolve module integration issues G-01 through G-10 across Phone UI, Android Auto NavigationTemplate (passive coexistence), HomeScreenWidget-Module, and LocationHeadingAndRangeRings-Module. | All CoroutineScopes bind to lifecycle owners; zero background memory leaks or thread contention under DHU lifecycle shifts. |
| 03 | Brand Theme & Supercell v2 Iconography | • Ingest `Color.kt`, `Type.kt` (configured with tabular numerals `tnum`), `Shape.kt`, and `Theme.kt` (explicitly disable wallpaper Dynamic Color on map HUD overlays).<br>• Ingest `CarPalette.kt` featuring contrast-safe Android Auto CarColor pairings.<br>• Wire Supercell v2 adaptive foreground/background/monochrome vectors, 288dp splash vector, 24dp `ic_stat_geosweep` status bar icon, and 24dp AA ActionStrip icon assets. | Splash screens load without stretching. HUD overlays retain legibility across day/night modes on phone and head unit. |
| 04 | Starter OGC Catalog & First-Run Safety Modal | • Place `android-release-engineering/default_ogc_catalog.json` into `app/src/main/assets/` to ensure immediate, zero-auth access to NEXRAD composite radar, GOES-East IR, and public OGC API - EDR endpoints.<br>• Mount non-blocking, one-time “Safety & Live Data Notice” dialog (driving distraction warnings + weather latency notice).<br>• Wire About -> Open-Source Licenses screen (MapLibre BSD-2-Clause, OkHttp, AndroidX, Compose, Glance, Car App Library). | First app launch immediately paints live radar layer with zero config. Dismissing safety modal persists acknowledgement state. |
| 05 | Release Build Hardening & CI | • Copy `android-release-engineering/proguard-rules.pro` to `app/proguard-rules.pro`.<br>• Enable `minifyEnabled = true` and `shrinkResources = true` on release variant.<br>• Configure persistent `release.jks` signing for `assembleRelease` (local sideload) and `bundleRelease` (Google Play `.aab`).<br>• Deploy `android-release-engineering/android-ci.yml` into `.github/workflows/android-ci.yml`. | ProGuard mappings obfuscate proprietary logic while preserving MapLibre and Car App native hooks; CI builds cleanly. |
| 06 | Static Website & Legal Deployment | • Deploy `geosweep-website/` (`index.html`, `privacy.html`, `terms.html`, `styles.css`, `robots.txt`, `sitemap.xml`) to `https://geosweep.app`.<br>• Bind `web-and-social-graphics/` favicons, `site.webmanifest`, and `og-image-1200x630.png`.<br>• Generate `/.well-known/assetlinks.json` populated with both Play App Signing and local `release.jks` SHA-256 fingerprints.<br>• Enforce HTTPS and strict HSTS headers across all endpoints. | Domain returns 200 OK, SSL A+ validation, assetlinks verification passes for App Links, and legal policies resolve. |
| 07 | QA Verification & Submission | • Execute all 28 test cases documented in `android-release-engineering/QA_TEST_MATRIX.csv`.<br>• Test across Standard Pixel, Pixel XL / S22 Ultra, One UI and Pixel Launcher widget containers, and Android Auto DHU.<br>• Complete Play Console Declarations: Trader Status, Android Auto Form Factor Opt-in, Jan 27, 2027 ACCESS_FINE_LOCATION disclosure.<br>• Stage generic DHU screenshots/demo video and complete the 12-tester / 14-day closed testing track. | Zero test regressions; clean submission pipeline ready for Production Track review. |

## 3. Pre-Release Diagnostics & Privacy Guardrail

To maintain the project's zero-tracker privacy model, developers and coding agents are strictly prohibited from bundling Firebase Crashlytics, Google Analytics, Datadog, Sentry, or any third-party telemetry SDKs.

**Production Crash & ANR Telemetry:** Relies entirely on first-party Google Play Console Android Vitals via the native Android OS reporting framework.

**Beta & In-Field Triage:** Triage is handled through a localized, opt-in “Copy Diagnostic Summary” button situated within the in-app Settings / About screen. This action writes a scrubbed diagnostic state (memory budget, current OGC endpoint connectivity status, MapLibre cache metrics, and location permission state) straight to the system clipboard for user-initiated transmission.

## 4. Quick-Reference Asset Map

Collaborators and coding agents must source all finalized brand and operational collateral from the designated locations within the GeoSweep - Brand & Marketing Suite directory:

```text
GeoSweep - Brand & Marketing Suite/
├── svg-and-generator/
│   ├── geosweep-icon-master.svg
│   ├── adaptive-icon-layers/ (foreground.svg, background.svg, monochrome.svg)
│   └── generate-raster-drawables.sh
├── animated-logo/
│   ├── splash-animation.json (Lottie / Compose Vector)
│   └── vectors/
├── supercell-logo-examples/
│   ├── brand-lockups/ (horizontal, vertical, monochrome-dark, monochrome-light)
│   └── color-specifications.pdf
├── launch-seo-editorial-and-compliance/
│   ├── store-listing/ (title-desc-metadata.txt, promo-graphics-spec.md)
│   ├── play-console-declarations/ (location-permission-rationale.md, safety-notice.md)
│   └── editorial/ (press-kit.md, release-notes.md)
└── deployment-and-release-kit/
    ├── geosweep-website/ (index.html, privacy.html, terms.html, styles.css, robots.txt, sitemap.xml)
    ├── web-and-social-graphics/ (favicons, site.webmanifest, og-image-1200x630.png)
    └── android-release-engineering/
        ├── default_ogc_catalog.json
        ├── proguard-rules.pro
        ├── android-ci.yml
        └── QA_TEST_MATRIX.csv
```
