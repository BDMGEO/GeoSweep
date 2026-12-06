package app.geosweep.widget

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.widgetViewportDataStore by preferencesDataStore(name = "geosweep_widget_viewports")

data class WidgetViewport(
    val appWidgetId: Int,
    val latitude: Double = 39.8283,
    val longitude: Double = -98.5795,
    val zoom: Int = 7,
    val followGps: Boolean = true,
    val widthPx: Int = 720,
    val heightPx: Int = 420,
    val lastRenderedEpochMs: Long = 0L,
)

/**
 * ADR-006 (S-06) & D-08:
 * Isolates every widget instance's viewport, zoom, and resized pixel dimensions by appWidgetId.
 */
object WidgetViewportStore {

    private fun latKey(id: Int) = doublePreferencesKey("lat_$id")
    private fun lonKey(id: Int) = doublePreferencesKey("lon_$id")
    private fun zoomKey(id: Int) = intPreferencesKey("zoom_$id")
    private fun followKey(id: Int) = booleanPreferencesKey("follow_$id")
    private fun widthKey(id: Int) = intPreferencesKey("width_px_$id")
    private fun heightKey(id: Int) = intPreferencesKey("height_px_$id")
    private fun renderedKey(id: Int) = longPreferencesKey("rendered_ms_$id")

    suspend fun get(context: Context, appWidgetId: Int): WidgetViewport {
        return context.widgetViewportDataStore.data.map { prefs ->
            WidgetViewport(
                appWidgetId = appWidgetId,
                latitude = prefs[latKey(appWidgetId)] ?: 39.8283,
                longitude = prefs[lonKey(appWidgetId)] ?: -98.5795,
                zoom = prefs[zoomKey(appWidgetId)] ?: 7,
                followGps = prefs[followKey(appWidgetId)] ?: true,
                widthPx = prefs[widthKey(appWidgetId)] ?: 720,
                heightPx = prefs[heightKey(appWidgetId)] ?: 420,
                lastRenderedEpochMs = prefs[renderedKey(appWidgetId)] ?: 0L,
            )
        }.first()
    }

    suspend fun updateDimensions(context: Context, appWidgetId: Int, widthPx: Int, heightPx: Int) {
        context.widgetViewportDataStore.edit { prefs ->
            prefs[widthKey(appWidgetId)] = widthPx.coerceIn(240, 1080)
            prefs[heightKey(appWidgetId)] = heightPx.coerceIn(180, 960)
        }
    }

    suspend fun panByFraction(context: Context, appWidgetId: Int, dLatFactor: Double, dLonFactor: Double) {
        val current = get(context, appWidgetId)
        val spanDeg = 180.0 / (1 shl current.zoom.coerceIn(2, 17))
        context.widgetViewportDataStore.edit { prefs ->
            prefs[latKey(appWidgetId)] = (current.latitude + spanDeg * dLatFactor).coerceIn(-85.0, 85.0)
            prefs[lonKey(appWidgetId)] = (((current.longitude + spanDeg * dLonFactor) + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
            prefs[followKey(appWidgetId)] = false
        }
    }

    suspend fun adjustZoom(context: Context, appWidgetId: Int, delta: Int) {
        val current = get(context, appWidgetId)
        context.widgetViewportDataStore.edit { prefs ->
            prefs[zoomKey(appWidgetId)] = (current.zoom + delta).coerceIn(2, 17)
        }
    }

    suspend fun markRendered(context: Context, appWidgetId: Int, epochMs: Long = System.currentTimeMillis()) {
        context.widgetViewportDataStore.edit { prefs ->
            prefs[renderedKey(appWidgetId)] = epochMs
        }
    }

    suspend fun deleteForWidget(context: Context, appWidgetId: Int) {
        context.widgetViewportDataStore.edit { prefs ->
            prefs.remove(latKey(appWidgetId))
            prefs.remove(lonKey(appWidgetId))
            prefs.remove(zoomKey(appWidgetId))
            prefs.remove(followKey(appWidgetId))
            prefs.remove(widthKey(appWidgetId))
            prefs.remove(heightKey(appWidgetId))
            prefs.remove(renderedKey(appWidgetId))
        }
    }
}
