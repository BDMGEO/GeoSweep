# Layer rendering performance

This page documents the lightweight trace instrumentation, proposed performance budgets, and hardware capture protocol for GeoSweep (`app.geosweep`).

## Implemented trace instrumentation

Synchronous `android.os.Trace` (Perfetto / systrace) sections are routed through [`PerfTrace`](../app/src/main/java/com/geoauto/app/map/PerfTrace.kt), which acts as a no-op when `android.os.Trace` is unavailable (for example, in JVM unit tests).

| Trace section | Source location | Measures |
| --- | --- | --- |
| `geosweep.ogcLayers.apply` | [`OgcLayerStyleController.kt`](../app/src/main/java/com/geoauto/app/map/OgcLayerStyleController.kt) | Full diff/apply pass for user OGC layers |
| `geosweep.ogcLayers.add` | [`OgcLayerStyleController.kt`](../app/src/main/java/com/geoauto/app/map/OgcLayerStyleController.kt) | Adding a new or changed raster/vector source and layer |
| `geosweep.ogcLayers.opacity` | [`OgcLayerStyleController.kt`](../app/src/main/java/com/geoauto/app/map/OgcLayerStyleController.kt) | In-place opacity update on an unchanged layer |
| `geosweep.framePool.syncWindow` | [`SlidingRasterFramePool.kt`](../app/src/main/java/com/geoauto/app/temporal/SlidingRasterFramePool.kt) | Bounding and reconciling the mounted raster frame window (`<= 6` phone, `<= 3` car/pressure) |
| `geosweep.framePool.mount` | [`SlidingRasterFramePool.kt`](../app/src/main/java/com/geoauto/app/temporal/SlidingRasterFramePool.kt) | Mounting a raster frame source/layer at `PRELOAD_OPACITY` (`0.001f`) with `rasterFadeDuration = 0` |
| `geosweep.framePool.evict` | [`SlidingRasterFramePool.kt`](../app/src/main/java/com/geoauto/app/temporal/SlidingRasterFramePool.kt) | Removing an out-of-window raster layer and source |
| `geosweep.playback.activateFrame` | [`TemporalPlaybackController.kt`](../app/src/main/java/com/geoauto/app/temporal/TemporalPlaybackController.kt) | Showing the next radar frame before hiding the previous frame on `mapDispatcher` |

No credentials, URLs, or coordinates are recorded in trace section names. Suspending preload work is intentionally not wrapped across dispatcher switches because `android.os.Trace` sections are thread-local.

### In-app Diagnostics panel

[`PerfTrace`](../app/src/main/java/com/geoauto/app/map/PerfTrace.kt) also maintains bounded in-memory rolling stats (up to 32 sections: `count`, `lastMs`, `avgMs`, `maxMs`) and publishes snapshots lazily only while a collector is attached. Open **Diagnostics → Rendering Performance** (Card 5 in [`DiagnosticsSheet.kt`](../app/src/main/java/com/geoauto/app/ui/diagnostics/DiagnosticsSheet.kt), directly below **Per-Layer Tile Cache & Hit Rate**) to view live timings or tap **Reset**.

### Applied rendering optimizations

- **Viewport requests**. Phone and Android Auto disable lower-zoom prefetching and mount one scan while paused. Playback prepares one additional scan unless under severe pressure. To check reuse, pause on a fixed archive time, note the zoom and view, then reopen the same view. Compare disk hits, downloads, and HTTP 304 responses in Diagnostics. MapLibre can satisfy a request before it reaches OkHttp, so an unchanged counter alone cannot prove a cache miss.
- **Cached style anchor**. [`MapLibreTemporalLayerPortAdapter`](../app/src/main/java/com/geoauto/app/map/MapLibreTemporalLayerPortAdapter.kt) caches the anchor layer ID per style on both phone and Android Auto.
- **Minimal layer reordering:** [`OgcLayerStyleController.kt`](../app/src/main/java/com/geoauto/app/map/OgcLayerStyleController.kt) preserves the matching prefix of unchanged enabled layers and re-inserts only from the first diverged index onward when layer order changes.
- **Aligned catalog temporal `maxZoom`:** [`MainActivity.kt`](../app/src/main/java/com/geoauto/app/ui/MainActivity.kt) lowered static catalog temporal raster `maxZoom` from `12f` to `SlidingRasterFramePool.RADAR_MAX_ZOOM` (`10f`).

### Checking Tile Requests

1. For a controlled check, run `./gradlew :app:connectedSideloadDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.geoauto.app.map.ViewportTilesTest` with a connected test device. The test checks the exact source coordinates on a fresh and a restored map. The fixture intercepts MapLibre calls before network access.
2. For an end-to-end comparison, use a test service you control. Record build, device, view size, layer, fixed timestamp, source zoom, and cache state. Reset counters without clearing tiles. Keep other surfaces and widgets idle. Record Diagnostics and server request counts for the initial view, a pan away and back, one loop, and a normal restart. Capture each session separately.
3. Keep the view fixed and vary just the time or source zoom. Expect separate requests for distinct tile URLs. Verify a fresh disk hit, a conditional 304 after expiry, and a new body when a validator changes. An unchanged HTTP counter can also mean MapLibre served the tile internally.
4. On the controlled service, return HTTP 429 with `Retry-After`. Confirm that a fresh tile still renders and that misses do not reach the server during cooldown. Count local blocks separately from upstream 429s. Compare equal-duration runs with the same camera path and cache state before drawing conclusions about rate limits.
5. With a full Android Auto host, run `./tools/android/start_android_auto.ps1` as described in [emulator setup](../START-EMULATOR.md). Repeat the checks while parked. Verify one selected scan while paused, at most one lookahead scan while playing, and no new radar requests while hidden. Account for different phone and car viewports.

## Proposed performance budgets (not yet validated on target hardware)

These targets are proposals pending owner confirmation and GPU-accelerated measurement:

| Metric | Proposed budget | Target |
| --- | --- | --- |
| Main-thread frame swap (`geosweep.playback.activateFrame`) | `< 16 ms` | Physical phone |
| Phone UI frame time (p90 / p99) | `< 16.7 ms` / `< 33 ms` | Physical phone, radar playback active |
| Car renderer frame rate | `<= 30 fps` normal, `<= 10 fps` at `THERMAL_STATUS_SEVERE` | Physical phone + Android Auto DHU |
| Steady PSS growth over 10-minute radar soak | `< 5%` after warm-up | Physical phone |

## Observed baseline (software GL only — non-representative)

On `GeoAuto_API_35` (`emulator-5554`, API 35, `app.geosweep.debug`, `ro.hardware.egl=emulation`, radar playback not confirmed active), a single cold-start sample 20 s after launch recorded:

- Cold launch (`am start -W`): `TotalTime: 7653 ms`, `WaitTime: 7659 ms`
- `gfxinfo`: `11` frames rendered, `11` janky (`100.00%`), p50 `200 ms`, p90 `3700 ms`, p95/p99 `4100 ms`
- `meminfo`: `TOTAL PSS: 137121 KiB`

Software-rendered emulator frames cannot establish real GPU timing, jank rate, thermal behavior, or battery life. Do not use these values for release gating or public claims.

## Hardware verification protocol (`[!] Blocked on External Asset`)

Run the following on a physical Android 11–16 device (or a GPU-accelerated AVD with `-gpu host`) using a release-equivalent build. Record device model, API level, GL renderer (`dumpsys SurfaceFlinger`), network type, and whether location was simulated.

1. **Perfetto / `gfxinfo` capture during 60 s radar playback** (`[!] Blocked on External Asset` — requires physical device or `-gpu host` AVD):
   ```powershell
   adb shell dumpsys gfxinfo app.geosweep reset
   # Enable US NEXRAD radar playback and let it loop for 60 seconds
   adb shell dumpsys gfxinfo app.geosweep framestats
   ```
2. **10-minute memory and thermal soak** (`[!] Blocked on External Asset`):
   Sample every 30 s while radar playback loops continuously:
   ```powershell
   adb shell dumpsys meminfo app.geosweep
   adb shell dumpsys thermalservice
   adb shell dumpsys gfxinfo app.geosweep
   ```
3. **Android Auto 30 fps / 10 fps thermal path** (`[!] Blocked on External Asset` — requires physical phone with full `com.google.android.projection.gearhead` and DHU; see [manual steps](manual-steps.md#3-live-android-auto-dhu-and-real-vehicle-protocol-u-21)).
4. **Macrobenchmark module (`FrameTimingMetric` / `StartupTimingMetric`)** (`[!] Blocked on External Asset` — offline Gradle cache in this workspace has no `androidx.benchmark` artifacts, and `settings.gradle.kts` currently includes only `:core` and `:app`).
