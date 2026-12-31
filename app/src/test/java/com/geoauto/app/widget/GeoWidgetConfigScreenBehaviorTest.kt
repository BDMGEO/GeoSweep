package com.geoauto.app.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class GeoWidgetConfigScreenBehaviorTest {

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

    private val isSwitch = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)
    private val isSlider = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

    @Test
    fun defaultFollowGpsMode_rendersNightHudAndSavesSettings() {
        var currentSettings by mutableStateOf(WidgetSettings())
        var savedSettings: WidgetSettings? = null

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                GeoWidgetConfigScreen(
                    settings = currentSettings,
                    onSettingsChange = { currentSettings = it },
                    onSaveWidget = { savedSettings = it },
                    fallbackCenterLat = 39.0707,
                    fallbackCenterLon = -75.5602,
                    unitSystem = MeasurementSystem.IMPERIAL,
                )
            }
        }

        composeRule.onNodeWithText("Widget Settings").assertIsDisplayed()
        composeRule.onNodeWithText("GeoSweep").assertIsDisplayed()
        composeRule.onNodeWithText("LIVE").assertIsDisplayed()
        composeRule.onNodeWithText("39.071, -75.560 · Z9").assertIsDisplayed()
        composeRule.onNodeWithText("Follow GPS").assertIsSelected()
        composeRule.onNodeWithText("Pick Location").assertIsNotSelected()
        composeRule.onNodeWithText("Latitude").assertDoesNotExist()
        composeRule.onNodeWithText("Map Zoom: Z9").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Range Rings (1 mi, 2.5 mi, and 5 mi)")
            .performScrollTo()
            .assertIsDisplayed()

        composeRule.onNodeWithText("Save Widget")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()

        composeRule.runOnIdle {
            assertEquals(WidgetLocationSource.CURRENT_GPS, savedSettings?.locationSource)
            assertEquals(9f, savedSettings?.zoomLevel ?: 0f, 0.001f)
            assertTrue(savedSettings?.startInLiveMode == true)
        }
    }

    @Test
    fun daylightMetricPausedMode_rendersMetricRingLabelsAndPausedPill() {
        var currentSettings by mutableStateOf(
            WidgetSettings(
                startInLiveMode = false,
                showRangeRings = true,
                showBlueLocationDot = false,
            ),
        )
        var savedSettings: WidgetSettings? = null

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                GeoWidgetConfigScreen(
                    settings = currentSettings,
                    onSettingsChange = { currentSettings = it },
                    onSaveWidget = { savedSettings = it },
                    unitSystem = MeasurementSystem.METRIC,
                )
            }
        }

        composeRule.onNodeWithText("PAUSED").assertIsDisplayed()
        composeRule.onNodeWithText("Range Rings (1.6 km, 4.0 km, and 8.0 km)")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("Save Widget").performScrollTo().performClick()

        composeRule.runOnIdle {
            assertFalse(savedSettings?.startInLiveMode ?: true)
            assertFalse(savedSettings?.showBlueLocationDot ?: true)
        }
    }

    @Test
    fun locationModeChips_switchBetweenFollowGpsAndPinnedCoordinates() {
        var currentSettings by mutableStateOf(
            WidgetSettings(
                locationSource = WidgetLocationSource.CURRENT_GPS,
                pinnedLabel = "",
            ),
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                GeoWidgetConfigScreen(
                    settings = currentSettings,
                    onSettingsChange = { currentSettings = it },
                    onSaveWidget = {},
                    fallbackCenterLat = 40.0150,
                    fallbackCenterLon = -105.2705,
                )
            }
        }

        composeRule.onNodeWithText("Pick Location").performScrollTo().performClick()

        composeRule.runOnIdle {
            assertEquals(WidgetLocationSource.PINNED_COORDINATE, currentSettings.locationSource)
            assertEquals("Pinned Location", currentSettings.pinnedLabel)
            assertEquals(40.0150, currentSettings.pinnedLat ?: 0.0, 0.0001)
            assertEquals(-105.2705, currentSettings.pinnedLon ?: 0.0, 0.0001)
        }

        composeRule.onNode(hasText("Pinned Location") and isSelectable()).assertIsSelected()
        composeRule.onNodeWithText("Drag the preview map or enter WGS84 coordinates.")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("Location label").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Latitude").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Longitude").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithText("Follow GPS").performScrollTo().performClick()

        composeRule.runOnIdle {
            assertEquals(WidgetLocationSource.CURRENT_GPS, currentSettings.locationSource)
        }
        composeRule.onNodeWithText("Latitude").assertDoesNotExist()
        composeRule.onNodeWithText("Longitude").assertDoesNotExist()
    }

    @Test
    fun pinnedCoordinates_validationDisablesSaveOnBadInputAndTrimsLabelOnSave() {
        var currentSettings by mutableStateOf(
            WidgetSettings(
                locationSource = WidgetLocationSource.PINNED_COORDINATE,
                pinnedLabel = "Current Location",
                pinnedLat = 39.7392,
                pinnedLon = -104.9903,
            ),
        )
        var savedSettings: WidgetSettings? = null

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                GeoWidgetConfigScreen(
                    settings = currentSettings,
                    onSettingsChange = { currentSettings = it },
                    onSaveWidget = { savedSettings = it },
                )
            }
        }

        // Valid initially -> Save enabled
        composeRule.onNodeWithText("Save Widget").performScrollTo().assertIsEnabled()

        // Custom label with surrounding whitespace
        composeRule.onNodeWithText("Location label")
            .performScrollTo()
            .performTextReplacement("  Denver Radar  ")

        // Out-of-bounds latitude disables Save
        composeRule.onNodeWithText("Latitude")
            .performScrollTo()
            .performTextReplacement("91.5")
        composeRule.runOnIdle { assertNull(currentSettings.pinnedLat) }
        composeRule.onNodeWithText("Save Widget").performScrollTo().assertIsNotEnabled()

        // Non-numeric latitude keeps Save disabled
        composeRule.onNodeWithText("Latitude")
            .performScrollTo()
            .performTextReplacement("abc")
        composeRule.onNodeWithText("Save Widget").performScrollTo().assertIsNotEnabled()

        // Restore valid latitude, enter out-of-bounds longitude -> Save disabled
        composeRule.onNodeWithText("Latitude")
            .performScrollTo()
            .performTextReplacement("35.2226")
        composeRule.onNodeWithText("Longitude")
            .performScrollTo()
            .performTextReplacement("-181.0")
        composeRule.runOnIdle { assertNull(currentSettings.pinnedLon) }
        composeRule.onNodeWithText("Save Widget").performScrollTo().assertIsNotEnabled()

        // Enter valid boundary coordinates -> Save enabled and saves trimmed label
        composeRule.onNodeWithText("Latitude")
            .performScrollTo()
            .performTextReplacement("-85.0")
        composeRule.onNodeWithText("Longitude")
            .performScrollTo()
            .performTextReplacement("180.0")

        composeRule.onNodeWithText("Save Widget")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()

        composeRule.runOnIdle {
            assertNotNull(savedSettings)
            assertEquals("Denver Radar", savedSettings?.pinnedLabel)
            assertEquals(-85.0, savedSettings?.pinnedLat ?: 0.0, 0.0001)
            assertEquals(180.0, savedSettings?.pinnedLon ?: 0.0, 0.0001)
        }
    }

    @Test
    fun pinnedCoordinates_blankLabelDefaultsToPinnedLocationOnSave() {
        var currentSettings by mutableStateOf(
            WidgetSettings(
                locationSource = WidgetLocationSource.PINNED_COORDINATE,
                pinnedLabel = "   ",
                pinnedLat = 39.0,
                pinnedLon = -75.0,
            ),
        )
        var savedSettings: WidgetSettings? = null

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                GeoWidgetConfigScreen(
                    settings = currentSettings,
                    onSettingsChange = { currentSettings = it },
                    onSaveWidget = { savedSettings = it },
                )
            }
        }

        composeRule.onNodeWithText("Save Widget").performScrollTo().performClick()

        composeRule.runOnIdle {
            assertEquals("Pinned Location", savedSettings?.pinnedLabel)
            assertEquals(39.0, savedSettings?.pinnedLat ?: 0.0, 0.0001)
            assertEquals(-75.0, savedSettings?.pinnedLon ?: 0.0, 0.0001)
        }
    }

    @Test
    fun zoomButtonsAndSlider_clampBetweenZ6AndZ12() {
        var currentSettings by mutableStateOf(WidgetSettings(zoomLevel = 11f))

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                GeoWidgetConfigScreen(
                    settings = currentSettings,
                    onSettingsChange = { currentSettings = it },
                    onSaveWidget = {},
                )
            }
        }

        // Zoom in from 11 -> 12, then Zoom in button disables
        composeRule.onNodeWithContentDescription("Zoom in").assertIsEnabled().performClick()
        composeRule.runOnIdle { assertEquals(12f, currentSettings.zoomLevel, 0.001f) }
        composeRule.onNodeWithContentDescription("Zoom in").assertIsNotEnabled()
        composeRule.onNodeWithText("Map Zoom: Z12").performScrollTo().assertIsDisplayed()

        // Step down via Zoom out all the way to Z6
        repeat(6) {
            composeRule.onNodeWithContentDescription("Zoom out").performScrollTo().performClick()
        }
        composeRule.runOnIdle { assertEquals(6f, currentSettings.zoomLevel, 0.001f) }
        composeRule.onNodeWithContentDescription("Zoom out").assertIsNotEnabled()
        composeRule.onNodeWithContentDescription("Zoom in").assertIsEnabled()
        composeRule.onNodeWithText("Map Zoom: Z6").performScrollTo().assertIsDisplayed()

        // Drag zoom slider toward right end to raise zoom
        composeRule.onNode(isSlider).performScrollTo().performTouchInput {
            swipe(
                start = Offset(width * 0.05f, centerY),
                end = Offset(width * 0.95f, centerY),
                durationMillis = 150L,
            )
        }
        composeRule.runOnIdle {
            assertTrue("Expected slider drag to raise zoom above 6, was ${currentSettings.zoomLevel}", currentSettings.zoomLevel > 6f)
            assertTrue(currentSettings.zoomLevel <= 12f)
        }
    }

    @Test
    fun toggles_updateRangeRingsBlueDotAndLiveModeHeaderPill() {
        var currentSettings by mutableStateOf(
            WidgetSettings(
                showRangeRings = true,
                showBlueLocationDot = true,
                startInLiveMode = true,
            ),
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                GeoWidgetConfigScreen(
                    settings = currentSettings,
                    onSettingsChange = { currentSettings = it },
                    onSaveWidget = {},
                )
            }
        }

        val switches = composeRule.onAllNodes(isSwitch)
        // Toggle Range Rings off
        switches[0].performScrollTo().assertIsOn().performClick()
        composeRule.runOnIdle { assertFalse(currentSettings.showRangeRings) }
        switches[0].assertIsOff()

        // Toggle Blue Location Dot off (now both overlays off -> skips overlay drawing branch)
        switches[1].performScrollTo().assertIsOn().performClick()
        composeRule.runOnIdle { assertFalse(currentSettings.showBlueLocationDot) }
        switches[1].assertIsOff()

        // Toggle Live Background Updates off -> preview pill switches to PAUSED
        switches[2].performScrollTo().assertIsOn().performClick()
        composeRule.runOnIdle { assertFalse(currentSettings.startInLiveMode) }
        switches[2].assertIsOff()
        composeRule.onNodeWithText("PAUSED").performScrollTo().assertIsDisplayed()

        // Toggle Live Background Updates back on -> preview pill returns to LIVE
        switches[2].performScrollTo().performClick()
        composeRule.runOnIdle { assertTrue(currentSettings.startInLiveMode) }
        composeRule.onNodeWithText("LIVE").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun previewMapDragAndPinchAndLocateCenter_updateViewportAndResetToGps() {
        var currentSettings by mutableStateOf(
            WidgetSettings(
                locationSource = WidgetLocationSource.CURRENT_GPS,
                pinnedLabel = "Current Location",
                zoomLevel = 9f,
            ),
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                GeoWidgetConfigScreen(
                    settings = currentSettings,
                    onSettingsChange = { currentSettings = it },
                    onSaveWidget = {},
                    fallbackCenterLat = 39.0707,
                    fallbackCenterLon = -75.5602,
                )
            }
        }

        // Drag preview map right & down -> pans center west & north and switches to PINNED_COORDINATE
        composeRule.onNodeWithContentDescription("Widget map preview").performTouchInput {
            swipe(
                start = Offset(width * 0.20f, height * 0.35f),
                end = Offset(width * 0.55f, height * 0.65f),
                durationMillis = 200L,
            )
        }

        composeRule.runOnIdle {
            assertEquals(WidgetLocationSource.PINNED_COORDINATE, currentSettings.locationSource)
            assertEquals("Pinned Location", currentSettings.pinnedLabel)
            assertNotNull(currentSettings.pinnedLat)
            assertNotNull(currentSettings.pinnedLon)
            assertTrue(currentSettings.pinnedLat!! > 39.0707)
            assertTrue(currentSettings.pinnedLon!! < -75.5602)
        }

        // Pinch spread to zoom in on preview map
        val zoomBeforePinchIn = currentSettings.zoomLevel
        composeRule.onNodeWithContentDescription("Widget map preview").performTouchInput {
            pinch(
                start0 = Offset(width * 0.30f, height * 0.45f),
                end0 = Offset(width * 0.08f, height * 0.45f),
                start1 = Offset(width * 0.40f, height * 0.45f),
                end1 = Offset(width * 0.62f, height * 0.45f),
                durationMillis = 80L,
            )
        }
        composeRule.runOnIdle {
            assertTrue(
                "Expected pinch spread to increase zoom from $zoomBeforePinchIn, was ${currentSettings.zoomLevel}",
                currentSettings.zoomLevel > zoomBeforePinchIn,
            )
        }

        // Pinch close to zoom out on preview map
        val zoomBeforePinchOut = currentSettings.zoomLevel
        composeRule.onNodeWithContentDescription("Widget map preview").performTouchInput {
            pinch(
                start0 = Offset(width * 0.08f, height * 0.45f),
                end0 = Offset(width * 0.30f, height * 0.45f),
                start1 = Offset(width * 0.62f, height * 0.45f),
                end1 = Offset(width * 0.40f, height * 0.45f),
                durationMillis = 80L,
            )
        }
        composeRule.runOnIdle {
            assertTrue(
                "Expected pinch inward to decrease zoom from $zoomBeforePinchOut, was ${currentSettings.zoomLevel}",
                currentSettings.zoomLevel < zoomBeforePinchOut,
            )
        }

        // Tap locate button -> resets to Follow GPS and clears pinned coordinates
        composeRule.onNodeWithContentDescription("Center on current location").performClick()

        composeRule.runOnIdle {
            assertEquals(WidgetLocationSource.CURRENT_GPS, currentSettings.locationSource)
            assertEquals("Current Location", currentSettings.pinnedLabel)
            assertNull(currentSettings.pinnedLat)
            assertNull(currentSettings.pinnedLon)
        }
    }

    @Test
    fun previewMapDrag_preservesExistingCustomPinnedLabel() {
        var currentSettings by mutableStateOf(
            WidgetSettings(
                locationSource = WidgetLocationSource.PINNED_COORDINATE,
                pinnedLabel = "Weather Tower",
                pinnedLat = 39.0707,
                pinnedLon = -75.5602,
                zoomLevel = 9f,
            ),
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                GeoWidgetConfigScreen(
                    settings = currentSettings,
                    onSettingsChange = { currentSettings = it },
                    onSaveWidget = {},
                )
            }
        }

        composeRule.onNodeWithContentDescription("Widget map preview").performTouchInput {
            swipe(
                start = Offset(width * 0.20f, height * 0.45f),
                end = Offset(width * 0.55f, height * 0.45f),
                durationMillis = 200L,
            )
        }

        composeRule.runOnIdle {
            assertEquals("Weather Tower", currentSettings.pinnedLabel)
            assertTrue((currentSettings.pinnedLon ?: 0.0) < -75.5602)
        }
    }

    @Test
    fun nonFiniteFallbackAndOutOfRangeZoom_sanitizeSafelyForPreview() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                GeoWidgetConfigScreen(
                    settings = WidgetSettings(
                        locationSource = WidgetLocationSource.PINNED_COORDINATE,
                        pinnedLat = Double.NaN,
                        pinnedLon = Double.POSITIVE_INFINITY,
                        zoomLevel = 20f,
                    ),
                    onSettingsChange = {},
                    onSaveWidget = {},
                    fallbackCenterLat = Double.NaN,
                    fallbackCenterLon = 999.0,
                )
            }
        }

        composeRule.onNodeWithText("39.071, -75.560 · Z12").assertIsDisplayed()
        composeRule.onNodeWithText("Map Zoom: Z12").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun pinnedCoordinates_blankInputsNonNumericLonAndChipReuseValidation() {
        var currentSettings by mutableStateOf(
            WidgetSettings(
                locationSource = WidgetLocationSource.PINNED_COORDINATE,
                pinnedLabel = "Current Location",
                pinnedLat = null,
                pinnedLon = null,
            ),
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.AUTO) {
                GeoWidgetConfigScreen(
                    settings = currentSettings,
                    onSettingsChange = { currentSettings = it },
                    onSaveWidget = {},
                    fallbackCenterLat = 41.8781,
                    fallbackCenterLon = -87.6298,
                )
            }
        }

        // Blank pinned coordinates fall back to fallback center for preview and disable Save
        composeRule.onNodeWithText("41.878, -87.630 · Z9").assertIsDisplayed()
        composeRule.onNode(hasText("Pick Location") and isSelectable()).assertIsSelected()
        composeRule.onNodeWithText("Save Widget").performScrollTo().assertIsNotEnabled()

        // Non-numeric longitude clears pinnedLon and keeps Save disabled
        composeRule.onNodeWithText("Longitude")
            .performScrollTo()
            .performTextReplacement("abc")
        composeRule.runOnIdle { assertNull(currentSettings.pinnedLon) }
        composeRule.onNodeWithText("Save Widget").performScrollTo().assertIsNotEnabled()

        // Out-of-bounds below -85.0 lat and above 180.0 lon keep Save disabled
        composeRule.onNodeWithText("Latitude")
            .performScrollTo()
            .performTextReplacement("-85.1")
        composeRule.onNodeWithText("Longitude")
            .performScrollTo()
            .performTextReplacement("180.1")
        composeRule.runOnIdle {
            assertNull(currentSettings.pinnedLat)
            assertNull(currentSettings.pinnedLon)
        }
        composeRule.onNodeWithText("Save Widget").performScrollTo().assertIsNotEnabled()

        // Valid coordinates enable Save and update preview badge
        composeRule.onNodeWithText("Latitude")
            .performScrollTo()
            .performTextReplacement("34.0522")
        composeRule.onNodeWithText("Longitude")
            .performScrollTo()
            .performTextReplacement("-118.2437")
        composeRule.onNodeWithText("Save Widget").performScrollTo().assertIsEnabled()
        composeRule.onNodeWithText("34.052, -118.244 · Z9").performScrollTo().assertIsDisplayed()

        // Clearing latitude to blank disables Save and reverts preview to fallback center
        composeRule.onNodeWithText("Latitude")
            .performScrollTo()
            .performTextReplacement("")
        composeRule.runOnIdle { assertNull(currentSettings.pinnedLat) }
        composeRule.onNodeWithText("Save Widget").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithText("41.878, -87.630 · Z9").performScrollTo().assertIsDisplayed()

        // Restore valid coordinate & label, switch to Follow GPS, then switch back to reuse saved pin
        composeRule.onNodeWithText("Latitude")
            .performScrollTo()
            .performTextReplacement("34.0522")
        composeRule.onNodeWithText("Location label")
            .performScrollTo()
            .performTextReplacement("LA Base")
        composeRule.onNodeWithText("Follow GPS").performScrollTo().performClick()
        composeRule.runOnIdle {
            assertEquals(WidgetLocationSource.CURRENT_GPS, currentSettings.locationSource)
        }
        composeRule.onNodeWithText("Pick Location").performScrollTo().performClick()
        composeRule.runOnIdle {
            assertEquals(WidgetLocationSource.PINNED_COORDINATE, currentSettings.locationSource)
            assertEquals("LA Base", currentSettings.pinnedLabel)
            assertEquals(34.0522, currentSettings.pinnedLat ?: 0.0, 0.0001)
            assertEquals(-118.2437, currentSettings.pinnedLon ?: 0.0, 0.0001)
        }
        composeRule.onNode(hasText("LA Base") and isSelectable()).performScrollTo().assertIsSelected()
        composeRule.onNodeWithText("34.052, -118.244 · Z9").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun belowMinZoom_clampsToZ6AndHandlesFractionalZoomButtonBounds() {
        var currentSettings by mutableStateOf(WidgetSettings(zoomLevel = 2f))

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                GeoWidgetConfigScreen(
                    settings = currentSettings,
                    onSettingsChange = { currentSettings = it },
                    onSaveWidget = {},
                    fallbackCenterLat = -90.0,
                    fallbackCenterLon = -181.0,
                )
            }
        }

        // Below-min zoom clamps to Z6 and out-of-range finite fallback clamps to default coordinates
        composeRule.onNodeWithText("39.071, -75.560 · Z6").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Zoom out").assertIsNotEnabled()
        composeRule.onNodeWithContentDescription("Zoom in").assertIsEnabled()
        composeRule.onNodeWithText("Map Zoom: Z6").performScrollTo().assertIsDisplayed()

        // Zooming in from clamped Z6 steps to Z7 and enables Zoom out
        composeRule.onNodeWithContentDescription("Zoom in").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals(7f, currentSettings.zoomLevel, 0.001f) }
        composeRule.onNodeWithText("Map Zoom: Z7").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Zoom out").performScrollTo().assertIsEnabled()

        // Fractional zoom slightly above MIN_CONFIG_ZOOM steps cleanly down to Z6
        composeRule.runOnIdle { currentSettings = currentSettings.copy(zoomLevel = 6.25f) }
        composeRule.onNodeWithContentDescription("Zoom out").performScrollTo().assertIsEnabled().performClick()
        composeRule.runOnIdle { assertEquals(6f, currentSettings.zoomLevel, 0.001f) }
        composeRule.onNodeWithContentDescription("Zoom out").performScrollTo().assertIsNotEnabled()

        // Fractional zoom slightly below MAX_CONFIG_ZOOM steps cleanly up to Z12
        composeRule.runOnIdle { currentSettings = currentSettings.copy(zoomLevel = 11.75f) }
        composeRule.onNodeWithContentDescription("Zoom in").performScrollTo().assertIsEnabled().performClick()
        composeRule.runOnIdle { assertEquals(12f, currentSettings.zoomLevel, 0.001f) }
        composeRule.onNodeWithContentDescription("Zoom in").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun previewMapGestures_tapNoOpAndPinchInGpsModeClampsBounds() {
        var currentSettings by mutableStateOf(
            WidgetSettings(
                locationSource = WidgetLocationSource.CURRENT_GPS,
                zoomLevel = 12f,
            ),
        )
        var changeCount = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                GeoWidgetConfigScreen(
                    settings = currentSettings,
                    onSettingsChange = {
                        changeCount += 1
                        currentSettings = it
                    },
                    onSaveWidget = {},
                )
            }
        }

        // Press and release without dragging or pinching does not invoke onSettingsChange
        composeRule.onNodeWithContentDescription("Widget map preview").performTouchInput {
            down(center)
            advanceEventTime(50L)
            up()
        }
        composeRule.runOnIdle {
            assertEquals(0, changeCount)
            assertEquals(WidgetLocationSource.CURRENT_GPS, currentSettings.locationSource)
            assertNull(currentSettings.pinnedLat)
            assertNull(currentSettings.pinnedLon)
        }

        // Pinch spread at MAX_CONFIG_ZOOM clamps zoom at 12f without switching to pinned mode
        composeRule.onNodeWithContentDescription("Widget map preview").performTouchInput {
            pinch(
                start0 = Offset(width * 0.30f, height * 0.50f),
                end0 = Offset(width * 0.08f, height * 0.50f),
                start1 = Offset(width * 0.70f, height * 0.50f),
                end1 = Offset(width * 0.92f, height * 0.50f),
                durationMillis = 80L,
            )
        }
        composeRule.runOnIdle {
            assertEquals(12f, currentSettings.zoomLevel, 0.001f)
            assertEquals(WidgetLocationSource.CURRENT_GPS, currentSettings.locationSource)
            assertNull(currentSettings.pinnedLat)
        }

        // Tiny pinch within deadzone (0.94..1.06) leaves zoom unchanged
        composeRule.runOnIdle { currentSettings = currentSettings.copy(zoomLevel = 9f) }
        composeRule.onNodeWithContentDescription("Widget map preview").performTouchInput {
            pinch(
                start0 = Offset(width * 0.20f, height * 0.50f),
                end0 = Offset(width * 0.16f, height * 0.50f),
                start1 = Offset(width * 0.80f, height * 0.50f),
                end1 = Offset(width * 0.84f, height * 0.50f),
                durationMillis = 320L,
            )
        }
        composeRule.runOnIdle {
            assertEquals(9f, currentSettings.zoomLevel, 0.001f)
            assertEquals(WidgetLocationSource.CURRENT_GPS, currentSettings.locationSource)
        }

        // Symmetric pinch inward in GPS mode zooms out without changing locationSource
        composeRule.onNodeWithContentDescription("Widget map preview").performTouchInput {
            pinch(
                start0 = Offset(width * 0.10f, height * 0.50f),
                end0 = Offset(width * 0.35f, height * 0.50f),
                start1 = Offset(width * 0.90f, height * 0.50f),
                end1 = Offset(width * 0.65f, height * 0.50f),
                durationMillis = 80L,
            )
        }
        composeRule.runOnIdle {
            assertTrue("Expected pinch inward to decrease zoom below 9, was ${currentSettings.zoomLevel}", currentSettings.zoomLevel < 9f)
            assertEquals(WidgetLocationSource.CURRENT_GPS, currentSettings.locationSource)
            assertNull(currentSettings.pinnedLat)
            assertNull(currentSettings.pinnedLon)
        }

        // Pinch inward at MIN_CONFIG_ZOOM clamps at 6f
        composeRule.runOnIdle { currentSettings = currentSettings.copy(zoomLevel = 6f) }
        composeRule.onNodeWithContentDescription("Widget map preview").performTouchInput {
            pinch(
                start0 = Offset(width * 0.10f, height * 0.50f),
                end0 = Offset(width * 0.35f, height * 0.50f),
                start1 = Offset(width * 0.90f, height * 0.50f),
                end1 = Offset(width * 0.65f, height * 0.50f),
                durationMillis = 80L,
            )
        }
        composeRule.runOnIdle {
            assertEquals(6f, currentSettings.zoomLevel, 0.001f)
            assertEquals(WidgetLocationSource.CURRENT_GPS, currentSettings.locationSource)
        }
    }

    @Test
    fun panPreviewCenter_handlesInvalidInputsZeroTileSizeAndPolarBounds() {
        val (nanLat, nanLon) = panPreviewCenter(
            lat = Double.NaN,
            lon = Double.POSITIVE_INFINITY,
            zoom = 10,
            dragDxPx = 10f,
            dragDyPx = 10f,
        )
        assertTrue(nanLat.isFinite() && nanLat in -85.0..85.0)
        assertTrue(nanLon.isFinite() && nanLon in -180.0..180.0)

        val (northClamp, _) = panPreviewCenter(
            lat = 84.9,
            lon = 0.0,
            zoom = 1, // clamped to 2
            dragDxPx = 0f,
            dragDyPx = 5000f,
            tileSizePx = 0, // clamped to 1
        )
        assertTrue(northClamp <= 85.0)

        val (southClamp, _) = panPreviewCenter(
            lat = -84.9,
            lon = 0.0,
            zoom = 25, // clamped to 17
            dragDxPx = 0f,
            dragDyPx = -5000f,
            tileSizePx = 256,
        )
        assertTrue(southClamp >= -85.0)
    }

    @Test
    fun configActivity_finishesCanceledWhenExtrasMissing() {
        val activity = Robolectric.buildActivity(
            GeoWidgetConfigActivity::class.java,
            Intent(),
        ).create().get()

        assertTrue(activity.isFinishing)
        assertEquals(Activity.RESULT_CANCELED, Shadows.shadowOf(activity).resultCode)
    }

    @Test
    fun configActivity_finishesCanceledWhenActionIntentOmitsWidgetId() {
        val activity = Robolectric.buildActivity(
            GeoWidgetConfigActivity::class.java,
            Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE),
        ).create().get()

        assertTrue(activity.isFinishing)
        assertEquals(Activity.RESULT_CANCELED, Shadows.shadowOf(activity).resultCode)
    }

    @Test
    fun configActivity_finishesCanceledWhenWidgetIdIsInvalid() {
        val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).putExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        )
        val activity = Robolectric.buildActivity(
            GeoWidgetConfigActivity::class.java,
            intent,
        ).create().get()

        assertTrue(activity.isFinishing)
        assertEquals(Activity.RESULT_CANCELED, Shadows.shadowOf(activity).resultCode)
    }
}
