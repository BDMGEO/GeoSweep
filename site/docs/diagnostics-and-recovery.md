Resilience & Field Debugging

# Diagnostics, Fair-Use Backoff, & Safe Mode

GeoSweep ships zero third-party crash trackers. Instead, it gives operators local-first field diagnostics,
strict upstream rate-limit backoff, cryptographic catalog verification, and an automatic 3-strike Safe Mode screen.

## GNSS Dashboard & Location Services

While stationary, open Diagnostics from the Android map quick menu and scroll to GNSS & location engine. Look for Overview, Skyplot, Spectrum, and Lab. These four views are part of the Android v1.1.2 update. Earlier APKs may show only satellite counts. The [browser app](./browser-app.html) uses browser geolocation and has no access to these receiver controls.

The card needs Android Precise location permission, a GPS provider, and Location enabled. If permission is missing, use Enable Precise Location to open app settings. If Location is off, use Location Settings. Allowing only approximate location does not enable raw GNSS diagnostics. A missing provider, disabled Location, or failed Android callback is reported separately from an active receiver that is still acquiring. A platform or network position may remain available even when the card reports no GNSS lock.

### Read the Dashboard

- Lock score and state — A 0–100 composite weights reported position precision at 35%, mean used-channel C/N₀ at 30%, geometry at 20%, and constellation diversity at 15%. Labels such as Precision, Good, Fair, and Degraded are dashboard summaries without accuracy certification. A mock or external fix is labeled separately, and four distinct satellites are required for the dashboard's lock indicator.

- Accuracy (68%) — The horizontal radius Android reports for an estimated 68% confidence. The optional 95% radius assumes symmetric Gaussian errors. Multipath and other non-Gaussian errors can exceed it.

- Mean C/N₀ — Mean carrier-to-noise density for channels Android marks used in the fix, in dB-Hz. It describes received signal strength. Position error also depends on geometry and the surroundings.

- Active Channels — Android signal channels used versus visible. A satellite can have more than one signal channel, so channel totals can exceed unique satellite (SV) counts.

- Time to First Fix — Receiver-reported acquisition time when available. A warm lock or an absent value can mean the listener joined after acquisition. It is not a measured start-to-fix result for the current screen visit.

### Four Dashboard Views

- Overview — Groups visible and used satellites by constellation and signal band. Expand a constellation to inspect individual SV identifiers, strongest channel C/N₀, band, and ephemeris availability. “Visible” does not mean the receiver used that signal to solve the current fix.

- Skyplot — Plots satellites with usable elevation and azimuth on a polar sky view. The center represents near-zenith and the perimeter near-horizon. Optional Heading Up rotation uses fused device heading when available. Tap a point for details. Geometry figures require at least four distinct used satellites with usable positions.

- Spectrum — Ranks signal channels by C/N₀. Dashed guides mark 40, 30, and 25 dB-Hz. An outlined bar indicates a secondary band, a tick shows baseband C/N₀ when reported, and dim bars are tracking-only signals. Tap a bar to pin its details. These receiver measurements vary by handset and Android version.

- Lab — Shows DOP geometry, reported receiver capabilities and raw measurement summaries, integrity indicators, platform fix details, and coordinate-sanitized NMEA summaries. “Not reported” means Android or the receiver did not expose that capability. It is not a failure finding.

### Controls, Power, and Data

- Copy Redacted Snapshot — Copies a compact summary with lock score, signal and constellation counts, TTFF, accuracy, and HDOP. Use the adjacent menu to export JSON. Coordinates are excluded by default.

- Include Coordinates Once — Opts the next copy or JSON export into the current live latitude and longitude, when available, then turns itself off even if you cancel the save dialog. Review the content before sharing. A location-bearing snapshot can identify where it was taken.

- Calmer Motion — Reduces animation and flattens the gauge waves. This preference persists across sessions.

- View NMEA — Opens the current sentence for inspection. The display sanitizes coordinate-bearing fields. It can be blank until a sentence arrives. This is different from the structured NMEA summary in Lab.

- Continuous Phase · Higher Power — On Android 12+ and only when raw measurements are reported as supported, requests full GNSS measurement tracking while Diagnostics is open. Leave it off unless continuous phase detail is needed. It can increase receiver and battery use. Closing diagnostics ends these on-demand raw measurement and NMEA registrations.

- Clear Aiding Data — Requests Android's GPS provider to discard satellite assistance for all apps. Confirm only when needed. The next fix may take longer, and device support varies. Acceptance alone cannot confirm the receiver completed a reset.

### Troubleshoot a Missing or Weak Fix

1. Confirm Precise location is allowed for GeoSweep and Android Location is on.

2. Move outdoors with a broad view of the sky, keep the app open, and allow time for acquisition. Buildings, vehicle roofs, coated glass, and nearby reflectors can weaken or distort signals.

3. Check whether satellites are visible but not used, whether geometry is weak, and whether the live provider is a network fallback. Use the accuracy radius and age in Lab together. A network position can still be available without satellite lock.

4. If diagnostics remain unavailable, compare the device's reported capability list and test with another supported receiver or handset. Android vendor firmware controls which measurements and fields are exposed.

DOP, multipath flags, clock comparisons, AGC changes, and integrity alerts are observational indicators. They cannot prove spoofing, jamming, interference, or a correct position, and an empty alert list is not an integrity certification. Do not use the dashboard for aviation, emergency response, or other life-safety decisions. See [GNSS Measurements & Accuracy](./science-and-accuracy.html#gnss-methods) for interpretation and [Location Services & Heading](./widget-and-hud.html#location-services) for how location and heading serve the map and widgets.

## 1. 3-Strike Safe-Mode Recovery Guard

`BootHealth` and `CrashLoopSafeModeGuard` monitor startup stability. If a malformed custom OGC style
or corrupted cache causes 3 rapid crashes within 10 seconds before GeoSweep reaches its 5-second healthy mark,
`SafeModeRecoveryScreen` opens automatically without initializing MapLibre or live network layers.

- Reset Catalog to Defaults: Restores the bundled, verified `default_ogc_catalog.json`.

- Clear Ephemeral Tile Cache: Purges both `cacheDir/ogc_shared_http_cache` and the 6-hour frame cache index in `cacheDir/ogc_tiles/` without touching your saved persistent offline basemaps (`filesDir/basemaps/` and `mbgl-offline.db`).

- Export Crash Diagnostics: Copies or shares a sanitized metadata log with zero secrets.

- Restart GeoSweep: Resets the crash counter and relaunches `MainActivity` normally.

## 2. HTTP 429 / 502 / 503 Per-Host Cooldowns

After a service returns HTTP 429, 502, or 503, GeoSweep pauses new network requests to that host and port.
It reads `Retry-After` as seconds or an HTTP date and waits 10 seconds if the header is missing or invalid.
Fresh tiles can still load from disk. If a tile needs validation or a download, wait for the cooldown to end before retrying.

## 3. Ed25519 Signed Catalog Verification

On Android 13+ (`API 33+`), `CatalogRepository` verifies remote schema-v2 catalogs using detached Base64
Ed25519 `.sig` signatures (enforcing a `512 KiB` size cap and conditional `ETag` caching).
If signature verification fails by even 1 byte, or if no remote key is configured, GeoSweep fails closed to the bundled starter catalog.

## 4. Network & Cache Diagnostics Sheet

Open Diagnostics from the quick menu to inspect active transport (Wi-Fi, 5G, Tailscale/VPN, or Offline),
HTTP latency, per-layer hit rates, and the shared HTTP cache size. Clearing this cache leaves saved offline basemaps intact.

- Tile requests cover completed calls from maps and widgets through the shared HTTP client. A repeat request can end in a disk hit, a download, or an error.

- Disk hits include hits after waiting for another request and hits during cooldown. A cache-only miss means no eligible copy was available locally.

- Downloads are HTTP 200 tile transfers. Repeat downloads count URLs downloaded again. Each repeat counter tracks its own last 4,096 distinct URLs since launch or reset.

- Revalidated (304) counts checks where the service confirmed a saved tile was still valid without sending the tile body again.

- HTTP 429 counts rate limits returned by a service. Blocked by cooldown counts attempts GeoSweep stopped locally. Wait for the cooldown to end before retrying gaps.

- Errors include other unsuccessful tile responses and read failures. Canceled tracks interrupted requests, which can happen when the view changes.

- Shared HTTP Cache shows disk space in use. Writes and aborted writes cover all shared HTTP entries since launch. Per-layer bytes served include repeated reads.

To check reuse, pause on a fixed archive time, pan away, and return at the same zoom. Compare repeat requests with repeat downloads. MapLibre can reuse tiles without contacting OkHttp, so both counters may stay unchanged.
Resetting counters keeps the tiles. Clearing the cache removes them.
Tapping
Export Redacted Log automatically strips `Authorization` headers, API keys, and query secrets.
