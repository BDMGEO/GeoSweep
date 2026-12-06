# v1.1 Spec: Cloud-Native Geospatial Trio (STAC + COG + PMTiles + FlatGeobuf)

Most Android GIS apps still depend on legacy WMS/WFS, monolithic GeoPackages, or raw GeoJSON downloads. Supporting the modern cloud-native geospatial stack makes **GeoSweep** uniquely capable for remote sensing, meteorology, and offline field work.

---

## 1. PMTiles (Single-File Serverless & Offline Basemaps)
* **MapLibre Native Support:** Supported natively since MapLibre Android `11.7.0+` (`13.5.5` recommended) via `pmtiles://https://...` and `pmtiles://file://...`.
* **Critical Gotcha:** MapLibre's `OfflineManager` does **not** cache `pmtiles://` sources.
* **GeoSweep Architecture:**
  * Store downloaded regional `.pmtiles` files (e.g., Protomaps / OpenFreeMap state extracts) in **Tier 1 storage** (`filesDir/tier1_basemaps/`) using `PmtilesStorageManager`.
  * Run pre-flight free-space checks (`usableSpace > fileSize + 500 MB`) and download via `WorkManager` with resumable HTTP `Range` requests.
  * Keep Tier 1 completely isolated from Tier 2 (`250 MB` OkHttp volatile radar/tile cache) so clearing live weather caches never touches offline basemaps.

## 2. STAC API Viewport Search (Satellite Scene Discovery)
* **User Flow (Phone Only):** Tap **Discover Scenes** → GeoSweep sends `POST {stacEndpoint}/search` with the current map `bbox` (`[west, south, east, north]`), `datetime` (last 14 days), and `query: {"eo:cloud_cover": {"lt": 20}}`.
* **Output:** Displays a compact bottom-sheet list of Sentinel-2, Landsat, or GOES scenes with cloud-cover %, acquisition UTC timestamp, and thumbnail.
* **1-Tap Render:** Selecting a scene resolves its COG asset href and routes it through a configured **TiTiler** endpoint (or direct tile link) as a `RasterSource`.

## 3. COG (Cloud Optimized GeoTIFF) via TiTiler
* **Dynamic Band Math & Colormaps:** Allow users to switch presets on the fly via TiTiler query parameters:
  * **True Color:** `bidx=4&bidx=3&bidx=2&rescale=0,3000`
  * **IR Cloud Top Temp:** `colormap_name=inferno&rescale=190,310`
  * **NDVI:** `expression=(b8-b4)/(b8+b4)&colormap_name=rdylgn&rescale=-0.2,0.8`
* **Caching Policy:** Mark dynamic COG tile layers as `REALTIME_NETWORK_ONLY` (Tier 2 HTTP cache) unless explicitly exported.

## 4. FlatGeobuf Streaming (Fast Vector Overlays)
* **Why:** NWS severe weather warnings, storm reports, and sensor networks can exceed several megabytes in GeoJSON. FlatGeobuf's built-in Hilbert R-tree spatial index lets GeoSweep fetch **only features intersecting the current viewport** via HTTP `Range` requests.
* **Integration:** Parse FlatGeobuf bytes on `Dispatchers.IO` into MapLibre `FeatureCollection` and update `GeoJsonSource` without blocking the UI thread.
