# v1.1 Spec: OGC API - EDR 4D Corridor Queries, On-Device Geofencing & Scientific Provenance

## 1. EDR `/corridor` Ahead-of-Vehicle Queries
* **Why:** Point-identify tells you what is *under* the car right now. While driving at 65 mph, you want to know what is **5 to 25 miles ahead along your heading**.
* **Implementation (`OgcEdrClient.queryCorridorAhead`):**
  * Project a WGS84 geodesic endpoint 15 miles ahead along the fused vehicle bearing (`LINESTRING(lon1 lat1, lon2 lat2)`).
  * Query `GET /collections/{id}/corridor?coords=LINESTRING(...)&corridor-width=5&width-units=km&f=CoverageJSON`.
  * On the phone, render a compact distance-ahead profile sparkline; on Android Auto, surface the peak hazard value (e.g., max reflectivity or crosswind gust ahead) via a concise `CarToast`.
  * **Graceful Fallback:** Inspect `/collections/{id}` `data_queries` metadata first; if the server does not advertise `corridor`, automatically fall back to sampling 3 `/position` points at 5, 10, and 15 miles ahead.

## 2. 4D (`X, Y, Z, T`) Vertical Level & Time-Series Switching
* Parse `extent.vertical.interval` from `/collections/{id}` (e.g., `1000, 850, 700, 500 hPa` or flight levels).
* Expose a compact vertical `Z`-level chip selector on the phone HUD so meteorologists can flip between surface winds, 850 hPa low-level jet, and 500 hPa vorticity without leaving the map.

## 3. On-Device Spatial Geofencing & Proximity Alerts (Zero Cloud)
* **Privacy Guarantee:** Zero backend push servers or location tracking.
* **Engine (`OnDeviceGeofenceEngine`):** Every time live OGC API - Features / GeoJSON warning polygons refresh (e.g., NWS Tornado or Severe Thunderstorm Warnings), run local ray-casting point-in-polygon and vertex-distance checks on `Dispatchers.Default`.
* **Trigger Policy:** Fire a single debounced alert per polygon ID when:
  1. Vehicle enters the polygon (`INSIDE: Severe Thunderstorm Warning`); or
  2. Polygon boundary lies within 5 miles along ±30° of vehicle heading (`Severe T-Storm Warning 3.2 mi ahead (045°)`).
* **Surface Output:** `CarToast` + optional short Android TTS chime on Android Auto; non-blocking top banner on Phone.

## 4. Scientific Provenance & Field Coordinate Utilities
* **1-Tap Layer & Pixel Provenance Sheet:** Shows exact UTC valid time, age (`LIVE` vs `STALE`), upstream server URL, CRS (`EPSG:3857` / `CRS84`), tile resolution, and data attribution/license.
* **Multi-Format Coordinate Copy:** 1-tap copy for any tapped point or GPS fix in:
  * **WGS84 Decimal Degrees:** `39.070700, -75.560200`
  * **DMS:** `39°04'14.5"N 75°33'36.7"W`
  * **MGRS / USNG:** `18S VJ 51549 24618`
  * **OGC WKT (CRS84):** `POINT(-75.560200 39.070700)`
