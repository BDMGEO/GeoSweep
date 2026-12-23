package com.geoauto.app.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

class WidgetSnapshotWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val requestedWidgetId = inputData.getInt(KEY_APP_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val targetIds = if (requestedWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            listOf(requestedWidgetId)
        } else {
            AppWidgetManager.getInstance(applicationContext)
                .getAppWidgetIds(ComponentName(applicationContext, GeoMapAppWidgetReceiver::class.java))
                .toList()
        }

        if (targetIds.isEmpty()) {
            return Result.success()
        }

        var anyOfflineFallback = false
        for (widgetId in targetIds) {
            try {
                val rendered = WidgetSnapshotRenderer.renderToCacheFile(applicationContext, widgetId)
                if (rendered.offlineFallback) {
                    anyOfflineFallback = true
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                WidgetViewportStore.markOfflineCached(applicationContext, widgetId, offlineCached = true)
                anyOfflineFallback = true
            }
        }

        updateWidgets(targetIds, requestedWidgetId)
        return if (anyOfflineFallback && shouldRetryOfflineFallback(runAttemptCount)) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    private suspend fun updateWidgets(targetIds: List<Int>, requestedWidgetId: Int) {
        val widget = GeoMapAppWidget()
        if (requestedWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            val manager = GlanceAppWidgetManager(applicationContext)
            val glanceId = manager.getGlanceIds(GeoMapAppWidget::class.java)
                .firstOrNull { id ->
                    runCatching { manager.getAppWidgetId(id) }.getOrNull() == requestedWidgetId
                }
            if (glanceId != null) {
                widget.update(applicationContext, glanceId)
                return
            }
        }
        widget.updateAll(applicationContext)
    }

    companion object {
        const val KEY_APP_WIDGET_ID = "app_widget_id"
        private const val UNIQUE_PERIODIC_WORK = "geoauto_widget_periodic_refresh"

        fun uniqueWorkName(appWidgetId: Int): String = "geosweep_widget_$appWidgetId"

        fun connectedConstraints(): Constraints =
            Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

        fun enqueueNow(
            context: Context,
            appWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID
        ) {
            val request = OneTimeWorkRequestBuilder<WidgetSnapshotWorker>()
                .setConstraints(connectedConstraints())
                .setInputData(workDataOf(KEY_APP_WIDGET_ID to appWidgetId))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                uniqueWorkName(appWidgetId),
                oneTimeWorkPolicy(),
                request
            )
        }

        fun schedulePeriodic(context: Context, intervalMinutes: Long = 15L) {
            val request = PeriodicWorkRequestBuilder<WidgetSnapshotWorker>(
                normalizePeriodicInterval(intervalMinutes),
                TimeUnit.MINUTES
            )
                .setConstraints(connectedConstraints())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_WORK,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        internal fun normalizePeriodicInterval(intervalMinutes: Long): Long =
            intervalMinutes.coerceAtLeast(15L)

        internal fun oneTimeWorkPolicy(): ExistingWorkPolicy = ExistingWorkPolicy.APPEND_OR_REPLACE

        internal fun shouldRetryOfflineFallback(runAttemptCount: Int): Boolean =
            runAttemptCount < MAX_OFFLINE_FALLBACK_RETRIES

        private const val MAX_OFFLINE_FALLBACK_RETRIES = 3
    }
}
