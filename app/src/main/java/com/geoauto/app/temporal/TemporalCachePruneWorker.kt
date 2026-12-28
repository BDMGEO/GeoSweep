package com.geoauto.app.temporal

import android.content.Context
import android.os.PowerManager
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.geoauto.app.AppServicesContainer
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * Battery-friendly WorkManager worker that prunes expired temporal raster frame cache
 * entries without spawning a raw daemon thread during cold start.
 */
class TemporalCachePruneWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (isPowerSaveMode(applicationContext)) {
            return Result.retry()
        }
        if (!AppServicesContainer.isInitialized) {
            return Result.success()
        }
        return runCatching {
            AppServicesContainer.temporalFrameCache.pruneExpired(Instant.now())
            Result.success()
        }.getOrElse {
            Result.retry()
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "geosweep_temporal_frame_cache_prune"
        const val DEFAULT_BACKOFF_DELAY_SECONDS = 30L

        fun pruneConstraints(): Constraints =
            Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .build()

        fun buildWorkRequest(): OneTimeWorkRequest =
            OneTimeWorkRequestBuilder<TemporalCachePruneWorker>()
                .setConstraints(pruneConstraints())
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    DEFAULT_BACKOFF_DELAY_SECONDS,
                    TimeUnit.SECONDS,
                )
                .build()

        fun enqueue(context: Context) {
            runCatching {
                WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                    UNIQUE_WORK_NAME,
                    ExistingWorkPolicy.KEEP,
                    buildWorkRequest(),
                )
            }
        }

        internal fun isPowerSaveMode(context: Context): Boolean =
            context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
    }
}
