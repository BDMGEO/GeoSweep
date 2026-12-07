package com.geoauto.app.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadarColorPaletteTest {

    private class InMemoryRadarPaletteStorage : RadarPaletteStorage {
        private val map = mutableMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) {
            map[key] = value
        }
    }

    @Test
    fun repositoryDefaultsToStandardAndPersistsCudSelection() {
        val repo = RadarColorPaletteRepository(InMemoryRadarPaletteStorage())
        assertEquals(RadarColorMode.STANDARD_NEXRAD, repo.loadMode())

        repo.saveMode(RadarColorMode.CUD_COLORBLIND_SAFE)
        assertEquals(RadarColorMode.CUD_COLORBLIND_SAFE, repo.loadMode())

        repo.saveMode(RadarColorMode.STANDARD_NEXRAD)
        assertEquals(RadarColorMode.STANDARD_NEXRAD, repo.loadMode())
    }

    @Test
    fun unknownStoredModeFallsBackToStandardNexrad() {
        assertEquals(RadarColorMode.STANDARD_NEXRAD, RadarColorMode.fromStoredValue(null))
        assertEquals(RadarColorMode.STANDARD_NEXRAD, RadarColorMode.fromStoredValue("UNKNOWN_MODE"))
    }

    @Test
    fun cudPaletteProvidesDistinctOkabeItoStopsAndPaintTransforms() {
        val standardStops = RadarColorPalette.stopsFor(RadarColorMode.STANDARD_NEXRAD)
        val cudStops = RadarColorPalette.stopsFor(RadarColorMode.CUD_COLORBLIND_SAFE)
        assertEquals(standardStops.size, cudStops.size)
        assertNotEquals(standardStops.map { it.hexColor }, cudStops.map { it.hexColor })
        assertTrue(cudStops.any { it.hexColor == "#0072B2" })
        assertTrue(cudStops.any { it.hexColor == "#E69F00" })

        val stdPaint = RadarColorPalette.paintConfigFor(RadarColorMode.STANDARD_NEXRAD)
        val cudPaint = RadarColorPalette.paintConfigFor(RadarColorMode.CUD_COLORBLIND_SAFE)
        assertEquals(0f, stdPaint.hueRotateDegrees, 0f)
        assertTrue(cudPaint.hueRotateDegrees > 0f)
        assertTrue(cudPaint.contrast > stdPaint.contrast)
    }
}
