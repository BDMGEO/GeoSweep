# Location, heading, and range rings

## Overview

The app shares location state across its map surfaces. Heading behavior combines
device orientation and GPS course; geodesic distance rings are drawn around the
current location. The same concepts are represented in the phone map, car map,
and widget snapshot renderer.

## Implementation

- Sensor fusion:
  [`HeadingSensorFusion.kt`](../../app/src/main/java/com/geoauto/app/location/HeadingSensorFusion.kt)
- Geodesic ring geometry:
  [`RangeRingGeometryBuilder.kt`](../../core/src/main/java/com/geoauto/app/map/RangeRingGeometryBuilder.kt)
- MapLibre overlays:
  [`LocationAndRangeOverlayManager.kt`](../../app/src/main/java/com/geoauto/app/map/LocationAndRangeOverlayManager.kt)
- Widget Canvas overlays:
  [`WidgetLocationAndRingsDrawer.kt`](../../app/src/main/java/com/geoauto/app/map/WidgetLocationAndRingsDrawer.kt)
- Shared location state and lifecycle:
  [`LiveGeoRepository.kt`](../../app/src/main/java/com/geoauto/app/data/LiveGeoRepository.kt)

The heading fusion uses the rotation-vector sensor for stationary/handheld
orientation and GPS bearing for travel course, with mode selection and
smoothing handled by the fusion component. Ring geometry represents 1 mile,
2.5 miles, and 5 miles as geographic distances rather than fixed screen
pixels, and splits rings crossing the ±180° antimeridian via
[`AntimeridianRingSplitter`](../../core/src/main/java/com/geoauto/app/ogc/AntimeridianRingSplitter.kt)
into continuous `MultiLineString` GeoJSON segments and split widget canvas
paths. Keep mutable overlay state scoped to each map surface so simultaneous
phone and car maps cannot interfere with each other.

On cold start, `LiveGeoRepository.initializePersistence(...)` hydrates the last
valid fix from app-private `geosweep_last_location.xml` (excluded from cloud
and device-transfer backups and updated only on moves `>= 250 m`), and
`startLocationUpdatesLocked(...)` seeds from
`FusedLocationProviderClient.lastLocation` when location updates begin. Seeded
coordinates set `hasCachedLocation = true` while keeping `hasGpsFix = false`,
so the initial map frame opens near the user's area without flashing the
hardcoded fallback and without triggering auto-EDR or drive-track writes.

## Validation

The app has unit tests for range-ring geometry (`RangeRingGeometryBuilderTest`)
and shared location state (`LiveGeoRepositoryTest`, including cold-start
hydration, `lastLocation` seeding precedence, invalid-coordinate rejection, and
250 m persistence throttling). Do not infer sensor accuracy or
physical-device behavior from those tests; cold-start persistence on hardware,
stationary compass behavior, driving-course transitions, and display
consistency remain device validation items. Android Auto behavior is also
subject to host validation.

See [implementation status](../implementation-status.md) and
[architecture](../architecture.md) for the broader runtime gaps. Assessment
history and remediation rationale are in the [findings register](../findings.md).
