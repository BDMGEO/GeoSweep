package com.geoauto.app.widget

import androidx.compose.ui.graphics.Color
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicInteger

class WidgetStatusTransitionTest {

    companion object {
        private lateinit var sharedTempRoot: File
        private val subdirCounter = AtomicInteger(0)

        @JvmStatic
        @BeforeClass
        fun setUpTempRoot() {
            sharedTempRoot = Files.createTempDirectory("widget_status_transition_test_").toFile()
        }

        @JvmStatic
        @AfterClass
        fun tearDownTempRoot() {
            if (::sharedTempRoot.isInitialized) {
                sharedTempRoot.deleteRecursively()
            }
        }

        private fun newTestSubdir(name: String): File =
            File(sharedTempRoot, "${name}_${subdirCounter.incrementAndGet()}").apply { mkdirs() }
    }

    @Test
    fun tappingLivePill_pausesAndCancelsPeriodicPolling() {
        val action = resolveStatusPillAction(
            feedMode = WidgetFeedMode.LIVE,
            isFetchingSingleFrame = false,
        )
        assertEquals(StatusPillAction.PAUSE_AND_CANCEL_PERIODIC, action)
    }

    @Test
    fun tappingPausedPill_requestsSingleLatestFrameAndStaysPaused() {
        val action = resolveStatusPillAction(
            feedMode = WidgetFeedMode.PAUSED,
            isFetchingSingleFrame = false,
        )
        assertEquals(StatusPillAction.FETCH_SINGLE_FRAME_AND_STAY_PAUSED, action)
    }

    @Test
    fun tappingOfflinePill_requestsSingleLatestFrameAndStaysPaused() {
        val action = resolveStatusPillAction(
            feedMode = WidgetFeedMode.OFFLINE,
            isFetchingSingleFrame = false,
        )
        assertEquals(StatusPillAction.FETCH_SINGLE_FRAME_AND_STAY_PAUSED, action)
    }

    @Test
    fun tappingPillWhileFetching_isNoOp() {
        assertEquals(
            StatusPillAction.NO_OP_IN_FLIGHT,
            resolveStatusPillAction(WidgetFeedMode.PAUSED, isFetchingSingleFrame = true),
        )
        assertEquals(
            StatusPillAction.NO_OP_IN_FLIGHT,
            resolveStatusPillAction(WidgetFeedMode.LIVE, isFetchingSingleFrame = true),
        )
    }

    @Test
    fun statusPillVisuals_matchNightHudTokensAndLabels() {
        val clock = SimpleDateFormat("h:mm a", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val ts = 46_800_000L // 1:00 PM UTC

        val (liveBg, liveFg, liveText) = resolveStatusPillVisuals(
            WidgetFeedMode.LIVE, false, false, ts, clock,
        )
        assertEquals(Color(0xFF10B981), liveBg)
        assertEquals(Color(0xFF090F1A), liveFg)
        assertEquals("LIVE 1:00 PM", liveText)

        val (pausedBg, pausedFg, pausedText) = resolveStatusPillVisuals(
            WidgetFeedMode.PAUSED, false, false, ts, clock,
        )
        assertEquals(Color(0xE61E293B), pausedBg)
        assertEquals(Color(0xFFF8FAFC), pausedFg)
        assertEquals("PAUSED · 1:00 PM", pausedText)

        val (loadingBg, loadingFg, loadingText) = resolveStatusPillVisuals(
            WidgetFeedMode.PAUSED, false, true, ts, clock,
        )
        assertEquals(Color(0xFF38BDF8), loadingBg)
        assertEquals(Color(0xFF090F1A), loadingFg)
        assertEquals("LOADING...", loadingText)

        val (offlineBg, offlineFg, offlineText) = resolveStatusPillVisuals(
            WidgetFeedMode.OFFLINE, true, false, ts, clock,
        )
        assertEquals(Color(0xFFF59E0B), offlineBg)
        assertEquals(Color(0xFF090F1A), offlineFg)
        assertEquals("Offline · 1:00 PM", offlineText)
    }

    @Test
    fun statusPillVisuals_marksLiveTimestampStaleAtTenMinuteThreshold() {
        val clock = SimpleDateFormat("h:mm a", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val frameMs = 46_800_000L // 1:00 PM UTC
        val justFreshNowMs = frameMs + 9 * 60_000L + 59_000L
        val exactStaleNowMs = frameMs + 10 * 60_000L

        val (freshBg, _, freshText) = resolveStatusPillVisuals(
            WidgetFeedMode.LIVE, false, false, frameMs, clock, deviceNowMs = justFreshNowMs,
        )
        assertEquals(Color(0xFF10B981), freshBg)
        assertEquals("LIVE 1:00 PM", freshText)

        val (staleBg, staleFg, staleText) = resolveStatusPillVisuals(
            WidgetFeedMode.LIVE, false, false, frameMs, clock, deviceNowMs = exactStaleNowMs,
        )
        assertEquals(Color(0xFFF59E0B), staleBg)
        assertEquals(Color(0xFF090F1A), staleFg)
        assertEquals("STALE · 1:00 PM", staleText)

        // Skewed device clock (+2 min server offset) pushes 8m age over 10m STALE threshold
        val (skewStaleBg, _, skewStaleText) = resolveStatusPillVisuals(
            WidgetFeedMode.LIVE,
            false,
            false,
            frameMs,
            clock,
            deviceNowMs = frameMs + 8 * 60_000L,
            serverClockOffsetMs = 2 * 60_000L,
        )
        assertEquals(Color(0xFFF59E0B), skewStaleBg)
        assertEquals("STALE · 1:00 PM", skewStaleText)
    }

    @Test
    fun settingsPersistence_isolatesPerWidgetAndDeletesCleanly() = runBlocking {
        val dsDir = newTestSubdir("ds_settings")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(dsDir, "widget_settings_test.preferences_pb") },
        )
        try {
            WidgetViewportStore.saveSettingsInDataStore(
                dataStore = dataStore,
                appWidgetId = 11,
                settings = WidgetSettings(
                    locationSource = WidgetLocationSource.PINNED_COORDINATE,
                    pinnedLabel = "Home",
                    pinnedLat = 39.7392,
                    pinnedLon = -104.9903,
                    zoomLevel = 8f,
                    showRangeRings = false,
                    showBlueLocationDot = true,
                    startInLiveMode = false,
                ),
            )
            WidgetViewportStore.setFeedModeInDataStore(dataStore, 11, WidgetFeedMode.PAUSED)
            WidgetViewportStore.setFetchingSingleFrameInDataStore(dataStore, 11, true)

            val vp11 = WidgetViewportStore.getFromDataStore(dataStore, 11)
            assertFalse(vp11.followGps)
            assertEquals("Home", vp11.pinnedLabel)
            assertEquals(39.7392, vp11.latitude, 0.0001)
            assertEquals(-104.9903, vp11.longitude, 0.0001)
            assertEquals(8, vp11.zoom)
            assertFalse(vp11.showRangeRings)
            assertTrue(vp11.showBlueLocationDot)
            assertFalse(vp11.startInLiveMode)
            assertEquals(WidgetFeedMode.PAUSED, vp11.feedMode)
            assertTrue(vp11.isFetchingSingleFrame)

            // Sibling widget stays at defaults
            val vp22 = WidgetViewportStore.getFromDataStore(dataStore, 22)
            assertTrue(vp22.followGps)
            assertTrue(vp22.showRangeRings)
            assertTrue(vp22.showBlueLocationDot)
            assertEquals(WidgetFeedMode.LIVE, vp22.feedMode)
            assertFalse(vp22.isFetchingSingleFrame)

            val frame11 = File(dsDir, "frame_11.png").apply { writeText("png") }
            WidgetViewportStore.deleteWidgetStateFromDataStore(dataStore, frame11, 11)
            assertFalse(frame11.exists())

            val reset11 = WidgetViewportStore.getFromDataStore(dataStore, 11)
            assertTrue(reset11.showRangeRings)
            assertEquals(WidgetFeedMode.LIVE, reset11.feedMode)
            assertFalse(reset11.isFetchingSingleFrame)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun singleFrameFetchToken_staleTokenDoesNotClearNewerFetch() {
        WidgetSnapshotWorker.clearSingleFrameFetchTokensForTest()
        val widgetId = 77
        try {
            WidgetSnapshotWorker.registerSingleFrameFetchToken(widgetId, "token-old")
            // A newer tap replaces the active token
            WidgetSnapshotWorker.registerSingleFrameFetchToken(widgetId, "token-new")

            // Stale worker finishing must NOT clear the active fetch state
            assertFalse(WidgetSnapshotWorker.consumeIfMatchingFetchToken(widgetId, "token-old"))

            // Matching worker finishing DOES clear it, and only once
            assertTrue(WidgetSnapshotWorker.consumeIfMatchingFetchToken(widgetId, "token-new"))
            assertFalse(WidgetSnapshotWorker.consumeIfMatchingFetchToken(widgetId, "token-new"))
        } finally {
            WidgetSnapshotWorker.clearSingleFrameFetchTokensForTest()
        }
    }

    @Test
    fun singleFrameFetchToken_matchingTokenClearsOnlyItsWidget() {
        WidgetSnapshotWorker.clearSingleFrameFetchTokensForTest()
        try {
            WidgetSnapshotWorker.registerSingleFrameFetchToken(1, "token-1")
            WidgetSnapshotWorker.registerSingleFrameFetchToken(2, "token-2")

            assertTrue(WidgetSnapshotWorker.consumeIfMatchingFetchToken(1, "token-1"))
            // Sibling widget token remains intact
            assertFalse(WidgetSnapshotWorker.consumeIfMatchingFetchToken(2, "token-1"))
            assertTrue(WidgetSnapshotWorker.consumeIfMatchingFetchToken(2, "token-2"))
        } finally {
            WidgetSnapshotWorker.clearSingleFrameFetchTokensForTest()
        }
    }

    @Test
    fun singleFrameFetchToken_nullOrBlankFallsBackGracefully() {
        WidgetSnapshotWorker.clearSingleFrameFetchTokensForTest()
        try {
            assertTrue(WidgetSnapshotWorker.consumeIfMatchingFetchToken(99, null))
            assertTrue(WidgetSnapshotWorker.consumeIfMatchingFetchToken(99, ""))
            assertTrue(WidgetSnapshotWorker.consumeIfMatchingFetchToken(99, "   "))
        } finally {
            WidgetSnapshotWorker.clearSingleFrameFetchTokensForTest()
        }
    }

    @Test
    fun singleFrameFetchToken_nullOrBlankDoesNotClobberActiveToken() {
        WidgetSnapshotWorker.clearSingleFrameFetchTokensForTest()
        val widgetId = 100
        try {
            WidgetSnapshotWorker.registerSingleFrameFetchToken(widgetId, "token-active")

            assertFalse(WidgetSnapshotWorker.consumeIfMatchingFetchToken(widgetId, null))
            assertFalse(WidgetSnapshotWorker.consumeIfMatchingFetchToken(widgetId, ""))
            assertFalse(WidgetSnapshotWorker.consumeIfMatchingFetchToken(widgetId, "   "))

            // Active token must remain intact until its owning worker consumes it
            assertTrue(WidgetSnapshotWorker.consumeIfMatchingFetchToken(widgetId, "token-active"))
            // Once cleared, a tokenless call is allowed again
            assertTrue(WidgetSnapshotWorker.consumeIfMatchingFetchToken(widgetId, null))
        } finally {
            WidgetSnapshotWorker.clearSingleFrameFetchTokensForTest()
        }
    }
}
