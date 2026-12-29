package com.geoauto.app.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.glance.state.PreferencesGlanceStateDefinition

/**
 * Publishes Glance widget state sync nonces and triggers widget recomposition
 * without coupling callers to [WidgetSnapshotWorker].
 */
internal object WidgetSnapshotPublisher {
    suspend fun publishUpdate(
        context: Context,
        requestedWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID,
    ) {
        val appContext = context.applicationContext
        val widget = GeoMapAppWidget()
        val manager = GlanceAppWidgetManager(appContext)
        val allGlanceIds = runCatching { manager.getGlanceIds(GeoMapAppWidget::class.java) }.getOrDefault(emptyList())
        val matchingIds = if (requestedWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            allGlanceIds.filter { id ->
                runCatching { manager.getAppWidgetId(id) }.getOrNull() == requestedWidgetId
            }
        } else {
            allGlanceIds
        }
        val nonce = System.currentTimeMillis()
        if (matchingIds.isNotEmpty()) {
            for (glanceId in matchingIds) {
                runCatching {
                    updateAppWidgetState(appContext, PreferencesGlanceStateDefinition, glanceId) { prefs ->
                        prefs.toMutablePreferences().apply {
                            this[WIDGET_SYNC_NONCE_KEY] = nonce
                        }
                    }
                }
                runCatching { widget.update(appContext, glanceId) }
            }
            return
        }
        if (requestedWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            runCatching { widget.updateAll(appContext) }
        }
    }
}
