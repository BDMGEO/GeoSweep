# GeoAutoMap — Comprehensive Engineering Findings, Gap Assessment & Implementation Guide

> **Workspace status:** This document records the original assessment and
> remediation targets. The phone offline/diagnostics and temporal UI, OGC
> discovery/layer UI, Keystore credential storage, location foreground service,
> widget integration, and car playback/date-stamp UI have since been integrated.
> Build/unit-test and Android 35 emulator smoke-test results, as well as items
> still requiring host/device validation, are tracked in `AGENTS.md`,
> `ARCHITECTURE_AND_NOTES.md`, and `ENGINEERING_FINDINGS_AND_REMEDIATION_v2.md`.

## 1. Executive Summary Table of All Findings (24 Findings)

| ID | Category | Finding / Perceived Gap | Severity | Target Components | Summary of Remediation |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **F-01** | OGC Standards | **OGC API - Tiles Path Order (`{z}/{y}/{x}` vs. `{z}/{x}/{y}`)** | Critical | `LiveGeoRepository.kt`, `MainActivity.kt` | Enforce `{z}/{y}/{x}` (`tileMatrix/tileRow/tileCol`) and `WebMercatorQuad` (`EPSG:3857`) in all MapLibre `TileSet` templates. |
| **F-02** | OGC Standards | **OGC API - EDR WKT Axis Order (`POINT(lon lat)`)** | Critical | `OgcEdrClient.kt` | Strictly format WKT `coords=POINT($lon $lat)` in `CRS84` with longitude first, latitude second. |
| **F-03** | Android Auto | **Sideloaded APK Hidden on Android Auto Head Units** | Critical | Device / Manifest / `GeoCarAppService.kt` | Require Android Auto Developer Mode -> *Unknown sources* on phone; return `ALLOW_ALL_HOSTS_VALIDATOR` for personal sideloading. |
| **F-04** | Android Auto | **Missing MapLibre Offscreen/External `Surface` Binding** | Critical | `GeoCarAppService.kt`, `CarMapRenderer.kt` | Attach a MapLibre `MapView` / custom `MapRenderer` to `SurfaceContainer.surface` with `EGL` lifecycle guards. |
| **F-05** | Android Auto | **Split-Screen (Coolwalk) & `stableArea` Clipping** | High | `GeoCarAppService.kt` | Listen to `onSurfaceChanged` and `onStableAreaChanged` to dynamically pad MapLibre camera and anchor overlays inside `stableArea`. |
| **F-06** | Android Auto | **Coexistence Collision with Google Maps / Waze** | High | `GeoCarAppService.kt` | Omit `NavigationManager.navigationStarted()` during passive geospatial overlay viewing so active turn-by-turn navigation in other apps is not cancelled. |
| **F-07** | Android Auto | **Head Unit Pan, Zoom & Rotary Gesture Support** | Medium | `GeoCarAppService.kt` | Implement `SurfaceCallback.onScroll`, `onScale`, and `MapActionStrip` zoom/recenter controls. |
| **F-08** | Offline & Caching | **No Offline Basemap or Static OGC Tile Caching** | High | `OfflineCacheManager.kt`, `MainActivity.kt` | Partition layers into `OFFLINE_CACHEABLE` vs. `REALTIME_NETWORK_ONLY` and use MapLibre `OfflineManager` for bounding-box regions. |
| **F-09** | Offline & Caching | **Missing Offline MapLibre Glyphs & Sprites** | High | `app/src/main/assets/`, style JSON | Bundle fallback local PBF glyphs and sprite sheets or ensure `OfflineManager` caches remote font/sprite endpoints so labels do not vanish offline. |
| **F-10** | Telemetry & Stats | **No Live Network Transport or Latency Monitoring** | High | `NetworkMonitor.kt`, `OkHttp` | Use `ConnectivityManager.NetworkCallback` + `OkHttp` interceptor to track Wi-Fi/5G/VPN/Offline, metered status, latency, and session bytes. |
| **F-11** | Telemetry & Stats | **No Per-Layer Cache Hit/Miss & Disk Size Statistics** | Medium | `CacheStatsTracker.kt` | Track disk footprint (MB), cached tile count, session hit/miss ratio, and per-layer cache clearing. |
| **F-12** | Temporal Playback | **No 6-Hour Temporal Tile Playback Engine** | High | `TemporalPlaybackController.kt` | Implement a rolling 6-hour timeline with preloaded MapLibre raster layer opacity swapping (`0f` vs. active opacity) to eliminate frame flicker. |
| **F-13** | UI / Visualization | **No Bottom-Left Date Stamp & Moving-Dot Timeline Chart** | High | `TemporalDateStampOverlay.kt`, `GeoCarAppService.kt` | Render a bottom-left date/time card with a Canvas line chart (`-6h` to `Now`) and smoothly animated position dot on both phone and car displays. |
| **F-14** | Telemetry & Safety | **Stale-Data / Feed-Lag Indicator Missing** | Medium | `TemporalDateStampOverlay.kt` | Flag the date stamp badge amber/red when the newest frame lags wall-clock time by >20–30 minutes. |
| **F-15** | Configuration | **Hardcoded OGC Endpoints & Lack of `/collections` Discovery** | High | `OgcDiscoveryClient.kt`, `LayerManagerSheet.kt` | Query `/collections` dynamically to discover tile matrix sets and EDR parameters; add UI for layer toggling, opacity, and z-ordering. |
| **F-16** | Portability | **No JSON Config Export / Import Across Devices** | Medium | `ConfigPortabilityManager.kt` | Export/import OGC endpoints, layer presets, and unit preferences as portable JSON for seamless S22 Ultra -> Pixel XL migration. |
| **F-17** | Security & Auth | **No Authenticated OGC Endpoint Support** | High | `AuthInterceptor.kt` | Store API keys / Bearer tokens in `EncryptedSharedPreferences` and inject headers automatically on tile and EDR requests. |
| **F-18** | OGC EDR | **Single-Scalar EDR Only (No Time-Series or Vertical `z`)** | Medium | `OgcEdrClient.kt` | Support `datetime` interval queries for 6-hour point sparklines on the phone and optional vertical `z` level parameters. |
| **F-19** | Driving UX | **No Camera Follow Modes or Stationary Bearing Lock** | High | `CameraController.kt` | Support Heading-Up vs. North-Up modes, speed-based zoom, 1-tap Recenter, and lock bearing when `speed < 2.0 m/s` to prevent red-light map spin. |
| **F-20** | Driving UX | **No Automatic Day / Night Basemap Switching** | High | `MainActivity.kt`, `GeoCarAppService.kt` | Observe `carContext.isDarkMode` and system dark theme to automatically switch between light and night MapLibre styles. |
| **F-21** | OS Lifecycle | **Background GPS Throttling on Screen Lock (One UI / Pixel)** | High | `GeoForegroundLocationService.kt`, `AndroidManifest.xml` | Run `FusedLocationProvider` inside a `foregroundServiceType="location"` service while active on Android Auto. |
| **F-22** | Driving UX | **Missing Colorbar Legend, Unit Conversion & Threshold Alerts** | Medium | `LegendOverlay.kt`, `UnitConverter.kt` | Display continuous raster color ramps, convert SI units (m/s, K, °C) to Imperial/Metric, and trigger `CarToast` alerts on polygon/threshold entry. |
| **F-23** | Data & Diagnostics | **No Drive Track Recording or In-App HTTP/JSON Log Inspector** | Low–Med | `TrackRecorder.kt`, `DiagnosticsLogger.kt` | Record GPS + sampled EDR values to `.geojson`/`.gpx` and retain an in-memory ring buffer of recent HTTP events for field debugging. |
| **F-24** | Build & Thermal | **Debug Keystore Wipe Risk & Thermal FPS Throttling** | Medium | `app/build.gradle.kts`, `CarMapRenderer.kt` | Configure a persistent local `release.jks` signing key so upgrades preserve offline caches, and cap Car `Surface` rendering at 30 fps. |

---

## 2. Detailed Findings, Code & Implementation Instructions

---

### F-01: OGC API - Tiles Path Order (`{z}/{y}/{x}` vs. `{z}/{x}/{y}`)
* **Perceived Finding:** Standard XYZ/Slippy Map tile templates order coordinates as `{z}/{x}/{y}` (`zoom / column / row`). OGC API - Tiles (`Core` / `TileMatrixSet`) specifies paths as `.../tiles/{tileMatrixSetId}/{tileMatrix}/{tileRow}/{tileCol}`, placing `tileRow` (`y`) before `tileCol` (`x`). Using `{z}/{x}/{y}` scrambles tiles across hemispheres. Additionally, MapLibre Native does not reproject raster tiles on the fly from `WorldCRS84Quad` (`EPSG:4326`).
* **Implementation Instructions:**
  1. Normalize all OGC API - Tiles URLs to use `WebMercatorQuad` (`EPSG:3857`) and `{z}/{y}/{x}`.
  2. When parsing `/collections/{id}/tiles/{tileMatrixSetId}` metadata JSON, auto-replace `{tileMatrix}`, `{tileRow}`, and `{tileCol}` tokens with `{z}`, `{y}`, and `{x}`.
* **Code:**
```kotlin
object OgcTileUrlNormalizer {
    fun normalizeOgcTemplate(rawHref: String): String {
        return rawHref
            .replace("{tileMatrixSetId}", "WebMercatorQuad")
            .replace("{tileMatrix}", "{z}")
            .replace("{tileRow}", "{y}")
            .replace("{tileCol}", "{x}")
    }
}
```

---

### F-02: OGC API - EDR WKT Axis Order (`POINT(lon lat)`)
* **Perceived Finding:** Android `android.location.Location` and MapLibre `LatLng` expose `latitude` first and `longitude` second. OGC API - Environmental Data Retrieval (EDR) `coords` WKT parameters in `CRS84` strictly mandate `POINT(longitude latitude)`. Reversing them queries the wrong coordinates or fails with HTTP 400.
* **Implementation Instructions:**
  1. Encapsulate WKT formatting inside `OgcEdrClient` so callers never manually concatenate coordinate strings.
  2. Clamp/validate latitude `[-90.0, 90.0]` and longitude `[-180.0, 180.0]` prior to dispatch.
* **Code:**
```kotlin
fun formatCrs84Point(lon: Double, lat: Double): String {
    require(lon in -180.0..180.0 && lat in -90.0..90.0) {
        "Invalid CRS84 coordinates: lon=$lon, lat=$lat"
    }
    return "POINT(%.6f %.6f)".format(java.util.Locale.US, lon, lat)
}
```

---

### F-03: Sideloaded APK Hidden on Android Auto Head Units
* **Perceived Finding:** Android Auto hides non-Play-Store (`adb install`) apps by default unless Developer Mode *Unknown sources* is enabled on the phone, and `CarAppService` rejects unrecognized head unit signatures unless a permissive `HostValidator` is configured for personal builds.
* **Implementation Instructions:**
  1. On each physical phone (S22 Ultra, Pixel XL, standard Pixel) and emulator: open **Settings -> Android Auto -> tap Version 10 times -> 3-dot menu -> Developer settings -> enable Unknown sources**.
  2. Return `HostValidator.ALLOW_ALL_HOSTS_VALIDATOR` in `GeoCarAppService.createHostValidator()` for personal debug/release sideloaded builds.
* **Code:**
```kotlin
override fun createHostValidator(): HostValidator {
    return HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
}
```

---

### F-04: Missing MapLibre Offscreen/External `Surface` Binding for Android Auto
* **Perceived Finding:** The initial `GeoCarAppService.kt` draft defines `SurfaceCallback` stubs without attaching a MapLibre renderer to `SurfaceContainer.surface`. Without an OpenGL surface binding, the Android Auto head unit renders only a blank background behind `NavigationTemplate`.
* **Implementation Instructions:**
  1. Create a dedicated `CarMapRenderer` class managing a `MapView` bound to a `VirtualDisplay` + `Presentation` backed by `SurfaceContainer.surface`.
  2. Synchronize `onSurfaceAvailable`, `onSurfaceChanged`, and `onSurfaceDestroyed` with MapLibre's lifecycle (`onStart`, `onResume`, `onPause`, `onStop`, `onDestroy`) to prevent `EGL_BAD_SURFACE` crashes when the head unit disconnects or sleeps.
* **Code:**
```kotlin
class CarMapRenderer(private val context: Context) {
    private var mapView: MapView? = null
    private var mapLibreMap: MapLibreMap? = null
    private var virtualDisplay: android.hardware.display.VirtualDisplay? = null
    private var presentation: android.app.Presentation? = null

    fun onSurfaceAvailable(container: SurfaceContainer, onReady: (MapLibreMap) -> Unit) {
        val surface = container.surface ?: return
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager
        val vd = displayManager.createVirtualDisplay(
            "GeoAutoCarDisplay",
            container.width,
            container.height,
            container.dpi,
            surface,
            0
        )
        virtualDisplay = vd
        val pres = android.app.Presentation(context, vd.display)
        val view = MapView(pres.context).apply {
            onCreate(null)
            onStart()
            onResume()
            getMapAsync { map ->
                mapLibreMap = map
                onReady(map)
            }
        }
        pres.setContentView(view)
        pres.show()
        presentation = pres
        mapView = view
    }

    fun onSurfaceDestroyed() {
        mapView?.apply {
            onPause()
            onStop()
            onDestroy()
        }
        presentation?.dismiss()
        virtualDisplay?.release()
        mapView = null
        mapLibreMap = null
        presentation = null
        virtualDisplay = null
    }
}
```

---

### F-05: Split-Screen (Coolwalk) & `stableArea` Clipping
* **Perceived Finding:** Android Auto dynamically resizes apps between full-screen and multi-pane split-screen (Coolwalk), and overlays `NavigationTemplate` cards and action strips over the edges of the `Surface`.
* **Implementation Instructions:**
  1. Override `onVisibleAreaChanged(visibleArea: Rect)` and `onStableAreaChanged(stableArea: Rect)` inside `SurfaceCallback`.
  2. Pass `stableArea` insets into `MapLibreMap.setPadding(left, top, right, bottom)` so the vehicle location puck stays centered in the unobstructed area, and anchor any custom HUD elements relative to `stableArea.left` and `stableArea.bottom`.
* **Code:**
```kotlin
override fun onStableAreaChanged(stableArea: Rect) {
    val rightInset = (surfaceWidth - stableArea.right).coerceAtLeast(0)
    val bottomInset = (surfaceHeight - stableArea.bottom).coerceAtLeast(0)
    mapLibreMap?.setPadding(stableArea.left, stableArea.top, rightInset, bottomInset)
    currentStableArea = stableArea
}
```

---

### F-06: Coexistence Collision with Google Maps / Waze
* **Perceived Finding:** Declaring `androidx.car.app.category.NAVIGATION` grants `Surface` access, but calling `NavigationManager.navigationStarted()` signals Android Auto that your app has taken over active turn-by-turn routing—forcing Google Maps or Waze to cancel any active route.
* **Implementation Instructions:**
  1. Do **not** call `carContext.getCarService(NavigationManager::class.java).navigationStarted()` when using GeoAutoMap as a passive geospatial telemetry/radar viewer.
  2. This allows you to run turn-by-turn directions in Google Maps/Waze and switch to GeoAutoMap on the dashboard to check radar or OGC EDR readings without cancelling your route.

---

### F-07: Head Unit Pan, Zoom & Rotary Gesture Support
* **Perceived Finding:** Drivers occasionally need to zoom out to inspect regional weather or pan ahead along a highway corridor using touchscreens or rotary controllers.
* **Implementation Instructions:**
  1. Implement `onScroll(distanceX, distanceY)` and `onScale(focusX, focusY, scaleFactor)` in `SurfaceCallback`.
  2. Add a `MapActionStrip` to `NavigationTemplate` with Zoom In (`+`), Zoom Out (`-`), and Recenter buttons so non-touch rotary head units can also control the map.
* **Code:**
```kotlin
override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
    val map = mapLibreMap ?: return
    val currentZoom = map.cameraPosition.zoom
    val delta = kotlin.math.ln(scaleFactor.toDouble()) / kotlin.math.ln(2.0)
    map.moveCamera(CameraUpdateFactory.zoomTo((currentZoom + delta).coerceIn(2.0, 18.0)))
}
```

---

### F-08: No Offline Basemap or Static OGC Tile Caching
* **Perceived Finding:** Cellular dead zones along rural highways or mountain corridors cause MapLibre basemaps and static reference layers to fail loading unless pre-cached on disk.
* **Implementation Instructions:**
  1. Classify every layer in `MapLayerConfig` as `CachePolicy.OFFLINE_CACHEABLE` (basemap + static OGC layers) or `CachePolicy.REALTIME_NETWORK_ONLY` (live radar, EDR).
  2. Implement `OfflineCacheManager` using `OfflineManager.getInstance(context)` and `OfflineTilePyramidRegionDefinition` to download user-selected bounding boxes (`z6–z14`) with foreground notification support so Samsung One UI / Android does not kill the download.
* **Code:**
```kotlin
enum class CachePolicy { OFFLINE_CACHEABLE, REALTIME_NETWORK_ONLY }

data class MapLayerConfig(
    val id: String,
    val name: String,
    val urlTemplate: String,
    val isVector: Boolean = false,
    val sourceLayer: String = "",
    val cachePolicy: CachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
    val opacity: Float = 0.7f,
    val enabled: Boolean = true
)

class OfflineCacheManager(private val context: Context) {
    private val offlineManager = OfflineManager.getInstance(context)

    fun downloadRegion(
        regionName: String,
        styleUrl: String,
        bounds: LatLngBounds,
        minZoom: Double = 6.0,
        maxZoom: Double = 14.0,
        onProgress: (completed: Long, required: Long) -> Unit,
        onError: (String) -> Unit
    ) {
        val definition = OfflineTilePyramidRegionDefinition(
            styleUrl,
            bounds,
            minZoom,
            maxZoom,
            context.resources.displayMetrics.density
        )
        val metadata = """{"name":"$regionName"}""".toByteArray(Charsets.UTF_8)
        offlineManager.createOfflineRegion(definition, metadata, object : OfflineManager.CreateOfflineRegionCallback {
            override fun onCreate(offlineRegion: OfflineRegion) {
                offlineRegion.setDownloadState(OfflineRegion.STATE_ACTIVE)
                offlineRegion.setObserver(object : OfflineRegion.OfflineRegionObserver {
                    override fun onStatusChanged(status: OfflineRegionStatus) {
                        onProgress(status.completedResourceCount, status.requiredResourceCount)
                        if (status.isComplete) {
                            offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                        }
                    }
                    override fun onError(error: OfflineRegionError) = onError(error.message)
                    override fun mapboxTileCountLimitExceeded(limit: Long) = onError("Tile limit exceeded: $limit")
                })
            }
            override fun onError(error: String) = onError(error)
        })
    }
}
```

---

### F-09: Missing Offline MapLibre Glyphs & Sprites
* **Perceived Finding:** Even when offline vector tiles are cached, road labels and highway shields disappear when offline if the style JSON references external `glyphs` (PBF font ranges) or `sprite` PNG/JSON assets that were not cached.
* **Implementation Instructions:**
  1. Ensure the basemap style JSON passed to `OfflineTilePyramidRegionDefinition` has valid `glyphs` and `sprite` URLs (MapLibre `OfflineManager` automatically downloads referenced glyphs and sprites for the region's zoom range).
  2. Keep a local fallback style in `app/src/main/assets/offline_fallback_style.json` pointing to `asset://glyphs/{fontstack}/{range}.pbf` so the map renders cleanly even if zero regions were pre-downloaded.

---

### F-10: No Live Network Transport or Latency Monitoring
* **Perceived Finding:** While driving, connections transition across 5G, LTE, Wi-Fi, Tailscale VPN, and dead zones. Without telemetry, users cannot tell whether slow tiles are caused by cellular loss, VPN routing, or OGC server latency.
* **Implementation Instructions:**
  1. Register a `ConnectivityManager.NetworkCallback` in `NetworkMonitor.kt` to emit `NetworkStats` (`transport`, `isMetered`, `downstreamKbps`).
  2. Attach a shared `OkHttp` `Interceptor` to measure HTTP round-trip latency (ms) and accumulate session bytes downloaded.
* **Code:**
```kotlin
data class NetworkStats(
    val transport: String = "UNKNOWN", // WIFI, CELLULAR, VPN, OFFLINE
    val isMetered: Boolean = false,
    val lastLatencyMs: Long = 0L,
    val sessionBytesDownloaded: Long = 0L,
    val recentFailures: Int = 0
)

class TelemetryInterceptor(
    private val onRequestCompleted: (latencyMs: Long, bytes: Long, success: Boolean) -> Unit
) : okhttp3.Interceptor {
    override fun intercept(chain: okhttp3.Interceptor.Chain): okhttp3.Response {
        val start = android.os.SystemClock.elapsedRealtime()
        return try {
            val response = chain.proceed(chain.request())
            val elapsed = android.os.SystemClock.elapsedRealtime() - start
            val bytes = response.body?.contentLength()?.coerceAtLeast(0L) ?: 0L
            onRequestCompleted(elapsed, bytes, response.isSuccessful)
            response
        } catch (e: Exception) {
            val elapsed = android.os.SystemClock.elapsedRealtime() - start
            onRequestCompleted(elapsed, 0L, false)
            throw e
        }
    }
}
```

---

### F-11: No Per-Layer Cache Hit/Miss & Disk Size Statistics
* **Perceived Finding:** Users need visibility into how much phone storage each cached layer consumes and whether requests are hitting disk cache or burning cellular data.
* **Implementation Instructions:**
  1. Configure a dedicated `okhttp3.Cache(File(context.cacheDir, "ogc_tile_cache"), 250L * 1024 * 1024)` (250 MB) for tile HTTP requests.
  2. Inspect `response.cacheResponse != null` vs. `response.networkResponse != null` in an `OkHttp` network/application interceptor keyed by layer ID, and expose `StateFlow<Map<String, LayerCacheStats>>`.
* **Code:**
```kotlin
data class LayerCacheStats(
    val layerId: String,
    val layerName: String,
    val diskSizeMb: Double = 0.0,
    val cachedTileCount: Long = 0L,
    val sessionHits: Int = 0,
    val sessionNetworkFetches: Int = 0
) {
    val hitRatePercent: Int
        get() = if (sessionHits + sessionNetworkFetches == 0) 0
                else (sessionHits * 100) / (sessionHits + sessionNetworkFetches)
}
```

---

### F-12: No 6-Hour Temporal Tile Playback Engine
* **Perceived Finding:** Meteorological and environmental OGC tile services (radar, satellite cloud composites, smoke/precipitation) require animated playback over the past 6 hours to show storm motion and trend direction. Swapping a single MapLibre `RasterSource` URL on every frame causes visible blank-tile flashing.
* **Implementation Instructions:**
  1. Build `TemporalPlaybackController` managing a rolling 6-hour list of `java.time.Instant` timestamps (e.g., 36 frames at 10-minute intervals, or 24 frames at 15-minute intervals).
  2. Pre-create a pool of MapLibre `RasterSource` + `RasterLayer` pairs (`frame-0` .. `frame-N`), keeping inactive layers at `rasterOpacity(0f)` and setting only `frame-{currentFrameIndex}` to `rasterOpacity(userOpacity)` for flicker-free animation.
* **Code:**
```kotlin
data class PlaybackState(
    val isPlaying: Boolean = false,
    val currentFrameIndex: Int = 0,
    val timestamps: List<java.time.Instant> = emptyList(),
    val speedMultiplier: Int = 1,
    val loadedFrames: Int = 0
) {
    val progress: Float
        get() = if (timestamps.size <= 1) 1f
                else (currentFrameIndex.toFloat() / (timestamps.size - 1)).coerceIn(0f, 1f)
}

fun buildSixHourTimestamps(
    now: java.time.Instant = java.time.Instant.now(),
    stepMinutes: Long = 10L
): List<java.time.Instant> {
    val alignedNow = now.truncatedTo(java.time.temporal.ChronoUnit.MINUTES)
        .minusMinutes(now.atZone(java.time.ZoneOffset.UTC).minute % stepMinutes)
    val frameCount = (360L / stepMinutes).toInt()
    return (frameCount downTo 0).map { stepsBack ->
        alignedNow.minusMinutes(stepsBack * stepMinutes)
    }
}
```

---

### F-13: No Bottom-Left Date Stamp & Moving-Dot Timeline Chart
* **Perceived Finding:** During 6-hour playback, users need an immediate visual cue in the bottom-left corner of the map showing the active frame's date/time and a graphical line where a moving dot travels from `-6h` (left) to `Now` (right).
* **Implementation Instructions:**
  1. Create `TemporalDateStampOverlay.kt` anchored at `Alignment.BottomStart` above the bottom HUD card (using `safeDrawingPadding()` so it fits compactly on regular 6.1"–6.3" Pixels as well as XL/Ultra screens).
  2. Draw a Compose `Canvas` horizontal line with tick marks at `-6h`, `-3h`, and `Now`, an active progress stroke, and an animated moving dot driven by `animateFloatAsState(targetValue = playbackState.progress)`.
  3. Mirror a lightweight `Canvas` version onto the Android Auto `Surface` inside `stableArea.left` / `stableArea.bottom`.
* **Code:**
```kotlin
@Composable
fun TemporalDateStampOverlay(
    playbackState: PlaybackState,
    isStale: Boolean,
    modifier: Modifier = Modifier
) {
    val animatedProgress by androidx.compose.animation.core.animateFloatAsState(
        targetValue = playbackState.progress,
        label = "timelineDotProgress"
    )
    val activeInstant = playbackState.timestamps.getOrNull(playbackState.currentFrameIndex)
        ?: java.time.Instant.now()
    val zone = java.time.ZoneId.systemDefault()
    val formatter = java.time.format.DateTimeFormatter.ofPattern("MMM d • h:mm a").withZone(zone)
    val minutesAgo = java.time.Duration.between(activeInstant, java.time.Instant.now()).toMinutes().coerceAtLeast(0)
    val badgeText = when {
        isStale -> "STALE (-${minutesAgo}m)"
        playbackState.currentFrameIndex == playbackState.timestamps.lastIndex -> "LIVE"
        else -> "-${minutesAgo / 60}h ${minutesAgo % 60}m"
    }

    Card(
        modifier = modifier.widthIn(min = 190.dp, max = 240.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f)
        )
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = formatter.format(activeInstant), style = MaterialTheme.typography.labelMedium)
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isStale) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            }
            androidx.compose.foundation.Canvas(
                modifier = Modifier.fillMaxWidth().height(16.dp)
            ) {
                val pad = 8.dp.toPx()
                val y = size.height / 2f
                val startX = pad
                val endX = size.width - pad
                val dotX = startX + (endX - startX) * animatedProgress

                drawLine(
                    color = androidx.compose.ui.graphics.Color.Gray.copy(alpha = 0.4f),
                    start = androidx.compose.ui.geometry.Offset(startX, y),
                    end = androidx.compose.ui.geometry.Offset(endX, y),
                    strokeWidth = 3.dp.toPx()
                )
                drawLine(
                    color = androidx.compose.ui.graphics.Color(0xFF38BDF8),
                    start = androidx.compose.ui.geometry.Offset(startX, y),
                    end = androidx.compose.ui.geometry.Offset(dotX, y),
                    strokeWidth = 3.dp.toPx()
                )
                drawCircle(
                    color = androidx.compose.ui.graphics.Color(0xFF38BDF8).copy(alpha = 0.28f),
                    radius = 8.dp.toPx(),
                    center = androidx.compose.ui.geometry.Offset(dotX, y)
                )
                drawCircle(
                    color = androidx.compose.ui.graphics.Color(0xFF38BDF8),
                    radius = 4.5.dp.toPx(),
                    center = androidx.compose.ui.geometry.Offset(dotX, y)
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("-6h", style = MaterialTheme.typography.labelSmall)
                Text("Now", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
```

---

### F-14: Stale-Data / Feed-Lag Indicator Missing
* **Perceived Finding:** If an upstream OGC tile server stops ingesting new observations, displaying `LIVE` on the newest frame misleads the driver.
* **Implementation Instructions:**
  1. Compare the newest available frame timestamp (`timestamps.lastOrNull()`) against `Instant.now()`.
  2. Set `isStale = Duration.between(latestFrame, Instant.now()).toMinutes() > 25` and highlight the bottom-left date stamp badge in warning/error color.

---

### F-15: Hardcoded OGC Endpoints & Lack of `/collections` Discovery
* **Perceived Finding:** `LiveGeoRepository.kt` currently hardcodes `demo.pygeoapi.io` URLs. Switching between NOAA, NASA, local `pygeoapi`, or custom servers requires editing Kotlin source code.
* **Implementation Instructions:**
  1. Build `OgcDiscoveryClient` to query `GET {baseUrl}/collections?f=json`, parse `collections[].id`, `title`, `extent.temporal`, and `links` (`rel == "http://www.opengis.net/def/rel/ogc/1.0/tilesets-vector"`, `tilesets-map`, or `data` for EDR).
  2. Expose a **Layers & Servers** bottom sheet on the phone UI to add servers, toggle discovered collections, set opacity sliders, and reorder layer z-index.

---

### F-16: No JSON Config Export / Import Across Devices
* **Perceived Finding:** Migrating configured OGC servers, layer presets, and unit preferences from your S22 Ultra to your upcoming Pixel XL (or sharing with a standard Pixel) is tedious without portable config serialization.
* **Implementation Instructions:**
  1. Serialize `AppConfigProfile` (`servers`, `layers`, `units`, `cacheLimits`) using `org.json` or `kotlinx.serialization` to a human-readable JSON file.
  2. Wire Android's Storage Access Framework (`ActivityResultContracts.CreateDocument("application/json")` and `OpenDocument()`) so you can export/import directly to Google Drive or local storage.

---

### F-17: No Authenticated OGC Endpoint Support
* **Perceived Finding:** Private or agency OGC API endpoints often require `Authorization: Bearer <token>`, `X-API-Key`, or HTTP Basic authentication.
* **Implementation Instructions:**
  1. Add `androidx.security:security-crypto:1.1.0-alpha06` (`EncryptedSharedPreferences`) to store per-server credentials backed by the Android Keystore.
  2. Inject matching headers inside an `OkHttp` `Interceptor` and register that `OkHttpClient` with MapLibre via `HttpRequestUtil.setOkHttpClient(okHttpClient)` so MapLibre tile fetches automatically inherit auth headers.
* **Code:**
```kotlin
org.maplibre.android.module.http.HttpRequestUtil.setOkHttpClient(sharedOkHttpClient)
```

---

### F-18: Single-Scalar EDR Only (No Time-Series or Vertical `z`)
* **Perceived Finding:** `OgcEdrClient` currently queries only the latest/default timestamp at a point. Many atmospheric EDR collections support vertical levels (`z`) and `datetime` intervals (`../..`).
* **Implementation Instructions:**
  1. Add optional `z: String? = null` and `datetime: String? = null` parameters to `OgcEdrClient.queryPosition(...)`.
  2. On the phone UI, allow requesting a 6-hour interval (`"${sixHoursAgo}/${now}"`) at a tapped point to display a mini trend readout alongside the current value.

---

### F-19: No Camera Follow Modes or Stationary Bearing Lock
* **Perceived Finding:** Raw GPS bearing fluctuates randomly when stopped at traffic lights, causing a heading-up driving map to spin in circles.
* **Implementation Instructions:**
  1. Maintain `CameraFollowMode` (`HEADING_UP`, `NORTH_UP`, `FREE_PAN`).
  2. Only update camera bearing when `loc.hasBearing() && loc.speed >= 2.0f` (~4.5 mph); otherwise hold the previous heading steady.
  3. Automatically switch to `FREE_PAN` on user touch drag and display a 1-tap **Recenter** button.

---

### F-20: No Automatic Day / Night Basemap Switching
* **Perceived Finding:** High-luminance light basemaps cause severe glare in a vehicle cabin at night.
* **Implementation Instructions:**
  1. Check `carContext.isDarkMode` in `GeoMapCarScreen` (and `isSystemInDarkTheme()` in Compose) and swap between configured `lightStyleUrl` and `darkStyleUrl` while re-attaching active OGC overlay layers in `styleLoadedCallback`.

---

### F-21: Background GPS Throttling on Screen Lock (One UI / Pixel)
* **Perceived Finding:** Samsung One UI (S22 Ultra) and Android 14+ restrict background location updates within seconds of locking the phone screen while connected to Android Auto unless bound to a foreground service.
* **Implementation Instructions:**
  1. Add `<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />` and `<uses-permission android:name="android.permission.FOREGROUND_SERVICE_LOCATION" />` to `AndroidManifest.xml`.
  2. Start a lightweight `GeoForegroundLocationService` (`android:foregroundServiceType="location"`) whenever an Android Auto `Session` is active (`onStart` -> `onStop`).

---

### F-22: Missing Colorbar Legend, Unit Conversion & Threshold Alerts
* **Perceived Finding:** Raw OGC raster colors and SI EDR outputs (Kelvin, m/s) are hard to interpret quickly while driving.
* **Implementation Instructions:**
  1. Add a `UnitSystem` preference (`IMPERIAL` vs. `METRIC`) converting `m/s -> mph/kt`, `K/°C -> °F`, and `mm -> in`.
  2. Render a compact min/max colorbar legend pill when a continuous raster layer is active, and trigger `CarToast.makeText(carContext, alertMsg, CarToast.LENGTH_LONG).show()` when a sampled EDR value exceeds a user-defined threshold.

---

### F-23: No Drive Track Recording or In-App HTTP/JSON Log Inspector
* **Perceived Finding:** Field debugging OGC server schema mismatches or reviewing telemetry collected along a drive is difficult without `adb logcat`.
* **Implementation Instructions:**
  1. Maintain a thread-safe `ArrayDeque<String>(50)` ring buffer of recent HTTP status codes, URLs, latency, and raw EDR JSON payloads accessible from the phone diagnostics sheet with a `Share` intent.
  2. Optionally append `(lon, lat, timestamp, edrSummary)` points into a local `FeatureCollection` `.geojson` file when drive logging is toggled on.

---

### F-24: Debug Keystore Wipe Risk & Thermal FPS Throttling
* **Perceived Finding:** Rebuilding from different workstations with mismatched debug keystores forces uninstalling the APK—wiping cached offline tiles and saved servers. Additionally, uncapped 60 fps OpenGL rendering over wireless Android Auto causes unnecessary thermal throttling.
* **Implementation Instructions:**
  1. Generate a persistent personal keystore once (`keytool -genkey -v -keystore geoauto-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias geoauto`) and configure `signingConfigs.getByName("release")` in `app/build.gradle.kts`.
  2. Cap the Android Auto `MapView` / `MapRenderer` frame rate (`mapView.setMaximumFps(30)`) to preserve battery and thermal headroom on long drives.
