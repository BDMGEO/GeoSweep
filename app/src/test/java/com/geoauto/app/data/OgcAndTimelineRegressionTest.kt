package com.geoauto.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.geoauto.app.temporal.TemporalTileUrlBuilder
import com.geoauto.app.data.network.NoOgcCredentialProvider
import com.geoauto.app.data.network.OgcEndpointDiscoveryClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class OgcAndTimelineRegressionTest {
    @Test
    fun ogcTileCoordinatesKeepRowBeforeColumn() {
        assertEquals(
            "https://example.test/tiles/WebMercatorQuad/{z}/{y}/{x}",
            OgcCoordinateFormatter.normalizeTileTemplate(
                "https://example.test/tiles/{tileMatrixSetId}/{tileMatrix}/{tileRow}/{tileCol}"
            )
        )
    }

    @Test
    fun edrPointUsesLongitudeThenLatitude() {
        assertEquals(
            "POINT(-122.123400 47.987600)",
            OgcCoordinateFormatter.formatCrs84Point(-122.1234, 47.9876)
        )
    }

    @Test
    fun edrPointEnforcesLocaleUsUnderGermanyLocale() {
        val previous = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY)
        try {
            val formatted = OgcCoordinateFormatter.formatCrs84Point(-122.1234, 47.9876)
            assertEquals("POINT(-122.123400 47.987600)", formatted)
            assertFalse(formatted.contains(','))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun edrPositionUsesJsonFormatAndLongitudeLatitudeWkt() {
        val client = OgcEdrClient(
            httpClient = OkHttpClient(),
            baseUrl = "https://api.weather.gc.ca",
            credentialProvider = NoOgcCredentialProvider
        )

        val url = client.buildPositionUrl(
            collectionId = "weather:rdpa:10km:24f",
            lon = -75.5602,
            lat = 39.0707
        )

        assertEquals("json", url.queryParameter("f"))
        assertEquals("POINT(-75.560200 39.070700)", url.queryParameter("coords"))
    }

    @Test
    fun edrClientClassifiesRateLimitOfflineUpstreamAndSizeCap() = runBlocking {
        val sampleCoverage = """
            {
              "domain": {"type": "Domain", "axes": {"t": {"values": ["2026-12-07T00:00:00Z"]}}},
              "parameters": {"SST": {"unit": {"symbol": "C"}}},
              "ranges": {"SST": {"axisNames": ["t"], "shape": [1], "values": [12.5]}}
            }
        """.trimIndent()

        fun clientReturning(code: Int, body: String, retryAfter: String? = null, throwIo: Boolean = false): OgcEdrClient {
            val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
                if (throwIo) throw IOException("No route to host")
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("Status $code")
                    .apply { if (retryAfter != null) header("Retry-After", retryAfter) }
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }).build()
            return OgcEdrClient(httpClient = http, baseUrl = "https://api.weather.gc.ca")
        }

        val ok = clientReturning(200, sampleCoverage).queryPositionResult("col", -75.5, 39.0)
        assertTrue(ok is EdrResult.Success)
        ok as EdrResult.Success
        assertEquals("2026-12-07T00:00:00Z", ok.timestampIso)

        val rateLimited = clientReturning(429, "slow down", retryAfter = "45").queryPositionResult("col", -75.5, 39.0)
        assertEquals(EdrResult.RateLimited(45L, "EDR HTTP 429: Status 429"), rateLimited)

        val upstream502 = clientReturning(502, "bad gateway").queryPositionResult("col", -75.5, 39.0)
        assertEquals(EdrResult.UpstreamError(502, "EDR HTTP 502: Status 502", retryable = true), upstream502)

        val offline = clientReturning(200, "", throwIo = true).queryPositionResult("col", -75.5, 39.0)
        assertTrue(offline is EdrResult.Offline)

        val oversizedBody = "x".repeat((OgcEdrClient.MAX_EDR_BYTES + 1024).toInt())
        val oversized = clientReturning(200, oversizedBody).queryPositionResult("col", -75.5, 39.0)
        assertTrue(oversized is EdrResult.UpstreamError)
        assertFalse((oversized as EdrResult.UpstreamError).retryable)
    }

    @Test
    fun sixHourTimelineProgressIsLinearAndClamped() {
        val end = Instant.parse("2026-12-05T18:00:00Z")
        val start = SixHourTimeline.sixHoursBefore(end)
        assertEquals(0.0f, SixHourTimeline.progressFraction(start, start, end), 0.0001f)
        assertEquals(
            0.5f,
            SixHourTimeline.progressFraction(start.plusSeconds(3 * 60 * 60), start, end),
            0.0001f
        )
        assertEquals(1.0f, SixHourTimeline.progressFraction(end, start, end), 0.0001f)
        assertEquals(
            0.0f,
            SixHourTimeline.progressFraction(start.minusSeconds(1), start, end),
            0.0001f
        )
        assertEquals(
            1.0f,
            SixHourTimeline.progressFraction(end.plusSeconds(1), start, end),
            0.0001f
        )
        assertEquals(
            0.0f,
            SixHourTimeline.progressFraction(Instant.parse("1600-01-01T00:00:00Z"), start, end),
            0.0001f
        )
        assertEquals(
            1.0f,
            SixHourTimeline.progressFraction(Instant.parse("2500-01-01T00:00:00Z"), start, end),
            0.0001f
        )
    }

    @Test
    fun staleLagUsesAnInclusiveTenMinuteThreshold() {
        val latest = Instant.parse("2026-12-05T17:50:00Z")
        val threshold = Duration.ofMinutes(10)

        assertTrue(SixHourTimeline.isLive(latest, latest.plusSeconds(600), threshold))
        assertFalse(SixHourTimeline.isLive(latest, latest.plusSeconds(601), threshold))
        assertFalse(SixHourTimeline.isLive(null, latest.plusSeconds(601), threshold))
    }

    @Test
    fun temporalTileUrlUsesIsoDatetimeAndKeepsOgcPlaceholderOrder() {
        val timestamp = Instant.parse("2026-12-05T17:47:12Z")

        val url = TemporalTileUrlBuilder.build(
            "https://example.test/tiles/{z}/{y}/{x}?datetime=old&f=json",
            timestamp
        )

        assertEquals(
            "https://example.test/tiles/{z}/{y}/{x}?datetime=2026-12-05T17%3A47%3A12Z&f=png",
            url
        )
    }

    @Test
    fun nwsPointTelemetryClientResolvesStationObservationIntoCoverageJson() = runBlocking {
        val pointsJson = """
            {
              "properties": {
                "observationStations": "https://api.weather.gov/gridpoints/PHI/42,37/stations",
                "forecastHourly": "https://api.weather.gov/gridpoints/PHI/42,37/forecast/hourly"
              }
            }
        """.trimIndent()
        val stationsJson = """
            {
              "features": [
                {
                  "id": "https://api.weather.gov/stations/KDOV",
                  "properties": { "stationIdentifier": "KDOV" }
                }
              ]
            }
        """.trimIndent()
        val obsJson = """
            {
              "properties": {
                "timestamp": "2026-12-07T04:00:00+00:00",
                "temperature": { "value": 20.0, "unitCode": "wmoUnit:degC" },
                "dewpoint": { "value": 14.0, "unitCode": "wmoUnit:degC" },
                "windSpeed": { "value": 18.0, "unitCode": "wmoUnit:km_h-1" },
                "windDirection": { "value": 315.0, "unitCode": "wmoUnit:degree_(angle)" },
                "relativeHumidity": { "value": 68.0, "unitCode": "wmoUnit:percent" }
              }
            }
        """.trimIndent()

        val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val path = chain.request().url.encodedPath
            val body = when {
                path.startsWith("/points/") -> pointsJson
                path.endsWith("/stations") -> stationsJson
                path.endsWith("/observations/latest") -> obsJson
                else -> "{}"
            }
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body.toResponseBody("application/geo+json".toMediaType()))
                .build()
        }).build()

        val response = NwsPointTelemetryClient(
            httpClient = http,
            nowProvider = { Instant.parse("2026-12-07T05:00:00Z") }
        ).queryPoint(lon = -75.5602, lat = 39.0707)
        assertEquals("NOAA / NWS (KDOV)", response.attribution)
        assertTrue(response.result is EdrResult.Success)
        val success = response.result as EdrResult.Success
        val coverage = success.coverage!!
        assertTrue(coverage.ranges.containsKey("temp"))
        assertTrue(coverage.ranges.containsKey("uwnd"))
        assertTrue(coverage.ranges.containsKey("vwnd"))
        assertTrue(coverage.ranges.containsKey("dew"))
        assertTrue(coverage.ranges.containsKey("rh"))
    }

    @Test
    fun nwsClientFallsBackToOpenMeteoDirectlyOn404And5xx() = runBlocking {
        val openMeteoJson = """
            {
              "current_units": {
                "temperature_2m": "°C",
                "relative_humidity_2m": "%",
                "surface_pressure": "hPa",
                "wind_speed_10m": "m/s"
              },
              "current": {
                "time": "2026-12-13T18:00",
                "temperature_2m": 8.4,
                "relative_humidity_2m": 72,
                "surface_pressure": 1015.2,
                "wind_speed_10m": 4.2
              }
            }
        """.trimIndent()
        val seenUrls = mutableListOf<String>()
        val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val url = chain.request().url.toString()
            seenUrls += url
            when {
                url.startsWith("https://api.weather.gov/") -> Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(404)
                    .message("Not Found")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
                url.startsWith("https://api.open-meteo.com/v1/forecast") -> Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(openMeteoJson.toResponseBody("application/json".toMediaType()))
                    .build()
                else -> error("Unexpected fallback URL: $url")
            }
        }).build()

        // Non-US inland (London) and offshore Atlantic
        val london = NwsPointTelemetryClient(httpClient = http).queryPoint(lon = -0.1276, lat = 51.5072)
        val berlin = NwsPointTelemetryClient(httpClient = http).queryPoint(lon = 13.4050, lat = 52.5200)
        val offshore = NwsPointTelemetryClient(httpClient = http).queryPoint(lon = -65.0, lat = 35.0)

        assertTrue(london.result is EdrResult.Success)
        assertTrue(berlin.result is EdrResult.Success)
        assertTrue(offshore.result is EdrResult.Success)
        assertEquals(OpenMeteoTelemetryClient.ATTRIBUTION, london.attribution)
        assertEquals("2026-12-13T18:00:00Z", (london.result as EdrResult.Success).timestampIso)
        assertTrue(seenUrls.none { it.contains("icoads-sst") || it.contains("demo.pygeoapi.io") || it.contains("edr.geosweep.app") })
    }

    @Test
    fun coverageJsonSentinelsMapToMissingAndRenderDash() = runBlocking {
        val sentinelCoverage = """
            {
              "domain": {"type": "Domain", "axes": {"t": {"values": ["2026-12-13T18:00:00Z"]}}},
              "parameters": {
                "TMP": {"unit": {"symbol": "C"}},
                "DEW": {"unit": {"symbol": "C"}},
                "RH": {"unit": {"symbol": "%"}}
              },
              "ranges": {
                "TMP": {"axisNames": ["t"], "shape": [1], "values": [-999]},
                "DEW": {"axisNames": ["t"], "shape": [1], "values": ["NaN"]},
                "RH": {"axisNames": ["t"], "shape": [1], "values": [-9999.0]}
              }
            }
        """.trimIndent()

        val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(sentinelCoverage.toResponseBody("application/prs.coverage+json".toMediaType()))
                .build()
        }).build()

        val result = OgcEdrClient(httpClient = http, baseUrl = "https://edr.geosweep.app")
            .queryPositionResult("surface-weather", -75.5602, 39.0707)
        assertTrue(result is EdrResult.Success)
        result as EdrResult.Success
        val coverage = result.coverage!!
        assertEquals(CoverageValue.Missing, coverage.ranges["TMP"]!!.values.single())
        assertEquals(CoverageValue.Missing, coverage.ranges["DEW"]!!.values.single())
        assertEquals(CoverageValue.Missing, coverage.ranges["RH"]!!.values.single())
        assertTrue(result.summary.contains("TMP: 2026-12-13T18:00:00Z: -- C"))
        assertTrue(result.summary.contains("DEW: 2026-12-13T18:00:00Z: -- C"))
        assertTrue(result.summary.contains("RH: 2026-12-13T18:00:00Z: -- %"))
    }

    @Test
    fun nwsPointTelemetryClientRejectsOversizedStreamingBody() = runBlocking {
        val oversized = ByteArray((OgcEdrClient.MAX_EDR_BYTES + 1024L).toInt()) { 'a'.code.toByte() }
        val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val streamingBody = object : ResponseBody() {
                override fun contentType() = "application/json".toMediaType()
                override fun contentLength() = -1L
                override fun source(): BufferedSource = Buffer().write(oversized)
            }
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(streamingBody)
                .build()
        }).build()

        val response = NwsPointTelemetryClient(
            httpClient = http,
            nowProvider = { Instant.parse("2026-12-07T05:00:00Z") }
        ).queryPoint(lon = -75.5602, lat = 39.0707)
        assertTrue(response.result is EdrResult.UpstreamError)
    }

    @Test
    fun edrAndNwsClientsPropagateCancellationAndCancelCall() = runBlocking {
        val started = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val callCanceled = AtomicBoolean(false)
        val release = CountDownLatch(1)
        val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val call = chain.call()
            started.countDown()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (!call.isCanceled() && System.nanoTime() < deadline && release.count > 0) {
                Thread.sleep(10)
            }
            callCanceled.set(call.isCanceled())
            finished.countDown()
            throw IOException("Canceled")
        }).build()

        var caughtCancellation = false
        val job = launch(Dispatchers.Default) {
            try {
                OgcEdrClient(httpClient = http, baseUrl = "https://edr.geosweep.app")
                    .queryPositionResult("surface-weather", -75.5, 39.0)
            } catch (_: CancellationException) {
                caughtCancellation = true
                throw CancellationException("propagated")
            }
        }
        assertTrue(started.await(3, TimeUnit.SECONDS))
        job.cancel()
        job.join()
        assertTrue(finished.await(3, TimeUnit.SECONDS))
        release.countDown()
        assertTrue(caughtCancellation)
        assertTrue(callCanceled.get())
    }

    @Test
    fun coverageJsonParserCapsParametersRangesValuesAndSummaryLength() {
        val paramsJson = (1..80).joinToString(",") { i ->
            "\"p$i\": {\"unit\": {\"symbol\": \"u\"}}"
        }
        val valuesJson = (1..400).joinToString(",") { it.toString() }
        val rangesJson = (1..80).joinToString(",") { i ->
            "\"p$i\": {\"axisNames\": [\"t\"], \"shape\": [400], \"values\": [$valuesJson]}"
        }
        val payload = """
            {
              "domain": {"type": "Domain", "axes": {"t": {"values": ["2026-12-13T18:00:00Z"]}}},
              "parameters": {$paramsJson},
              "ranges": {$rangesJson}
            }
        """.trimIndent()

        val coverage = CoverageJsonParser.parse(payload)
        assertEquals(CoverageJsonParser.MAX_PARAMETERS, coverage.parameters.size)
        assertEquals(CoverageJsonParser.MAX_RANGES, coverage.ranges.size)
        assertEquals(CoverageJsonParser.MAX_VALUES_PER_RANGE, coverage.ranges.values.first().values.size)
        val summary = coverage.toSummary()
        assertTrue(summary.length <= CoverageJsonParser.MAX_SUMMARY_CHARS)
        assertTrue(summary.endsWith("..."))
    }

    @Test
    fun ogcEndpointDiscoveryClientRejectsOversizedStreamingResponse() = runBlocking {
        val oversized = ByteArray((OgcEndpointDiscoveryClient.MAX_DISCOVERY_BYTES + 1024L).toInt()) { 'a'.code.toByte() }
        val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val streamingBody = object : ResponseBody() {
                override fun contentType() = "application/json".toMediaType()
                override fun contentLength() = -1L
                override fun source(): BufferedSource = Buffer().write(oversized)
            }
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(streamingBody)
                .build()
        }).build()

        val result = OgcEndpointDiscoveryClient(httpClient = http, baseUrl = "https://edr.geosweep.app")
            .discoverCollections()
        assertTrue(result.isFailure)
    }
}
