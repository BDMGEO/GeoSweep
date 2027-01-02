Geodesy & Atmospheric Data

# Meteorological Science & Geodesic Accuracy

A transparent breakdown of how GeoSweep handles radar scan latency, reflectivity color ramps,
and spherical great-circle range rings across all latitudes.

## 1. Volume-Scan Lag vs. Wall-Clock Time (STALE ≥ 10 min)

NEXRAD WSR-88D volume scans require 3 to 6 minutes to complete, composite across CONUS, and publish to IEM N0Q WMS-T.
GeoSweep aligns live frames to 5-minute UTC boundaries with a 3-minute safety offset,
tracks upstream HTTP `Date` headers via `ServerClockInterceptor` so device clock skew cannot mask stale data,
and switches the HUD pill from `LIVE` to amber `STALE` whenever the newest frame trails by 10 minutes or more.

## 2. Reflectivity (dBZ) Color Ramps

- IEM N0Q Base Reflectivity: 8-bit 0.5 dBZ CONUS composite capped at `maxZoom = 10` with `rasterFadeDuration = 0` for crisp frame swaps. Both Classic NEXRAD and Color Universal Design (Okabe-Ito CUD) palettes are supported.

## 3. Spherical Great-Circle Rings & ±180° Antimeridian Splitting

Planar Web Mercator (`EPSG:3857`) circles inflate distance errors by `sec(latitude)`—at 45° N, a naive pixel circle is over 40% off in real-world miles.
`RangeRingGeometryBuilder` computes 72-vertex spherical great-circle rings on a spherical-Earth model (R = 6,371,008.8 m, using a spherical Earth model; no global error bound against the WGS84 ellipsoid is claimed) at 1 mi, 2.5 mi, and 5 mi (`1,609.344 m/mi`, or `1.6 km, 4.0 km, and 8.0 km` in Metric mode) and runs every polyline through `AntimeridianRingSplitter` so rings crossing the `±180°` International Date Line render as clean `MultiLineString` segments.

## GNSS Measurements & Accuracy

The Android diagnostics dashboard reports Android's horizontal 68% accuracy radius. Its displayed 95% radius is a Rayleigh radial conversion based on symmetric Gaussian error assumptions; reflections, obstruction, receiver filtering, and other non-Gaussian conditions can make actual error larger. The estimate is not a bound or guarantee.

HDOP describes horizontal satellite geometry, while VDOP, PDOP, TDOP, and GDOP describe other geometry combinations. DOP values scale with the assumed ranging error and do not independently state position accuracy. The dashboard's lock score is a weighted operational summary of precision, signal, geometry, and constellation diversity, not a survey grade or integrity certification.

Android-reported C/N₀ is signal strength per unit bandwidth, not accuracy. Satellite channels can represent multiple bands for one SV. Receiver capability reporting, raw measurements, NMEA, antenna details, and clock or multipath indicators vary with hardware, firmware, API level, and current fix. See the [GNSS dashboard operator guide](./diagnostics-and-recovery.html#gnss) for lens details, controls, privacy, power, and troubleshooting.
