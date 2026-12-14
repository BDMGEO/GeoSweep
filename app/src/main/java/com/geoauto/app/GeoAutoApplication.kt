package com.geoauto.app

import android.app.Application
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestUtil

class GeoAutoApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppServicesContainer.initialize(this)
        MapLibre.getInstance(this)
        HttpRequestUtil.setOkHttpClient(AppServicesContainer.httpClient)
    }
}
