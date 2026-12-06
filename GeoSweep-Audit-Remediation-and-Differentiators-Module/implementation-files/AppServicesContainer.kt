package app.geosweep.di

import android.content.Context
import okhttp3.Cache
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import org.maplibre.android.module.http.HttpRequestUtil
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Lightweight constructor-injected dependency container (drop-in seam before or instead of Hilt).
 * Fixes Audit Finding: Eliminates per-call OkHttpClient creation and thread-pool leaks,
 * and binds the exact same OkHttpClient (with Auth + NetworkMonitor interceptors) to MapLibre Native.
 */
interface GeoSweepServices {
    val okHttpClient: OkHttpClient
    val basemapsDir: File
    val tileCacheDir: File
}

class DefaultGeoSweepServices(
    appContext: Context,
    authInterceptor: Interceptor? = null,
    telemetryInterceptor: Interceptor? = null
) : GeoSweepServices {

    // Tier 1: User-owned persistent storage (PMTiles basemaps, never auto-evicted by Android)
    override val basemapsDir: File = File(appContext.filesDir, "basemaps").apply { mkdirs() }

    // Tier 2: OS-reclaimable LRU HTTP cache for dynamic OGC tiles
    override val tileCacheDir: File = File(appContext.cacheDir, "ogc-http-cache").apply { mkdirs() }

    override val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .cache(Cache(tileCacheDir, maxSize = 150L * 1024L * 1024L))
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .apply {
            if (authInterceptor != null) addInterceptor(authInterceptor)
            if (telemetryInterceptor != null) addNetworkInterceptor(telemetryInterceptor)
        }
        .build()

    init {
        HttpRequestUtil.setOkHttpClient(okHttpClient)
    }
}
