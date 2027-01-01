package com.geoauto.app.offline

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.Looper
import android.os.PersistableBundle
import android.os.PowerManager
import androidx.work.BackoffPolicy
import androidx.work.Configuration
import androidx.work.DefaultWorkerFactory
import androidx.work.ExperimentalConfigurationApi
import androidx.work.ForegroundUpdater
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.ProgressUpdater
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.impl.WorkManagerImpl
import androidx.work.impl.utils.taskexecutor.TaskExecutor
import androidx.work.impl.utils.taskexecutor.WorkManagerTaskExecutor
import androidx.work.workDataOf
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.GeoAutoApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionDefinition
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowJobService
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.util.Collections
import java.util.IdentityHashMap
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [35],
    application = android.app.Application::class,
    shadows = [
        OfflineDownloadJobServiceBehaviorTest.CapturingShadowJobService::class,
        OfflineDownloadJobServiceBehaviorTest.FakeShadowOfflineManager::class,
        OfflineDownloadJobServiceBehaviorTest.FakeShadowOfflineRegion::class,
    ],
)
class OfflineDownloadJobServiceBehaviorTest {

    @Implements(JobService::class)
    class CapturingShadowJobService : ShadowJobService() {
        var lastNotificationId: Int? = null
        var lastNotification: Notification? = null
        var lastNotificationEndPolicy: Int? = null

        @Implementation(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        override fun setNotification(
            params: JobParameters?,
            notificationId: Int,
            notification: Notification?,
            jobEndNotificationPolicy: Int,
        ) {
            super.setNotification(params, notificationId, notification, jobEndNotificationPolicy)
            lastNotificationId = notificationId
            lastNotification = notification
            lastNotificationEndPolicy = jobEndNotificationPolicy
        }
    }

    @Implements(OfflineManager::class, isInAndroidSdk = false)
    class FakeShadowOfflineManager {
        @RealObject
        lateinit var realObject: OfflineManager

        @Implementation
        fun listOfflineRegions(callback: OfflineManager.ListOfflineRegionsCallback) {
            val handler = handlers[realObject]
            if (handler != null) {
                handler(callback)
            } else {
                Shadow.directlyOn(
                    realObject,
                    OfflineManager::class.java,
                    "listOfflineRegions",
                    ReflectionHelpers.ClassParameter.from(
                        OfflineManager.ListOfflineRegionsCallback::class.java,
                        callback,
                    ),
                )
            }
        }

        companion object {
            val handlers: MutableMap<OfflineManager, (OfflineManager.ListOfflineRegionsCallback) -> Unit> =
                Collections.synchronizedMap(IdentityHashMap())
        }
    }

    data class FakeRegionState(
        val id: Long,
        val definition: OfflineRegionDefinition,
        var metadata: ByteArray,
        var downloadState: Int = OfflineRegion.STATE_INACTIVE,
        var observer: OfflineRegion.OfflineRegionObserver? = null,
        val downloadStateHistory: MutableList<Int> = mutableListOf(),
        var onSetDownloadState: ((Int) -> Unit)? = null,
        var statusProvider: (FakeRegionState) -> OfflineRegionStatus,
    )

    @Implements(OfflineRegion::class, isInAndroidSdk = false)
    class FakeShadowOfflineRegion {
        @RealObject
        lateinit var realObject: OfflineRegion

        @Implementation
        fun getId(): Long =
            states[realObject]?.id
                ?: Shadow.directlyOn(realObject, OfflineRegion::class.java, "getId")

        @Implementation
        fun getDefinition(): OfflineRegionDefinition =
            states[realObject]?.definition
                ?: Shadow.directlyOn(realObject, OfflineRegion::class.java, "getDefinition")

        @Implementation
        fun getMetadata(): ByteArray =
            states[realObject]?.metadata
                ?: Shadow.directlyOn(realObject, OfflineRegion::class.java, "getMetadata")

        @Implementation
        fun setObserver(observer: OfflineRegion.OfflineRegionObserver?) {
            val state = states[realObject]
            if (state != null) {
                state.observer = observer
            } else {
                Shadow.directlyOn(
                    realObject,
                    OfflineRegion::class.java,
                    "setObserver",
                    ReflectionHelpers.ClassParameter(
                        OfflineRegion.OfflineRegionObserver::class.java,
                        observer,
                    ),
                )
            }
        }

        @Implementation
        fun setDownloadState(stateValue: Int) {
            val state = states[realObject]
            if (state != null) {
                state.downloadState = stateValue
                state.downloadStateHistory += stateValue
                state.onSetDownloadState?.invoke(stateValue)
            } else {
                Shadow.directlyOn(
                    realObject,
                    OfflineRegion::class.java,
                    "setDownloadState",
                    ReflectionHelpers.ClassParameter.from(Int::class.javaPrimitiveType, stateValue),
                )
            }
        }

        @Implementation
        fun getStatus(callback: OfflineRegion.OfflineRegionStatusCallback) {
            val state = states[realObject]
            if (state != null) {
                callback.onStatus(state.statusProvider(state))
            } else {
                Shadow.directlyOn(
                    realObject,
                    OfflineRegion::class.java,
                    "getStatus",
                    ReflectionHelpers.ClassParameter.from(
                        OfflineRegion.OfflineRegionStatusCallback::class.java,
                        callback,
                    ),
                )
            }
        }

        @Implementation
        fun updateMetadata(
            bytes: ByteArray,
            callback: OfflineRegion.OfflineRegionUpdateMetadataCallback,
        ) {
            val state = states[realObject]
            if (state != null) {
                state.metadata = bytes
                callback.onUpdate(bytes)
            } else {
                Shadow.directlyOn(
                    realObject,
                    OfflineRegion::class.java,
                    "updateMetadata",
                    ReflectionHelpers.ClassParameter.from(ByteArray::class.java, bytes),
                    ReflectionHelpers.ClassParameter.from(
                        OfflineRegion.OfflineRegionUpdateMetadataCallback::class.java,
                        callback,
                    ),
                )
            }
        }

        companion object {
            val states: MutableMap<OfflineRegion, FakeRegionState> =
                Collections.synchronizedMap(IdentityHashMap())
        }
    }

    private lateinit var context: Context
    private val trackedRegionIds = mutableListOf<Long>()

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        val powerManager = context.getSystemService(PowerManager::class.java)
        Shadows.shadowOf(powerManager).setIsPowerSaveMode(false)
        setAppServicesState(initialized = false, manager = null)
    }

    @After
    fun tearDown() {
        trackedRegionIds.forEach { regionId ->
            OfflineDownloadScheduler.consumeCancelled(OfflineDownloadScheduler.jobIdForRegion(regionId))
        }
        trackedRegionIds.clear()
        FakeShadowOfflineManager.handlers.clear()
        FakeShadowOfflineRegion.states.clear()
        OfflineStyleFileServer.stop()
        val powerManager = context.getSystemService(PowerManager::class.java)
        Shadows.shadowOf(powerManager).setIsPowerSaveMode(false)
        setAppServicesState(initialized = false, manager = null)
    }

    @Test
    fun buildJobInfoUsesUserInitiatedTransferOnApi34PlusAndFallbacksBelowApi34() {
        val api34Unmetered = OfflineDownloadScheduler.buildJobInfo(
            context = context,
            regionId = 101L,
            regionName = "Delaware Coast",
            estimatedBytes = 500L, // below 1024 minimum -> clamped for estimatedNetworkBytes
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
            wifiUnmeteredOnly = true,
        )
        assertEquals(OfflineDownloadScheduler.jobIdForRegion(101L), api34Unmetered.id)
        assertEquals(
            ComponentName(context.applicationContext, OfflineDownloadJobService::class.java),
            api34Unmetered.service,
        )
        assertEquals(JobInfo.NETWORK_TYPE_UNMETERED, api34Unmetered.networkType)
        assertTrue(api34Unmetered.isUserInitiated)
        assertFalse(api34Unmetered.isRequireBatteryNotLow)
        assertEquals(1024L, api34Unmetered.estimatedNetworkDownloadBytes)
        assertEquals(1024L, api34Unmetered.estimatedNetworkUploadBytes)
        assertEquals(101L, api34Unmetered.extras.getLong(OfflineDownloadScheduler.EXTRA_REGION_ID))
        assertEquals("Delaware Coast", api34Unmetered.extras.getString(OfflineDownloadScheduler.EXTRA_REGION_NAME))
        assertEquals(500L, api34Unmetered.extras.getLong(OfflineDownloadScheduler.EXTRA_ESTIMATED_BYTES))

        val api33Fallback = OfflineDownloadScheduler.buildJobInfo(
            context = context,
            regionId = 102L,
            regionName = "Chesapeake",
            estimatedBytes = 12_345_678L,
            sdkInt = Build.VERSION_CODES.TIRAMISU,
            wifiUnmeteredOnly = false,
        )
        assertEquals(JobInfo.NETWORK_TYPE_ANY, api33Fallback.networkType)
        assertFalse(api33Fallback.isUserInitiated)
        assertTrue(api33Fallback.isRequireBatteryNotLow)
        assertEquals(JobInfo.BACKOFF_POLICY_EXPONENTIAL, api33Fallback.backoffPolicy)
        assertEquals(30_000L, api33Fallback.initialBackoffMillis)
        assertEquals(12_345_678L, api33Fallback.estimatedNetworkDownloadBytes)

        val api26PrePie = OfflineDownloadScheduler.buildJobInfo(
            context = context,
            regionId = 103L,
            regionName = "Legacy",
            estimatedBytes = -50L,
            sdkInt = Build.VERSION_CODES.O,
            wifiUnmeteredOnly = true,
        )
        assertFalse(api26PrePie.isUserInitiated)
        assertTrue(api26PrePie.isRequireBatteryNotLow)
        assertEquals(JobInfo.NETWORK_BYTES_UNKNOWN.toLong(), api26PrePie.estimatedNetworkDownloadBytes)
        assertEquals(0L, api26PrePie.extras.getLong(OfflineDownloadScheduler.EXTRA_ESTIMATED_BYTES))
    }

    @Test
    fun scheduleDownloadAndCancelDownloadInteractWithJobSchedulerAndFailurePath() {
        val regionId = trackRegion(201L)
        val jobId = OfflineDownloadScheduler.jobIdForRegion(regionId)
        val scheduler = context.getSystemService(JobScheduler::class.java)
        val shadowScheduler = Shadows.shadowOf(scheduler)

        assertTrue(
            OfflineDownloadScheduler.scheduleDownload(
                context = context,
                regionId = regionId,
                regionName = "Front Range",
                estimatedBytes = 4_000_000L,
                wifiUnmeteredOnly = true,
            ),
        )
        val scheduled = scheduler.getPendingJob(jobId)
        assertNotNull(scheduled)
        assertEquals(JobInfo.NETWORK_TYPE_UNMETERED, scheduled!!.networkType)
        assertFalse(OfflineDownloadScheduler.isCancelled(jobId))

        OfflineDownloadScheduler.cancelDownload(context, regionId)
        assertNull(scheduler.getPendingJob(jobId))
        assertTrue(OfflineDownloadScheduler.isCancelled(jobId))

        // JobScheduler failure path returns false cleanly.
        val failingRegionId = trackRegion(202L)
        val failingJobId = OfflineDownloadScheduler.jobIdForRegion(failingRegionId)
        shadowScheduler.failOnJob(failingJobId)
        assertFalse(
            OfflineDownloadScheduler.scheduleDownload(
                context = context,
                regionId = failingRegionId,
                regionName = "Failing",
                estimatedBytes = 2048L,
                wifiUnmeteredOnly = false,
            ),
        )
    }

    @Test
    fun scheduleBatteryFriendlySyncHandlesUninitializedWorkManagerGracefully() {
        val regionId = trackRegion(203L)
        val jobId = OfflineDownloadScheduler.jobIdForRegion(regionId)
        val beforeGen = OfflineDownloadScheduler.currentGeneration(jobId)

        // WorkManager is not initialized in bare Robolectric Application -> catches and returns false.
        val enqueued = OfflineDownloadScheduler.scheduleBatteryFriendlySync(
            context = context,
            regionId = regionId,
            regionName = "Deferred Region",
            estimatedBytes = 8192L,
            wifiUnmeteredOnly = true,
        )
        assertFalse(enqueued)
        assertEquals(beforeGen + 1L, OfflineDownloadScheduler.currentGeneration(jobId))
    }

    @Test
    fun workManagerJobIdsStayBelowOfflineDownloads() {
        val config = GeoAutoApplication().workManagerConfiguration
        assertTrue(config.minJobSchedulerId >= 0)
        assertTrue(config.maxJobSchedulerId < OfflineDownloadScheduler.jobIdForRegion(0L))
    }

    @Test
    fun jobIdForRegionMasksLargeRegionIdsDeterministically() {
        val masked = OfflineDownloadScheduler.jobIdForRegion(0x00F12345L)
        assertEquals(OfflineDownloadScheduler.JOB_ID_BASE + 0x12345, masked)
    }

    @Test
    fun onStartJobRejectsNullParamsAndAlreadyCancelledJobs() {
        val controller = Robolectric.buildService(OfflineDownloadJobService::class.java).create()
        val service = controller.get()
        try {
            assertFalse(service.onStartJob(null))

            val regionId = trackRegion(301L)
            val jobId = OfflineDownloadScheduler.jobIdForRegion(regionId)
            OfflineDownloadScheduler.markCancelled(jobId)
            val params = createJobParameters(jobId = jobId, extras = PersistableBundle())

            assertFalse(service.onStartJob(params))
            assertFalse(Shadows.shadowOf(service).getIsJobFinished())
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun onStartJobWithUserInitiatedAndMissingExtrasPostsChannelNotificationAndReschedulesWhenUninitialized() {
        val controller = Robolectric.buildService(OfflineDownloadJobService::class.java).create()
        val service = controller.get()
        val shadowService = Shadows.shadowOf(service)
        try {
            val regionId = trackRegion(302L)
            val jobId = OfflineDownloadScheduler.jobIdForRegion(regionId)
            OfflineDownloadScheduler.recordScheduled(jobId)

            // Empty extras exercise default regionId = -1L and fallback name = "Offline region".
            val params = createJobParameters(
                jobId = jobId,
                extras = PersistableBundle(),
                isUserInitiated = true,
            )

            assertTrue(service.onStartJob(params))

            // Notification channel was created by buildProgressNotification on API 34+ user-initiated jobs.
            val notifManager = context.getSystemService(NotificationManager::class.java)
            assertNotNull(notifManager.getNotificationChannel("geosweep_offline_downloads"))

            awaitCondition("jobFinished should be called when AppServicesContainer is uninitialized") {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                shadowService.getIsJobFinished()
            }
            assertTrue(shadowService.getIsRescheduleNeeded())
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun onStartJobHandlesExceptionFromOfflineCacheManagerAndReschedules() {
        val manager = OfflineCacheManager(context)
        setAppServicesState(initialized = true, manager = manager)

        val controller = Robolectric.buildService(OfflineDownloadJobService::class.java).create()
        val service = controller.get()
        val shadowService = Shadows.shadowOf(service)
        try {
            val regionId = trackRegion(303L)
            val jobId = OfflineDownloadScheduler.jobIdForRegion(regionId)
            OfflineDownloadScheduler.recordScheduled(jobId)
            val extras = PersistableBundle().apply {
                putLong(OfflineDownloadScheduler.EXTRA_REGION_ID, regionId)
                putString(OfflineDownloadScheduler.EXTRA_REGION_NAME, "Colorado")
            }
            val params = createJobParameters(jobId = jobId, extras = extras, isUserInitiated = false)

            assertTrue(service.onStartJob(params))
            awaitCondition("jobFinished should be called after manager.refresh() error catch") {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                shadowService.getIsJobFinished()
            }
            assertTrue(shadowService.getIsRescheduleNeeded())
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun onStopJobGuardsNullSupersededCancelledMissingRegionAndStopReasons() {
        val controller = Robolectric.buildService(OfflineDownloadJobService::class.java).create()
        val service = controller.get()
        try {
            // 1. Null params -> false
            assertFalse(service.onStopJob(null))

            // 2. Superseded generation -> returns false without rescheduling
            val supersededRegionId = trackRegion(401L)
            val supersededJobId = OfflineDownloadScheduler.jobIdForRegion(supersededRegionId)
            val gen1 = OfflineDownloadScheduler.recordScheduled(supersededJobId)
            putServiceJobGeneration(service, supersededJobId, gen1)
            OfflineDownloadScheduler.recordScheduled(supersededJobId) // advances to gen2
            val supersededParams = createJobParameters(
                jobId = supersededJobId,
                extras = PersistableBundle().apply {
                    putLong(OfflineDownloadScheduler.EXTRA_REGION_ID, supersededRegionId)
                },
                stopReason = JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY,
            )
            assertFalse(service.onStopJob(supersededParams))

            // 3. Cancelled job -> consumes cancelled flag and returns false
            val cancelledRegionId = trackRegion(402L)
            val cancelledJobId = OfflineDownloadScheduler.jobIdForRegion(cancelledRegionId)
            OfflineDownloadScheduler.markCancelled(cancelledJobId)
            val cancelledParams = createJobParameters(
                jobId = cancelledJobId,
                extras = PersistableBundle().apply {
                    putLong(OfflineDownloadScheduler.EXTRA_REGION_ID, cancelledRegionId)
                },
                stopReason = JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY,
            )
            assertFalse(service.onStopJob(cancelledParams))
            assertFalse(OfflineDownloadScheduler.isCancelled(cancelledJobId))

            // 4. App/User stop reasons -> returns false
            val appStoppedRegionId = trackRegion(403L)
            val appStoppedParams = createJobParameters(
                jobId = OfflineDownloadScheduler.jobIdForRegion(appStoppedRegionId),
                extras = PersistableBundle().apply {
                    putLong(OfflineDownloadScheduler.EXTRA_REGION_ID, appStoppedRegionId)
                },
                stopReason = JobParameters.STOP_REASON_CANCELLED_BY_APP,
            )
            assertFalse(service.onStopJob(appStoppedParams))

            val userStoppedParams = createJobParameters(
                jobId = OfflineDownloadScheduler.jobIdForRegion(appStoppedRegionId),
                extras = PersistableBundle().apply {
                    putLong(OfflineDownloadScheduler.EXTRA_REGION_ID, appStoppedRegionId)
                },
                stopReason = JobParameters.STOP_REASON_USER,
            )
            assertFalse(service.onStopJob(userStoppedParams))

            // 5. Connectivity constraint stop while uninitialized & not cancelled -> true (reschedule)
            val constraintRegionId = trackRegion(404L)
            val constraintParams = createJobParameters(
                jobId = OfflineDownloadScheduler.jobIdForRegion(constraintRegionId),
                extras = PersistableBundle().apply {
                    putLong(OfflineDownloadScheduler.EXTRA_REGION_ID, constraintRegionId)
                },
                stopReason = JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY,
            )
            assertTrue(service.onStopJob(constraintParams))

            // 6. When AppServicesContainer is initialized and region no longer exists -> false
            setAppServicesState(initialized = true, manager = OfflineCacheManager(context))
            assertFalse(service.onStopJob(constraintParams))
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun offlineDownloadWorkerRespectsCancellationPowerSaverAndErrorRetry() = runTest {
        val powerManager = context.getSystemService(PowerManager::class.java)
        val shadowPower = Shadows.shadowOf(powerManager)

        shadowPower.setIsPowerSaveMode(true)
        assertTrue(OfflineDownloadWorker.isPowerSaveMode(context))
        shadowPower.setIsPowerSaveMode(false)
        assertFalse(OfflineDownloadWorker.isPowerSaveMode(context))

        // 1. Cancelled region returns Result.success() and consumes cancelled flag.
        val cancelledRegionId = trackRegion(501L)
        val cancelledJobId = OfflineDownloadScheduler.jobIdForRegion(cancelledRegionId)
        OfflineDownloadScheduler.markCancelled(cancelledJobId)
        val cancelledWorker = buildWorker(cancelledRegionId)
        assertEquals(ListenableWorker.Result.success(), cancelledWorker.doWork())
        assertFalse(OfflineDownloadScheduler.isCancelled(cancelledJobId))

        // 2. Power Saver mode active returns Result.retry().
        val powerSaveRegionId = trackRegion(502L)
        shadowPower.setIsPowerSaveMode(true)
        val powerSaveWorker = buildWorker(powerSaveRegionId)
        assertEquals(ListenableWorker.Result.retry(), powerSaveWorker.doWork())
        shadowPower.setIsPowerSaveMode(false)

        // 3. Uninitialized AppServicesContainer returns Result.retry().
        val uninitWorker = buildWorker(trackRegion(503L))
        assertEquals(ListenableWorker.Result.retry(), uninitWorker.doWork())

        // 4. Initialized AppServicesContainer with failing manager.refresh() pauses & returns Result.retry().
        setAppServicesState(initialized = true, manager = OfflineCacheManager(context))
        val failingWorker = buildWorker(trackRegion(504L))
        assertEquals(ListenableWorker.Result.retry(), failingWorker.doWork())
    }

    @Test
    fun stallGuardHandlesExactBoundariesAndNonIncreasingCounts() {
        val guard = OfflineDownloadStallGuard(
            startedAtMs = 10_000L,
            startupTimeoutMs = 5_000L,
            noProgressTimeoutMs = 12_000L,
        )
        assertFalse(guard.isStalled(nowMs = 14_999L, isActive = false, completedResources = 0L))
        // Becoming active switches reference to noProgressTimeoutMs.
        assertFalse(guard.isStalled(nowMs = 16_000L, isActive = true, completedResources = 0L))
        // Progress resets lastProgressAtMs to 18_000.
        assertFalse(guard.isStalled(nowMs = 18_000L, isActive = true, completedResources = 5L))
        // Non-increasing count does not reset timer.
        assertFalse(guard.isStalled(nowMs = 29_999L, isActive = true, completedResources = 5L))
        assertTrue(guard.isStalled(nowMs = 30_000L, isActive = true, completedResources = 5L))
    }

    @SuppressLint("RestrictedApi")
    @Test
    fun schedulerConstraintsWorkRequestsGenerationsAndCancelledIdEvictionBehaveDeterministically() {
        assertEquals("geosweep_offline_download_42", OfflineDownloadScheduler.uniqueWorkNameForRegion(42L))
        assertEquals(JobInfo.NETWORK_TYPE_UNMETERED, OfflineDownloadScheduler.requiredNetworkType(true))
        assertEquals(JobInfo.NETWORK_TYPE_ANY, OfflineDownloadScheduler.requiredNetworkType(false))

        val unmeteredConstraints = OfflineDownloadScheduler.buildConstraints(wifiUnmeteredOnly = true)
        assertEquals(NetworkType.UNMETERED, unmeteredConstraints.requiredNetworkType)
        assertTrue(unmeteredConstraints.requiresBatteryNotLow())

        val connectedConstraints = OfflineDownloadScheduler.buildConstraints(wifiUnmeteredOnly = false)
        assertEquals(NetworkType.CONNECTED, connectedConstraints.requiredNetworkType)
        assertTrue(connectedConstraints.requiresBatteryNotLow())

        val workRequest = OfflineDownloadScheduler.buildWorkRequest(
            regionId = 42L,
            regionName = "Chesapeake",
            estimatedBytes = -99L,
            wifiUnmeteredOnly = false,
        )
        assertEquals(NetworkType.CONNECTED, workRequest.workSpec.constraints.requiredNetworkType)
        assertTrue(workRequest.workSpec.constraints.requiresBatteryNotLow())
        assertEquals(BackoffPolicy.EXPONENTIAL, workRequest.workSpec.backoffPolicy)
        assertEquals(30_000L, workRequest.workSpec.backoffDelayDuration)
        assertEquals(42L, workRequest.workSpec.input.getLong(OfflineDownloadScheduler.EXTRA_REGION_ID, -1L))
        assertEquals("Chesapeake", workRequest.workSpec.input.getString(OfflineDownloadScheduler.EXTRA_REGION_NAME))
        assertEquals(0L, workRequest.workSpec.input.getLong(OfflineDownloadScheduler.EXTRA_ESTIMATED_BYTES, -1L))

        val genJobId = OfflineDownloadScheduler.jobIdForRegion(trackRegion(601L))
        assertFalse(OfflineDownloadScheduler.isGenerationSuperseded(genJobId, null))
        val gen1 = OfflineDownloadScheduler.recordScheduled(genJobId)
        assertFalse(OfflineDownloadScheduler.isGenerationSuperseded(genJobId, gen1))
        val gen2 = OfflineDownloadScheduler.recordScheduled(genJobId)
        assertTrue(gen2 > gen1)
        assertTrue(OfflineDownloadScheduler.isGenerationSuperseded(genJobId, gen1))
        assertFalse(OfflineDownloadScheduler.isGenerationSuperseded(genJobId, gen2))

        // Cancelled set is bounded to 256 entries and evicts oldest entry on overflow.
        val evictionIds = (900_001..900_257).toList()
        try {
            evictionIds.take(256).forEach { OfflineDownloadScheduler.markCancelled(it) }
            assertTrue(OfflineDownloadScheduler.isCancelled(900_001))
            OfflineDownloadScheduler.markCancelled(900_257)
            assertFalse(OfflineDownloadScheduler.isCancelled(900_001))
            assertTrue(OfflineDownloadScheduler.isCancelled(900_002))
            assertTrue(OfflineDownloadScheduler.isCancelled(900_257))
        } finally {
            evictionIds.forEach { OfflineDownloadScheduler.consumeCancelled(it) }
        }
    }

    @Test
    fun onStartJobPostsFallbackNotificationAndReschedulesForNonPositiveRegionIdWhenInitialized() {
        val manager = OfflineCacheManager(context)
        setAppServicesState(initialized = true, manager = manager)

        val controller = Robolectric.buildService(OfflineDownloadJobService::class.java).create()
        val service = controller.get()
        val shadowService = Shadows.shadowOf(service) as CapturingShadowJobService
        try {
            val regionId = -1L
            val jobId = OfflineDownloadScheduler.jobIdForRegion(602L)
            OfflineDownloadScheduler.recordScheduled(jobId)

            val extras = PersistableBundle().apply {
                putLong(OfflineDownloadScheduler.EXTRA_REGION_ID, regionId)
                putString(OfflineDownloadScheduler.EXTRA_REGION_NAME, "   ")
            }
            val params = createJobParameters(jobId = jobId, extras = extras, isUserInitiated = true)
            assertTrue(service.onStartJob(params))

            val notifManager = context.getSystemService(NotificationManager::class.java)
            assertNotNull(notifManager.getNotificationChannel("geosweep_offline_downloads"))
            assertEquals(jobId, shadowService.lastNotificationId)
            assertEquals(JobService.JOB_END_NOTIFICATION_POLICY_REMOVE, shadowService.lastNotificationEndPolicy)
            val notification = shadowService.lastNotification
            assertNotNull(notification)
            val notifExtras = notification!!.extras
            assertEquals("Downloading offline map", notifExtras.getString(Notification.EXTRA_TITLE))
            assertEquals("Offline region", notifExtras.getString(Notification.EXTRA_TEXT))

            awaitCondition("jobFinished should be called after refresh failure with non-positive regionId") {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                shadowService.getIsJobFinished()
            }
            assertTrue(shadowService.getIsRescheduleNeeded())
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun onStopJobReschedulesActiveRegionOnTimeoutAndPreemptAndCancelsRunningJob() {
        val manager = OfflineCacheManager(context)
        val regionId = trackRegion(603L)
        val jobId = OfflineDownloadScheduler.jobIdForRegion(regionId)
        setManagerRegions(
            manager,
            listOf(
                OfflineRegionSummary(
                    id = regionId,
                    name = "Chesapeake",
                    phase = OfflineRegionPhase.Downloading(),
                ),
            ),
        )
        setAppServicesState(initialized = true, manager = manager)

        val controller = Robolectric.buildService(OfflineDownloadJobService::class.java).create()
        val service = controller.get()
        try {
            OfflineDownloadScheduler.recordScheduled(jobId)
            val extras = PersistableBundle().apply {
                putLong(OfflineDownloadScheduler.EXTRA_REGION_ID, regionId)
                putString(OfflineDownloadScheduler.EXTRA_REGION_NAME, "Chesapeake")
            }

            // Start job and stop immediately due to timeout while region still exists -> reschedules (true).
            val startParams = createJobParameters(jobId = jobId, extras = extras, isUserInitiated = false)
            assertTrue(service.onStartJob(startParams))
            val timeoutStop = createJobParameters(
                jobId = jobId,
                extras = extras,
                stopReason = JobParameters.STOP_REASON_TIMEOUT,
            )
            assertTrue(service.onStopJob(timeoutStop))

            // Preempt stop reason also reschedules while region exists and is not cancelled.
            val preemptStop = createJobParameters(
                jobId = jobId,
                extras = extras,
                stopReason = JobParameters.STOP_REASON_PREEMPT,
            )
            assertTrue(service.onStopJob(preemptStop))

            // App cancellation stop reason does not reschedule even when region still exists.
            val appCancelStop = createJobParameters(
                jobId = jobId,
                extras = extras,
                stopReason = JobParameters.STOP_REASON_CANCELLED_BY_APP,
            )
            assertFalse(service.onStopJob(appCancelStop))
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun workerRetriesNonPositiveRegionIdWhenInitializedAndStallGuardCoversStartupTimeout() = runTest {
        setAppServicesState(initialized = true, manager = OfflineCacheManager(context))
        val nonPositiveWorker = buildWorker(-1L)
        assertEquals(ListenableWorker.Result.retry(), nonPositiveWorker.doWork())

        val startupGuard = OfflineDownloadStallGuard(
            startedAtMs = 1_000L,
            startupTimeoutMs = 5_000L,
            noProgressTimeoutMs = 20_000L,
        )
        assertFalse(startupGuard.isStalled(nowMs = 5_999L, isActive = false, completedResources = 0L))
        assertTrue(startupGuard.isStalled(nowMs = 6_000L, isActive = false, completedResources = 0L))

        val multiStepGuard = OfflineDownloadStallGuard(
            startedAtMs = 1_000L,
            startupTimeoutMs = 5_000L,
            noProgressTimeoutMs = 20_000L,
        )
        assertFalse(multiStepGuard.isStalled(nowMs = 2_000L, isActive = true, completedResources = 1L))
        assertFalse(multiStepGuard.isStalled(nowMs = 15_000L, isActive = true, completedResources = 2L))
        assertFalse(multiStepGuard.isStalled(nowMs = 34_999L, isActive = true, completedResources = 2L))
        assertTrue(multiStepGuard.isStalled(nowMs = 35_000L, isActive = true, completedResources = 2L))
    }

    @SuppressLint("RestrictedApi")
    @OptIn(ExperimentalConfigurationApi::class)
    @Test
    fun schedulerWorkManagerSyncSuccessAndMissingJobSchedulerFallback() {
        val directExecutor = Executor { runnable -> runnable.run() }
        val config = Configuration.Builder()
            .setExecutor(directExecutor)
            .setTaskExecutor(directExecutor)
            .setGreedySchedulerEnabled(false)
            .build()
        val taskExecutor = WorkManagerTaskExecutor(directExecutor)
        val testWorkManager = (Class.forName("androidx.work.impl.WorkManagerImplExtKt")
            .getMethod(
                "createTestWorkManager",
                Context::class.java,
                Configuration::class.java,
                TaskExecutor::class.java,
            )
            .invoke(null, context, config, taskExecutor) as WorkManagerImpl)
            .also { WorkManagerImpl.setDelegate(it) }

        val noJobSchedulerContext = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getSystemService(name: String): Any? =
                if (name == Context.JOB_SCHEDULER_SERVICE) null else super.getSystemService(name)
        }

        try {
            val regionId = trackRegion(701L)
            val jobId = OfflineDownloadScheduler.jobIdForRegion(regionId)
            assertTrue(
                OfflineDownloadScheduler.scheduleBatteryFriendlySync(
                    context = context,
                    regionId = regionId,
                    regionName = "Chesapeake",
                    estimatedBytes = 4096L,
                    wifiUnmeteredOnly = false,
                ),
            )
            val enqueued = WorkManager.getInstance(context)
                .getWorkInfosForUniqueWork(OfflineDownloadScheduler.uniqueWorkNameForRegion(regionId))
                .get()
            assertEquals(1, enqueued.size)
            assertEquals(WorkInfo.State.ENQUEUED, enqueued.first().state)

            // cancelDownload succeeds cleanly even if JobScheduler is unavailable and cancels WorkManager work.
            OfflineDownloadScheduler.cancelDownload(noJobSchedulerContext, regionId)
            assertTrue(OfflineDownloadScheduler.isCancelled(jobId))
            val cancelled = WorkManager.getInstance(context)
                .getWorkInfosForUniqueWork(OfflineDownloadScheduler.uniqueWorkNameForRegion(regionId))
                .get()
            assertEquals(WorkInfo.State.CANCELLED, cancelled.first().state)

            // scheduleDownload returns false cleanly when JobScheduler system service is null.
            val missingSchedulerRegion = trackRegion(702L)
            assertFalse(
                OfflineDownloadScheduler.scheduleDownload(
                    context = noJobSchedulerContext,
                    regionId = missingSchedulerRegion,
                    regionName = "NoScheduler",
                    estimatedBytes = 2048L,
                    wifiUnmeteredOnly = true,
                ),
            )

            // Re-marking an already-cancelled ID at capacity (256) does not evict existing entries.
            val capIds = (910_001..910_256).toList()
            try {
                capIds.forEach { OfflineDownloadScheduler.markCancelled(it) }
                OfflineDownloadScheduler.markCancelled(910_001)
                assertTrue(OfflineDownloadScheduler.isCancelled(910_001))
                assertTrue(OfflineDownloadScheduler.isCancelled(910_002))
                assertTrue(OfflineDownloadScheduler.isCancelled(910_256))
            } finally {
                capIds.forEach { OfflineDownloadScheduler.consumeCancelled(it) }
            }
        } finally {
            runCatching {
                Class.forName("androidx.work.impl.WorkManagerImplExtKt")
                    .getMethod("close", WorkManagerImpl::class.java)
                    .invoke(null, testWorkManager)
            }
            WorkManagerImpl.setDelegate(null)
        }
    }

    @Test
    fun onStartJobResumesRegionUpdatesProgressNotificationAndStopsOnCompletionOrStall() {
        // 1. Happy path: inactive region is resumed, progress notification updates, then completes cleanly.
        val completeRegionId = trackRegion(711L)
        val completeJobId = OfflineDownloadScheduler.jobIdForRegion(completeRegionId)
        OfflineDownloadScheduler.recordScheduled(completeJobId)

        var completeStatusCalls = 0
        val completeSetup = setupFakeCacheManager(
            regionId = completeRegionId,
            regionName = "Chesapeake",
            statusProvider = { state ->
                completeStatusCalls += 1
                when (completeStatusCalls) {
                    1 -> newOfflineRegionStatus(
                        downloadState = OfflineRegion.STATE_INACTIVE,
                        completedResourceCount = 0L,
                        requiredResourceCount = 10L,
                    )
                    2 -> newOfflineRegionStatus(
                        downloadState = state.downloadState,
                        completedResourceCount = 0L,
                        requiredResourceCount = 10L,
                    )
                    3 -> newOfflineRegionStatus(
                        downloadState = OfflineRegion.STATE_ACTIVE,
                        completedResourceCount = 4L,
                        requiredResourceCount = 10L,
                    )
                    else -> newOfflineRegionStatus(
                        downloadState = OfflineRegion.STATE_INACTIVE,
                        completedResourceCount = 10L,
                        requiredResourceCount = 10L,
                    )
                }
            },
        )
        setAppServicesState(initialized = true, manager = completeSetup.manager)

        val completeController = Robolectric.buildService(OfflineDownloadJobService::class.java).create()
        val completeService = completeController.get()
        val completeShadow = Shadows.shadowOf(completeService) as CapturingShadowJobService
        try {
            val extras = PersistableBundle().apply {
                putLong(OfflineDownloadScheduler.EXTRA_REGION_ID, completeRegionId)
                putString(OfflineDownloadScheduler.EXTRA_REGION_NAME, "Chesapeake")
            }
            val params = createJobParameters(jobId = completeJobId, extras = extras, isUserInitiated = true)
            assertTrue(completeService.onStartJob(params))

            awaitCondition("jobFinished should be called after download completes", timeoutMs = 5_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                completeShadow.getIsJobFinished()
            }
            assertFalse(completeShadow.getIsRescheduleNeeded())
            assertTrue(completeSetup.regionState.downloadStateHistory.contains(OfflineRegion.STATE_ACTIVE))
            assertEquals(
                "Chesapeake · 4 / 10 resources",
                completeShadow.lastNotification?.extras?.getString(Notification.EXTRA_TEXT),
            )
        } finally {
            completeController.destroy()
        }

        // 2. Stall path: active region making no progress past 5 min triggers failDownloadFromJob and stops.
        val stalledRegionId = trackRegion(712L)
        val stalledJobId = OfflineDownloadScheduler.jobIdForRegion(stalledRegionId)
        OfflineDownloadScheduler.recordScheduled(stalledJobId)

        var stalledStatusCalls = 0
        val stalledSetup = setupFakeCacheManager(
            regionId = stalledRegionId,
            regionName = "Outer Banks",
            initialDownloadState = OfflineRegion.STATE_ACTIVE,
            statusProvider = { state ->
                stalledStatusCalls += 1
                if (stalledStatusCalls == 2) {
                    ShadowSystemClock.advanceBy(360_000L, TimeUnit.MILLISECONDS)
                }
                newOfflineRegionStatus(
                    downloadState = state.downloadState,
                    completedResourceCount = 0L,
                    requiredResourceCount = 10L,
                )
            },
        )
        setAppServicesState(initialized = true, manager = stalledSetup.manager)

        val stalledController = Robolectric.buildService(OfflineDownloadJobService::class.java).create()
        val stalledService = stalledController.get()
        val stalledShadow = Shadows.shadowOf(stalledService)
        try {
            val extras = PersistableBundle().apply {
                putLong(OfflineDownloadScheduler.EXTRA_REGION_ID, stalledRegionId)
                putString(OfflineDownloadScheduler.EXTRA_REGION_NAME, "Outer Banks")
            }
            val params = createJobParameters(jobId = stalledJobId, extras = extras, isUserInitiated = false)
            assertTrue(stalledService.onStartJob(params))

            awaitCondition("jobFinished should be called after stall timeout") {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                stalledShadow.getIsJobFinished()
            }
            assertFalse(stalledShadow.getIsRescheduleNeeded())
            assertEquals(OfflineRegion.STATE_INACTIVE, stalledSetup.regionState.downloadState)
            assertEquals(
                "Offline transfer stalled and was paused. Resume it when ready.",
                stalledSetup.manager.regions.value.first { it.id == stalledRegionId }.error,
            )
        } finally {
            stalledController.destroy()
        }

        // 3. Cancellation detected inside coroutine right before manager.resume skips activation cleanly.
        val raceRegionId = trackRegion(713L)
        val raceJobId = OfflineDownloadScheduler.jobIdForRegion(raceRegionId)
        OfflineDownloadScheduler.recordScheduled(raceJobId)
        val raceSetup = setupFakeCacheManager(
            regionId = raceRegionId,
            regionName = "Race Region",
            statusProvider = {
                newOfflineRegionStatus(
                    downloadState = OfflineRegion.STATE_INACTIVE,
                    completedResourceCount = 0L,
                    requiredResourceCount = 10L,
                )
            },
            beforeList = { OfflineDownloadScheduler.markCancelled(raceJobId) },
        )
        setAppServicesState(initialized = true, manager = raceSetup.manager)

        val raceController = Robolectric.buildService(OfflineDownloadJobService::class.java).create()
        val raceService = raceController.get()
        val raceShadow = Shadows.shadowOf(raceService)
        try {
            val extras = PersistableBundle().apply {
                putLong(OfflineDownloadScheduler.EXTRA_REGION_ID, raceRegionId)
                putString(OfflineDownloadScheduler.EXTRA_REGION_NAME, "Race Region")
            }
            assertTrue(raceService.onStartJob(createJobParameters(jobId = raceJobId, extras = extras)))
            awaitCondition("jobFinished should be called when cancelled before resume") {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                raceShadow.getIsJobFinished()
            }
            assertFalse(raceShadow.getIsRescheduleNeeded())
            assertTrue(raceSetup.regionState.downloadStateHistory.isEmpty())
        } finally {
            raceController.destroy()
        }
    }

    @SuppressLint("RestrictedApi")
    @Test
    fun offlineDownloadWorkerCompletesActiveDownloadHandlesStopCancellationAndStallRetry() = runTest {
        val powerManager = context.getSystemService(PowerManager::class.java)
        val shadowPower = Shadows.shadowOf(powerManager)

        // 1. Missing target region returns Result.success() cleanly.
        val missingRegionId = trackRegion(811L)
        val presentRegionId = trackRegion(810L)
        val missingSetup = setupFakeCacheManager(
            regionId = presentRegionId,
            regionName = "Other",
            statusProvider = {
                newOfflineRegionStatus(OfflineRegion.STATE_INACTIVE, 10L, 10L)
            },
        )
        setAppServicesState(initialized = true, manager = missingSetup.manager)
        assertEquals(ListenableWorker.Result.success(), buildWorker(missingRegionId).doWork())

        // 2. Idle region is resumed and completes on first loop status check -> Result.success().
        val completeRegionId = trackRegion(812L)
        val completeSetup = setupFakeCacheManager(
            regionId = completeRegionId,
            regionName = "Complete",
            statusProvider = { state ->
                if (state.downloadState == OfflineRegion.STATE_ACTIVE) {
                    newOfflineRegionStatus(OfflineRegion.STATE_INACTIVE, 10L, 10L)
                } else {
                    newOfflineRegionStatus(OfflineRegion.STATE_INACTIVE, 0L, 10L)
                }
            },
        )
        setAppServicesState(initialized = true, manager = completeSetup.manager)
        assertEquals(ListenableWorker.Result.success(), buildWorker(completeRegionId).doWork())
        assertTrue(completeSetup.regionState.downloadStateHistory.contains(OfflineRegion.STATE_ACTIVE))

        // 3. Worker stopped mid-loop pauses region and returns Result.retry().
        val stoppedRegionId = trackRegion(813L)
        val stoppedSetup = setupFakeCacheManager(
            regionId = stoppedRegionId,
            regionName = "Stopped",
            initialDownloadState = OfflineRegion.STATE_ACTIVE,
            statusProvider = {
                newOfflineRegionStatus(OfflineRegion.STATE_ACTIVE, 2L, 10L)
            },
        )
        setAppServicesState(initialized = true, manager = stoppedSetup.manager)
        val stoppedWorker = buildWorker(stoppedRegionId).apply { stop(WorkInfo.STOP_REASON_TIMEOUT) }
        assertEquals(ListenableWorker.Result.retry(), stoppedWorker.doWork())
        assertEquals(OfflineRegion.STATE_INACTIVE, stoppedSetup.regionState.downloadState)

        // 4. Power Saver enabled after initial check pauses inside loop and returns Result.retry().
        val powerRegionId = trackRegion(814L)
        val powerSetup = setupFakeCacheManager(
            regionId = powerRegionId,
            regionName = "PowerSave",
            initialDownloadState = OfflineRegion.STATE_ACTIVE,
            statusProvider = {
                newOfflineRegionStatus(OfflineRegion.STATE_ACTIVE, 2L, 10L)
            },
            beforeList = { shadowPower.setIsPowerSaveMode(true) },
        )
        setAppServicesState(initialized = true, manager = powerSetup.manager)
        assertEquals(ListenableWorker.Result.retry(), buildWorker(powerRegionId).doWork())
        assertEquals(OfflineRegion.STATE_INACTIVE, powerSetup.regionState.downloadState)
        shadowPower.setIsPowerSaveMode(false)

        // 5. Cancelled mid-resume pauses region, consumes cancelled flag, and returns Result.success().
        val cancelledMidRegionId = trackRegion(815L)
        val cancelledMidJobId = OfflineDownloadScheduler.jobIdForRegion(cancelledMidRegionId)
        val cancelledMidSetup = setupFakeCacheManager(
            regionId = cancelledMidRegionId,
            regionName = "CancelledMid",
            statusProvider = {
                newOfflineRegionStatus(OfflineRegion.STATE_INACTIVE, 0L, 10L)
            },
            onSetDownloadState = { newState ->
                if (newState == OfflineRegion.STATE_ACTIVE) {
                    OfflineDownloadScheduler.markCancelled(cancelledMidJobId)
                }
            },
        )
        setAppServicesState(initialized = true, manager = cancelledMidSetup.manager)
        assertEquals(ListenableWorker.Result.success(), buildWorker(cancelledMidRegionId).doWork())
        assertFalse(OfflineDownloadScheduler.isCancelled(cancelledMidJobId))
        assertEquals(OfflineRegion.STATE_INACTIVE, cancelledMidSetup.regionState.downloadState)

        // 6. Stall inside worker loop fails transfer from job and returns Result.retry().
        val stalledWorkerRegionId = trackRegion(816L)
        var workerStallCalls = 0
        val stalledWorkerSetup = setupFakeCacheManager(
            regionId = stalledWorkerRegionId,
            regionName = "WorkerStalled",
            initialDownloadState = OfflineRegion.STATE_ACTIVE,
            statusProvider = { state ->
                workerStallCalls += 1
                if (workerStallCalls == 2) {
                    ShadowSystemClock.advanceBy(360_000L, TimeUnit.MILLISECONDS)
                }
                newOfflineRegionStatus(state.downloadState, 0L, 10L)
            },
        )
        setAppServicesState(initialized = true, manager = stalledWorkerSetup.manager)
        assertEquals(ListenableWorker.Result.retry(), buildWorker(stalledWorkerRegionId).doWork())
        assertEquals(OfflineRegion.STATE_INACTIVE, stalledWorkerSetup.regionState.downloadState)
        assertEquals(
            "Offline transfer stalled and was paused. Resume it when ready.",
            stalledWorkerSetup.manager.regions.value.first { it.id == stalledWorkerRegionId }.error,
        )
    }

    private data class FakeCacheSetup(
        val manager: OfflineCacheManager,
        val regionState: FakeRegionState,
    )

    private fun setupFakeCacheManager(
        regionId: Long,
        regionName: String,
        initialDownloadState: Int = OfflineRegion.STATE_INACTIVE,
        beforeList: (() -> Unit)? = null,
        onSetDownloadState: ((Int) -> Unit)? = null,
        statusProvider: (FakeRegionState) -> OfflineRegionStatus,
    ): FakeCacheSetup {
        val styleFile = File(OfflineCacheManager.offlineStylesDir(context), "11111111-1111-1111-1111-111111111111.json")
        val styleUrl = "http://127.0.0.1:${OfflineStyleFileServer.PORT}/offline_styles/11111111-1111-1111-1111-111111111111.json"
        val definition = OfflineTilePyramidRegionDefinition(
            styleUrl,
            LatLngBounds.Builder()
                .include(LatLng(39.2, -76.1))
                .include(LatLng(38.5, -75.2))
                .build(),
            4.0,
            6.0,
            1.0f,
            false,
        )
        val metadata = OfflineRegionMetadata.encode(
            name = regionName,
            styleFile = styleFile.path,
            styleUrl = styleUrl,
            estimatedTiles = 10L,
            estimatedBytes = 10_240L,
            wifiOnly = false,
        )
        val region = Shadow.newInstanceOf(OfflineRegion::class.java)
        val state = FakeRegionState(
            id = regionId,
            definition = definition,
            metadata = metadata,
            downloadState = initialDownloadState,
            onSetDownloadState = onSetDownloadState,
            statusProvider = statusProvider,
        )
        FakeShadowOfflineRegion.states[region] = state

        val fakeOfflineManager = Shadow.newInstanceOf(OfflineManager::class.java)
        FakeShadowOfflineManager.handlers[fakeOfflineManager] = { callback ->
            beforeList?.invoke()
            callback.onList(arrayOf(region))
        }

        val manager = OfflineCacheManager(context = context, diskSpaceChecker = { true })
        setField(manager, "offlineManager", fakeOfflineManager)
        return FakeCacheSetup(manager = manager, regionState = state)
    }

    private fun newOfflineRegionStatus(
        downloadState: Int,
        completedResourceCount: Long,
        requiredResourceCount: Long,
    ): OfflineRegionStatus {
        val ctor = OfflineRegionStatus::class.java.getDeclaredConstructor(
            Int::class.javaPrimitiveType,
            Long::class.javaPrimitiveType,
            Long::class.javaPrimitiveType,
            Long::class.javaPrimitiveType,
            Long::class.javaPrimitiveType,
            Long::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType,
        )
        ctor.isAccessible = true
        return ctor.newInstance(
            downloadState,
            completedResourceCount,
            completedResourceCount * 1024L,
            completedResourceCount,
            completedResourceCount * 1024L,
            requiredResourceCount,
            true,
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun setManagerRegions(manager: OfflineCacheManager, regions: List<OfflineRegionSummary>) {
        val field = OfflineCacheManager::class.java.getDeclaredField("_regions")
        field.isAccessible = true
        val flow = field.get(manager) as MutableStateFlow<List<OfflineRegionSummary>>
        flow.value = regions
    }

    private fun trackRegion(regionId: Long): Long {
        trackedRegionIds += regionId
        return regionId
    }

    private fun createJobParameters(
        jobId: Int,
        extras: PersistableBundle,
        isUserInitiated: Boolean = false,
        stopReason: Int = JobParameters.STOP_REASON_UNDEFINED,
    ): JobParameters {
        val ctor = JobParameters::class.java.getDeclaredConstructor()
        ctor.isAccessible = true
        val params = ctor.newInstance()
        setField(params, "jobId", jobId)
        setField(params, "extras", extras)
        setField(params, "mIsUserInitiated", isUserInitiated)
        setField(params, "mStopReason", stopReason)
        return params
    }

    @Suppress("UNCHECKED_CAST")
    private fun putServiceJobGeneration(
        service: OfflineDownloadJobService,
        jobId: Int,
        generation: Long,
    ) {
        val field = OfflineDownloadJobService::class.java.getDeclaredField("jobGenerations")
        field.isAccessible = true
        val map = field.get(service) as ConcurrentHashMap<Int, Long>
        map[jobId] = generation
    }

    @SuppressLint("RestrictedApi")
    private fun buildWorker(regionId: Long): OfflineDownloadWorker {
        val directExecutor = Executor { runnable -> runnable.run() }
        val params = WorkerParameters(
            UUID.randomUUID(),
            workDataOf(
                OfflineDownloadScheduler.EXTRA_REGION_ID to regionId,
                OfflineDownloadScheduler.EXTRA_REGION_NAME to "Region $regionId",
                OfflineDownloadScheduler.EXTRA_ESTIMATED_BYTES to 1024L,
            ),
            emptyList(),
            WorkerParameters.RuntimeExtras(),
            0,
            0,
            directExecutor,
            Dispatchers.Unconfined,
            WorkManagerTaskExecutor(directExecutor),
            DefaultWorkerFactory,
            ProgressUpdater { _, _, _ -> error("ProgressUpdater unused in test") },
            ForegroundUpdater { _, _, _ -> error("ForegroundUpdater unused in test") },
        )
        return OfflineDownloadWorker(context, params)
    }

    private fun setAppServicesState(initialized: Boolean, manager: OfflineCacheManager?) {
        val initField = AppServicesContainer::class.java.getDeclaredField("initialized")
        initField.isAccessible = true
        initField.setBoolean(AppServicesContainer, initialized)

        val mgrField = AppServicesContainer::class.java.getDeclaredField("offlineCacheManager")
        mgrField.isAccessible = true
        mgrField.set(AppServicesContainer, manager)
    }

    private fun setField(target: Any, name: String, value: Any?) {
        val field = target.javaClass.getDeclaredField(name)
        field.isAccessible = true
        field.set(target, value)
    }

    private fun awaitCondition(message: String, timeoutMs: Long = 3_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(15L)
        }
        assertTrue(message, condition())
    }
}
