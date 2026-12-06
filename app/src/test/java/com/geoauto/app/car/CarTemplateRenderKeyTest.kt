package com.geoauto.app.car

import com.geoauto.app.data.LiveGeoState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class CarTemplateRenderKeyTest {
    @Test
    fun templateRenderKeyDeduplicatesSubDisplayGpsAndHeadingJitter() {
        val base = LiveGeoState(
            latitude = 39.07071,
            longitude = -75.56021,
            fusedHeadingDegrees = 12f,
            lastIdentifySummary = "SST: 18.2 C"
        )
        val jittered = base.copy(
            latitude = 39.07074,
            longitude = -75.56024,
            fusedHeadingDegrees = 147f
        )

        assertEquals(CarTemplateRenderKey.from(base), CarTemplateRenderKey.from(jittered))
        assertEquals("Lat 39.0707, Lon -75.5602", CarTemplateRenderKey.from(base).formattedCoords)
    }

    @Test
    fun templateRenderKeyChangesWhenVisibleSummaryOrRoundedCoordsChange() {
        val base = LiveGeoState(
            latitude = 39.0707,
            longitude = -75.5602,
            lastIdentifySummary = "SST: 18.2 C"
        )
        val moved = base.copy(latitude = 39.0715)
        val updatedSummary = base.copy(lastIdentifySummary = "SST: 19.0 C")

        assertNotEquals(CarTemplateRenderKey.from(base), CarTemplateRenderKey.from(moved))
        assertNotEquals(CarTemplateRenderKey.from(base), CarTemplateRenderKey.from(updatedSummary))
    }
}
