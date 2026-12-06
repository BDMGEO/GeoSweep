package com.geoauto.app.widget

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.widgetDataStore by preferencesDataStore(name = "geoauto_widget_viewport")

data class WidgetViewport(
    val latitude: Double = 39.0707,
    val longitude: Double = -75.5602,
    val zoom: Int = 10,
    val followGps: Boolean = true,
    val widthPx: Int = 720,
    val heightPx: Int = 420,
    val lastRenderedEpochMs: Long = 0L
)

object WidgetViewportStore {
    private val KEY_LAT = doublePreferencesKey("lat")
    private val KEY_LON = doublePreferencesKey("lon")
    private val KEY_ZOOM = intPreferencesKey("zoom")
    private val KEY_FOLLOW_GPS = booleanPreferencesKey("follow_gps")
    private val KEY_WIDTH_PX = intPreferencesKey("width_px")
    private val KEY_HEIGHT_PX = intPreferencesKey("height_px")
    private val KEY_LAST_RENDERED = longPreferencesKey("last_rendered_ms")

    suspend fun get(context: Context): WidgetViewport {
        return context.widgetDataStore.data.map { prefs ->
            WidgetViewport(
                latitude = prefs[KEY_LAT] ?: 39.0707,
                longitude = prefs[KEY_LON] ?: -75.5602,
                zoom = prefs[KEY_ZOOM] ?: 10,
                followGps = prefs[KEY_FOLLOW_GPS] ?: true,
                widthPx = prefs[KEY_WIDTH_PX] ?: 720,
                heightPx = prefs[KEY_HEIGHT_PX] ?: 420,
                lastRenderedEpochMs = prefs[KEY_LAST_RENDERED] ?: 0L
            )
        }.first()
    }

    suspend fun updateCenter(context: Context, lat: Double, lon: Double, followGps: Boolean? = null) {
        context.widgetDataStore.edit { prefs ->
            prefs[KEY_LAT] = lat.coerceIn(-85.0, 85.0)
            prefs[KEY_LON] = ((lon + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
            if (followGps != null) {
                prefs[KEY_FOLLOW_GPS] = followGps
            }
        }
    }

    suspend fun panByFraction(context: Context, dLatFactor: Double, dLonFactor: Double) {
        val current = get(context)
        // Scale pan step inversely with Web Mercator zoom level
        val spanDeg = 180.0 / (1 shl current.zoom.coerceIn(2, 17))
        updateCenter(
            context = context,
            lat = current.latitude + (spanDeg * dLatFactor),
            lon = current.longitude + (spanDeg * dLonFactor),
            followGps = false
        )
    }

    suspend fun adjustZoom(context: Context, delta: Int) {
        val current = get(context)
        context.widgetDataStore.edit { prefs ->
            prefs[KEY_ZOOM] = (current.zoom + delta).coerceIn(2, 17)
        }
    }

    suspend fun setFollowGps(context: Context, enabled: Boolean, currentLat: Double, currentLon: Double) {
        context.widgetDataStore.edit { prefs ->
            prefs[KEY_FOLLOW_GPS] = enabled
            if (enabled) {
                prefs[KEY_LAT] = currentLat
                prefs[KEY_LON] = currentLon
            }
        }
    }

    suspend fun updateDimensions(context: Context, widthPx: Int, heightPx: Int) {
        context.widgetDataStore.edit { prefs ->
            prefs[KEY_WIDTH_PX] = widthPx.coerceIn(240, 1080)
            prefs[KEY_HEIGHT_PX] = heightPx.coerceIn(180, 960)
        }
    }

    suspend fun markRendered(context: Context, epochMs: Long = System.currentTimeMillis()) {
        context.widgetDataStore.edit { prefs ->
            prefs[KEY_LAST_RENDERED] = epochMs
        }
    }
}
