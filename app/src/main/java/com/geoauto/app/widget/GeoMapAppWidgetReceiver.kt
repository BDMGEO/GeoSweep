package com.geoauto.app.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class GeoMapAppWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = GeoMapAppWidget()
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        // Per-widget periodic updates are scheduled by GeoWidgetConfigActivity on save.
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        val appContext = context.applicationContext
        cleanupScope.launch {
            for (appWidgetId in appWidgetIds) {
                val viewport = WidgetViewportStore.get(appContext, appWidgetId)
                if (viewport.feedMode != WidgetFeedMode.PAUSED) {
                    WidgetSnapshotWorker.refreshNow(appContext, appWidgetId)
                }
            }
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        val appContext = context.applicationContext
        appWidgetIds.forEach { appWidgetId ->
            WidgetSnapshotWorker.cancelWidget(appContext, appWidgetId)
            WidgetSnapshotWorker.cancelPeriodicUpdates(appContext, appWidgetId)
        }
        cleanupScope.launch {
            for (appWidgetId in appWidgetIds) {
                WidgetSnapshotRenderer.deleteWidget(appContext, appWidgetId)
            }
        }
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetSnapshotWorker.cancelPeriodic(context)
    }
}
