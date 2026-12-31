package com.geoauto.app.data

import com.geoauto.app.data.network.NoOgcCredentialProvider
import com.geoauto.app.data.network.OgcCredentialProvider
import com.geoauto.app.geo.GeoPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.cos
import kotlin.math.sin

class TelemetryClientsEdgeCasesTest {

    private val now = Instant.parse("2026-12-07T12:00:00Z")

    private fun mockHttp(handler: (Interceptor.Chain) -> Response): OkHttpClient =
        OkHttpClient.Builder().addInterceptor(Interceptor(handler)).build()

    private fun response(
        chain: Interceptor.Chain,
        body: String,
        code: Int = 200,
        contentType: String? = "application/json",
        headers: Map<String, String> = emptyMap(),
    ): Response = Response.Builder()
        .request(chain.request())
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("Status $code")
        .apply {
            if (contentType != null) header("Content-Type", contentType)
            headers.forEach { (k, v) -> header(k, v) }
        }
        .body(body.toResponseBody(contentType?.toMediaType()))
        .build()

    private fun declaredOversizedResponse(
        chain: Interceptor.Chain,
        declaredBytes: Long = OgcEdrClient.MAX_EDR_BYTES + 10L,
    ): Response {
        val body = object : ResponseBody() {
            override fun contentType() = "application/json".toMediaType()
            override fun contentLength() = declaredBytes
            override fun source(): BufferedSource = Buffer().writeUtf8("{}")
        }
        return Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("Status 200")
            .header("Content-Type", "application/json")
            .body(body)
            .build()
    }

    private fun chunkedOversizedResponse(chain: Interceptor.Chain): Response {
        val oversized = ByteArray((OgcEdrClient.MAX_EDR_BYTES + 1024L).toInt()) { 'a'.code.toByte() }
        val body = object : ResponseBody() {
            override fun contentType() = "application/json".toMediaType()
            override fun contentLength() = -1L
            override fun source(): BufferedSource = Buffer().write(oversized)
        }
        return Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("Status 200")
            .header("Content-Type", "application/json")
            .body(body)
            .build()
    }

    @Test
    fun nws_outOfBoundsHttpErrorsCaptivePortalMalformedJsonAndOffline() = runBlocking {
        val dummyClient = NwsPointTelemetryClient(mockHttp { error("should not be called") }, nowProvider = { now })
        val oob = dummyClient.queryPoint(lon = 181.0, lat = 40.0)
        assertTrue(oob.result is EdrResult.UpstreamError)
        assertFalse((oob.result as EdrResult.UpstreamError).retryable)
        assertEquals(NwsPointTelemetryClient.NWS_ATTRIBUTION, oob.attribution)

        // 429 with default Retry-After (missing header -> 10s) and clamped Retry-After (999 -> 300s)
        val rlDefault = NwsPointTelemetryClient(
            mockHttp { chain -> response(chain, "{}", code = 429) },
            nowProvider = { now },
        ).queryPoint(-75.5, 39.0)
        assertEquals(10L, (rlDefault.result as EdrResult.RateLimited).retryAfterSeconds)

        val rlClamped = NwsPointTelemetryClient(
            mockHttp { chain -> response(chain, "{}", code = 429, headers = mapOf("Retry-After" to "999")) },
            nowProvider = { now },
        ).queryPoint(-75.5, 39.0)
        assertEquals(300L, (rlClamped.result as EdrResult.RateLimited).retryAfterSeconds)

        // HTTP 400 (not retryable) and 408 (retryable), no Open-Meteo fallback
        val http400 = NwsPointTelemetryClient(
            mockHttp { chain -> response(chain, "{}", code = 400) },
            nowProvider = { now },
        ).queryPoint(-75.5, 39.0)
        assertEquals(400, (http400.result as EdrResult.UpstreamError).httpCode)
        assertFalse((http400.result as EdrResult.UpstreamError).retryable)

        val http408 = NwsPointTelemetryClient(
            mockHttp { chain -> response(chain, "{}", code = 408) },
            nowProvider = { now },
        ).queryPoint(-75.5, 39.0)
        assertEquals(408, (http408.result as EdrResult.UpstreamError).httpCode)
        assertTrue((http408.result as EdrResult.UpstreamError).retryable)

        // Captive portal HTML & non-JSON text/plain
        val html = NwsPointTelemetryClient(
            mockHttp { chain -> response(chain, "<html>login</html>", contentType = "text/html") },
            nowProvider = { now },
        ).queryPoint(-75.5, 39.0)
        assertTrue((html.result as EdrResult.UpstreamError).message.contains("HTML", ignoreCase = true) ||
            (html.result as EdrResult.UpstreamError).message.contains("captive", ignoreCase = true) ||
            (html.result as EdrResult.UpstreamError).message.contains("unexpected", ignoreCase = true))

        val plain = NwsPointTelemetryClient(
            mockHttp { chain -> response(chain, "hello", contentType = "text/plain") },
            nowProvider = { now },
        ).queryPoint(-75.5, 39.0)
        assertTrue((plain.result as EdrResult.UpstreamError).message.contains("content type", ignoreCase = true) ||
            (plain.result as EdrResult.UpstreamError).message.contains("non-JSON", ignoreCase = true) ||
            (plain.result as EdrResult.UpstreamError).message.contains("unexpected", ignoreCase = true))

        // Oversized Content-Length
        val oversized = NwsPointTelemetryClient(
            mockHttp { chain -> declaredOversizedResponse(chain) },
            nowProvider = { now },
        ).queryPoint(-75.5, 39.0)
        assertTrue((oversized.result as EdrResult.UpstreamError).message.contains("payload size"))

        // Malformed JSON
        val badJson = NwsPointTelemetryClient(
            mockHttp { chain -> response(chain, "{not-valid-json") },
            nowProvider = { now },
        ).queryPoint(-75.5, 39.0)
        assertEquals(0, (badJson.result as EdrResult.UpstreamError).httpCode)

        // IOException -> Offline
        val offline = NwsPointTelemetryClient(
            mockHttp { throw IOException("socket closed") },
            nowProvider = { now },
        ).queryPoint(-75.5, 39.0)
        assertTrue(offline.result is EdrResult.Offline)
    }

    @Test
    fun nws_emptyBodyUntrustedUrlsAndOpenMeteoFallbackErrorMapping() = runBlocking {
        // Blank /points body -> falls back to Open-Meteo
        val hosts = mutableListOf<String>()
        val emptyFallback = NwsPointTelemetryClient(
            mockHttp { chain ->
                hosts += chain.request().url.host
                if (chain.request().url.host == "api.weather.gov") {
                    response(chain, "   ")
                } else {
                    response(chain, """{"current":{"temperature_2m":14.0,"wind_speed_10m":3.0}}""")
                }
            },
            nowProvider = { now },
        ).queryPoint(-105.0, 40.0)
        assertTrue(emptyFallback.result is EdrResult.Success)
        assertEquals(listOf("api.weather.gov", "api.open-meteo.com"), hosts)

        // Untrusted observationStations/forecastHourly hosts are skipped and fall back to Open-Meteo
        val untrustedFallback = NwsPointTelemetryClient(
            mockHttp { chain ->
                when (chain.request().url.host) {
                    "api.weather.gov" -> response(
                        chain,
                        """{"properties":{
                            "observationStations":"https://evil.example/stations",
                            "forecastHourly":"http://api.weather.gov/insecure/hourly"
                        }}""",
                    )
                    "api.open-meteo.com" -> response(chain, "{}", code = 404)
                    else -> error("Must not contact untrusted host ${chain.request().url.host}")
                }
            },
            nowProvider = { now },
        ).queryPoint(-105.0, 40.0)
        val err404 = untrustedFallback.result as EdrResult.UpstreamError
        assertEquals(404, err404.httpCode)
        assertFalse(err404.retryable)
        assertTrue(err404.message.contains("No point telemetry available"))

        // Open-Meteo fallback HTTP 500 maps to calm retryable UpstreamError
        val fallback500 = NwsPointTelemetryClient(
            mockHttp { chain ->
                if (chain.request().url.host == "api.weather.gov") {
                    response(chain, "{}", code = 502)
                } else {
                    response(chain, "{}", code = 500)
                }
            },
            nowProvider = { now },
        ).queryPoint(-105.0, 40.0)
        val err500 = fallback500.result as EdrResult.UpstreamError
        assertEquals(500, err500.httpCode)
        assertTrue(err500.retryable)
        assertTrue(err500.message.contains("HTTP 500"))
    }

    @Test
    fun nws_stationUnitsWindVectorsPrecipAndHourlyForecastCardinalParsing() = runBlocking {
        val points = """{"properties":{
            "observationStations":"https://api.weather.gov/gridpoints/BOU/1,1/stations",
            "forecastHourly":"https://api.weather.gov/gridpoints/BOU/1,1/forecast/hourly"
        }}"""
        val stations = """{"features":[
            {"id":"https://api.weather.gov/stations/KDEN","properties":{"stationIdentifier":""}}
        ]}"""
        val obs = """{"properties":{
            "timestamp":"2026-12-07T11:55:00+00:00",
            "temperature":{"value":68.0,"unitCode":"wmoUnit:degF"},
            "dewpoint":{"value":283.15,"unitCode":"wmoUnit:K"},
            "windSpeed":{"value":36.0,"unitCode":"wmoUnit:km_h-1"},
            "windDirection":{"value":90.0,"unitCode":"wmoUnit:degree_(angle)"},
            "relativeHumidity":{"value":50.0,"unitCode":"wmoUnit:percent"},
            "precipitationLastHour":{"value":0.01,"unitCode":"wmoUnit:m"}
        }}"""

        val res = NwsPointTelemetryClient(
            mockHttp { chain ->
                val p = chain.request().url.encodedPath
                when {
                    p.startsWith("/points/") -> response(chain, points)
                    p.endsWith("/stations") -> response(chain, stations)
                    p.endsWith("/observations/latest") -> response(chain, obs)
                    else -> response(chain, "{}")
                }
            },
            nowProvider = { now },
        ).queryPoint(-104.99, 39.74)

        assertEquals(NwsPointTelemetryClient.NWS_ATTRIBUTION, res.attribution)
        val cov = (res.result as EdrResult.Success).coverage!!
        assertEquals(20.0, (cov.ranges["temp"]!!.values.single() as CoverageValue.NumberValue).value, 0.01)
        assertEquals(10.0, (cov.ranges["dew"]!!.values.single() as CoverageValue.NumberValue).value, 0.01)
        assertEquals(10.0, (cov.ranges["precip"]!!.values.single() as CoverageValue.NumberValue).value, 0.01)
        // Wind from 90 deg (East) at 10 m/s -> uwnd = -10, vwnd = 0
        assertEquals(-10.0, (cov.ranges["uwnd"]!!.values.single() as CoverageValue.NumberValue).value, 0.01)
        assertEquals(0.0, (cov.ranges["vwnd"]!!.values.single() as CoverageValue.NumberValue).value, 0.01)

        // Hourly forecast with C temperature, wind range without valid cardinal -> scalar wspd
        val hourly = """{"properties":{"periods":[{
            "temperature":15,
            "temperatureUnit":"C",
            "dewpoint":{"value":5.0,"unitCode":"wmoUnit:degC"},
            "relativeHumidity":{"value":70.0,"unitCode":"wmoUnit:percent"},
            "windSpeed":"10 to 20 kt",
            "windDirection":"VAR",
            "startTime":"2026-12-07T12:00:00Z"
        }]}}"""
        val hourlyRes = NwsPointTelemetryClient(
            mockHttp { chain ->
                val p = chain.request().url.encodedPath
                when {
                    p.startsWith("/points/") -> response(chain, points)
                    p.endsWith("/stations") -> response(chain, """{"features":[]}""")
                    p.endsWith("/forecast/hourly") -> response(chain, hourly)
                    else -> response(chain, "{}")
                }
            },
            nowProvider = { now },
        ).queryPoint(-104.99, 39.74)

        assertEquals("NOAA / NWS Grid Forecast", hourlyRes.attribution)
        val hCov = (hourlyRes.result as EdrResult.Success).coverage!!
        assertEquals(15.0, (hCov.ranges["temp"]!!.values.single() as CoverageValue.NumberValue).value, 0.01)
        assertEquals(15.0 * 0.514444, (hCov.ranges["wspd"]!!.values.single() as CoverageValue.NumberValue).value, 0.05)
        assertFalse(hCov.ranges.containsKey("uwnd"))
    }

    @Test
    fun openMeteo_edgeCasesUnitsAndParseErrors() = runBlocking {
        // Out-of-bounds
        val oob = OpenMeteoTelemetryClient(mockHttp { error("no call") }).queryPoint(lon = 0.0, lat = -95.0)
        assertTrue(oob.result is EdrResult.UpstreamError)
        assertFalse((oob.result as EdrResult.UpstreamError).retryable)

        // HTTP 503 -> RateLimited
        val http503 = OpenMeteoTelemetryClient(
            mockHttp { chain -> response(chain, "{}", code = 503, headers = mapOf("Retry-After" to "25")) },
        ).queryPoint(13.4, 52.5)
        assertEquals(25L, (http503.result as EdrResult.RateLimited).retryAfterSeconds)

        // HTTP 400 (non-retryable) & HTTP 408 (retryable)
        val http400 = OpenMeteoTelemetryClient(mockHttp { chain -> response(chain, "{}", code = 400) }).queryPoint(13.4, 52.5)
        assertFalse((http400.result as EdrResult.UpstreamError).retryable)
        val http408 = OpenMeteoTelemetryClient(mockHttp { chain -> response(chain, "{}", code = 408) }).queryPoint(13.4, 52.5)
        assertTrue((http408.result as EdrResult.UpstreamError).retryable)

        // Non-JSON content type, empty body, malformed JSON, missing current, oversized Content-Length
        val plain = OpenMeteoTelemetryClient(
            mockHttp { chain -> response(chain, "plain", contentType = "text/plain") },
        ).queryPoint(13.4, 52.5)
        assertTrue((plain.result as EdrResult.UpstreamError).message.contains("content type", ignoreCase = true) ||
            (plain.result as EdrResult.UpstreamError).message.contains("non-JSON", ignoreCase = true) ||
            (plain.result as EdrResult.UpstreamError).message.contains("unexpected", ignoreCase = true))

        val empty = OpenMeteoTelemetryClient(mockHttp { chain -> response(chain, "   ") }).queryPoint(13.4, 52.5)
        assertTrue((empty.result as EdrResult.UpstreamError).message.contains("Empty"))

        val malformed = OpenMeteoTelemetryClient(mockHttp { chain -> response(chain, "{bad") }).queryPoint(13.4, 52.5)
        assertEquals(0, (malformed.result as EdrResult.UpstreamError).httpCode)

        val missingCurrent = OpenMeteoTelemetryClient(mockHttp { chain -> response(chain, """{"latitude":52.5}""") }).queryPoint(13.4, 52.5)
        assertTrue((missingCurrent.result as EdrResult.UpstreamError).message.contains("Missing current"))

        val declaredLarge = OpenMeteoTelemetryClient(
            mockHttp { chain -> declaredOversizedResponse(chain, OgcEdrClient.MAX_EDR_BYTES + 1L) },
        ).queryPoint(13.4, 52.5)
        assertTrue((declaredLarge.result as EdrResult.UpstreamError).message.contains("payload size"))

        // Unit conversion helpers
        assertEquals(10.0, OpenMeteoTelemetryClient.toMetersPerSecond(36.0, "km/h")!!, 0.01)
        assertEquals(5.14444, OpenMeteoTelemetryClient.toMetersPerSecond(10.0, "knots")!!, 0.01)
        assertEquals(4.4704, OpenMeteoTelemetryClient.toMetersPerSecond(10.0, "mph")!!, 0.01)
        assertNull(OpenMeteoTelemetryClient.toMetersPerSecond(10.0, "furlongs"))
        assertNull(OpenMeteoTelemetryClient.toMetersPerSecond(200.0, "m/s"))

        assertEquals(1013.2, OpenMeteoTelemetryClient.toHectopascals(101.32, "kPa")!!, 0.1)
        assertEquals(1013.25, OpenMeteoTelemetryClient.toHectopascals(101325.0, "Pa")!!, 0.1)
        assertEquals(1013.2, OpenMeteoTelemetryClient.toHectopascals(29.92, "inHg")!!, 0.5)
        assertNull(OpenMeteoTelemetryClient.toHectopascals(1013.0, "psi"))
        assertNull(OpenMeteoTelemetryClient.toHectopascals(500.0, "hPa"))

        assertNull(OpenMeteoTelemetryClient.cleanNumber(Double.NaN))
        assertNull(OpenMeteoTelemetryClient.cleanNumber(-999.0))
        assertEquals(10L, OpenMeteoTelemetryClient.parseRetryAfterSeconds(null, now.toEpochMilli()))
    }

    @Test
    fun pointIdentifyService_customHttpsRejectsUnsafeUrlsAndAppliesCredentials() = runBlocking {
        var appliedAuthHeader: String? = null
        val creds = object : OgcCredentialProvider {
            override fun apply(request: Request.Builder, url: HttpUrl) {
                request.header("Authorization", "Bearer test-token")
            }
        }
        val coverageJson = """
            {
              "type": "Coverage",
              "domain": { "type": "Domain", "domainType": "Point", "axes": { "t": { "values": ["2026-12-07T12:00:00Z"] } } },
              "parameters": { "temp": { "description": { "en": "Temp" }, "unit": { "symbol": "C" } } },
              "ranges": { "temp": { "axisNames": ["t"], "shape": [1], "values": [21.5] } }
            }
        """.trimIndent()

        val service = PointIdentifyService(
            httpClient = mockHttp { chain ->
                appliedAuthHeader = chain.request().header("Authorization")
                response(chain, coverageJson)
            },
            credentialProvider = creds,
        )

        // Rejects http, userinfo, query, fragment
        for (badBase in listOf(
            "http://custom.example.org",
            "https://user:pass@custom.example.org",
            "https://custom.example.org?foo=bar",
            "https://custom.example.org#frag",
        )) {
            val plan = service.resolvePlan(badBase, "weather", GeoPoint(40.0, -105.0))
            val res = service.identify(plan, requestId = 1L)
            assertTrue("Expected Failed for $badBase", res is IdentifyState.Failed)
            assertTrue(res.summary.contains("HTTPS"))
        }

        // Valid custom HTTPS endpoint succeeds with credentials
        val validPlan = service.resolvePlan("https://custom.example.org", "weather", GeoPoint(40.0, -105.0))
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.CUSTOM_OGC_EDR, validPlan.plan.strategy)
        assertEquals("custom.example.org", validPlan.initialAttribution)
        val ok = service.identify(validPlan, requestId = 9L)
        assertTrue(ok is IdentifyState.Succeeded)
        assertEquals("Bearer test-token", appliedAuthHeader)
        assertNotNull((ok as IdentifyState.Succeeded).coverage)

        // Legacy broken default and Open-Meteo explicit base URL routing
        val legacyPlan = service.resolvePlan(
            "https://edr.geosweep.app/collections/surface-weather",
            "surface-weather",
            GeoPoint(40.0, -105.0),
        )
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.NWS_PRIMARY_THEN_OPEN_METEO, legacyPlan.plan.strategy)

        val omPlan = service.resolvePlan(
            DefaultEndpoints.OPEN_METEO_BASE_URL,
            "forecast",
            GeoPoint(40.0, -105.0),
        )
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.OPEN_METEO_DIRECT, omPlan.plan.strategy)
        assertEquals(OpenMeteoTelemetryClient.ATTRIBUTION, omPlan.initialAttribution)

        // mapResultToIdentifyState covers 404, 400, 0, RateLimited, Offline
        val mapped404 = PointIdentifyService.mapResultToIdentifyState(
            1L,
            "host",
            EdrResult.UpstreamError(404, "Not Found", retryable = false),
        ) as IdentifyState.Failed
        assertTrue(mapped404.summary.contains("No point telemetry available"))

        val mapped400 = PointIdentifyService.mapResultToIdentifyState(
            2L,
            "host",
            EdrResult.UpstreamError(400, "Bad Request", retryable = false),
        ) as IdentifyState.Failed
        assertTrue(mapped400.summary.contains("EDR position query"))

        val mappedCode0 = PointIdentifyService.mapResultToIdentifyState(
            3L,
            "host",
            EdrResult.UpstreamError(0, "Local error", retryable = false),
        ) as IdentifyState.Failed
        assertEquals("EDR Error: Local error", mappedCode0.summary)

        val mappedOffline = PointIdentifyService.mapResultToIdentifyState(
            4L,
            "host",
            EdrResult.Offline("No route"),
        ) as IdentifyState.Offline
        assertEquals("Offline: No route", mappedOffline.summary)

        // Throwing credentialProvider is caught cleanly as IdentifyState.Failed
        val throwingService = PointIdentifyService(
            httpClient = mockHttp { response(it, coverageJson) },
            credentialProvider = object : OgcCredentialProvider {
                override fun apply(request: Request.Builder, url: HttpUrl) {
                    throw RuntimeException("keystore locked")
                }
            },
        )
        val failed = throwingService.identify(validPlan, requestId = 10L)
        assertTrue(failed is IdentifyState.Failed)
    }

    @Test
    fun nws_stationFallbacksUnitsPrecipAndCustomBaseUrl() = runBlocking {
        val customBase = "https://nws-mirror.example.org"
        val points = """{"properties":{
            "observationStations":"$customBase/gridpoints/BOU/1,1/stations",
            "forecastHourly":"$customBase/gridpoints/BOU/1,1/forecast/hourly"
        }}"""
        // Station 0: untrusted host -> skipped; Station 1: precip-only + bad timestamp -> skipped?
        // First test: 3 stations where station 0 has bad timestamp, station 1 succeeds with dewpoint-only & no timestamp
        val stations = """{"features":[
            {"id":"https://evil.example/stations/EVIL","properties":{"stationIdentifier":"EVIL"}},
            {"id":"$customBase/stations/KONE","properties":{"stationIdentifier":"KONE"}},
            {"id":"$customBase/stations/KTWO","properties":{"stationIdentifier":"KTWO"}}
        ]}"""
        val requestedPaths = mutableListOf<String>()
        val obsDewOnly = """{"properties":{
            "dewpoint":{"value":12.5,"unitCode":"wmoUnit:degC"},
            "windSpeed":{"value":10.0,"unitCode":"wmoUnit:mi_h-1"},
            "windDirection":{"value":400.0,"unitCode":"wmoUnit:degree_(angle)"},
            "precipitationLastHour":{"value":2.5,"unitCode":"wmoUnit:cm"}
        }}"""
        val res1 = NwsPointTelemetryClient(
            mockHttp { chain ->
                val p = chain.request().url.encodedPath
                requestedPaths += p
                when {
                    p.startsWith("/points/") -> response(chain, points, contentType = null)
                    p.endsWith("/stations") -> response(chain, stations)
                    p.endsWith("/stations/KONE/observations/latest") -> response(chain, obsDewOnly)
                    else -> error("Unexpected path: $p")
                }
            },
            pointsBaseUrl = customBase,
            nowProvider = { now },
        ).queryPoint(-104.99, 39.74)

        assertEquals("NOAA / NWS (KONE)", res1.attribution)
        val ok1 = res1.result as EdrResult.Success
        assertNull(ok1.timestampIso)
        assertTrue(ok1.summary.contains("wind: 4.5 m/s"))
        val cov1 = ok1.coverage!!
        assertFalse(cov1.axes.containsKey("t"))
        assertEquals(emptyList<String>(), cov1.ranges["dew"]!!.axisNames)
        assertEquals(12.5, (cov1.ranges["dew"]!!.values.single() as CoverageValue.NumberValue).value, 0.01)
        assertEquals(4.4704, (cov1.ranges["wspd"]!!.values.single() as CoverageValue.NumberValue).value, 0.01)
        assertEquals(25.0, (cov1.ranges["precip"]!!.values.single() as CoverageValue.NumberValue).value, 0.01)
        assertFalse(cov1.ranges.containsKey("uwnd"))
        assertFalse(requestedPaths.any { it.contains("KTWO") })

        // Dewpoint-only summary falls back to "Telemetry received" when temp/wind/rh are null/out-of-range
        val obsOnlyDew = """{"properties":{
            "timestamp":"2026-12-07T11:50:00Z",
            "temperature":{"value":9999,"unitCode":"wmoUnit:degC"},
            "dewpoint":{"value":8.0,"unitCode":"wmoUnit:degC"},
            "windSpeed":{"value":150.0,"unitCode":"wmoUnit:m_s-1"},
            "relativeHumidity":{"value":null,"unitCode":"wmoUnit:percent"},
            "precipitationLastHour":{"value":3000.0,"unitCode":"wmoUnit:mm"}
        }}"""
        val resDewOnly = NwsPointTelemetryClient(
            mockHttp { chain ->
                val p = chain.request().url.encodedPath
                when {
                    p.startsWith("/points/") -> response(chain, points)
                    p.endsWith("/stations") -> response(chain, """{"features":[{"id":"$customBase/stations/KONE"}]}""")
                    p.endsWith("/observations/latest") -> response(chain, obsOnlyDew)
                    else -> error("Unexpected path: $p")
                }
            },
            pointsBaseUrl = customBase,
            nowProvider = { now },
        ).queryPoint(-104.99, 39.74)
        val okDew = resDewOnly.result as EdrResult.Success
        assertEquals("Telemetry received", okDew.summary)
        assertFalse(okDew.coverage!!.ranges.containsKey("temp"))
        assertFalse(okDew.coverage!!.ranges.containsKey("wspd"))
        assertFalse(okDew.coverage!!.ranges.containsKey("rh"))
        assertFalse(okDew.coverage!!.ranges.containsKey("precip"))

        // Station loop skips: HTTP 404 obs, bad timestamp, missing properties, precip-only (all 4 primary metrics null)
        // and never queries the 3rd station (minOf(2, features.length()))
        val threeStations = """{"features":[
            {"id":"$customBase/stations/KONE"},
            {"id":"$customBase/stations/KTWO"},
            {"id":"$customBase/stations/KTHREE"}
        ]}"""
        val visitedStations = mutableListOf<String>()
        val fallbackHourly = """{"properties":{"periods":[{
            "relativeHumidity":{"value":62.0,"unitCode":"wmoUnit:percent"},
            "windSpeed":"20 kt",
            "windDirection":"S"
        }]}}"""
        val resSkipToHourly = NwsPointTelemetryClient(
            mockHttp { chain ->
                val p = chain.request().url.encodedPath
                when {
                    p.startsWith("/points/") -> response(chain, points)
                    p.endsWith("/stations") -> response(chain, threeStations)
                    p.endsWith("/stations/KONE/observations/latest") -> {
                        visitedStations += "KONE"
                        response(chain, """{"properties":{"timestamp":"bad-ts","temperature":{"value":10.0}}}""")
                    }
                    p.endsWith("/stations/KTWO/observations/latest") -> {
                        visitedStations += "KTWO"
                        response(chain, """{"properties":{"precipitationLastHour":{"value":5.0,"unitCode":"wmoUnit:mm"}}}""")
                    }
                    p.endsWith("/stations/KTHREE/observations/latest") -> {
                        visitedStations += "KTHREE"
                        error("Must not query 3rd station")
                    }
                    p.endsWith("/forecast/hourly") -> response(chain, fallbackHourly)
                    else -> response(chain, "{}")
                }
            },
            pointsBaseUrl = customBase,
            nowProvider = { now },
        ).queryPoint(-104.99, 39.74)

        assertEquals(listOf("KONE", "KTWO"), visitedStations)
        assertEquals("NOAA / NWS Grid Forecast", resSkipToHourly.attribution)
        val hOk = resSkipToHourly.result as EdrResult.Success
        assertNull(hOk.timestampIso)
        val hCov = hOk.coverage!!
        assertFalse(hCov.ranges.containsKey("temp"))
        assertEquals(62.0, (hCov.ranges["rh"]!!.values.single() as CoverageValue.NumberValue).value, 0.01)
        val expectedMps = 20.0 * 0.514444
        assertEquals(0.0, (hCov.ranges["uwnd"]!!.values.single() as CoverageValue.NumberValue).value, 0.01)
        assertEquals(expectedMps, (hCov.ranges["vwnd"]!!.values.single() as CoverageValue.NumberValue).value, 0.01)
    }

    @Test
    fun nws_hourlyForecastCardinalsWindUnitsAndFallbackEdges() = runBlocking {
        val points = """{"properties":{
            "observationStations":"https://api.weather.gov/gridpoints/BOU/1,1/stations",
            "forecastHourly":"https://api.weather.gov/gridpoints/BOU/1,1/forecast/hourly"
        }}"""
        val cardinals = listOf(
            "N" to 0.0, "NNE" to 22.5, "NE" to 45.0, "ENE" to 67.5,
            "E" to 90.0, "ESE" to 112.5, "SE" to 135.0, "SSE" to 157.5,
            "S" to 180.0, "SSW" to 202.5, "SW" to 225.0, "WSW" to 247.5,
            "W" to 270.0, "WNW" to 292.5, "NW" to 315.0, "NNW" to 337.5,
        )
        for ((dir, deg) in cardinals) {
            val hourly = """{"properties":{"periods":[{
                "temperature":50,"temperatureUnit":"F",
                "windSpeed":"10 m/s","windDirection":" ${dir.lowercase()} ",
                "startTime":"2026-12-07T12:00:00Z"
            }]}}"""
            val res = NwsPointTelemetryClient(
                mockHttp { chain ->
                    val p = chain.request().url.encodedPath
                    when {
                        p.startsWith("/points/") -> response(chain, points)
                        p.endsWith("/stations") -> response(chain, "{}", code = 500)
                        p.endsWith("/forecast/hourly") -> response(chain, hourly)
                        else -> response(chain, "{}")
                    }
                },
                nowProvider = { now },
            ).queryPoint(-104.99, 39.74)
            val cov = (res.result as EdrResult.Success).coverage!!
            val rad = Math.toRadians(deg)
            assertEquals("u for $dir", -10.0 * sin(rad), (cov.ranges["uwnd"]!!.values.single() as CoverageValue.NumberValue).value, 0.01)
            assertEquals("v for $dir", -10.0 * cos(rad), (cov.ranges["vwnd"]!!.values.single() as CoverageValue.NumberValue).value, 0.01)
        }

        // Forecast wind units: km/h, mph, unknown/calm -> omitted, plus fallback to Open-Meteo when hourly periods empty
        val hourlyKph = """{"properties":{"periods":[{
            "temperature":68,"temperatureUnit":"F",
            "windSpeed":"36 kph","windDirection":"N",
            "startTime":"2026-12-07T12:00:00Z"
        }]}}"""
        val kphRes = NwsPointTelemetryClient(
            mockHttp { chain ->
                val p = chain.request().url.encodedPath
                when {
                    p.startsWith("/points/") -> response(chain, points)
                    p.endsWith("/stations") -> response(chain, """{"features":[]}""")
                    p.endsWith("/forecast/hourly") -> response(chain, hourlyKph)
                    else -> response(chain, "{}")
                }
            },
            nowProvider = { now },
        ).queryPoint(-104.99, 39.74)
        val kphCov = (kphRes.result as EdrResult.Success).coverage!!
        assertEquals(0.0, (kphCov.ranges["uwnd"]!!.values.single() as CoverageValue.NumberValue).value, 0.01)
        assertEquals(-10.0, (kphCov.ranges["vwnd"]!!.values.single() as CoverageValue.NumberValue).value, 0.01)

        // /points missing properties + Open-Meteo fallback returning 429, Offline, and malformed JSON (httpCode=0)
        val fallback429 = NwsPointTelemetryClient(
            mockHttp { chain ->
                if (chain.request().url.host == "api.weather.gov") {
                    response(chain, """{"id":"no-props"}""")
                } else {
                    response(chain, "{}", code = 429, headers = mapOf("Retry-After" to "33"))
                }
            },
            nowProvider = { now },
        ).queryPoint(-104.99, 39.74)
        assertEquals(33L, (fallback429.result as EdrResult.RateLimited).retryAfterSeconds)

        val fallbackOffline = NwsPointTelemetryClient(
            mockHttp { chain ->
                if (chain.request().url.host == "api.weather.gov") {
                    response(chain, "{}", code = 404)
                } else {
                    throw IOException()
                }
            },
            nowProvider = { now },
        ).queryPoint(-104.99, 39.74)
        assertEquals("Network unavailable", (fallbackOffline.result as EdrResult.Offline).message)

        val fallbackMalformed = NwsPointTelemetryClient(
            mockHttp { chain ->
                if (chain.request().url.host == "api.weather.gov") {
                    response(chain, points)
                } else {
                    response(chain, "{bad-json")
                }
            },
            nowProvider = { now },
        ).queryPoint(-104.99, 39.74)
        assertEquals(0, (fallbackMalformed.result as EdrResult.UpstreamError).httpCode)

        // NWS Retry-After non-numeric -> 10s, 0 -> 1s, chunked oversized body -> payload size error
        val rlBadHeader = NwsPointTelemetryClient(
            mockHttp { chain -> response(chain, "{}", code = 429, headers = mapOf("Retry-After" to "later")) },
            nowProvider = { now },
        ).queryPoint(-75.5, 39.0)
        assertEquals(10L, (rlBadHeader.result as EdrResult.RateLimited).retryAfterSeconds)

        val rlZero = NwsPointTelemetryClient(
            mockHttp { chain -> response(chain, "{}", code = 429, headers = mapOf("Retry-After" to "0")) },
            nowProvider = { now },
        ).queryPoint(-75.5, 39.0)
        assertEquals(1L, (rlZero.result as EdrResult.RateLimited).retryAfterSeconds)

        val chunkedOversized = NwsPointTelemetryClient(
            mockHttp { chain -> chunkedOversizedResponse(chain) },
            nowProvider = { now },
        ).queryPoint(-75.5, 39.0)
        assertTrue((chunkedOversized.result as EdrResult.UpstreamError).message.contains("payload size"))

        // Cancellation propagates from NWS client
        val started = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val callCanceled = AtomicBoolean(false)
        val release = CountDownLatch(1)
        val cancelHttp = mockHttp { chain ->
            val call = chain.call()
            started.countDown()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (!call.isCanceled() && System.nanoTime() < deadline && release.count > 0) {
                Thread.sleep(10)
            }
            callCanceled.set(call.isCanceled())
            finished.countDown()
            throw IOException("Canceled")
        }
        var caughtCancel = false
        val job = launch(Dispatchers.Default) {
            try {
                NwsPointTelemetryClient(cancelHttp, nowProvider = { now }).queryPoint(-75.5, 39.0)
            } catch (_: CancellationException) {
                caughtCancel = true
                throw CancellationException("propagated")
            }
        }
        assertTrue(started.await(3, TimeUnit.SECONDS))
        job.cancel()
        job.join()
        assertTrue(finished.await(3, TimeUnit.SECONDS))
        release.countDown()
        assertTrue(caughtCancel)
        assertTrue(callCanceled.get())
    }

    @Test
    fun openMeteo_retryAfterHttpDatesUnitsAndMissingHeaderBranches() = runBlocking {
        // Retry-After HTTP-date edge cases (past, exact ceil with ms offset, far-future clamp, whitespace, +N, 0)
        val nowMs = Instant.parse("2026-12-07T12:00:00.250Z").toEpochMilli()
        assertEquals(1L, OpenMeteoTelemetryClient.parseRetryAfterSeconds("Mon, 07 Dec 2026 11:59:00 GMT", nowMs))
        assertEquals(10L, OpenMeteoTelemetryClient.parseRetryAfterSeconds("Mon, 07 Dec 2026 12:00:10 GMT", nowMs))
        assertEquals(300L, OpenMeteoTelemetryClient.parseRetryAfterSeconds("Mon, 07 Dec 2026 12:15:00 GMT", nowMs))
        assertEquals(10L, OpenMeteoTelemetryClient.parseRetryAfterSeconds("   ", nowMs))
        assertEquals(1L, OpenMeteoTelemetryClient.parseRetryAfterSeconds("0", nowMs))
        assertEquals(15L, OpenMeteoTelemetryClient.parseRetryAfterSeconds("+15", nowMs))

        // HTTP 429 with HTTP-date via queryPoint using explicit nowEpochMs
        val rlHttpDate = OpenMeteoTelemetryClient(
            mockHttp { chain ->
                response(chain, "{}", code = 429, headers = mapOf("Retry-After" to "Mon, 07 Dec 2026 12:00:42 GMT"))
            },
            nowEpochMs = { Instant.parse("2026-12-07T12:00:00Z").toEpochMilli() },
        ).queryPoint(13.4, 52.5)
        assertEquals(42L, (rlHttpDate.result as EdrResult.RateLimited).retryAfterSeconds)

        // All remaining unit aliases and range boundaries
        assertEquals(20.0, OpenMeteoTelemetryClient.toCelsius(68.0, "Fahrenheit")!!, 0.01)
        assertEquals(20.0, OpenMeteoTelemetryClient.toCelsius(293.15, "Kelvin")!!, 0.01)
        assertEquals(20.0, OpenMeteoTelemetryClient.toCelsius(20.0, "celsius")!!, 0.01)
        assertEquals(20.0, OpenMeteoTelemetryClient.toCelsius(20.0, null)!!, 0.01)
        assertNull(OpenMeteoTelemetryClient.toCelsius(-95.0, "C"))
        assertNull(OpenMeteoTelemetryClient.toCelsius(70.0, "C"))

        assertEquals(5.0, OpenMeteoTelemetryClient.toMetersPerSecond(5.0, "mps")!!, 0.01)
        assertEquals(5.0, OpenMeteoTelemetryClient.toMetersPerSecond(5.0, null)!!, 0.01)
        assertEquals(10.0, OpenMeteoTelemetryClient.toMetersPerSecond(36.0, "kph")!!, 0.01)
        assertEquals(5.14444, OpenMeteoTelemetryClient.toMetersPerSecond(10.0, "kts")!!, 0.01)
        assertEquals(4.4704, OpenMeteoTelemetryClient.toMetersPerSecond(10.0, "mi/h")!!, 0.01)
        assertNull(OpenMeteoTelemetryClient.toMetersPerSecond(-1.0, "m/s"))

        assertEquals(1013.2, OpenMeteoTelemetryClient.toHectopascals(1013.2, "mbar")!!, 0.01)
        assertEquals(1013.2, OpenMeteoTelemetryClient.toHectopascals(1013.2, null)!!, 0.01)
        assertNull(OpenMeteoTelemetryClient.toHectopascals(1150.0, "hPa"))

        // Missing Content-Type header + non-string time + pressure-only payload succeeds
        val missingCt = OpenMeteoTelemetryClient(
            mockHttp { chain ->
                response(
                    chain,
                    """{"current":{"time":12345,"surface_pressure":1013.2}}""",
                    contentType = null,
                )
            },
        ).queryPoint(13.4, 52.5)
        val ok = missingCt.result as EdrResult.Success
        assertNull(ok.timestampIso)
        assertEquals("pressure: 1013.2 hPa", ok.summary)
        assertEquals(1013.2, (ok.coverage!!.ranges["surface_pressure"]!!.values.single() as CoverageValue.NumberValue).value, 0.01)

        // IOException with null message -> default "Network unavailable"
        val offline = OpenMeteoTelemetryClient(
            mockHttp { throw IOException() },
        ).queryPoint(13.4, 52.5)
        assertEquals("Network unavailable", (offline.result as EdrResult.Offline).message)
    }
}
