# Task: Add Network Diagnostics, Layer Cache Statistics & 6-Hour Temporal Tile Playback

## Context
Read `ARCHITECTURE_AND_NOTES.md` and inspect the existing `GeoAutoMap` Android project (`com.geoauto.app`), including:
- `app/src/main/java/com/geoauto/app/data/LiveGeoRepository.kt`
- `app/src/main/java/com/geoauto/app/data/OfflineCacheManager.kt` (if already implemented)
- `app/src/main/java/com/geoauto/app/ui/MainActivity.kt`
- `app/src/main/java/com/geoauto/app/car/GeoCarAppService.kt`
- `app/build.gradle.kts`

This app uses **MapLibre Native for Android**, **Jetpack Compose** for the phone UI, and the **Android for Cars App Library** (`NavigationTemplate`) for Android Auto.

## Objective
Implement three integrated capabilities:
1. **Live Network Information:** Monitor active transport, connectivity quality, and API/tile network throughput.
2. **Layer Cache Statistics:** Track per-layer tile cache utilization, hit/miss ratios, and storage footprint.
3. **Last 6-Hour Temporal Playback:** Animate time-enabled tile services (e.g., OGC API - Tiles with `datetime` / temporal dimensions, radar, or satellite overlays) across the past 6 hours to visualize movement directly on the map.

---

## Technical Requirements

### 1. Network Information Telemetry (`NetworkMonitor.kt`)
- Use Android `ConnectivityManager.NetworkCallback` (API 26+) to observe real-time network state via `StateFlow<NetworkStats>`:
  - Active transport type: `WIFI`, `CELLULAR`, `VPN` (e.g., Tailscale), or `OFFLINE`
  - Metered vs. unmetered status (`NET_CAPABILITY_NOT_METERED`)
  - Downstream/upstream link bandwidth estimates (`linkDownstreamBandwidthKbps`)
  - Last measured HTTP latency (ms) and recent failure count from an `OkHttp` interceptor shared across EDR and tile requests
  - Session bytes downloaded (tile + EDR traffic)

### 2. Layer Cache Statistics (`CacheStatsTracker.kt`)
- Track and expose `StateFlow<Map<String, LayerCacheStats>>` per configured map layer:
  - `layerId`, `layerName`, `cachePolicy` (`OFFLINE_CACHEABLE` vs. `REALTIME_NETWORK_ONLY`)
  - Total disk size (MB) and cached tile count (from MapLibre `OfflineManager` / local disk cache directory)
  - Session **cache hits**, **network fetches**, **hit rate (%)**, and **last updated timestamp**
- Provide a helper to clear an individual layer's cache or reset session counters without deleting saved offline basemap regions.

### 3. Last 6-Hour Tile Playback Engine (`TemporalPlaybackController.kt`)
- Support time-enabled tile layers (e.g., OGC API - Tiles with a `datetime` query parameter or timestamped tile URL template such as `.../WebMercatorQuad/{z}/{y}/{x}?datetime={isoTimestamp}`).
- **Timeline Generation:**
  - Build a rolling **6-hour window** ending at the latest available server timestamp (or current UTC time rounded to the layer's cadence—default configurable step such as **10-minute** or **15-minute** intervals, yielding 24–36 frames).
  - Support querying OGC collection temporal extent (`/collections/{id}`) when available, with a clean fallback to fixed interval generation.
- **Smooth MapLibre Frame Rendering (No Flickering):**
  - Do **not** tear down and recreate a single `RasterSource` on every frame (which causes blank flashing).
  - Preload/manage a ring buffer of MapLibre `RasterSource` / `RasterLayer` instances (or swap layer visibility/opacity via `PropertyFactory.rasterOpacity(...)`) so only the active timestamp frame has `opacity = userOpacity` and inactive frames have `opacity = 0f`.
  - Prefetch frames in the background on `Dispatchers.IO` and track `framesLoaded / totalFrames` so playback stays smooth even on cellular connections.
- **Playback Controls State (`StateFlow<PlaybackState>`):**
  - `isPlaying`, `currentFrameIndex`, `timestamps: List<Instant>`, `playbackSpeed` (`1x`, `2x`, `4x`), `loopPauseMs` (brief dwell on the latest frame before looping), and `isBuffering`.

### 4. Phone UI (Jetpack Compose — Responsive for Regular Pixel, Pixel XL & S22 Ultra)
- **Playback Bar (Map Overlay):**
  - Compact floating control bar above the bottom HUD (respecting `safeDrawingPadding()` so it fits cleanly on 6.1"–6.3" standard Pixel screens as well as XL/Ultra displays):
    - **Play / Pause** button
    - **6-hour timeline scrubber (`Slider`)** with local-time timestamp badge (e.g., `12:40 PM (-0h 30m)`)
    - **Speed toggle** (`1x / 2x / 4x`) and subtle buffering indicator
- **Network & Cache Diagnostics Sheet:**
  - Accessible via a compact status pill/icon on the map HUD showing current transport (`5G` / `Wi-Fi` / `VPN` / `Offline`).
  - Displays live network metrics (transport, latency, session MB, metered warning) and a per-layer breakdown table/list of cache size (MB), tile count, hit rate (%), and a **Clear Layer Cache** button.

### 5. Android Auto Behavior (`GeoCarAppService.kt`)
- Keep Android Auto strictly driver-safe:
  - Do **not** render scrubbers or dense diagnostics tables on the car display.
  - Add a single **Play / Pause 6h Loop** action button to the `NavigationTemplate` `ActionStrip` (alongside **Identify Here**).
  - When playing, animate the same `TemporalPlaybackController` frames on the Car `Surface` and show the active frame's concise local timestamp + network status (e.g., `Radar 12:50 PM • 5G` or `Offline • Cached`) in the `NavigationTemplate` info strip.

---

## Deliverables & Acceptance Criteria
1. Implement `NetworkMonitor.kt`, `CacheStatsTracker.kt`, and `TemporalPlaybackController.kt`, and wire them into `LiveGeoRepository.kt`, `MainActivity.kt`, and `GeoCarAppService.kt`.
2. Preserve **OGC API - Tiles** `{z}/{y}/{x}` (`tileMatrix/tileRow/tileCol`) ordering and **OGC API - EDR** `POINT(lon lat)` ordering.
3. Update `ARCHITECTURE_AND_NOTES.md` with the temporal frame-buffering strategy, memory/layer limits used for MapLibre, and how `NetworkCallback` / cache stats are measured.
4. Verify the project compiles cleanly with `./gradlew assembleDebug` using JDK 17.
