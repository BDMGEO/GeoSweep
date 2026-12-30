package com.geoauto.app.data

import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.data.network.NoOgcCredentialProvider
import com.geoauto.app.geo.GeoPoint
import com.geoauto.app.networking.AuthenticatedRequestCacheBypassInterceptor
import com.geoauto.app.networking.SafeRedirectAndSizeInterceptor
import com.geoauto.app.networking.SixHourImageryCachePolicy
import com.geoauto.app.networking.TileReuseInterceptor
import com.geoauto.app.networking.TileTraffic
import com.geoauto.app.ogc.FairUseBackoffInterceptor
import com.geoauto.app.ui.identify.EdrTelemetryMapper
import com.geoauto.app.ui.identify.PointIdentifyUiState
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class OpenMeteoTelemetryClientTest {

    @Test
    fun identifyRequestUsesSharedCacheAndSizePolicies() = runBlocking {
        val traffic = TileTraffic()
        var calls = 0
        val client = OkHttpClient.Builder()
            .addInterceptor(AuthenticatedRequestCacheBypassInterceptor(NoOgcCredentialProvider))
            .addInterceptor(TileReuseInterceptor(SixHourImageryCachePolicy(), traffic, FairUseBackoffInterceptor()))
            .addInterceptor(SafeRedirectAndSizeInterceptor())
            .addInterceptor { chain ->
                calls++
                assertTrue(chain.request().cacheControl.noStore)
                assertEquals("edr-identify", chain.request().header("X-GeoAuto-Layer-Id"))
                jsonResponse(chain, """{"current":{"temperature_2m":12}}""")
            }.build()
        val telemetry = OpenMeteoTelemetryClient(client)
        assertTrue(telemetry.queryPoint(13.4, 52.5).result is EdrResult.Success)
        assertTrue(telemetry.queryPoint(13.4, 52.5).result is EdrResult.Success)
        assertEquals(2, calls)
        assertEquals(0, traffic.state.value.requests)
    }

    @Test
    fun temperatureUnitsAndRetryAfterUseExplicitClock() {
        assertNull(OpenMeteoTelemetryClient.toCelsius(20.0, "unknown"))
        assertEquals(20.0, OpenMeteoTelemetryClient.toCelsius(68.0, "degF")!!, 0.001)
        assertEquals(20.0, OpenMeteoTelemetryClient.toCelsius(293.15, "K")!!, 0.001)
        assertEquals(20.0, OpenMeteoTelemetryClient.toCelsius(20.0, "°C")!!, 0.001)
        val now = Instant.parse("2026-12-29T18:00:00Z").toEpochMilli()
        assertEquals(45L, OpenMeteoTelemetryClient.parseRetryAfterSeconds("Tue, 29 Dec 2026 18:00:45 GMT", now))
        assertEquals(1L, OpenMeteoTelemetryClient.parseRetryAfterSeconds("-5", now))
        assertEquals(300L, OpenMeteoTelemetryClient.parseRetryAfterSeconds("999999", now))
        assertEquals(300L, OpenMeteoTelemetryClient.parseRetryAfterSeconds("99999999999999999999999", now))
        assertEquals(1L, OpenMeteoTelemetryClient.parseRetryAfterSeconds("-99999999999999999999999", now))
        assertEquals(10L, OpenMeteoTelemetryClient.parseRetryAfterSeconds("bad", now))
    }

    @Test
    fun usIdentifyFallsBackOnServerErrorsButHonors429() = runBlocking {
        for (status in listOf(404, 500, 502, 503, 429)) {
            val hosts = mutableListOf<String>()
            val service = PointIdentifyService(mockHttpClient { chain ->
                hosts += chain.request().url.host
                if (chain.request().url.host == "api.weather.gov") {
                    jsonResponse(chain, "{}", code = status)
                } else {
                    jsonResponse(chain, """{"current":{"temperature_2m":12}}""")
                }
            }, NoOgcCredentialProvider)
            val plan = service.resolvePlan(DefaultEndpoints.NOAA_NWS_BASE_URL, "points", GeoPoint(39.0707, -75.5602))
            val result = service.identify(plan)
            if (status == 429) {
                assertTrue(result is IdentifyState.RateLimited)
                assertEquals(listOf("api.weather.gov"), hosts)
            } else {
                assertTrue("HTTP $status", result is IdentifyState.Succeeded)
                assertEquals(listOf("api.weather.gov", "api.open-meteo.com"), hosts)
            }
        }
    }

    private fun mockHttpClient(
        handler: (Interceptor.Chain) -> Response,
    ): OkHttpClient = OkHttpClient.Builder().addInterceptor(Interceptor(handler)).build()

    private fun jsonResponse(
        chain: Interceptor.Chain,
        body: String,
        code: Int = 200,
        contentType: String = "application/json",
        retryAfter: String? = null,
    ): Response = Response.Builder()
        .request(chain.request())
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("Status $code")
        .apply { if (retryAfter != null) header("Retry-After", retryAfter) }
        .body(body.toResponseBody(contentType.toMediaType()))
        .build()

    @Test
    fun buildForecastUrlEnforcesLocaleUsAndGridRounding() {
        val previous = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY)
        try {
            val url = OpenMeteoTelemetryClient.buildForecastUrl(lon = -0.001, lat = 52.524)
            assertEquals("api.open-meteo.com", url.host)
            assertEquals("/v1/forecast", url.encodedPath)
            assertEquals("52.52", url.queryParameter("latitude"))
            assertEquals("0.00", url.queryParameter("longitude"))
            assertEquals(
                "temperature_2m,relative_humidity_2m,surface_pressure,wind_speed_10m",
                url.queryParameter("current"),
            )
            assertEquals("ms", url.queryParameter("wind_speed_unit"))
            assertEquals("UTC", url.queryParameter("timezone"))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun parsesCurrentFieldsSetsIdentifyHeaderAndMapsImperialMetricAndStale() = runBlocking {
        val seenHeaders = mutableMapOf<String, String?>()
        val payload = """
            {
              "current_units": {
                "temperature_2m": "°C",
                "relative_humidity_2m": "%",
                "surface_pressure": "hPa",
                "wind_speed_10m": "m/s"
              },
              "current": {
                "time": "2026-12-29T18:00",
                "temperature_2m": 10.0,
                "relative_humidity_2m": 65.4,
                "surface_pressure": 1013.2,
                "wind_speed_10m": 5.0
              }
            }
        """.trimIndent()
        val client = OpenMeteoTelemetryClient(
            httpClient = mockHttpClient { chain ->
                seenHeaders["X-GeoAuto-Layer-Id"] = chain.request().header("X-GeoAuto-Layer-Id")
                jsonResponse(chain, payload)
            },
        )

        val response = client.queryPoint(lon = 13.4050, lat = 52.5200)
        assertEquals("edr-identify", seenHeaders["X-GeoAuto-Layer-Id"])
        assertEquals(OpenMeteoTelemetryClient.ATTRIBUTION, response.attribution)
        assertTrue(response.result is EdrResult.Success)
        val success = response.result as EdrResult.Success
        assertEquals("2026-12-29T18:00:00Z", success.timestampIso)

        val coverage = success.coverage!!
        assertEquals(listOf("t"), coverage.ranges["air_temperature"]!!.axisNames)
        assertEquals(10.0, (coverage.ranges["air_temperature"]!!.values.single() as CoverageValue.NumberValue).value, 0.01)
        assertEquals(5.0, (coverage.ranges["wind_speed"]!!.values.single() as CoverageValue.NumberValue).value, 0.01)
        assertEquals(65.0, (coverage.ranges["relative_humidity"]!!.values.single() as CoverageValue.NumberValue).value, 0.01)
        assertEquals(1013.2, (coverage.ranges["surface_pressure"]!!.values.single() as CoverageValue.NumberValue).value, 0.01)

        val imperialLive = EdrTelemetryMapper.map(
            lat = 52.52,
            lon = 13.405,
            isLoading = false,
            edrResult = success,
            coverage = coverage,
            fallbackSummary = success.summary,
            attribution = response.attribution,
            unitSystem = MeasurementSystem.IMPERIAL,
            now = Instant.parse("2026-12-29T18:09:59Z"),
        ) as PointIdentifyUiState.Success
        assertTrue(imperialLive.isLive)
        assertFalse(imperialLive.isStale)
        val impMap = imperialLive.readings.associate { it.label to it.value }
        assertEquals("50.0 °F", impMap["Temp"])
        assertEquals("11 mph", impMap["Wind"])
        assertEquals("65 %", impMap["Humidity"])
        assertEquals("1013 hPa", impMap["Pressure"])

        val metricStale = EdrTelemetryMapper.map(
            lat = 52.52,
            lon = 13.405,
            isLoading = false,
            edrResult = success,
            coverage = coverage,
            fallbackSummary = success.summary,
            attribution = response.attribution,
            unitSystem = MeasurementSystem.METRIC,
            now = Instant.parse("2026-12-29T18:10:00Z"),
        ) as PointIdentifyUiState.Success
        assertFalse(metricStale.isLive)
        assertTrue(metricStale.isStale)
        val metMap = metricStale.readings.associate { it.label to it.value }
        assertEquals("10.0 °C", metMap["Temp"])
        assertEquals("18 km/h", metMap["Wind"])
    }

    @Test
    fun filtersSentinelsNormalizesUnitsAndOmitsUnknownObservationTime() = runBlocking {
        val payload = """
            {
              "current_units": {
                "temperature_2m": "degF",
                "relative_humidity_2m": "%",
                "surface_pressure": "kPa",
                "wind_speed_10m": "km/h"
              },
              "current": {
                "time": "not-a-timestamp",
                "temperature_2m": 68.0,
                "relative_humidity_2m": -999,
                "surface_pressure": 9999,
                "wind_speed_10m": 36.0
              }
            }
        """.trimIndent()
        val response = OpenMeteoTelemetryClient(
            httpClient = mockHttpClient { chain -> jsonResponse(chain, payload) },
        ).queryPoint(lon = 2.3522, lat = 48.8566)

        assertTrue(response.result is EdrResult.Success)
        val success = response.result as EdrResult.Success
        assertNull(success.timestampIso)
        val coverage = success.coverage!!
        assertFalse(coverage.axes.containsKey("t"))
        assertEquals(20.0, (coverage.ranges["air_temperature"]!!.values.single() as CoverageValue.NumberValue).value, 0.01)
        assertEquals(10.0, (coverage.ranges["wind_speed"]!!.values.single() as CoverageValue.NumberValue).value, 0.01)
        assertFalse(coverage.ranges.containsKey("relative_humidity"))
        assertFalse(coverage.ranges.containsKey("surface_pressure"))

        val mapped = EdrTelemetryMapper.map(
            lat = 48.8566,
            lon = 2.3522,
            isLoading = false,
            edrResult = success,
            coverage = coverage,
            fallbackSummary = success.summary,
            attribution = response.attribution,
            now = Instant.parse("2026-12-29T18:01:00Z"),
        ) as PointIdentifyUiState.Success
        assertFalse(mapped.isLive)
        assertTrue(mapped.isStale)
    }

    @Test
    fun normalizesIso8601TimestampsWithoutDoubleSuffix() {
        assertEquals("2026-12-29T18:00:00Z", OpenMeteoTelemetryClient.normalizeUtcIso("2026-12-29T18:00"))
        assertEquals("2026-12-29T18:00:45Z", OpenMeteoTelemetryClient.normalizeUtcIso("2026-12-29T18:00:45"))
        assertEquals("2026-12-29T18:00:00Z", OpenMeteoTelemetryClient.normalizeUtcIso("2026-12-29T18:00:00Z"))
        assertEquals("2026-12-29T18:00:00Z", OpenMeteoTelemetryClient.normalizeUtcIso("2026-12-29T13:00:00-05:00"))
        assertNull(OpenMeteoTelemetryClient.normalizeUtcIso(""))
        assertNull(OpenMeteoTelemetryClient.normalizeUtcIso("unknown"))
    }

    @Test
    fun rejectsAllSentinelPayloadRateLimitHtmlOversizeAndOffline() = runBlocking {
        val allSentinels = """
            {
              "current": {
                "time": "2026-12-29T18:00",
                "temperature_2m": -9999,
                "relative_humidity_2m": 9999,
                "surface_pressure": -999,
                "wind_speed_10m": "bad"
              }
            }
        """.trimIndent()
        val sentinelResult = OpenMeteoTelemetryClient(
            mockHttpClient { chain -> jsonResponse(chain, allSentinels) }
        ).queryPoint(13.4, 52.5).result
        assertTrue(sentinelResult is EdrResult.UpstreamError)

        val rateLimited = OpenMeteoTelemetryClient(
            mockHttpClient { chain -> jsonResponse(chain, "{}", code = 429, retryAfter = "45") }
        ).queryPoint(13.4, 52.5).result
        assertTrue(rateLimited is EdrResult.RateLimited)
        assertEquals(45L, (rateLimited as EdrResult.RateLimited).retryAfterSeconds)

        val serverError = OpenMeteoTelemetryClient(
            mockHttpClient { chain -> jsonResponse(chain, "{}", code = 502) }
        ).queryPoint(13.4, 52.5).result
        assertTrue(serverError is EdrResult.UpstreamError)
        assertTrue((serverError as EdrResult.UpstreamError).retryable)

        val htmlPortal = OpenMeteoTelemetryClient(
            mockHttpClient { chain -> jsonResponse(chain, "<html>captive</html>", contentType = "text/html") }
        ).queryPoint(13.4, 52.5).result
        assertTrue(htmlPortal is EdrResult.UpstreamError)

        val oversized = ByteArray((OgcEdrClient.MAX_EDR_BYTES + 1024L).toInt()) { 'a'.code.toByte() }
        val oversizedResult = OpenMeteoTelemetryClient(
            mockHttpClient { chain ->
                val body = object : ResponseBody() {
                    override fun contentType() = "application/json".toMediaType()
                    override fun contentLength() = -1L
                    override fun source(): BufferedSource = Buffer().write(oversized)
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body)
                    .build()
            }
        ).queryPoint(13.4, 52.5).result
        assertTrue(oversizedResult is EdrResult.UpstreamError)

        val offline = OpenMeteoTelemetryClient(
            mockHttpClient { throw IOException("No network") }
        ).queryPoint(13.4, 52.5).result
        assertTrue(offline is EdrResult.Offline)
    }

    @Test
    fun propagatesCancellationAndCancelsInFlightCall() = runBlocking {
        val started = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val callCanceled = AtomicBoolean(false)
        val release = CountDownLatch(1)
        val http = mockHttpClient { chain ->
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

        var caughtCancellation = false
        val job = launch(Dispatchers.Default) {
            try {
                OpenMeteoTelemetryClient(httpClient = http).queryPoint(13.4050, 52.5200)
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
    fun pointIdentifyServiceRoutesNonUsDirectlyToOpenMeteoWithoutHittingNws() = runBlocking {
        val seenHosts = mutableListOf<String>()
        val payload = """
            {
              "current": {
                "time": "2026-12-29T18:00",
                "temperature_2m": 7.5,
                "relative_humidity_2m": 80,
                "surface_pressure": 1009.4,
                "wind_speed_10m": 3.2
              }
            }
        """.trimIndent()
        val service = PointIdentifyService(
            httpClient = mockHttpClient { chain ->
                seenHosts += chain.request().url.host
                jsonResponse(chain, payload)
            },
            credentialProvider = NoOgcCredentialProvider,
        )

        val resolved = service.resolvePlan(
            edrBaseUrl = DefaultEndpoints.NOAA_NWS_BASE_URL,
            edrCollectionId = "points",
            point = GeoPoint(latitude = 43.6532, longitude = -79.3832), // Toronto, Canada
        )
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.OPEN_METEO_DIRECT, resolved.plan.strategy)
        val state = service.identify(resolved, requestId = 42L)
        assertTrue(state is IdentifyState.Succeeded)
        assertEquals(listOf("api.open-meteo.com"), seenHosts)
        assertEquals(OpenMeteoTelemetryClient.ATTRIBUTION, state.attribution)
    }
}
