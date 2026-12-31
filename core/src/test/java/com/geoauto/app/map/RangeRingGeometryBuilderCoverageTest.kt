package com.geoauto.app.map

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class RangeRingGeometryBuilderCoverageTest {

    @Test
    fun defaultParameterOverloadsUseDefaultRingsAndDefaultZoom() {
        val placements = RangeRingGeometryBuilder.buildRingLabelPlacements(40.0, -105.0)
        assertEquals(RangeRingGeometryBuilder.DEFAULT_RINGS.map { it.label }, placements.map { it.label })

        val arrow = JSONObject(
            RangeRingGeometryBuilder.buildHeadingArrowGeoJson(40.0, -105.0, 90f)
        ).getJSONArray("features").getJSONObject(0).getJSONObject("geometry")
        assertEquals("Polygon", arrow.getString("type"))
        assertEquals(5, arrow.getJSONArray("coordinates").getJSONArray(0).length())
    }

    @Test
    fun dashedRingSegmentsClampSubUnitPatternsAndFallbackMissingPatternEntries() {
        val subUnitFeatures = JSONObject(
            RangeRingGeometryBuilder.buildRingsGeoJson(
                centerLat = 40.0,
                centerLon = -105.0,
                rings = listOf(RangeRingSpec(1.0, "sub-1", listOf(0.5f, 0.25f))),
                dashedSegments = true
            )
        ).getJSONArray("features")
        assertEquals(
            32,
            subUnitFeatures.getJSONObject(0).getJSONObject("geometry").getJSONArray("coordinates").length()
        )

        val dashedMethod = RangeRingGeometryBuilder::class.java.getDeclaredMethod(
            "buildDashedRingSegments",
            Double::class.javaPrimitiveType,
            Double::class.javaPrimitiveType,
            RangeRingSpec::class.java
        ).apply { isAccessible = true }

        @Suppress("UNCHECKED_CAST")
        val emptyPatternSegments = dashedMethod.invoke(
            RangeRingGeometryBuilder,
            40.0,
            -105.0,
            RangeRingSpec(1.0, "empty-pattern", emptyList())
        ) as List<List<*>>
        assertEquals(32, emptyPatternSegments.size)

        @Suppress("UNCHECKED_CAST")
        val singlePatternSegments = dashedMethod.invoke(
            RangeRingGeometryBuilder,
            40.0,
            -105.0,
            RangeRingSpec(1.0, "single-pattern", listOf(0.5f))
        ) as List<List<*>>
        assertEquals(60, singlePatternSegments.size)
    }

    @Test
    fun headingArrowAntimeridianUnwrapCoversAllEdgeJumpBranchesAndWrapDirections() {
        val equatorialCases = listOf(
            // lon0 crosses +180 -> negative; lon1..3 stay positive (triggers edge 0->1 and unwrap += 360)
            Triple(0.0, 179.995, 90f to 11.5),
            // lon0 crosses -180 -> positive; lon1..3 stay negative (triggers edge 0->1 and unwrap -= 360)
            Triple(0.0, -179.995, 270f to 11.5),
            // lon0, lon1 < 0 while lon2, lon3 > 0 (triggers edge 1->2)
            Triple(0.0, 179.99697, 45f to 11.5),
            // lon0, lon1, lon2 < 0 while lon3 > 0 (triggers edge 2->3)
            Triple(0.0, 179.9985, 45f to 11.5)
        )

        for ((lat, lon, headingAndZoom) in equatorialCases) {
            val (heading, zoom) = headingAndZoom
            val json = RangeRingGeometryBuilder.buildHeadingArrowGeoJson(
                lat = lat,
                lon = lon,
                headingDegrees = heading,
                zoom = zoom
            )
            val ring = JSONObject(json)
                .getJSONArray("features")
                .getJSONObject(0)
                .getJSONObject("geometry")
                .getJSONArray("coordinates")
                .getJSONArray(0)
            assertEquals(5, ring.length())
            for (i in 1 until ring.length()) {
                val prevLon = ring.getJSONArray(i - 1).getDouble(0)
                val curLon = ring.getJSONArray(i).getDouble(0)
                assertTrue(
                    "Expected continuous arrow longitude for ($lat, $lon, $heading, $zoom): $prevLon -> $curLon",
                    abs(curLon - prevLon) <= 180.0
                )
            }
        }

        // Chevron encloses North Pole so edges 0->1, 1->2, 2->3 stay <= 180 and only 3->0 exceeds 180
        val polarRing = JSONObject(
            RangeRingGeometryBuilder.buildHeadingArrowGeoJson(
                lat = 89.86,
                lon = -90.0,
                headingDegrees = 0f,
                zoom = 2.0
            )
        ).getJSONArray("features").getJSONObject(0).getJSONObject("geometry").getJSONArray("coordinates").getJSONArray(0)
        assertEquals(5, polarRing.length())
        assertEquals(polarRing.getJSONArray(0).getDouble(0), polarRing.getJSONArray(4).getDouble(0), 0.0)
        assertEquals(polarRing.getJSONArray(0).getDouble(1), polarRing.getJSONArray(4).getDouble(1), 0.0)
    }

    @Test
    fun destinationPointAndValidateCenterRejectNonFiniteAndOutOfBoundsInputs() {
        val invalidDistances = listOf(
            Double.NaN,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY,
            -1.0
        )
        for (distance in invalidDistances) {
            assertFalse(runCatching {
                RangeRingGeometryBuilder.destinationPoint(0.0, 0.0, distance, 0.0)
            }.isSuccess)
        }

        val invalidLatitudes = listOf(
            Double.NaN,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY,
            -90.0001,
            90.0001
        )
        for (lat in invalidLatitudes) {
            assertFalse(runCatching {
                RangeRingGeometryBuilder.destinationPoint(lat, 0.0, 100.0, 0.0)
            }.isSuccess)
        }

        val invalidLongitudes = listOf(
            Double.NaN,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY,
            -180.0001,
            180.0001
        )
        for (lon in invalidLongitudes) {
            assertFalse(runCatching {
                RangeRingGeometryBuilder.destinationPoint(0.0, lon, 100.0, 0.0)
            }.isSuccess)
        }
    }

    @Test
    fun privateGeoJsonHelperMethodsBuildExpectedFeatureAndCollection() {
        val featureMethod = RangeRingGeometryBuilder::class.java.getDeclaredMethod(
            "feature",
            JSONObject::class.java,
            JSONObject::class.java
        ).apply { isAccessible = true }
        val collectionMethod = RangeRingGeometryBuilder::class.java.getDeclaredMethod(
            "featureCollection",
            JSONArray::class.java
        ).apply { isAccessible = true }

        val properties = JSONObject().put("ringId", "ring-0")
        val geometry = JSONObject()
            .put("type", "Point")
            .put("coordinates", JSONArray().put(-105.0).put(40.0))

        val feature = featureMethod.invoke(RangeRingGeometryBuilder, properties, geometry) as JSONObject
        assertEquals("Feature", feature.getString("type"))
        assertEquals("ring-0", feature.getJSONObject("properties").getString("ringId"))
        assertEquals("Point", feature.getJSONObject("geometry").getString("type"))

        val collectionJson = collectionMethod.invoke(
            RangeRingGeometryBuilder,
            JSONArray().put(feature)
        ) as String
        val collection = JSONObject(collectionJson)
        assertEquals("FeatureCollection", collection.getString("type"))
        assertEquals(1, collection.getJSONArray("features").length())
    }
}
