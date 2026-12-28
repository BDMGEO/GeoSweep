package com.geoauto.app.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.action.ActionCallback
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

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
        val lock = widgetActionLocks.computeIfAbsent(appWidgetId) { Mutex() }

        val pendingAction = lock.withLock {
            val viewport = WidgetViewportStore.get(appContext, appWidgetId)
            when (resolveStatusPillAction(viewport.feedMode, viewport.isFetchingSingleFrame)) {
                StatusPillAction.NO_OP_IN_FLIGHT -> null
                StatusPillAction.PAUSE_AND_CANCEL_PERIODIC -> {
                    WidgetViewportStore.setFeedMode(appContext, appWidgetId, WidgetFeedMode.PAUSED)
                    PendingAction.Pause
                }
                StatusPillAction.FETCH_SINGLE_FRAME_AND_STAY_PAUSED -> {
                    val fetchToken = UUID.randomUUID().toString()
                    WidgetSnapshotWorker.registerSingleFrameFetchToken(appWidgetId, fetchToken)
                    WidgetViewportStore.setFetchingSingleFrame(appContext, appWidgetId, true)
                    PendingAction.FetchSingleFrame(fetchToken)
                }
            }
        } ?: return

        when (pendingAction) {
            PendingAction.Pause -> {
                WidgetSnapshotWorker.cancelPeriodicUpdates(appContext, appWidgetId)
                WidgetSnapshotWorker.publishWidgetUpdate(appContext, appWidgetId)
            }
            is PendingAction.FetchSingleFrame -> {
                WidgetSnapshotWorker.publishWidgetUpdate(appContext, appWidgetId)
                WidgetSnapshotWorker.enqueueSingleLatestFrame(
                    context = appContext,
                    appWidgetId = appWidgetId,
                    keepPausedAfterLoad = true,
                    fetchToken = pendingAction.token,
                )
            }
        }
    }

    private sealed interface PendingAction {
        data object Pause : PendingAction
        data class FetchSingleFrame(val token: String) : PendingAction
    }

    private companion object {
        val widgetActionLocks = ConcurrentHashMap<Int, Mutex>()
    }
}
