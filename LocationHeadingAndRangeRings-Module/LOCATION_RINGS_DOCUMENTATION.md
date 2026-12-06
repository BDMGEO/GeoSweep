# LocationHeadingAndRangeRings-Module — Architecture, Geodesic Math & Integration Guide

## 1. Purpose & Visual Design
The **LocationHeadingAndRangeRings-Module** adds a high-precision, real-time **Blue Location Dot + Directional Heading Arrow** paired with **Concentric Distance Range Rings at 1 mi, 2.5 mi, and 5 mi** across all three display surfaces of **GeoAutoMap** (`com.geoauto.app`):
1. **Phone Interactive Map (`MainActivity` / MapLibre Native):** Geodesic GeoJSON rings + MapLibre `SymbolLayer` / `CircleLayer` blue location puck with rotating directional arrow.
2. **Android Auto Head Unit (`GeoCarAppService` / `CarMapRenderer`):** Identical MapLibre style layers rendered onto the car `Surface`, keeping `1 mi`, `2.5 mi`, and `5 mi` distance cues legible while driving.
3. **Home-Screen Glance Widget (`WidgetSnapshotRenderer`):** Offscreen Web Mercator (`EPSG:3857`) `Canvas` rendering of the concentric range rings, ring distance labels (`1 mi`, `2.5 mi`, `5 mi`), blue dot, and rotated heading arrow.

---

## 2. Hybrid Sensor Fusion: Device Compass vs. GPS Course Over Ground
To satisfy both **"direction that the phone is pointing"** (stationary/walking/handheld orientation) and **"direction we're traveling"** (driving in a vehicle), `HeadingSensorFusion.kt` blends two heading sources cleanly:

| Motion State | Active Heading Source | Why It Works |
| :--- | :--- | :--- |
| **Traveling (`speed >= 2.0 m/s` / ~4.5 mph & `location.hasBearing()`)** | **GPS Course-Over-Ground (`location.bearing`)** | Inside a vehicle (especially near steel dashboards, wireless chargers, or car speakers), phone magnetometers suffer magnetic interference. GPS course gives true vehicle travel direction and prevents red-light jitter when speed drops below `2.0 m/s`. |
| **Stationary or Handheld (`speed < 2.0 m/s`)** | **Android Rotation Vector Sensor (`Sensor.TYPE_ROTATION_VECTOR`) + `GeomagneticField` Declination Correction** | Uses accelerometer + gyroscope + magnetometer fusion (`SensorManager.getRotationMatrixFromVector`) adjusted for true north via `GeomagneticField(lat, lon, alt, time)` so rotating the phone in your hand smoothly rotates the directional arrow. |
| **Low-Pass Angular Smoothing** | Shortest-arc circular interpolation (`lerpAngleDegrees`) | Prevents `359° -> 1°` wrap-around snapping and smooths noisy raw sensor ticks. |

---

## 3. Geodesic Concentric Range Rings (`1 mi`, `2.5 mi`, `5 mi`)
* **Exact Radii:**
  * Ring 1: **1.0 mile** (`1,609.344 meters`)
  * Ring 2: **2.5 miles** (`4,023.360 meters`)
  * Ring 3: **5.0 miles** (`8,046.720 meters`)
* **Why Geodesic Circles Instead of Fixed Screen Pixels:** A fixed pixel radius becomes inaccurate as soon as you zoom in/out or change latitude (`cos(lat)` Web Mercator scale distortion). `RangeRingGeometryBuilder.kt` computes true spherical/WGS84 geodesic circle polygons (`72` vertices per ring, every `5°` of azimuth) around the current `(latitude, longitude)` and places label anchor points along the north (`0°`) or heading azimuth so MapLibre renders crisp dashed range rings and `1 mi` / `2.5 mi` / `5 mi` badges at any zoom level.
* **Update Throttling:** Range ring polygon vertices are regenerated only when the user moves **`>= 25 meters`** (avoiding unnecessary GeoJSON re-serialization on sub-meter stationary GPS drift), while the blue dot and directional arrow rotate smoothly on every sensor/GPS tick.

---

## 4. Files Included in This Standalone Module
1. `LOCATION_RINGS_DOCUMENTATION.md` — Architecture, sensor fusion logic, and geodesic math reference.
2. `AGENT_INTEGRATION_PROMPT.md` — Self-contained prompt for external coding agents to wire this module into `MainActivity`, `GeoCarAppService`, `LiveGeoRepository`, and `WidgetSnapshotRenderer`.
3. `app/src/main/java/com/geoauto/app/location/HeadingSensorFusion.kt` — Fuses `TYPE_ROTATION_VECTOR` (with true-north magnetic declination) and `Location.bearing` (`>= 2.0 m/s` driving threshold) with circular low-pass smoothing.
4. `app/src/main/java/com/geoauto/app/map/RangeRingGeometryBuilder.kt` — Generates WGS84 geodesic `FeatureCollection` polygons and label points for `1.0 mi`, `2.5 mi`, and `5.0 mi` concentric rings.
5. `app/src/main/java/com/geoauto/app/map/LocationAndRangeOverlayManager.kt` — Creates and updates MapLibre `GeoJsonSource`, `CircleLayer` (blue dot + white halo), `SymbolLayer` (programmatically drawn directional arrow bitmap rotated by `iconRotate`), `LineLayer` (concentric range rings), and `SymbolLayer` (`1 mi`, `2.5 mi`, `5 mi` labels) for both phone and Android Auto maps.
6. `app/src/main/java/com/geoauto/app/map/WidgetLocationAndRingsDrawer.kt` — Companion `Canvas` renderer for `HomeScreenWidget-Module`'s `WidgetSnapshotRenderer` so the home-screen widget also shows the blue dot, directional arrow, and `1 / 2.5 / 5 mi` rings.
