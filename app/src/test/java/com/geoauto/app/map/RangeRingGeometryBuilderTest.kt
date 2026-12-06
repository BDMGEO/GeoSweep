package com.geoauto.app.map

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class RangeRingGeometryBuilderTest {
    @Test
    fun defaultRingPolygonsHaveExpectedGeodesicRadii() {
        val centerLat = 47.0
        val centerLon = -122.0
        val features = JSONObject(
            RangeRingGeometryBuilder.buildRingsGeoJson(centerLat, centerLon)
        ).getJSONArray("features")

        assertEquals(3, features.length())
        RangeRingGeometryBuilder.DEFAULT_RINGS.forEachIndexed { index, ring ->
            val coordinates = features.getJSONObject(index)
                .getJSONObject("geometry")
                .getJSONArray("coordinates")
                .getJSONArray(0)
                .getJSONArray(0)
            val lon = coordinates.getDouble(0)
            val lat = coordinates.getDouble(1)
            assertEquals(ring.meters, haversineMeters(centerLat, centerLon, lat, lon), 0.1)
        }
    }

    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val radians = Math.PI / 180.0
        val dLat = (lat2 - lat1) * radians
        val dLon = (lon2 - lon1) * radians
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(lat1 * radians) * cos(lat2 * radians) *
            sin(dLon / 2) * sin(dLon / 2)
        return 2 * 6371008.8 * asin(sqrt(a))
    }
}
