# GeoSweep Privacy Policy

**Effective Date:** January 1, 2027

**Website:** [https://geosweep.app/](https://geosweep.app/)  
**Contact:** [support@geosweep.app](mailto:support@geosweep.app)  
**HTML Version:** [`site/privacy.html`](site/privacy.html) (also available at [geosweep.app/privacy](https://geosweep.app/privacy))

GeoSweep includes a native Android app for Android 8.0+ (API 26+), home-screen widgets, and Android Auto, plus a no-download browser web app at [geosweep.app/app/](https://geosweep.app/app/). GeoSweep is designed to keep your location and configuration under your control—with **zero third-party advertising SDKs, zero analytics SDKs, no location data brokers, and no user tracking profiles**.

> **Local-First Summary:** GeoSweep operates no user accounts and collects no telemetry on GeoSweep-operated servers. GPS coordinates stay on-device except for direct tile or **OGC API - Environmental Data Retrieval (OGC API - EDR)** requests sent to endpoints you choose to use or configure.

---

## 1. Information the App Accesses

- **Precise & Approximate Location (GPS):** Used strictly on-device to center the map, fuse your directional heading arrow, draw concentric geodesic range rings (`1 mi, 2.5 mi, and 5 mi`), and—when you trigger **Identify**—query your configured **OGC API - EDR** endpoint at `POINT(lon lat)` in `CRS84`. The last valid fix is cached locally in app-private storage (`geosweep_last_location.xml`, excluded from cloud and device-transfer backups) solely so the map opens near your area on relaunch without flashing a fallback coordinate. Your coordinates are never sold. In v1.1.2, explicit Identify sends a point to your configured in-extent HTTPS collection or, within the approximate US boundary, to NOAA/NWS. Unsupported points stay local. Responses bypass the disk cache. The published v1.0.1 APK can send coordinates rounded to 0.01° to Open-Meteo outside US coverage or after a failed NWS lookup. Provider logs are subject to the operator’s retention policy.
- **Device Sensors (Rotation Vector / Compass):** Read locally on-device to orient the directional heading arrow while stationary. Sensor readings never leave your device.
- **Configuration & Optional Private Credentials:** Saved **OGC API - Tiles** and **OGC API - EDR** endpoints, layer presets, unit preferences, and offline regions stay locally on your device. Applied endpoint and layer configurations, along with optional private OGC credentials (API keys or Bearer tokens), are encrypted locally using **Android Keystore (AES-GCM)**. Credentials are transmitted only to the matching HTTPS origin you configured.
- **Sanitized Portable Config Export:** When you export configuration via **Export Config JSON** in the About sheet or via Android's Storage Access Framework, the generated `PortableConfig` JSON strips stored credentials, authorization headers, and URL query parameters or fragments. Exported data is written only to your clipboard or the destination you explicitly choose.
- **Diagnostics & Optional Drive Track Logging:** In-app HTTP and OGC API - EDR diagnostics stay in volatile memory unless you explicitly choose **Export Redacted Log**. Optional local `.geojsonl` drive track logging is **off by default**; if you opt in from **Settings & About → Local Drive-Track Logging**, track files are written only to app-private storage on your device, can be erased at any time in-app via **Delete All Tracks**, and are excluded from Android cloud and device-transfer backups ([`backup_rules.xml`](app/src/main/res/xml/backup_rules.xml) and [`data_extraction_rules.xml`](app/src/main/res/xml/data_extraction_rules.xml)) alongside encrypted credentials and OGC configuration stores.
- **QR Configuration Import (No Camera Permission):** GeoSweep does **not** request or declare `CAMERA` permission. If you tap **Scan QR** on the **Custom OGC Server** screen, GeoSweep attempts to delegate to an installed external QR scanner app (with a manual paste fallback). GeoSweep never accesses, captures, stores, or transmits camera frames or photos.

---

## 2. Data Safety Summary (Local-First)

| Data Type | Processed by GeoSweep? | Sent to Third Parties? | Purpose |
| --- | --- | --- | --- |
| **Precise Location** | Processed on-device (ephemeral); optional `.geojsonl` drive track logging is off by default | Sent directly to NOAA/NWS (`api.weather.gov`), Open-Meteo (v1.0.1 only), or your configured OGC/tile provider on explicit Identify | Map centering, heading fusion, `1 mi, 2.5 mi, and 5 mi` range rings, and point telemetry / OGC API - EDR queries |
| **Personal Info / Contacts / Photos** | No | No | Not accessed |
| **Analytics / Advertising IDs** | No | No | Zero ad, analytics, or tracking SDKs included |

---

## 3. Data Retention & Deletion

GeoSweep does not operate cloud user accounts or store location history on GeoSweep-operated servers. You can remove optional local `.geojsonl` drive tracks directly inside the app under **Settings & About → Delete All Tracks**, delete downloaded offline map regions in **Offline Basemaps**, or remove all local data—including tile caches, saved servers, and Android Keystore-encrypted credentials and configurations—at any time by clearing app storage in Android Settings or uninstalling GeoSweep.

---

## 4. Third-Party & User-Configured Servers

When GeoSweep fetches basemap tiles, weather radar, satellite products, or OGC API - EDR telemetry from public providers (such as OpenFreeMap, OpenStreetMap contributors, NOAA/NWS, ECCC MSC GeoMet, Open-Meteo (v1.0.1 only), or Iowa Environmental Mesonet) or self-hosted servers you configure (such as `pygeoapi`), those direct HTTP requests are governed by the respective server operator's privacy policy.

---

In v1.1.2, the optional fallback style and remote PMTiles host receive direct resource requests that can reveal the viewed area and IP address. Imported archives remain in app-private storage excluded from backup. Changing archive sources removes the previous private copy. GNSS satellite counts and signal measurements are displayed locally in Diagnostics.

## 5. Browser App Privacy (`geosweep.app/app/`)

The browser web app is available at [geosweep.app/app/](https://geosweep.app/app/). Browser location access requires user permission and browser support. Location is used for map centering, heading, and optional drive-track recording; recording is off until the user starts it. Saved tracks are held in browser-local storage and can be exported or deleted in the app. Browser data is separate from Android app storage.

Browser preferences and custom service definitions are stored locally. Optional credentials can remain in tab memory or be encrypted with Web Crypto AES-GCM and stored in IndexedDB. This browser storage is controlled by the browser and is not Android Keystore storage. Saved offline regions contain basemap tiles in browser storage; radar and forecasts still require network access. Browser storage may be evicted unless persistent storage is granted.

Requests for basemap tiles, radar, NOAA/NWS Identify, and custom OGC services go directly from the browser to those providers. Providers receive the browser's IP address and requested map area or Identify point, as applicable, and apply their own privacy policies. Custom services must support browser CORS. The browser app does not send location or diagnostic reports to GeoSweep-operated servers by design.

## 6. Public Website Privacy (`geosweep.app`)

The public documentation website at [https://geosweep.app/](https://geosweep.app/) sets **zero browser cookies** and uses cookie-free Cloudflare Web Analytics strictly for aggregate page-view and performance metrics, without cross-site tracking, advertising pixels, or device fingerprinting. If you explicitly click **Run Live Endpoint Check** on `status.html` or **Launch Live Radar Preview** on the homepage, your browser loads MapLibre GL JS from `unpkg.com` (for the live preview) and connects directly to third-party providers (OpenFreeMap, Iowa Environmental Mesonet, NOAA/NWS, and ECCC MSC GeoMet) under their respective privacy policies. The browser app instead uses its vendored MapLibre GL JS runtime.

---

## 7. Children's Privacy & Contact

GeoSweep is a general-audience geospatial utility and does not knowingly collect personal information from children under 13. Questions about this Privacy Policy may be directed to [support@geosweep.app](mailto:support@geosweep.app).
