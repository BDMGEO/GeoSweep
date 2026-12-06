# 03 — Marketing, Launch, Protocol Matrix & Operational Playbook (v2)

## 1. Protocol & Server Compatibility Matrix (Paste into `README.md` & `geosweep.app`)

| Protocol / Standard | Status | Notes & Tested Servers |
| :--- | :--- | :--- |
| **OGC API - Tiles** | **v1.0 Native** | `WebMercatorQuad` (`{z}/{y}/{x}`), raster & vector (`pygeoapi`, GeoServer, `pg_tileserv`) |
| **OGC API - EDR** | **v1.0 Native** | `/position` & `/corridor`, `CoverageJSON`, CRS84 (`pygeoapi`, NOAA/NWS EDR) |
| **PMTiles (v3)** | **v1.0 Native** | MapLibre `11.8+` `pmtiles://` for offline & serverless basemaps |
| **GeoJSON / OGC Features** | **v1.0 Native** | Live overlays & zero-cloud on-device geofencing |
| **STAC API + COG (TiTiler)** | **v1.1 Roadmap** | Viewport discovery + dynamic colormap & band-math tiles |
| **FlatGeobuf (`.fgb`)** | **v1.1 Roadmap** | HTTP range-request bbox vector streaming |
| **WMS 1.3.0 / WMTS** | **Partial** | Supported via WebMercator tile templates & `GetLegendGraphic` fallback |
| **Proprietary Esri REST** | **Not Planned** | Use open OGC API or GeoJSON bridge |

## 2. Open-Source vs. Monetization Policy
Publish one explicit statement in `README.md` and `geosweep.app` prior to launch on `r/gis`, `r/selfhosted`, or Show HN (either Apache-2.0 open-core or free core viewer + optional future Pro workflow packs).

## 3. Legend & Color-Ramp Discovery
`RecipeLayer.legend` supports explicit `units` + `stops` (`value`, `hexColor`, `label`) plus `legendImageUrl` fallback for WMS `GetLegendGraphic`.

## 4. Operational Checklists
* **Android Auto vs. AAOS Boundary:** v1.0 targets **Android Auto (projected)** only—do not opt into the AAOS Play track until standalone in-car config UI exists.
* **Duplicate Brand Folders:** Archive the nested legacy `GeoSweep - Brand & Marketing Suite` folder; treat `GeoSweep - Brand & Marketing Suite (Clean v2)` + your GitHub repo as canonical.
* **14-Day Closed Test:** Recruit 15–18 testers (to keep 12+ active for 14 consecutive days), including 4–5 testers with physical Android Auto head units or the Desktop Head Unit (DHU).
