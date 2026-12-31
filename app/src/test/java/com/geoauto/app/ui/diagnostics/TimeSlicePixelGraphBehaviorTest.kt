package com.geoauto.app.ui.diagnostics

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.down
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.moveTo
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.up
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.geoauto.app.temporal.SliceErrorCategory
import com.geoauto.app.temporal.TimeSliceDiagnostic
import com.geoauto.app.temporal.TimeSliceHealthUiState
import com.geoauto.app.temporal.TimeSliceStatus
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class TimeSlicePixelGraphBehaviorTest {

    private val registerTestActivityRule = object : ExternalResource() {
        override fun before() {
            val app = RuntimeEnvironment.getApplication()
            val component = ComponentName(app, ComponentActivity::class.java)
            val shadowPm = Shadows.shadowOf(app.packageManager)
            shadowPm.addActivityIfNotPresent(component)
            shadowPm.addIntentFilterForActivity(
                component,
                IntentFilter(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                },
            )
        }
    }

    val composeRule = createComposeRule()

    @get:Rule
    val ruleChain: RuleChain = RuleChain.outerRule(registerTestActivityRule).around(composeRule)

    private val baseEpochMs = 1_766_850_000_000L

    private fun buildSlice(
        index: Int,
        total: Int,
        status: TimeSliceStatus,
        loadedTiles: Int = 12,
        totalTiles: Int = 12,
        failedTiles: Int = 0,
        cachedTiles: Int = 0,
        loadDurationMs: Long? = 320L,
        errorCategory: SliceErrorCategory? = null,
    ): TimeSliceDiagnostic {
        val minutesAgo = (total - 1 - index) * 5
        val relative = if (minutesAgo == 0) "Now" else "-${minutesAgo}m"
        val hour = 14 + (index * 5) / 60
        val min = (index * 5) % 60
        return TimeSliceDiagnostic(
            epochMillis = baseEpochMs + index * 300_000L,
            relativeLabel = relative,
            utcWindowLabel = "${"%02d".format(hour)}:${"%02d".format(min)} UTC",
            status = status,
            loadedTiles = loadedTiles,
            totalTiles = totalTiles,
            failedTiles = failedTiles,
            cachedTiles = cachedTiles,
            loadDurationMs = loadDurationMs,
            errorCategory = errorCategory,
        )
    }

    private fun build72SliceHistory(): List<TimeSliceDiagnostic> = List(72) { idx ->
        when (idx) {
            10 -> buildSlice(
                idx, 72, TimeSliceStatus.GAP_FAILED,
                loadedTiles = 0, failedTiles = 12, loadDurationMs = null,
                errorCategory = SliceErrorCategory.RATE_LIMITED_429,
            )
            24 -> buildSlice(
                idx, 72, TimeSliceStatus.PARTIAL,
                loadedTiles = 7, failedTiles = 5, loadDurationMs = 950L,
                errorCategory = SliceErrorCategory.TIMEOUT,
            )
            40 -> buildSlice(
                idx, 72, TimeSliceStatus.LOADING,
                loadedTiles = 5, loadDurationMs = null,
            )
            55 -> buildSlice(
                idx, 72, TimeSliceStatus.QUEUED,
                loadedTiles = 0, loadDurationMs = null,
            )
            68 -> buildSlice(
                idx, 72, TimeSliceStatus.GAP_FAILED,
                loadedTiles = 0, failedTiles = 12, loadDurationMs = 1500L,
                errorCategory = null,
            )
            else -> buildSlice(
                idx, 72, TimeSliceStatus.READY,
                loadedTiles = 12, cachedTiles = if (idx % 2 == 0) 12 else 0,
            )
        }
    }

    @Test
    fun mapXToSliceIndex_handlesEdgeCountsWidthsAndBounds() {
        assertEquals(0, mapXToSliceIndex(x = 50f, totalWidth = 100f, sliceCount = 0))
        assertEquals(0, mapXToSliceIndex(x = 50f, totalWidth = 100f, sliceCount = 1))
        assertEquals(0, mapXToSliceIndex(x = 50f, totalWidth = 0f, sliceCount = 6))
        assertEquals(0, mapXToSliceIndex(x = 50f, totalWidth = -10f, sliceCount = 6))

        assertEquals(0, mapXToSliceIndex(x = -25f, totalWidth = 300f, sliceCount = 6))
        assertEquals(0, mapXToSliceIndex(x = 0f, totalWidth = 300f, sliceCount = 6))
        assertEquals(2, mapXToSliceIndex(x = 125f, totalWidth = 300f, sliceCount = 6))
        assertEquals(5, mapXToSliceIndex(x = 300f, totalWidth = 300f, sliceCount = 6))
        assertEquals(5, mapXToSliceIndex(x = 500f, totalWidth = 300f, sliceCount = 6))

        assertEquals(36, mapXToSliceIndex(x = 360f, totalWidth = 720f, sliceCount = 72))
        assertEquals(71, mapXToSliceIndex(x = 719.9f, totalWidth = 720f, sliceCount = 72))
    }

    @Test
    fun activeWindowAndHistoryStrips_emptyAndSingleSlice_renderCleanly() {
        val single = listOf(buildSlice(0, 1, TimeSliceStatus.READY, cachedTiles = 12))
        var selectedFromActive = -1
        var selectedFromHistory = -1

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                val colors = TimeSliceHealthPalette.NightHud
                Column {
                    // Empty strips return early without crashing
                    ActiveWindowSliceStrip(
                        slices = emptyList(),
                        selectedIndex = 0,
                        activePlaybackIndex = 0,
                        colors = colors,
                        onSelectSlice = { selectedFromActive = it },
                    )
                    HistoryPixelCellStrip(
                        slices = emptyList(),
                        selectedIndex = 0,
                        activePlaybackIndex = 0,
                        colors = colors,
                        onSelectSlice = { selectedFromHistory = it },
                    )
                    // Single slice strips render cleanly
                    Box(modifier = Modifier.width(320.dp)) {
                        ActiveWindowSliceStrip(
                            slices = single,
                            selectedIndex = 0,
                            activePlaybackIndex = 0,
                            colors = colors,
                            onSelectSlice = { selectedFromActive = it },
                        )
                    }
                    Box(modifier = Modifier.width(320.dp)) {
                        HistoryPixelCellStrip(
                            slices = single,
                            selectedIndex = 0,
                            activePlaybackIndex = 0,
                            colors = colors,
                            onSelectSlice = { selectedFromHistory = it },
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Active window: 1 slices, 1 ready, 0 loading, 0 gaps")
            .assertIsDisplayed()
            .performTouchInput { click(center) }
        assertEquals(0, selectedFromActive)

        composeRule.onNodeWithContentDescription("6-hour scan history: 1 slices, 1 ready, 0 loading, 0 gaps")
            .assertIsDisplayed()
            .performTouchInput { click(center) }
        assertEquals(0, selectedFromHistory)
    }

    @Test
    fun activeWindowSliceStrip_tapAndDragAndNarrowCellFallbackAndRtlLayout() {
        val sixSlices = listOf(
            buildSlice(0, 6, TimeSliceStatus.READY),
            buildSlice(1, 6, TimeSliceStatus.LOADING, loadedTiles = 4),
            buildSlice(2, 6, TimeSliceStatus.PARTIAL, loadedTiles = 6, failedTiles = 6),
            buildSlice(3, 6, TimeSliceStatus.GAP_FAILED, loadedTiles = 0, failedTiles = 12),
            buildSlice(4, 6, TimeSliceStatus.QUEUED, loadedTiles = 0),
            buildSlice(5, 6, TimeSliceStatus.READY),
        )
        val selections = mutableListOf<Int>()
        var selectedIdx by mutableIntStateOf(0)

        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                GeoSweepTheme(ThemeMode.DAYLIGHT) {
                    Box(modifier = Modifier.width(320.dp)) {
                        ActiveWindowSliceStrip(
                            slices = sixSlices,
                            selectedIndex = selectedIdx,
                            activePlaybackIndex = 5,
                            colors = TimeSliceHealthPalette.Daylight,
                            onSelectSlice = {
                                selectedIdx = it
                                selections.add(it)
                            },
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val summary = "Active window: 6 slices, 2 ready, 1 loading, 2 gaps"
        composeRule.onNodeWithContentDescription(summary).assertIsDisplayed()
        // <= 8 slices shows all relative labels
        composeRule.onNodeWithText("-25m").assertIsDisplayed()
        composeRule.onNodeWithText("Now").assertIsDisplayed()

        // Tap near right edge selects last slice (index 5)
        composeRule.onNodeWithContentDescription(summary).performTouchInput {
            click(Offset(width * 0.95f, centerY))
        }
        assertEquals(5, selectedIdx)

        // Horizontal drag across the strip emits multiple slice indices
        selections.clear()
        composeRule.onNodeWithContentDescription(summary).performTouchInput {
            swipeRight(startX = width * 0.05f, endX = width * 0.95f)
        }
        assertTrue("Expected drag selection callbacks, got $selections", selections.isNotEmpty())
        assertEquals(5, selections.last())
    }

    @Test
    fun activeWindowSliceStrip_moreThan10SlicesNarrowWidth_usesAnchorLabelsAndSolidGapFill() {
        val twelveSlices = List(12) { idx ->
            buildSlice(
                idx, 12,
                status = if (idx == 4) TimeSliceStatus.GAP_FAILED else TimeSliceStatus.READY,
                loadedTiles = if (idx == 4) 0 else 12,
                failedTiles = if (idx == 4) 12 else 0,
            )
        }

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                // Narrow container forces cellWidth < 22f for 12 slices -> solid red bar fallback
                Box(modifier = Modifier.width(120.dp)) {
                    ActiveWindowSliceStrip(
                        slices = twelveSlices,
                        selectedIndex = 4,
                        activePlaybackIndex = 11,
                        colors = TimeSliceHealthPalette.NightHud,
                        onSelectSlice = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Active window: 12 slices, 11 ready, 0 loading, 1 gaps")
            .assertIsDisplayed()
        // > 8 slices renders 3 anchor labels: first, mid, last
        composeRule.onNodeWithText("-55m").assertIsDisplayed()
        composeRule.onNodeWithText("-25m").assertIsDisplayed()
        composeRule.onNodeWithText("Now").assertIsDisplayed()
    }

    @Test
    fun historyPixelCellStrip_72Slices_rendersHourlyTicksAndDispatchesTapAndDrag() {
        val history72 = build72SliceHistory()
        val selectedIndices = mutableListOf<Int>()
        var currentSelected by mutableIntStateOf(10)

        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                    Box(modifier = Modifier.width(360.dp)) {
                        HistoryPixelCellStrip(
                            slices = history72,
                            selectedIndex = currentSelected,
                            activePlaybackIndex = 71,
                            colors = TimeSliceHealthPalette.NightHud,
                            onSelectSlice = {
                                currentSelected = it
                                selectedIndices.add(it)
                            },
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        // 72 slices: 67 ready, 1 loading, 3 gaps (2 GAP_FAILED + 1 PARTIAL), 1 queued
        val desc = "6-hour scan history: 72 slices, 67 ready, 1 loading, 3 gaps"
        composeRule.onNodeWithContentDescription(desc).assertIsDisplayed()

        // >= 60 slices renders hourly ticks
        for (tick in listOf("-6h", "-5h", "-4h", "-3h", "-2h", "-1h", "Now")) {
            composeRule.onNodeWithText(tick).assertIsDisplayed()
        }

        // Tap left edge -> slice 0
        composeRule.onNodeWithContentDescription(desc).performTouchInput {
            click(Offset(width * 0.01f, centerY))
        }
        assertEquals(0, currentSelected)

        // Drag right across graph -> ends near 71
        selectedIndices.clear()
        composeRule.onNodeWithContentDescription(desc).performTouchInput {
            swipeRight(startX = width * 0.05f, endX = width * 0.98f)
        }
        assertTrue(selectedIndices.isNotEmpty())
        assertTrue("Expected drag to advance toward recent slices, last=${selectedIndices.last()}", selectedIndices.last() >= 60)
    }

    @Test
    fun timeSliceHealthCard_emptyAndStaleAndKpiBranchesAndInspectorStatuses() {
        var cardState by mutableStateOf(
            TimeSliceHealthUiState(
                layerTitle = "NEXRAD Base Reflectivity",
                cadenceMinutes = 5,
                statusPillLabel = "STALE -15m",
                isStale = true,
            ),
        )
        var darkHud by mutableStateOf(true)
        val retriedSlices = mutableListOf<TimeSliceDiagnostic>()
        var retryAllCount = 0

        composeRule.setContent {
            GeoSweepTheme(if (darkHud) ThemeMode.NIGHT_HUD else ThemeMode.DAYLIGHT) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    TimeSliceHealthCard(
                        state = cardState,
                        onRetrySlice = { retriedSlices.add(it) },
                        onRetryAllGaps = { retryAllCount++ },
                        isDarkHud = darkHud,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Empty state + Stale pill
        composeRule.onNodeWithText("Radar Time-Slice Health").assertIsDisplayed()
        composeRule.onNodeWithText("STALE -15m").assertIsDisplayed()
        composeRule.onNodeWithText("No active temporal radar layer").assertIsDisplayed()

        // All READY (100% coverage >= 85%, cached vs live, no gaps -> no Retry Gaps button)
        val allReady = listOf(
            buildSlice(0, 2, TimeSliceStatus.READY, cachedTiles = 12, loadDurationMs = 150L),
            buildSlice(1, 2, TimeSliceStatus.READY, cachedTiles = 0, loadDurationMs = 300L),
        )
        cardState = TimeSliceHealthUiState(
            layerTitle = "IEM N0Q",
            cadenceMinutes = 5,
            statusPillLabel = "LIVE",
            isStale = false,
            activeWindowSlices = allReady,
            history6hSlices = allReady,
            activePlaybackEpochMillis = allReady.last().epochMillis,
            averageLoadSeconds = null,
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithText("100%").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("—").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Status: All viewport tiles loaded").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Retry").assertDoesNotExist()

        // Tap first slice in active window -> cached READY status
        composeRule.onNodeWithContentDescription("Active window: 2 slices, 2 ready, 0 loading, 0 gaps")
            .performScrollTo()
            .performTouchInput { click(Offset(width * 0.1f, centerY)) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Status: All tiles cached on device").performScrollTo().assertIsDisplayed()

        // Medium coverage (50%) + QUEUED, LOADING, PARTIAL (429), GAP_FAILED (null error) in Daylight
        darkHud = false
        val mixedSlices = listOf(
            buildSlice(0, 4, TimeSliceStatus.QUEUED, loadedTiles = 0, loadDurationMs = null),
            buildSlice(1, 4, TimeSliceStatus.LOADING, loadedTiles = 6, loadDurationMs = null),
            buildSlice(
                2, 4, TimeSliceStatus.PARTIAL,
                loadedTiles = 8, failedTiles = 4, loadDurationMs = 620L,
                errorCategory = SliceErrorCategory.RATE_LIMITED_429,
            ),
            buildSlice(
                3, 4, TimeSliceStatus.GAP_FAILED,
                loadedTiles = 0, failedTiles = 12, loadDurationMs = null,
                errorCategory = null,
            ),
        )
        cardState = TimeSliceHealthUiState(
            layerTitle = "IEM N0Q",
            cadenceMinutes = 5,
            statusPillLabel = "LIVE",
            isStale = false,
            activeWindowSlices = emptyList(), // exercises history-only branch
            history6hSlices = mixedSlices,
            activePlaybackEpochMillis = mixedSlices[1].epochMillis,
            averageLoadSeconds = 0.62f,
        )
        composeRule.waitForIdle()

        // 0% coverage (< 50% red branch), 0.62 s avg load, default selection is latest gap (index 3)
        composeRule.onNodeWithText("0%").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("0.62 s").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Status: Incomplete radar scan").performScrollTo().assertIsDisplayed()

        // Retry single gap slice + Retry Gaps (2)
        composeRule.onNodeWithContentDescription("Retry failed tiles for Now").performScrollTo().performClick()
        assertEquals(1, retriedSlices.size)
        assertEquals(TimeSliceStatus.GAP_FAILED, retriedSlices.last().status)

        composeRule.onNodeWithText("Retry Gaps (2)").performScrollTo().performClick()
        assertEquals(1, retryAllCount)

        // Tap history strip to inspect QUEUED (idx 0), LOADING (idx 1), PARTIAL 429 (idx 2)
        val historyDesc = "6-hour scan history: 4 slices, 0 ready, 1 loading, 2 gaps"
        composeRule.onNodeWithContentDescription(historyDesc)
            .performScrollTo()
            .performTouchInput { click(Offset(width * 0.1f, centerY)) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Status: Not yet requested for current viewport").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Retry").performScrollTo().performClick()
        assertEquals(TimeSliceStatus.QUEUED, retriedSlices.last().status)

        composeRule.onNodeWithContentDescription(historyDesc)
            .performScrollTo()
            .performTouchInput { click(Offset(width * 0.37f, centerY)) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Status: Fetching viewport tiles…").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Retry").assertDoesNotExist()

        composeRule.onNodeWithContentDescription(historyDesc)
            .performScrollTo()
            .performTouchInput { click(Offset(width * 0.62f, centerY)) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Status: HTTP 429 rate-limited (4 tiles missing)").performScrollTo().assertIsDisplayed()

        // 50% coverage branch (2 ready of 4)
        cardState = cardState.copy(
            activeWindowSlices = listOf(
                buildSlice(0, 2, TimeSliceStatus.READY),
                buildSlice(1, 2, TimeSliceStatus.GAP_FAILED, loadedTiles = 0, failedTiles = 12),
            ),
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("50%").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun deferredOverloads_updateSelectionAndPlayheadWithoutRecompositionAcrossBothThemes() {
        val active12 = listOf(
            buildSlice(0, 12, TimeSliceStatus.LOADING, loadedTiles = 1, totalTiles = 12), // < 0.18f clamped
            buildSlice(1, 12, TimeSliceStatus.PARTIAL, loadedTiles = 1, totalTiles = 12, failedTiles = 11), // < 0.35f clamped
            buildSlice(2, 12, TimeSliceStatus.PARTIAL, loadedTiles = 12, totalTiles = 12), // > 0.92f clamped
            buildSlice(3, 12, TimeSliceStatus.GAP_FAILED, loadedTiles = 0, failedTiles = 12),
            buildSlice(4, 12, TimeSliceStatus.QUEUED, loadedTiles = 0),
            buildSlice(5, 12, TimeSliceStatus.LOADING, loadedTiles = 0, totalTiles = 0), // 0 totalTiles
            buildSlice(6, 12, TimeSliceStatus.READY),
            buildSlice(7, 12, TimeSliceStatus.READY),
            buildSlice(8, 12, TimeSliceStatus.READY),
            buildSlice(9, 12, TimeSliceStatus.READY),
            buildSlice(10, 12, TimeSliceStatus.READY),
            buildSlice(11, 12, TimeSliceStatus.READY),
        )
        val history48 = List(48) { idx ->
            when (idx) {
                0 -> buildSlice(idx, 48, TimeSliceStatus.QUEUED, loadedTiles = 0)
                12 -> buildSlice(idx, 48, TimeSliceStatus.LOADING, loadedTiles = 3)
                24 -> buildSlice(idx, 48, TimeSliceStatus.PARTIAL, loadedTiles = 6, failedTiles = 6)
                36 -> buildSlice(idx, 48, TimeSliceStatus.GAP_FAILED, loadedTiles = 0, failedTiles = 12)
                else -> buildSlice(idx, 48, TimeSliceStatus.READY)
            }
        }

        var selectedActive by mutableIntStateOf(-1)
        var playbackActive by mutableIntStateOf(-1)
        var selectedHistory by mutableIntStateOf(-1)
        var playbackHistory by mutableIntStateOf(-1)
        var darkHud by mutableStateOf(true)

        composeRule.setContent {
            val colors = TimeSliceHealthPalette.current(darkHud)
            GeoSweepTheme(if (darkHud) ThemeMode.NIGHT_HUD else ThemeMode.DAYLIGHT) {
                Column(modifier = Modifier.width(360.dp)) {
                    ActiveWindowSliceStrip(
                        slices = active12,
                        selectedIndexProvider = { selectedActive },
                        activePlaybackIndexProvider = { playbackActive },
                        colors = colors,
                        onSelectSlice = { selectedActive = it },
                    )
                    HistoryPixelCellStrip(
                        slices = history48,
                        selectedIndexProvider = { selectedHistory },
                        activePlaybackIndexProvider = { playbackHistory },
                        colors = colors,
                        barHeight = 44.dp,
                        onSelectSlice = { selectedHistory = it },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Update deferred providers and switch theme
        selectedActive = 3
        playbackActive = 11
        selectedHistory = 24
        playbackHistory = 47
        darkHud = false
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Active window: 12 slices, 6 ready, 2 loading, 3 gaps")
            .assertIsDisplayed()
            .performTouchInput { click(Offset(width * 0.5f, centerY)) }
        assertTrue(selectedActive in 5..6)

        composeRule.onNodeWithContentDescription("6-hour scan history: 48 slices, 44 ready, 1 loading, 2 gaps")
            .assertIsDisplayed()
            .performTouchInput { click(Offset(width * 0.1f, centerY)) }
        assertTrue(selectedHistory in 0..8)
    }

    @Test
    fun activeAndHistoryStrips_scrubLeftwardOutOfBoundsAndNarrow1dp_andVerifyLtrOrderUnderRtl() {
        val eightSlices = List(8) { idx ->
            buildSlice(
                idx,
                8,
                status = when (idx) {
                    2 -> TimeSliceStatus.GAP_FAILED
                    5 -> TimeSliceStatus.PARTIAL
                    else -> TimeSliceStatus.READY
                },
            )
        }
        val history59 = List(59) { idx ->
            if (idx == 15) buildSlice(idx, 59, TimeSliceStatus.GAP_FAILED, loadedTiles = 0, failedTiles = 12)
            else buildSlice(idx, 59, TimeSliceStatus.READY)
        }
        val activeSelections = mutableListOf<Int>()
        val historySelections = mutableListOf<Int>()

        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                    Column {
                        Box(modifier = Modifier.width(320.dp)) {
                            ActiveWindowSliceStrip(
                                slices = eightSlices,
                                selectedIndex = 0,
                                activePlaybackIndex = 7,
                                colors = TimeSliceHealthPalette.NightHud,
                                onSelectSlice = { activeSelections.add(it) },
                            )
                        }
                        Box(modifier = Modifier.width(320.dp)) {
                            HistoryPixelCellStrip(
                                slices = history59,
                                selectedIndex = 15,
                                activePlaybackIndex = 58,
                                colors = TimeSliceHealthPalette.NightHud,
                                onSelectSlice = { historySelections.add(it) },
                            )
                        }
                        // Extremely narrow 1.dp container exercises minimum cellWidth & innerWidth clamping
                        Box(modifier = Modifier.width(1.dp)) {
                            ActiveWindowSliceStrip(
                                slices = eightSlices,
                                selectedIndex = 0,
                                activePlaybackIndex = 1,
                                colors = TimeSliceHealthPalette.Daylight,
                                onSelectSlice = {},
                            )
                        }
                        Box(modifier = Modifier.width(1.dp)) {
                            HistoryPixelCellStrip(
                                slices = eightSlices,
                                selectedIndex = 0,
                                activePlaybackIndex = 1,
                                colors = TimeSliceHealthPalette.Daylight,
                                onSelectSlice = {},
                            )
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()

        // Chronological LTR override keeps -35m physically left of Now even under RTL locale
        val firstBounds = composeRule.onAllNodesWithText("-35m")[0].fetchSemanticsNode().boundsInRoot
        val lastBounds = composeRule.onAllNodesWithText("Now")[0].fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Expected chronological LTR order (-35m left=${firstBounds.left} < Now left=${lastBounds.left})",
            firstBounds.left < lastBounds.left,
        )

        // Multi-step scrub: right -> left -> negative X -> beyond width
        val activeDesc = "Active window: 8 slices, 6 ready, 0 loading, 2 gaps"
        composeRule.onAllNodesWithContentDescription(activeDesc)[0].performTouchInput {
            down(Offset(width * 0.90f, centerY))
            moveTo(Offset(width * 0.50f, centerY))
            moveTo(Offset(-25f, centerY))
            moveTo(Offset(width + 25f, centerY))
            up()
        }
        assertTrue(activeSelections.contains(0))
        assertTrue(activeSelections.contains(7))

        // History 59 slices (< 60) shows 3 anchor labels and scrubs leftward to 0
        val historyDesc = "6-hour scan history: 59 slices, 58 ready, 0 loading, 1 gaps"
        composeRule.onNodeWithContentDescription(historyDesc).performTouchInput {
            down(Offset(width * 0.90f, centerY))
            moveTo(Offset(width * 0.40f, centerY))
            moveTo(Offset(-15f, centerY))
            up()
        }
        assert(historySelections.contains(0))
    }

    @Test
    fun activeWindowSliceStrip_tenSlicesBoundary_clampsWarningTriangleMinSizeAndDirectModifier() {
        val tenSlices = List(10) { idx ->
            when (idx) {
                2 -> buildSlice(idx, 10, TimeSliceStatus.GAP_FAILED, loadedTiles = 0, failedTiles = 12)
                4 -> buildSlice(idx, 10, TimeSliceStatus.LOADING, loadedTiles = 12, totalTiles = 12)
                else -> buildSlice(idx, 10, TimeSliceStatus.READY)
            }
        }
        var selectedIdx by mutableIntStateOf(0)
        val selections = mutableListOf<Int>()

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                // Direct modifier on strip + 290.dp width with 10 slices -> cellWidth=22.7f (>= 22f, 22.7*0.42 < 10f)
                ActiveWindowSliceStrip(
                    slices = tenSlices,
                    selectedIndex = selectedIdx,
                    activePlaybackIndex = 9,
                    colors = TimeSliceHealthPalette.NightHud,
                    onSelectSlice = {
                        selectedIdx = it
                        selections.add(it)
                    },
                    modifier = Modifier.width(290.dp),
                )
            }
        }
        composeRule.waitForIdle()

        val summary = "Active window: 10 slices, 8 ready, 1 loading, 1 gaps"
        composeRule.onNodeWithContentDescription(summary).assertIsDisplayed()
        // 10 slices uses > 8 anchor labels (first, mid[5], last) while keeping <= 10 wide cell gaps
        composeRule.onNodeWithText("-45m").assertIsDisplayed()
        composeRule.onNodeWithText("-20m").assertIsDisplayed()
        composeRule.onNodeWithText("Now").assertIsDisplayed()
        composeRule.onNodeWithText("-40m").assertDoesNotExist()

        composeRule.onNodeWithContentDescription(summary).performTouchInput {
            click(Offset(width * 0.96f, centerY))
        }
        assertEquals(9, selectedIdx)

        selections.clear()
        composeRule.onNodeWithContentDescription(summary).performTouchInput {
            swipeRight(startX = width * 0.04f, endX = width * 0.96f)
        }
        assertTrue("Expected drag callbacks across 10-slice strip", selections.isNotEmpty())
        assertEquals(9, selections.last())
    }

    @Test
    fun historyPixelCellStrip_clampsMinFillHeightAndProgressBoundsAnd60SliceBoundaryWithDeferredDrag() {
        val sixtySlices = List(60) { idx ->
            when (idx) {
                5 -> buildSlice(idx, 60, TimeSliceStatus.LOADING, loadedTiles = 1, totalTiles = 12) // < 0.20f
                10 -> buildSlice(idx, 60, TimeSliceStatus.LOADING, loadedTiles = 12, totalTiles = 12) // 1.0f
                15 -> buildSlice(idx, 60, TimeSliceStatus.PARTIAL, loadedTiles = 1, totalTiles = 12, failedTiles = 11) // < 0.40f
                20 -> buildSlice(idx, 60, TimeSliceStatus.PARTIAL, loadedTiles = 12, totalTiles = 12) // > 0.92f
                25 -> buildSlice(idx, 60, TimeSliceStatus.QUEUED, loadedTiles = 0)
                30 -> buildSlice(idx, 60, TimeSliceStatus.GAP_FAILED, loadedTiles = 0, failedTiles = 12)
                else -> buildSlice(idx, 60, TimeSliceStatus.READY)
            }
        }
        var selectedIdx by mutableIntStateOf(5)
        var playbackIdx by mutableIntStateOf(59)
        val dragSelections = mutableListOf<Int>()

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                // barHeight = 6.dp forces QUEUED (6 * 0.14 = 0.84f < 2f) into coerceAtLeast(2f)
                HistoryPixelCellStrip(
                    slices = sixtySlices,
                    selectedIndexProvider = { selectedIdx },
                    activePlaybackIndexProvider = { playbackIdx },
                    colors = TimeSliceHealthPalette.Daylight,
                    barHeight = 6.dp,
                    onSelectSlice = {
                        selectedIdx = it
                        playbackIdx = it
                        dragSelections.add(it)
                    },
                    modifier = Modifier.width(360.dp),
                )
            }
        }
        composeRule.waitForIdle()

        val summary = "6-hour scan history: 60 slices, 54 ready, 2 loading, 3 gaps"
        composeRule.onNodeWithContentDescription(summary).assertIsDisplayed()
        for (tick in listOf("-6h", "-5h", "-4h", "-3h", "-2h", "-1h", "Now")) {
            composeRule.onNodeWithText(tick).assertIsDisplayed()
        }

        composeRule.onNodeWithContentDescription(summary).performTouchInput {
            down(Offset(width * 0.02f, centerY))
            moveTo(Offset(width * 0.50f, centerY))
            moveTo(Offset(width * 0.98f, centerY))
            up()
        }
        assertTrue("Expected drag callbacks on deferred 60-slice strip", dragSelections.isNotEmpty())
        assertTrue("Expected final dragged index near end, got $selectedIdx", selectedIdx >= 50)
    }

    @Test
    fun strips_dynamicSliceListResize_updatesAccessibilityAndPointerInputAndEmptyReturn() {
        var activeSlices by mutableStateOf(List(12) { idx -> buildSlice(idx, 12, TimeSliceStatus.READY) })
        var historySlices by mutableStateOf(List(14) { idx -> buildSlice(idx, 14, TimeSliceStatus.READY) })
        var selectedActive = -1
        var selectedHistory = -1

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Column(modifier = Modifier.width(320.dp)) {
                    ActiveWindowSliceStrip(
                        slices = activeSlices,
                        selectedIndex = 0,
                        activePlaybackIndex = 0,
                        colors = TimeSliceHealthPalette.NightHud,
                        onSelectSlice = { selectedActive = it },
                    )
                    HistoryPixelCellStrip(
                        slices = historySlices,
                        selectedIndex = 0,
                        activePlaybackIndex = 0,
                        colors = TimeSliceHealthPalette.NightHud,
                        onSelectSlice = { selectedHistory = it },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Active window: 12 slices, 12 ready, 0 loading, 0 gaps")
            .assertIsDisplayed()
        composeRule.onNodeWithContentDescription("6-hour scan history: 14 slices, 14 ready, 0 loading, 0 gaps")
            .assertIsDisplayed()
        composeRule.onNodeWithText("-65m").assertIsDisplayed()

        // Resize active to 6 (<= 8 -> all labels) and history to 60 (>= 60 -> hourly labels)
        activeSlices = List(6) { idx -> buildSlice(idx, 6, TimeSliceStatus.READY) }
        historySlices = List(60) { idx -> buildSlice(idx, 60, TimeSliceStatus.READY) }
        composeRule.waitForIdle()

        val active6Desc = "Active window: 6 slices, 6 ready, 0 loading, 0 gaps"
        val history60Desc = "6-hour scan history: 60 slices, 60 ready, 0 loading, 0 gaps"
        composeRule.onNodeWithContentDescription(active6Desc).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(history60Desc).assertIsDisplayed()
        composeRule.onNodeWithText("-20m").assertIsDisplayed()
        composeRule.onNodeWithText("-6h").assertIsDisplayed()

        // Verify pointerInput(slices.size) re-keyed to the new slice counts
        composeRule.onNodeWithContentDescription(active6Desc).performTouchInput {
            click(Offset(width * 0.95f, centerY))
        }
        assertEquals(5, selectedActive)

        composeRule.onNodeWithContentDescription(history60Desc).performTouchInput {
            click(Offset(width * 0.99f, centerY))
        }
        assertEquals(59, selectedHistory)

        // Transition both strips to emptyList() -> early return removes Canvas nodes
        activeSlices = emptyList()
        historySlices = emptyList()
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(active6Desc).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(history60Desc).assertDoesNotExist()
    }
}
