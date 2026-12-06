package com.geoauto.app.networking

import android.content.Context
import com.geoauto.app.data.network.NoOgcCredentialProvider
import com.geoauto.app.data.network.OgcCredentialProvider
import com.geoauto.app.ogc.FairUseBackoffInterceptor
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File

object SharedOkHttpFactory {
    const val HTTP_CACHE_MAX_BYTES = 250L * 1024L * 1024L

    private var sharedClient: OkHttpClient? = null
    private var sharedCache: Cache? = null

    @Synchronized
    fun create(
        context: Context,
        telemetry: NetworkTelemetryStore,
        cacheTracker: CacheStatsTracker? = null,
        credentialProvider: OgcCredentialProvider = NoOgcCredentialProvider
    ): OkHttpClient {
        sharedClient?.let { return it }

        val cache = Cache(
            File(context.applicationContext.cacheDir, "ogc_shared_http_cache"),
            HTTP_CACHE_MAX_BYTES
        )
        sharedCache = cache
        val builder = OkHttpClient.Builder()
            .cache(cache)
            .addInterceptor(FairUseBackoffInterceptor())
            .addInterceptor(TelemetryInterceptor(telemetry))
            .addNetworkInterceptor(OgcCredentialInterceptor(credentialProvider))

        if (cacheTracker != null) {
            builder.addInterceptor(CacheTrackingInterceptor(cacheTracker))
        }

        val client = builder.build()
        sharedClient = client
        return client
    }

    @Synchronized
    fun sharedCache(context: Context): Cache =
        sharedCache ?: Cache(
            File(context.applicationContext.cacheDir, "ogc_shared_http_cache"),
            HTTP_CACHE_MAX_BYTES
        ).also { sharedCache = it }

    @Synchronized
    fun resetForTests(context: Context) {
        sharedClient = null
        sharedCache = null
    }
}
