# Task: Integrate Blue Location Dot, Directional Heading Arrow & Concentric Range Rings (1, 2.5, 5 mi)

## Context
Read `ARCHITECTURE_AND_NOTES.md`, `ENGINEERING_FINDINGS_AND_REMEDIATION.md`, and the standalone files inside `LocationHeadingAndRangeRings-Module/`:
- `LocationHeadingAndRangeRings-Module/LOCATION_RINGS_DOCUMENTATION.md`
- `LocationHeadingAndRangeRings-Module/app/src/main/java/com/geoauto/app/location/HeadingSensorFusion.kt`
- `LocationHeadingAndRangeRings-Module/app/src/main/java/com/geoauto/app/map/RangeRingGeometryBuilder.kt`
- `LocationHeadingAndRangeRings-Module/app/src/main/java/com/geoauto/app/map/LocationAndRangeOverlayManager.kt`
- `LocationHeadingAndRangeRings-Module/app/src/main/java/com/geoauto/app/map/WidgetLocationAndRingsDrawer.kt`

## Objective
Render the user's live position on every map surface (Phone MapLibre `MapView`, Android Auto Car `Surface`, and Home-Screen Glance Widget) as a **blue location dot with a directional heading arrow** (reflecting phone compass orientation when stationary/handheld and GPS travel course when driving), surrounded by **concentric geodesic distance rings at 1 mi, 2.5 mi, and 5 mi**.

## Integration Requirements

1. **Copy Module Files into `GeoAutoMap/app/src/main/`:**
   - Place `HeadingSensorFusion.kt` under `java/com/geoauto/app/location/`.
   - Place `RangeRingGeometryBuilder.kt`, `LocationAndRangeOverlayManager.kt`, and `WidgetLocationAndRingsDrawer.kt` under `java/com/geoauto/app/map/`.

2. **Wire `HeadingSensorFusion` into `LiveGeoRepository.kt`:**
   - Initialize and start `HeadingSensorFusion` alongside `FusedLocationProvider` inside `LiveGeoRepository.startLocationUpdates(context)`.
   - Feed every incoming `android.location.Location` fix into `headingSensorFusion.onLocationUpdate(location)` so it automatically switches between device `TYPE_ROTATION_VECTOR` compass heading (when `speed < 2.0 m/s`, compensated for true north via `GeomagneticField`) and GPS course-over-ground (`when speed >= 2.0 m/s`).
   - Expose `fusedHeadingDegrees: Float` and `headingSource: String` (`"COMPASS"` vs `"GPS_COURSE"`) on `LiveGeoState`.

3. **Wire `LocationAndRangeOverlayManager` into Phone (`MainActivity.kt`) & Android Auto (`GeoCarAppService.kt`):**
   - Inside `MainActivity`'s `MapView` `styleLoadedCallback` (and whenever the basemap style reloads on Day/Night theme switch), call `LocationAndRangeOverlayManager.installLayers(style)`.
   - Collect `LiveGeoRepository.state` in `MainActivity` and call `LocationAndRangeOverlayManager.updateLocationAndRings(style, state.latitude, state.longitude, state.fusedHeadingDegrees)` so the blue dot, directional arrow, and `1 mi`, `2.5 mi`, `5 mi` concentric rings stay synchronized in real time.
   - Apply the exact same `installLayers(style)` and `updateLocationAndRings(...)` calls inside `GeoCarAppService.kt` / `CarMapRenderer` so the Android Auto head unit displays the blue dot, travel arrow, and `1 / 2.5 / 5 mi` range rings above the basemap and below or above active OGC overlays cleanly.
   - Add a toggle chip/switch in the phone HUD / Layer Manager to show/hide the range rings (`showRangeRings: Boolean`, default `true`).

4. **Wire `WidgetLocationAndRingsDrawer` into `HomeScreenWidget-Module` (`WidgetSnapshotRenderer.kt`):**
   - Replace the plain GPS circle drawing in `WidgetSnapshotRenderer.kt` with `WidgetLocationAndRingsDrawer.drawRingsAndLocationPuck(...)` so the resizable home-screen widget also renders the `1 mi`, `2.5 mi`, and `5 mi` concentric rings, labels, blue dot, and rotated directional arrow at the widget's current zoom scale.

5. **Verification:**
   - Update `ARCHITECTURE_AND_NOTES.md` with details on the `TYPE_ROTATION_VECTOR` + GPS course sensor fusion and geodesic `1 / 2.5 / 5 mi` ring generation.
   - Verify clean compilation with `./gradlew assembleDebug` using JDK 17 and test both stationary phone rotation and GPX route playback on `Pixel_Standard_API35`, `Pixel_XL_Ultra_API35`, and the Android Auto Desktop Head Unit (DHU).
