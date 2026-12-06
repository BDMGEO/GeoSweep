# OGC utilities (standalone)

**Status: source-added, unwired, not build-verified, not runtime-verified.**
Adapted from the Git Integration & Architecture Suite (`app.geosweep.ogc`) into
`com.geoauto.app.ogc`. Nothing references them yet; no shared integration point
or Gradle file was changed.

| Utility | Source | Purpose |
| --- | --- | --- |
| `AntimeridianRingSplitter` (+ `LonLat`) | [source](../../app/src/main/java/com/geoauto/app/ogc/AntimeridianRingSplitter.kt) | Splits a ring's vertices at ±180° into continuous segments (MultiLineString). |
| `FairUseBackoffInterceptor` | [source](../../app/src/main/java/com/geoauto/app/ogc/FairUseBackoffInterceptor.kt) | Per-host cooldown after HTTP 429/503 (`Retry-After`, 1–300 s, default 10 s) and server-clock skew from the `Date` header for staleness checks. Not yet added to `SharedOkHttpFactory`. |
| `RotatingGeoJsonlLogger` | [source](../../app/src/main/java/com/geoauto/app/ogc/RotatingGeoJsonlLogger.kt) | RFC 8142 `.geojsonl` file writer with size rotation. Distinct from the in-memory, metadata-only `DiagnosticsLogger`. |

Tests: [OgcUtilitiesUnitTest.kt](../../app/src/test/java/com/geoauto/app/ogc/OgcUtilitiesUnitTest.kt)
(uses a fake interceptor instead of MockWebServer, which the app lacks).

## Not integrated

`OgcUrlBuilder` was skipped: it overlaps `OgcCoordinateFormatter`/existing tile
handling, and its EDR builder requests `f=CoverageJSON`, which the demo
pygeoapi rejects with HTTP 400 (`f=json` is required).

## Caveats

- The suite's `splitAtAntimeridian` does not close rings or handle polar cases.
- The interceptor's local cooldown synthesizes a 429 response without a network call.
- The logger writes plain files; any wiring must consider privacy of location data.
