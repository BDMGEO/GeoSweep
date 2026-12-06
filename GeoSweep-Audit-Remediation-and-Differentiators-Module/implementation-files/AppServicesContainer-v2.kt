package app.geosweep.di

import android.content.Context
import okhttp3.Cache
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import org.maplibre.android.module.http.HttpRequestUtil
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * =============================================================================
 * GeoSweep Dependency Injection Seam (AppServicesContainer.kt)
 * =============================================================================
 * WHY THIS EXISTS (AUDIT FIX):
 * 1. Eliminates OkHttpClient Thread-Pool Leaks: The v0.1 draft instantiated a
 *    brand-new `OkHttpClient()` on every OGC EDR request. Each OkHttpClient
 *    allocates its own Dispatcher thread pool and ConnectionPool. Sharing ONE
 *    singleton client enables HTTP/2 multiplexing and prevents socket exhaustion.
 * 2. Binds MapLibre Native to the Shared Client: Calling
 *    `HttpRequestUtil.setOkHttpClient(okHttpClient)` guarantees that MapLibre
 *    tile requests automatically inherit our custom `AuthInterceptor` (private
 *    OGC server tokens) and `NetworkMonitor` telemetry interceptor.
 * 3. Cache Tier Separation (Pillar 5):
 *    - Tier 1 (`basemapsDir` -> `filesDir/basemaps/`): User-downloaded `.pmtiles`
 *      basemaps live in persistent app storage so Android NEVER auto-evicts them
 *      under low-disk pressure. (MapLibre OfflineManager does NOT cache pmtiles://.)
 *    - Tier 2 (`tileCacheDir` -> `cacheDir/ogc-http-cache/`): Ephemeral HTTP LRU
 *      cache for dynamic radar/satellite tiles that Android may safely reclaim.
 * 4. Unit-Testability: Defining the `GeoSweepServices` interface lets JVM tests
 *    inject mock OkHttpClients, temp directories, and fake clocks without Android.
 *
 * AGENT WIRING:
 * Instantiate `DefaultGeoSweepServices(this, ...)` once inside `Application.onCreate()`
 * BEFORE any MapView or CarAppService starts.
 * =============================================================================
 */
interface GeoSweepServices {
    /** Single shared HTTP/2 client used by OGC Tiles, OGC EDR, and MapLibre Native. */
    val okHttpClient: OkHttpClient

    /** Tier 1 persistent storage for downloaded offline .pmtiles basemaps. */
    val basemapsDir: File

    /** Tier 2 OS-reclaimable LRU HTTP cache for dynamic OGC raster/vector tiles. */
    val tileCacheDir: File
}

class DefaultGeoSweepServices(
    appContext: Context,
    authInterceptor: Interceptor? = null,
    telemetryInterceptor: Interceptor? = null
) : GeoSweepServices {

    // Tier 1: Never auto-evicted by Android OS when storage is low.
    override val basemapsDir: File = File(appContext.filesDir, "basemaps").apply {
        mkdirs()
    }

    // Tier 2: Bounded 150 MB HTTP LRU cache for live/dynamic OGC tiles.
    override val tileCacheDir: File = File(appContext.cacheDir, "ogc-http-cache").apply {
        mkdirs()
    }

    override val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .cache(Cache(tileCacheDir, maxSize = 150L * 1024L * 1024L))
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        // Polite, identifiable User-Agent prevents public NOAA/IEM 403/429 blocks
        .addInterceptor { chain ->
            val req = chain.request().newBuilder()
                .header("User-Agent", "GeoSweep-Android/1.0 (https://geosweep.app)")
                .build()
            chain.proceed(req)
        }
        .apply {
            // Application-level auth header injection (Bearer / API Key from Keystore)
            if (authInterceptor != null) addInterceptor(authInterceptor)
            // Network-level latency & byte counter for CacheStatsTracker / NetworkMonitor
            if (telemetryInterceptor != null) addNetworkInterceptor(telemetryInterceptor)
        }
        .build()

    init {
        // CRITICAL: Attach our shared OkHttpClient to MapLibre Native globally.
        // Must run once before the first MapView initializes.
        HttpRequestUtil.setOkHttpClient(okHttpClient)
    }
}
