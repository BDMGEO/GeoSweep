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
import com.geoauto.app.data.LocationSessionState
import org.json.JSONObject
import androidx.compose.ui.test.onNodeWithText
import com.geoauto.app.location.ConstellationStats
import com.geoauto.app.location.GnssConstellation
import com.geoauto.app.location.GnssMonitorState
import com.geoauto.app.location.GnssDiagnosticsState
import com.geoauto.app.location.GnssCapabilitySummary
import com.geoauto.app.location.GnssMeasurementSummary
import com.geoauto.app.location.NmeaSummary
import com.geoauto.app.location.GnssIntegrityTelemetry
import com.geoauto.app.location.GnssIntegrityAlert
import com.geoauto.app.location.GnssIntegrityAlertKind
import com.geoauto.app.location.GnssIntegritySeverity
import com.geoauto.app.location.LocationTelemetry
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

    @Test
    fun snapshotActionsExposePrivacyNmeaResetAndTrackingChoices() {
        var tracking by mutableStateOf(false)
        val trackingChanges = mutableListOf<Boolean>()
        val live = LocationState.Live(40.123456, -105.987654, provider = "private-provider")
        val diagnostics = com.geoauto.app.location.GnssDiagnosticsState(
            capabilities = com.geoauto.app.location.GnssCapabilitySummary(rawMeasurements = true),
            latestNmea = "Waiting for a receiver sentence.",
        )
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                GnssDiagnosticsCard(
                    active, "gps", 10f,
                    Modifier.verticalScroll(rememberScrollState()),
                    diagnostics = diagnostics,
                    session = LocationSessionState(location = live),
                    fullTracking = tracking,
                    onTrackingChange = { tracking = it; trackingChanges += it },
                )
            }
        }

        composeRule.onNodeWithContentDescription("GNSS snapshot options").performScrollTo().performClick()
        composeRule.onNodeWithText("Include Coordinates Once").performScrollTo().performClick()
        // The checkbox keeps the menu open for JSON export. Dismiss it before copying.
        composeRule.onNodeWithContentDescription("GNSS snapshot options").performClick()
        composeRule.onNodeWithText("Copy With Coordinates").performScrollTo().performClick()
        composeRule.onNodeWithText("Snapshot copied.").assertExists()
        composeRule.onNodeWithText("Copy Redacted Snapshot").assertExists()

        composeRule.onNodeWithContentDescription("GNSS snapshot options").performScrollTo().performClick()
        composeRule.onNodeWithText("View NMEA").performScrollTo().performClick()
        composeRule.onNodeWithText("Live NMEA", substring = true).assertExists()
        composeRule.onNodeWithText("Close").performClick()

        composeRule.onNodeWithContentDescription("GNSS snapshot options").performScrollTo().performClick()
        composeRule.onNodeWithText("Clear Aiding Data", substring = true).performScrollTo().performClick()
        composeRule.onNodeWithText("Clear GNSS Aiding Data?").assertExists()
        composeRule.onNodeWithText("Request Reset").performClick()
        composeRule.onNodeWithText("Reset requested. Receiver support varies.").assertExists()

        composeRule.onNodeWithContentDescription("GNSS snapshot options").performScrollTo().performClick()
        composeRule.onNodeWithText("Continuous Phase", substring = true).performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals(listOf(true), trackingChanges) }
    }

    @Test
    fun labLensRendersRawMeasurementsIntegrityNmeaAndLocationDetails() {
        val diagnostics = GnssDiagnosticsState(
            capabilities = GnssCapabilitySummary(
                rawMeasurements = true, navigationMessages = true, antennaInfo = true,
                satelliteBlocklist = true, correlationVectors = true, measurementCorrections = true,
                satellitePvt = true, lowPowerMode = true, signalTypes = listOf("GPS L1", "Galileo E5a"),
            ),
            measurement = GnssMeasurementSummary(
                satelliteCount = 2, constellationCounts = mapOf("GPS" to 1, "GALILEO" to 1),
                meanCn0DbHz = 31f, meanBasebandCn0DbHz = 28f,
                carrierFrequenciesHz = listOf(1_575_420_000f, 1_176_450_000f),
                clockBiasNs = 2.5, clockDriftNsPerSecond = 0.5, clockTimeNanos = 123L,
                clockFullBiasNanos = -100L, clockLeapSeconds = 18, clockBiasUncertaintyNs = 1.5,
                clockDiscontinuityCount = 2, multipathSatellites = setOf("GPS" to 5),
                cycleSlips = 1, resets = 2, halfCyclesResolved = 1, interSignalBiasNs = 0.25,
                agcDb = listOf(-5.0, -10.0), receivedAtRealtimeMs = 10L,
            ),
            nmea = NmeaSummary("GGA", fixQuality = 4, fixMode = 3, satellitesUsed = 8,
                hdop = 0.8, pdop = 1.2, vdop = 0.9, altitudeM = 1_600.0, geoidSeparationM = 50.0),
            integrity = GnssIntegrityTelemetry(
                alerts = listOf(GnssIntegrityAlert(GnssIntegrityAlertKind.MULTIPATH,
                    GnssIntegritySeverity.WARNING, "Multipath indicator", "Receiver marked a reflected signal.")),
                agcDeltaDb = 1.2, cn0DeltaDbHz = -2f, clockResidualNs = 3.0,
                navigationTimeOffsetMs = 18.0, navigationTimeOffsetDeltaMs = 1.0,
                networkGpsDistanceMeters = 42.0, adrValidCount = 2, phaseValidCount = 1,
                multipathCount = 1, measurementCount = 2,
            ),
        )
        val live = LocationState.Live(40.0, -105.0, provider = "gps", accuracyMeters = 4f,
            fixTimestampMs = 1_700_000_000_000L)
        val telemetry = LocationTelemetry("gps", false, 1_650.0, 1_600.0, 50.0, 3f,
            2_000L, 123_000L, cadenceHz = 1.0, speedMps = 4f, speedAccuracyMps = 0.5f,
            bearingDeg = 90f, bearingAccuracyDeg = 2f, mslAltitudeAccuracyM = 4f)

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                GnssLabLens(active, diagnostics, live, Modifier.verticalScroll(rememberScrollState()), telemetry)
            }
        }
        listOf(
            "Satellite geometry", "HDOP", "Raw GNSS", "Receiver signals: GPS L1, Galileo E5a", "Raw channels",
            "Carrier bands", "Cycle slips", "Multipath flags",
            "WARNING · Multipath indicator", "Provider", "Fix age", "WGS84 h", "NMEA MSL", "RTK fixed",
        ).forEach { composeRule.onNodeWithText(it).performScrollTo().assertIsDisplayed() }
        composeRule.onNodeWithContentDescription("Automatic gain control average", substring = true)
            .performScrollTo().assertIsDisplayed()
    }
}
