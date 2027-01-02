package com.geoauto.app.networking

import android.content.Context
import androidx.core.content.edit
import com.geoauto.app.BuildConfig
import com.geoauto.app.data.network.NoOgcCredentialProvider
import com.geoauto.app.data.network.OgcCredentialProvider
import com.geoauto.app.diagnostics.DiagnosticsLogger
import com.geoauto.app.ogc.FairUseBackoffInterceptor
import com.geoauto.app.temporal.TimeSliceHealthTracker
import com.geoauto.app.temporal.TimeSliceTelemetryInterceptor
import com.geoauto.app.temporal.TimeSliceTileUrlMatcher
import timber.log.Timber
import okhttp3.Cache
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

object SharedOkHttpFactory {
    const val HTTP_CACHE_MAX_BYTES = 250L * 1024L * 1024L

    internal val tileTraffic = TileTraffic()
    internal val iemPacer = IemRequestPacer()
    val serverClockInterceptor = ServerClockInterceptor()
    val fairUseBackoffInterceptor = FairUseBackoffInterceptor(
        serverClockNowMs = { serverClockInterceptor.estimatedServerNow().toEpochMilli() }
    )

    private var sharedClient: OkHttpClient? = null
    private var sharedClientDependencies: SharedClientDependencies? = null
    private var sharedCache: Cache? = null

    private data class SharedClientDependencies(
        val telemetry: NetworkTelemetryStore,
        val cacheTracker: CacheStatsTracker?,
        val credentialProvider: OgcCredentialProvider,
        val diagnosticsLogger: DiagnosticsLogger?,
        val timeSliceHealthTracker: TimeSliceHealthTracker?
    )

    fun defaultUserAgent(): String =
        "GeoSweep/${BuildConfig.VERSION_NAME} (+https://geosweep.app; support@geosweep.app)"

    fun serverClockOffsetMs(): Long = serverClockInterceptor.serverClockOffsetMs

    @Synchronized
    fun create(
        context: Context,
        telemetry: NetworkTelemetryStore,
        cacheTracker: CacheStatsTracker? = null,
        credentialProvider: OgcCredentialProvider = NoOgcCredentialProvider,
        diagnosticsLogger: DiagnosticsLogger? = null,
        timeSliceHealthTracker: TimeSliceHealthTracker? = null
    ): OkHttpClient {
        val dependencies = SharedClientDependencies(
            telemetry = telemetry,
            cacheTracker = cacheTracker,
            credentialProvider = credentialProvider,
            diagnosticsLogger = diagnosticsLogger,
            timeSliceHealthTracker = timeSliceHealthTracker
        )
        sharedClient?.let { existing ->
            check(sharedClientDependencies == dependencies) {
                "SharedOkHttpFactory.create() already initialized with different dependencies"
            }
            return existing
        }

        val safeCache = sharedCache(context)
        val sixHourImageryCachePolicy = SixHourImageryCachePolicy {
            serverClockInterceptor.estimatedServerNow()
        }
        val dispatcher = okhttp3.Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 6
        }
        val builder = OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .dns(OriginDns())
            .cache(safeCache)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .followSslRedirects(false)
            .addInterceptor(SixHourImageryRequestInterceptor())
            .addInterceptor(AuthenticatedRequestCacheBypassInterceptor(credentialProvider))
            .addInterceptor(UserAgentInterceptor())
            .addInterceptor(LocalNetworkGuard.GuardInterceptor())
            .apply {
                if (diagnosticsLogger != null) {
                    addInterceptor(DiagnosticsHttpInterceptor(diagnosticsLogger))
                }
                if (timeSliceHealthTracker != null) {
                    addInterceptor(
                        TimeSliceTelemetryInterceptor(
                            tracker = timeSliceHealthTracker,
                            urlMatcher = TimeSliceTileUrlMatcher(
                                latestScanEpochProvider = { timeSliceHealthTracker.latestEpochMillis() }
                            )
                        )
                    )
                }
            }
            .addInterceptor(TileReuseInterceptor(sixHourImageryCachePolicy, tileTraffic, fairUseBackoffInterceptor, iemPacer))
            .addInterceptor(fairUseBackoffInterceptor)
            .addInterceptor(serverClockInterceptor)
            .addInterceptor(TelemetryInterceptor(telemetry))
            // Application interceptors see decoded bodies, including cache hits.
            .addInterceptor(SafeRedirectAndSizeInterceptor())
            .addNetworkInterceptor(SafeRedirectAndSizeInterceptor())
            .addNetworkInterceptor(OgcCredentialInterceptor(credentialProvider))
            .addNetworkInterceptor(SixHourImageryResponseInterceptor(sixHourImageryCachePolicy))

        if (cacheTracker != null) {
            builder.addInterceptor(CacheTrackingInterceptor(cacheTracker))
        }

        val client = builder.build()
        sharedClient = client
        sharedClientDependencies = dependencies
        return client
    }

    @Synchronized
    fun sharedCache(context: Context): Cache {
        sharedCache?.let { return it }
        val cache = Cache(
            File(context.applicationContext.cacheDir, "ogc_shared_http_cache"),
            HTTP_CACHE_MAX_BYTES
        )
        // Earlier versions could cache Identify and redirect-authenticated responses.
        val migration = context.applicationContext.getSharedPreferences("network_cache_policy", Context.MODE_PRIVATE)
        if (!migration.getBoolean("private_response_purge_v1", false)) {
            try {
                cache.evictAll()
                com.geoauto.app.offline.OfflineCacheManager.ephemeralTileCacheDir(context)
                    .resolve("temporal_frame_cache_v1.json").delete()
                migration.edit(commit = true) {
                    putBoolean("private_response_purge_v1", true)
                }
            } catch (error: Exception) {
                // Keep the cache; the purge is retried on next process start.
                runCatching {
                    Timber.tag("SharedOkHttpFactory").w(
                        "private_response_purge_v1 failed: %s", error::class.java.simpleName,
                    )
                }
            }
        }
        sharedCache = cache
        return cache
    }

    @Synchronized
    fun resetForTests(context: Context) {
        sharedClient = null
        sharedClientDependencies = null
        sharedCache = null
    }

    private class UserAgentInterceptor : Interceptor {
        override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
            val original = chain.request()
            if (original.header("User-Agent") != null) {
                return chain.proceed(original)
            }
            val updated = original.newBuilder()
                .header("User-Agent", defaultUserAgent())
                .build()
            return chain.proceed(updated)
        }
    }

    internal class DiagnosticsHttpInterceptor(
        private val diagnosticsLogger: DiagnosticsLogger
    ) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
            val request = chain.request()
            val timestampMillis = System.currentTimeMillis()
            val startedNanos = System.nanoTime()
            return try {
                val response = chain.proceed(request)
                val durationMillis = (System.nanoTime() - startedNanos) / 1_000_000L
                val fromCache = response.isPureCacheHit()
                val isLocalCooldown = response.header(FairUseBackoffInterceptor.HEADER_LOCAL_COOLDOWN) != null
                diagnosticsLogger.record(
                    timestampMillis = timestampMillis,
                    method = request.method,
                    url = request.url.toString(),
                    statusCode = response.code,
                    durationMillis = durationMillis,
                    fromCache = fromCache,
                    isLocalCooldown = isLocalCooldown
                )
                response
            } catch (error: Exception) {
                val durationMillis = (System.nanoTime() - startedNanos) / 1_000_000L
                diagnosticsLogger.record(
                    timestampMillis = timestampMillis,
                    method = request.method,
                    url = request.url.toString(),
                    statusCode = null,
                    durationMillis = durationMillis,
                    errorClass = error::class.java.simpleName
                )
                throw error
            }
        }
    }
}
