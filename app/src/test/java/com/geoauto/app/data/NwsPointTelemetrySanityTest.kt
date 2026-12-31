package com.geoauto.app.data

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class NwsPointTelemetrySanityTest {
    private val now = Instant.parse("2026-12-07T12:00:00Z")

    private fun obs(ts: String, temp: String, rh: String = "60.0") = """
        {"properties":{"timestamp":"$ts",
          "temperature":{"value":$temp,"unitCode":"wmoUnit:degC"},
          "relativeHumidity":{"value":$rh,"unitCode":"wmoUnit:percent"}}}
    """.trimIndent()

    private fun client(obsByStation: Map<String, String>, hourly: String = "{}"): NwsPointTelemetryClient {
        val points = """{"properties":{
            "observationStations":"https://api.weather.gov/gridpoints/PHI/42,37/stations",
            "forecastHourly":"https://api.weather.gov/gridpoints/PHI/42,37/forecast/hourly"}}"""
        val stations = """{"features":[
            {"id":"https://api.weather.gov/stations/KAAA","geometry":{"coordinates":[-75.60,39.10]},"properties":{"stationIdentifier":"KAAA"}},
            {"id":"https://api.weather.gov/stations/KBBB","geometry":{"coordinates":[-75.55,39.08]},"properties":{"stationIdentifier":"KBBB"}}]}"""
        val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val path = chain.request().url.encodedPath
            val body = when {
                path.startsWith("/points/") -> points
                path.endsWith("/stations") -> stations
                path.endsWith("/observations/latest") ->
                    obsByStation.entries.first { path.contains(it.key) }.value
                path.endsWith("/forecast/hourly") -> hourly
                else -> "{}"
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK")
                .body(body.toResponseBody("application/geo+json".toMediaType())).build()
        }).build()
        return NwsPointTelemetryClient(httpClient = http, nowProvider = { now })
    }

    @Test
    fun staleObservationFallsThroughToNextStation() = runBlocking {
        val response = client(
            mapOf(
                "KAAA" to obs("2026-12-07T08:00:00+00:00", "10.0"),
                "KBBB" to obs("2026-12-07T11:30:00+00:00", "12.0")
            )
        ).queryPoint(lon = -75.5602, lat = 39.0707)
        assertTrue(response.attribution.startsWith("NOAA / NWS (KBBB,"))
        assertTrue(response.result is EdrResult.Success)
    }

    @Test
    fun allStaleStationsFallThroughToHourlyForecast() = runBlocking {
        val hourly = """{"properties":{"periods":[{"temperature":50,"temperatureUnit":"F",
            "windSpeed":"5 mph","windDirection":"N","startTime":"2026-12-07T12:00:00+00:00"}]}}"""
        val response = client(
            mapOf(
                "KAAA" to obs("2026-12-07T08:00:00+00:00", "10.0"),
                "KBBB" to obs("2026-12-07T09:00:00+00:00", "12.0")
            ),
            hourly
        ).queryPoint(lon = -75.5602, lat = 39.0707)
        assertTrue(response.attribution.startsWith("NOAA / NWS Grid Forecast"))
    }

    @Test
    fun sentinelAndImpossibleValuesAreRejected() = runBlocking {
        val response = client(
            mapOf(
                "KAAA" to obs("2026-12-07T11:50:00+00:00", "-9999", "-999"),
                "KBBB" to obs("2026-12-07T11:50:00+00:00", "-999", "250.0")
            ),
            """{"properties":{"periods":[{"temperature":41,"temperatureUnit":"F",
            "windSpeed":"5 mph","windDirection":"N","startTime":"2026-12-07T12:00:00+00:00"}]}}"""
        ).queryPoint(lon = -75.5602, lat = 39.0707)
        assertFalse(response.attribution.contains("KAAA"))
        assertFalse(response.attribution.contains("KBBB"))
        assertTrue(response.attribution.startsWith("NOAA / NWS Grid Forecast"))
    }

    @Test
    fun outOfRangeForecastHumidityAndWindAreRejected() = runBlocking {
        val hourly = """{"properties":{"periods":[{"temperature":50,"temperatureUnit":"F",
            "relativeHumidity":{"value":150.0,"unitCode":"wmoUnit:percent"},
            "windSpeed":"9999 mph","windDirection":"N","startTime":"2026-12-07T12:00:00+00:00"}]}}"""
        val response = client(
            mapOf(
                "KAAA" to obs("2026-12-07T08:00:00+00:00", "10.0"),
                "KBBB" to obs("2026-12-07T09:00:00+00:00", "12.0")
            ),
            hourly
        ).queryPoint(lon = -75.5602, lat = 39.0707)
        assertEquals("NOAA / NWS Grid Forecast (valid 2026-12-07T12:00:00+00:00)", response.attribution)
        val success = response.result as EdrResult.Success
        val params = success.coverage!!.parameters
        assertTrue(params.containsKey("temp"))
        assertFalse(params.containsKey("rh"))
        assertFalse(params.containsKey("uwnd"))
        assertFalse(params.containsKey("vwnd"))
        assertFalse(params.containsKey("wspd"))
    }

    @Test
    fun farFutureObservationIsRejected() = runBlocking {
        val response = client(
            mapOf(
                "KAAA" to obs("2026-12-17T12:00:00+00:00", "10.0"),
                "KBBB" to obs("2026-12-07T11:30:00+00:00", "12.0")
            )
        ).queryPoint(lon = -75.5602, lat = 39.0707)
        assertTrue(response.attribution.startsWith("NOAA / NWS (KBBB,"))
        assertTrue(response.result is EdrResult.Success)
    }
}
