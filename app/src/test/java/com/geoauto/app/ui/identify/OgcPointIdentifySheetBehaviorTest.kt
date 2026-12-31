package com.geoauto.app.ui.identify

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.data.CoverageAxis
import com.geoauto.app.data.CoverageJson
import com.geoauto.app.data.CoverageParameter
import com.geoauto.app.data.CoverageRange
import com.geoauto.app.data.CoverageValue
import com.geoauto.app.data.DefaultEndpoints
import com.geoauto.app.data.EdrResult
import com.geoauto.app.ui.TimedOgcPointIdentifySheet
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
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class OgcPointIdentifySheetBehaviorTest {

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
    fun loadingState_displaysFormattedPointAndQueryingMessage() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Box(modifier = Modifier.width(360.dp)) {
                    PointIdentifySheetContent(
                        state = PointIdentifyUiState.Loading(
                            crs84Point = "POINT(-75.560200 39.070700)",
                        ),
                        unitSystem = MeasurementSystem.IMPERIAL,
                        onSelectUnitSystem = {},
                        onRetry = {},
                        onSwitchServer = {},
                    )
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(900L)

        composeRule.onNodeWithText("Point Identify").assertIsDisplayed()
        composeRule.onNodeWithText("POINT(-75.5602 39.0707)").assertIsDisplayed()
        composeRule.onNodeWithText("Querying OGC API - EDR…").assertIsDisplayed()
    }

    @Test
    fun successState_liveFourReadingsRendersInNightHud() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Box(modifier = Modifier.width(360.dp)) {
                    PointIdentifySheetContent(
                        state = PointIdentifyUiState.Success(
                            crs84Point = "POINT(-105.270500 40.015000)",
                            readings = listOf(
                                IdentifyTelemetryReading("Temp", "68.4 °F"),
                                IdentifyTelemetryReading("Wind", "14 mph NW"),
                                IdentifyTelemetryReading("Precip", "0.42 in/hr"),
                                IdentifyTelemetryReading("Dewpoint", "61.0 °F"),
                            ),
                            attribution = "NOAA / NWS OGC API - EDR",
                            isLive = true,
                            isStale = false,
                        ),
                        unitSystem = MeasurementSystem.IMPERIAL,
                        onSelectUnitSystem = {},
                        onRetry = {},
                        onSwitchServer = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("POINT(-105.2705 40.0150)").assertIsDisplayed()
        composeRule.onNodeWithText("TEMP").assertIsDisplayed()
        composeRule.onNodeWithText("68.4 °F").assertIsDisplayed()
        composeRule.onNodeWithText("WIND").assertIsDisplayed()
        composeRule.onNodeWithText("14 mph NW").assertIsDisplayed()
        composeRule.onNodeWithText("PRECIP").assertIsDisplayed()
        composeRule.onNodeWithText("0.42 in/hr").assertIsDisplayed()
        composeRule.onNodeWithText("DEWPOINT").assertIsDisplayed()
        composeRule.onNodeWithText("61.0 °F").assertIsDisplayed()
        composeRule.onNodeWithText("NOAA / NWS OGC API - EDR").assertIsDisplayed()
        composeRule.onNodeWithText("LIVE").assertIsDisplayed()
    }

    @Test
    fun successState_staleSingleReadingAndMissingSentinelInDaylight() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                Box(modifier = Modifier.width(360.dp)) {
                    PointIdentifySheetContent(
                        state = PointIdentifyUiState.Success(
                            crs84Point = "POINT(-- --)",
                            readings = listOf(
                                IdentifyTelemetryReading("Pressure", "—"),
                            ),
                            attribution = "Custom EDR Host",
                            isLive = false,
                            isStale = true,
                        ),
                        unitSystem = MeasurementSystem.METRIC,
                        onSelectUnitSystem = {},
                        onRetry = {},
                        onSwitchServer = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("POINT(-- --)").assertIsDisplayed()
        composeRule.onNodeWithText("PRESSURE").assertIsDisplayed()
        composeRule.onNodeWithText("—").assertIsDisplayed()
        composeRule.onNodeWithText("Custom EDR Host").assertIsDisplayed()
        composeRule.onNodeWithText("STALE").assertIsDisplayed()
    }

    @Test
    fun successState_cachedOddReadingsCoversRemainingIconBranches() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                Box(modifier = Modifier.width(360.dp)) {
                    PointIdentifySheetContent(
                        state = PointIdentifyUiState.Success(
                            crs84Point = "POINT(-75.5602 39.0707)",
                            readings = listOf(
                                IdentifyTelemetryReading("SST", "20.2 °C"),
                                IdentifyTelemetryReading("Humidity", "74 %"),
                                IdentifyTelemetryReading("Rain Rate", "3.2 mm/hr"),
                            ),
                            attribution = "Open-Meteo",
                            isLive = false,
                            isStale = false,
                        ),
                        unitSystem = MeasurementSystem.METRIC,
                        onSelectUnitSystem = {},
                        onRetry = {},
                        onSwitchServer = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("SST").assertIsDisplayed()
        composeRule.onNodeWithText("HUMIDITY").assertIsDisplayed()
        composeRule.onNodeWithText("RAIN RATE").assertIsDisplayed()
        composeRule.onNodeWithText("CACHED").assertIsDisplayed()
    }

    @Test
    fun errorState_triggersRetryAndSwitchServerCallbacks() {
        var retryClicks = 0
        var switchServerClicks = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Box(modifier = Modifier.width(360.dp)) {
                    PointIdentifySheetContent(
                        state = PointIdentifyUiState.Error(
                            crs84Point = "POINT(-105.000000 40.000000)",
                            message = "Rate limited — retry in 30s (HTTP 429)",
                        ),
                        unitSystem = MeasurementSystem.IMPERIAL,
                        onSelectUnitSystem = {},
                        onRetry = { retryClicks++ },
                        onSwitchServer = { switchServerClicks++ },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Endpoint unavailable").assertIsDisplayed()
        composeRule.onNodeWithText("Rate limited — retry in 30s (HTTP 429)").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").performClick()
        composeRule.onNodeWithText("Switch Server").performClick()

        assertEquals(1, retryClicks)
        assertEquals(1, switchServerClicks)
    }

    @Test
    fun modalOgcPointIdentifySheet_rendersAndFiresActionsInDaylight() {
        var retryClicks = 0
        var switchServerClicks = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                OgcPointIdentifySheet(
                    state = PointIdentifyUiState.Error(
                        crs84Point = "POINT(-80.191800 25.761700)",
                        message = "Upstream 503",
                    ),
                    unitSystem = MeasurementSystem.METRIC,
                    onSelectUnitSystem = {},
                    onRetry = { retryClicks++ },
                    onSwitchServer = { switchServerClicks++ },
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("POINT(-80.1918 25.7617)").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").performClick()
        composeRule.onNodeWithText("Switch Server").performClick()

        assertEquals(1, retryClicks)
        assertEquals(1, switchServerClicks)
    }

    @Test
    fun timedSheet_requestIdMismatchShowsSurfaceChangeErrorAndRetry() {
        composeRule.mainClock.autoAdvance = false
        var retryClicks = 0
        var switchServerClicks = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                TimedOgcPointIdentifySheet(
                    targetLat = 40.0150,
                    targetLon = -105.2705,
                    isIdentifying = false,
                    stateIdentifyRequestId = 2L,
                    identifyRequestId = 1L,
                    identifyAttribution = null,
                    edrBaseUrl = DefaultEndpoints.NOAA_NWS_BASE_URL,
                    lastEdrResult = null,
                    lastIdentifyCoverage = null,
                    lastIdentifySummary = "",
                    unitSystem = MeasurementSystem.IMPERIAL,
                    onSelectUnitSystem = {},
                    onRetry = { retryClicks++ },
                    onSwitchServer = { switchServerClicks++ },
                    onDismiss = {},
                )
            }
        }
        composeRule.mainClock.advanceTimeBy(1_200L)

        composeRule.onNodeWithText("Identify changed on another surface. Tap Retry to query this point.")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Retry").performClick()
        composeRule.onNodeWithText("Switch Server").performClick()

        assertEquals(1, retryClicks)
        assertEquals(1, switchServerClicks)
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun timedSheet_derivesCustomHostAttributionAndTicksClock() {
        composeRule.mainClock.autoAdvance = false

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                TimedOgcPointIdentifySheet(
                    targetLat = 39.0707,
                    targetLon = -75.5602,
                    isIdentifying = false,
                    stateIdentifyRequestId = 5L,
                    identifyRequestId = 5L,
                    identifyAttribution = null,
                    edrBaseUrl = "https://edr.custom-station.org/collections/surface",
                    lastEdrResult = EdrResult.Success(
                        summary = "TMP: 22.0 C",
                        timestampIso = Instant.now().minusSeconds(5).toString(),
                        rawJson = "{}",
                        coverage = null,
                    ),
                    lastIdentifyCoverage = null,
                    lastIdentifySummary = "TMP: 22.0 C",
                    unitSystem = MeasurementSystem.METRIC,
                    onSelectUnitSystem = {},
                    onRetry = {},
                    onSwitchServer = {},
                    onDismiss = {},
                )
            }
        }
        composeRule.mainClock.advanceTimeBy(1_500L)

        composeRule.onNodeWithText("edr.custom-station.org").assertIsDisplayed()
        composeRule.onNodeWithText("22.0 °C").assertIsDisplayed()
        composeRule.onNodeWithText("LIVE").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun timedSheet_usesBuiltInFallbackLabelForKnownHostsAndExplicitAttributionWhenProvided() {
        composeRule.mainClock.autoAdvance = false

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                TimedOgcPointIdentifySheet(
                    targetLat = 39.0707,
                    targetLon = -75.5602,
                    isIdentifying = false,
                    stateIdentifyRequestId = 7L,
                    identifyRequestId = 7L,
                    identifyAttribution = null,
                    edrBaseUrl = DefaultEndpoints.NOAA_NWS_BASE_URL,
                    lastEdrResult = null,
                    lastIdentifyCoverage = null,
                    lastIdentifySummary = "Status: Clear",
                    unitSystem = MeasurementSystem.IMPERIAL,
                    onSelectUnitSystem = {},
                    onRetry = {},
                    onSwitchServer = {},
                    onDismiss = {},
                )
            }
        }
        composeRule.mainClock.advanceTimeBy(1_200L)

        composeRule.onNodeWithText("NOAA / NWS & Open-Meteo").assertIsDisplayed()
        composeRule.onNodeWithText("CACHED").assertIsDisplayed()
    }

    // --- EdrTelemetryMapper exhaustive branch coverage ---

    @Test
    fun mapper_handlesOfflineQueryingAndRetryableFallbackErrors() {
        val offline = EdrTelemetryMapper.map(
            lat = 40.0,
            lon = -105.0,
            isLoading = false,
            edrResult = EdrResult.Offline("Device offline"),
            coverage = null,
            fallbackSummary = null,
        ) as PointIdentifyUiState.Error
        assertEquals("Device offline", offline.message)

        val querying = EdrTelemetryMapper.map(
            lat = 40.0,
            lon = -105.0,
            isLoading = false,
            edrResult = null,
            coverage = null,
            fallbackSummary = "Querying NOAA station…",
        )
        assertTrue(querying is PointIdentifyUiState.Loading)

        for (summary in listOf(
            "EDR Error: HTTP 502",
            "Rate limited by gateway",
            "Offline: no network",
            "Request failed due to EDR timeout",
        )) {
            val error = EdrTelemetryMapper.map(
                lat = 40.0,
                lon = -105.0,
                isLoading = false,
                edrResult = null,
                coverage = null,
                fallbackSummary = summary,
            )
            assertTrue("Expected Error for '$summary'", error is PointIdentifyUiState.Error)
            assertEquals(summary, (error as PointIdentifyUiState.Error).message)
        }
    }

    @Test
    fun mapper_handlesOutOfBoundsCoordsBlankAttributionAndSummaryParsing() {
        val emptySummary = EdrTelemetryMapper.map(
            lat = 95.0,
            lon = 200.0,
            isLoading = false,
            edrResult = null,
            coverage = null,
            fallbackSummary = "Tap map or press Identify Here",
            attribution = "   ",
        ) as PointIdentifyUiState.Success
        assertEquals("POINT(-- --)", emptySummary.crs84Point)
        assertEquals("NOAA / NWS OGC API - EDR", emptySummary.attribution)
        assertEquals(listOf(IdentifyTelemetryReading("Status", "Tap map")), emptySummary.readings)
        assertFalse(emptySummary.isLive)
        assertFalse(emptySummary.isStale)

        val plainText = EdrTelemetryMapper.map(
            lat = 40.0,
            lon = -105.0,
            isLoading = false,
            edrResult = null,
            coverage = null,
            fallbackSummary = "Partly cloudy across foothills",
        ) as PointIdentifyUiState.Success
        assertEquals("Reading", plainText.readings.single().label)
        assertEquals("Partly cloudy a…", plainText.readings.single().value)

        val pipedImperial = EdrTelemetryMapper.map(
            lat = 40.0,
            lon = -105.0,
            isLoading = false,
            edrResult = EdrResult.Success(
                summary = "t2m: 20.0 C | wspd: 10 kt | apcp: 25.4 mm | rh2m: 65 percent",
                timestampIso = null,
                rawJson = "{}",
                coverage = null,
            ),
            coverage = null,
            fallbackSummary = null,
            unitSystem = MeasurementSystem.IMPERIAL,
        ) as PointIdentifyUiState.Success
        assertFalse(pipedImperial.isLive)
        assertTrue(pipedImperial.isStale)
        val map = pipedImperial.readings.associate { it.label to it.value }
        assertEquals("68.0 °F", map["Temp"])
        assertEquals("12 mph", map["Wind"])
        assertEquals("1.00 in", map["Precip"])
        assertEquals("65 %", map["Humidity"])
    }

    @Test
    fun mapper_convertsTemperatureSpeedPrecipPressureVisibilityAndUnknownUnits() {
        val coverage = CoverageJson(
            domainType = "PointSeries",
            axes = mapOf(
                "t" to CoverageAxis("t", listOf(CoverageValue.TextValue("2026-12-07T00:00:00Z"))),
            ),
            parameters = mapOf(
                "t2m" to CoverageParameter("t2m", "Air Temp", null, "kelvin"),
                "wspd" to CoverageParameter("wspd", "Wind Speed", "km/h", null),
                "qpf" to CoverageParameter("qpf", "Rain", "in", null),
                "dpt" to CoverageParameter("dpt", "Dew", "°F", null),
            ),
            ranges = mapOf(
                "t2m" to CoverageRange("t2m", listOf("t"), listOf(1), listOf(CoverageValue.NumberValue(293.15))),
                "wspd" to CoverageRange("wspd", listOf("t"), listOf(1), listOf(CoverageValue.NumberValue(36.0))),
                "qpf" to CoverageRange("qpf", listOf("t"), listOf(1), listOf(CoverageValue.NumberValue(0.5))),
                "dpt" to CoverageRange("dpt", listOf("t"), listOf(1), listOf(CoverageValue.NumberValue(50.0))),
            ),
        )

        val metric = EdrTelemetryMapper.map(
            lat = 40.0,
            lon = -105.0,
            isLoading = false,
            edrResult = null,
            coverage = coverage,
            fallbackSummary = null,
            unitSystem = MeasurementSystem.METRIC,
        ) as PointIdentifyUiState.Success
        val metricMap = metric.readings.associate { it.label to it.value }
        assertEquals("20.0 °C", metricMap["Temp"])
        assertEquals("36 km/h", metricMap["Wind"])
        assertEquals("12.7 mm", metricMap["Precip"])
        assertEquals("10.0 °C", metricMap["Dewpoint"])

        val miscCoverage = CoverageJson(
            domainType = "Point",
            axes = emptyMap(),
            parameters = mapOf(
                "mslp" to CoverageParameter("mslp", "Pressure", "hPa", null),
                "vis" to CoverageParameter("vis", "Visibility", "kilometers", null),
                "cloud_cover_fraction_total" to CoverageParameter(
                    "cloud_cover_fraction_total",
                    "Very long description exceeding fourteen chars",
                    null,
                    null,
                ),
                "ice_flag" to CoverageParameter("ice_flag", "Icing", null, null),
            ),
            ranges = mapOf(
                "mslp" to CoverageRange("mslp", emptyList(), listOf(1), listOf(CoverageValue.NumberValue(1013.25))),
                "vis" to CoverageRange("vis", emptyList(), listOf(1), listOf(CoverageValue.NumberValue(10.5))),
                "cloud_cover_fraction_total" to CoverageRange(
                    "cloud_cover_fraction_total",
                    emptyList(),
                    listOf(2),
                    listOf(CoverageValue.Missing, CoverageValue.Missing),
                ),
                "ice_flag" to CoverageRange(
                    "ice_flag",
                    emptyList(),
                    listOf(1),
                    listOf(CoverageValue.BooleanValue(true)),
                ),
            ),
        )
        val miscState = EdrTelemetryMapper.map(
            lat = 40.0,
            lon = -105.0,
            isLoading = false,
            edrResult = null,
            coverage = miscCoverage,
            fallbackSummary = null,
            unitSystem = MeasurementSystem.IMPERIAL,
        ) as PointIdentifyUiState.Success
        val miscMap = miscState.readings.associate { it.label to it.value }
        assertEquals("1013 hPa", miscMap["Pressure"])
        assertEquals("10.5 kilome", miscMap["Visibility"])
        assertEquals("--", miscMap["cloud cover fr"])
        assertEquals("true", miscMap["Icing"])
    }

    @Test
    fun mapper_handlesVectorWindTrailingMissingCalmUnknownUnitAndTextFallback() {
        val vectorCoverage = CoverageJson(
            domainType = "PointSeries",
            axes = emptyMap(),
            parameters = mapOf(
                "u10" to CoverageParameter("u10", null, "mph", null),
                "v10" to CoverageParameter("v10", null, "mph", null),
                "rh" to CoverageParameter("rh", null, null, null),
                "wx" to CoverageParameter("wx", "Weather", null, null),
            ),
            ranges = mapOf(
                "u10" to CoverageRange(
                    "u10",
                    emptyList(),
                    listOf(2),
                    listOf(CoverageValue.NumberValue(0.0), CoverageValue.Missing),
                ),
                "v10" to CoverageRange(
                    "v10",
                    emptyList(),
                    listOf(2),
                    listOf(CoverageValue.NumberValue(0.0), CoverageValue.NumberValue(5.0)),
                ),
                "rh" to CoverageRange("rh", emptyList(), listOf(1), listOf(CoverageValue.NumberValue(82.0))),
                "wx" to CoverageRange("wx", emptyList(), listOf(1), listOf(CoverageValue.TextValue("Light Snow"))),
            ),
        )
        val calmState = EdrTelemetryMapper.map(
            lat = 40.0,
            lon = -105.0,
            isLoading = false,
            edrResult = null,
            coverage = vectorCoverage,
            fallbackSummary = null,
            unitSystem = MeasurementSystem.IMPERIAL,
        ) as PointIdentifyUiState.Success
        val calmMap = calmState.readings.associate { it.label to it.value }
        assertEquals("0 mph", calmMap["Wind"])
        assertEquals("82 %", calmMap["Humidity"])
        assertEquals("Light Snow", calmMap["Weather"])

        val unknownWindUnitCoverage = CoverageJson(
            domainType = "Point",
            axes = emptyMap(),
            parameters = mapOf(
                "u_wind" to CoverageParameter("u_wind", null, "ft/s", null),
                "v_wind" to CoverageParameter("v_wind", null, "ft/s", null),
                "precip_rate" to CoverageParameter("precip_rate", null, "in/hr", null),
            ),
            ranges = mapOf(
                "u_wind" to CoverageRange("u_wind", emptyList(), listOf(1), listOf(CoverageValue.NumberValue(-10.0))),
                "v_wind" to CoverageRange("v_wind", emptyList(), listOf(1), listOf(CoverageValue.NumberValue(0.0))),
                "precip_rate" to CoverageRange("precip_rate", emptyList(), listOf(1), listOf(CoverageValue.NumberValue(0.5))),
            ),
        )
        val unknownWindState = EdrTelemetryMapper.map(
            lat = 40.0,
            lon = -105.0,
            isLoading = false,
            edrResult = null,
            coverage = unknownWindUnitCoverage,
            fallbackSummary = null,
            unitSystem = MeasurementSystem.METRIC,
        ) as PointIdentifyUiState.Success
        val unknownWindMap = unknownWindState.readings.associate { it.label to it.value }
        assertEquals("10.0 ft/s E", unknownWindMap["Wind"])
        assertEquals("12.7 mm/hr", unknownWindMap["Precip"])
    }

    @Test
    fun mapper_isFreshHandlesOffsetTimestampsInvalidStringsFutureTimestampsAndClockOffset() {
        val now = Instant.parse("2026-12-07T00:05:00Z")

        val offsetSuccess = EdrResult.Success(
            summary = "ok",
            timestampIso = "2026-12-07T01:02:00+01:00",
            rawJson = "{}",
        )
        assertTrue(EdrTelemetryMapper.isFresh(offsetSuccess, now, serverClockOffsetMs = 0L))

        val badTimestamp = EdrResult.Success(
            summary = "ok",
            timestampIso = "not-an-iso-timestamp",
            rawJson = "{}",
        )
        assertFalse(EdrTelemetryMapper.isFresh(badTimestamp, now, serverClockOffsetMs = 0L))

        val futureTimestamp = EdrResult.Success(
            summary = "ok",
            timestampIso = "2026-12-07T00:06:00Z",
            rawJson = "{}",
        )
        assertFalse(EdrTelemetryMapper.isFresh(futureTimestamp, now, serverClockOffsetMs = 0L))
        assertTrue(EdrTelemetryMapper.isFresh(futureTimestamp, now, serverClockOffsetMs = 120_000L))
    }

    @Test
    fun mapper_handlesLoadingRateLimitedUpstreamErrorAndStalenessBoundary() {
        val now = Instant.parse("2026-12-07T00:10:00Z")

        val loading = EdrTelemetryMapper.map(
            lat = 40.0,
            lon = -105.0,
            isLoading = true,
            edrResult = EdrResult.Success("stale", "2026-12-07T00:09:00Z", "{}"),
            coverage = null,
            fallbackSummary = null,
            now = now,
        )
        assertEquals(PointIdentifyUiState.Loading("POINT(-105.000000 40.000000)"), loading)

        val rateLimited = EdrTelemetryMapper.map(
            lat = 40.0,
            lon = -105.0,
            isLoading = false,
            edrResult = EdrResult.RateLimited(retryAfterSeconds = 45L, message = "HTTP 429"),
            coverage = null,
            fallbackSummary = null,
        ) as PointIdentifyUiState.Error
        assertEquals("Rate limited — retry in 45s (HTTP 429)", rateLimited.message)

        val upstreamError = EdrTelemetryMapper.map(
            lat = 40.0,
            lon = -105.0,
            isLoading = false,
            edrResult = EdrResult.UpstreamError(httpCode = 503, message = "Upstream 503", retryable = true),
            coverage = null,
            fallbackSummary = null,
        ) as PointIdentifyUiState.Error
        assertEquals("Upstream 503", upstreamError.message)

        val prioritizedCoverage = CoverageJson(
            domainType = "Point",
            axes = emptyMap(),
            parameters = mapOf(
                "altimeter" to CoverageParameter("altimeter", "Pressure", "hPa", null),
                "rh" to CoverageParameter("rh", "Hum", "%", null),
                "dpt" to CoverageParameter("dpt", "Dew", "°C", null),
                "prate" to CoverageParameter("prate", "Rain Rate", "mm/hr", null),
                "wspd" to CoverageParameter("wspd", "Wind", "m/s", null),
                "sea_surface_temperature" to CoverageParameter("sea_surface_temperature", "SST", "°C", null),
                "t2m" to CoverageParameter("t2m", "Temp", "°C", null),
            ),
            ranges = mapOf(
                "altimeter" to CoverageRange("altimeter", emptyList(), listOf(1), listOf(CoverageValue.NumberValue(1013.0))),
                "rh" to CoverageRange("rh", emptyList(), listOf(1), listOf(CoverageValue.NumberValue(70.0))),
                "dpt" to CoverageRange("dpt", emptyList(), listOf(1), listOf(CoverageValue.NumberValue(12.0))),
                "prate" to CoverageRange("prate", emptyList(), listOf(1), listOf(CoverageValue.NumberValue(25.4))),
                "wspd" to CoverageRange("wspd", emptyList(), listOf(1), listOf(CoverageValue.NumberValue(10.0))),
                "sea_surface_temperature" to CoverageRange(
                    "sea_surface_temperature",
                    emptyList(),
                    listOf(1),
                    listOf(CoverageValue.NumberValue(18.5)),
                ),
                "t2m" to CoverageRange("t2m", emptyList(), listOf(1), listOf(CoverageValue.NumberValue(20.0))),
            ),
        )

        val freshState = EdrTelemetryMapper.map(
            lat = 40.0,
            lon = -105.0,
            isLoading = false,
            edrResult = EdrResult.Success(
                summary = "ignored",
                timestampIso = "2026-12-07T00:00:01Z",
                rawJson = "{}",
                coverage = prioritizedCoverage,
            ),
            coverage = null,
            fallbackSummary = null,
            unitSystem = MeasurementSystem.IMPERIAL,
            now = now,
        ) as PointIdentifyUiState.Success
        assertTrue(freshState.isLive)
        assertFalse(freshState.isStale)
        assertEquals(
            listOf(
                IdentifyTelemetryReading("Temp", "68.0 °F"),
                IdentifyTelemetryReading("Sea Temp", "65.3 °F"),
                IdentifyTelemetryReading("Wind", "22 mph"),
                IdentifyTelemetryReading("Precip", "1.00 in/hr"),
            ),
            freshState.readings,
        )

        val staleBoundaryState = EdrTelemetryMapper.map(
            lat = 40.0,
            lon = -105.0,
            isLoading = false,
            edrResult = EdrResult.Success(
                summary = "ignored",
                timestampIso = "2026-12-07T00:00:00Z",
                rawJson = "{}",
                coverage = prioritizedCoverage,
            ),
            coverage = null,
            fallbackSummary = null,
            unitSystem = MeasurementSystem.IMPERIAL,
            now = now,
        ) as PointIdentifyUiState.Success
        assertFalse(staleBoundaryState.isLive)
        assertTrue(staleBoundaryState.isStale)
    }

    @Test
    fun mapper_handlesVectorWindFallbackEmptyValuesAndMalformedSummarySegments() {
        val nonOverlappingWind = CoverageJson(
            domainType = "PointSeries",
            axes = emptyMap(),
            parameters = mapOf(
                "uwnd" to CoverageParameter("uwnd", null, null, null),
                "vwnd" to CoverageParameter("vwnd", null, "m/s", null),
                "empty_p" to CoverageParameter("empty_p", "Empty", null, null),
                "nan_p" to CoverageParameter("nan_p", "NaN Val", null, null),
            ),
            ranges = mapOf(
                "uwnd" to CoverageRange(
                    "uwnd",
                    emptyList(),
                    listOf(2),
                    listOf(CoverageValue.NumberValue(5.0), CoverageValue.Missing),
                ),
                "vwnd" to CoverageRange(
                    "vwnd",
                    emptyList(),
                    listOf(2),
                    listOf(CoverageValue.Missing, CoverageValue.NumberValue(5.0)),
                ),
                "empty_p" to CoverageRange("empty_p", emptyList(), listOf(0), emptyList()),
                "nan_p" to CoverageRange("nan_p", emptyList(), listOf(1), listOf(CoverageValue.NumberValue(Double.NaN))),
            ),
        )
        val nonOverlappingState = EdrTelemetryMapper.map(
            lat = 40.0,
            lon = -105.0,
            isLoading = false,
            edrResult = null,
            coverage = nonOverlappingWind,
            fallbackSummary = null,
            unitSystem = MeasurementSystem.IMPERIAL,
        ) as PointIdentifyUiState.Success
        assertEquals(
            listOf(
                IdentifyTelemetryReading("uwnd", "5.0"),
                IdentifyTelemetryReading("vwnd", "11 mph"),
                IdentifyTelemetryReading("Empty", "--"),
                IdentifyTelemetryReading("NaN Val", "NaN"),
            ),
            nonOverlappingState.readings,
        )

        val fallbackUnitWind = CoverageJson(
            domainType = "Point",
            axes = emptyMap(),
            parameters = mapOf(
                "uwnd" to CoverageParameter("uwnd", null, null, null),
                "vwnd" to CoverageParameter("vwnd", null, null, "m/s"),
            ),
            ranges = mapOf(
                "uwnd" to CoverageRange("uwnd", emptyList(), listOf(1), listOf(CoverageValue.NumberValue(0.0))),
                "vwnd" to CoverageRange("vwnd", emptyList(), listOf(1), listOf(CoverageValue.NumberValue(-10.0))),
            ),
        )
        val metricWindState = EdrTelemetryMapper.map(
            lat = 40.0,
            lon = -105.0,
            isLoading = false,
            edrResult = null,
            coverage = fallbackUnitWind,
            fallbackSummary = null,
            unitSystem = MeasurementSystem.METRIC,
        ) as PointIdentifyUiState.Success
        assertEquals(listOf(IdentifyTelemetryReading("Wind", "36 km/h N")), metricWindState.readings)

        val malformedSummary = EdrTelemetryMapper.map(
            lat = 40.0,
            lon = -105.0,
            isLoading = false,
            edrResult = EdrResult.Success(
                summary = "onlykey | : missingkey | emptyval: ",
                timestampIso = null,
                rawJson = "{}",
            ),
            coverage = null,
            fallbackSummary = null,
        ) as PointIdentifyUiState.Success
        assertEquals(
            listOf(IdentifyTelemetryReading("Reading", "onlykey | : mis…")),
            malformedSummary.readings,
        )

        val successErrorTextSummary = EdrTelemetryMapper.map(
            lat = 40.0,
            lon = -105.0,
            isLoading = false,
            edrResult = EdrResult.Success(
                summary = "t2m: 42 | EDR Error: cached note",
                timestampIso = null,
                rawJson = "{}",
            ),
            coverage = null,
            fallbackSummary = null,
        ) as PointIdentifyUiState.Success
        assertEquals(
            listOf(
                IdentifyTelemetryReading("Temp", "42"),
                IdentifyTelemetryReading("EDR Error", "cached note"),
            ),
            successErrorTextSummary.readings,
        )
    }

    @Test
    fun successState_capsDisplayedReadingsAtFour() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Box(modifier = Modifier.width(360.dp)) {
                    PointIdentifySheetContent(
                        state = PointIdentifyUiState.Success(
                            crs84Point = "POINT(-105.270500 40.015000)",
                            readings = listOf(
                                IdentifyTelemetryReading("Temp", "68.4 °F"),
                                IdentifyTelemetryReading("Wind", "14 mph NW"),
                                IdentifyTelemetryReading("Precip", "0.42 in/hr"),
                                IdentifyTelemetryReading("Dewpoint", "61.0 °F"),
                                IdentifyTelemetryReading("Humidity", "75 %"),
                            ),
                            attribution = "NOAA / NWS OGC API - EDR",
                            isLive = true,
                            isStale = false,
                        ),
                        unitSystem = MeasurementSystem.IMPERIAL,
                        onSelectUnitSystem = {},
                        onRetry = {},
                        onSwitchServer = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("TEMP").assertIsDisplayed()
        composeRule.onNodeWithText("WIND").assertIsDisplayed()
        composeRule.onNodeWithText("PRECIP").assertIsDisplayed()
        composeRule.onNodeWithText("DEWPOINT").assertIsDisplayed()
        composeRule.onNodeWithText("HUMIDITY").assertDoesNotExist()
        composeRule.onNodeWithText("75 %").assertDoesNotExist()
    }
}
