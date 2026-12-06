package com.geoauto.app

import android.app.Application
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestUtil

class GeoAutoApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)
        AppServicesContainer.initialize(this)
        HttpRequestUtil.setOkHttpClient(AppServicesContainer.httpClient)
    }
}
