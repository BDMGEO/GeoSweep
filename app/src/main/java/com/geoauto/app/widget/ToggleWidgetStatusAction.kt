package com.geoauto.app.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.action.ActionCallback

/**
 * Handles taps on the top-right widget status pill:
 * - LIVE -> switches to PAUSED and cancels periodic background updates (0 bytes).
 * - PAUSED / OFFLINE -> triggers a one-shot fetch for ONLY the latest radar image and stays PAUSED.
 */
class ToggleWidgetStatusAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val appContext = context.applicationContext
        val appWidgetId = GlanceAppWidgetManager(appContext).getAppWidgetId(glanceId)
        val viewport = WidgetViewportStore.get(appContext, appWidgetId)

        when (resolveStatusPillAction(viewport.feedMode, viewport.isFetchingSingleFrame)) {
            StatusPillAction.NO_OP_IN_FLIGHT -> return
            StatusPillAction.PAUSE_AND_CANCEL_PERIODIC -> {
                WidgetViewportStore.setFeedMode(appContext, appWidgetId, WidgetFeedMode.PAUSED)
                WidgetSnapshotWorker.cancelPeriodicUpdates(appContext, appWidgetId)
                WidgetSnapshotWorker.publishWidgetUpdate(appContext, appWidgetId)
            }
            StatusPillAction.FETCH_SINGLE_FRAME_AND_STAY_PAUSED -> {
                WidgetViewportStore.setFetchingSingleFrame(appContext, appWidgetId, true)
                WidgetSnapshotWorker.publishWidgetUpdate(appContext, appWidgetId)
                WidgetSnapshotWorker.enqueueSingleLatestFrame(
                    context = appContext,
                    appWidgetId = appWidgetId,
                    keepPausedAfterLoad = true,
                )
            }
        }
    }
}
