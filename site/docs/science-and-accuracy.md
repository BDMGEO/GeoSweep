Geodesy & Atmospheric Data
          

# Meteorological Science & Geodesic Accuracy

          

            A transparent breakdown of how GeoSweep handles radar scan latency, reflectivity color ramps,
            and true spherical and WGS84 distance rings across all latitudes.
          

          
            

## 1. Volume-Scan Lag vs. Wall-Clock Time (STALE ≥ 10 min)

            

              NEXRAD WSR-88D volume scans require 3 to 6 minutes to complete, composite across CONUS, and publish to IEM N0Q WMS-T.
              GeoSweep aligns live frames to 5-minute UTC boundaries with a 3-minute safety offset,
              tracks upstream HTTP `Date` headers via `ServerClockInterceptor` so device clock skew cannot mask stale data,
              and switches the HUD pill from `LIVE` to amber `STALE` whenever the newest frame trails by 10 minutes or more.
            
          

          
            

## 2. Reflectivity (dBZ) Color Ramps

            
              
- IEM N0Q Base Reflectivity: 8-bit 0.5 dBZ CONUS composite capped at `maxZoom = 10` with `rasterFadeDuration = 0` for crisp frame swaps. Both Classic NEXRAD and Color Universal Design (Okabe-Ito CUD) palettes are supported.
            

          

          
            

## 3. WGS84 Geodesic Rings & ±180° Antimeridian Splitting

            

              Planar Web Mercator (`EPSG:3857`) circles inflate distance errors by `sec(latitude)`—at 45° N, a naive pixel circle is over 40% off in real-world miles.
              `RangeRingGeometryBuilder` computes 72-vertex great-circle rings on a spherical-Earth model (R = 6,371,008.8 m, within 0.5% of the WGS84 ellipsoid) at 1 mi, 2.5 mi, and 5 mi (`1,609.344 m/mi`, or `2 km, 5 km, and 10 km` in Metric mode) and runs every polyline through `AntimeridianRingSplitter` so rings crossing the `±180°` International Date Line render as clean `MultiLineString` segments.
