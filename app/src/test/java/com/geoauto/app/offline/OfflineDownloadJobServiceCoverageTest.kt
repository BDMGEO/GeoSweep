package com.geoauto.app.offline

import android.annotation.SuppressLint
import android.app.Application
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.content.Context
import android.os.Build
import android.os.Looper
import android.os.PersistableBundle
import android.os.PowerManager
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import org.robolectric.shadows.ShadowJobScheduler
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.util.Collections
import java.util.IdentityHashMap
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [35],
    application = Application::class,
    shadows = [
        OfflineDownloadJobServiceCoverageTest.ThrowingShadowJobScheduler::class,
        OfflineDownloadJobServiceCoverageTest.CoverageShadowOfflineManager::class,
        OfflineDownloadJobServiceCoverageTest.CoverageShadowOfflineRegion::class,
    ],
)
class OfflineDownloadJobServiceCoverageTest {

    @Implements(className = "android.app.JobSchedulerImpl", isInAndroidSdk = false)
    class ThrowingShadowJobScheduler : ShadowJobScheduler.ShadowJobSchedulerImpl() {
        @Implementation
        override fun schedule(job: JobInfo): Int {
            if (throwOnJobId == job.id) {
                throw IllegalStateException("Simulated JobScheduler failure")
            }
            return super.schedule(job)
        }

        companion object {
            var throwOnJobId: Int? = null
        }
    }

    @Implements(OfflineManager::class, isInAndroidSdk = false)
    class CoverageShadowOfflineManager {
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
        var statusProvider: (FakeRegionState) -> OfflineRegionStatus,
    )

    @Implements(OfflineRegion::class, isInAndroidSdk = false)
    class CoverageShadowOfflineRegion {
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
        ThrowingShadowJobScheduler.throwOnJobId = null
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
        ThrowingShadowJobScheduler.throwOnJobId = null
        CoverageShadowOfflineManager.handlers.clear()
        CoverageShadowOfflineRegion.states.clear()
        OfflineStyleFileServer.stop()
        val powerManager = context.getSystemService(PowerManager::class.java)
        Shadows.shadowOf(powerManager).setIsPowerSaveMode(false)
        setAppServicesState(initialized = false, manager = null)
    }

    @SuppressLint("RestrictedApi")
    @OptIn(ExperimentalConfigurationApi::class)
    @Test
    fun schedulerDefaultArgumentsAndScheduleExceptionPathAreCovered() {
        val defaultConstraints = OfflineDownloadScheduler.buildConstraints()
        assertEquals(NetworkType.UNMETERED, defaultConstraints.requiredNetworkType)
        assertTrue(defaultConstraints.requiresBatteryNotLow())

        val defaultWorkRequest = OfflineDownloadScheduler.buildWorkRequest(
            regionId = 901L,
            regionName = "Default Work",
            estimatedBytes = 2048L,
        )
        assertEquals(NetworkType.UNMETERED, defaultWorkRequest.workSpec.constraints.requiredNetworkType)
        assertEquals(901L, defaultWorkRequest.workSpec.input.getLong(OfflineDownloadScheduler.EXTRA_REGION_ID, -1L))

        val defaultJobInfo = OfflineDownloadScheduler.buildJobInfo(
            context = context,
            regionId = 902L,
            regionName = "Default JobInfo",
            estimatedBytes = 4096L,
        )
        assertEquals(JobInfo.NETWORK_TYPE_ANY, defaultJobInfo.networkType)
        assertTrue(defaultJobInfo.isUserInitiated)

        val defaultScheduledRegion = trackRegion(903L)
        assertTrue(
            OfflineDownloadScheduler.scheduleDownload(
                context = context,
                regionId = defaultScheduledRegion,
                regionName = "Default Schedule",
                estimatedBytes = 8192L,
            ),
        )
        val scheduler = context.getSystemService(JobScheduler::class.java)
        val pendingJob = scheduler.getPendingJob(OfflineDownloadScheduler.jobIdForRegion(defaultScheduledRegion))
        assertNotNull(pendingJob)
        assertEquals(JobInfo.NETWORK_TYPE_ANY, pendingJob!!.networkType)

        val throwingRegionId = trackRegion(904L)
        ThrowingShadowJobScheduler.throwOnJobId = OfflineDownloadScheduler.jobIdForRegion(throwingRegionId)
        try {
            assertFalse(
                OfflineDownloadScheduler.scheduleDownload(
                    context = context,
                    regionId = throwingRegionId,
                    regionName = "Throwing Schedule",
                    estimatedBytes = 4096L,
                ),
            )
        } finally {
            ThrowingShadowJobScheduler.throwOnJobId = null
        }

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
        try {
            val syncRegionId = trackRegion(905L)
            assertTrue(
                OfflineDownloadScheduler.scheduleBatteryFriendlySync(
                    context = context,
                    regionId = syncRegionId,
                    regionName = "Default Sync",
                    estimatedBytes = 16_384L,
                ),
            )
            val infos = WorkManager.getInstance(context)
                .getWorkInfosForUniqueWork(OfflineDownloadScheduler.uniqueWorkNameForRegion(syncRegionId))
                .get()
            assertEquals(1, infos.size)
            assertEquals(WorkInfo.State.ENQUEUED, infos.first().state)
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
    fun onStartJobCancellationRethrowsCancellationExceptionFromServiceScope() {
        val regionId = trackRegion(911L)
        val jobId = OfflineDownloadScheduler.jobIdForRegion(regionId)
        val secondRefreshReached = AtomicBoolean(false)
        var statusCalls = 0
        val setup = setupFakeCacheManager(
            regionId = regionId,
            regionName = "Cancel Loop",
            initialDownloadState = OfflineRegion.STATE_ACTIVE,
            statusProvider = {
                statusCalls += 1
                if (statusCalls >= 2) {
                    secondRefreshReached.set(true)
                }
                newOfflineRegionStatus(
                    downloadState = OfflineRegion.STATE_ACTIVE,
                    completedResourceCount = 2L,
                    requiredResourceCount = 10L,
                )
            },
        )
        setAppServicesState(initialized = true, manager = setup.manager)

        val controller = Robolectric.buildService(OfflineDownloadJobService::class.java).create()
        val service = controller.get()
        try {
            OfflineDownloadScheduler.recordScheduled(jobId)
            val extras = PersistableBundle().apply {
                putLong(OfflineDownloadScheduler.EXTRA_REGION_ID, regionId)
                putString(OfflineDownloadScheduler.EXTRA_REGION_NAME, "Cancel Loop")
            }
            val startParams = createJobParameters(jobId = jobId, extras = extras, isUserInitiated = false)
            assertTrue(service.onStartJob(startParams))

            awaitCondition("job should enter polling loop") {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                secondRefreshReached.get()
            }
            Thread.sleep(40L)

            val activeJob = getActiveJob(service, jobId)
            assertNotNull(activeJob)

            val stopParams = createJobParameters(
                jobId = jobId,
                extras = extras,
                stopReason = JobParameters.STOP_REASON_TIMEOUT,
            )
            assertTrue(service.onStopJob(stopParams))

            awaitCondition("cancelled job should finish") { activeJob!!.isCompleted }
            assertTrue(activeJob!!.isCancelled)
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun workerCancelsBeforeResumeWhenMarkedCancelledDuringInitialRefresh() = runTest {
        val regionId = trackRegion(921L)
        val jobId = OfflineDownloadScheduler.jobIdForRegion(regionId)
        val setup = setupFakeCacheManager(
            regionId = regionId,
            regionName = "Cancelled Before Resume",
            initialDownloadState = OfflineRegion.STATE_INACTIVE,
            beforeList = { OfflineDownloadScheduler.markCancelled(jobId) },
            statusProvider = {
                newOfflineRegionStatus(
                    downloadState = OfflineRegion.STATE_INACTIVE,
                    completedResourceCount = 0L,
                    requiredResourceCount = 10L,
                )
            },
        )
        setAppServicesState(initialized = true, manager = setup.manager)

        val result = buildWorker(regionId).doWork()
        assertEquals(ListenableWorker.Result.success(), result)
        assertFalse(OfflineDownloadScheduler.isCancelled(jobId))
        assertTrue(setup.regionState.downloadStateHistory.isEmpty())
    }

    @Test
    fun workerDelaysBetweenPollingIterationsAndReturnsSuccessForNonPositiveRegionId() = runTest {
        val regionId = trackRegion(922L)
        var statusCalls = 0
        val setup = setupFakeCacheManager(
            regionId = regionId,
            regionName = "Polling Worker",
            initialDownloadState = OfflineRegion.STATE_ACTIVE,
            statusProvider = {
                statusCalls += 1
                if (statusCalls <= 2) {
                    newOfflineRegionStatus(
                        downloadState = OfflineRegion.STATE_ACTIVE,
                        completedResourceCount = 4L,
                        requiredResourceCount = 10L,
                    )
                } else {
                    newOfflineRegionStatus(
                        downloadState = OfflineRegion.STATE_INACTIVE,
                        completedResourceCount = 10L,
                        requiredResourceCount = 10L,
                    )
                }
            },
        )
        setAppServicesState(initialized = true, manager = setup.manager)

        assertEquals(ListenableWorker.Result.success(), buildWorker(regionId).doWork())
        assertTrue(statusCalls >= 3)

        assertEquals(ListenableWorker.Result.success(), buildWorker(-1L).doWork())
    }

    @Test
    fun workerRethrowsCancellationExceptionAndPausesActiveRegion() = runTest {
        val regionId = trackRegion(924L)
        val setup = setupFakeCacheManager(
            regionId = regionId,
            regionName = "Worker Cancelled",
            initialDownloadState = OfflineRegion.STATE_ACTIVE,
            statusProvider = {
                newOfflineRegionStatus(
                    downloadState = OfflineRegion.STATE_ACTIVE,
                    completedResourceCount = 3L,
                    requiredResourceCount = 10L,
                )
            },
        )
        setAppServicesState(initialized = true, manager = setup.manager)

        val workerJob = launch { buildWorker(regionId).doWork() }
        runCurrent()
        assertFalse(workerJob.isCompleted)

        workerJob.cancel()
        runCurrent()
        assertTrue(workerJob.isCancelled)
        assertEquals(OfflineRegion.STATE_INACTIVE, setup.regionState.downloadState)
        assertTrue(setup.regionState.downloadStateHistory.contains(OfflineRegion.STATE_INACTIVE))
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
        statusProvider: (FakeRegionState) -> OfflineRegionStatus,
    ): FakeCacheSetup {
        val styleFile = File(
            OfflineCacheManager.offlineStylesDir(context),
            "11111111-1111-1111-1111-111111111111.json",
        )
        val styleUrl =
            "http://127.0.0.1:${OfflineStyleFileServer.PORT}/offline_styles/11111111-1111-1111-1111-111111111111.json"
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
            statusProvider = statusProvider,
        )
        CoverageShadowOfflineRegion.states[region] = state

        val fakeOfflineManager = Shadow.newInstanceOf(OfflineManager::class.java)
        CoverageShadowOfflineManager.handlers[fakeOfflineManager] = { callback ->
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
    private fun getActiveJob(service: OfflineDownloadJobService, jobId: Int): Job? {
        val field = OfflineDownloadJobService::class.java.getDeclaredField("activeJobs")
        field.isAccessible = true
        val map = field.get(service) as ConcurrentHashMap<Int, Job>
        return map[jobId]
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
