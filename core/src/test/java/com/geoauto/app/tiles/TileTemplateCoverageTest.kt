package com.geoauto.app.tiles

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TileTemplateCoverageTest {
    @Test
    fun normalizeTrimsAndRewritesOgcPlaceholders() {
        val raw = "  https://example.com/tiles/{tileMatrixSetId}/{tileMatrix}/{tileRow}/{tileCol}.png  "
        assertEquals(
            "https://example.com/tiles/WebMercatorQuad/{z}/{y}/{x}.png",
            TileTemplate.normalize(raw)
        )
    }

    @Test
    fun supportsRasterChecksAllThreeCoordinates() {
        assertTrue(TileTemplate.supportsRaster("https://example.com/{z}/{x}/{y}.png"))
        assertTrue(
            TileTemplate.supportsRaster(
                " https://example.com/{tileMatrixSetId}/{tileMatrix}/{tileRow}/{tileCol}.png "
            )
        )
        assertFalse(TileTemplate.supportsRaster("https://example.com/{x}/{y}.png"))
        assertFalse(TileTemplate.supportsRaster("https://example.com/{z}/{y}.png"))
        assertFalse(TileTemplate.supportsRaster("https://example.com/{z}/{x}.png"))
    }

    @Test
    fun expandSubstitutesZoomXAndY() {
        assertEquals(
            "https://example.com/tiles/5/12/9.png",
            TileTemplate.expand("https://example.com/tiles/{z}/{y}/{x}.png", zoom = 5, x = 9, y = 12)
        )
    }

    @Test
    fun validOgcRejectsMissingOrDuplicateCoordinatePlaceholders() {
        assertFalse(TileTemplate.validOgc("https://example.com/{z}/{x}/{y}.png", allowEmulator = true))
        assertFalse(TileTemplate.validOgc("https://example.com/{z}/{y}/{x}/{z}.png", allowEmulator = true))
        assertFalse(TileTemplate.validOgc("https://example.com/{z}/{y}/{x}/{y}.png", allowEmulator = true))
        assertFalse(TileTemplate.validOgc("https://example.com/{z}/{y}/{x}/{x}.png", allowEmulator = true))
    }

    @Test
    fun validOgcRejectsInvalidUrlsAndCredentials() {
        assertFalse(TileTemplate.validOgc("not-a-valid-url/{z}/{y}/{x}", allowEmulator = true))
        assertFalse(TileTemplate.validOgc("ftp://example.com/{z}/{y}/{x}.png", allowEmulator = true))
        assertFalse(TileTemplate.validOgc("https://user@example.com/{z}/{y}/{x}.png", allowEmulator = true))
        assertFalse(TileTemplate.validOgc("https://:secret@example.com/{z}/{y}/{x}.png", allowEmulator = true))
    }

    @Test
    fun validOgcEnforcesHttpsLoopbackAndEmulatorFlag() {
        assertTrue(TileTemplate.validOgc("https://example.com/{z}/{y}/{x}.png", allowEmulator = false))
        assertTrue(TileTemplate.validOgc("http://127.0.0.1:8080/{z}/{y}/{x}.png", allowEmulator = false))
        assertTrue(TileTemplate.validOgc("http://10.0.2.2:8080/{z}/{y}/{x}.png", allowEmulator = true))
        assertFalse(TileTemplate.validOgc("http://10.0.2.2:8080/{z}/{y}/{x}.png", allowEmulator = false))
        assertFalse(TileTemplate.validOgc("http://example.com/{z}/{y}/{x}.png", allowEmulator = true))
        assertFalse(TileTemplate.validOgc("http://example.com/{z}/{y}/{x}.png", allowEmulator = false))
    }
}
