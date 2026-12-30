# GeoSweep Privacy Policy

**Effective Date:** December 23, 2026  
**Website:** [https://geosweep.app/](https://geosweep.app/)  
**Contact:** [support@geosweep.app](mailto:support@geosweep.app)  
**HTML Version:** [`site/privacy.html`](site/privacy.html)

GeoSweep ("the App") is built for real-time Earth observation, weather radar, and open geospatial telemetry across Android 8.0+ (API 26+), home-screen widgets, and Android Auto. GeoSweep is designed to keep your location and configuration under your control—with **zero third-party advertising SDKs, zero analytics SDKs, no location data brokers, and no user tracking profiles**.

> **Local-First Summary:** GeoSweep operates no user accounts and collects no telemetry on GeoSweep-operated servers. GPS coordinates stay on-device except for direct tile or **OGC API - Environmental Data Retrieval (OGC API - EDR)** requests sent to endpoints you choose to use or configure.

---

## 1. Information the App Accesses

- **Precise & Approximate Location (GPS):** Used strictly on-device to center the map, fuse your directional heading arrow, draw concentric geodesic range rings (`1 mi, 2.5 mi, and 5 mi`), and—when you trigger **Identify**—query your configured **OGC API - EDR** endpoint at `POINT(lon lat)` in `CRS84`. The last valid fix is cached locally in app-private storage (`geosweep_last_location.xml`, excluded from cloud and device-transfer backups) solely so the map opens near your area on relaunch without flashing a fallback coordinate. Your coordinates are never sold. By default, explicit Identify requests use an approximate US coverage boundary to select NOAA/NWS (`api.weather.gov`); points outside it go directly to Open-Meteo (`api.open-meteo.com`, rounded to `0.01°`). NOAA/NWS HTTP 404, 5xx, or empty results also trigger Open-Meteo; An HTTP 429 or offline error from the initial NOAA/NWS request does not. Border points may be classified incorrectly. The catalog can select Open-Meteo directly for the current session. Point responses are marked `no-store` and bypass the local disk cache. Provider request logs are subject to their respective retention policies.
- **Device Sensors (Rotation Vector / Compass):** Read locally on-device to orient the directional heading arrow while stationary. Sensor readings never leave your device.
- **Configuration & Optional Private Credentials:** Saved **OGC API - Tiles** and **OGC API - EDR** endpoints, layer presets, unit preferences, and offline regions stay locally on your device. Applied endpoint and layer configurations, along with optional private OGC credentials (API keys or Bearer tokens), are encrypted locally using **Android Keystore (AES-GCM)**. Credentials are transmitted only to the matching HTTPS origin you configured.
- **Sanitized Portable Config Export:** When you export configuration via **Export Config JSON** in the About sheet or via Android's Storage Access Framework, the generated `PortableConfig` JSON strips stored credentials, authorization headers, and URL query parameters or fragments. Exported data is written only to your clipboard or the destination you explicitly choose.
- **Diagnostics & Optional Drive Track Logging:** In-app HTTP and OGC API - EDR diagnostics stay in volatile memory unless you explicitly choose **Export Redacted Log**. Optional local `.geojsonl` drive track logging is **off by default**; if you opt in from **Settings & About → Local Drive-Track Logging**, track files are written only to app-private storage on your device, can be erased at any time in-app via **Delete All Tracks**, and are excluded from Android cloud and device-transfer backups ([`backup_rules.xml`](app/src/main/res/xml/backup_rules.xml) and [`data_extraction_rules.xml`](app/src/main/res/xml/data_extraction_rules.xml)) alongside encrypted credentials and OGC configuration stores.
- **QR Configuration Import (No Camera Permission):** GeoSweep does **not** request or declare `CAMERA` permission. If you tap **Scan QR** on the **Custom OGC Server** screen, GeoSweep attempts to delegate to an installed external QR scanner app (with a manual paste fallback). GeoSweep never accesses, captures, stores, or transmits camera frames or photos.

---

## 2. Data Safety Summary (Local-First)

| Data Type | Processed by GeoSweep? | Sent to Third Parties? | Purpose |
| --- | --- | --- | --- |
| **Precise Location** | Processed on-device (ephemeral); optional `.geojsonl` drive track logging is off by default | Sent directly to NOAA/NWS (`api.weather.gov`), Open-Meteo (`api.open-meteo.com`, rounded to `0.01°`), or your configured OGC/tile provider on explicit Identify | Map centering, heading fusion, `1 mi, 2.5 mi, and 5 mi` range rings, and point telemetry / OGC API - EDR queries |
| **Personal Info / Contacts / Photos** | No | No | Not accessed |
| **Analytics / Advertising IDs** | No | No | Zero ad, analytics, or tracking SDKs included |

---

## 3. Data Retention & Deletion

GeoSweep does not operate cloud user accounts or store location history on GeoSweep-operated servers. You can remove optional local `.geojsonl` drive tracks directly inside the app under **Settings & About → Delete All Tracks**, delete downloaded offline map regions in **Offline Basemaps**, or remove all local data—including tile caches, saved servers, and Android Keystore-encrypted credentials and configurations—at any time by clearing app storage in Android Settings or uninstalling GeoSweep.

---

## 4. Third-Party & User-Configured Servers

When GeoSweep fetches basemap tiles, weather radar, satellite products, or OGC API - EDR telemetry from public providers (such as OpenFreeMap, VersaTiles, OpenStreetMap contributors, NOAA/NWS, ECCC MSC GeoMet, Open-Meteo, or Iowa Environmental Mesonet) or self-hosted servers you configure (such as `pygeoapi`), those direct HTTP requests are governed by the respective server operator's privacy policy.

---

## 5. Website Privacy (`geosweep.app`)

The public documentation website at [https://geosweep.app/](https://geosweep.app/) sets **zero browser cookies** and uses cookie-free Cloudflare Web Analytics strictly for aggregate page-view and performance metrics, without cross-site tracking, advertising pixels, or device fingerprinting. If you explicitly click **Run Live Endpoint Check** on `status.html` or **Launch Live Radar Preview** on the homepage, your browser loads MapLibre GL JS from `unpkg.com` (for the live preview) and connects directly to third-party providers (OpenFreeMap, VersaTiles, Iowa Environmental Mesonet, NOAA/NWS, and ECCC MSC GeoMet) under their respective privacy policies.

---

## 6. Children's Privacy & Contact

GeoSweep is a general-audience geospatial utility and does not knowingly collect personal information from children under 13. Questions about this Privacy Policy may be directed to [support@geosweep.app](mailto:support@geosweep.app).
