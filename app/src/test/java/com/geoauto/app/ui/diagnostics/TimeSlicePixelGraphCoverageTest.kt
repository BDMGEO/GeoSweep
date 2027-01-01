package com.geoauto.app.ui.diagnostics

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import com.geoauto.app.temporal.SliceErrorCategory
import com.geoauto.app.temporal.TimeSliceDiagnostic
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
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TimeSlicePixelGraphCoverageTest {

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
            errorCategory = errorCategory,
        )
    }

    private fun renderComposeFrame(hostView: View): Bitmap {
        composeRule.waitForIdle()
        lateinit var bitmap: Bitmap
        composeRule.runOnUiThread {
            val width = hostView.width.coerceAtLeast(1)
            val height = hostView.height.coerceAtLeast(1)
            bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            hostView.draw(Canvas(bitmap))
        }
        return bitmap
    }

    private fun countNonTransparentPixels(bitmap: Bitmap): Int {
        var count = 0
        for (y in 0 until bitmap.height) {
            for (x in 0 until bitmap.width) {
                if ((bitmap.getPixel(x, y) ushr 24) != 0) count++
            }
        }
        return count
    }

    private fun countDifferentPixels(first: Bitmap, second: Bitmap): Int {
        val width = minOf(first.width, second.width)
        val height = minOf(first.height, second.height)
        var diff = 0
        for (y in 0 until height) {
            for (x in 0 until width) {
                if (first.getPixel(x, y) != second.getPixel(x, y)) diff++
            }
        }
        return diff
    }

    @Test
    fun activeWindowSliceStrip_drawsAllStatusesWarningTriangleSelectionAndPlayhead() {
        val slices = listOf(
            buildSlice(0, 6, TimeSliceStatus.READY),
            buildSlice(1, 6, TimeSliceStatus.LOADING, loadedTiles = 1, totalTiles = 12),
            buildSlice(2, 6, TimeSliceStatus.PARTIAL, loadedTiles = 1, totalTiles = 12, failedTiles = 11),
            buildSlice(
                3, 6, TimeSliceStatus.GAP_FAILED,
                loadedTiles = 0, failedTiles = 12, errorCategory = SliceErrorCategory.RATE_LIMITED_429,
            ),
            buildSlice(4, 6, TimeSliceStatus.QUEUED, loadedTiles = 0),
            buildSlice(5, 6, TimeSliceStatus.PARTIAL, loadedTiles = 12, totalTiles = 12),
        )
        var selectedIdx by mutableIntStateOf(0)
        var playbackIdx by mutableIntStateOf(5)
        var darkHud by mutableStateOf(true)
        var hostView: View? = null

        composeRule.setContent {
            hostView = LocalView.current
            GeoSweepTheme(if (darkHud) ThemeMode.NIGHT_HUD else ThemeMode.DAYLIGHT) {
                Box(modifier = Modifier.width(360.dp)) {
                    ActiveWindowSliceStrip(
                        slices = slices,
                        selectedIndexProvider = { selectedIdx },
                        activePlaybackIndexProvider = { playbackIdx },
                        colors = TimeSliceHealthPalette.current(darkHud),
                        onSelectSlice = { selectedIdx = it },
                    )
                }
            }
        }

        val initialBitmap = renderComposeFrame(hostView!!)
        assertTrue(
            "Expected ActiveWindowSliceStrip canvas to draw visible pixels",
            countNonTransparentPixels(initialBitmap) > 0,
        )

        selectedIdx = 3
        playbackIdx = 2
        val movedSelectionBitmap = renderComposeFrame(hostView!!)
        assertTrue(
            "Expected selection and playhead move to update rendered canvas pixels",
            countDifferentPixels(initialBitmap, movedSelectionBitmap) > 0,
        )

        darkHud = false
        val daylightBitmap = renderComposeFrame(hostView!!)
        assertTrue(
            "Expected palette switch to update rendered canvas pixels",
            countDifferentPixels(movedSelectionBitmap, daylightBitmap) > 0,
        )

        val summary = "Active window: 6 slices, 1 ready, 1 loading, 3 gaps"
        composeRule.onNodeWithContentDescription(summary).performTouchInput {
            click(Offset(width * 0.9f, centerY))
        }
        assertEquals(5, selectedIdx)

        composeRule.onNodeWithContentDescription(summary).performTouchInput {
            swipeRight(startX = width * 0.1f, endX = width * 0.7f)
        }
        assertTrue(selectedIdx >= 3)
    }

    @Test
    fun activeWindowSliceStrip_drawsTriangleSizeBoundsSolidGapFallbackAndClampedCellWidth() {
        val tenSlices = List(10) { idx ->
            when (idx) {
                2 -> buildSlice(idx, 10, TimeSliceStatus.GAP_FAILED, loadedTiles = 0, failedTiles = 12)
                4 -> buildSlice(idx, 10, TimeSliceStatus.LOADING, loadedTiles = 12, totalTiles = 12)
                else -> buildSlice(idx, 10, TimeSliceStatus.READY)
            }
        }
        val sixSlices = List(6) { idx ->
            if (idx == 1) buildSlice(idx, 6, TimeSliceStatus.GAP_FAILED, loadedTiles = 0, failedTiles = 12)
            else buildSlice(idx, 6, TimeSliceStatus.READY)
        }
        val twelveSlices = List(12) { idx ->
            when (idx) {
                0 -> buildSlice(idx, 12, TimeSliceStatus.LOADING, loadedTiles = 6, totalTiles = 12)
                1 -> buildSlice(idx, 12, TimeSliceStatus.PARTIAL, loadedTiles = 6, totalTiles = 12, failedTiles = 6)
                4 -> buildSlice(idx, 12, TimeSliceStatus.GAP_FAILED, loadedTiles = 0, failedTiles = 12)
                5 -> buildSlice(idx, 12, TimeSliceStatus.QUEUED, loadedTiles = 0)
                else -> buildSlice(idx, 12, TimeSliceStatus.READY)
            }
        }
        var hostView: View? = null

        composeRule.setContent {
            hostView = LocalView.current
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Column {
                    // 10 slices @ 290.dp: cellWidth ~ 22.7 >= 22, sideLength clamped to 10f
                    Box(modifier = Modifier.width(290.dp)) {
                        ActiveWindowSliceStrip(
                            slices = tenSlices,
                            selectedIndex = 2,
                            activePlaybackIndex = 9,
                            colors = TimeSliceHealthPalette.NightHud,
                            onSelectSlice = {},
                        )
                    }
                    // 6 slices @ 200.dp: cellWidth ~ 27.5 >= 22, sideLength inside (10f, 18.dp)
                    Box(modifier = Modifier.width(200.dp)) {
                        ActiveWindowSliceStrip(
                            slices = sixSlices,
                            selectedIndex = 1,
                            activePlaybackIndex = 5,
                            colors = TimeSliceHealthPalette.Daylight,
                            onSelectSlice = {},
                        )
                    }
                    // 12 slices @ 120.dp: > 10 slices, cellWidth < 20f & < 22f -> solid gap fill
                    Box(modifier = Modifier.width(120.dp)) {
                        ActiveWindowSliceStrip(
                            slices = twelveSlices,
                            selectedIndex = 4,
                            activePlaybackIndex = 11,
                            colors = TimeSliceHealthPalette.NightHud,
                            onSelectSlice = {},
                        )
                    }
                    // 12 slices @ 1.dp: clamps cellWidth >= 4f, innerWidth >= 1f, innerCorner >= 1f
                    Box(modifier = Modifier.width(1.dp)) {
                        ActiveWindowSliceStrip(
                            slices = twelveSlices,
                            selectedIndex = -1,
                            activePlaybackIndex = -1,
                            colors = TimeSliceHealthPalette.Daylight,
                            onSelectSlice = {},
                        )
                    }
                }
            }
        }

        val bitmap = renderComposeFrame(hostView!!)
        assertTrue(
            "Expected all active window strip variants to draw visible pixels",
            countNonTransparentPixels(bitmap) > 0,
        )
    }

    @Test
    fun historyPixelCellStrip_drawsAllStatusesSelectionPlayheadAndThemeChanges() {
        val history72 = List(72) { idx ->
            when (idx) {
                5 -> buildSlice(idx, 72, TimeSliceStatus.LOADING, loadedTiles = 1, totalTiles = 12)
                10 -> buildSlice(idx, 72, TimeSliceStatus.LOADING, loadedTiles = 12, totalTiles = 12)
                18 -> buildSlice(idx, 72, TimeSliceStatus.PARTIAL, loadedTiles = 1, totalTiles = 12, failedTiles = 11)
                24 -> buildSlice(idx, 72, TimeSliceStatus.PARTIAL, loadedTiles = 12, totalTiles = 12)
                36 -> buildSlice(idx, 72, TimeSliceStatus.GAP_FAILED, loadedTiles = 0, failedTiles = 12)
                48 -> buildSlice(idx, 72, TimeSliceStatus.QUEUED, loadedTiles = 0)
                else -> buildSlice(idx, 72, TimeSliceStatus.READY)
            }
        }
        var selectedIdx by mutableIntStateOf(36)
        var playbackIdx by mutableIntStateOf(71)
        var darkHud by mutableStateOf(true)
        var hostView: View? = null

        composeRule.setContent {
            hostView = LocalView.current
            GeoSweepTheme(if (darkHud) ThemeMode.NIGHT_HUD else ThemeMode.DAYLIGHT) {
                Box(modifier = Modifier.width(360.dp)) {
                    HistoryPixelCellStrip(
                        slices = history72,
                        selectedIndexProvider = { selectedIdx },
                        activePlaybackIndexProvider = { playbackIdx },
                        colors = TimeSliceHealthPalette.current(darkHud),
                        onSelectSlice = { selectedIdx = it },
                    )
                }
            }
        }

        val initialBitmap = renderComposeFrame(hostView!!)
        assertTrue(
            "Expected HistoryPixelCellStrip canvas to draw visible pixels",
            countNonTransparentPixels(initialBitmap) > 0,
        )

        selectedIdx = 10
        playbackIdx = 48
        val updatedBitmap = renderComposeFrame(hostView!!)
        assertTrue(
            "Expected selection and playhead update to change rendered history pixels",
            countDifferentPixels(initialBitmap, updatedBitmap) > 0,
        )

        darkHud = false
        val daylightBitmap = renderComposeFrame(hostView!!)
        assertTrue(
            "Expected theme switch to change rendered history pixels",
            countDifferentPixels(updatedBitmap, daylightBitmap) > 0,
        )

        val summary = "6-hour scan history: 72 slices, 66 ready, 2 loading, 3 gaps"
        composeRule.onNodeWithContentDescription(summary).performTouchInput {
            click(Offset(width * 0.05f, centerY))
        }
        assertTrue(selectedIdx in 0..6)

        composeRule.onNodeWithContentDescription(summary).performTouchInput {
            swipeRight(startX = width * 0.1f, endX = width * 0.95f)
        }
        assertTrue(selectedIdx >= 60)
    }

    @Test
    fun historyPixelCellStrip_drawsSmallGapMinimumFillHeightAndClampedCellWidth() {
        val sixSlices = listOf(
            buildSlice(0, 6, TimeSliceStatus.READY),
            buildSlice(1, 6, TimeSliceStatus.LOADING, loadedTiles = 6, totalTiles = 12),
            buildSlice(2, 6, TimeSliceStatus.PARTIAL, loadedTiles = 7, totalTiles = 12, failedTiles = 5),
            buildSlice(3, 6, TimeSliceStatus.GAP_FAILED, loadedTiles = 0, failedTiles = 12),
            buildSlice(4, 6, TimeSliceStatus.QUEUED, loadedTiles = 0),
            buildSlice(5, 6, TimeSliceStatus.READY),
        )
        val sixtySlices = List(60) { idx ->
            when (idx) {
                12 -> buildSlice(idx, 60, TimeSliceStatus.QUEUED, loadedTiles = 0)
                24 -> buildSlice(idx, 60, TimeSliceStatus.GAP_FAILED, loadedTiles = 0, failedTiles = 12)
                else -> buildSlice(idx, 60, TimeSliceStatus.READY)
            }
        }
        var hostView: View? = null

        composeRule.setContent {
            hostView = LocalView.current
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                Column {
                    // <= 48 slices uses 2.5.dp gap and clamps radiusPx to 2.dp
                    Box(modifier = Modifier.width(320.dp)) {
                        HistoryPixelCellStrip(
                            slices = sixSlices,
                            selectedIndex = 3,
                            activePlaybackIndex = 5,
                            colors = TimeSliceHealthPalette.Daylight,
                            onSelectSlice = {},
                        )
                    }
                    // barHeight = 6.dp clamps QUEUED fillH (6 * 0.14 = 0.84) to >= 2f
                    Box(modifier = Modifier.width(360.dp)) {
                        HistoryPixelCellStrip(
                            slices = sixtySlices,
                            selectedIndex = 12,
                            activePlaybackIndex = 24,
                            colors = TimeSliceHealthPalette.NightHud,
                            barHeight = 6.dp,
                            onSelectSlice = {},
                        )
                    }
                    // 60 slices @ 1.dp clamps cellWidth >= 1.5f and radiusPx >= 0.75f
                    Box(modifier = Modifier.width(1.dp)) {
                        HistoryPixelCellStrip(
                            slices = sixtySlices,
                            selectedIndex = -1,
                            activePlaybackIndex = -1,
                            colors = TimeSliceHealthPalette.Daylight,
                            onSelectSlice = {},
                        )
                    }
                }
            }
        }

        val bitmap = renderComposeFrame(hostView!!)
        assertTrue(
            "Expected all history strip variants to draw visible pixels",
            countNonTransparentPixels(bitmap) > 0,
        )
    }
}
