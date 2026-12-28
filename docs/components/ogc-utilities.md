# OGC utilities

Adapted from the Git Integration & Architecture Suite (`app.geosweep.ogc`) into
`com.geoauto.app.ogc`.

| Utility | Source | Integration & verification |
| --- | --- | --- |
| `AntimeridianRingSplitter` (+ `LonLat`) | [source](../../core/src/main/java/com/geoauto/app/ogc/AntimeridianRingSplitter.kt) | **Wired & unit-tested.** Used by [`RangeRingGeometryBuilder`](../../core/src/main/java/com/geoauto/app/map/RangeRingGeometryBuilder.kt) (`MultiLineString` GeoJSON) and [`WidgetLocationAndRingsDrawer`](../../app/src/main/java/com/geoauto/app/map/WidgetLocationAndRingsDrawer.kt) (`buildProjectedRings`). Unit tests cover rings centered at ±179.99°; not visually checked at ±180° on the emulator map. |
| `FairUseBackoffInterceptor` | [source](../../core/src/main/java/com/geoauto/app/ogc/FairUseBackoffInterceptor.kt) | **Wired, unit-tested & runtime-verified.** Registered on [`SharedOkHttpFactory`](../../app/src/main/java/com/geoauto/app/networking/SharedOkHttpFactory.kt). On `GeoAuto_API_35` (`emulator-5554`), a temporary local `10.0.2.2` HTTP 429 (`Retry-After: 30`) triggered local cooldown on the second `"Discover collections"` tap with zero additional server hits. |
| `RotatingGeoJsonlLogger` | [source](../../core/src/main/java/com/geoauto/app/ogc/RotatingGeoJsonlLogger.kt) | **Wired (opt-in), unit-tested & runtime-verified.** Controlled by [`DriveTrackLoggingController`](../../app/src/main/java/com/geoauto/app/diagnostics/DriveTrackLoggingController.kt) (off by default, wired in `LiveGeoRepository` and [`SettingsAboutScreen`](../../app/src/main/java/com/geoauto/app/ui/settings/SettingsAboutScreen.kt) with privacy disclosure and `"Delete All Tracks"` button) and excluded from Android backups in [`backup_rules.xml`](../../app/src/main/res/xml/backup_rules.xml) and [`data_extraction_rules.xml`](../../app/src/main/res/xml/data_extraction_rules.xml). Distinct from the in-memory, metadata-only `DiagnosticsLogger`. |
| `SafeRedirectAndSizeInterceptor`, `ServerClockInterceptor`, `LocalNetworkGuard` | [networking](../../app/src/main/java/com/geoauto/app/networking/SafeRedirectAndSizeInterceptor.kt) | **Wired & unit-tested.** Registered on `SharedOkHttpFactory` (`followSslRedirects(false)`, blocks non-loopback→loopback SSRF redirects, enforces two-tier `512 KiB` `OgcEdrClient` parser cap / `2 MiB` OkHttp EDR transport ceiling and `5 MiB` tile ceiling, tracks HTTP `Date` offset for `StaleDataPolicy`, and surfaces API 36 LAN block rationale). Tested in [`NetworkHardeningTest.kt`](../../app/src/test/java/com/geoauto/app/networking/NetworkHardeningTest.kt). |

Tests: [OgcUtilitiesUnitTest.kt](../../core/src/test/java/com/geoauto/app/ogc/OgcUtilitiesUnitTest.kt),
[DriveTrackLoggingControllerTest.kt](../../app/src/test/java/com/geoauto/app/diagnostics/DriveTrackLoggingControllerTest.kt),
[RangeRingGeometryBuilderTest.kt](../../core/src/test/java/com/geoauto/app/map/RangeRingGeometryBuilderTest.kt),
and [WidgetUnitTest.kt](../../app/src/test/java/com/geoauto/app/widget/WidgetUnitTest.kt).

## Not integrated

`OgcUrlBuilder` was skipped: it overlaps `OgcCoordinateFormatter`/existing tile
handling, and its EDR builder requests `f=CoverageJSON`, which the demo
pygeoapi rejects with HTTP 400 (`f=json` is required).

## Caveats

- `AntimeridianRingSplitter.splitAtAntimeridian` splits open/closed polylines at ±180° into `MultiLineString` segments rather than closed polygons; polar cap polygons remain out of scope.
- `FairUseBackoffInterceptor`'s local cooldown synthesizes an HTTP 429 response without a network call until `Retry-After` expires (clamped to 1–300 s, default 10 s). Enforcement uses monotonic `clockElapsedMs()`, while `cooldownExpiryEpochMsByHost` stores a stable display expiry timestamp for `DiagnosticsSheet`'s dismissible cooldown banners so dismissing a banner never alters or bypasses active backoff.
- `RotatingGeoJsonlLogger` writes local RFC 8142 `.geojsonl` files under app-private `files/drive_tracks/` only when the user enables `"Record local drive tracks"` (off by default), and those files plus preferences are excluded from Android cloud backups and device transfers.
