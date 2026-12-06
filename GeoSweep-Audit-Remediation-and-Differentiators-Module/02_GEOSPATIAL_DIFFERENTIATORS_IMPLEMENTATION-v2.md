# 02 — Geospatial Differentiators Implementation Guide (v2)

## 1. OGC API - EDR Corridor-Ahead & 4D (`X, Y, Z, T`)
* **Drop-in Code:** `implementation-files/kotlin/OgcEdrCorridorClient.kt`
* **How It Works:** Projects a great-circle destination 5–25 miles ahead along the vehicle's GPS bearing, builds a CRS84 WKT `LINESTRING(lon1 lat1, lon2 lat2)`, and calls `/collections/{id}/corridor` with `corridor-width`, optional vertical level `z` (`surface`, `850`, `500`), and `f=CoverageJSON`.
* **Gotcha:** OGC CRS84 strictly requires **longitude first, latitude second**. Unit test `buildCorridorWkt()` directly on JVM.

## 2. Cloud-Native Geospatial Trio (STAC + COG + PMTiles + FlatGeobuf)
* **PMTiles (v1.0):** Native via MapLibre `11.8.0+` (`pmtiles://https://...` or `pmtiles://file://...`). Zero tile server required.
* **STAC API + COG via TiTiler (v1.1):**
  1. POST `/search` with current MapLibre viewport `bbox`, `datetime`, and `query: {"eo:cloud_cover": {"lt": 20}}`.
  2. Feed the returned COG asset URL to TiTiler (`.../cog/tiles/WebMercatorQuad/{z}/{y}/{x}?url={encodedCog}&colormap_name=viridis`) for instant spectral/colormap switching (True Color, IR Cloud Top, NDVI).
* **FlatGeobuf (v1.1):** Stream large vector layers via HTTP `Range` requests on the embedded Hilbert R-tree spatial index.

## 3. Synchronized Multi-Layer Temporal Playback & Phone Swipe Curtain
* **Unified Master UTC Clock:** Drive all temporal layers from a single `StateFlow<Instant>`. Snap each layer to the latest frame `<= masterTime` so 5-minute radar and 15-minute satellite stay synchronized.
* **Phone-Only Swipe Curtain:** Draggable vertical divider in Compose (`detectHorizontalDragGestures`) clipping the top comparison layer (e.g., `-3h` vs `Now`). Strictly disabled on Android Auto.

## 4. Zero-Friction "GeoRecipe" QR & Deep-Link Bundles
* **Drop-in Code:** `implementation-files/kotlin/GeoRecipeModels.kt` + `presets/geosweep-sample-recipe.json`
* **Manifest Wiring:** Add to `MainActivity` in `AndroidManifest.xml`:
  ```xml
  <intent-filter>
      <action android:name="android.intent.action.VIEW" />
      <category android:name="android.intent.category.DEFAULT" />
      <category android:name="android.intent.category.BROWSABLE" />
      <data android:scheme="geosweep" android:host="import" />
  </intent-filter>
  ```
* **Security:** `GeoRecipeCodec.exportSanitizedJson()` strips `api_key`, `apikey`, `token`, `access_token`, `key`, `auth`, and `secret` query parameters before export.

## 5. Zero-Cloud On-Device Spatial Geofencing & Proximity Alerts
* **Drop-in Code:** `implementation-files/kotlin/LocalGeofenceEngine.kt`
* **How It Works:** Runs ray-casting point-in-polygon and nearest-vertex Haversine distance + forward azimuth locally on every GPS update against loaded NWS/OGC warning polygons. Emits deduplicated alerts via `CarTemplateUiState.activeGeofenceAlert` (`CarToast`) with zero cloud tracking.

## 6. Scientific Provenance & Field Coordinate Utilities
* **Drop-in Code:** `implementation-files/kotlin/FieldCoordinateFormatter.kt`
* **Capabilities:** 1-tap Provenance Sheet showing UTC valid time, feed lag, upstream server, CRS, license, and 1-tap copy for **WGS84 DD**, **DMS**, and **OGC WKT `POINT(lon lat)`**.
