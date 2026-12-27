package com.geoauto.app

import android.content.Context
import com.geoauto.app.car.RenderSurfaceArbiter
import com.geoauto.app.catalog.CatalogRepository
import com.geoauto.app.catalog.Ed25519CatalogSignatureVerifier
import com.geoauto.app.config.GeoSweepPreferencesStore
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.data.network.AndroidKeystoreOgcCredentialProvider
import com.geoauto.app.diagnostics.DiagnosticsLogger
import com.geoauto.app.diagnostics.DriveTrackLoggingController
import com.geoauto.app.diagnostics.SharedPreferencesDriveTrackPreferenceStore
import com.geoauto.app.networking.CacheStatsTracker
import com.geoauto.app.networking.NetworkMonitor
import com.geoauto.app.networking.NetworkTelemetryStore
import com.geoauto.app.networking.SharedOkHttpFactory
import com.geoauto.app.offline.OfflineCacheManager
import com.geoauto.app.temporal.FileTemporalFrameCacheIndex
import com.geoauto.app.temporal.TimeSliceHealthTracker
import okhttp3.OkHttpClient
import java.io.File
import java.time.Instant

object AppServicesContainer {
    @Volatile
    private var initialized = false

    val isInitialized: Boolean
        get() = initialized

    lateinit var httpClient: OkHttpClient
        private set
    lateinit var networkTelemetry: NetworkTelemetryStore
        private set
    lateinit var cacheStats: CacheStatsTracker
        private set
    lateinit var networkMonitor: NetworkMonitor
        private set
    lateinit var offlineCacheManager: OfflineCacheManager
        private set
    lateinit var credentialProvider: AndroidKeystoreOgcCredentialProvider
        private set
    lateinit var catalogRepository: CatalogRepository
        private set
    lateinit var driveTrackLogging: DriveTrackLoggingController
        private set
    lateinit var preferencesStore: GeoSweepPreferencesStore
        private set
    lateinit var temporalFrameCache: FileTemporalFrameCacheIndex
        private set
    val renderSurfaceArbiter: RenderSurfaceArbiter
        get() = RenderSurfaceArbiter.Default
    val diagnosticsLogger = DiagnosticsLogger()
    val timeSliceHealthTracker = TimeSliceHealthTracker()

    @Synchronized
    fun initialize(context: Context) {
        if (initialized) return

        val appContext = context.applicationContext
        networkTelemetry = NetworkTelemetryStore()
        temporalFrameCache = FileTemporalFrameCacheIndex(
            indexFile = File(
                OfflineCacheManager.ephemeralTileCacheDir(appContext),
                "temporal_frame_cache_v1.json"
            ),
            hasBackingCache = {
                runCatching { SharedOkHttpFactory.sharedCache(appContext).size() > 0L }.getOrDefault(true)
            }
        )
        cacheStats = CacheStatsTracker(
            context = appContext,
            onCacheCleared = { temporalFrameCache.clear() }
        )
        credentialProvider = AndroidKeystoreOgcCredentialProvider(appContext)
        httpClient = SharedOkHttpFactory.create(
            context = appContext,
            telemetry = networkTelemetry,
            cacheTracker = cacheStats,
            credentialProvider = credentialProvider,
            diagnosticsLogger = diagnosticsLogger,
            timeSliceHealthTracker = timeSliceHealthTracker
        )
        Thread({
            runCatching { temporalFrameCache.pruneExpired(Instant.now()) }
        }, "geosweep-frame-cache-prune").apply { isDaemon = true }.start()
        networkMonitor = NetworkMonitor(appContext, networkTelemetry).also {
            it.registerHttpClient(httpClient)
            it.start()
        }
        offlineCacheManager = OfflineCacheManager(appContext)
        catalogRepository = CatalogRepository(
            httpClient = httpClient,
            cacheDir = File(appContext.cacheDir, "ogc_catalog"),
            signatureVerifier = Ed25519CatalogSignatureVerifier(BuildConfig.CATALOG_ED25519_PUBKEY_HEX),
            readBundledAssetJson = {
                appContext.assets.open("default_ogc_catalog.json").bufferedReader().use { it.readText() }
            }
        )
        driveTrackLogging = DriveTrackLoggingController(
            logDir = File(appContext.filesDir, "drive_tracks"),
            preferenceStore = SharedPreferencesDriveTrackPreferenceStore(appContext)
        )
        preferencesStore = GeoSweepPreferencesStore(appContext)
        LiveGeoRepository.initializePersistence(appContext)
        initialized = true
    }
}
