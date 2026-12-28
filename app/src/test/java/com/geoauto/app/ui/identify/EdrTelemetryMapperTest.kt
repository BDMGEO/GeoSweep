package com.geoauto.app.ui.identify

import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.data.CoverageJsonParser
import com.geoauto.app.data.EdrResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class EdrTelemetryMapperTest {

    @Test
    fun formatsCrs84PointAndConvertsMultiParameterCoverageBetweenImperialAndMetric() {
        val rawJson = """
            {
              "domain": {
                "type": "Domain",
                "axes": {
                  "x": { "values": [-75.5602] },
                  "y": { "values": [39.0707] },
                  "t": { "values": ["2026-12-07T00:00:00Z"] }
                }
              },
              "parameters": {
                "SST": { "unit": { "symbol": "C" } },
                "AIRT": { "unit": { "symbol": "C" } },
                "UWND": { "unit": { "symbol": "m/s" } },
                "VWND": { "unit": { "symbol": "m/s" } },
                "PRECIP": { "unit": { "symbol": "mm/hr" } }
              },
              "ranges": {
                "SST": { "axisNames": ["t"], "shape": [1], "values": [20.0] },
                "AIRT": { "axisNames": ["t"], "shape": [1], "values": [15.0] },
                "UWND": { "axisNames": ["t"], "shape": [1], "values": [5.0] },
                "VWND": { "axisNames": ["t"], "shape": [1], "values": [-5.0] },
                "PRECIP": { "axisNames": ["t"], "shape": [1], "values": [25.4] }
              }
            }
        """.trimIndent()
        val coverage = CoverageJsonParser.parse(rawJson)
        val successResult = EdrResult.Success(
            summary = "multi-parameter",
            timestampIso = "2026-12-07T00:00:00Z",
            rawJson = rawJson,
            coverage = coverage,
        )

        val imperial = EdrTelemetryMapper.map(
            lat = 39.0707,
            lon = -75.5602,
            isLoading = false,
            edrResult = successResult,
            coverage = coverage,
            fallbackSummary = null,
            attribution = "demo.pygeoapi.io",
            unitSystem = MeasurementSystem.IMPERIAL,
            now = Instant.parse("2026-12-07T00:09:59Z"),
        ) as PointIdentifyUiState.Success

        assertEquals("POINT(-75.560200 39.070700)", imperial.crs84Point)
        assertTrue(imperial.isLive)
        assertEquals("demo.pygeoapi.io", imperial.attribution)
        assertTrue(imperial.readings.size <= 4)
        val imperialMap = imperial.readings.associate { it.label to it.value }
        assertTrue(imperialMap["Wind"].orEmpty().contains("mph"))
        assertEquals("1.00 in/hr", imperialMap["Precip"])

        val metric = EdrTelemetryMapper.map(
            lat = 39.0707,
            lon = -75.5602,
            isLoading = false,
            edrResult = successResult,
            coverage = coverage,
            fallbackSummary = null,
            attribution = "demo.pygeoapi.io",
            unitSystem = MeasurementSystem.METRIC,
            now = Instant.parse("2026-12-07T00:10:00Z"),
        ) as PointIdentifyUiState.Success

        assertTrue(metric.isStale)
        assertFalse(metric.isLive)
        val metricMap = metric.readings.associate { it.label to it.value }
        assertTrue(metricMap["Wind"].orEmpty().contains("km/h"))
        assertEquals("25.4 mm/hr", metricMap["Precip"])
    }

    @Test
    fun mapsLoadingAndEdrErrorStatesCleanly() {
        val loading = EdrTelemetryMapper.map(
            lat = 39.0707,
            lon = -75.5602,
            isLoading = true,
            edrResult = null,
            coverage = null,
            fallbackSummary = null,
        )
        assertTrue(loading is PointIdentifyUiState.Loading)
        assertEquals("POINT(-75.560200 39.070700)", (loading as PointIdentifyUiState.Loading).crs84Point)

        val rateLimited = EdrTelemetryMapper.map(
            lat = 39.0707,
            lon = -75.5602,
            isLoading = false,
            edrResult = EdrResult.RateLimited(retryAfterSeconds = 30L, message = "HTTP 429"),
            coverage = null,
            fallbackSummary = null,
        )
        assertTrue(rateLimited is PointIdentifyUiState.Error)
        assertTrue((rateLimited as PointIdentifyUiState.Error).message.contains("30s"))

        val upstream = EdrTelemetryMapper.map(
            lat = 39.0707,
            lon = -75.5602,
            isLoading = false,
            edrResult = EdrResult.UpstreamError(httpCode = 500, message = "EDR HTTP 500", retryable = true),
            coverage = null,
            fallbackSummary = null,
        )
        assertTrue(upstream is PointIdentifyUiState.Error)
        assertFalse((upstream as PointIdentifyUiState.Error).message.isBlank())
    }

    @Test
    fun extremeFiniteCoverageValuesFallBackWithoutThrowing() {
        val rawJson = """
            {
              "domain": {
                "type": "Domain",
                "axes": {
                  "x": { "values": [-75.5602] },
                  "y": { "values": [39.0707] },
                  "t": { "values": ["2026-12-07T00:00:00Z"] }
                }
              },
              "parameters": {
                "AIRT": { "unit": { "symbol": "C" } },
                "WSPD": { "unit": { "symbol": "m/s" } }
              },
              "ranges": {
                "AIRT": { "axisNames": ["t"], "shape": [1], "values": [1e308] },
                "WSPD": { "axisNames": ["t"], "shape": [1], "values": [1e308] }
              }
            }
        """.trimIndent()
        val coverage = CoverageJsonParser.parse(rawJson)
        val successResult = EdrResult.Success(
            summary = "extreme-values",
            timestampIso = "2026-12-07T00:00:00Z",
            rawJson = rawJson,
            coverage = coverage,
        )

        val state = EdrTelemetryMapper.map(
            lat = 39.0707,
            lon = -75.5602,
            isLoading = false,
            edrResult = successResult,
            coverage = coverage,
            fallbackSummary = null,
            unitSystem = MeasurementSystem.IMPERIAL,
            now = Instant.parse("2026-12-07T00:01:00Z"),
        ) as PointIdentifyUiState.Success

        val readings = state.readings.associate { it.label to it.value }
        assertEquals("--", readings["Temp"])
        assertEquals("--", readings["Wind"])
    }
}
