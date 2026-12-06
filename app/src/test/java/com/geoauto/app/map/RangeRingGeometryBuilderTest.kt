package com.geoauto.app.map

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
            val polygon = features.getJSONObject(index)
                .getJSONObject("geometry")
                .getJSONArray("coordinates")
                .getJSONArray(0)
            assertEquals(73, polygon.length())
            val first = polygon.getJSONArray(0)
            val last = polygon.getJSONArray(polygon.length() - 1)
            assertEquals(first.getDouble(0), last.getDouble(0), 0.0)
            assertEquals(first.getDouble(1), last.getDouble(1), 0.0)

            for (vertex in 0 until polygon.length() - 1) {
                val coordinate = polygon.getJSONArray(vertex)
                val lon = coordinate.getDouble(0)
                val lat = coordinate.getDouble(1)
                assertTrue(lon in -180.0..180.0)
                assertTrue(lat in -90.0..90.0)
                assertEquals(ring.meters, haversineMeters(centerLat, centerLon, lat, lon), 0.1)
            }
        }
    }

    @Test
    fun ringGeometryAndLabelsRemainValidAcrossAntimeridianAndNearPole() {
        val centerLat = 82.0
        val centerLon = 179.8
        val rings = listOf(RangeRingSpec(100.0, "100 mi"))
        val polygon = JSONObject(
            RangeRingGeometryBuilder.buildRingsGeoJson(centerLat, centerLon, rings)
        ).getJSONArray("features").getJSONObject(0)
            .getJSONObject("geometry").getJSONArray("coordinates").getJSONArray(0)

        var crossedAntimeridian = false
        for (index in 0 until polygon.length() - 1) {
            val point = polygon.getJSONArray(index)
            val longitude = point.getDouble(0)
            assertTrue(longitude in -180.0..180.0)
            assertTrue(point.getDouble(1) in -90.0..90.0)
            crossedAntimeridian = crossedAntimeridian || longitude < 0.0
            assertEquals(
                rings.single().meters,
                haversineMeters(centerLat, centerLon, point.getDouble(1), longitude),
                0.1
            )
        }
        assertTrue(crossedAntimeridian)

        val label = JSONObject(
            RangeRingGeometryBuilder.buildRingLabelsGeoJson(centerLat, centerLon, rings)
        ).getJSONArray("features").getJSONObject(0)
        val labelCoordinate = label.getJSONObject("geometry").getJSONArray("coordinates")
        assertTrue(labelCoordinate.getDouble(1) > centerLat)
        assertEquals(rings.single().label, label.getJSONObject("properties").getString("label"))
        assertEquals(
            rings.single().meters,
            haversineMeters(
                centerLat,
                centerLon,
                labelCoordinate.getDouble(1),
                labelCoordinate.getDouble(0)
            ),
            0.1
        )
    }

    @Test
    fun zeroDistanceDestinationAndLocationGeoJsonKeepLonLatOrder() {
        assertEquals(47.5 to -122.3, RangeRingGeometryBuilder.destinationPoint(47.5, -122.3, 0.0, 0.0))

        val point = JSONObject(
            RangeRingGeometryBuilder.buildLocationPointGeoJson(47.5, -122.3, 725f)
        ).getJSONArray("features").getJSONObject(0)
        val coordinates = point.getJSONObject("geometry").getJSONArray("coordinates")
        assertEquals(-122.3, coordinates.getDouble(0), 0.0)
        assertEquals(47.5, coordinates.getDouble(1), 0.0)
        assertEquals(725.0, point.getJSONObject("properties").getDouble("heading"), 0.0)
    }

    @Test
    fun invalidCentersDistancesAndHeadingsAreRejected() {
        assertFalse(runCatching {
            RangeRingGeometryBuilder.buildRingsGeoJson(Double.NaN, 0.0)
        }.isSuccess)
        assertFalse(runCatching {
            RangeRingGeometryBuilder.destinationPoint(0.0, 0.0, -1.0, 0.0)
        }.isSuccess)
        assertFalse(runCatching {
            RangeRingGeometryBuilder.buildLocationPointGeoJson(0.0, 0.0, Float.NaN)
        }.isSuccess)
        assertFalse(runCatching { RangeRingSpec(-1.0, "invalid") }.isSuccess)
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
