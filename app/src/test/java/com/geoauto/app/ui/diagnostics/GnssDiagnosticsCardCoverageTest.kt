package com.geoauto.app.ui.diagnostics

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.geoauto.app.location.ConstellationStats
import com.geoauto.app.location.GnssConstellation
import com.geoauto.app.location.GnssMonitorState
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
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
class GnssDiagnosticsCardCoverageTest {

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
    fun nonActiveStates_renderExpectedProviderAndStatusCopy() {
        var currentState by mutableStateOf<GnssMonitorState>(GnssMonitorState.FinePermissionRequired)
        var currentProvider by mutableStateOf<String?>(null)

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                GnssDiagnosticsCard(
                    state = currentState,
                    activeProvider = currentProvider,
                    accuracyMeters = null,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("GNSS & location engine").assertIsDisplayed()
        composeRule.onNodeWithText("No active provider").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Precise location permission is needed to inspect satellite telemetry. " +
                "Coarse or manual map browsing remains available.",
        ).assertIsDisplayed()

        composeRule.runOnUiThread {
            currentProvider = "gps"
            currentState = GnssMonitorState.HardwareUnavailable
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("GPS").assertIsDisplayed()
        composeRule.onNodeWithText("This device does not expose a GNSS receiver.").assertIsDisplayed()

        composeRule.runOnUiThread {
            currentState = GnssMonitorState.LocationDisabled
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(
            "Location is turned off. Enable device location to receive satellite updates.",
        ).assertIsDisplayed()

        composeRule.runOnUiThread {
            currentState = GnssMonitorState.Standby
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(
            "Receiver is in standby. Satellite telemetry appears while location tracking is active.",
        ).assertIsDisplayed()

        composeRule.runOnUiThread {
            currentState = GnssMonitorState.CallbackFailed
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(
            "The system did not start satellite status updates. Reopen Diagnostics or check device location settings.",
        ).assertIsDisplayed()
    }

    @Test
    fun activeState_withAllMetricsAndConstellations_rendersFormattedTelemetry() {
        val activeState = GnssMonitorState.Active(
            visibleTotal = 14,
            usedInFixTotal = 9,
            ttffMillis = 2500,
            meanUsedCn0DbHz = 34.5f,
            constellations = listOf(
                ConstellationStats(
                    constellation = GnssConstellation.GPS,
                    visibleCount = 8,
                    usedInFixCount = 6,
                ),
                ConstellationStats(
                    constellation = GnssConstellation.GALILEO,
                    visibleCount = 6,
                    usedInFixCount = 3,
                ),
            ),
            updatedAtRealtimeMs = 123_456L,
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                GnssDiagnosticsCard(
                    state = activeState,
                    activeProvider = "fused",
                    accuracyMeters = 4.8f,
                    modifier = Modifier,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("GNSS & location engine").assertIsDisplayed()
        composeRule.onNodeWithText("FUSED").assertIsDisplayed()
        composeRule.onNodeWithText("Used / visible").assertIsDisplayed()
        composeRule.onNodeWithText("9 / 14").assertIsDisplayed()
        composeRule.onNodeWithText("Accuracy").assertIsDisplayed()
        composeRule.onNodeWithText("±4 m").assertIsDisplayed()
        composeRule.onNodeWithText("Average signal").assertIsDisplayed()
        composeRule.onNodeWithText("34.5 dB-Hz").assertIsDisplayed()
        composeRule.onNodeWithText("Time to first fix").assertIsDisplayed()
        composeRule.onNodeWithText("2.5 s").assertIsDisplayed()
        composeRule.onNodeWithText("GPS: 6 used, 8 visible").assertIsDisplayed()
        composeRule.onNodeWithText("Galileo: 3 used, 6 visible").assertIsDisplayed()
    }

    @Test
    fun activeState_handlesUnavailableMetricsEmptyConstellationsAndAccuracyGuards() {
        var accuracy by mutableStateOf<Float?>(null)
        val activeWithoutOptionals = GnssMonitorState.Active(
            visibleTotal = 3,
            usedInFixTotal = 0,
            ttffMillis = null,
            meanUsedCn0DbHz = null,
            constellations = emptyList(),
            updatedAtRealtimeMs = 200_000L,
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                GnssDiagnosticsCard(
                    state = activeWithoutOptionals,
                    activeProvider = "gps",
                    accuracyMeters = accuracy,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("0 / 3").assertIsDisplayed()
        assertEquals(
            3,
            composeRule.onAllNodesWithText("Unavailable").fetchSemanticsNodes().size,
        )
        composeRule.onAllNodesWithText("Unavailable")[0].assertIsDisplayed()
        composeRule.onNodeWithText("used,", substring = true).assertDoesNotExist()

        composeRule.runOnUiThread { accuracy = 0f }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("±0 m").assertIsDisplayed()
        assertEquals(
            2,
            composeRule.onAllNodesWithText("Unavailable").fetchSemanticsNodes().size,
        )

        composeRule.runOnUiThread { accuracy = -1.5f }
        composeRule.waitForIdle()
        assertEquals(
            3,
            composeRule.onAllNodesWithText("Unavailable").fetchSemanticsNodes().size,
        )

        composeRule.runOnUiThread { accuracy = Float.NaN }
        composeRule.waitForIdle()
        assertEquals(
            3,
            composeRule.onAllNodesWithText("Unavailable").fetchSemanticsNodes().size,
        )

        composeRule.runOnUiThread { accuracy = Float.POSITIVE_INFINITY }
        composeRule.waitForIdle()
        assertEquals(
            3,
            composeRule.onAllNodesWithText("Unavailable").fetchSemanticsNodes().size,
        )
    }
}
