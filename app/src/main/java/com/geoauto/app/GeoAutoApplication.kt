package com.geoauto.app

import android.app.Application
import com.geoauto.app.diagnostics.BootHealth
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestUtil

class GeoAutoApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        BootHealth.recordStart(this)
        AppServicesContainer.initialize(this)
        if (!BootHealth.safeMode) {
            MapLibre.getInstance(this)
            HttpRequestUtil.setOkHttpClient(AppServicesContainer.httpClient)
        }
    }
}
