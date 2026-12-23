package com.geoauto.app

import android.app.Application
import com.geoauto.app.diagnostics.BootHealth
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestUtil

class GeoAutoApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (BootHealth.isSafeModePersisted(this)) {
            // Defer MapLibre / network initialization so SafeModeRecoveryScreen can launch cleanly.
            return
        }
        AppServicesContainer.initialize(this)
        MapLibre.getInstance(this)
        HttpRequestUtil.setOkHttpClient(AppServicesContainer.httpClient)
    }
}
