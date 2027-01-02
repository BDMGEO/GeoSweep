# GeoSweep Maintenance & Operations Runbook

This runbook defines the recurring operational checks required to keep **GeoSweep** (`app.geosweep`, Android 8.0+ / API 26+, `targetSdk = 36`) healthy across upstream OGC feeds, Android SDK/ABI requirements, and static web compliance. Google Play Vitals and Play deadlines apply only if the deferred Play track is pursued.

---

## 1. Quarterly Public Endpoint & Catalog Audit

Run every quarter (and immediately upon broken-feed reports via `support@geosweep.app`):

1. **Basemap Providers:**
   - Verify primary `OpenFreeMap` style URLs (`https://tiles.openfreemap.org/styles/dark`, `https://tiles.openfreemap.org/styles/liberty`) return valid MapLibre style JSON and tiles over HTTPS.
   - Test the configured HTTPS fallback, a completed region, and the bundled boundaries map with the primary host unavailable.
2. **Meteorological & OGC Feeds:**
   - Verify Iowa Environmental Mesonet (IEM) NEXRAD N0Q (`iem-nexrad-n0q`) and GOES-East (`iem-goes-east-ir`) endpoints return live 5-minute / 10-minute frames without excessive HTTP 429/503 throttling.
   - Verify the default **NOAA/NWS Point Telemetry** path (`https://api.weather.gov/points/{lat},{lon}`), the local unsupported-region prompt, and any configured custom **OGC API - EDR** endpoint returning HTTP `200` `CoverageJSON` for `CRS84 POINT(lon lat)` with `f=json` (do **not** rely blindly on public `demo.pygeoapi.io` collections without live verification).
3. **Catalog Re-Signing & Compatibility Gate:**
   - Ensure [`app/src/main/assets/default_ogc_catalog.json`](../../app/src/main/assets/default_ogc_catalog.json) remains UTF-8 **without a BOM**.
   - Re-sign remote catalog JSON + `.sig` via `tools/release/sign_ogc_catalog.py` whenever presets change, verify `ETag` headers and `< 512 KiB` size, and update `minSupportedAppVersion` if older app versions encounter breaking upstream changes.

---

## 2. Quarterly SDK, Dependency, & 16 KB ABI Cadence

| Check | Frequency | Verification Command / Target |
| :--- | :--- | :--- |
| **Build, Unit Tests, & Release Lint** | Every PR & quarterly release | `./gradlew :app:testPlayDebugUnitTest :app:testSideloadDebugUnitTest :app:lintVitalPlayRelease` |
| **Signed Release Bundle (`.aab`)** | Only if Play distribution resumes | `./gradlew :app:clean :app:bundlePlayRelease :app:assemblePlayRelease :app:assembleSideloadRelease` and `jarsigner -verify -verbose -certs` |
| **16 KB ELF Page Alignment** | Every MapLibre / NDK dependency bump; Play deadline applies only if Play distribution resumes | Extract `base/lib/arm64-v8a/*.so` from `.aab` and inspect `LOAD` & `GNU_RELRO` alignment (`0x4000`) via `llvm-readelf -Wl` |
| **Target SDK Annual Policy Review** | Q2/Q3 annually for Android platform compatibility; Play deadlines apply only if Play distribution resumes | Confirm `compileSdk` / `targetSdk` (`36`+) meets Google Play annual deadlines (August 31) and Android Auto Car App Library compatibility (`1.8.0`+) |
| **Security & Backup Hygiene** | Every manifest / storage change | Confirm `network_security_config.xml` has `cleartextTrafficPermitted="false"` externally (`includeSubdomains="false"` on loopback), `ogc_credentials.xml` and `drive_tracks/` are excluded in [`backup_rules.xml`](../../app/src/main/res/xml/backup_rules.xml) and [`data_extraction_rules.xml`](../../app/src/main/res/xml/data_extraction_rules.xml), and no secrets exist in Git |

---

## 3. Optional Google Play Vitals & Support Triage

- **Play Vitals (only if Play distribution resumes; check weekly during rollouts and monthly in steady state):**
  - **User-perceived crash rate:** keep crash-free sessions `>= 99.5%` (well below Google Play bad-behavior threshold).
  - **User-perceived ANR rate:** keep `< 0.47%` across phone, Glance widget (`WorkManager`), and Android Auto (`GeoCarAppService`).
- **Support Inbox (`support@geosweep.app`) & GitHub Issues Triage:**
  - Request device model, Android API level, active transport (`Wi-Fi`, `5G`, `Tailscale/VPN`, `Offline`), simulated vs. physical GNSS, and **Export Redacted Log** or **Share Log** output (never ask users for API keys or Bearer tokens).
  - If users report repeated startup failures, guide them through [`SafeModeRecoveryScreen`](../architecture.md) actions (*Clear Ephemeral Tile Cache*, *Reset Catalog to Defaults*, *Export Crash Diagnostics*, *Restart GeoSweep*).
  - If users report upstream `429`/`503` blocks, inspect `FairUseBackoffInterceptor` cooldown telemetry and adjust catalog `rateLimitPolicy` if needed.

---

## 4. Website, App Links, & Legal Hygiene

- **Static Site Validation:** Run `python tools/checks/validate_site.py` on every edit to [`site/`](../../site/) or [`docs/`](../README.md) (`errors=0` required).
- **Live Endpoint Checks (Post-Deployment):**
  - Confirm `https://geosweep.app/`, `https://geosweep.app/privacy.html`, `https://geosweep.app/terms.html`, `https://geosweep.app/open/`, and `https://geosweep.app/.well-known/assetlinks.json` return `HTTP/2 200` over valid TLS.
  - Re-verify `assetlinks.json` SHA-256 fingerprints whenever rotating an upload key or enrolling a new signing certificate.
- **Privacy & Terms Audit:** Review [`site/privacy.html`](../../site/privacy.html), [`site/terms.html`](../../site/terms.html), and [`play-console-declarations-pack.md`](../play-track/play-console-declarations-pack.md) before adding any new permission, SDK, or off-device data endpoint.

---

## 5. Remote Catalog Kill-Switch

If an upstream meteorological feed breaks or a preset needs to be disabled quickly:

1. **Remote Signed Catalog Kill-Switch / Preset Disable:**
   - Update the remote catalog JSON (for example, set `enabledByDefault: false` on a broken preset or bump `minSupportedAppVersion` if older builds must reject a broken schema), ensuring UTF-8 **without** a BOM.
   - Re-sign the catalog and detached `.sig` with `tools/release/sign_ogc_catalog.py` and upload both artifacts over HTTPS (`< 512 KiB`, valid `ETag`).
   - API 33+ clients automatically verify the Ed25519 signature on next refresh; invalid or tampered catalogs fail closed to the bundled `app/src/main/assets/default_ogc_catalog.json`.

## 6. v1.1.2 Maintenance Mode

GeoSweep v1.1.2 (the Android sideload release and browser web app at `https://geosweep.app/app/`) is in maintenance mode. GeoRecipe, OGC API - EDR `/corridor`, vertical z-levels, GeoJSON / OGC API - Features, STAC / COG, and Google Play distribution are deferred without a delivery date. Report vulnerabilities through [private disclosure](../../SECURITY.md).

Maintenance work is limited to critical security fixes, upstream public-feed corrections (prefer signed remote catalog updates where they are sufficient), documentation corrections, and mandatory platform-registration updates. Preserve the evidence boundary: unit-test or emulator coverage does not establish physical-device, browser, or head-unit behavior.
