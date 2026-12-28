package com.geoauto.app.ogc

import com.geoauto.app.networking.ServerClockInterceptor
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.SocketTimeoutException
import java.nio.file.Files

class OgcUtilitiesUnitTest {
    @Test
    fun antimeridianRingSplitsIntoMultipleSegments() {
        val ring = listOf(LonLat(179.9, 10.0), LonLat(-179.9, 10.0), LonLat(-179.8, 10.1))
        val segments = AntimeridianRingSplitter.splitAtAntimeridian(ring)
        assertEquals(2, segments.size)
        assertEquals(180.0, segments[0].last().lon, 0.0001)
        assertEquals(-180.0, segments[1].first().lon, 0.0001)
    }

    @Test
    fun antimeridianRingExactBoundaryCrossingsProduceFiniteLatitudes() {
        val ring = listOf(LonLat(180.0, 10.0), LonLat(-180.0, 10.0))
        val segments = AntimeridianRingSplitter.splitAtAntimeridian(ring)
        assertEquals(2, segments.size)
        segments.flatten().forEach { point ->
            assertTrue("Expected finite lon, got ${point.lon}", point.lon.isFinite())
            assertTrue("Expected finite lat, got ${point.lat}", point.lat.isFinite())
            assertTrue("Expected lat in [-90, 90], got ${point.lat}", point.lat in -90.0..90.0)
        }
        assertEquals(180.0, segments[0].last().lon, 0.0)
        assertEquals(10.0, segments[0].last().lat, 0.0)
        assertEquals(-180.0, segments[1].first().lon, 0.0)
        assertEquals(10.0, segments[1].first().lat, 0.0)
    }

    @Test
    fun ringWithoutCrossingIsSingleSegment() {
        val ring = listOf(LonLat(10.0, 0.0), LonLat(11.0, 1.0))
        assertEquals(1, AntimeridianRingSplitter.splitAtAntimeridian(ring).size)
    }

    @Test
    fun fairUseInterceptorHonorsRetryAfterAndTracksClockSkew() {
        val serverUtcMs = 1_796_565_600_000L // Sun, 06 Dec 2026 14:00:00 GMT
        val deviceNowMs = serverUtcMs + 15L * 60L * 1000L
        val interceptor = FairUseBackoffInterceptor(clockEpochMs = { deviceNowMs }, clockElapsedMs = { deviceNowMs })
        var networkCalls = 0
        val fakeNetwork = Interceptor { chain ->
            networkCalls++
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(429)
                .message("Too Many Requests")
                .header("Date", "Sun, 06 Dec 2026 14:00:00 GMT")
                .header("Retry-After", "30")
                .body("".toResponseBody(null))
                .build()
        }
        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(fakeNetwork)
            .build()
        val request = Request.Builder().url("https://api.weather.gov/tile").build()

        client.newCall(request).execute().close()
        assertFalse(interceptor.isFrameStale(serverUtcMs - 9L * 60L * 1000L))
        assertTrue(interceptor.isFrameStale(serverUtcMs - 10L * 60L * 1000L))

        val second = client.newCall(request).execute()
        assertEquals(429, second.code)
        second.close()
        assertEquals(1, networkCalls)
    }

    @Test
    fun fairUseInterceptorHandles502AndConsecutiveTimeoutsAndEvictsExpiredEntries() {
        var nowMs = 1_796_565_600_000L
        val interceptor = FairUseBackoffInterceptor(clockEpochMs = { nowMs }, clockElapsedMs = { nowMs })

        // 1. HTTP 502 trips cooldown
        var calls502 = 0
        val client502 = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                calls502++
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(502)
                    .message("Bad Gateway")
                    .header("Retry-After", "20")
                    .body("".toResponseBody(null))
                    .build()
            })
            .build()
        val req502 = Request.Builder().url("https://gw.example.test/tile").build()
        client502.newCall(req502).execute().close()
        client502.newCall(req502).execute().use { resp ->
            assertEquals(429, resp.code)
        }
        assertEquals(1, calls502)

        // 2. 3 consecutive timeouts trip cooldown; a response resets the counter
        var timeoutCalls = 0
        var shouldThrow = true
        val timeoutClient = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                timeoutCalls++
                if (shouldThrow) throw SocketTimeoutException("read timed out")
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("ok".toResponseBody(null))
                    .build()
            })
            .build()
        val timeoutReq = Request.Builder().url("https://slow.example.test/tile").build()
        assertThrows(SocketTimeoutException::class.java) { timeoutClient.newCall(timeoutReq).execute() }
        assertThrows(SocketTimeoutException::class.java) { timeoutClient.newCall(timeoutReq).execute() }
        shouldThrow = false
        timeoutClient.newCall(timeoutReq).execute().use { assertEquals(200, it.code) }
        shouldThrow = true
        repeat(3) {
            assertThrows(SocketTimeoutException::class.java) { timeoutClient.newCall(timeoutReq).execute() }
        }
        val callsBeforeCooldown = timeoutCalls
        timeoutClient.newCall(timeoutReq).execute().use { resp ->
            assertEquals(429, resp.code)
        }
        assertEquals(callsBeforeCooldown, timeoutCalls)

        // 3. Cache-only response does not poison clock skew, and extreme skew is clamped
        val cacheClient = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                val cached = Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Date", "Wed, 06 Dec 2034 14:00:00 GMT")
                    .build()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Date", "Wed, 06 Dec 2034 14:00:00 GMT")
                    .cacheResponse(cached)
                    .body("ok".toResponseBody(null))
                    .build()
            })
            .build()
        cacheClient.newCall(Request.Builder().url("https://cache.example.test/tile").build()).execute().close()
        assertEquals(nowMs, interceptor.estimatedServerNowMs())

        val extremeClient = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Date", "Wed, 06 Dec 2034 14:00:00 GMT")
                    .body("ok".toResponseBody(null))
                    .build()
            })
            .build()
        // Untrusted host Date headers must not poison server clock skew
        extremeClient.newCall(Request.Builder().url("https://skew.example.test/tile").build()).execute().close()
        assertEquals(nowMs, interceptor.estimatedServerNowMs())

        // Trusted host Date headers remain clamped to +/-24h
        extremeClient.newCall(Request.Builder().url("https://api.weather.gov/tile").build()).execute().close()
        assertEquals(nowMs + ServerClockInterceptor.MAX_CLOCK_SKEW_MS, interceptor.estimatedServerNowMs())

        // 4. Expired cooldown entries are evicted opportunistically
        nowMs += 120_000L
        val freshClient = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(503)
                    .message("Unavailable")
                    .header("Retry-After", "5")
                    .body("".toResponseBody(null))
                    .build()
            })
            .build()
        freshClient.newCall(Request.Builder().url("https://fresh.example.test/tile").build()).execute().close()
        assertEquals(1, interceptor.trackedCooldownHostCount())
    }

    @Test
    fun rotatingGeoJsonlLoggerRotatesAtCap() {
        val dir = Files.createTempDirectory("geosweep_logs").toFile()
        try {
            var tick = 1000L
            val logger = RotatingGeoJsonlLogger(dir, maxBytesPerFile = 40L, clockEpochMs = { tick++ })
            logger.appendFeatureLine("{\"type\":\"Feature\",\n\"properties\":{\"id\":1}}")
            logger.appendFeatureLine("{\"type\":\"Feature\",\"properties\":{\"id\":2}}")
            val files = dir.listFiles()?.map { it.name }.orEmpty()
            assertTrue(files.size >= 2)
            assertTrue(files.contains("drive_track_active.geojsonl"))
            assertFalse(File(dir, "drive_track_active.geojsonl").readText().trimEnd('\n').contains('\n'))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun rotatingGeoJsonlLoggerAvoidsSameMillisecondCollisionsAndPrunesByCountAndSize() {
        val dir = Files.createTempDirectory("geosweep_logs_prune").toFile()
        try {
            val logger = RotatingGeoJsonlLogger(
                logDir = dir,
                maxBytesPerFile = 30L,
                clockEpochMs = { 5_000L },
                maxRotatedFiles = 3,
                maxTotalBytes = 10_000L
            )
            repeat(6) { idx ->
                logger.appendFeatureLine("""{"type":"Feature","properties":{"id":$idx,"pad":"0123456789"}}""")
            }
            val rotated = dir.listFiles { file ->
                file.isFile && file.name.startsWith("drive_track_") && file.name != "drive_track_active.geojsonl"
            }.orEmpty()
            assertEquals(3, rotated.size)
            assertTrue(rotated.any { it.name.startsWith("drive_track_5000_") })

            // Total byte cap also prunes old rotated files.
            val sizeCappedLogger = RotatingGeoJsonlLogger(
                logDir = dir,
                maxBytesPerFile = 30L,
                clockEpochMs = { 6_000L },
                maxRotatedFiles = 10,
                maxTotalBytes = 120L
            )
            sizeCappedLogger.appendFeatureLine("""{"type":"Feature","properties":{"id":99,"pad":"0123456789"}}""")
            val totalBytes = dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
            assertTrue("Expected total bytes <= 120, was $totalBytes", totalBytes <= 120L)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun rotatingGeoJsonlLoggerSanitizesEmbeddedRecordSeparatorAndRejectsOversizedRecord() {
        val dir = Files.createTempDirectory("geosweep_logs_rs").toFile()
        try {
            val logger = RotatingGeoJsonlLogger(
                logDir = dir,
                maxBytesPerFile = 1024L,
                maxTotalBytes = 100L
            )
            val active = logger.appendFeatureLine("""{"type":"Feature","properties":{"note":"a${'\u001e'}b"}}""")
            val content = active.readText(Charsets.UTF_8)
            assertEquals(1, content.count { it == '\u001e' })
            assertTrue(content.startsWith("\u001e"))

            val oversized = """{"type":"Feature","properties":{"pad":"${"x".repeat(120)}"}}"""
            assertThrows(IllegalArgumentException::class.java) {
                logger.appendFeatureLine(oversized)
            }
            val totalBytes = dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
            assertTrue("Expected total bytes <= 100, was $totalBytes", totalBytes <= 100L)
        } finally {
            dir.deleteRecursively()
        }
    }
}

