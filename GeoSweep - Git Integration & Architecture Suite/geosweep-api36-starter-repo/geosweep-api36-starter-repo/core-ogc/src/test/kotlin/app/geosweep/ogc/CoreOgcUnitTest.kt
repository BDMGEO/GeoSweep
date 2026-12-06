package app.geosweep.ogc

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.util.Locale

class CoreOgcUnitTest {

    @Test
    fun ogcTileUrlUsesWebMercatorQuadZYXOrder() {
        val url = OgcUrlBuilder.buildOgcTileUrl(
            baseCollectionUrl = "https://example.org/collections/nexrad",
            z = 8,
            x = 74,
            y = 97,
            datetimeIso = "2026-12-06T14:00:00Z",
        )
        assertTrue(url.encodedPath.endsWith("/tiles/WebMercatorQuad/8/97/74"))
        assertEquals("2026-12-06T14:00:00Z", url.queryParameter("datetime"))
    }

    @Test
    fun edrWktUsesLocaleUSUnderGermanLocale() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val url = OgcUrlBuilder.buildEdrPositionUrl(
                baseCollectionUrl = "https://example.org/collections/obs",
                lon = -75.527670,
                lat = 39.158168,
            )
            assertEquals("POINT(-75.527670 39.158168)", url.queryParameter("coords"))
            assertEquals("CRS84", url.queryParameter("crs"))
        } finally {
            Locale.setDefault(original)
        }
    }

    @Test(expected = SecurityException::class)
    fun privateHostBlockedWithoutExplicitConfirmation() {
        OgcUrlBuilder.requireSafeUrl("https://100.88.12.4/collections", allowPrivateNetwork = false)
    }

    @Test
    fun wms130AxisOrderSwapsEpsg4326Only() {
        val epsg4326 = OgcUrlBuilder.formatWms130Bbox("EPSG:4326", -76.0, 38.0, -75.0, 39.0)
        val crs84 = OgcUrlBuilder.formatWms130Bbox("CRS:84", -76.0, 38.0, -75.0, 39.0)
        assertEquals("38.000000,-76.000000,39.000000,-75.000000", epsg4326)
        assertEquals("-76.000000,38.000000,-75.000000,39.000000", crs84)
    }

    @Test
    fun antimeridianRingSplitsIntoMultipleSegments() {
        val ring = listOf(
            LonLat(179.9, 10.0),
            LonLat(-179.9, 10.0),
            LonLat(-179.8, 10.1),
        )
        val segments = AntimeridianRingSplitter.splitAtAntimeridian(ring)
        assertEquals(2, segments.size)
        assertEquals(180.0, segments[0].last().lon, 0.0001)
        assertEquals(-180.0, segments[1].first().lon, 0.0001)
    }

    @Test
    fun fairUseInterceptorHonorsRetryAfterAndTracksClockSkew() {
        val server = MockWebServer()
        server.start()
        try {
            // Simulate device clock 15 minutes ahead of server clock
            val serverUtcMs = 1_796_565_600_000L // Sun, 06 Dec 2026 14:00:00 GMT
            var fakeDeviceNowMs = serverUtcMs + (15L * 60L * 1000L)

            val interceptor = FairUseBackoffInterceptor(clockEpochMs = { fakeDeviceNowMs })
            val client = OkHttpClient.Builder().addInterceptor(interceptor).build()

            server.enqueue(
                MockResponse()
                    .setResponseCode(429)
                    .addHeader("Date", "Sun, 06 Dec 2026 14:00:00 GMT")
                    .addHeader("Retry-After", "30")
            )

            val first = client.newCall(Request.Builder().url(server.url("/tile")).build()).execute()
            assertEquals(429, first.code)
            first.close()

            // Frame 20 min behind server UTC should NOT be stale despite device clock being +15 min fast
            assertFalse(interceptor.isFrameStale(serverUtcMs - 20L * 60L * 1000L))
            // Second call within 30s cooldown short-circuits locally without hitting MockWebServer
            val second = client.newCall(Request.Builder().url(server.url("/tile")).build()).execute()
            assertEquals(429, second.code)
            assertEquals(1, server.requestCount)
            second.close()
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun rotatingGeoJsonlLoggerRotatesAtCap() {
        val tempDir = Files.createTempDirectory("geosweep_logs").toFile()
        try {
            var tick = 1000L
            val logger = RotatingGeoJsonlLogger(tempDir, maxBytesPerFile = 40L, clockEpochMs = { tick++ })
            logger.appendFeatureLine("{"type":"Feature","properties":{"id":1}}")
            logger.appendFeatureLine("{"type":"Feature","properties":{"id":2}}")
            val files = tempDir.listFiles()?.map { it.name }?.sorted().orEmpty()
            assertTrue(files.size >= 2)
            assertTrue(files.contains("drive_track_active.geojsonl"))
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
