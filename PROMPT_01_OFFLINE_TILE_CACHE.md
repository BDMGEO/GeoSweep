# Task: Implement Offline Tile Caching for Baseline Basemap Imagery & Select Static OGC Services

## Context
Read `ARCHITECTURE_AND_NOTES.md` and inspect the existing `GeoAutoMap` Android project (`com.geoauto.app`), specifically:
- `app/src/main/java/com/geoauto/app/data/LiveGeoRepository.kt`
- `app/src/main/java/com/geoauto/app/ui/MainActivity.kt`
- `app/src/main/java/com/geoauto/app/car/GeoCarAppService.kt`
- `app/build.gradle.kts`

This app uses **MapLibre Native for Android** (`org.maplibre.gl:android-sdk`), **Jetpack Compose** for the phone UI, and the **Android for Cars App Library** (`NavigationTemplate`) for Android Auto.

## Objective
Add a reliable **offline tile caching system** so the app remains usable in cellular dead zones while driving. The cache must support:
1. **Baseline Basemap** (imagery and/or vector basemap style).
2. **Select Non-Real-Time OGC API - Tiles Services** (e.g., static reference layers, terrain/hillshade, boundaries, or slowly changing datasets).
3. **Strict Separation from Real-Time Data:** Real-time overlays (e.g., live radar, storm tracks, live GeoJSON telemetry) and **OGC API - EDR** point-identify queries must remain network-only and degrade gracefully when offline without blocking map rendering.

## Technical Requirements

### 1. Layer Classification & Configuration Model
- Refactor layer definitions into a structured model (e.g., `MapLayerConfig`) with fields:
  - `id`, `name`, `urlTemplate`, `type` (`RASTER` or `VECTOR`), `sourceLayer` (if vector)
  - `cachePolicy`: `OFFLINE_CACHEABLE` (basemap + select static OGC layers) vs. `REALTIME_NETWORK_ONLY`
  - `minZoom`, `maxZoom`, `opacity`, `enabled`
- Preserve **OGC API - Tiles** path ordering (`WebMercatorQuad/{z}/{y}/{x}`, i.e., `tileMatrix/tileRow/tileCol`) for all OGC tile URLs.

### 2. Offline Caching Engine
- **MapLibre Native `OfflineManager`:** Use MapLibre's `OfflineManager` and `OfflineTilePyramidRegionDefinition` to download and store basemap + `OFFLINE_CACHEABLE` style regions by bounding box and zoom range (defaulting to a practical driving range like `z6–z14` with configurable max zoom).
- **Standalone Static OGC Tile Caching (if outside the base style JSON):** Ensure static OGC `RasterSource`/`VectorSource` tiles are either included in the cached style definition or backed by a persistent local disk cache / MBTiles store so they load seamlessly with zero network connectivity.
- **Background Execution & Resilience:** Run region downloads off the main thread (`Dispatchers.IO` or `WorkManager` / foreground service notification) so large downloads are not killed by Samsung One UI (S22 Ultra) or Pixel battery optimization.
- **Storage Controls:** Enforce a configurable tile/MB ceiling (or expose MapLibre's `setOfflineMapboxTileCountLimit` / storage cap), track download progress via `StateFlow`, and support **pause, resume, cancel, and delete** for saved regions.

### 3. Phone UI (Jetpack Compose — Responsive for Regular Pixel, Pixel XL & S22 Ultra)
- Add a compact **"Offline Maps"** modal bottom sheet or screen accessible from `MainActivity.kt` (using `safeDrawingPadding()` and compact spacing so it fits cleanly on standard 6.1"–6.3" Pixel screens as well as XL/Ultra displays).
- Allow the user to:
  1. Download the **current map viewport** as a named offline region.
  2. Pick the **zoom range** and toggle which `OFFLINE_CACHEABLE` OGC layers are included.
  3. View **live download progress**, total **storage used (MB)**, and **delete** existing regions.

### 4. Android Auto Behavior (`GeoCarAppService.kt`)
- Do **not** add region-download controls to Android Auto (keep management phone-only for driver safety).
- Ensure the Android Auto map surface automatically renders cached basemap and static OGC tiles when offline.
- When network connectivity is unavailable, display a concise non-blocking status in the `NavigationTemplate` info strip (e.g., `"Offline Mode — Cached Map Active"`) instead of failing or spamming retries on real-time feeds/EDR.

## Deliverables & Acceptance Criteria
1. Implement all necessary Kotlin classes (`OfflineCacheManager.kt`, updated `MapLayerConfig`, `LiveGeoRepository.kt`, `MainActivity.kt` UI, and `GeoCarAppService.kt` offline status handling).
2. Add any required permissions or Gradle dependencies cleanly to `AndroidManifest.xml` and `app/build.gradle.kts`.
3. Update `ARCHITECTURE_AND_NOTES.md` with a concise summary of the offline storage path, cache eviction/management behavior, and any MapLibre `OfflineManager` quirks encountered.
4. Ensure the project compiles cleanly with `./gradlew assembleDebug` using JDK 17.
