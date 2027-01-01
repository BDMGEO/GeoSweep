package com.geoauto.app.ui.identify

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composer
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w480dp-h800dp")
class OgcPointIdentifySheetCoverageTest {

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

    @Test
    fun pointIdentifyPreview_rendersSuccessReadingsAndLiveBadge() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Box(modifier = Modifier.width(360.dp)) {
                    InvokePreview(methodName = "PointIdentifyPreview")
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Point Identify").assertIsDisplayed()
        composeRule.onNodeWithText("POINT(-75.5602 39.0707)").assertIsDisplayed()
        composeRule.onNodeWithText("TEMP").assertIsDisplayed()
        composeRule.onNodeWithText("68.4 °F").assertIsDisplayed()
        composeRule.onNodeWithText("WIND").assertIsDisplayed()
        composeRule.onNodeWithText("14 kt NW").assertIsDisplayed()
        composeRule.onNodeWithText("PRECIP").assertIsDisplayed()
        composeRule.onNodeWithText("0.42 in/hr").assertIsDisplayed()
        composeRule.onNodeWithText("DEWPOINT").assertIsDisplayed()
        composeRule.onNodeWithText("61.0 °F").assertIsDisplayed()
        composeRule.onNodeWithText("NOAA / NWS OGC API - EDR").assertIsDisplayed()
        composeRule.onNodeWithText("LIVE").assertIsDisplayed()
    }

    @Test
    fun pointIdentifyLoadingPreview_rendersSkeletonAndQueryingMessage() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Box(modifier = Modifier.width(360.dp)) {
                    InvokePreview(methodName = "PointIdentifyLoadingPreview")
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(900L)

        composeRule.onNodeWithText("Point Identify").assertIsDisplayed()
        composeRule.onNodeWithText("POINT(-75.5602 39.0707)").assertIsDisplayed()
        composeRule.onNodeWithText("Querying OGC API - EDR…").assertIsDisplayed()
    }

    @Test
    fun pointIdentifySheetContent_recompositionAndSuccessDefaultsCoverRemainingPaths() {
        val defaultSuccess = PointIdentifyUiState.Success(
            crs84Point = "POINT(-75.560200 39.070700)",
            readings = listOf(IdentifyTelemetryReading("Temp", "20.0 °C")),
        )
        assertEquals("NOAA / NWS OGC API - EDR", defaultSuccess.attribution)
        assertTrue(defaultSuccess.isLive)
        assertFalse(defaultSuccess.isStale)

        val partialDefaultSuccess = PointIdentifyUiState.Success(
            crs84Point = "POINT(-75.560200 39.070700)",
            readings = emptyList(),
            isLive = false,
        )
        assertEquals("NOAA / NWS OGC API - EDR", partialDefaultSuccess.attribution)
        assertFalse(partialDefaultSuccess.isLive)
        assertFalse(partialDefaultSuccess.isStale)

        composeRule.mainClock.autoAdvance = false
        var currentState by mutableStateOf<PointIdentifyUiState>(
            PointIdentifyUiState.Loading("POINT(-105.000000 40.000000)"),
        )
        var unitSystem by mutableStateOf(MeasurementSystem.IMPERIAL)
        var contentModifier by mutableStateOf<Modifier>(Modifier.padding(2.dp))
        var recomposeTick by mutableIntStateOf(0)
        var retryClicks = 0
        var switchServerClicks = 0

        composeRule.setContent {
            val tick = recomposeTick
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                Box(modifier = Modifier.width(360.dp)) {
                    if (tick >= 0) {
                        PointIdentifySheetContent(
                            state = currentState,
                            unitSystem = unitSystem,
                            onSelectUnitSystem = { unitSystem = it },
                            onRetry = { retryClicks++ },
                            onSwitchServer = { switchServerClicks++ },
                            modifier = contentModifier,
                        )
                    }
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(900L)
        composeRule.onNodeWithText("Querying OGC API - EDR…").assertIsDisplayed()

        // Recompose parent with unchanged PointIdentifySheetContent args to exercise skip path.
        composeRule.runOnUiThread { recomposeTick++ }
        composeRule.mainClock.advanceTimeBy(100L)
        composeRule.onNodeWithText("Querying OGC API - EDR…").assertIsDisplayed()

        // Recompose into Success with default optional parameters, then re-enable autoAdvance
        // once Loading's infinite transition has been disposed.
        composeRule.runOnUiThread {
            unitSystem = MeasurementSystem.METRIC
            contentModifier = Modifier.padding(4.dp)
            currentState = defaultSuccess
        }
        composeRule.mainClock.advanceTimeBy(100L)
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        composeRule.onNodeWithText("20.0 °C").assertIsDisplayed()
        composeRule.onNodeWithText("LIVE").assertIsDisplayed()

        // Recompose into Error and trigger actions.
        composeRule.runOnUiThread {
            currentState = PointIdentifyUiState.Error(
                crs84Point = "POINT(-105.000000 40.000000)",
                message = "Temporary upstream error",
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Temporary upstream error").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").performClick()
        composeRule.onNodeWithText("Switch Server").performClick()

        assertEquals(1, retryClicks)
        assertEquals(1, switchServerClicks)
    }

    @Composable
    private fun InvokePreview(methodName: String) {
        val composer = currentComposer
        val method = Class.forName("com.geoauto.app.ui.identify.OgcPointIdentifySheetKt")
            .getDeclaredMethod(
                methodName,
                Composer::class.java,
                Int::class.javaPrimitiveType,
            )
        method.isAccessible = true
        method.invoke(null, composer, 0)
    }
}
