package com.geoauto.app.ui.diagnostics

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithContentDescription
import com.geoauto.app.location.GnssSignal
import com.geoauto.app.data.LocationState
import org.json.JSONObject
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
        composeRule.onNodeWithText("GPS (GNSS)").assertIsDisplayed()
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

    private val active = GnssMonitorState.Active(
        visibleTotal = 6,
        usedInFixTotal = 5,
        ttffMillis = null,
        meanUsedCn0DbHz = 29.5f,
        constellations = listOf(
            ConstellationStats(GnssConstellation.GPS, 5, 5),
            ConstellationStats(GnssConstellation.BEIDOU, 1, 0),
        ),
        updatedAtRealtimeMs = 123_456L,
        signals = (1..4).map {
            GnssSignal("GPS", it, 29.5f, it * 15f, it * 85f, true, 1575.42e6f)
        } + GnssSignal("GPS", 1, 29.5f, 15f, 85f, true, 1176.45e6f) +
            GnssSignal("BEIDOU", 3, 18f, 25f, 47f, false, null),
    )

    @Test
    @Config(qualifiers = "w360dp-h800dp")
    fun activeDashboard_explainsWarmFixAndShowsDistinctChannels() {
        var state by mutableStateOf(active)
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                GnssDiagnosticsCard(state, "fused", 10f, Modifier.verticalScroll(rememberScrollState()))
            }
        }
        listOf("FUSED (Platform)", "Warm Lock", "5 / 6", "4 / 5 unique SVs", "±10.0 m",
            "95% radius ≈ 16.2 m", "29.5 dB-Hz").forEach {
            composeRule.onNodeWithText(it).performScrollTo().assertIsDisplayed()
        }
        composeRule.onNodeWithText("Why 0/1 BeiDou?").performScrollTo().performClick()
        composeRule.onNodeWithText("Android does not report the reason.", substring = true).assertExists()
        composeRule.runOnIdle { state = active.copy(ttffMillis = 2500) }
        composeRule.onNodeWithText("2.5 s").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("TTFF & Lock").assertDoesNotExist()
        for (label in listOf("Skyplot", "Spectrum", "Lab", "Overview")) {
            composeRule.onNodeWithText(label).performScrollTo().performClick()
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithContentDescription("GNSS snapshot options").performScrollTo().performClick()
        composeRule.onNodeWithText("Export Redacted JSON").assertExists()
    }

    @Test
    fun noLock_invalidAccuracyNeverProducesRadius() {
        var accuracy by mutableStateOf<Float?>(null)
        val searching = active.copy(usedInFixTotal = 0, signals = active.signals.map { it.copy(used = false) },
            meanUsedCn0DbHz = null, constellations = emptyList())
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                GnssDiagnosticsCard(searching, "gps", accuracy, Modifier.verticalScroll(rememberScrollState()))
            }
        }
        composeRule.onNodeWithText("No GNSS Lock").assertExists()
        composeRule.onNodeWithText("0 / 6").assertExists()
        for (value in listOf(null, -1.5f, Float.NaN, Float.POSITIVE_INFINITY)) {
            composeRule.runOnIdle { accuracy = value }
            composeRule.onNodeWithText("95% radius", substring = true).assertDoesNotExist()
        }
        composeRule.runOnIdle { accuracy = 0f }
        composeRule.onNodeWithText("±0.0 m").assertExists()
    }

    @Test
    @Config(qualifiers = "w800dp-h1000dp")
    fun largeDisplayAndLargeTextExposeAllFourLenses() {
        var scale by mutableStateOf(1.5f)
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                    GnssDiagnosticsCard(active, "gps", 10f, Modifier.verticalScroll(rememberScrollState()))
                }
            }
        }
        for (fontScale in listOf(1.5f, 2f)) {
            composeRule.runOnIdle { scale = fontScale }
            listOf("Overview", "Skyplot", "Spectrum", "Lab", "Copy Redacted Snapshot").forEach {
                composeRule.onNodeWithText(it).performScrollTo().assertIsDisplayed()
            }
            composeRule.onNodeWithContentDescription("Polar skyplot.", substring = true).assertExists()
        }
    }

    @Test
    fun snapshotRequiresExplicitCoordinatesAndKeepsChannelCounts() {
        val fix = LocationState.Live(40.123456, -105.987654, provider = "secret-provider")
        val redacted = JSONObject(gnssSnapshot(active, 60, 10f, null))
        assertEquals(false, redacted.has("latitude"))
        assertEquals(false, redacted.has("longitude"))
        assertEquals(5, redacted.getInt("channelsUsed"))
        assertEquals(4, redacted.getInt("satellitesUsed"))
        val precise = JSONObject(gnssSnapshot(active, 60, 10f, null, fix))
        assertEquals(fix.latitude, precise.getDouble("latitude"), 0.0)
        assertEquals(fix.longitude, precise.getDouble("longitude"), 0.0)
        assertEquals(false, precise.toString().contains("secret-provider"))
    }
}
