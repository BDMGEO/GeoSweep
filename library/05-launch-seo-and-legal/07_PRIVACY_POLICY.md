# GeoSweep Privacy Policy

> **Canonical live versions:** [`PRIVACY.md`](../../PRIVACY.md) and [`site/privacy.html`](../../site/privacy.html) are authoritative. This file is the library draft reference.

**Effective Date:** December 2026  
**Website:** `https://geosweep.app`  
**Contact:** `support@geosweep.app`

GeoSweep ("we", "our", or "the App") is built for real-time Earth observation, weather radar, and open geospatial telemetry. We designed GeoSweep to keep your location and configuration under your control—with **no third-party advertising SDKs, no location data brokers, and no user tracking profiles**.

---

## 1. Information the App Accesses

### A. Precise & Approximate Location (GPS)
* **How it is used:** GeoSweep accesses your device's location solely on-device to center the map, compute your heading arrow (fusing compass orientation and GPS course-over-ground), render concentric geodesic range rings (`1 mi`, `2.5 mi`, `5 mi`), and—when you explicitly trigger **Identify**—query your configured **OGC API - EDR** endpoint at that coordinate (`POINT(lon lat)`).
* **What is shared:** Your coordinates are **never** sold, shared with advertisers, or sent to GeoSweep servers. When you request map tiles or run an OGC API - EDR Identify query, your device sends standard HTTP tile coordinates or the queried point directly to the geospatial server(s) you have configured (such as public IEM (ISU) / NOAA NWS / OpenStreetMap servers or your own self-hosted OGC server). Those third-party or self-hosted servers are governed by their own privacy policies.

### B. Device Sensors (Compass / Rotation Vector)
* GeoSweep reads Android's on-device rotation vector sensor solely to orient the directional heading arrow while stationary. Sensor data never leaves your device.

### C. User Configuration & Optional Credentials
* Saved OGC server URLs, layer presets, unit preferences, and offline map regions are stored locally on your device.
* If you add private OGC API keys or Bearer tokens, GeoSweep encrypts them locally using Android Keystore (AES-GCM). Credentials are transmitted only to the matching server you configured over HTTPS.
* If you use **Export Config JSON**, the exported file is written only to the location you choose via Android's Storage Access Framework.

### D. Optional Drive Track Logging & Diagnostics
* In-app HTTP/EDR diagnostic logs stay in volatile memory on your device unless you explicitly tap **Copy / Share Log**.
* Optional `.geojson` drive track recording is off by default and saved strictly to local device storage if enabled.

---

## 2. Google Play Data Safety Alignment Summary

| Data Type | Collected by GeoSweep? | Shared with Third Parties? | Purpose |
| :--- | :---: | :---: | :--- |
| **Precise Location** | Processed on-device (ephemeral) | Sent only to user-configured OGC/tile servers when requested | App functionality (map centering, heading, range rings, OGC EDR queries) |
| **Personal Info / Contacts / Photos** | No | No | Not accessed |
| **Analytics / Advertising IDs** | No | No | No ad or tracking SDKs included |

---

## 3. Data Retention & Deletion
Because GeoSweep does not operate cloud user accounts or store your location on our servers, you can delete all local app data (offline tile caches, saved OGC servers, encrypted keys, and logs) at any time by clearing app storage in Android Settings or uninstalling GeoSweep.

---

## 4. Children's Privacy
GeoSweep is a general-audience geospatial utility and does not knowingly collect personal information from children under 13.

---

## 5. Changes & Contact
We may update this Privacy Policy as GeoSweep evolves. The latest version will always be hosted at `https://geosweep.app/privacy.html`. Questions can be directed to `support@geosweep.app`.
