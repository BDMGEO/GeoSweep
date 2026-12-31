package com.geoauto.app.map

import com.geoauto.app.config.MeasurementSystem
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class RangeRingGeometryBuilderTest {
    @Test
    fun metricRingLabelsUseConvertedDisplayDistances() {
        val rings = RangeRingGeometryBuilder.ringsFor(MeasurementSystem.METRIC)
        assertEquals(listOf("1.6 km", "4.0 km", "8.0 km"), rings.map { it.label })
        assertEquals(listOf(1.0, 2.5, 5.0), rings.map { it.miles })
    }

    @Test
    fun defaultRingMultiLineStringsHaveExpectedGeodesicRadii() {
        val centerLat = 47.0
        val centerLon = -122.0
        val features = JSONObject(
            RangeRingGeometryBuilder.buildRingsGeoJson(centerLat, centerLon)
        ).getJSONArray("features")

        assertEquals(3, features.length())
        RangeRingGeometryBuilder.DEFAULT_RINGS.forEachIndexed { index, ring ->
            val geometry = features.getJSONObject(index).getJSONObject("geometry")
            assertEquals("MultiLineString", geometry.getString("type"))
            val segments = geometry.getJSONArray("coordinates")
            assertEquals(1, segments.length())
            val line = segments.getJSONArray(0)
            assertEquals(73, line.length())
            val first = line.getJSONArray(0)
            val last = line.getJSONArray(line.length() - 1)
            assertEquals(first.getDouble(0), last.getDouble(0), 0.0)
            assertEquals(first.getDouble(1), last.getDouble(1), 0.0)

            for (vertex in 0 until line.length() - 1) {
                val coordinate = line.getJSONArray(vertex)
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
        val geometry = JSONObject(
            RangeRingGeometryBuilder.buildRingsGeoJson(centerLat, centerLon, rings)
        ).getJSONArray("features").getJSONObject(0).getJSONObject("geometry")
        assertEquals("MultiLineString", geometry.getString("type"))
        val segments = geometry.getJSONArray("coordinates")
        assertTrue(segments.length() >= 2)

        var crossedAntimeridian = false
        for (segmentIndex in 0 until segments.length()) {
            val segment = segments.getJSONArray(segmentIndex)
            assertTrue(segment.length() >= 2)
            for (index in 0 until segment.length()) {
                val point = segment.getJSONArray(index)
                val longitude = point.getDouble(0)
                val latitude = point.getDouble(1)
                assertTrue(longitude in -180.0..180.0)
                assertTrue(latitude in -90.0..90.0)
                crossedAntimeridian = crossedAntimeridian || longitude < 0.0
                if (abs(longitude) < 180.0) {
                    assertEquals(
                        rings.single().meters,
                        haversineMeters(centerLat, centerLon, latitude, longitude),
                        0.1
                    )
                }
                if (index > 0) {
                    val prevLon = segment.getJSONArray(index - 1).getDouble(0)
                    assertTrue(abs(longitude - prevLon) <= 180.0)
                }
            }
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
    fun antimeridianCenteredRingsSplitCleanlyWithoutWorldWrapJumps() {
        for (centerLon in listOf(179.99, -179.99)) {
            val features = JSONObject(
                RangeRingGeometryBuilder.buildRingsGeoJson(0.0, centerLon)
            ).getJSONArray("features")
            assertEquals(RangeRingGeometryBuilder.DEFAULT_RINGS.size, features.length())

            for (ringIndex in 0 until features.length()) {
                val geometry = features.getJSONObject(ringIndex).getJSONObject("geometry")
                assertEquals("MultiLineString", geometry.getString("type"))
                val segments = geometry.getJSONArray("coordinates")
                assertTrue(
                    "Expected ring $ringIndex at lon $centerLon to split at antimeridian",
                    segments.length() >= 2
                )

                for (segIdx in 0 until segments.length()) {
                    val segment = segments.getJSONArray(segIdx)
                    assertTrue(segment.length() >= 2)
                    for (i in 1 until segment.length()) {
                        val prevLon = segment.getJSONArray(i - 1).getDouble(0)
                        val curLon = segment.getJSONArray(i).getDouble(0)
                        assertTrue(
                            "Segment $segIdx jumped across antimeridian: $prevLon -> $curLon",
                            abs(curLon - prevLon) <= 180.0
                        )
                    }
                    if (segIdx > 0) {
                        val prevEnd = segments.getJSONArray(segIdx - 1)
                            .getJSONArray(segments.getJSONArray(segIdx - 1).length() - 1)
                        val curStart = segment.getJSONArray(0)
                        assertEquals(180.0, abs(prevEnd.getDouble(0)), 0.0001)
                        assertEquals(-prevEnd.getDouble(0), curStart.getDouble(0), 0.0001)
                        assertEquals(prevEnd.getDouble(1), curStart.getDouble(1), 0.0001)
                    }
                }
            }
        }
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
    fun defaultRingsExposeDistinctDashPatternsAndNorthernmostLabels() {
        val features = JSONObject(
            RangeRingGeometryBuilder.buildRingsGeoJson(40.0, -105.0)
        ).getJSONArray("features")
        assertEquals(3, features.length())

        val dash0 = features.getJSONObject(0).getJSONObject("properties").getJSONArray("dashPattern")
        val dash1 = features.getJSONObject(1).getJSONObject("properties").getJSONArray("dashPattern")
        val dash2 = features.getJSONObject(2).getJSONObject("properties").getJSONArray("dashPattern")
        assertEquals(0, dash0.length())
        assertEquals(listOf(8.0, 4.0), listOf(dash1.getDouble(0), dash1.getDouble(1)))
        assertEquals(listOf(2.0, 4.0), listOf(dash2.getDouble(0), dash2.getDouble(1)))

        val labels = JSONObject(
            RangeRingGeometryBuilder.buildRingLabelsGeoJson(40.0, -105.0)
        ).getJSONArray("features")
        assertEquals(3, labels.length())
        val expectedLabels = listOf("1 mi", "2.5 mi", "5 mi")
        for (i in 0 until labels.length()) {
            val feature = labels.getJSONObject(i)
            assertEquals(expectedLabels[i], feature.getJSONObject("properties").getString("label"))
            val coords = feature.getJSONObject("geometry").getJSONArray("coordinates")
            // 10 o'clock (300 deg bearing) sits north and west of center, going outward
            assertTrue(coords.getDouble(1) > 40.0)
            assertTrue(coords.getDouble(0) < -105.0)
        }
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

    @Test
    fun polarDestinationPointWrapsNegativeBearingsIntoValidLongitudeRange() {
        val (lat, lon) = RangeRingGeometryBuilder.destinationPoint(
            latDeg = -90.0,
            lonDeg = -180.0,
            distanceMeters = 1000.0,
            bearingDeg = -400.0
        )
        assertTrue("Expected lat in [-90, 90], got $lat", lat in -90.0..90.0)
        assertTrue("Expected lon in [-180, 180], got $lon", lon in -180.0..180.0)
        assertEquals(140.0, lon, 1e-6)
    }

    @Test
    fun headingArrowCrossingAntimeridianUsesContinuousLongitudes() {
        val json = RangeRingGeometryBuilder.buildHeadingArrowGeoJson(
            lat = 0.0,
            lon = 179.999,
            headingDegrees = 90f,
            zoom = 11.5
        )
        val geometry = JSONObject(json).getJSONArray("features").getJSONObject(0).getJSONObject("geometry")
        assertEquals("Polygon", geometry.getString("type"))
        val ring = geometry.getJSONArray("coordinates").getJSONArray(0)
        assertEquals(5, ring.length())
        for (i in 1 until ring.length()) {
            val prevLon = ring.getJSONArray(i - 1).getDouble(0)
            val curLon = ring.getJSONArray(i).getDouble(0)
            assertTrue(
                "Heading arrow jumped across antimeridian: $prevLon -> $curLon",
                abs(curLon - prevLon) <= 180.0
            )
        }
        assertEquals(ring.getJSONArray(0).getDouble(0), ring.getJSONArray(ring.length() - 1).getDouble(0), 0.0)
        assertEquals(ring.getJSONArray(0).getDouble(1), ring.getJSONArray(ring.length() - 1).getDouble(1), 0.0)
    }

    @Test
    fun dashedRingsEmitSolidInnerAndMultipleGeodesicDashesForOuterTwoRings() {
        val features = JSONObject(
            RangeRingGeometryBuilder.buildRingsGeoJson(39.07, -75.56, dashedSegments = true)
        ).getJSONArray("features")
        assertEquals(3, features.length())

        val innerSegs = features.getJSONObject(0).getJSONObject("geometry").getJSONArray("coordinates")
        val midSegs = features.getJSONObject(1).getJSONObject("geometry").getJSONArray("coordinates")
        val outerSegs = features.getJSONObject(2).getJSONObject("geometry").getJSONArray("coordinates")

        assertEquals(1, innerSegs.length())
        assertEquals(32, midSegs.length())
        assertEquals(60, outerSegs.length())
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
