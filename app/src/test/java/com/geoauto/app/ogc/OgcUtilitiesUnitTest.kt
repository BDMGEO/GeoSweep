package com.geoauto.app.ogc

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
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
    fun ringWithoutCrossingIsSingleSegment() {
        val ring = listOf(LonLat(10.0, 0.0), LonLat(11.0, 1.0))
        assertEquals(1, AntimeridianRingSplitter.splitAtAntimeridian(ring).size)
    }

    @Test
    fun fairUseInterceptorHonorsRetryAfterAndTracksClockSkew() {
        val serverUtcMs = 1_796_565_600_000L // Sun, 06 Dec 2026 14:00:00 GMT
        val deviceNowMs = serverUtcMs + 15L * 60L * 1000L
        val interceptor = FairUseBackoffInterceptor(clockEpochMs = { deviceNowMs })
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
        val request = Request.Builder().url("https://example.org/tile").build()

        client.newCall(request).execute().close()
        assertFalse(interceptor.isFrameStale(serverUtcMs - 20L * 60L * 1000L))
        assertTrue(interceptor.isFrameStale(serverUtcMs - 30L * 60L * 1000L))

        val second = client.newCall(request).execute()
        assertEquals(429, second.code)
        second.close()
        assertEquals(1, networkCalls)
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
}

