package app.geosweep.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * ADR-005 (S-04): NEVER calls startForegroundService() from a background widget worker.
 */
class WidgetSnapshotWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val targetId = inputData.getInt(KEY_WIDGET_ID, -1)
            val manager = GlanceAppWidgetManager(applicationContext)
            if (targetId != -1) {
                WidgetSnapshotRenderer.renderForWidget(applicationContext, targetId)
            } else {
                val ids = manager.getGlanceIds(GeoMapAppWidget::class.java)
                for (gid in ids) {
                    val appWidgetId = manager.getAppWidgetId(gid)
                    WidgetSnapshotRenderer.renderForWidget(applicationContext, appWidgetId)
                }
            }
            GeoMapAppWidget().updateAll(applicationContext)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val KEY_WIDGET_ID = "app_widget_id"
        private const val PERIODIC_WORK_NAME = "geosweep_widget_periodic_refresh"

        fun enqueueForWidget(context: Context, appWidgetId: Int) {
            val req = OneTimeWorkRequestBuilder<WidgetSnapshotWorker>()
                .setInputData(Data.Builder().putInt(KEY_WIDGET_ID, appWidgetId).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "geosweep_widget_refresh_$appWidgetId",
                ExistingWorkPolicy.REPLACE,
                req,
            )
        }

        fun schedulePeriodic(context: Context, intervalMinutes: Long = 15L) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()
            val req = PeriodicWorkRequestBuilder<WidgetSnapshotWorker>(
                intervalMinutes.coerceAtLeast(15L),
                TimeUnit.MINUTES,
            )
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req,
            )
        }
    }
}
