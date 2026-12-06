package com.geoauto.app

import android.content.Context
import com.geoauto.app.data.network.AndroidKeystoreOgcCredentialProvider
import com.geoauto.app.diagnostics.DiagnosticsLogger
import com.geoauto.app.networking.CacheStatsTracker
import com.geoauto.app.networking.NetworkMonitor
import com.geoauto.app.networking.NetworkTelemetryStore
import com.geoauto.app.networking.SharedOkHttpFactory
import com.geoauto.app.offline.OfflineCacheManager
import okhttp3.OkHttpClient

object AppServicesContainer {
    @Volatile
    private var initialized = false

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
    val diagnosticsLogger = DiagnosticsLogger()

    @Synchronized
    fun initialize(context: Context) {
        if (initialized) return

        val appContext = context.applicationContext
        networkTelemetry = NetworkTelemetryStore()
        cacheStats = CacheStatsTracker(appContext)
        credentialProvider = AndroidKeystoreOgcCredentialProvider(appContext)
        httpClient = SharedOkHttpFactory.create(
            context = appContext,
            telemetry = networkTelemetry,
            cacheTracker = cacheStats,
            credentialProvider = credentialProvider
        )
        networkMonitor = NetworkMonitor(appContext, networkTelemetry).also { it.start() }
        offlineCacheManager = OfflineCacheManager(appContext)
        initialized = true
    }
}
