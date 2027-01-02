package com.geoauto.app.offline

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.os.PowerManager
import android.os.SystemClock
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import timber.log.Timber
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Schedules [OfflineDownloadJobService] using API 34+ user-initiated data transfer jobs
 * (`setUserInitiated(true)` + `setEstimatedNetworkBytes`) with automatic fallback to a standard
 * network-constrained [JobInfo] on older Android releases.
 */
object OfflineDownloadScheduler {
    private const val TAG = "OfflineDownloadScheduler"
    private const val MAX_CANCELLED_JOB_IDS = 256
    internal const val JOB_ID_BASE = 4100
    internal const val EXTRA_REGION_ID = "region_id"
    internal const val EXTRA_REGION_NAME = "region_name"
    internal const val EXTRA_ESTIMATED_BYTES = "estimated_bytes"
    internal const val DEFAULT_BACKOFF_DELAY_SECONDS = 30L
    private const val DEFAULT_BACKOFF_DELAY_MS = DEFAULT_BACKOFF_DELAY_SECONDS * 1_000L
    private val cancelledJobLock = Any()
    private val cancelledJobIds = LinkedHashSet<Int>()
    private val scheduleGenerationByJobId = HashMap<Int, Long>()

    fun jobIdForRegion(regionId: Long): Int =
        JOB_ID_BASE + (regionId.toInt() and 0x000FFFFF)

    fun uniqueWorkNameForRegion(regionId: Long): String =
        "geosweep_offline_download_$regionId"

    internal fun requiredNetworkType(wifiUnmeteredOnly: Boolean): Int =
        if (wifiUnmeteredOnly) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY

    fun buildConstraints(wifiUnmeteredOnly: Boolean = true): Constraints =
        Constraints.Builder()
            .setRequiredNetworkType(
                if (wifiUnmeteredOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
            )
            .setRequiresBatteryNotLow(true)
            .build()

    fun buildWorkRequest(
        regionId: Long,
        regionName: String,
        estimatedBytes: Long,
        wifiUnmeteredOnly: Boolean = true
    ): OneTimeWorkRequest =
        OneTimeWorkRequestBuilder<OfflineDownloadWorker>()
            .setConstraints(buildConstraints(wifiUnmeteredOnly))
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                DEFAULT_BACKOFF_DELAY_SECONDS,
                TimeUnit.SECONDS
            )
            .setInputData(
                workDataOf(
                    EXTRA_REGION_ID to regionId,
                    EXTRA_REGION_NAME to regionName,
                    EXTRA_ESTIMATED_BYTES to estimatedBytes.coerceAtLeast(0L)
                )
            )
            .build()

    fun scheduleBatteryFriendlySync(
        context: Context,
        regionId: Long,
        regionName: String,
        estimatedBytes: Long,
        wifiUnmeteredOnly: Boolean = true
    ): Boolean {
        recordScheduled(jobIdForRegion(regionId))
        return try {
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                uniqueWorkNameForRegion(regionId),
                ExistingWorkPolicy.REPLACE,
                buildWorkRequest(
                    regionId = regionId,
                    regionName = regionName,
                    estimatedBytes = estimatedBytes,
                    wifiUnmeteredOnly = wifiUnmeteredOnly
                )
            )
            true
        } catch (error: Exception) {
            Timber.tag(TAG).w(error, "Unable to enqueue offline download work for region %s", regionId)
            false
        }
    }

    fun buildJobInfo(
        context: Context,
        regionId: Long,
        regionName: String,
        estimatedBytes: Long,
        sdkInt: Int = Build.VERSION.SDK_INT,
        wifiUnmeteredOnly: Boolean = false
    ): JobInfo {
        val extras = PersistableBundle().apply {
            putLong(EXTRA_REGION_ID, regionId)
            putString(EXTRA_REGION_NAME, regionName)
            putLong(EXTRA_ESTIMATED_BYTES, estimatedBytes.coerceAtLeast(0L))
        }
        val builder = JobInfo.Builder(
            jobIdForRegion(regionId),
            ComponentName(context.applicationContext, OfflineDownloadJobService::class.java)
        )
            .setRequiredNetworkType(
                requiredNetworkType(wifiUnmeteredOnly)
            )
            .setExtras(extras)

        if (sdkInt >= Build.VERSION_CODES.P && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builder.setEstimatedNetworkBytes(estimatedBytes.coerceAtLeast(1024L), 1024L)
        }
        if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        ) {
            builder.setUserInitiated(true)
        } else {
            builder
                .setRequiresBatteryNotLow(true)
                .setBackoffCriteria(DEFAULT_BACKOFF_DELAY_MS, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
        }
        return builder.build()
    }

    fun scheduleDownload(
        context: Context,
        regionId: Long,
        regionName: String,
        estimatedBytes: Long,
        wifiUnmeteredOnly: Boolean = false
    ): Boolean {
        recordScheduled(jobIdForRegion(regionId))
        val appContext = context.applicationContext
        val scheduler = appContext.getSystemService(JobScheduler::class.java) ?: return false
        return try {
            val jobInfo = buildJobInfo(
                context = appContext,
                regionId = regionId,
                regionName = regionName,
                estimatedBytes = estimatedBytes,
                wifiUnmeteredOnly = wifiUnmeteredOnly
            )
            scheduler.schedule(jobInfo) == JobScheduler.RESULT_SUCCESS
        } catch (error: Exception) {
            Timber.tag(TAG).w(error, "Unable to schedule offline download job for region %s", regionId)
            false
        }
    }

    fun cancelDownload(context: Context, regionId: Long) {
        val jobId = jobIdForRegion(regionId)
        markCancelled(jobId)
        val appContext = context.applicationContext
        val scheduler = appContext.getSystemService(JobScheduler::class.java)
        if (scheduler != null) {
            runCatching { scheduler.cancel(jobId) }
        }
        runCatching {
            WorkManager.getInstance(appContext)
                .cancelUniqueWork(uniqueWorkNameForRegion(regionId))
        }
    }

    internal fun recordScheduled(jobId: Int): Long =
        synchronized(cancelledJobLock) {
            cancelledJobIds.remove(jobId)
            val next = (scheduleGenerationByJobId[jobId] ?: 0L) + 1L
            scheduleGenerationByJobId[jobId] = next
            next
        }

    internal fun currentGeneration(jobId: Int): Long =
        synchronized(cancelledJobLock) { scheduleGenerationByJobId[jobId] ?: 0L }

    internal fun isGenerationSuperseded(jobId: Int, startedGeneration: Long?): Boolean =
        startedGeneration != null && currentGeneration(jobId) != startedGeneration

    internal fun markCancelled(jobId: Int) {
        synchronized(cancelledJobLock) {
            if (cancelledJobIds.size >= MAX_CANCELLED_JOB_IDS && jobId !in cancelledJobIds) {
                val iterator = cancelledJobIds.iterator()
                if (iterator.hasNext()) {
                    iterator.next()
                    iterator.remove()
                }
            }
            cancelledJobIds.add(jobId)
        }
    }

    internal fun consumeCancelled(jobId: Int): Boolean =
        synchronized(cancelledJobLock) { cancelledJobIds.remove(jobId) }

    internal fun isCancelled(jobId: Int): Boolean =
        synchronized(cancelledJobLock) { jobId in cancelledJobIds }
}

/**
 * JobService backing offline basemap region downloads, supporting API 34+ user-initiated
 * data transfer jobs and graceful completion/rescheduling on interruption.
 */
class OfflineDownloadJobService : JobService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<Int, Job>()
    private val jobGenerations = ConcurrentHashMap<Int, Long>()

    override fun onStartJob(params: JobParameters?): Boolean {
        if (params == null) return false
        val startedGeneration = OfflineDownloadScheduler.currentGeneration(params.jobId)
        if (OfflineDownloadScheduler.isCancelled(params.jobId)) {
            return false
        }

        val regionId = params.extras.getLong(OfflineDownloadScheduler.EXTRA_REGION_ID, -1L)
        val regionName = params.extras.getString(OfflineDownloadScheduler.EXTRA_REGION_NAME)
            ?.takeIf { it.isNotBlank() }
            ?: "Offline region"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && params.isUserInitiatedJob) {
            runCatching {
                setNotification(
                    params,
                    params.jobId,
                    buildProgressNotification(regionName),
                    JOB_END_NOTIFICATION_POLICY_REMOVE
                )
            }
        }

        lateinit var job: Job
        job = serviceScope.launch(start = CoroutineStart.LAZY) {
            var reschedule = false
            try {
                if (AppServicesContainer.isInitialized) {
                    val manager = AppServicesContainer.offlineCacheManager
                    val summaries = manager.refresh()
                    if (regionId > 0L) {
                        val target = summaries.firstOrNull { it.id == regionId }
                        if (target != null && !target.isComplete && !target.isActive && target.error == null) {
                            if (OfflineDownloadScheduler.isCancelled(params.jobId)) {
                                return@launch
                            }
                            // The job's network constraint has been met. Activate MapLibre directly.
                            manager.resume(regionId, scheduleJob = false)
                        }
                        val stallGuard = OfflineDownloadStallGuard(SystemClock.elapsedRealtime())
                        var displayedProgress: Pair<Long, Long>? = null
                        while (true) {
                            val current = manager.refresh().firstOrNull { it.id == regionId }
                            if (current == null || current.isComplete || current.error != null) break
                            val now = SystemClock.elapsedRealtime()
                            if (stallGuard.isStalled(
                                    nowMs = now,
                                    isActive = current.isActive,
                                    completedResources = current.completedResources,
                                )
                            ) {
                                manager.failDownloadFromJob(
                                    regionId,
                                    "Offline transfer stalled and was paused. Resume it when ready."
                                )
                                break
                            }
                            val progress = current.completedResources to current.requiredResources
                            if (progress != displayedProgress && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && params.isUserInitiatedJob) {
                                displayedProgress = progress
                                runCatching {
                                    setNotification(
                                        params,
                                        params.jobId,
                                        buildProgressNotification(regionName, progress),
                                        JOB_END_NOTIFICATION_POLICY_REMOVE
                                    )
                                }
                            }
                            delay(1_000L)
                        }
                    }
                } else {
                    reschedule = true
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Timber.tag(TAG).w(error, "Offline download job failed for region %s", regionId)
                if (regionId > 0L && AppServicesContainer.isInitialized) {
                    runCatching {
                        withContext(Dispatchers.Main.immediate) {
                            AppServicesContainer.offlineCacheManager.pauseFromDownloadJob(regionId)
                        }
                    }
                }
                reschedule = true
            } finally {
                if (activeJobs.remove(params.jobId, job)) {
                    jobGenerations.remove(params.jobId, startedGeneration)
                    jobFinished(params, reschedule)
                }
            }
        }
        activeJobs[params.jobId] = job
        jobGenerations[params.jobId] = startedGeneration
        job.start()
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        val jobId = params?.jobId ?: return false
        activeJobs.remove(jobId)?.cancel()
        val startedGeneration = jobGenerations[jobId]
        if (startedGeneration != null) {
            jobGenerations.remove(jobId, startedGeneration)
        }
        if (OfflineDownloadScheduler.isGenerationSuperseded(jobId, startedGeneration)) {
            return false
        }
        val regionId = params.extras.getLong(OfflineDownloadScheduler.EXTRA_REGION_ID, -1L)
        if (regionId > 0L && AppServicesContainer.isInitialized) {
            // Complete the native pause before returning so a replacement constrained job cannot
            // race ahead and leave MapLibre running on the old network.
            runCatching {
                AppServicesContainer.offlineCacheManager.pauseFromDownloadJob(regionId)
            }
        }
        if (OfflineDownloadScheduler.consumeCancelled(jobId)) {
            return false
        }
        if (regionId > 0L && AppServicesContainer.isInitialized) {
            val regionStillExists = AppServicesContainer.offlineCacheManager.regions.value
                .any { it.id == regionId }
            if (!regionStillExists) {
                return false
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val stopReason = params.stopReason
            if (stopReason == JobParameters.STOP_REASON_CANCELLED_BY_APP ||
                stopReason == JobParameters.STOP_REASON_USER
            ) {
                return false
            }
        }
        return true
    }

    override fun onDestroy() {
        serviceScope.cancel()
        activeJobs.clear()
        jobGenerations.clear()
        super.onDestroy()
    }

    private fun buildProgressNotification(
        regionName: String,
        progress: Pair<Long, Long>? = null
    ): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager != null && manager.getNotificationChannel(NOTIFICATION_CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "Offline Map Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Background downloads for offline basemap regions."
            }
            manager.createNotificationChannel(channel)
        }
        return Notification.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_geosweep)
            .setContentTitle("Downloading offline map")
            .setContentText(
                if (progress == null || progress.second <= 0L) regionName
                else "$regionName · ${progress.first} / ${progress.second} resources"
            )
            .setOngoing(true)
            .build()
    }

    private companion object {
        const val TAG = "OfflineDownloadJobSvc"
        const val NOTIFICATION_CHANNEL_ID = "geosweep_offline_downloads"
    }
}

internal class OfflineDownloadStallGuard(
    private val startedAtMs: Long,
    private val startupTimeoutMs: Long = DEFAULT_STARTUP_TIMEOUT_MS,
    private val noProgressTimeoutMs: Long = DEFAULT_NO_PROGRESS_TIMEOUT_MS
) {
    private var hasBecomeActive = false
    private var lastProgressAtMs = startedAtMs
    private var lastCompletedResources = 0L

    fun isStalled(nowMs: Long, isActive: Boolean, completedResources: Long): Boolean {
        if (isActive) hasBecomeActive = true
        if (completedResources > lastCompletedResources) {
            lastCompletedResources = completedResources
            lastProgressAtMs = nowMs
        }
        val referenceMs = if (hasBecomeActive) lastProgressAtMs else startedAtMs
        val timeoutMs = if (hasBecomeActive) noProgressTimeoutMs else startupTimeoutMs
        return nowMs - referenceMs >= timeoutMs
    }

    companion object {
        const val DEFAULT_STARTUP_TIMEOUT_MS = 30_000L
        const val DEFAULT_NO_PROGRESS_TIMEOUT_MS = 5 * 60_000L
    }
}

/**
 * Battery-friendly WorkManager worker for deferred offline basemap region syncs.
 * Enforces unmetered network (when requested), battery-not-low, Power Saver check,
 * and exponential backoff on retry.
 */
class OfflineDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val regionId = inputData.getLong(OfflineDownloadScheduler.EXTRA_REGION_ID, -1L)
        val jobId = OfflineDownloadScheduler.jobIdForRegion(regionId)
        if (OfflineDownloadScheduler.isCancelled(jobId)) {
            OfflineDownloadScheduler.consumeCancelled(jobId)
            return Result.success()
        }
        if (isPowerSaveMode(applicationContext)) {
            return Result.retry()
        }
        if (!AppServicesContainer.isInitialized) {
            return Result.retry()
        }
        return try {
            val manager = AppServicesContainer.offlineCacheManager
            val summaries = manager.refresh()
            if (regionId > 0L) {
                val target = summaries.firstOrNull { it.id == regionId }
                    ?: return Result.success()
                if (!target.isComplete && !target.isActive && target.error == null) {
                    if (OfflineDownloadScheduler.isCancelled(jobId)) {
                        OfflineDownloadScheduler.consumeCancelled(jobId)
                        return Result.success()
                    }
                    manager.resume(regionId, scheduleJob = false)
                }
                val stallGuard = OfflineDownloadStallGuard(SystemClock.elapsedRealtime())
                while (true) {
                    if (isStopped || OfflineDownloadScheduler.isCancelled(jobId)) {
                        manager.pauseFromDownloadJob(regionId)
                        return if (OfflineDownloadScheduler.consumeCancelled(jobId)) {
                            Result.success()
                        } else {
                            Result.retry()
                        }
                    }
                    if (isPowerSaveMode(applicationContext)) {
                        manager.pauseFromDownloadJob(regionId)
                        return Result.retry()
                    }
                    val current = manager.refresh().firstOrNull { it.id == regionId }
                    if (current == null || current.isComplete) return Result.success()
                    if (current.error != null) return Result.retry()
                    if (stallGuard.isStalled(
                            nowMs = SystemClock.elapsedRealtime(),
                            isActive = current.isActive,
                            completedResources = current.completedResources
                        )
                    ) {
                        manager.failDownloadFromJob(
                            regionId,
                            "Offline transfer stalled and was paused. Resume it when ready."
                        )
                        return Result.retry()
                    }
                    delay(1_000L)
                }
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            if (regionId > 0L && AppServicesContainer.isInitialized) {
                AppServicesContainer.offlineCacheManager.pauseFromDownloadJob(regionId)
            }
            throw cancelled
        } catch (error: Exception) {
            Timber.tag(TAG).w(error, "Offline download worker failed for region %s", regionId)
            if (regionId > 0L && AppServicesContainer.isInitialized) {
                runCatching {
                    withContext(Dispatchers.Main.immediate) {
                        AppServicesContainer.offlineCacheManager.pauseFromDownloadJob(regionId)
                    }
                }
            }
            Result.retry()
        }
    }

    internal companion object {
        private const val TAG = "OfflineDownloadWorker"

        internal fun isPowerSaveMode(context: Context): Boolean =
            context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
    }
}
