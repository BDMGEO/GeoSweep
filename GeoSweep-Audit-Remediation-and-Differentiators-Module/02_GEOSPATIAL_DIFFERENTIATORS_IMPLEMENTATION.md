# 02 — Geospatial Differentiators Implementation Guide

## 1. OGC API - EDR Corridor-Ahead & 4D (`X, Y, Z, T`)
* **Code:** `implementation-files/kotlin/OgcEdrCorridorClient.kt`
* **Mechanism:** Projects a great-circle destination 5–25 miles ahead along the vehicle's GPS bearing, builds a CRS84 WKT `LINESTRING(lon1 lat1, lon2 lat2)`, and queries `/collections/{id}/corridor` with `corridor-width`, optional vertical level `z` (`surface`, `850`, `500`), and `f=CoverageJSON`.
* **Gotcha:** OGC CRS84 strictly requires **longitude first, latitude second**.

## 2. Cloud-Native Geospatial Trio (STAC + COG + PMTiles + FlatGeobuf)
* **PMTiles (v1.0):** Native via MapLibre `11.8.0+` (`pmtiles://https://...` or `pmtiles://file://...`).
* **STAC API + COG via TiTiler (v1.1):** Query `/search` with MapLibre viewport `bbox` + `eo:cloud_cover < 20`, then route the COG asset href through TiTiler for on-the-fly colormap/band-math toggles.
* **FlatGeobuf (v1.1):** Stream large vector layers via HTTP `Range` requests on the spatial index.

## 3. Synchronized Multi-Layer Temporal Playback & Phone Swipe Curtain
* **Unified Master UTC Clock:** Drive all active temporal layers from a single `StateFlow<Instant>`, snapping each layer to the nearest valid frame `<= masterTime`.
* **Swipe Curtain (Phone-Only):** Draggable vertical divider in Compose clipping the top comparison layer (e.g., `-3h` vs `Now`). Disabled on Android Auto for driver safety.

## 4. Zero-Friction "GeoRecipe" QR & Deep-Link Bundles
* **Code:** `implementation-files/kotlin/GeoRecipeModels.kt`, `presets/geosweep-sample-recipe.json`
* **Deep Link:** `geosweep://import?url=https://geosweep.app/presets/mrms.json`
* **Security Gotcha:** `GeoRecipeCodec.exportSanitizedJson()` strips `api_key`, `apikey`, `token`, `access_token`, `key`, and `auth` query params before sharing.

## 5. Zero-Cloud On-Device Spatial Geofencing & Proximity Alerts
* **Code:** `implementation-files/kotlin/LocalGeofenceEngine.kt`
* **Mechanism:** Local ray-casting point-in-polygon + Haversine distance & bearing against NWS/OGC warning polygons, surfacing deduplicated alerts via Android Auto `CarToast` with zero cloud telemetry.

## 6. Scientific Provenance & Field Coordinate Utilities
* **Code:** `implementation-files/kotlin/FieldCoordinateFormatter.kt`
* **Capabilities:** 1-tap provenance sheet (UTC valid time, feed lag, upstream server, CRS, license) + instant copy in WGS84 DD, DMS, and OGC WKT `POINT(lon lat)`.
