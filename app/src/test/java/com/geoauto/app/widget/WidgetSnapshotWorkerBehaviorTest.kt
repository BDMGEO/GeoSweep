package com.geoauto.app.widget

import android.app.Application
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.PowerManager
import androidx.work.Configuration
import androidx.work.Data
import androidx.work.DefaultWorkerFactory
import androidx.work.ForegroundInfo
import androidx.work.ForegroundUpdater
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.ProgressUpdater
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.impl.WorkManagerImpl
import androidx.work.impl.close
import androidx.work.impl.utils.taskexecutor.TaskExecutor
import androidx.work.impl.utils.taskexecutor.WorkManagerTaskExecutor
import androidx.work.workDataOf
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.diagnostics.SharedPreferencesBootHealthStore
import com.geoauto.app.networking.SharedOkHttpFactory
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WidgetSnapshotWorkerBehaviorTest {

    private lateinit var appContext: Context
    private var testWorkManager: WorkManagerImpl? = null

    @Before
    fun setUp() {
        appContext = RuntimeEnvironment.getApplication()
        resetAppServices(appContext)
        WidgetSingleFrameTokens.clearAllForTest()
        SharedPreferencesBootHealthStore(appContext).saveFailureTimestamps(emptyList())
        Shadows.shadowOf(appContext.getSystemService(PowerManager::class.java))
            .setIsPowerSaveMode(false)

        val directExecutor = Executor { it.run() }
        val config = Configuration.Builder()
            .setExecutor(directExecutor)
            .setTaskExecutor(directExecutor)
            .setGreedySchedulerEnabled(false)
            .build()
        val taskExecutor = WorkManagerTaskExecutor(directExecutor)
        testWorkManager = (Class.forName("androidx.work.impl.WorkManagerImplExtKt")
            .getMethod(
                "createTestWorkManager",
                Context::class.java,
                Configuration::class.java,
                TaskExecutor::class.java,
            )
            .invoke(null, appContext, config, taskExecutor) as WorkManagerImpl)
            .also { WorkManagerImpl.setDelegate(it) }
    }

    @After
    fun tearDown() {
        for (id in listOf(101, 102, 103, 104, 105, 106, 107, 108, 109, 110, 111, 112, 113, 114, 115, 999)) {
            WidgetDecodedBitmapCache.invalidate(id)
        }
        Shadows.shadowOf(appContext.getSystemService(PowerManager::class.java))
            .setIsPowerSaveMode(false)
        SharedPreferencesBootHealthStore(appContext).saveFailureTimestamps(emptyList())
        WidgetSingleFrameTokens.clearAllForTest()
        resetAppServices(appContext)
        testWorkManager?.let {
            runCatching { it.close() }
        }
        testWorkManager = null
        WorkManagerImpl.setDelegate(null)
    }

    @Test
    fun doWork_defersWithRetryInPowerSaveModeUnlessForcedOrSingleFrame() = runBlocking {
        val widgetId = 101
        bindWidget(widgetId)
        AppServicesContainer.initialize(appContext)
        setAppHttpClient(fakeClient { chain -> pngResponse(chain.request(), createPngBytes(Color.GREEN)) })
        Shadows.shadowOf(appContext.getSystemService(PowerManager::class.java))
            .setIsPowerSaveMode(true)
        assertTrue(WidgetSnapshotWorker.isPowerSaveMode(appContext))

        // Normal periodic/background work defers under Power Saver.
        val deferredResult = buildWorker(
            workDataOf(WidgetSnapshotWorker.KEY_APP_WIDGET_ID to widgetId)
        ).doWork()
        assertEquals(ListenableWorker.Result.retry(), deferredResult)
        assertFalse(WidgetViewportStore.frameFile(appContext, widgetId, createDir = false).exists())

        // Forced refresh bypasses Power Saver.
        val forcedResult = buildWorker(
            workDataOf(
                WidgetSnapshotWorker.KEY_APP_WIDGET_ID to widgetId,
                WidgetSnapshotWorker.KEY_FORCE_REFRESH to true,
            )
        ).doWork()
        assertEquals(ListenableWorker.Result.success(), forcedResult)
        assertTrue(WidgetViewportStore.frameFile(appContext, widgetId, createDir = false).isFile)

        // Single-frame user tap bypasses Power Saver and restores PAUSED state.
        WidgetSnapshotWorker.registerSingleFrameFetchToken(widgetId, "ps-token")
        WidgetViewportStore.setFetchingSingleFrame(appContext, widgetId, true)
        val singleFrameResult = buildWorker(
            workDataOf(
                WidgetSnapshotWorker.KEY_APP_WIDGET_ID to widgetId,
                WidgetSnapshotWorker.KEY_KEEP_PAUSED_AFTER_LOAD to true,
                WidgetSnapshotWorker.KEY_FETCH_TOKEN to "ps-token",
            )
        ).doWork()
        assertEquals(ListenableWorker.Result.success(), singleFrameResult)
        val vp = WidgetViewportStore.get(appContext, widgetId)
        assertFalse(vp.isFetchingSingleFrame)
        assertEquals(WidgetFeedMode.PAUSED, vp.feedMode)
    }

    @Test
    fun doWork_inSafeModeSkipsInitAndFinalizesMatchingSingleFrameToken() = runBlocking {
        val widgetId = 102
        bindWidget(widgetId)
        val now = System.currentTimeMillis()
        SharedPreferencesBootHealthStore(appContext)
            .saveFailureTimestamps(listOf(now - 2_000L, now - 1_000L, now))

        // Normal run returns success without initializing AppServicesContainer.
        val normalResult = buildWorker(
            workDataOf(WidgetSnapshotWorker.KEY_APP_WIDGET_ID to widgetId)
        ).doWork()
        assertEquals(ListenableWorker.Result.success(), normalResult)
        assertFalse(AppServicesContainer.isInitialized)

        // Single-frame tap during safe mode clears loading pill and returns to PAUSED.
        WidgetSnapshotWorker.registerSingleFrameFetchToken(widgetId, "safe-tok")
        WidgetViewportStore.setFetchingSingleFrame(appContext, widgetId, true)
        WidgetViewportStore.setFeedMode(appContext, widgetId, WidgetFeedMode.OFFLINE)

        val singleResult = buildWorker(
            workDataOf(
                WidgetSnapshotWorker.KEY_APP_WIDGET_ID to widgetId,
                WidgetSnapshotWorker.KEY_KEEP_PAUSED_AFTER_LOAD to true,
                WidgetSnapshotWorker.KEY_FETCH_TOKEN to "safe-tok",
            )
        ).doWork()
        assertEquals(ListenableWorker.Result.success(), singleResult)
        assertFalse(AppServicesContainer.isInitialized)
        assertFalse(WidgetSnapshotWorker.hasActiveSingleFrameToken(widgetId))
        val vp = WidgetViewportStore.get(appContext, widgetId)
        assertFalse(vp.isFetchingSingleFrame)
        assertEquals(WidgetFeedMode.PAUSED, vp.feedMode)
    }

    @Test
    fun doWork_succeedsOnValidTilesAndRetriesOfflineFallbackUntilMaxAttempts() = runBlocking {
        val widgetId = 103
        bindWidget(widgetId)
        WidgetViewportStore.updateDimensions(appContext, 240, 180, widgetId)
        AppServicesContainer.initialize(appContext)

        // Success path.
        setAppHttpClient(fakeClient { chain -> pngResponse(chain.request(), createPngBytes(Color.BLUE)) })
        val okResult = buildWorker(
            workDataOf(WidgetSnapshotWorker.KEY_APP_WIDGET_ID to widgetId)
        ).doWork()
        assertEquals(ListenableWorker.Result.success(), okResult)
        assertTrue(WidgetViewportStore.frameFile(appContext, widgetId, createDir = false).isFile)

        // Failure path: retries on attempts 0..2, stops retrying at attempt 3.
        setAppHttpClient(fakeClient { chain -> errorResponse(chain.request(), 500) })
        assertEquals(
            ListenableWorker.Result.retry(),
            buildWorker(workDataOf(WidgetSnapshotWorker.KEY_APP_WIDGET_ID to widgetId), runAttemptCount = 0).doWork(),
        )
        assertEquals(
            ListenableWorker.Result.retry(),
            buildWorker(workDataOf(WidgetSnapshotWorker.KEY_APP_WIDGET_ID to widgetId), runAttemptCount = 2).doWork(),
        )
        assertEquals(
            ListenableWorker.Result.success(),
            buildWorker(workDataOf(WidgetSnapshotWorker.KEY_APP_WIDGET_ID to widgetId), runAttemptCount = 3).doWork(),
        )
    }

    @Test
    fun doWork_skipsPausedWidgetNormallyButRendersAndFinalizesOnSingleFrameFetch() = runBlocking {
        val widgetId = 104
        bindWidget(widgetId)
        WidgetViewportStore.updateDimensions(appContext, 240, 180, widgetId)
        WidgetViewportStore.setFeedMode(appContext, widgetId, WidgetFeedMode.PAUSED)
        AppServicesContainer.initialize(appContext)

        val requests = AtomicInteger(0)
        setAppHttpClient(fakeClient { chain ->
            requests.incrementAndGet()
            errorResponse(chain.request(), 504)
        })

        // Regular work skips PAUSED widgets with zero network requests.
        val skipped = buildWorker(
            workDataOf(WidgetSnapshotWorker.KEY_APP_WIDGET_ID to widgetId)
        ).doWork()
        assertEquals(ListenableWorker.Result.success(), skipped)
        assertEquals(0, requests.get())

        // Single-frame work runs even when PAUSED, does not retry on offline fallback, and restores PAUSED.
        WidgetSnapshotWorker.registerSingleFrameFetchToken(widgetId, "single-104")
        WidgetViewportStore.setFetchingSingleFrame(appContext, widgetId, true)
        val singleResult = buildWorker(
            workDataOf(
                WidgetSnapshotWorker.KEY_APP_WIDGET_ID to widgetId,
                WidgetSnapshotWorker.KEY_FORCE_REFRESH to true,
                WidgetSnapshotWorker.KEY_KEEP_PAUSED_AFTER_LOAD to true,
                WidgetSnapshotWorker.KEY_FETCH_TOKEN to "single-104",
            ),
            runAttemptCount = 0,
        ).doWork()
        assertEquals(ListenableWorker.Result.success(), singleResult)
        assertTrue(requests.get() > 0)
        assertFalse(WidgetSnapshotWorker.hasActiveSingleFrameToken(widgetId))
        val vp = WidgetViewportStore.get(appContext, widgetId)
        assertFalse(vp.isFetchingSingleFrame)
        assertEquals(WidgetFeedMode.PAUSED, vp.feedMode)
    }

    @Test
    fun doWork_handlesMissingWidgetIdAndFinalizesTokenInFinally() = runBlocking {
        val uninstalledId = 999
        AppServicesContainer.initialize(appContext)
        WidgetSnapshotWorker.registerSingleFrameFetchToken(uninstalledId, "missing-tok")
        WidgetViewportStore.setFetchingSingleFrame(appContext, uninstalledId, true)

        val result = buildWorker(
            workDataOf(
                WidgetSnapshotWorker.KEY_APP_WIDGET_ID to uninstalledId,
                WidgetSnapshotWorker.KEY_KEEP_PAUSED_AFTER_LOAD to true,
                WidgetSnapshotWorker.KEY_FETCH_TOKEN to "missing-tok",
            )
        ).doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        assertFalse(WidgetSnapshotWorker.hasActiveSingleFrameToken(uninstalledId))
        assertFalse(WidgetViewportStore.get(appContext, uninstalledId).isFetchingSingleFrame)
        assertEquals(WidgetFeedMode.PAUSED, WidgetViewportStore.get(appContext, uninstalledId).feedMode)
    }

    @Test
    fun doWork_allWidgetsModeRendersLiveAndSkipsPausedSibling() = runBlocking {
        val liveId = 105
        val pausedId = 106
        bindWidget(liveId)
        bindWidget(pausedId)
        WidgetViewportStore.updateDimensions(appContext, 240, 180, liveId)
        WidgetViewportStore.updateDimensions(appContext, 240, 180, pausedId)
        WidgetViewportStore.setFeedMode(appContext, liveId, WidgetFeedMode.LIVE)
        WidgetViewportStore.setFeedMode(appContext, pausedId, WidgetFeedMode.PAUSED)

        AppServicesContainer.initialize(appContext)
        setAppHttpClient(fakeClient { chain -> pngResponse(chain.request(), createPngBytes(Color.CYAN)) })

        val result = buildWorker(Data.EMPTY).doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        assertTrue(WidgetViewportStore.frameFile(appContext, liveId, createDir = false).isFile)
        assertFalse(WidgetViewportStore.frameFile(appContext, pausedId, createDir = false).exists())
    }

    @Test
    fun renderAndPublishWidgets_catchesRenderIoExceptionAndMarksOfflineFallback(): Unit = runBlocking {
        val widgetId = 107
        bindWidget(widgetId)
        WidgetViewportStore.updateDimensions(appContext, 240, 180, widgetId)
        AppServicesContainer.initialize(appContext)
        AppServicesContainer.preferencesStore.setNexradEnabled(false)

        // Make outFile a non-empty directory so atomic move throws DirectoryNotEmptyException.
        val outFile = WidgetViewportStore.frameFile(appContext, widgetId)
        assertTrue(outFile.mkdirs())
        File(outFile, "blocker.txt").writeText("block")

        val offlineFallback = WidgetSnapshotWorker.renderAndPublishWidgets(
            context = appContext,
            requestedWidgetId = widgetId,
        )

        assertTrue(offlineFallback)
        assertTrue(WidgetViewportStore.get(appContext, widgetId).offlineCached)
        outFile.deleteRecursively()
    }

    @Test
    fun workManagerScheduling_enforcesConstraintsPoliciesInstallationChecksAndCancellation() {
        val installedId = 108
        val uninstalledId = 999
        val wm = WorkManager.getInstance(appContext)
        assertFalse(WidgetSnapshotWorker.hasInstalledWidgets(appContext))
        assertFalse(WidgetSnapshotWorker.isInstalled(appContext, installedId))

        // Uninstalled widgets are ignored by targeted enqueue/schedule APIs.
        WidgetSnapshotWorker.enqueueSingleLatestFrame(appContext, uninstalledId, fetchToken = "ignored")
        WidgetSnapshotWorker.schedulePeriodicUpdates(appContext, uninstalledId, intervalMinutes = 30L)
        WidgetSnapshotWorker.enqueueNow(appContext, uninstalledId)
        assertFalse(WidgetSnapshotWorker.hasActiveSingleFrameToken(uninstalledId))
        assertTrue(wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniqueWorkName(uninstalledId)).get().isEmpty())
        assertTrue(wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniquePeriodicWorkName(uninstalledId)).get().isEmpty())

        bindWidget(installedId)
        assertTrue(WidgetSnapshotWorker.hasInstalledWidgets(appContext))
        assertTrue(WidgetSnapshotWorker.isInstalled(appContext, installedId))

        // Single-frame enqueue uses CONNECTED network and registers token.
        WidgetSnapshotWorker.enqueueSingleLatestFrame(
            context = appContext,
            appWidgetId = installedId,
            keepPausedAfterLoad = true,
            fetchToken = "tok-108",
        )
        assertTrue(WidgetSnapshotWorker.hasActiveSingleFrameToken(installedId))
        val singleInfos = wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniqueWorkName(installedId)).get()
        assertEquals(1, singleInfos.size)
        assertEquals(WorkInfo.State.ENQUEUED, singleInfos[0].state)
        assertEquals(NetworkType.CONNECTED, singleInfos[0].constraints.requiredNetworkType)
        assertFalse(singleInfos[0].constraints.requiresBatteryNotLow())

        // cancelWidget clears single-frame token and cancels one-shot unique work.
        WidgetSnapshotWorker.cancelWidget(appContext, installedId)
        assertFalse(WidgetSnapshotWorker.hasActiveSingleFrameToken(installedId))
        val cancelledSingle = wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniqueWorkName(installedId)).get()
        assertEquals(WorkInfo.State.CANCELLED, cancelledSingle[0].state)

        // Periodic per-widget updates enforce UNMETERED + battery-not-low + >=15m interval.
        WidgetSnapshotWorker.schedulePeriodicUpdates(appContext, installedId, intervalMinutes = 5L)
        val periodicInfos = wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniquePeriodicWorkName(installedId)).get()
        assertEquals(1, periodicInfos.size)
        assertEquals(WorkInfo.State.ENQUEUED, periodicInfos[0].state)
        assertEquals(NetworkType.UNMETERED, periodicInfos[0].constraints.requiredNetworkType)
        assertTrue(periodicInfos[0].constraints.requiresBatteryNotLow())
        assertEquals(15 * 60_000L, periodicInfos[0].periodicityInfo?.repeatIntervalMillis)

        // UPDATE policy updates interval to 60 minutes.
        WidgetSnapshotWorker.schedulePeriodicUpdates(appContext, installedId, intervalMinutes = 60L)
        val updatedPeriodic = wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniquePeriodicWorkName(installedId)).get()
        assertEquals(60 * 60_000L, updatedPeriodic[0].periodicityInfo?.repeatIntervalMillis)

        WidgetSnapshotWorker.cancelPeriodicUpdates(appContext, installedId)
        val cancelledPeriodic = wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniquePeriodicWorkName(installedId)).get()
        assertEquals(WorkInfo.State.CANCELLED, cancelledPeriodic[0].state)

        // Global schedulePeriodic uses KEEP policy and UNMETERED + battery-not-low; cancelPeriodic cancels it.
        WidgetSnapshotWorker.schedulePeriodic(appContext, intervalMinutes = 30L)
        WidgetSnapshotWorker.schedulePeriodic(appContext, intervalMinutes = 90L)
        val globalPeriodic = wm.getWorkInfosForUniqueWork("geoauto_widget_periodic_refresh").get()
        assertEquals(1, globalPeriodic.size)
        assertEquals(WorkInfo.State.ENQUEUED, globalPeriodic[0].state)
        assertEquals(NetworkType.UNMETERED, globalPeriodic[0].constraints.requiredNetworkType)
        assertTrue(globalPeriodic[0].constraints.requiresBatteryNotLow())
        assertEquals(30 * 60_000L, globalPeriodic[0].periodicityInfo?.repeatIntervalMillis)

        WidgetSnapshotWorker.cancelPeriodic(appContext)
        val cancelledGlobal = wm.getWorkInfosForUniqueWork("geoauto_widget_periodic_refresh").get()
        assertEquals(WorkInfo.State.CANCELLED, cancelledGlobal[0].state)

        // enqueueNow with INVALID_APPWIDGET_ID enqueues CONNECTED work for all widgets.
        WidgetSnapshotWorker.enqueueNow(appContext, AppWidgetManager.INVALID_APPWIDGET_ID)
        val allInfos = wm.getWorkInfosForUniqueWork(
            WidgetSnapshotWorker.uniqueWorkName(AppWidgetManager.INVALID_APPWIDGET_ID)
        ).get()
        assertEquals(1, allInfos.size)
        assertEquals(NetworkType.CONNECTED, allInfos[0].constraints.requiredNetworkType)
    }

    @Test
    fun refreshNow_respectsGuardsAndEnqueuesRecoveryOnlyForLiveOfflineFallback() = runBlocking {
        val liveId = 109
        val pausedId = 110
        bindWidget(liveId)
        bindWidget(pausedId)
        WidgetViewportStore.updateDimensions(appContext, 240, 180, liveId)
        WidgetViewportStore.updateDimensions(appContext, 240, 180, pausedId)
        WidgetViewportStore.setFeedMode(appContext, pausedId, WidgetFeedMode.PAUSED)
        AppServicesContainer.initialize(appContext)
        setAppHttpClient(fakeClient { chain -> errorResponse(chain.request(), 503) })

        val wm = WorkManager.getInstance(appContext)

        // 1. Uninstalled widget -> no-op.
        WidgetSnapshotWorker.refreshNow(appContext, appWidgetId = 999)
        assertTrue(wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniqueWorkName(999)).get().isEmpty())

        // 2. Power Save Mode without forceRefresh -> no-op.
        Shadows.shadowOf(appContext.getSystemService(PowerManager::class.java))
            .setIsPowerSaveMode(true)
        WidgetSnapshotWorker.refreshNow(appContext, appWidgetId = liveId, forceRefresh = false)
        delay(100)
        assertTrue(wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniqueWorkName(liveId)).get().isEmpty())
        Shadows.shadowOf(appContext.getSystemService(PowerManager::class.java))
            .setIsPowerSaveMode(false)

        // 3. PAUSED widget -> skipped, no recovery work enqueued.
        WidgetSnapshotWorker.refreshNow(appContext, appWidgetId = pausedId)
        delay(150)
        assertTrue(wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniqueWorkName(pausedId)).get().isEmpty())

        // 4. LIVE widget encountering offline fallback -> enqueues WorkManager recovery.
        WidgetSnapshotWorker.refreshNow(appContext, appWidgetId = liveId)
        awaitCondition(timeoutMs = 5_000L) {
            wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniqueWorkName(liveId)).get()
                .any { it.state == WorkInfo.State.ENQUEUED }
        }
        val recoveryInfos = wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniqueWorkName(liveId)).get()
        assertEquals(NetworkType.CONNECTED, recoveryInfos[0].constraints.requiredNetworkType)
    }

    @Test
    fun refreshAndAwaitBounded_rendersImmediatelyAndEnqueuesRecoveryOnlyOnOfflineFallback() = runBlocking {
        val successId = 111
        val failingId = 112
        bindWidget(successId)
        bindWidget(failingId)
        WidgetViewportStore.updateDimensions(appContext, 240, 180, successId)
        WidgetViewportStore.updateDimensions(appContext, 240, 180, failingId)
        AppServicesContainer.initialize(appContext)
        val wm = WorkManager.getInstance(appContext)

        // Uninstalled returns immediately.
        WidgetSnapshotWorker.refreshAndAwaitBounded(appContext, appWidgetId = 999)
        assertTrue(wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniqueWorkName(999)).get().isEmpty())

        // Success writes frame and does NOT enqueue recovery work.
        setAppHttpClient(fakeClient { chain -> pngResponse(chain.request(), createPngBytes(Color.GREEN)) })
        WidgetSnapshotWorker.refreshAndAwaitBounded(appContext, appWidgetId = successId)
        assertTrue(WidgetViewportStore.frameFile(appContext, successId, createDir = false).isFile)
        assertTrue(wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniqueWorkName(successId)).get().isEmpty())

        // Offline fallback enqueues CONNECTED recovery work.
        setAppHttpClient(fakeClient { chain -> errorResponse(chain.request(), 500) })
        WidgetSnapshotWorker.refreshAndAwaitBounded(appContext, appWidgetId = failingId)
        val recoveryInfos = wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniqueWorkName(failingId)).get()
        assertEquals(1, recoveryInfos.size)
        assertEquals(WorkInfo.State.ENQUEUED, recoveryInfos[0].state)
        assertEquals(NetworkType.CONNECTED, recoveryInfos[0].constraints.requiredNetworkType)
    }

    @Test
    fun doWork_initializesAppServicesWhenNeededAndPreservesSupersededSingleFrameTokens() = runBlocking {
        val widgetId = 113
        bindWidget(widgetId)
        WidgetViewportStore.updateDimensions(appContext, 240, 180, widgetId)
        WidgetViewportStore.setFeedMode(appContext, widgetId, WidgetFeedMode.PAUSED)
        assertFalse(AppServicesContainer.isInitialized)

        // When not in safe mode and uninitialized, doWork initializes AppServicesContainer.
        val initResult = buildWorker(
            workDataOf(WidgetSnapshotWorker.KEY_APP_WIDGET_ID to widgetId)
        ).doWork()
        assertEquals(ListenableWorker.Result.success(), initResult)
        assertTrue(AppServicesContainer.isInitialized)

        // A stale single-frame worker must not clobber a newer active fetch token or its loading state.
        setAppHttpClient(fakeClient { chain -> pngResponse(chain.request(), createPngBytes(Color.MAGENTA)) })
        WidgetSnapshotWorker.registerSingleFrameFetchToken(widgetId, "newer-113")
        WidgetViewportStore.setFetchingSingleFrame(appContext, widgetId, true)
        WidgetViewportStore.setFeedMode(appContext, widgetId, WidgetFeedMode.LIVE)

        val staleNormalResult = buildWorker(
            workDataOf(
                WidgetSnapshotWorker.KEY_APP_WIDGET_ID to widgetId,
                WidgetSnapshotWorker.KEY_KEEP_PAUSED_AFTER_LOAD to true,
                WidgetSnapshotWorker.KEY_FETCH_TOKEN to "stale-113",
            )
        ).doWork()
        assertEquals(ListenableWorker.Result.success(), staleNormalResult)
        assertTrue(WidgetSnapshotWorker.hasActiveSingleFrameToken(widgetId))
        val normalVp = WidgetViewportStore.get(appContext, widgetId)
        assertTrue(normalVp.isFetchingSingleFrame)
        assertEquals(WidgetFeedMode.LIVE, normalVp.feedMode)

        // Same mismatched-token protection applies in persisted safe mode.
        resetAppServices(appContext)
        val now = System.currentTimeMillis()
        SharedPreferencesBootHealthStore(appContext)
            .saveFailureTimestamps(listOf(now - 2_000L, now - 1_000L, now))
        WidgetViewportStore.setFeedMode(appContext, widgetId, WidgetFeedMode.OFFLINE)

        val staleSafeResult = buildWorker(
            workDataOf(
                WidgetSnapshotWorker.KEY_APP_WIDGET_ID to widgetId,
                WidgetSnapshotWorker.KEY_KEEP_PAUSED_AFTER_LOAD to true,
                WidgetSnapshotWorker.KEY_FETCH_TOKEN to "stale-113",
            )
        ).doWork()
        assertEquals(ListenableWorker.Result.success(), staleSafeResult)
        assertFalse(AppServicesContainer.isInitialized)
        assertTrue(WidgetSnapshotWorker.hasActiveSingleFrameToken(widgetId))
        val safeVp = WidgetViewportStore.get(appContext, widgetId)
        assertTrue(safeVp.isFetchingSingleFrame)
        assertEquals(WidgetFeedMode.OFFLINE, safeVp.feedMode)
    }

    @Test
    fun enqueueSingleLatestFrame_skipsTokenRegistrationWhenNotKeepingPausedOrBlankToken() {
        val widgetId = 114
        bindWidget(widgetId)
        val wm = WorkManager.getInstance(appContext)

        WidgetSnapshotWorker.enqueueSingleLatestFrame(
            context = appContext,
            appWidgetId = widgetId,
            keepPausedAfterLoad = false,
            fetchToken = "no-pause-tok",
        )
        assertFalse(WidgetSnapshotWorker.hasActiveSingleFrameToken(widgetId))
        val noPauseInfos = wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniqueWorkName(widgetId)).get()
        assertEquals(1, noPauseInfos.size)
        assertEquals(WorkInfo.State.ENQUEUED, noPauseInfos[0].state)
        assertEquals(NetworkType.CONNECTED, noPauseInfos[0].constraints.requiredNetworkType)

        WidgetSnapshotWorker.enqueueSingleLatestFrame(
            context = appContext,
            appWidgetId = widgetId,
            keepPausedAfterLoad = true,
            fetchToken = "   ",
        )
        assertFalse(WidgetSnapshotWorker.hasActiveSingleFrameToken(widgetId))

        WidgetSnapshotWorker.enqueueSingleLatestFrame(
            context = appContext,
            appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID,
            keepPausedAfterLoad = true,
            fetchToken = "all-tok",
        )
        assertFalse(WidgetSnapshotWorker.hasActiveSingleFrameToken(AppWidgetManager.INVALID_APPWIDGET_ID))
        val allInfos = wm.getWorkInfosForUniqueWork(
            WidgetSnapshotWorker.uniqueWorkName(AppWidgetManager.INVALID_APPWIDGET_ID)
        ).get()
        assertEquals(1, allInfos.size)
        assertEquals(WorkInfo.State.ENQUEUED, allInfos[0].state)
        assertEquals(NetworkType.CONNECTED, allInfos[0].constraints.requiredNetworkType)
    }

    @Test
    fun refreshNow_bypassesPowerSaveWhenForcedAndSuppressesRecoveryWhenSingleFrameTokenActive() = runBlocking {
        val widgetId = 115
        bindWidget(widgetId)
        WidgetViewportStore.updateDimensions(appContext, 240, 180, widgetId)
        WidgetViewportStore.setFeedMode(appContext, widgetId, WidgetFeedMode.LIVE)
        AppServicesContainer.initialize(appContext)
        val requests = AtomicInteger(0)
        setAppHttpClient(fakeClient { chain ->
            requests.incrementAndGet()
            errorResponse(chain.request(), 503)
        })
        Shadows.shadowOf(appContext.getSystemService(PowerManager::class.java))
            .setIsPowerSaveMode(true)
        val wm = WorkManager.getInstance(appContext)

        // Forced refreshNow runs despite Power Save Mode, but active single-frame token suppresses recovery enqueue.
        WidgetSnapshotWorker.registerSingleFrameFetchToken(widgetId, "active-115")
        WidgetSnapshotWorker.refreshNow(appContext, appWidgetId = widgetId, forceRefresh = true)
        awaitCondition(timeoutMs = 5_000L) {
            requests.get() > 0 && runBlocking { WidgetViewportStore.get(appContext, widgetId).offlineCached }
        }
        delay(150)
        assertTrue(wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniqueWorkName(widgetId)).get().isEmpty())

        // Clearing the token and targeting INVALID_APPWIDGET_ID enqueues global CONNECTED recovery on fallback.
        WidgetSnapshotWorker.clearSingleFrameFetchToken(widgetId)
        WidgetSnapshotWorker.refreshNow(
            context = appContext,
            appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID,
            forceRefresh = true,
        )
        awaitCondition(timeoutMs = 5_000L) {
            wm.getWorkInfosForUniqueWork(
                WidgetSnapshotWorker.uniqueWorkName(AppWidgetManager.INVALID_APPWIDGET_ID)
            ).get().any { it.state == WorkInfo.State.ENQUEUED }
        }
        val allRecoveryInfos = wm.getWorkInfosForUniqueWork(
            WidgetSnapshotWorker.uniqueWorkName(AppWidgetManager.INVALID_APPWIDGET_ID)
        ).get()
        assertEquals(NetworkType.CONNECTED, allRecoveryInfos[0].constraints.requiredNetworkType)
    }

    private fun buildWorker(inputData: Data, runAttemptCount: Int = 0): WidgetSnapshotWorker {
        val directExecutor = Executor { it.run() }
        val params = WorkerParameters(
            UUID.randomUUID(),
            inputData,
            emptyList(),
            WorkerParameters.RuntimeExtras(),
            runAttemptCount,
            0,
            directExecutor,
            Dispatchers.Unconfined,
            WorkManagerTaskExecutor(directExecutor),
            DefaultWorkerFactory,
            ProgressUpdater { _, _, _ -> CompletedVoidFuture },
            ForegroundUpdater { _, _, _: ForegroundInfo -> CompletedVoidFuture },
        )
        return WidgetSnapshotWorker(appContext, params)
    }

    private object CompletedVoidFuture : ListenableFuture<Void> {
        override fun cancel(mayInterruptIfRunning: Boolean): Boolean = false
        override fun isCancelled(): Boolean = false
        override fun isDone(): Boolean = true
        override fun get(): Void? = null
        override fun get(timeout: Long, unit: TimeUnit): Void? = null
        override fun addListener(listener: Runnable, executor: Executor) {
            executor.execute(listener)
        }
    }

    private suspend fun awaitCondition(timeoutMs: Long, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            delay(25)
        }
        assertTrue("Condition was not satisfied within ${timeoutMs}ms", condition())
    }

    private fun bindWidget(appWidgetId: Int) {
        val manager = AppWidgetManager.getInstance(appContext)
        val info = AppWidgetProviderInfo().apply {
            provider = ComponentName(appContext, GeoMapAppWidgetReceiver::class.java)
        }
        Shadows.shadowOf(manager).addBoundWidget(appWidgetId, info)
    }

    private fun fakeClient(handler: (Interceptor.Chain) -> Response): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain -> handler(chain) })
            .build()

    private fun setAppHttpClient(client: OkHttpClient) {
        AppServicesContainer::class.java.getDeclaredField("httpClient").apply {
            isAccessible = true
            set(AppServicesContainer, client)
        }
    }

    private fun resetAppServices(context: Context) {
        if (AppServicesContainer.isInitialized) {
            runCatching { AppServicesContainer.networkMonitor.stop() }
            runCatching { AppServicesContainer.locationSessionManager.resetForTests() }
        }
        SharedOkHttpFactory.resetForTests(context)
        AppServicesContainer::class.java.getDeclaredField("initialized").apply {
            isAccessible = true
            setBoolean(AppServicesContainer, false)
        }
    }

    private fun createPngBytes(color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        return try {
            Canvas(bmp).drawColor(color)
            ByteArrayOutputStream().use { baos ->
                check(bmp.compress(Bitmap.CompressFormat.PNG, 100, baos))
                baos.toByteArray()
            }
        } finally {
            bmp.recycle()
        }
    }

    private fun pngResponse(request: Request, bytes: ByteArray): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .header("Content-Type", "image/png")
        .body(bytes.toResponseBody("image/png".toMediaType()))
        .build()

    private fun errorResponse(request: Request, code: Int): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("HTTP $code")
        .body(ByteArray(0).toResponseBody("text/plain".toMediaType()))
        .build()
}
