package com.geoauto.app.offline

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PmTilesTest {
    private val file = File("src/main/assets/boundaries.pmtiles").takeIf { it.exists() }
        ?: File("app/src/main/assets/boundaries.pmtiles")

    @Test fun bundledStyleIsSelfContainedInBothThemes() {
        val archive = PmTiles.inspect(file)
        assertEquals(PmTiles.bundled, archive)
        for (dark in listOf(false, true)) {
            val style = JSONObject(archive.style("asset://boundaries.pmtiles", dark))
            assertEquals(8, style.getInt("version"))
            assertEquals("pmtiles://asset://boundaries.pmtiles",
                style.getJSONObject("sources").getJSONObject("archive").getString("url"))
            assertFalse(style.has("sprite") || style.has("glyphs"))
            assertEquals("boundaries", style.getJSONArray("layers").getJSONObject(1).getString("source-layer"))
        }
    }

    @Test fun rejectsBrokenAndOversizedSectionsBeforeReadingMetadata() {
        val header = file.inputStream().use { it.readNBytes(127) }
        for (offset in listOf(8, 16, 24, 32, 56, 64)) {
            val corrupt = header.copyOf()
            ByteBuffer.wrap(corrupt).order(ByteOrder.LITTLE_ENDIAN).putLong(offset, Long.MAX_VALUE)
            assertThrows(IllegalArgumentException::class.java) {
                PmTiles.inspect(file.length()) { start, size ->
                    assertEquals(0L, start)
                    assertEquals(127, size)
                    corrupt
                }
            }
        }
        assertThrows(IllegalArgumentException::class.java) { PmTiles.inspect(126L) { _, _ -> error("read") } }
        assertThrows(IllegalArgumentException::class.java) { PmTiles.inspect(127L) { _, _ -> ByteArray(127) } }
    }

    @Test fun remoteInspectorRequiresExactRangesAndAllowsLargeArchiveTotals() {
        val bytes = file.readBytes()
        val url = "https://example.test/map.pmtiles".toHttpUrl()
        var calls = 0
        fun client(code: Int, wrongStart: Boolean = false) = OkHttpClient.Builder().addInterceptor { chain ->
            calls++
            val request = chain.request()
            val (first, last) = request.header("Range")!!.removePrefix("bytes=").split("-").map { it.toInt() }
            assertEquals("identity", request.header("Accept-Encoding"))
            val start = if (wrongStart) first + 1 else first
            Response.Builder().request(request).code(code).message("range").protocol(Protocol.HTTP_1_1)
                .header("Content-Range", "bytes $start-$last/9000000000")
                .body(bytes.copyOfRange(first, last + 1).toResponseBody()).build()
        }.build()
        assertEquals(PmTiles.bundled, PmTiles.inspect(client(206), url))
        assertEquals(2, calls)
        assertThrows(IllegalArgumentException::class.java) { PmTiles.inspect(client(200), url) }
        assertThrows(IllegalArgumentException::class.java) { PmTiles.inspect(client(206, true), url) }
    }

    @Test fun rasterAndVectorStylesUseDeclaredLayers() {
        val raster = JSONObject(PmTiles(true, emptyList(), "").style("file:///tiles.pmtiles", false))
        assertEquals("raster", raster.getJSONArray("layers").getJSONObject(1).getString("type"))
        val vector = JSONObject(PmTiles(false, listOf("water", "road"), "").style("file:///v.pmtiles", true))
        assertEquals(7, vector.getJSONArray("layers").length())
    }

    @Test fun fallbackStyleRequiresHttpsAndSameOriginResources() {
        val url = BasemapStore.checkedUrl("https://example.test/styles/day.json")
        val style = """{"version":8,"sources":{"m":{"type":"raster","tiles":["../{z}/{x}/{y}.png"]}},"layers":[]}"""
        val output = JSONObject(BasemapStore.validateStyle(url, style))
        assertEquals("https://example.test/{z}/{x}/{y}.png",
            output.getJSONObject("sources").getJSONObject("m").getJSONArray("tiles").getString(0))
        for (unsafe in listOf("http://example.test/", "https://u:p@example.test/", "https://example.test/?key=1")) {
            assertThrows(IllegalArgumentException::class.java) { BasemapStore.checkedUrl(unsafe) }
        }
        for (replacement in listOf("https://example.test:8443/", "https://evil.test/", "file:///")) {
            assertThrows(IllegalArgumentException::class.java) {
                BasemapStore.validateStyle(url, style.replace("../", replacement))
            }
        }
    }

    @Test fun onlyCompleteMatchingLoopbackPacksAreEligible() {
        val pack = OfflineRegionSummary(1, "Saved", "http://127.0.0.1:8142/styles/abc.json",
            OfflineBounds(35.0, -110.0, 45.0, -100.0), phase = OfflineRegionPhase.Complete,
            minZoom = 4.0, maxZoom = 9.0)
        val rows = listOf(pack.copy(phase = OfflineRegionPhase.Idle), pack.copy(styleUrl = "https://example.test/"), pack)
        assertEquals(pack, BasemapRecovery.matchingRegion(rows, 40.0, -105.0, 8.0))
        assertNull(BasemapRecovery.matchingRegion(rows, 40.0, -105.0, 10.0))
        assertNull(BasemapRecovery.matchingRegion(rows, 40.0, -92.0, 8.0))
    }
}
