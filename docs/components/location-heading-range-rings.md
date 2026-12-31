# Location, Heading, and Range Rings

## Overview

GeoSweep shares a leased location session across phone and car map surfaces.
The session combines platform location updates with compass and GPS-course
heading fusion. Map and widget overlays draw spherical great-circle range rings
around the current map position.

## Platform Location

[`PlatformLocationSource`](../../app/src/main/java/com/geoauto/app/location/PlatformLocationSource.kt)
uses Android's `LocationManager` through AndroidX Core. On supported Android
versions it checks the framework fused provider, GPS, network, and passive
providers, then listens to the enabled providers permitted by the current
foreground location grants. Fine permission allows GPS requests; coarse-only
permission continues through permitted non-GPS providers. It does not require a
Google Play Services location client.

The shared [`LocationSessionManager`](../../app/src/main/java/com/geoauto/app/data/LocationSessionManager.kt)
keeps identity-based consumer leases, starts and stops heading sensors with the
session, and starts at a 2 second driving request interval. After 30 seconds of
low-speed fixes, it switches to the 10 second stationary interval. A fresh
platform last-known fix can seed the map as cached state; it does not count as a
live fix or trigger the valid-fix callback. New fixes are checked for coordinate
bounds, elapsed-time freshness (30 seconds, with 2 seconds of future tolerance),
and out-of-order delivery. Under fine permission, a fix more than 250 metres
uncertain retains the last coordinates and marks the live state stale. Coarse
permission keeps usable coarse fixes.

The location source closes its flow when permission is absent, no enabled
permitted provider exists, or every provider registration fails. The session
removes registrations on lease release. Mock locations remain accepted for
external Bluetooth or USB RTK receivers. Cached coordinates are stored
app-private at three decimal places, written only after movement of at least
250 metres, and excluded from backup.

## Heading

[`HeadingSensorFusion`](../../app/src/main/java/com/geoauto/app/location/HeadingSensorFusion.kt)
combines the rotation-vector compass with GPS course and displacement-derived
course. The owner pairs sensor start and stop with the active location session.
See the fusion implementation and its tests for filtering and mode details.
Compass behavior, course transitions, and RTK receiver behavior have not been
verified on physical hardware in this change.

## Spherical Great-Circle Range Rings

[`RangeRingGeometryBuilder`](../../core/src/main/java/com/geoauto/app/map/RangeRingGeometryBuilder.kt)
places ring vertices by a spherical direct-geodesic calculation using the
project's mean Earth radius. The three radii are 1, 2.5, and 5 miles, labeled in
metric mode as **1.6, 4.0, and 8.0 km**. These are spherical distances, not
WGS84 ellipsoidal geodesics, and no percentage error bound is claimed.

The builder emits longitude-first GeoJSON and splits antimeridian-crossing
segments through
[`AntimeridianRingSplitter`](../../core/src/main/java/com/geoauto/app/ogc/AntimeridianRingSplitter.kt).
MapLibre phone/car overlays and the widget Canvas renderer consume the shared
ring geometry. Mutable overlay state stays scoped to each surface.

## Tests and Verification

`PlatformLocationSourceTest` covers permission state, provider-fix ordering,
freshness and future rejection, poor-accuracy retention, recovery, mock-provider
metadata, profile transitions, coarse permission, persistence, and lease
release. `RangeRingGeometryBuilderTest` covers ring geometry, polar cases, and
antimeridian splitting. These are source-level and unit-test
checks; they do not establish device provider availability, GNSS accuracy,
compass behavior, power use, Android Auto host behavior, or widget rendering on
hardware. Those runtime checks remain outstanding.

See [implementation status](../implementation-status.md) and
[architecture](../architecture.md) for broader verification state. Assessment
history and remediation rationale are in the [findings register](../findings.md).
