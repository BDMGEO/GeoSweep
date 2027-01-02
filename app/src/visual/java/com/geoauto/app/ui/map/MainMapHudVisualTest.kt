package com.geoauto.app.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import com.geoauto.app.config.NexradHistoryWindow
import com.geoauto.app.ui.components.RadarFreshnessStatus
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertTrue

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class MainMapHudVisualTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun daylightHud_visualAndAccessibilityRegression() {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                GeoSweepTheme(ThemeMode.DAYLIGHT) {
                    Box(Modifier.fillMaxSize().background(Color(0xFF6E8794))) {
                        MainMapHudScreen(
                            state = MainMapHudUiState(
                                freshnessStatus = RadarFreshnessStatus.LIVE,
                                timestampLabel = "19:55 UTC",
                                isRangeRingsEnabled = true,
                                isFollowModeActive = true,
                                isIdentifyModeActive = false,
                                isPlaying = true,
                                timelinePosition = 0.82f,
                                minPlayablePosition = 0.15f,
                                canZoomIn = true,
                                canZoomOut = true,
                                showCudLegend = true,
                                playbackSpeedLabel = "2x",
                            ),
                            isDarkTheme = false,
                            onOpenLayers = {},
                            onToggleRangeRings = {},
                            onToggleIdentify = {},
                            onRecenter = {},
                            onZoomIn = {},
                            onZoomOut = {},
                            onTogglePlayback = {},
                            onScrubTimeline = {},
                            onScrubFinished = {},
                            onCyclePlaybackSpeed = {},
                            nexradHistoryWindow = NexradHistoryWindow.THIRTY_MINUTES,
                            mapCanvasContent = { Text("MAP PREVIEW") },
                        )
                    }
                }
            }
        }

        composeRule.onNodeWithContentDescription("Zoom in").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button),
        )
        composeRule.onNodeWithContentDescription("Recenter on GPS").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Following GPS"),
        )
        composeRule.onNodeWithText("MAP PREVIEW").assertIsDisplayed()
        val zoomBounds = composeRule.onNodeWithContentDescription("Zoom in")
            .fetchSemanticsNode().boundsInRoot
        val zoomOutBounds = composeRule.onNodeWithContentDescription("Zoom out")
            .fetchSemanticsNode().boundsInRoot
        val timelineBounds = composeRule.onNodeWithContentDescription("Radar timeline scrubber")
            .fetchSemanticsNode().boundsInRoot
        val rootBounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue(zoomBounds.width > 0f && zoomBounds.height > 0f)
        assertTrue(timelineBounds.width > 0f && timelineBounds.height > 0f)
        assertTrue(zoomBounds.left >= rootBounds.left && zoomBounds.right <= rootBounds.right)
        assertTrue(timelineBounds.left >= rootBounds.left && timelineBounds.right <= rootBounds.right)
        assertTrue(zoomBounds.bottom <= zoomOutBounds.top || zoomOutBounds.bottom <= zoomBounds.top)
        composeRule.onRoot().captureRoboImage("MainMapHudVisualTest_daylightHud_visualAndAccessibilityRegression.png")
    }

    @Test
    fun nightHud_visualAndAccessibilityRegression() {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                    Box(Modifier.fillMaxSize().background(Color(0xFF17212B))) {
                        MainMapHudScreen(
                            state = MainMapHudUiState(
                                freshnessStatus = RadarFreshnessStatus.STALE,
                                timestampLabel = "-12m",
                                isRangeRingsEnabled = false,
                                isFollowModeActive = false,
                                isIdentifyModeActive = true,
                                isPlaying = false,
                                timelinePosition = 0.66f,
                                minPlayablePosition = 0.2f,
                                canZoomIn = true,
                                canZoomOut = false,
                                isSignalLost = true,
                                lastFixLabel = "19:40 UTC",
                                playbackSpeedLabel = "1x",
                            ),
                            isDarkTheme = true,
                            onOpenLayers = {},
                            onToggleRangeRings = {},
                            onToggleIdentify = {},
                            onRecenter = {},
                            onZoomIn = {},
                            onZoomOut = {},
                            onTogglePlayback = {},
                            onScrubTimeline = {},
                            onScrubFinished = {},
                            onOpenDiagnostics = {},
                            onCyclePlaybackSpeed = {},
                        )
                    }
                }
            }
        }

        composeRule.onNodeWithContentDescription("Point identify").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Active"),
        )
        composeRule.onNodeWithContentDescription("Zoom out").assertIsDisplayed()
        composeRule.onNodeWithText("SIGNAL LOSS", substring = true).assertIsDisplayed()
        composeRule.onRoot().captureRoboImage("MainMapHudVisualTest_nightHud_visualAndAccessibilityRegression.png")
    }
}
