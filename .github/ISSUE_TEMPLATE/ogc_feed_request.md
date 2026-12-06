---
name: OGC Feed or Catalog Preset Request
about: Propose a public OGC API - Tiles or OGC API - Environmental Data Retrieval (EDR) endpoint for GeoSweep catalog consideration.
title: "[OGC Feed]: "
labels: ["ogc-feed", "enhancement"]
---

## OGC Standard
- [ ] **OGC API - Tiles** (`WebMercatorQuad` with `{z}/{y}/{x}` template ordering)
- [ ] **OGC API - Environmental Data Retrieval (OGC API - EDR)** (`CRS84` with `POINT(lon lat)` coordinates)

## Endpoint & Collection Details
- **Public HTTPS Base URL:** (HTTPS required; do not include credentials or query tokens)
- **Tile Template or Collection ID:** (e.g., `https://example.org/collections/radar/tiles/WebMercatorQuad/{z}/{y}/{x}` or collection `icoads-sst`)
- **Supported Query Formats:** (e.g., `f=json`, `CoverageJSON`, `image/png`, `application/vnd.mapbox-vector-tile`)

## Attribution & License Terms
*(Required by GeoSweep's schema-v2 catalog validator)*
- **Provider / Agency Name:**
- **Required Attribution String:**
- **Data License / Terms URL:**

## Freshness, Temporal Cadence & Fair-Use Notes
- **Update Cadence & Typical Lag:** (e.g., every 5 minutes, 15-minute lag)
- **Freshness / Capabilities Endpoint (if any):**
- **Rate Limits / `Retry-After` / Fair-Use Policy:**

## Additional Context
Note any verified `curl` responses, legend/color-scale notes, or parameter names.
