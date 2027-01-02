# GeoSweep Privacy Policy

**Effective Date:** January 1, 2027

**Website:** [https://geosweep.app/](https://geosweep.app/)  
**Contact:** [support@geosweep.app](mailto:support@geosweep.app)  
**HTML Version:** [`site/privacy.html`](site/privacy.html) (also available at [geosweep.app/privacy](https://geosweep.app/privacy))

GeoSweep includes a native Android app for Android 8.0+ (API 26+), home-screen widgets, and Android Auto, plus a no-download browser web app at [geosweep.app/app/](https://geosweep.app/app/). GeoSweep is designed to keep your location and configuration under your control—with **zero third-party advertising SDKs, zero analytics SDKs, no location data brokers, and no user tracking profiles**.

> **Local-First Summary:** GeoSweep operates no user accounts and collects no telemetry on GeoSweep-operated servers. Foreground location is permission-gated and used locally for the map. A point leaves the device when you explicitly run Identify or choose to include coordinates in a GNSS snapshot. Tile and imagery requests can reveal the viewed area to their provider.

---

## 1. Information the App Accesses

- **Location Permission and Use:** Android requests foreground fine and coarse location permission. You can grant approximate location, deny permission, or later change it in Android Settings; map browsing and radar playback remain available without a grant, while live location and GNSS diagnostics need fine location. GeoSweep does not request background location. A recent fix may be kept locally for map startup and is not sent to GeoSweep-operated servers. Heading sensors are processed on-device.
- **Explicit Coordinate Sharing:** Point Identify sends the selected point to the provider used for that request. The provider receives the coordinates and request metadata such as your IP address. Basemap, radar, and satellite tile requests go directly to their configured providers and can reveal the requested map area and IP address. See the Android-specific endpoint behavior in the [location and GNSS guide](docs/guides/gnss-and-location.md); provider-side retention is controlled by each operator.
- **Device Sensors (Rotation Vector / Compass):** Read locally on-device to orient the directional heading arrow while stationary. Sensor readings never leave your device.
- **Configuration & Optional Private Credentials:** Saved **OGC API - Tiles** and **OGC API - EDR** endpoints, layer presets, unit preferences, and offline regions stay locally on your device. Applied endpoint and layer configurations, along with optional private OGC credentials (API keys or Bearer tokens), are encrypted locally using **Android Keystore (AES-GCM)**. Credentials are transmitted only to the matching HTTPS origin you configured.
- **Sanitized Portable Config Export:** When you export configuration via **Export Config JSON** in the About sheet or via Android's Storage Access Framework, the generated `PortableConfig` JSON strips stored credentials, authorization headers, and URL query parameters or fragments. Exported data is written only to your clipboard or the destination you explicitly choose.
- **Diagnostics, GNSS, and Exports:** HTTP diagnostics are metadata-only, held in a bounded in-memory buffer, and omit headers and response bodies. The redacted log export copies to the clipboard or opens Android's share sheet only when you request it; sharing onward is controlled by the selected app. Redaction removes URL paths and query values, credentials, user paths, and WKT point coordinates, but review an export before sharing. The GNSS dashboard reads satellite status and, while Diagnostics is open with fine location and GPS enabled, may register raw-measurement and NMEA callbacks. This receiver data is used in the live dashboard; the default GNSS snapshot is a limited summary that excludes NMEA and coordinates. **Include Coordinates Once** adds the current fix to the next copy or JSON export only. A saved snapshot is written only to a destination you pick. Viewing NMEA shows coordinate fields withheld. **Clear Aiding Data** asks Android's receiver to discard satellite assistance for all apps; device support varies and the next fix may take longer. These dashboard actions do not upload GNSS data to GeoSweep.
- **Optional Drive Track Logging:** Local `.geojsonl` drive-track logging is **off by default**. If you opt in from **Settings & About → Local Drive-Track Logging**, track files are written to app-private storage, can be erased in-app with **Delete All Tracks**, and are excluded from Android cloud and device-transfer backups.
- **QR Configuration Import (No Camera Permission):** GeoSweep does **not** request or declare `CAMERA` permission. If you tap **Scan QR** on the **Custom OGC Server** screen, GeoSweep attempts to delegate to an installed external QR scanner app (with a manual paste fallback). GeoSweep never accesses, captures, stores, or transmits camera frames or photos.

---

## 2. Data Safety Summary (Local-First)

| Data Type | Processed by GeoSweep? | Sent to Third Parties? | Purpose |
| --- | --- | --- | --- |
| **Location and GNSS** | Foreground location and live receiver diagnostics are processed on-device; optional track logging is off by default | Identify sends the selected point to its provider; tile requests reveal requested map areas. GNSS snapshots include coordinates only after a separate one-time choice | Map centering, heading, satellite and signal diagnostics, and user-requested Identify |
| **Personal Info / Contacts / Photos** | No | No | Not accessed |
| **Analytics / Advertising IDs** | No | No | Zero ad, analytics, or tracking SDKs included |

---

## 3. Data Retention & Deletion

GeoSweep does not operate cloud user accounts or store location history on GeoSweep-operated servers. You can remove optional local `.geojsonl` drive tracks directly inside the app under **Settings & About → Delete All Tracks**, delete downloaded offline map regions in **Offline Basemaps**, or remove all local data—including tile caches, saved servers, and Android Keystore-encrypted credentials and configurations—at any time by clearing app storage in Android Settings or uninstalling GeoSweep.

---

## 4. Third-Party & User-Configured Servers

When GeoSweep fetches basemap tiles, weather radar, satellite products, or OGC API - EDR telemetry from public providers (such as OpenFreeMap, OpenStreetMap contributors, NOAA/NWS, ECCC MSC GeoMet, Open-Meteo (v1.0.1 only), or Iowa Environmental Mesonet) or self-hosted servers you configure (such as `pygeoapi`), those direct HTTP requests are governed by the respective server operator's privacy policy.

---

GNSS satellite counts, signal measurements, raw receiver summaries, and coordinate-withheld NMEA are displayed locally in Diagnostics while their callbacks are active. The dashboard itself does not send this data to a network provider. Snapshot export is user-initiated, and coordinate inclusion requires a separate one-time choice. For details and troubleshooting, see [GNSS and Location](docs/guides/gnss-and-location.md).

## 5. Browser App Privacy (`geosweep.app/app/`)

The browser web app is available at [geosweep.app/app/](https://geosweep.app/app/). Browser location access requires user permission and browser support. Location is used for map centering, heading, and optional drive-track recording; recording is off until the user starts it. Saved tracks are held in browser-local storage and can be exported or deleted in the app. Browser data is separate from Android app storage.

Browser preferences and custom service definitions are stored locally. Optional credentials can remain in tab memory or be encrypted with Web Crypto AES-GCM and stored in IndexedDB. This browser storage is controlled by the browser and is not Android Keystore storage. Saved offline regions contain basemap tiles in browser storage; radar and forecasts still require network access. Browser storage may be evicted unless persistent storage is granted.

Requests for basemap tiles, radar, NOAA/NWS Identify, and custom OGC services go directly from the browser to those providers. Providers receive the browser's IP address and requested map area or Identify point, as applicable, and apply their own privacy policies. Custom services must support browser CORS. The browser app does not send location or diagnostic reports to GeoSweep-operated servers by design.

## 6. Public Website Privacy (`geosweep.app`)

The public documentation website at [https://geosweep.app/](https://geosweep.app/) sets **zero browser cookies** and uses cookie-free Cloudflare Web Analytics strictly for aggregate page-view and performance metrics, without cross-site tracking, advertising pixels, or device fingerprinting. If you explicitly click **Run Live Endpoint Check** on `status.html` or **Launch Live Radar Preview** on the homepage, your browser loads MapLibre GL JS from `unpkg.com` (for the live preview) and connects directly to third-party providers (OpenFreeMap, Iowa Environmental Mesonet, NOAA/NWS, and ECCC MSC GeoMet) under their respective privacy policies. The browser app instead uses its vendored MapLibre GL JS runtime.

---

## 7. Children's Privacy & Contact

GeoSweep is a general-audience geospatial utility and does not knowingly collect personal information from children under 13. Questions about this Privacy Policy may be directed to [support@geosweep.app](mailto:support@geosweep.app).
