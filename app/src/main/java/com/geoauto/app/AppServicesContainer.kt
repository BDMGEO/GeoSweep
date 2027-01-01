package com.geoauto.app

import android.content.Context
import com.geoauto.app.car.RenderSurfaceArbiter
import com.geoauto.app.catalog.CatalogRepository
import com.geoauto.app.catalog.Ed25519CatalogSignatureVerifier
import com.geoauto.app.config.GeoSweepPreferencesStore
import com.geoauto.app.config.OgcMapConfigurationPersistence
import com.geoauto.app.config.OgcMapConfigurationStore
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.data.LocationSessionManager
import com.geoauto.app.data.OgcConfigStore
import com.geoauto.app.data.PointIdentifyService
import com.geoauto.app.data.network.AndroidKeystoreOgcCredentialProvider
import com.geoauto.app.diagnostics.DiagnosticsLogger
import com.geoauto.app.diagnostics.DriveTrackLoggingController
import com.geoauto.app.diagnostics.SharedPreferencesDriveTrackPreferenceStore
import com.geoauto.app.networking.CacheStatsTracker
import com.geoauto.app.networking.NetworkMonitor
import com.geoauto.app.networking.NetworkTelemetryStore
import com.geoauto.app.networking.ServerClockInterceptor
import com.geoauto.app.networking.SharedOkHttpFactory
import com.geoauto.app.networking.TileTraffic
import com.geoauto.app.ogc.FairUseBackoffInterceptor
import com.geoauto.app.offline.OfflineCacheManager
import com.geoauto.app.temporal.FileTemporalFrameCacheIndex
import com.geoauto.app.temporal.IemRadarScanClient
import com.geoauto.app.temporal.TemporalCachePruneWorker
import com.geoauto.app.temporal.TimeSliceHealthTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.io.File

object AppServicesContainer {
    @Volatile
    private var initialized = false

    val isInitialized: Boolean
        get() = initialized

    lateinit var httpClient: OkHttpClient
        private set
    internal lateinit var radarScans: IemRadarScanClient
        private set
    lateinit var networkTelemetry: NetworkTelemetryStore
        private set
    lateinit var cacheStats: CacheStatsTracker
        private set
    lateinit var networkMonitor: NetworkMonitor
        private set
    internal lateinit var basemapStore: com.geoauto.app.offline.BasemapStore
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
    lateinit var ogcMapConfigurationStore: OgcMapConfigurationPersistence
        private set
    lateinit var ogcConfigStore: OgcConfigStore
        private set
    lateinit var locationSessionManager: LocationSessionManager
        private set
    lateinit var pointIdentifyService: PointIdentifyService
        private set
    lateinit var temporalFrameCache: FileTemporalFrameCacheIndex
        private set
    val renderSurfaceArbiter: RenderSurfaceArbiter
        get() = RenderSurfaceArbiter.Default
    val diagnosticsLogger = DiagnosticsLogger()
    private val metricsScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val timeSliceHealthTracker = TimeSliceHealthTracker(publicationScope = metricsScope)
    val serverClockInterceptor: ServerClockInterceptor
        get() = SharedOkHttpFactory.serverClockInterceptor
    val fairUseBackoffInterceptor: FairUseBackoffInterceptor
        get() = SharedOkHttpFactory.fairUseBackoffInterceptor
    internal val tileTraffic: TileTraffic
        get() = SharedOkHttpFactory.tileTraffic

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
            publicationScope = metricsScope,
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
        radarScans = IemRadarScanClient(httpClient, serverClockInterceptor::estimatedServerNow)
        TemporalCachePruneWorker.enqueue(appContext)
        networkMonitor = NetworkMonitor(appContext, networkTelemetry).also {
            it.registerHttpClient(httpClient)
            it.start()
        }
        offlineCacheManager = OfflineCacheManager(appContext)
        basemapStore = com.geoauto.app.offline.BasemapStore(appContext, httpClient)
        catalogRepository = CatalogRepository(
            httpClient = httpClient,
            onLayersResolved = SharedOkHttpFactory.iemPacer::configure,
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
        ogcMapConfigurationStore = OgcMapConfigurationStore(appContext)
        ogcConfigStore = OgcConfigStore()
        locationSessionManager = LocationSessionManager(
            onValidFix = { latitude, longitude, headingDeg, speedMps, timestampEpochMs ->
                if (driveTrackLogging.state.value.enabled) {
                    driveTrackLogging.recordLocationIfOptedIn(
                        latitude = latitude,
                        longitude = longitude,
                        bearingDegrees = headingDeg,
                        speedMps = speedMps,
                        timestampEpochMs = timestampEpochMs,
                    )
                }
            }
        )
        locationSessionManager.initializePersistence(appContext)
        pointIdentifyService = PointIdentifyService(
            httpClient = httpClient,
            credentialProvider = credentialProvider,
        )
        LiveGeoRepository.attach(
            locationSession = locationSessionManager,
            configStore = ogcConfigStore,
            identifyService = pointIdentifyService,
        )
        initialized = true
    }
}
