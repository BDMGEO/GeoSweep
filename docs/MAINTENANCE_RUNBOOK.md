# GeoSweep Maintenance & Operations Runbook

This runbook defines the recurring operational checks required to keep **GeoSweep** (`app.geosweep`, Android 8.0+ / API 26+, `targetSdk = 36`) healthy across upstream OGC feeds, Android SDK/ABI requirements, Google Play Vitals, and static web compliance.

---

## 1. Quarterly Public Endpoint & Catalog Audit

Run every quarter (and immediately upon broken-feed reports via `support@geosweep.app`):

1. **Basemap Providers:**
   - Verify primary `OpenFreeMap` style URLs (`https://tiles.openfreemap.org/styles/dark`, `https://tiles.openfreemap.org/styles/liberty`) return valid MapLibre style JSON and tiles over HTTPS.
   - Verify fallback basemap style availability (for example, VersaTiles) if configured in catalog failover.
2. **Meteorological & OGC Feeds:**
   - Verify Iowa Environmental Mesonet (IEM) NEXRAD N0Q (`iem-nexrad-n0q`) and GOES-East (`iem-goes-east-ir`) endpoints return live 5-minute / 10-minute frames without excessive HTTP 429/503 throttling.
   - Verify NASA SatCORPS freshness endpoint (`/api/zarr/api/datastores/gcc_geo_leo/freshness`) and `gcc_geo_leo_spatial` `{z}/{y}/{x}` tile rendering.
   - Verify the default **NOAA/NWS Point Telemetry** path (`https://api.weather.gov/points/{lat},{lon}` + `https://edr.geosweep.app/collections/surface-weather` global / 404 CoverageJSON fallback) and any configured custom **OGC API - EDR** endpoint returning HTTP `200` `CoverageJSON` for `CRS84 POINT(lon lat)` with `f=json` (do **not** rely blindly on public `demo.pygeoapi.io` collections without live verification).
3. **Catalog Re-Signing & Compatibility Gate:**
   - Ensure [`app/src/main/assets/default_ogc_catalog.json`](../app/src/main/assets/default_ogc_catalog.json) remains UTF-8 **without a BOM**.
   - Re-sign remote catalog JSON + `.sig` via `sign_ogc_catalog.py` whenever presets change, verify `ETag` headers and `< 512 KiB` size, and update `minSupportedAppVersion` if older app versions encounter breaking upstream changes.

---

## 2. Quarterly SDK, Dependency, & 16 KB ABI Cadence

| Check | Frequency | Verification Command / Target |
| :--- | :--- | :--- |
| **Build, Unit Tests, & Release Lint** | Every PR & quarterly release | `./gradlew :app:testPlayDebugUnitTest :app:testSideloadDebugUnitTest :app:lintVitalPlayRelease` |
| **Signed Release Bundle (`.aab`)** | Every release candidate | `./gradlew :app:clean :app:bundlePlayRelease :app:assemblePlayRelease :app:assembleSideloadRelease` and `jarsigner -verify -verbose -certs` |
| **16 KB ELF Page Alignment** | Every MapLibre / NDK dependency bump (mandatory Play deadline Feb 1, 2027) | Extract `base/lib/arm64-v8a/*.so` from `.aab` and inspect `LOAD` & `GNU_RELRO` alignment (`0x4000`) via `llvm-readelf -Wl` |
| **Target SDK Annual Policy Review** | Q2/Q3 annually | Confirm `compileSdk` / `targetSdk` (`36`+) meets Google Play annual deadlines (August 31) and Android Auto Car App Library compatibility (`1.7.0`+) |
| **Security & Backup Hygiene** | Every manifest / storage change | Confirm `network_security_config.xml` has `cleartextTrafficPermitted="false"` externally (`includeSubdomains="false"` on loopback), `ogc_credentials.xml` and `drive_tracks/` are excluded in [`backup_rules.xml`](../app/src/main/res/xml/backup_rules.xml) and [`data_extraction_rules.xml`](../app/src/main/res/xml/data_extraction_rules.xml), and no secrets exist in Git |

---

## 3. Google Play Vitals & Support Triage

- **Vitals Thresholds (Check weekly during rollouts, monthly steady-state):**
  - **User-perceived crash rate:** keep crash-free sessions `>= 99.5%` (well below Google Play bad-behavior threshold).
  - **User-perceived ANR rate:** keep `< 0.47%` across phone, Glance widget (`WorkManager`), and Android Auto (`GeoCarAppService`).
- **Support Inbox (`support@geosweep.app`) & GitHub Issues Triage:**
  - Request device model, Android API level, active transport (`Wi-Fi`, `5G`, `Tailscale/VPN`, `Offline`), simulated vs. physical GNSS, and **Copy Sanitized Diagnostics** output (never ask users for API keys or Bearer tokens).
  - If users report repeated startup failures, guide them through [`SafeModeRecoveryScreen`](architecture.md) actions (*Clear Live Cache*, *Reset to Default Layers*, *Copy Sanitized Diagnostics*, *Restart Normally*).
  - If users report upstream `429`/`503` blocks, inspect `FairUseBackoffInterceptor` cooldown telemetry and adjust catalog `rateLimitPolicy` if needed.

---

## 4. Website, App Links, & Legal Hygiene

- **Static Site Validation:** Run `python tools/validate_site.py` on every edit to [`site/`](../site/) or [`docs/`](README.md) (`errors=0` required).
- **Live Endpoint Checks (Post-Deployment):**
  - Confirm `https://geosweep.app/`, `https://geosweep.app/privacy.html`, `https://geosweep.app/terms.html`, `https://geosweep.app/open/`, and `https://geosweep.app/.well-known/assetlinks.json` return `HTTP/2 200` over valid TLS.
  - Re-verify `assetlinks.json` SHA-256 fingerprints whenever rotating an upload key or enrolling a new signing certificate.
- **Privacy & Terms Audit:** Review [`site/privacy.html`](../site/privacy.html), [`site/terms.html`](../site/terms.html), and [`PLAY_CONSOLE_DECLARATIONS_PACK.md`](PLAY_CONSOLE_DECLARATIONS_PACK.md) before adding any new permission, SDK, or off-device data endpoint.

---

## 5. Emergency Rollback & Remote Catalog Kill-Switch

If an upstream meteorological feed breaks or the Cloudflare EDR Worker (`edr.geosweep.app`) regresses after a deployment:

1. **Rollback Cloudflare EDR Bridge Worker (`edr.geosweep.app`):**
   ```powershell
   cd workers/edr-bridge
   wrangler deployments list
   wrangler rollback <DEPLOYMENT_ID>
   ```
   Verify live CoverageJSON responses immediately for both CONUS and non-US coordinates (`POINT(-75.5602 39.0707)` and `POINT(2.3522 48.8566)` with `f=json`).
2. **Remote Signed Catalog Kill-Switch / Preset Disable:**
   - Update the remote catalog JSON (for example, set `enabledByDefault: false` on a broken preset or bump `minSupportedAppVersion` if older builds must reject a broken schema), ensuring UTF-8 **without** a BOM.
   - Re-sign the catalog and detached `.sig` with `tools/sign_ogc_catalog.py` and upload both artifacts over HTTPS (`< 512 KiB`, valid `ETag`).
   - API 33+ clients automatically verify the Ed25519 signature on next refresh; invalid or tampered catalogs fail closed to the bundled `app/src/main/assets/default_ogc_catalog.json`.
