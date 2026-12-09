# GeoSweep Protocol Compatibility and Differentiator Roadmap

This page reconciles the proposed protocol matrix and geospatial differentiators from the Audit Remediation and Differentiators package with the current app. It is a claim-control reference for product, engineering, and launch copy.

**Status source:** [`docs/implementation-status.md`](../../docs/implementation-status.md) and app source/tests are authoritative. “Implemented” means the code path exists; it does not imply every third-party server works. Runtime claims require the target-specific evidence recorded in implementation status.

## Current compatibility

| Protocol/capability | Current app status | Public claim boundary |
| --- | --- | --- |
| OGC API - Tiles | Layer configuration supports raster/vector tile templates and enforces `{z}/{y}/{x}`. SatCORPS raster preset and freshness lookup are integrated. | Say the app supports configurable OGC tile layers; describe SatCORPS rendering with its recorded emulator evidence and note scientific value/legend validation remains open. Do not imply every OGC server or tile matrix set is compatible. |
| Standard XYZ/slippy tiles | The custom widget renderer has a configurable `{z}/{x}/{y}` basemap template; the phone's OGC layer manager uses its validated OGC `{z}/{y}/{x}` path. | Describe only the surface/path actually exercised. Do not generalize one widget basemap implementation into broad XYZ source support across all app surfaces. |
| OGC API - EDR position | Position identify client and CRS84 `POINT(lon lat)` formatter are implemented. The configured demo returned upstream HTTP 500 for `icoads-sst`; the alternate `obs` collection returned `invalid provider type`. | Describe the identify client as implemented, but do not claim successful identification against the current demo endpoint. State that endpoint/provider compatibility varies. |
| IEM N0Q radar playback | Phone timeline code builds WMS-T requests and supports live/history windows. Unit tests cover timeline/request behavior; emulator rendering/playback has not been verified. | Say implemented and unit-tested; do not claim verified live radar playback until emulator/device validation succeeds. This is a specific IEM WMS-T path, not generic WMS/WMTS support. |
| PMTiles | Not integrated in the app. | Roadmap only. The audit package's `pmtiles://`/MapLibre version guidance requires compatibility and storage validation before adoption. |
| GeoJSON / OGC API - Features | The app creates internal GeoJSON location/range overlays. No general imported features workflow or local hazard polygon pipeline was found. | Do not describe arbitrary GeoJSON/Features ingestion or geofencing as supported. |
| STAC API and COG/TiTiler | Not integrated. | Roadmap only; define discovery, asset trust, URL policy, colormap, caching, and network failure behavior before implementation. |
| FlatGeobuf | Not integrated. | Roadmap only; validate HTTP Range behavior and fallback for servers that do not support byte ranges. |
| GeoRecipe preset import/export | Not integrated. Existing encrypted app configuration is a separate local persistence feature. | Roadmap only. Do not imply QR, deep-link, recipe sharing, or portable layer-stack import exists. |
| EDR corridor / vertical levels | Not integrated. | Roadmap only. Require a compatible endpoint and verify `LINESTRING(lon lat, ...)`, width units, `z`, `datetime`, and requested response format against that provider. |

## Proposed differentiators from the audit package

These concepts are retained from the package as design inputs. They are not current app features.

### GeoRecipe and legend schema

The proposal packages layer URL templates, protocol, cache policy, opacity, temporal cadence, attribution, optional legend units/color stops/image, and an optional EDR endpoint into versioned JSON. Before implementation, define:

- Strict schema versions and migration behavior; reject unsupported versions clearly.
- URL and origin validation, maximum document size/layer count, and safe defaults for network requests.
- Export-time removal of credential-like query parameters and tests for encoded/case variants. Never export authorization headers or stored credentials.
- Import preview and explicit user confirmation before adding a server or starting requests.
- Pick one deep-link contract before reserving an app link: the source proposals conflict between `geosweep://import` and `geosweep://preset`.
- Legend color/label validation, unit semantics, licensing/attribution handling, and fallback behavior when metadata is absent.

The sample recipe in the audit package points at the public demo EDR/tile host and labels the layer as MRMS. Treat it as a schema sketch, not a validated working preset or provenance claim.

### EDR corridor and 4D query

The proposal projects a path ahead from position, heading, and distance, then requests a corridor with width and optional vertical/time selectors. Implementation would need a provider capability check, parameter validation, URI-safe encoding, user-controlled request timing, cancellation/staleness handling, and server-specific format negotiation. Preserve CRS84 longitude-first order. Do not call this “4D” support until time and vertical dimensions are supported by a tested endpoint and visible in a verified user flow.

### Local hazard geofencing

The proposal evaluates warning polygons locally to avoid sending every position to an alert service. This can reduce location disclosure, but the sample's nearest-vertex distance can overstate distance to a long polygon edge and planar ray casting has geographic limits. Before adoption, define geometry validation, antimeridian handling, edge distance, expiry/staleness, severity, deduplication, false-positive behavior, and the source/update policy for hazard polygons. Do not claim zero-cloud geofencing until the full feed and alert path is demonstrably local.

### Synchronized temporal layers and swipe comparison

The proposal uses a shared UTC time cursor and maps that time to each layer's latest available frame. Define behavior for missing scans, differing cadences, future/stale data, timezone display, and bounded preloading. The swipe curtain is proposed for phone UI; it is not an Android Auto interaction. The current app's selected-source timeline is not multi-layer synchronization.

### Field coordinates and provenance

The existing app formatter validates and emits CRS84 `POINT(lon lat)`. Proposed additions are decimal-degree/DMS display and a provenance panel with valid time, feed lag, source, CRS, and license. Only show metadata actually supplied or independently verified; distinguish unknown values from inferred ones.

## Product policy and operations still to decide

- **License/business model:** GeoSweep's source code is **source-available** under the **PolyForm Noncommercial License 1.0.0** ([`LICENSE`](../../LICENSE)), permitting personal, educational, and noncommercial use while prohibiting commercial use without permission (commercial licensing inquiries: `support@geosweep.app`). The GeoSweep name, Supercell v2 emblem, and brand assets are **All Rights Reserved**. Describe GeoSweep as **open-standards, source-available**—never "open source" or "OSS" (reserve "open-source" strictly for third-party dependencies).
- **Android Auto versus AAOS:** Current app integration targets projected Android Auto. The suite recommends deferring AAOS because standalone vehicle experiences need their own configuration, offline, and release/test path. This is planning guidance, not a final product decision; do not claim AAOS support without a standalone experience and validation plan.
- **Closed testing:** The suite proposes recruiting 16–18 testers, including at least five Android Auto/DHU testers, for a 12-active-tester/14-day track. Treat this as a planning target; confirm current Play account requirements and do not schedule the test until a distributable build and tested core flow exist.
- **Compatibility/support matrix:** Name server and protocol combinations only after exercising them. Unit URL-building tests do not establish server compatibility.
- **External policies:** Review current Android, Play, Android Auto, and data-provider rules at implementation/release time; this document preserves engineering rationale, not a substitute for current policy checks.

## Audit package artwork

Selected source diagrams and raster previews from the audit package are retained in [`../03-android-engineering/visual-assets/`](../03-android-engineering/visual-assets/). They illustrate proposed concepts and must not be used as screenshots or proof of implemented features.

