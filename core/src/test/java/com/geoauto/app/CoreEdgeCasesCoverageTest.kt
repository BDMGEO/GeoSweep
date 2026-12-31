package com.geoauto.app

import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.config.PhysicalUnit
import com.geoauto.app.config.ThresholdAlertTracker
import com.geoauto.app.config.ThresholdDirection
import com.geoauto.app.config.ThresholdRule
import com.geoauto.app.config.UnitConverter
import com.geoauto.app.data.CoverageAxis
import com.geoauto.app.data.CoverageJson
import com.geoauto.app.data.CoverageJsonParser
import com.geoauto.app.data.CoverageParameter
import com.geoauto.app.data.CoverageRange
import com.geoauto.app.data.CoverageValue
import com.geoauto.app.data.SixHourTimeline
import com.geoauto.app.data.network.OgcCredentialProvider
import com.geoauto.app.data.toSummary
import com.geoauto.app.diagnostics.DiagnosticsLogger
import com.geoauto.app.format.Formatters
import com.geoauto.app.map.RangeRingGeometryBuilder
import com.geoauto.app.map.RangeRingSpec
import com.geoauto.app.networking.AuthenticatedRequestCacheBypassInterceptor
import com.geoauto.app.networking.NetworkTelemetryStore
import com.geoauto.app.networking.NetworkTransport
import com.geoauto.app.networking.OgcCredentialInterceptor
import com.geoauto.app.networking.SensitiveRequestHeaders
import com.geoauto.app.networking.ServerClockInterceptor
import com.geoauto.app.networking.TelemetryInterceptor
import com.geoauto.app.networking.hasSameOrigin
import com.geoauto.app.networking.isIdentifyRequest
import com.geoauto.app.offline.OfflineBounds
import com.geoauto.app.offline.OfflineRegionPhase
import com.geoauto.app.offline.OfflineRegionSummary
import com.geoauto.app.ogc.AntimeridianRingSplitter
import com.geoauto.app.ogc.FairUseBackoffInterceptor
import com.geoauto.app.ogc.LonLat
import com.geoauto.app.ogc.RotatingGeoJsonlLogger
import com.geoauto.app.temporal.StaleDataPolicy
import com.geoauto.app.tiles.WidgetTilePlanner
import com.geoauto.app.widget.StatusPillAction
import com.geoauto.app.widget.WidgetFeedMode
import com.geoauto.app.widget.WidgetLocationSource
import com.geoauto.app.widget.WidgetSettings
import com.geoauto.app.widget.resolveStatusPillAction
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ProtocolException
import java.net.ServerSocket
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class CoreEdgeCasesCoverageTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // region RangeRingGeometryBuilder & AntimeridianRingSplitter

    @Test
    fun rangeRingSpecValidationAndUnitSystems() {
        assertEquals(1609.344, RangeRingSpec(1.0, "1 mi").meters, 1e-6)
        assertThrows(IllegalArgumentException::class.java) { RangeRingSpec(-1.0, "bad") }
        assertThrows(IllegalArgumentException::class.java) { RangeRingSpec(Double.NaN, "bad") }
        assertThrows(IllegalArgumentException::class.java) { RangeRingSpec(Double.POSITIVE_INFINITY, "bad") }
        assertThrows(IllegalArgumentException::class.java) { RangeRingSpec(1.0, "bad", listOf(0f)) }
        assertThrows(IllegalArgumentException::class.java) { RangeRingSpec(1.0, "bad", listOf(-2f)) }
        assertThrows(IllegalArgumentException::class.java) { RangeRingSpec(1.0, "bad", listOf(Float.NaN)) }

        val imperial = RangeRingGeometryBuilder.ringsFor(MeasurementSystem.IMPERIAL)
        val metric = RangeRingGeometryBuilder.ringsFor(MeasurementSystem.METRIC)
        assertEquals(3, imperial.size)
        assertEquals(3, metric.size)
        assertTrue(imperial.first().label.contains("mi"))
        assertTrue(metric.first().label.contains("km"))
    }

    @Test
    fun rangeRingDashedSegmentsLabelsLocationAndPoles() {
        // Exercise solid ring, mid dashed ring (dashLen >= gapLen -> 32 dashes), outer dashed ring (dashLen < gapLen -> 60 dashes),
        // and single-element dash pattern fallback.
        val rings = listOf(
            RangeRingSpec(1.0, "1 mi", emptyList()),
            RangeRingSpec(2.5, "2.5 mi", listOf(8f, 4f)),
            RangeRingSpec(5.0, "5 mi", listOf(2f, 4f)),
            RangeRingSpec(3.0, "3 mi", listOf(5f))
        )
        val dashedJson = JSONObject(
            RangeRingGeometryBuilder.buildRingsGeoJson(
                centerLat = 0.0,
                centerLon = 179.99,
                rings = rings,
                dashedSegments = true
            )
        )
        val features = dashedJson.getJSONArray("features")
        assertEquals(4, features.length())
        // Mid dashed ring has at least 32 segments (more if split across antimeridian)
        assertTrue(features.getJSONObject(1).getJSONObject("geometry").getJSONArray("coordinates").length() >= 32)
        // Outer dashed ring has at least 60 segments
        assertTrue(features.getJSONObject(2).getJSONObject("geometry").getJSONArray("coordinates").length() >= 60)

        val labelsJson = JSONObject(RangeRingGeometryBuilder.buildRingLabelsGeoJson(39.0, -75.5))
        assertEquals(3, labelsJson.getJSONArray("features").length())
        assertEquals("geoauto-ring-label-0", labelsJson.getJSONArray("features").getJSONObject(0).getJSONObject("properties").getString("iconId"))

        val locationJson = JSONObject(RangeRingGeometryBuilder.buildLocationPointGeoJson(39.0, -75.5, 135f))
        assertEquals(135.0, locationJson.getJSONArray("features").getJSONObject(0).getJSONObject("properties").getDouble("heading"), 1e-6)
        assertThrows(IllegalArgumentException::class.java) {
            RangeRingGeometryBuilder.buildLocationPointGeoJson(39.0, -75.5, Float.NaN)
        }
        assertThrows(IllegalArgumentException::class.java) {
            RangeRingGeometryBuilder.buildLocationPointGeoJson(95.0, 0.0, 0f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            RangeRingGeometryBuilder.buildLocationPointGeoJson(0.0, 181.0, 0f)
        }

        // Heading arrow: NaN zoom fallback, clamped zoom, and both antimeridian unwrap directions
        val nanZoomArrow = JSONObject(RangeRingGeometryBuilder.buildHeadingArrowGeoJson(40.0, -105.0, 45f, Double.NaN))
        assertEquals("Polygon", nanZoomArrow.getJSONArray("features").getJSONObject(0).getJSONObject("geometry").getString("type"))
        val eastAntimeridianArrow = JSONObject(RangeRingGeometryBuilder.buildHeadingArrowGeoJson(0.0, 179.9999, 90f, 5.0))
        val eastRing = eastAntimeridianArrow.getJSONArray("features").getJSONObject(0).getJSONObject("geometry").getJSONArray("coordinates").getJSONArray(0)
        assertEquals(5, eastRing.length())
        val westAntimeridianArrow = JSONObject(RangeRingGeometryBuilder.buildHeadingArrowGeoJson(0.0, -179.9999, 270f, 5.0))
        val westRing = westAntimeridianArrow.getJSONArray("features").getJSONObject(0).getJSONObject("geometry").getJSONArray("coordinates").getJSONArray(0)
        assertEquals(5, westRing.length())
        assertThrows(IllegalArgumentException::class.java) {
            RangeRingGeometryBuilder.buildHeadingArrowGeoJson(0.0, 0.0, Float.POSITIVE_INFINITY, 10.0)
        }

        // destinationPoint edge cases: zero distance, north pole, south pole, invalid inputs
        assertEquals(12.3 to 45.6, RangeRingGeometryBuilder.destinationPoint(12.3, 45.6, 0.0, 90.0))
        val fromNorthPole = RangeRingGeometryBuilder.destinationPoint(90.0, 0.0, 10_000.0, 45.0)
        assertTrue(fromNorthPole.first < 90.0 && fromNorthPole.first > 89.0)
        val fromSouthPole = RangeRingGeometryBuilder.destinationPoint(-90.0, 10.0, 10_000.0, 30.0)
        assertTrue(fromSouthPole.first > -90.0 && fromSouthPole.first < -89.0)
        assertThrows(IllegalArgumentException::class.java) {
            RangeRingGeometryBuilder.destinationPoint(0.0, 0.0, -1.0, 0.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            RangeRingGeometryBuilder.destinationPoint(0.0, 0.0, 100.0, Double.NaN)
        }
    }

    @Test
    fun antimeridianRingSplitterEdgeCases() {
        assertEquals(listOf(emptyList<LonLat>()), AntimeridianRingSplitter.splitAtAntimeridian(emptyList()))
        val single = listOf(LonLat(10.0, 20.0))
        assertEquals(listOf(single), AntimeridianRingSplitter.splitAtAntimeridian(single))

        // West-to-east crossing (-179 -> +179) and NaN latitude fallback
        val segments = AntimeridianRingSplitter.splitAtAntimeridian(
            listOf(LonLat(-179.0, 10.0), LonLat(179.0, Double.NaN))
        )
        assertEquals(2, segments.size)
        assertEquals(-180.0, segments[0].last().lon, 1e-6)
        assertEquals(10.0, segments[0].last().lat, 1e-6)
        assertEquals(180.0, segments[1].first().lon, 1e-6)
    }

    // endregion

    // region CoverageJson & toSummary

    @Test
    fun coverageJsonParserHandlesAllValueTypesSentinelsUnitsAndCaps() {
        val raw = JSONObject().apply {
            put("domain", JSONObject().apply {
                put("type", "Domain")
                put("axes", JSONObject().apply {
                    put("badAxis", "not-an-object")
                    put("t", JSONObject().put("values", JSONArray().apply {
                        put("2026-12-05T12:00:00Z")
                        put(JSONObject.NULL)
                    }))
                    put("x", JSONObject().put("values", JSONArray().apply {
                        put(12.5)
                        put(-999.0)
                        put(-9999.0)
                        put(9999.0)
                        put(true)
                        put("NaN")
                        put("null")
                        put("42.25")
                        put("-999")
                        put("clear")
                        put(JSONObject().put("nested", 1))
                    }))
                })
            })
            put("parameters", JSONObject().apply {
                put("badParam", 123)
                put("temp", JSONObject().apply {
                    put("description", "Air temperature")
                    put("unit", JSONObject().apply {
                        put("symbol", JSONObject().put("value", "C"))
                        put("label", JSONObject().put("en", "Celsius"))
                    })
                })
                put("wind", JSONObject().apply {
                    put("description", JSONObject.NULL)
                    put("unit", JSONObject().apply {
                        put("symbol", JSONObject.NULL)
                        put("label", "m/s")
                    })
                })
                put("flag", JSONObject().apply {
                    put("unit", JSONObject().put("symbol", "bool"))
                })
            })
            put("ranges", JSONObject().apply {
                put("badRange", "skip")
                put("temp", JSONObject().apply {
                    put("axisNames", JSONArray().put("").put("t"))
                    put("shape", JSONArray().put("notInt").put(2))
                    put("values", JSONArray().put(21.5).put(JSONObject.NULL))
                })
                put("wind", JSONObject().apply {
                    put("axisNames", JSONArray())
                    put("shape", JSONArray())
                    put("values", JSONArray())
                })
                put("flag", JSONObject().apply {
                    put("values", JSONArray().put(false))
                })
            })
        }.toString()

        val parsed = CoverageJsonParser.parse(raw)
        assertEquals("Domain", parsed.domainType)
        assertEquals(2, parsed.axes.size)
        val xVals = parsed.axes["x"]!!.values
        assertEquals(CoverageValue.NumberValue(12.5), xVals[0])
        assertEquals(CoverageValue.Missing, xVals[1])
        assertEquals(CoverageValue.Missing, xVals[2])
        assertEquals(CoverageValue.Missing, xVals[3])
        assertEquals(CoverageValue.BooleanValue(true), xVals[4])
        assertEquals(CoverageValue.Missing, xVals[5])
        assertEquals(CoverageValue.Missing, xVals[6])
        assertEquals(CoverageValue.NumberValue(42.25), xVals[7])
        assertEquals(CoverageValue.Missing, xVals[8])
        assertEquals(CoverageValue.TextValue("clear"), xVals[9])
        assertTrue(xVals[10] is CoverageValue.TextValue)

        assertEquals("C", parsed.parameters["temp"]!!.unitSymbol)
        assertEquals("Celsius", parsed.parameters["temp"]!!.unitLabel)
        assertNull(parsed.parameters["wind"]!!.description)
        assertNull(parsed.parameters["wind"]!!.unitSymbol)
        assertEquals("m/s", parsed.parameters["wind"]!!.unitLabel)
        assertEquals(listOf("t"), parsed.ranges["temp"]!!.axisNames)
        assertEquals(listOf(2), parsed.ranges["temp"]!!.shape)

        val summary = parsed.toSummary()
        assertTrue(summary.contains("temp: 2026-12-05T12:00:00Z: 21.5, --: -- C"))
        assertTrue(summary.contains("wind: -- m/s"))
        assertTrue(summary.contains("flag: false bool"))

        // Empty ranges summary
        val emptyCov = CoverageJson(null, emptyMap(), emptyMap(), emptyMap())
        assertEquals("CoverageJSON received", emptyCov.toSummary())

        // Caps and summary truncation (> MAX_SUMMARY_CHARS)
        val bigAxes = JSONObject().apply {
            repeat(CoverageJsonParser.MAX_AXES + 5) { i ->
                put("a$i", JSONObject().put("values", JSONArray().put(i)))
            }
        }
        val bigParams = JSONObject().apply {
            repeat(CoverageJsonParser.MAX_PARAMETERS + 5) { i ->
                put("p$i", JSONObject().put("description", "desc-$i"))
            }
        }
        val bigValues = JSONArray().apply {
            repeat(CoverageJsonParser.MAX_VALUES_PER_RANGE + 10) { put(it) }
        }
        val bigRanges = JSONObject().apply {
            repeat(CoverageJsonParser.MAX_RANGES + 5) { i ->
                put("p$i", JSONObject().put("values", bigValues))
            }
        }
        val bigParsed = CoverageJsonParser.parse(
            JSONObject()
                .put("domain", JSONObject().put("axes", bigAxes))
                .put("parameters", bigParams)
                .put("ranges", bigRanges)
                .toString()
        )
        assertEquals(CoverageJsonParser.MAX_AXES, bigParsed.axes.size)
        assertEquals(CoverageJsonParser.MAX_PARAMETERS, bigParsed.parameters.size)
        assertEquals(CoverageJsonParser.MAX_RANGES, bigParsed.ranges.size)
        assertEquals(CoverageJsonParser.MAX_VALUES_PER_RANGE, bigParsed.ranges["p0"]!!.values.size)
        val truncatedSummary = bigParsed.toSummary()
        assertEquals(CoverageJsonParser.MAX_SUMMARY_CHARS, truncatedSummary.length)
        assertTrue(truncatedSummary.endsWith("..."))
    }

    // endregion

    // region NetworkTelemetry

    @Test
    fun networkTelemetryStoreBoundsWindowFailuresAndReset() {
        assertThrows(IllegalArgumentException::class.java) { NetworkTelemetryStore(0) }

        val store = NetworkTelemetryStore(failureHistoryLimit = 6)
        store.updateNetwork(NetworkTransport.CELLULAR, isMetered = true, downstreamKbps = -50, upstreamKbps = -10)
        assertEquals(NetworkTransport.CELLULAR, store.state.value.transport)
        assertEquals(0, store.state.value.downstreamKbps)
        assertEquals(0, store.state.value.upstreamKbps)

        // > 64 latency samples to trigger rolling window eviction
        repeat(70) { idx ->
            store.recordRequest(
                latencyMs = if (idx == 0) -10L else 100L,
                bytesDownloaded = -5L,
                bytesUploaded = 10L,
                success = true
            )
        }
        assertEquals(70, store.state.value.sessionRequests)
        assertEquals(100L, store.state.value.averageLatencyMs)
        assertEquals(0L, store.state.value.sessionBytesDownloaded)
        assertEquals(700L, store.state.value.sessionBytesUploaded)

        // Record > failureHistoryLimit failures including null reason, long reason, blank host
        val longReason = "x".repeat(200)
        store.recordRequest(50, 0, 0, false, failureReason = null, failureHost = "  ", failureStatusCode = 500, failureEpochMs = 1000L)
        assertEquals("HTTP request failed", store.state.value.lastFailure)
        assertNull(store.state.value.lastFailureHost)
        repeat(7) { i ->
            store.recordRequest(50, 0, 0, false, failureReason = if (i == 6) longReason else "err-$i", failureHost = "api.test", failureStatusCode = 503, failureEpochMs = 2000L + i)
        }
        assertEquals(6, store.state.value.recentFailureCount)
        assertEquals(NetworkTelemetryStore.RECENT_FAILURE_EXPORT_LIMIT, store.state.value.recentFailures.size)
        assertEquals(160, store.state.value.lastFailure!!.length)
        assertEquals("api.test", store.state.value.lastFailureHost)
        assertEquals(503, store.state.value.lastFailureStatusCode)

        // Subsequent success preserves lastFailure metadata
        store.recordRequest(20, 50, 0, true)
        assertEquals("api.test", store.state.value.lastFailureHost)
        assertEquals(503, store.state.value.lastFailureStatusCode)

        // Reset clears session counters but keeps transport/metered
        store.resetSessionStats()
        assertEquals(NetworkTransport.CELLULAR, store.state.value.transport)
        assertTrue(store.state.value.isMetered)
        assertEquals(0, store.state.value.sessionRequests)
        assertEquals(0, store.state.value.recentFailureCount)
        assertNull(store.state.value.lastFailure)
    }

    @Test
    fun telemetryInterceptorHandlesUploadFailuresExceptionsCacheHitsAndRevalidation() {
        val store = NetworkTelemetryStore()

        // 1. Direct mock interceptor tests: POST upload, chunked unknown length, HTTP 500, IOException
        var mode = "post_ok"
        val mockClient = OkHttpClient.Builder()
            .addInterceptor(TelemetryInterceptor(store))
            .addInterceptor { chain ->
                when (mode) {
                    "post_ok" -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("hello".toResponseBody("text/plain".toMediaType()))
                        .build()
                    "chunked_500" -> {
                        val unknownLenBody = object : okhttp3.ResponseBody() {
                            override fun contentType() = "text/plain".toMediaType()
                            override fun contentLength() = -1L
                            override fun source(): BufferedSource = Buffer().writeUtf8("err")
                        }
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(500)
                            .message("Server Error")
                            .body(unknownLenBody)
                            .build()
                    }
                    else -> throw IOException("boom")
                }
            }
            .build()

        mockClient.newCall(
            Request.Builder()
                .url("https://example.test/upload")
                .post("payload".toRequestBody("text/plain".toMediaType()))
                .build()
        ).execute().use { assertEquals(200, it.code) }
        assertEquals(1, store.state.value.sessionRequests)
        assertEquals(5L, store.state.value.sessionBytesDownloaded)
        assertEquals(7L, store.state.value.sessionBytesUploaded)

        mode = "chunked_500"
        mockClient.newCall(Request.Builder().url("https://example.test/fail").build()).execute().use {
            assertEquals(500, it.code)
        }
        assertEquals(500, store.state.value.lastFailureStatusCode)
        assertEquals("example.test", store.state.value.lastFailureHost)

        mode = "throw"
        assertThrows(IOException::class.java) {
            mockClient.newCall(Request.Builder().url("https://example.test/io").build()).execute().close()
        }
        assertEquals("IOException", store.state.value.lastFailure)
        assertNull(store.state.value.lastFailureStatusCode)

        // 2. Real OkHttp Cache + loopback ServerSocket for pure cache hit, only-if-cached 504, and 304 revalidation
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).apply { soTimeout = 10_000 }
        val port = server.localPort
        val reqNum = AtomicInteger(0)
        val serverThread = Thread {
            try {
                while (!server.isClosed) {
                    server.accept().use { sock ->
                        sock.soTimeout = 3000
                        val reader = sock.getInputStream().bufferedReader()
                        val reqLine = reader.readLine() ?: return@use
                        var hasIfNoneMatch = false
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            if (line.startsWith("If-None-Match:", ignoreCase = true)) hasIfNoneMatch = true
                        }
                        reqNum.incrementAndGet()
                        val out = sock.getOutputStream()
                        if (hasIfNoneMatch) {
                            out.write("HTTP/1.1 304 Not Modified\r\nETag: \"v1\"\r\nCache-Control: max-age=60\r\nConnection: close\r\n\r\n".toByteArray())
                        } else if (reqLine.contains("/cacheable")) {
                            val body = "cached-data".toByteArray()
                            out.write("HTTP/1.1 200 OK\r\nETag: \"v1\"\r\nCache-Control: max-age=60\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                            out.write(body)
                        } else {
                            val body = "reval-data".toByteArray()
                            out.write("HTTP/1.1 200 OK\r\nETag: \"v1\"\r\nCache-Control: max-age=0\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                            out.write(body)
                        }
                        out.flush()
                    }
                }
            } catch (_: Exception) {
            }
        }.apply { isDaemon = true; start() }

        val cacheStore = NetworkTelemetryStore()
        val cache = Cache(tempFolder.newFolder("telemetry_cache"), 1_000_000L)
        val cachedClient = OkHttpClient.Builder()
            .cache(cache)
            .addInterceptor(TelemetryInterceptor(cacheStore))
            .build()
        try {
            // Only-if-cached miss -> 504, must NOT record network request
            cachedClient.newCall(
                Request.Builder()
                    .url("http://127.0.0.1:$port/missing")
                    .cacheControl(CacheControl.FORCE_CACHE)
                    .build()
            ).execute().use { assertEquals(504, it.code) }
            assertEquals(0, cacheStore.state.value.sessionRequests)

            // First fetch populates cache
            cachedClient.newCall(Request.Builder().url("http://127.0.0.1:$port/cacheable").build()).execute().use {
                assertEquals("cached-data", it.body.string())
            }
            assertEquals(1, cacheStore.state.value.sessionRequests)
            assertEquals(11L, cacheStore.state.value.sessionBytesDownloaded)

            // Pure cache hit -> must NOT increment sessionRequests
            cachedClient.newCall(Request.Builder().url("http://127.0.0.1:$port/cacheable").build()).execute().use {
                assertEquals("cached-data", it.body.string())
            }
            assertEquals(1, cacheStore.state.value.sessionRequests)

            // max-age=0 -> first fetch downloads 10 bytes, second revalidates with 304 (0 bytes downloaded, success = true)
            cachedClient.newCall(Request.Builder().url("http://127.0.0.1:$port/reval").build()).execute().use {
                assertEquals("reval-data", it.body.string())
            }
            assertEquals(2, cacheStore.state.value.sessionRequests)
            assertEquals(21L, cacheStore.state.value.sessionBytesDownloaded)

            cachedClient.newCall(Request.Builder().url("http://127.0.0.1:$port/reval").build()).execute().use {
                assertEquals(200, it.code)
                assertEquals("reval-data", it.body.string())
            }
            assertEquals(3, cacheStore.state.value.sessionRequests)
            assertEquals(21L, cacheStore.state.value.sessionBytesDownloaded)
            assertEquals(0, cacheStore.state.value.recentFailureCount)
        } finally {
            cache.close()
            cachedClient.connectionPool.evictAll()
            server.close()
            serverThread.join(1000)
        }
    }

    // endregion

    // region UnitConverter & ThresholdAlertTracker

    @Test
    fun unitConverterAndThresholdTrackerEdgeCases() {
        assertEquals(10.0, UnitConverter.convert(10.0, PhysicalUnit.CELSIUS, PhysicalUnit.CELSIUS), 0.0)
        assertEquals(36.0, UnitConverter.convert(10.0, PhysicalUnit.METERS_PER_SECOND, PhysicalUnit.KILOMETERS_PER_HOUR), 1e-6)
        assertEquals(10.0, UnitConverter.convert(36.0, PhysicalUnit.KILOMETERS_PER_HOUR, PhysicalUnit.METERS_PER_SECOND), 1e-6)
        assertEquals(22.3693629, UnitConverter.convert(10.0, PhysicalUnit.METERS_PER_SECOND, PhysicalUnit.MILES_PER_HOUR), 1e-5)
        assertEquals(10.0, UnitConverter.convert(22.369362920544, PhysicalUnit.MILES_PER_HOUR, PhysicalUnit.METERS_PER_SECOND), 1e-6)
        assertEquals(0.0, UnitConverter.convert(273.15, PhysicalUnit.KELVIN, PhysicalUnit.CELSIUS), 1e-6)
        assertEquals(273.15, UnitConverter.convert(0.0, PhysicalUnit.CELSIUS, PhysicalUnit.KELVIN), 1e-6)
        assertEquals(212.0, UnitConverter.convert(100.0, PhysicalUnit.CELSIUS, PhysicalUnit.FAHRENHEIT), 1e-6)
        assertEquals(100.0, UnitConverter.convert(212.0, PhysicalUnit.FAHRENHEIT, PhysicalUnit.CELSIUS), 1e-6)

        assertThrows(IllegalArgumentException::class.java) {
            UnitConverter.convert(1.0, PhysicalUnit.CELSIUS, PhysicalUnit.MILES_PER_HOUR)
        }
        assertThrows(IllegalArgumentException::class.java) {
            UnitConverter.convert(Double.NaN, PhysicalUnit.CELSIUS, PhysicalUnit.FAHRENHEIT)
        }
        assertThrows(IllegalArgumentException::class.java) {
            UnitConverter.convert(Double.MAX_VALUE, PhysicalUnit.METERS_PER_SECOND, PhysicalUnit.KILOMETERS_PER_HOUR)
        }

        assertThrows(IllegalArgumentException::class.java) {
            ThresholdRule("  ", 10.0, ThresholdDirection.AT_OR_ABOVE)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ThresholdRule("wind", Double.NaN, ThresholdDirection.AT_OR_ABOVE)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ThresholdAlertTracker(
                listOf(
                    ThresholdRule("dup", 1.0, ThresholdDirection.AT_OR_ABOVE),
                    ThresholdRule("dup", 2.0, ThresholdDirection.AT_OR_BELOW)
                )
            )
        }

        val tracker = ThresholdAlertTracker(
            listOf(
                ThresholdRule("wind", 20.0, ThresholdDirection.AT_OR_ABOVE),
                ThresholdRule("temp", 0.0, ThresholdDirection.AT_OR_BELOW)
            )
        )
        // NaN and missing keys ignored
        assertTrue(tracker.update(mapOf("wind" to Double.NaN)).isEmpty())
        val first = tracker.update(mapOf("wind" to 20.0, "temp" to 0.0))
        assertEquals(2, first.size)
        // Staying active does not re-trigger
        assertTrue(tracker.update(mapOf("wind" to 25.0, "temp" to -5.0)).isEmpty())
        // Dropping out re-arms
        assertTrue(tracker.update(mapOf("wind" to 10.0, "temp" to 2.0)).isEmpty())
        assertEquals(1, tracker.update(mapOf("temp" to -1.0)).size)
    }

    // endregion

    // region RotatingGeoJsonlLogger

    @Test
    fun rotatingGeoJsonlLoggerValidationCollisionsAndPruning() {
        val dir = tempFolder.newFolder("geojsonl")
        assertThrows(IllegalArgumentException::class.java) { RotatingGeoJsonlLogger(dir, maxBytesPerFile = 0L) }
        assertThrows(IllegalArgumentException::class.java) { RotatingGeoJsonlLogger(dir, maxRotatedFiles = -1) }
        assertThrows(IllegalArgumentException::class.java) { RotatingGeoJsonlLogger(dir, maxTotalBytes = 0L) }

        var now = 1_700_000_000_000L
        val logger = RotatingGeoJsonlLogger(
            logDir = dir,
            maxBytesPerFile = 30L,
            clockEpochMs = { now },
            maxRotatedFiles = 2,
            maxTotalBytes = 100L
        )

        // Record exceeding maxTotalBytes rejected
        assertThrows(IllegalArgumentException::class.java) {
            logger.appendFeatureLine("x".repeat(120))
        }

        // Pre-create a non-numeric rotated file to exercise fallback ordering key
        File(dir, "drive_track_legacy.geojsonl").writeText("old\n")

        // Sanitize CR, LF, and RS inside payload + trigger same-timestamp rotation collisions
        val active = logger.appendFeatureLine("{\"a\":1}\r\n\u001e{\"b\":2}")
        val content = active.readText()
        assertTrue(content.startsWith("\u001e"))
        assertFalse(content.drop(1).contains('\u001e'))
        assertFalse(content.contains('\r'))

        // Force multiple rotations at identical clock timestamp -> _1, _2 collision suffixes + pruning
        repeat(4) { i ->
            logger.appendFeatureLine("{\"record\":$i,\"pad\":\"abcdefghij\"}")
        }
        val rotated = dir.listFiles { f -> f.name != "drive_track_active.geojsonl" }?.toList().orEmpty()
        assertTrue("Expected rotated files <= maxRotatedFiles(2), got ${rotated.size}", rotated.size <= 2)
        val totalBytes = dir.listFiles()?.sumOf { it.length() } ?: 0L
        assertTrue("Expected totalBytes ($totalBytes) <= maxTotalBytes (100)", totalBytes <= 100L)
    }

    // endregion

    // region FairUseBackoffInterceptor & ServerClockInterceptor & StaleDataPolicy

    @Test
    fun fairUseBackoffCooldownHalfOpenProbeIoCircuitBreakerAndClockSkew() {
        var epochMs = 1_700_000_000_000L
        var elapsedMs = 10_000L
        val interceptor = FairUseBackoffInterceptor(
            clockEpochMs = { epochMs },
            clockElapsedMs = { elapsedMs }
        )

        assertThrows(IllegalArgumentException::class.java) {
            interceptor.isFrameStale(epochMs, maxLagMs = -1L)
        }
        assertFalse(interceptor.isFrameStale(epochMs - 599_999L))
        assertTrue(interceptor.isFrameStale(epochMs - 600_000L))
        assertNull(interceptor.remainingCooldownSeconds())
        assertEquals(0, interceptor.trackedCooldownHostCount())

        // Untrusted host Date must NOT move skew; trusted host Date moves skew clamped to +/-24h
        val farFutureDate = DateTimeFormatter.RFC_1123_DATE_TIME
            .withZone(ZoneOffset.UTC)
            .format(Instant.ofEpochMilli(epochMs + 48L * 3600L * 1000L))
        var nextCode = 200
        var nextRetryAfter: String? = null
        var nextDate: String? = farFutureDate
        var throwIo = false
        val probeEntered = CountDownLatch(1)
        val releaseProbe = CountDownLatch(1)
        var holdProbe = false

        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor { chain ->
                if (holdProbe) {
                    probeEntered.countDown()
                    releaseProbe.await(5, TimeUnit.SECONDS)
                }
                if (throwIo) throw IOException("net down")
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(nextCode)
                    .message("resp")
                    .apply {
                        nextRetryAfter?.let { header("Retry-After", it) }
                        nextDate?.let { header("Date", it) }
                    }
                    .body("ok".toResponseBody("text/plain".toMediaType()))
                    .build()
            }
            .build()

        // Untrusted host ignores Date header
        client.newCall(Request.Builder().url("https://untrusted.example.test/a").build()).execute().close()
        assertEquals(epochMs, interceptor.estimatedServerNowMs())

        // Trusted host updates skew, clamped to +24h
        client.newCall(Request.Builder().url("https://geosweep.app/status").build()).execute().close()
        assertEquals(epochMs + ServerClockInterceptor.MAX_CLOCK_SKEW_MS, interceptor.estimatedServerNowMs())

        // HTTP 503 with missing Retry-After defaults to 10s
        nextCode = 503
        nextDate = null
        nextRetryAfter = null
        client.newCall(Request.Builder().url("https://api.weather.gov/grid").build()).execute().close()
        assertTrue(interceptor.isCoolingDown("https://api.weather.gov/grid".toHttpUrl()))
        assertEquals(1, interceptor.activeCooldowns().size)
        assertEquals(10, interceptor.remainingCooldownSeconds())
        assertEquals(1, interceptor.trackedCooldownHostCount())

        // Subsequent request during cooldown gets synthetic local 429
        client.newCall(Request.Builder().url("https://api.weather.gov/grid").build()).execute().use { resp ->
            assertEquals(429, resp.code)
            assertEquals("local", resp.header(FairUseBackoffInterceptor.HEADER_LOCAL_COOLDOWN))
        }

        // only-if-cached bypasses local cooldown
        nextCode = 200
        client.newCall(
            Request.Builder()
                .url("https://api.weather.gov/grid")
                .cacheControl(CacheControl.FORCE_CACHE)
                .build()
        ).execute().use { assertEquals(200, it.code) }

        // Advance past cooldown -> half-open probe allows 1 request, blocks concurrent 2nd request with 1s retry-after
        elapsedMs += 11_000L
        holdProbe = true
        val t = Thread {
            client.newCall(Request.Builder().url("https://api.weather.gov/grid").build()).execute().close()
        }.apply { start() }
        assertTrue(probeEntered.await(3, TimeUnit.SECONDS))
        assertTrue(interceptor.isCoolingDown("https://api.weather.gov/grid".toHttpUrl()))
        client.newCall(Request.Builder().url("https://api.weather.gov/grid").build()).execute().use { blocked ->
            assertEquals(429, blocked.code)
            assertEquals("1", blocked.header("Retry-After"))
        }
        releaseProbe.countDown()
        t.join(3000)
        holdProbe = false
        assertFalse(interceptor.isCoolingDown("https://api.weather.gov/grid".toHttpUrl()))
        assertNull(interceptor.remainingCooldownSeconds())

        // Consecutive IO failures (3) trip 60s circuit breaker
        throwIo = true
        repeat(FairUseBackoffInterceptor.CONSECUTIVE_IO_FAILURE_THRESHOLD) {
            assertThrows(IOException::class.java) {
                client.newCall(Request.Builder().url("https://flaky.example.test/tile").build()).execute().close()
            }
        }
        assertTrue(interceptor.isCoolingDown("https://flaky.example.test/tile".toHttpUrl()))
        assertEquals(60, interceptor.remainingCooldownSeconds())
    }

    @Test
    fun serverClockInterceptorAndStaleDataPolicyEdgeCases() {
        assertFalse(ServerClockInterceptor.isDefaultTrustedHost("   "))
        assertTrue(ServerClockInterceptor.isDefaultTrustedHost("API.GEOSWEEP.APP."))
        assertFalse(ServerClockInterceptor.isDefaultTrustedHost("evil-geosweep.app"))
        assertNull(ServerClockInterceptor.parseRfc1123EpochMs("not-a-date"))

        val deviceMs = 1_700_000_000_000L
        val clockInterceptor = ServerClockInterceptor(
            clockEpochMs = { deviceMs },
            maxClockSkewMs = 60_000L
        )
        val serverDate = DateTimeFormatter.RFC_1123_DATE_TIME
            .withZone(ZoneOffset.UTC)
            .format(Instant.ofEpochMilli(deviceMs + 120_000L))
        val client = OkHttpClient.Builder()
            .addInterceptor(clockInterceptor)
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Date", serverDate)
                    .body("".toResponseBody("text/plain".toMediaType()))
                    .build()
            }
            .build()

        // Untrusted host does not alter offset
        client.newCall(Request.Builder().url("https://other.example.test/").build()).execute().close()
        assertEquals(0L, clockInterceptor.serverClockOffsetMs)

        // Trusted host clamps offset to maxClockSkewMs (60_000)
        client.newCall(Request.Builder().url("https://tiles.openfreemap.org/styles/dark").build()).execute().close()
        assertEquals(60_000L, clockInterceptor.serverClockOffsetMs)
        assertEquals(Instant.ofEpochMilli(deviceMs + 60_000L), clockInterceptor.estimatedServerNow())

        // StaleDataPolicy checks
        assertThrows(IllegalArgumentException::class.java) {
            StaleDataPolicy.isStale(Instant.EPOCH, threshold = Duration.ofSeconds(-1))
        }
        assertTrue(StaleDataPolicy.isStale(null, clockInterceptor, Instant.ofEpochMilli(deviceMs)))
        // With +60s server offset, data from deviceNow - 9m is actually 10m old -> stale!
        assertTrue(
            StaleDataPolicy.isStale(
                dataTimestamp = Instant.ofEpochMilli(deviceMs).minus(Duration.ofMinutes(9)),
                serverClock = clockInterceptor,
                deviceNow = Instant.ofEpochMilli(deviceMs)
            )
        )
        assertFalse(
            StaleDataPolicy.isStale(
                dataTimestamp = Instant.ofEpochMilli(deviceMs).minus(Duration.ofMinutes(8)),
                serverClock = clockInterceptor,
                deviceNow = Instant.ofEpochMilli(deviceMs)
            )
        )
    }

    // endregion

    // region OgcCredentialInterceptor

    @Test
    fun ogcCredentialHelpersAndCrossOriginRedirectGuards() {
        assertTrue("https://a.test:443/x".toHttpUrl().hasSameOrigin("https://a.test/y".toHttpUrl()))
        assertFalse("https://a.test/x".toHttpUrl().hasSameOrigin("http://a.test/x".toHttpUrl()))
        assertFalse("https://a.test/x".toHttpUrl().hasSameOrigin("https://b.test/x".toHttpUrl()))
        assertFalse("https://a.test:8443/x".toHttpUrl().hasSameOrigin("https://a.test:443/x".toHttpUrl()))

        assertTrue(isIdentifyRequest(Request.Builder().url("https://a.test/collections/c/position").build()))
        assertTrue(isIdentifyRequest(Request.Builder().url("https://a.test/x?coords=POINT(0%200)").build()))
        assertTrue(isIdentifyRequest(Request.Builder().url("https://a.test/x").header("X-GeoAuto-Layer-Id", "edr-identify").build()))
        assertFalse(isIdentifyRequest(Request.Builder().url("https://a.test/tiles/0/0/0.png").build()))

        assertTrue(SensitiveRequestHeaders.hasSensitiveHeader(Request.Builder().url("https://a.test/").header("Cookie", "s=1").build()))
        assertTrue(SensitiveRequestHeaders.hasSensitiveHeader(Request.Builder().url("https://a.test/").header("Authorization", "Bearer x").build()))
        assertFalse(SensitiveRequestHeaders.hasSensitiveHeader(Request.Builder().url("https://a.test/").header("Accept", "application/json").build()))

        // Cross-origin redirect from authenticated origin must throw ProtocolException
        val provider = object : OgcCredentialProvider {
            override fun apply(request: Request.Builder, url: HttpUrl) {
                if (url.host == "auth.example.test") request.header("Authorization", "Bearer secret")
            }
        }
        val client = OkHttpClient.Builder()
            .followRedirects(false)
            .addInterceptor(AuthenticatedRequestCacheBypassInterceptor(provider))
            .addInterceptor(OgcCredentialInterceptor(provider))
            .addInterceptor { chain ->
                val url = chain.request().url
                val location = if (url.encodedPath == "/same") "https://auth.example.test/next"
                else "https://other.example.test/steal"
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(302)
                    .message("Found")
                    .header("Location", location)
                    .body("".toResponseBody("text/plain".toMediaType()))
                    .build()
            }
            .build()

        // Same-origin redirect with credentials is allowed and marked no-store
        client.newCall(Request.Builder().url("https://auth.example.test/same").build()).execute().use { resp ->
            assertEquals(302, resp.code)
            assertEquals("no-store", resp.header("Cache-Control"))
        }

        // Cross-origin redirect with credentials is blocked
        assertThrows(ProtocolException::class.java) {
            client.newCall(Request.Builder().url("https://auth.example.test/cross").build()).execute().close()
        }
    }

    // endregion

    // region DiagnosticsLogger

    @Test
    fun diagnosticsLoggerSanitizationCapacityAndRedaction() {
        assertThrows(IllegalArgumentException::class.java) { DiagnosticsLogger(0) }

        val logger = DiagnosticsLogger(capacity = 2)
        logger.record(
            timestampMillis = 1L,
            method = "GET1234567890EXTRA",
            url = "https://api.weather.gov:8443/points/1,2?token=secret",
            statusCode = 200,
            durationMillis = -10L,
            errorClass = "  !!!  "
        )
        logger.record(
            timestampMillis = 2L,
            method = "POST",
            url = "not a valid uri :::",
            statusCode = null,
            durationMillis = 15L,
            errorClass = "java.io.IOException_" + "a".repeat(80),
            fromCache = true,
            isLocalCooldown = true
        )
        logger.record(
            timestampMillis = 3L,
            method = "HEAD",
            url = "https://geosweep.app/health",
            statusCode = 204,
            durationMillis = 5L
        )

        val events = logger.recentEvents()
        assertEquals(2, events.size)
        assertEquals("[REDACTED URL]", events[0].url)
        assertEquals(64, events[0].errorClass!!.length)
        assertTrue(events[0].fromCache)
        assertTrue(events[0].isLocalCooldown)
        assertEquals("https://geosweep.app", events[1].url)

        logger.clear()
        assertTrue(logger.recentEvents().isEmpty())

        val sanitized = DiagnosticsLogger.sanitizeSensitiveText(
            "Authorization: Bearer abc.123 X-API-Key: mykey https://user:pass@host.test/secret/path?api_key=xyz&foo=1 " +
                "encoded%3ftoken%3dabc C:\\Users\\Alice\\file.txt /home/bob/data POINT(-105.12 40.34)"
        )
        assertFalse(sanitized.contains("abc.123"))
        assertFalse(sanitized.contains("mykey"))
        assertFalse(sanitized.contains("user:pass"))
        assertFalse(sanitized.contains("xyz"))
        assertFalse(sanitized.contains("Alice"))
        assertFalse(sanitized.contains("bob"))
        assertFalse(sanitized.contains("-105.12"))
        assertTrue(sanitized.contains("POINT([REDACTED])"))
    }

    // endregion

    // region Small 1-line Core Gaps

    @Test
    fun sixHourTimelineFormattersOfflineSummaryWidgetPlannerAndSettings() {
        // SixHourTimeline
        val start = Instant.parse("2026-12-05T12:00:00Z")
        val end = Instant.parse("2026-12-05T18:00:00Z")
        assertThrows(IllegalArgumentException::class.java) { SixHourTimeline.progressFraction(start, end, start) }
        assertEquals(0f, SixHourTimeline.progressFraction(start.minusSeconds(60), start, end), 0f)
        assertEquals(0.5f, SixHourTimeline.progressFraction(start.plusSeconds(3 * 3600), start, end), 1e-4f)
        assertEquals(1f, SixHourTimeline.progressFraction(end.plusSeconds(60), start, end), 0f)
        assertEquals(start, SixHourTimeline.sixHoursBefore(end))
        assertThrows(IllegalArgumentException::class.java) {
            SixHourTimeline.isLive(end, end, Duration.ofSeconds(-1))
        }
        assertFalse(SixHourTimeline.isLive(null, end, Duration.ofMinutes(10)))
        assertTrue(SixHourTimeline.isLive(end.minusSeconds(600), end, Duration.ofMinutes(10)))
        assertFalse(SixHourTimeline.isLive(end.minusSeconds(601), end, Duration.ofMinutes(10)))

        // Formatters
        assertEquals("2026-12-05T12:00:00.000Z", Formatters.formatUtcMillis(start.toEpochMilli()))
        assertEquals("+292278994-08-17T07:12:55.807Z", Formatters.formatUtcMillis(Long.MAX_VALUE))
        assertEquals("0.00 MB", Formatters.formatMegabytes(-100L))
        assertEquals("1.00 MB", Formatters.formatMegabytes(1024L * 1024L))
        assertEquals("0.0 MB", Formatters.formatMegabytesShort(-1L))
        assertEquals("1.5 MB", Formatters.formatMegabytesShort((1.5 * 1024 * 1024).toLong()))
        assertEquals("0 B", Formatters.formatStorageSize(-5L))
        assertEquals("512 B", Formatters.formatStorageSize(512L))
        assertEquals("2 KB", Formatters.formatStorageSize(2048L))
        assertEquals("2.5 MB", Formatters.formatStorageSize((2.5 * 1024 * 1024).toLong()))
        assertEquals("1.5 GB", Formatters.formatStorageSize((1.5 * 1024 * 1024 * 1024).toLong()))

        // OfflineBounds & OfflineRegionSummary
        assertThrows(IllegalArgumentException::class.java) { OfflineBounds(10.0, 0.0, 5.0, 10.0) }
        assertThrows(IllegalArgumentException::class.java) { OfflineBounds(-90.0, 0.0, 0.0, 10.0) }
        assertThrows(IllegalArgumentException::class.java) { OfflineBounds(0.0, 10.0, 10.0, 5.0) }
        assertThrows(IllegalArgumentException::class.java) { OfflineBounds(0.0, -190.0, 10.0, 5.0) }
        val validBounds = OfflineBounds(38.0, -76.0, 40.0, -74.0)
        val idle = OfflineRegionSummary(1L, "Idle", bounds = validBounds, phase = OfflineRegionPhase.Idle)
        assertFalse(idle.isComplete)
        assertFalse(idle.isActive)
        assertNull(idle.error)
        assertEquals(0f, idle.progress, 0f)
        val downloading = idle.copy(completedResources = 5, requiredResources = 10, phase = OfflineRegionPhase.Downloading("retrying"))
        assertTrue(downloading.isActive)
        assertEquals("retrying", downloading.error)
        assertEquals(0.5f, downloading.progress, 1e-6f)
        val complete = idle.copy(completedResources = 12, requiredResources = 10, phase = OfflineRegionPhase.Complete)
        assertTrue(complete.isComplete)
        assertNull(complete.error)
        assertEquals(1f, complete.progress, 0f)
        val failed = idle.copy(phase = OfflineRegionPhase.Failed("disk full"))
        assertEquals("disk full", failed.error)

        // WidgetTilePlanner
        val croppedTiles = WidgetTilePlanner.plan(
            width = 512,
            height = 256,
            longitude = -179.9,
            latitude = 84.5,
            zoom = 6,
            basemapTemplate = "https://base.test/{z}/{x}/{y}.png",
            overlayTemplate = "https://radar.test/{z}/{x}/{y}.png",
            overlayMaxZoom = 4,
            overlayMinZoom = 2
        )
        assertTrue(croppedTiles.isNotEmpty())
        assertTrue(croppedTiles.all { it.overlayCrop != null && it.overlayUrl != null })
        assertTrue(WidgetTilePlanner.sources(croppedTiles).size <= croppedTiles.size)

        val noOverlayTiles = WidgetTilePlanner.plan(
            width = 300,
            height = 200,
            longitude = -75.5,
            latitude = 39.0,
            zoom = 3,
            basemapTemplate = "https://base.test/{z}/{x}/{y}.png",
            overlayTemplate = "https://radar.test/{z}/{x}/{y}.png",
            overlayMinZoom = 5
        )
        assertTrue(noOverlayTiles.all { it.overlayUrl == null && it.overlayCrop == null })
        assertTrue(WidgetTilePlanner.sources(noOverlayTiles).isEmpty())

        // WidgetSettingsModels
        val defaults = WidgetSettings()
        assertEquals(WidgetLocationSource.CURRENT_GPS, defaults.locationSource)
        assertEquals(
            StatusPillAction.NO_OP_IN_FLIGHT,
            resolveStatusPillAction(WidgetFeedMode.LIVE, isFetchingSingleFrame = true)
        )
        assertEquals(
            StatusPillAction.PAUSE_AND_CANCEL_PERIODIC,
            resolveStatusPillAction(WidgetFeedMode.LIVE, isFetchingSingleFrame = false)
        )
        assertEquals(
            StatusPillAction.FETCH_SINGLE_FRAME_AND_STAY_PAUSED,
            resolveStatusPillAction(WidgetFeedMode.PAUSED, isFetchingSingleFrame = false)
        )
        assertEquals(
            StatusPillAction.FETCH_SINGLE_FRAME_AND_STAY_PAUSED,
            resolveStatusPillAction(WidgetFeedMode.OFFLINE, isFetchingSingleFrame = false)
        )
    }

    // endregion
}
