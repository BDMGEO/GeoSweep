package com.geoauto.app.car

import com.geoauto.app.data.IdentifyState
import com.geoauto.app.data.LiveGeoState
import com.geoauto.app.data.LocationState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class CarTemplateRenderKeyTest {
    @Test
    fun templateRenderKeyDeduplicatesSubDisplayGpsAndHeadingJitter() {
        val base = LiveGeoState(
            location = LocationState.Fallback(latitude = 39.07071, longitude = -75.56021),
            fusedHeadingDegrees = 12f,
            identify = IdentifyState.Idle(summary = "SST: 18.2 C")
        )
        val jittered = base.copy(
            location = LocationState.Fallback(latitude = 39.07074, longitude = -75.56024),
            fusedHeadingDegrees = 147f
        )

        assertEquals(CarTemplateRenderKey.from(base), CarTemplateRenderKey.from(jittered))
        assertEquals("Lat 39.0707, Lon -75.5602", CarTemplateRenderKey.from(base).formattedCoords)
    }

    @Test
    fun templateRenderKeyChangesWhenVisibleSummaryOrRoundedCoordsChange() {
        val base = LiveGeoState(
            location = LocationState.Fallback(latitude = 39.0707, longitude = -75.5602),
            identify = IdentifyState.Idle(summary = "SST: 18.2 C")
        )
        val moved = base.copy(location = LocationState.Fallback(latitude = 39.0715, longitude = -75.5602))
        val updatedSummary = base.copy(identify = IdentifyState.Idle(summary = "SST: 19.0 C"))

        assertNotEquals(CarTemplateRenderKey.from(base), CarTemplateRenderKey.from(moved))
        assertNotEquals(CarTemplateRenderKey.from(base), CarTemplateRenderKey.from(updatedSummary))
    }
}
