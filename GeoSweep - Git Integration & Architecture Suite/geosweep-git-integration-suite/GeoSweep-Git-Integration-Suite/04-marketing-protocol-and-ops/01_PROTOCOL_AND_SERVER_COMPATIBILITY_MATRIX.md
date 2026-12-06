# GeoSweep — Protocol & Server Compatibility Matrix

Publish this table on `https://geosweep.app/docs/compatibility` and in the GitHub `README.md` so GIS engineers, meteorologists, and self-hosters know immediately which endpoints work out of the box.

| Protocol / Standard | v1.0 Status | v1.1 Planned | Notes & Verified Servers |
| :--- | :---: | :---: | :--- |
| **OGC API - Tiles (`WebMercatorQuad`)** | **Supported** | Enhanced | Enforces `{z}/{y}/{x}` (`tileMatrix/tileRow/tileCol`). Verified with `pygeoapi`, `Martin`, `BBOX`, `GeoServer` (OGC API plugin). |
| **Standard XYZ / Slippy Tiles (`{z}/{x}/{y}`)** | **Supported** | Supported | Full support for NOAA/IEM NEXRAD, OpenFreeMap, MapTiler, self-hosted `TileServer-GL`. |
| **OGC API - EDR (`/position`, CoverageJSON)** | **Supported** | Enhanced | Strict CRS84 `POINT(lon lat)` ordering, unit parsing, `null`/`NaN` sanitization. Verified with `pygeoapi`, NWS/NOAA EDR demos. |
| **OGC API - EDR (`/corridor`, `z`, intervals)** | Partial | **Full** | `datetime` intervals & `z` supported in v1.0; ahead-of-vehicle `/corridor` LINESTRING ships in v1.1. |
| **PMTiles (`pmtiles://`)** | **Supported** | Enhanced | Native via MapLibre `13.x`. Tier 1 local offline `.pmtiles` manager isolated from volatile radar cache. |
| **GeoJSON / OGC API - Features** | **Supported** | Enhanced | Rendered via `GeoJsonSource`; v1.1 adds on-device point-in-polygon warning alerts. |
| **STAC API + COG (via TiTiler)** | Planned | **Full** | Viewport cloud-cover search + dynamic band-math/colormap selection via TiTiler. |
| **FlatGeobuf (`.fgb`)** | Planned | **Full** | Viewport HTTP `Range` streaming for large vector warning/sensor layers. |
| **Legacy WMS 1.3.0 / WMTS** | Partial | Compatibility Bridge | Raster WMS/WMTS endpoints that expose `EPSG:3857` tile templates work via custom URL template; full `GetCapabilities` XML parser is not in v1.0. |
| **Esri ArcGIS MapServer / FeatureServer** | Not Yet | Community Adapter | Standard XYZ `/tile/{z}/{y}/{x}` endpoints work manually; proprietary ArcGIS REST JSON is outside v1.0 scope. |
| **Non-WebMercator Raster (`WorldCRS84Quad`)** | Not Supported | Not Planned | MapLibre Native does not reproject raster tiles on the fly; publish `WebMercatorQuad` (`EPSG:3857`) on the server. |
