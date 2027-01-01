package com.geoauto.app.widget

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import com.geoauto.app.config.MeasurementSystem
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
class GeoWidgetConfigScreenCoverageTest {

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
    fun previewMapCanvas_drawsGridBoundariesRingsBlueDotAndLocateReticle() {
        var currentSettings by mutableStateOf(
            WidgetSettings(
                locationSource = WidgetLocationSource.PINNED_COORDINATE,
                pinnedLabel = "Dover",
                pinnedLat = 39.0707,
                pinnedLon = -75.5602,
                zoomLevel = 9f,
                showRangeRings = true,
                showBlueLocationDot = true,
                startInLiveMode = true,
            ),
        )
        var unitSystem by mutableStateOf(MeasurementSystem.IMPERIAL)
        var themeMode by mutableStateOf(ThemeMode.NIGHT_HUD)
        var density by mutableStateOf(Density(2f))
        var hostView: View? = null

        composeRule.setContent {
            hostView = LocalView.current
            CompositionLocalProvider(LocalDensity provides density) {
                GeoSweepTheme(themeMode) {
                    GeoWidgetConfigScreen(
                        settings = currentSettings,
                        onSettingsChange = { currentSettings = it },
                        onSaveWidget = {},
                        unitSystem = unitSystem,
                    )
                }
            }
        }

        val withAllOverlays = renderComposeFrame(checkNotNull(hostView))
        assertTrue(
            "Expected preview map and locate reticle canvases to draw visible pixels",
            countNonTransparentPixels(withAllOverlays) > 0,
        )

        // Metric rings only (no blue location dot) under high density clamping dotDensity to 1.8f
        unitSystem = MeasurementSystem.METRIC
        themeMode = ThemeMode.DAYLIGHT
        density = Density(4f)
        currentSettings = currentSettings.copy(
            zoomLevel = 10f,
            showRangeRings = true,
            showBlueLocationDot = false,
            startInLiveMode = false,
        )
        val ringsOnlyMetric = renderComposeFrame(checkNotNull(hostView))

        // Blue location dot only under low density clamping dotDensity to 1f
        density = Density(1f)
        currentSettings = currentSettings.copy(
            showRangeRings = false,
            showBlueLocationDot = true,
        )
        val dotOnly = renderComposeFrame(checkNotNull(hostView))

        // Both overlays disabled -> safeDrawOverlays is false, only grid/boundaries/controls render
        currentSettings = currentSettings.copy(
            showRangeRings = false,
            showBlueLocationDot = false,
        )
        val neitherOverlay = renderComposeFrame(checkNotNull(hostView))

        assertTrue(
            "Expected rings+dot frame to differ from overlays-disabled frame",
            countDifferentPixels(withAllOverlays, neitherOverlay) > 0,
        )
        assertTrue(
            "Expected metric rings-only frame to differ from overlays-disabled frame",
            countDifferentPixels(ringsOnlyMetric, neitherOverlay) > 0,
        )
        assertTrue(
            "Expected blue-dot-only frame to differ from overlays-disabled frame",
            countDifferentPixels(dotOnly, neitherOverlay) > 0,
        )
    }

    @Test
    fun previewMapGestures_deadzoneZoomProducesZeroDeltaAndDisposesCleanly() {
        var currentSettings by mutableStateOf(
            WidgetSettings(
                locationSource = WidgetLocationSource.CURRENT_GPS,
                pinnedLabel = "Current Location",
                zoomLevel = 9f,
            ),
        )
        var density by mutableStateOf(Density(1f))
        var showScreen by mutableStateOf(true)
        var hostView: View? = null

        composeRule.setContent {
            hostView = LocalView.current
            if (showScreen) {
                CompositionLocalProvider(LocalDensity provides density) {
                    GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                        GeoWidgetConfigScreen(
                            settings = currentSettings,
                            onSettingsChange = { currentSettings = it },
                            onSaveWidget = {},
                        )
                    }
                }
            }
        }

        // Break touch slop via a 2-finger pan, then apply small spread/pinch ratios inside 0.94..1.06
        composeRule.onNodeWithContentDescription("Widget map preview").performTouchInput {
            down(0, Offset(width * 0.15f, height * 0.25f))
            down(1, Offset(width * 0.65f, height * 0.25f))
            advanceEventTime(16L)
            updatePointerTo(0, Offset(width * 0.15f, height * 0.55f))
            updatePointerTo(1, Offset(width * 0.65f, height * 0.55f))
            move()
            updatePointerTo(0, Offset(width * 0.14f, height * 0.55f))
            updatePointerTo(1, Offset(width * 0.66f, height * 0.55f))
            move()
            updatePointerTo(0, Offset(width * 0.15f, height * 0.55f))
            updatePointerTo(1, Offset(width * 0.65f, height * 0.55f))
            move()
            up(0)
            up(1)
        }

        composeRule.runOnIdle {
            assertEquals(WidgetLocationSource.PINNED_COORDINATE, currentSettings.locationSource)
            assertEquals(9f, currentSettings.zoomLevel, 0.001f)
        }

        // Draw frame after gesture, tap locate center, restart pointerInput(tileSizePx), then dispose
        val postGestureFrame = renderComposeFrame(checkNotNull(hostView))
        assertTrue(countNonTransparentPixels(postGestureFrame) > 0)

        composeRule.onNodeWithContentDescription("Center on current location").performClick()
        composeRule.onNodeWithText("39.071, -75.560 · Z9").assertIsDisplayed()

        density = Density(2.5f)
        composeRule.waitForIdle()

        showScreen = false
        composeRule.waitForIdle()
    }
}
