package com.geoauto.app

import android.app.Application
import androidx.work.Configuration
import com.geoauto.app.diagnostics.BootHealth
import com.geoauto.app.offline.OfflineDownloadScheduler
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestUtil
import timber.log.Timber

class GeoAutoApplication : Application(), Configuration.Provider {
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            // Offline downloads allocate IDs from JOB_ID_BASE upwards.
            .setJobSchedulerJobIdRange(0, OfflineDownloadScheduler.JOB_ID_BASE - 1)
            .build()

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) Timber.plant(Timber.DebugTree())
        if (BootHealth.isSafeModePersisted(this)) {
            // Defer MapLibre / network initialization so SafeModeRecoveryScreen can launch cleanly.
            return
        }
        AppServicesContainer.initialize(this)
        MapLibre.getInstance(this)
        HttpRequestUtil.setOkHttpClient(AppServicesContainer.httpClient)
    }
}
