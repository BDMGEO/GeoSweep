package com.geoauto.app.widget

import android.app.Application
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Bundle
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.glance.Applier
import androidx.glance.BitmapImageProvider
import androidx.glance.Emittable
import androidx.glance.EmittableImage
import androidx.glance.EmittableWithChildren
import androidx.glance.GlanceId
import androidx.glance.LocalContext
import androidx.glance.LocalGlanceId
import androidx.glance.LocalSize
import androidx.glance.LocalState
import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.RemoteViewsRoot
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.EmittableText
import androidx.work.Configuration
import androidx.work.ExperimentalConfigurationApi
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.impl.WorkManagerImpl
import androidx.work.impl.close
import androidx.work.impl.utils.taskexecutor.TaskExecutor
import androidx.work.impl.utils.taskexecutor.WorkManagerTaskExecutor
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.diagnostics.SharedPreferencesBootHealthStore
import com.geoauto.app.networking.SharedOkHttpFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [35],
    application = Application::class,
    shadows = [WidgetAppAndReceiverBehaviorTest.ClosingShadowIoBridge::class],
)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetAppAndReceiverBehaviorTest {

    @Implements(className = "libcore.io.IoBridge", isInAndroidSdk = false)
    class ClosingShadowIoBridge {
        companion object {
            @JvmStatic
            @Implementation
            fun closeAndSignalBlockedThreads(fd: FileDescriptor?) {
                if (fd != null &&
                    fd !== FileDescriptor.`in` &&
                    fd !== FileDescriptor.out &&
                    fd !== FileDescriptor.err &&
                    fd.valid()
                ) {
                    runCatching { FileInputStream(fd).close() }
                }
            }
        }
    }

    private lateinit var appContext: Context
    private var testWorkManager: WorkManagerImpl? = null

    @Before
    @OptIn(ExperimentalConfigurationApi::class)
    fun setUp() {
        appContext = RuntimeEnvironment.getApplication()
        resetAppServices(appContext)
        WidgetSingleFrameTokens.clearAllForTest()
        SharedPreferencesBootHealthStore(appContext).saveFailureTimestamps(emptyList())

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
        for (id in listOf(10, 20, 30, 31, 32, 33, 34, 35, 36, 37, 38, 39, 40, 41, 42, 43, 44, 45, 46, 47, 48, 49, 50)) {
            WidgetDecodedBitmapCache.invalidate(id)
        }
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
    fun widgetInstallationQueries_reportsEmptyAndBoundWidgetIds() {
        assertEquals(0, WidgetInstallationQueries.installedWidgetIds(appContext).size)
        assertFalse(WidgetInstallationQueries.hasInstalledWidgets(appContext))
        assertFalse(WidgetInstallationQueries.isInstalled(appContext, 10))

        bindWidget(10)
        bindWidget(20)

        val ids = WidgetInstallationQueries.installedWidgetIds(appContext).toSet()
        assertEquals(setOf(10, 20), ids)
        assertTrue(WidgetInstallationQueries.hasInstalledWidgets(appContext))
        assertTrue(WidgetInstallationQueries.isInstalled(appContext, 10))
        assertTrue(WidgetInstallationQueries.isInstalled(appContext, 20))
        assertFalse(WidgetInstallationQueries.isInstalled(appContext, 99))
    }

    @Test
    fun widgetSingleFrameTokens_handlesRegistrationInvalidIdsAndOrphanFinalization() = runBlocking {
        // Invalid widget ID and blank tokens are ignored.
        WidgetSingleFrameTokens.register(AppWidgetManager.INVALID_APPWIDGET_ID, "valid-token")
        WidgetSingleFrameTokens.register(30, "   ")
        assertFalse(WidgetSingleFrameTokens.hasActive(AppWidgetManager.INVALID_APPWIDGET_ID))
        assertFalse(WidgetSingleFrameTokens.hasActive(30))
        assertFalse(WidgetSingleFrameTokens.finalizeIfNeeded(appContext, AppWidgetManager.INVALID_APPWIDGET_ID, "valid-token"))

        // Active token matches and finalizes state to PAUSED / not fetching.
        WidgetSingleFrameTokens.register(30, "tok-30")
        WidgetViewportStore.setFetchingSingleFrame(appContext, 30, true)
        WidgetViewportStore.setFeedMode(appContext, 30, WidgetFeedMode.OFFLINE)

        // Wrong token while active does not finalize.
        assertFalse(WidgetSingleFrameTokens.finalizeIfNeeded(appContext, 30, "wrong-tok"))
        assertTrue(WidgetViewportStore.get(appContext, 30).isFetchingSingleFrame)

        // Matching token finalizes.
        assertTrue(WidgetSingleFrameTokens.finalizeIfNeeded(appContext, 30, "tok-30"))
        assertFalse(WidgetSingleFrameTokens.hasActive(30))
        assertFalse(WidgetViewportStore.get(appContext, 30).isFetchingSingleFrame)
        assertEquals(WidgetFeedMode.PAUSED, WidgetViewportStore.get(appContext, 30).feedMode)

        // Orphaned loading state (no active token, e.g. after process death) recovers cleanly.
        WidgetViewportStore.setFetchingSingleFrame(appContext, 31, true)
        WidgetViewportStore.setFeedMode(appContext, 31, WidgetFeedMode.LIVE)
        assertTrue(WidgetSingleFrameTokens.finalizeIfNeeded(appContext, 31, "stale-worker-token"))
        assertFalse(WidgetViewportStore.get(appContext, 31).isFetchingSingleFrame)
        assertEquals(WidgetFeedMode.PAUSED, WidgetViewportStore.get(appContext, 31).feedMode)

        // Non-orphaned idle widget with non-matching token returns false.
        assertFalse(WidgetSingleFrameTokens.finalizeIfNeeded(appContext, 31, "stale-worker-token"))
    }

    @Test
    fun decodeWidgetSnapshotBitmap_handlesMissingCorruptAndDownsamplesLargePng() {
        val missing = File(appContext.filesDir, "missing_snapshot.png")
        assertNull(decodeWidgetSnapshotBitmap(missing, 256, 256))

        val corrupt = File(appContext.filesDir, "corrupt_snapshot.png").apply {
            writeText("not-a-png")
        }
        assertNull(decodeWidgetSnapshotBitmap(corrupt, 256, 256))

        // 1024x1024 image requested at <= 256x256 downsamples by factor 4 to 256x256.
        val largeFile = File(appContext.filesDir, "large_snapshot.png").apply {
            writeBytes(createPngBytes(1024, 1024, Color.BLUE))
        }
        val downsampled = decodeWidgetSnapshotBitmap(largeFile, maxWidthPx = 100, maxHeightPx = 100)
        assertNotNull(downsampled)
        assertTrue(downsampled!!.width <= 256)
        assertTrue(downsampled.height <= 256)
        downsampled.recycle()
    }

    @Test
    fun widgetDecodedBitmapCache_deduplicatesAndEvictsOnMetadataSizeRecycleOrInvalidate() {
        val id = 32
        val file = WidgetViewportStore.frameFile(appContext, id)
        assertNull(WidgetDecodedBitmapCache.load(file, id, 1L, 300, 200))

        file.writeBytes(createPngBytes(300, 200, Color.RED))
        val first = WidgetDecodedBitmapCache.load(file, id, lastRenderedEpochMs = 100L, widthPx = 300, heightPx = 200)
        val hit = WidgetDecodedBitmapCache.load(file, id, lastRenderedEpochMs = 100L, widthPx = 300, heightPx = 200)
        assertNotNull(first)
        assertSame(first, hit)

        // Different lastRenderedEpochMs forces fresh decode.
        val newEpoch = WidgetDecodedBitmapCache.load(file, id, lastRenderedEpochMs = 200L, widthPx = 300, heightPx = 200)
        assertNotNull(newEpoch)
        assertNotSame(first, newEpoch)

        // Different requested max dimensions force fresh decode.
        val newDims = WidgetDecodedBitmapCache.load(file, id, lastRenderedEpochMs = 200L, widthPx = 400, heightPx = 300)
        assertNotNull(newDims)
        assertNotSame(newEpoch, newDims)

        // Recycled bitmap triggers fresh decode.
        newDims!!.recycle()
        val afterRecycle = WidgetDecodedBitmapCache.load(file, id, lastRenderedEpochMs = 200L, widthPx = 400, heightPx = 300)
        assertNotNull(afterRecycle)
        assertFalse(afterRecycle!!.isRecycled)

        // Explicit invalidate forces fresh decode.
        WidgetDecodedBitmapCache.invalidate(id)
        val afterInvalidate = WidgetDecodedBitmapCache.load(file, id, lastRenderedEpochMs = 200L, widthPx = 400, heightPx = 300)
        assertNotNull(afterInvalidate)
        assertNotSame(afterRecycle, afterInvalidate)
    }

    @Test
    fun persistWidgetDimensions_prefersMaxOptionsFallsBackToMinAndDefault() = runBlocking {
        val id = 33
        val maxOpts = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 360)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 240)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 180)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 120)
        }
        assertTrue(persistWidgetDimensions(appContext, id, maxOpts))
        assertFalse(persistWidgetDimensions(appContext, id, maxOpts))
        val vpMax = WidgetViewportStore.get(appContext, id)
        assertEquals(360, vpMax.widthPx)
        assertEquals(240, vpMax.heightPx)

        // Falls back to MIN when MAX is absent/zero.
        val minOpts = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 260)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 200)
        }
        assertTrue(persistWidgetDimensions(appContext, id, minOpts))
        val vpMin = WidgetViewportStore.get(appContext, id)
        assertEquals(260, vpMin.widthPx)
        assertEquals(200, vpMin.heightPx)

        // Empty bundle uses 250x180 defaults.
        assertTrue(persistWidgetDimensions(appContext, id, Bundle.EMPTY))
        val vpDefault = WidgetViewportStore.get(appContext, id)
        assertEquals(250, vpDefault.widthPx)
        assertEquals(180, vpDefault.heightPx)
    }

    @Test
    fun persistWidgetDimensions_coversAllFourResponsiveSizeBucketsIndependently() = runBlocking {
        val buckets = listOf(110 to 110, 180 to 110, 250 to 110, 250 to 220)
        buckets.forEachIndexed { index, (width, height) ->
            val id = 800 + index
            val options = Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, width)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, height)
            }
            assertTrue("size bucket ${width}x$height must be published", persistWidgetDimensions(appContext, id, options))
            val viewport = WidgetViewportStore.get(appContext, id)
            // The render cache has a 240 x 180 pixel floor even for smaller Glance hosts.
            assertEquals(maxOf(240, width), viewport.widthPx)
            assertEquals(maxOf(180, height), viewport.heightPx)
        }
    }

    @Test
    fun resolveStatusPillVisuals_coversZeroTimestampAndOfflineCachedVariants() {
        val clock = SimpleDateFormat("h:mm a", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }

        val (liveBg, liveFg, liveLabel) = resolveStatusPillVisuals(
            feedMode = WidgetFeedMode.LIVE,
            offlineCached = false,
            isFetchingSingleFrame = false,
            lastUpdatedMs = 0L,
            clock = clock,
        )
        assertEquals(ComposeColor(0xFF10B981), liveBg)
        assertEquals(ComposeColor(0xFF090F1A), liveFg)
        assertEquals("LIVE", liveLabel)

        val (pausedBg, pausedFg, pausedLabel) = resolveStatusPillVisuals(
            feedMode = WidgetFeedMode.PAUSED,
            offlineCached = false,
            isFetchingSingleFrame = false,
            lastUpdatedMs = 0L,
            clock = clock,
        )
        assertEquals(ComposeColor(0xE61E293B), pausedBg)
        assertEquals(ComposeColor(0xFFF8FAFC), pausedFg)
        assertEquals("PAUSED", pausedLabel)

        val (offlineBg, offlineFg, offlineLabel) = resolveStatusPillVisuals(
            feedMode = WidgetFeedMode.OFFLINE,
            offlineCached = false,
            isFetchingSingleFrame = false,
            lastUpdatedMs = 0L,
            clock = clock,
        )
        assertEquals(ComposeColor(0xFFF59E0B), offlineBg)
        assertEquals(ComposeColor(0xFF090F1A), offlineFg)
        assertEquals("Offline - Cached", offlineLabel)

        // LIVE feed with offlineCached = true shows Offline badge.
        val (_, _, liveOfflineLabel) = resolveStatusPillVisuals(
            feedMode = WidgetFeedMode.LIVE,
            offlineCached = true,
            isFetchingSingleFrame = false,
            lastUpdatedMs = 46_800_000L,
            clock = clock,
        )
        assertEquals("Offline · 1:00 PM", liveOfflineLabel)
    }

    @Test
    fun geoMapAppWidget_exposesResponsiveSizeModeStateDefinitionAndDeletesCleanly() = runBlocking {
        val widget = GeoMapAppWidget()
        assertSame(PreferencesGlanceStateDefinition, widget.stateDefinition)
        assertEquals(SizeMode.Responsive(WidgetResponsiveSizeBucketsAdapter.SUPPORTED_SIZES), widget.sizeMode)

        val widgetId = 34
        bindWidget(widgetId)
        WidgetViewportStore.updateCenter(appContext, 40.0, -105.0, followGps = false, appWidgetId = widgetId)
        val frame = WidgetViewportStore.frameFile(appContext, widgetId).apply {
            writeBytes(createPngBytes(256, 256, Color.RED))
        }
        WidgetSnapshotWorker.enqueueSingleLatestFrame(appContext, widgetId, fetchToken = "del-tok")

        val glanceId = GlanceAppWidgetManager(appContext).getGlanceIdBy(widgetId)
        widget.onDelete(appContext, glanceId)

        assertFalse(frame.exists())
        assertFalse(WidgetSnapshotWorker.hasActiveSingleFrameToken(widgetId))
        val workInfos = WorkManager.getInstance(appContext)
            .getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniqueWorkName(widgetId))
            .get()
        assertEquals(WorkInfo.State.CANCELLED, workInfos[0].state)
        assertEquals(39.0707, WidgetViewportStore.get(appContext, widgetId).latitude, 0.0001)
    }

    @Test
    fun geoMapAppWidget_provideGlance_composesAllUiStatesAndRefreshesWhenNeeded() = runBlocking {
        AppServicesContainer.initialize(appContext)
        setAppHttpClient(fakeClient { chain -> pngResponse(chain.request(), createPngBytes(128, 128, Color.GREEN)) })
        val widget = GeoMapAppWidget()
        val nowMs = System.currentTimeMillis()

        // 1. PAUSED without snapshot bitmap -> composes placeholder "Tap pill to load radar" & "PAUSED", no refresh.
        val pausedId = 35
        bindWidget(pausedId)
        WidgetViewportStore.setFeedMode(appContext, pausedId, WidgetFeedMode.PAUSED)
        val pausedRoot = captureAndComposeGlance(widget, pausedId)
        val pausedTexts = collectTexts(pausedRoot)
        assertTrue(pausedTexts.contains("GeoSweep"))
        assertTrue(pausedTexts.contains("Tap pill to load radar"))
        assertTrue(pausedTexts.any { it.startsWith("PAUSED") })
        assertFalse(collectImages(pausedRoot).any { it.provider is BitmapImageProvider })

        // 2. LIVE with fresh existing frame -> composes BitmapImageProvider and "LIVE ..." pill.
        val liveId = 36
        bindWidget(liveId)
        WidgetViewportStore.updateDimensions(appContext, 250, 180, liveId)
        WidgetViewportStore.recordRenderOutcome(
            context = appContext,
            appWidgetId = liveId,
            renderedEpochMs = nowMs,
            updatedEpochMs = nowMs,
            offlineCached = false,
        )
        WidgetViewportStore.frameFile(appContext, liveId).writeBytes(createPngBytes(250, 180, Color.BLUE))
        val liveRoot = captureAndComposeGlance(widget, liveId)
        val liveTexts = collectTexts(liveRoot)
        assertTrue(liveTexts.any { it.startsWith("LIVE") })
        assertTrue(collectImages(liveRoot).any { it.provider is BitmapImageProvider })

        // 3. LOADING state -> composes "LOADING..." pill and LIVE placeholder when no bitmap.
        val loadingId = 37
        bindWidget(loadingId)
        WidgetViewportStore.setFeedMode(appContext, loadingId, WidgetFeedMode.PAUSED)
        WidgetViewportStore.setFetchingSingleFrame(appContext, loadingId, true)
        val loadingRoot = captureAndComposeGlance(widget, loadingId)
        assertTrue(collectTexts(loadingRoot).contains("LOADING..."))

        // 4. STALE LIVE widget without frame -> composes "STALE" pill & "GeoSweep Radar" and triggers refreshNow.
        val staleId = 38
        bindWidget(staleId)
        WidgetViewportStore.updateDimensions(appContext, 250, 180, staleId)
        WidgetViewportStore.recordRenderOutcome(
            context = appContext,
            appWidgetId = staleId,
            renderedEpochMs = nowMs - 20 * 60_000L,
            updatedEpochMs = nowMs - 20 * 60_000L,
            offlineCached = false,
        )
        val staleRoot = captureAndComposeGlance(widget, staleId)
        val staleTexts = collectTexts(staleRoot)
        assertTrue(staleTexts.contains("GeoSweep Radar"))
        assertTrue(staleTexts.any { it.startsWith("STALE") })
        awaitCondition(timeoutMs = 5_000L) {
            WidgetViewportStore.frameFile(appContext, staleId, createDir = false).isFile
        }

        // 5. OFFLINE state -> composes "Offline" pill.
        val offlineId = 39
        bindWidget(offlineId)
        WidgetViewportStore.setFeedMode(appContext, offlineId, WidgetFeedMode.OFFLINE)
        WidgetViewportStore.markOfflineCached(appContext, offlineId, true)
        WidgetViewportStore.frameFile(appContext, offlineId).writeBytes(createPngBytes(250, 180, Color.DKGRAY))
        val offlineRoot = captureAndComposeGlance(widget, offlineId)
        assertTrue(collectTexts(offlineRoot).any { it.startsWith("Offline") })
    }

    @Test
    fun toggleWidgetStatusAction_handlesLivePausePausedFetchOfflineFetchAndInFlightNoOp() = runBlocking {
        val widgetId = 40
        bindWidget(widgetId)
        val glanceId = GlanceAppWidgetManager(appContext).getGlanceIdBy(widgetId)
        val action = ToggleWidgetStatusAction()
        val wm = WorkManager.getInstance(appContext)

        // Start in LIVE with periodic updates scheduled.
        WidgetViewportStore.setFeedMode(appContext, widgetId, WidgetFeedMode.LIVE)
        WidgetSnapshotWorker.schedulePeriodicUpdates(appContext, widgetId, intervalMinutes = 15L)

        // Tap 1 (LIVE -> PAUSED): pauses widget and cancels periodic updates.
        action.onAction(appContext, glanceId, actionParametersOf())
        assertEquals(WidgetFeedMode.PAUSED, WidgetViewportStore.get(appContext, widgetId).feedMode)
        val periodicAfterPause = wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniquePeriodicWorkName(widgetId)).get()
        assertEquals(WorkInfo.State.CANCELLED, periodicAfterPause[0].state)

        // Tap 2 (PAUSED -> LOADING single frame): sets fetching flag, registers token, enqueues CONNECTED work.
        action.onAction(appContext, glanceId, actionParametersOf())
        assertTrue(WidgetViewportStore.get(appContext, widgetId).isFetchingSingleFrame)
        assertTrue(WidgetSnapshotWorker.hasActiveSingleFrameToken(widgetId))
        val singleAfterTap = wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniqueWorkName(widgetId)).get()
        assertEquals(1, singleAfterTap.size)
        assertEquals(WorkInfo.State.ENQUEUED, singleAfterTap[0].state)
        assertEquals(NetworkType.CONNECTED, singleAfterTap[0].constraints.requiredNetworkType)
        val originalWorkId = singleAfterTap[0].id

        // Tap 3 (while in-flight): NO_OP, does not replace enqueued work.
        action.onAction(appContext, glanceId, actionParametersOf())
        val singleAfterNoOp = wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniqueWorkName(widgetId)).get()
        assertEquals(originalWorkId, singleAfterNoOp[0].id)

        // Tap 4 (OFFLINE -> LOADING single frame).
        WidgetViewportStore.setFetchingSingleFrame(appContext, widgetId, false)
        WidgetViewportStore.setFeedMode(appContext, widgetId, WidgetFeedMode.OFFLINE)
        WidgetSingleFrameTokens.clear(widgetId)
        action.onAction(appContext, glanceId, actionParametersOf())
        assertTrue(WidgetViewportStore.get(appContext, widgetId).isFetchingSingleFrame)
        assertTrue(WidgetSnapshotWorker.hasActiveSingleFrameToken(widgetId))
    }

    @Test
    fun widgetSnapshotPublisher_updatesGlanceNonceForBoundWidgetsAndHandlesUnmatchedGracefully() = runBlocking {
        // No widgets bound: both targeted and all-widget publish complete without throwing.
        WidgetSnapshotPublisher.publishUpdate(appContext, requestedWidgetId = 41)
        WidgetSnapshotPublisher.publishUpdate(appContext, requestedWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID)

        // Bind widget so GlanceAppWidgetManager discovers GeoMapAppWidgetReceiver.
        val widgetId = 41
        bindWidget(widgetId)
        val glanceId = GlanceAppWidgetManager(appContext).getGlanceIdBy(widgetId)

        WidgetSnapshotPublisher.publishUpdate(appContext, requestedWidgetId = widgetId)
        val prefsAfterTargeted: Preferences = getAppWidgetState(appContext, PreferencesGlanceStateDefinition, glanceId)
        val firstNonce = prefsAfterTargeted[WIDGET_SYNC_NONCE_KEY] ?: 0L
        assertTrue("Expected WIDGET_SYNC_NONCE_KEY > 0 after publishUpdate", firstNonce > 0L)

        // Unmatched specific widget ID leaves existing widget nonce untouched.
        WidgetSnapshotPublisher.publishUpdate(appContext, requestedWidgetId = 999)
        val prefsAfterUnmatched: Preferences = getAppWidgetState(appContext, PreferencesGlanceStateDefinition, glanceId)
        assertEquals(firstNonce, prefsAfterUnmatched[WIDGET_SYNC_NONCE_KEY])

        // INVALID_APPWIDGET_ID updates all matching glance IDs.
        delay(5)
        WidgetSnapshotPublisher.publishUpdate(appContext, requestedWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID)
        val prefsAfterAll: Preferences = getAppWidgetState(appContext, PreferencesGlanceStateDefinition, glanceId)
        assertTrue((prefsAfterAll[WIDGET_SYNC_NONCE_KEY] ?: 0L) >= firstNonce)
    }

    @Test
    fun geoMapAppWidgetReceiver_handlesEnabledUpdateDeletedAndDisabledLifecycle() = runBlocking {
        val liveId = 42
        val pausedId = 43
        bindWidget(liveId)
        bindWidget(pausedId)
        WidgetViewportStore.updateDimensions(appContext, 240, 180, liveId)
        WidgetViewportStore.updateDimensions(appContext, 240, 180, pausedId)
        WidgetViewportStore.setFeedMode(appContext, liveId, WidgetFeedMode.LIVE)
        WidgetViewportStore.setFeedMode(appContext, pausedId, WidgetFeedMode.PAUSED)

        AppServicesContainer.initialize(appContext)
        setAppHttpClient(fakeClient { chain -> pngResponse(chain.request(), createPngBytes(128, 128, Color.GREEN)) })

        val receiver = GeoMapAppWidgetReceiver()
        assertTrue(receiver.glanceAppWidget is GeoMapAppWidget)

        // onEnabled runs cleanly.
        receiver.onEnabled(appContext)

        // onUpdate refreshes LIVE widget and skips PAUSED widget.
        receiver.onUpdate(appContext, AppWidgetManager.getInstance(appContext), intArrayOf(liveId, pausedId))
        awaitCondition(timeoutMs = 5_000L) {
            WidgetViewportStore.frameFile(appContext, liveId, createDir = false).isFile
        }
        assertFalse(WidgetViewportStore.frameFile(appContext, pausedId, createDir = false).exists())

        // onDeleted cancels one-shot + periodic work, clears tokens, and deletes frame/state.
        WidgetSnapshotWorker.enqueueSingleLatestFrame(appContext, liveId, fetchToken = "recv-tok")
        WidgetSnapshotWorker.schedulePeriodicUpdates(appContext, liveId, intervalMinutes = 15L)
        WidgetViewportStore.updateCenter(appContext, 40.5, -105.5, followGps = false, appWidgetId = liveId)

        receiver.onDeleted(appContext, intArrayOf(liveId))
        awaitCondition(timeoutMs = 5_000L) {
            !WidgetViewportStore.frameFile(appContext, liveId, createDir = false).exists()
        }
        assertFalse(WidgetSnapshotWorker.hasActiveSingleFrameToken(liveId))
        val wm = WorkManager.getInstance(appContext)
        assertEquals(
            WorkInfo.State.CANCELLED,
            wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniqueWorkName(liveId)).get()[0].state,
        )
        assertEquals(
            WorkInfo.State.CANCELLED,
            wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniquePeriodicWorkName(liveId)).get()[0].state,
        )
        assertEquals(39.0707, WidgetViewportStore.get(appContext, liveId).latitude, 0.0001)

        // onDisabled cancels global periodic work.
        WidgetSnapshotWorker.schedulePeriodic(appContext, intervalMinutes = 15L)
        receiver.onDisabled(appContext)
        val globalPeriodic = wm.getWorkInfosForUniqueWork("geoauto_widget_periodic_refresh").get()
        assertEquals(WorkInfo.State.CANCELLED, globalPeriodic[0].state)
    }

    @Test
    fun geoMapAppWidget_provideGlance_refreshesOnResizeOrStaleExistingFrameAndSkipsPausedOrUninstalled() = runBlocking {
        AppServicesContainer.initialize(appContext)
        setAppHttpClient(fakeClient { chain -> pngResponse(chain.request(), createPngBytes(128, 128, Color.GREEN)) })
        val widget = GeoMapAppWidget()
        val nowMs = System.currentTimeMillis()

        // 1. LIVE widget with fresh existing frame refreshes when AppWidgetOptions change dimensions.
        val resizedId = 44
        bindWidget(resizedId)
        val freshTs = nowMs - 30_000L
        WidgetViewportStore.updateDimensions(appContext, 250, 180, resizedId)
        WidgetViewportStore.recordRenderOutcome(
            context = appContext,
            appWidgetId = resizedId,
            renderedEpochMs = freshTs,
            updatedEpochMs = freshTs,
            offlineCached = false,
        )
        WidgetViewportStore.frameFile(appContext, resizedId).writeBytes(createPngBytes(250, 180, Color.BLUE))
        AppWidgetManager.getInstance(appContext).updateAppWidgetOptions(
            resizedId,
            Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 360)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 240)
            },
        )
        captureAndComposeGlance(widget, resizedId)
        val resizedVp = WidgetViewportStore.get(appContext, resizedId)
        assertEquals(360, resizedVp.widthPx)
        assertEquals(240, resizedVp.heightPx)
        awaitCondition(timeoutMs = 5_000L) {
            runBlocking { WidgetViewportStore.get(appContext, resizedId).lastRenderedEpochMs > freshTs }
        }

        // 2. LIVE widget with an existing frame and matching options refreshes solely due to stale timestamp.
        val staleExistingId = 45
        bindWidget(staleExistingId)
        val staleTs = nowMs - 15 * 60_000L
        WidgetViewportStore.updateDimensions(appContext, 250, 180, staleExistingId)
        AppWidgetManager.getInstance(appContext).updateAppWidgetOptions(
            staleExistingId,
            Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 250)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 180)
            },
        )
        WidgetViewportStore.recordRenderOutcome(
            context = appContext,
            appWidgetId = staleExistingId,
            renderedEpochMs = staleTs,
            updatedEpochMs = staleTs,
            offlineCached = false,
        )
        WidgetViewportStore.frameFile(appContext, staleExistingId).writeBytes(createPngBytes(250, 180, Color.CYAN))
        val staleExistingRoot = captureAndComposeGlance(widget, staleExistingId)
        assertTrue(collectTexts(staleExistingRoot).any { it.startsWith("STALE") })
        assertTrue(collectImages(staleExistingRoot).any { it.provider is BitmapImageProvider })
        awaitCondition(timeoutMs = 5_000L) {
            runBlocking { WidgetViewportStore.get(appContext, staleExistingId).lastRenderedEpochMs > staleTs }
        }

        // 3. PAUSED widget persists new resized dimensions without triggering refreshNow.
        val pausedResizeId = 46
        bindWidget(pausedResizeId)
        WidgetViewportStore.setFeedMode(appContext, pausedResizeId, WidgetFeedMode.PAUSED)
        AppWidgetManager.getInstance(appContext).updateAppWidgetOptions(
            pausedResizeId,
            Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 320)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 220)
            },
        )
        captureAndComposeGlance(widget, pausedResizeId)
        val pausedVp = WidgetViewportStore.get(appContext, pausedResizeId)
        assertEquals(320, pausedVp.widthPx)
        assertEquals(220, pausedVp.heightPx)
        delay(150)
        assertFalse(WidgetViewportStore.frameFile(appContext, pausedResizeId, createDir = false).exists())

        // 4. Uninstalled widget ID short-circuits isInstalled && persistWidgetDimensions.
        val uninstalledId = 47
        captureAndComposeGlance(widget, uninstalledId)
        val uninstalledVp = WidgetViewportStore.get(appContext, uninstalledId)
        assertEquals(720, uninstalledVp.widthPx)
        assertEquals(420, uninstalledVp.heightPx)
        delay(150)
        assertFalse(WidgetViewportStore.frameFile(appContext, uninstalledId, createDir = false).exists())
    }

    @Test
    fun widgetDecodedBitmapCache_evictsDeletedFileIgnoresCorruptAndClampsDimensions() {
        val id = 48
        val file = WidgetViewportStore.frameFile(appContext, id)
        file.writeBytes(createPngBytes(128, 96, Color.MAGENTA))

        // Small bitmap (<= 256x256) decodes with inSampleSize = 1 without downsampling.
        val unscaled = decodeWidgetSnapshotBitmap(file, maxWidthPx = 256, maxHeightPx = 256)
        assertNotNull(unscaled)
        assertEquals(128, unscaled!!.width)
        assertEquals(96, unscaled.height)
        unscaled.recycle()

        // Width/height are clamped to [256, 1280] for cache deduplication.
        val clampedLow = WidgetDecodedBitmapCache.load(file, id, lastRenderedEpochMs = 500L, widthPx = 100, heightPx = 100)
        val atMin = WidgetDecodedBitmapCache.load(file, id, lastRenderedEpochMs = 500L, widthPx = 256, heightPx = 256)
        assertNotNull(clampedLow)
        assertSame(clampedLow, atMin)

        val atMax = WidgetDecodedBitmapCache.load(file, id, lastRenderedEpochMs = 500L, widthPx = 1280, heightPx = 1280)
        val clampedHigh = WidgetDecodedBitmapCache.load(file, id, lastRenderedEpochMs = 500L, widthPx = 2000, heightPx = 2000)
        assertNotNull(atMax)
        assertSame(atMax, clampedHigh)

        // Deleting the file evicts the cached entry so subsequent loads return null and re-decode when recreated.
        assertTrue(file.delete())
        assertNull(WidgetDecodedBitmapCache.load(file, id, lastRenderedEpochMs = 500L, widthPx = 1280, heightPx = 1280))

        file.writeBytes(createPngBytes(128, 96, Color.YELLOW))
        val reloaded = WidgetDecodedBitmapCache.load(file, id, lastRenderedEpochMs = 500L, widthPx = 1280, heightPx = 1280)
        assertNotNull(reloaded)
        assertNotSame(atMax, reloaded)

        // Corrupt image file returns null from WidgetDecodedBitmapCache.load without caching.
        file.writeText("corrupt-png-payload")
        assertNull(WidgetDecodedBitmapCache.load(file, id, lastRenderedEpochMs = 600L, widthPx = 256, heightPx = 256))
    }

    @Test
    fun widgetPublisherActionAndTokens_coverMultiWidgetFilterConcurrentTapAndBlankTokenFinalization() = runBlocking {
        val idA = 49
        val idB = 50
        bindWidget(idA)
        bindWidget(idB)
        val manager = GlanceAppWidgetManager(appContext)
        val glanceIdA = manager.getGlanceIdBy(idA)
        val glanceIdB = manager.getGlanceIdBy(idB)

        // Targeted publishUpdate updates only the matching bound widget while leaving sibling state untouched.
        WidgetSnapshotPublisher.publishUpdate(appContext, requestedWidgetId = idA)
        val prefsA1: Preferences = getAppWidgetState(appContext, PreferencesGlanceStateDefinition, glanceIdA)
        val prefsB1: Preferences = getAppWidgetState(appContext, PreferencesGlanceStateDefinition, glanceIdB)
        assertTrue((prefsA1[WIDGET_SYNC_NONCE_KEY] ?: 0L) > 0L)
        assertNull(prefsB1[WIDGET_SYNC_NONCE_KEY])

        // Broadcast publishUpdate syncs the same nonce to all bound widgets.
        delay(5)
        WidgetSnapshotPublisher.publishUpdate(appContext, requestedWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID)
        val prefsA2: Preferences = getAppWidgetState(appContext, PreferencesGlanceStateDefinition, glanceIdA)
        val prefsB2: Preferences = getAppWidgetState(appContext, PreferencesGlanceStateDefinition, glanceIdB)
        assertTrue((prefsA2[WIDGET_SYNC_NONCE_KEY] ?: 0L) > 0L)
        assertEquals(prefsA2[WIDGET_SYNC_NONCE_KEY], prefsB2[WIDGET_SYNC_NONCE_KEY])

        // Tapping while LIVE and already fetching single frame is NO_OP_IN_FLIGHT (preserves LIVE and periodic work).
        val action = ToggleWidgetStatusAction()
        val wm = WorkManager.getInstance(appContext)
        WidgetViewportStore.setFeedMode(appContext, idA, WidgetFeedMode.LIVE)
        WidgetViewportStore.setFetchingSingleFrame(appContext, idA, true)
        WidgetSnapshotWorker.schedulePeriodicUpdates(appContext, idA, intervalMinutes = 15L)
        action.onAction(appContext, glanceIdA, actionParametersOf())
        assertEquals(WidgetFeedMode.LIVE, WidgetViewportStore.get(appContext, idA).feedMode)
        assertEquals(
            WorkInfo.State.ENQUEUED,
            wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniquePeriodicWorkName(idA)).get()[0].state,
        )

        // Concurrent taps on a PAUSED widget serialize under widgetActionLocks and enqueue one single-frame fetch.
        WidgetViewportStore.setFeedMode(appContext, idB, WidgetFeedMode.PAUSED)
        WidgetViewportStore.setFetchingSingleFrame(appContext, idB, false)
        listOf(
            async(Dispatchers.Default) { action.onAction(appContext, glanceIdB, actionParametersOf()) },
            async(Dispatchers.Default) { action.onAction(appContext, glanceIdB, actionParametersOf()) },
        ).awaitAll()
        assertTrue(WidgetViewportStore.get(appContext, idB).isFetchingSingleFrame)
        assertTrue(WidgetSnapshotWorker.hasActiveSingleFrameToken(idB))
        val enqueuedB = wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniqueWorkName(idB)).get()
        assertEquals(1, enqueuedB.size)
        assertEquals(WorkInfo.State.ENQUEUED, enqueuedB[0].state)

        // Null/blank fetchToken does not clobber an active token, but finalizes when no active token exists.
        assertFalse(WidgetSingleFrameTokens.finalizeIfNeeded(appContext, idB, null))
        assertFalse(WidgetSingleFrameTokens.finalizeIfNeeded(appContext, idB, "   "))
        assertTrue(WidgetSingleFrameTokens.hasActive(idB))
        assertTrue(WidgetViewportStore.get(appContext, idB).isFetchingSingleFrame)

        WidgetSingleFrameTokens.clear(idB)
        WidgetViewportStore.setFetchingSingleFrame(appContext, idB, false)
        WidgetViewportStore.setFeedMode(appContext, idB, WidgetFeedMode.LIVE)
        assertTrue(WidgetSingleFrameTokens.finalizeIfNeeded(appContext, idB, null))
        assertEquals(WidgetFeedMode.PAUSED, WidgetViewportStore.get(appContext, idB).feedMode)
    }

    private suspend fun captureAndComposeGlance(
        widget: GeoMapAppWidget,
        appWidgetId: Int,
    ): RemoteViewsRoot {
        val glanceId: GlanceId = GlanceAppWidgetManager(appContext)
            .getGlanceIdBy(Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))!!
        val captured = AtomicReference<(@Composable () -> Unit)?>(null)
        val receiverClass = Class.forName("androidx.glance.appwidget.ContentReceiver")
        val keyField = receiverClass.getDeclaredField("Key").apply { isAccessible = true }.get(null)
        val receiver = java.lang.reflect.Proxy.newProxyInstance(
            receiverClass.classLoader,
            arrayOf(receiverClass),
        ) { proxy, method, args ->
            when (method.name) {
                "provideContent" -> {
                    @Suppress("UNCHECKED_CAST")
                    captured.set(args?.get(0) as? (@Composable () -> Unit))
                    throw CancellationException("Captured Glance content")
                }
                "getKey" -> keyField
                "get" -> if (args?.get(0) == keyField) proxy else null
                "fold" -> {
                    @Suppress("UNCHECKED_CAST")
                    val operation = args?.get(1) as Function2<Any?, kotlin.coroutines.CoroutineContext.Element, Any?>
                    operation.invoke(args[0], proxy as kotlin.coroutines.CoroutineContext.Element)
                }
                "minusKey" -> if (args?.get(0) == keyField) kotlin.coroutines.EmptyCoroutineContext else proxy
                "plus" -> {
                    val other = args?.get(0) as kotlin.coroutines.CoroutineContext
                    @Suppress("UNCHECKED_CAST")
                    val key = keyField as kotlin.coroutines.CoroutineContext.Key<*>
                    when {
                        other === kotlin.coroutines.EmptyCoroutineContext -> proxy
                        other[key] != null -> other
                        else -> other + (proxy as kotlin.coroutines.CoroutineContext)
                    }
                }
                "toString" -> "TestContentReceiver"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.get(0)
                else -> null
            }
        } as kotlin.coroutines.CoroutineContext.Element
        try {
            withContext(receiver) {
                widget.provideGlance(appContext, glanceId)
            }
        } catch (_: CancellationException) {
            // Expected once provideContent captures the composable lambda.
        }
        val composable = captured.get()
        assertNotNull("Expected provideGlance to invoke provideContent", composable)

        val root = RemoteViewsRoot(maxDepth = 50)
        val parentJob = SupervisorJob()
        val recomposer = Recomposer(parentJob + Dispatchers.Default + BroadcastFrameClock())
        val composition = Composition(Applier(root), recomposer)
        val snapshot: RemoteViewsRoot
        try {
            composition.setContent {
                CompositionLocalProvider(
                    LocalContext provides appContext,
                    LocalGlanceId provides glanceId,
                    LocalSize provides WidgetResponsiveSizeBucketsAdapter.SIZE_4X2,
                    LocalState provides preferencesOf(WIDGET_SYNC_NONCE_KEY to 1L),
                ) {
                    composable!!()
                }
            }
            // CompositionImpl.dispose() calls applier.clear() on the root Emittable; snapshot before disposing.
            snapshot = root.copy() as RemoteViewsRoot
        } finally {
            composition.dispose()
            recomposer.cancel()
            parentJob.cancel()
        }
        return snapshot
    }

    private fun collectTexts(node: Emittable): List<String> {
        val out = mutableListOf<String>()
        if (node is EmittableText) out.add(node.text)
        if (node is EmittableWithChildren) {
            for (child in node.children) {
                out.addAll(collectTexts(child))
            }
        }
        return out
    }

    private fun collectImages(node: Emittable): List<EmittableImage> {
        val out = mutableListOf<EmittableImage>()
        if (node is EmittableImage) out.add(node)
        if (node is EmittableWithChildren) {
            for (child in node.children) {
                out.addAll(collectImages(child))
            }
        }
        return out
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

    private fun createPngBytes(width: Int, height: Int, color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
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
}
