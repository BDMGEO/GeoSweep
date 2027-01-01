package com.geoauto.app.geo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoPointCoverageTest {
    @Test
    fun constructorAndDataClassMembersExposeCoordinates() {
        val point = GeoPoint(latitude = 39.0707, longitude = -75.5602)
        assertEquals(39.0707, point.latitude, 0.0)
        assertEquals(-75.5602, point.longitude, 0.0)

        val (lat, lon) = point
        assertEquals(39.0707, lat, 0.0)
        assertEquals(-75.5602, lon, 0.0)

        val copied = point.copy(longitude = 12.5)
        assertEquals(GeoPoint(39.0707, 12.5), copied)
        assertNotEquals(point, copied)
        assertEquals(point, GeoPoint(39.0707, -75.5602))
        assertEquals(point.hashCode(), GeoPoint(39.0707, -75.5602).hashCode())
        assertTrue(point.toString().contains("39.0707"))
    }

    @Test
    fun inBoundsAcceptsValidAndBoundaryCoordinates() {
        assertTrue(GeoPoint.inBounds(0.0, 0.0))
        assertTrue(GeoPoint.inBounds(-0.0, -0.0))
        assertTrue(GeoPoint.inBounds(-90.0, -180.0))
        assertTrue(GeoPoint.inBounds(-90.0, 180.0))
        assertTrue(GeoPoint.inBounds(90.0, -180.0))
        assertTrue(GeoPoint.inBounds(90.0, 180.0))
    }

    @Test
    fun inBoundsRejectsOutOfRangeLatitudeAndLongitude() {
        assertFalse(GeoPoint.inBounds(-90.0001, 0.0))
        assertFalse(GeoPoint.inBounds(90.0001, 0.0))
        assertFalse(GeoPoint.inBounds(0.0, -180.0001))
        assertFalse(GeoPoint.inBounds(0.0, 180.0001))
        assertFalse(GeoPoint.inBounds(-91.0, -181.0))
        assertFalse(GeoPoint.inBounds(91.0, 181.0))
    }

    @Test
    fun inBoundsRejectsNonFiniteCoordinates() {
        assertFalse(GeoPoint.inBounds(Double.NaN, 0.0))
        assertFalse(GeoPoint.inBounds(0.0, Double.NaN))
        assertFalse(GeoPoint.inBounds(Double.NEGATIVE_INFINITY, 0.0))
        assertFalse(GeoPoint.inBounds(Double.POSITIVE_INFINITY, 0.0))
        assertFalse(GeoPoint.inBounds(0.0, Double.NEGATIVE_INFINITY))
        assertFalse(GeoPoint.inBounds(0.0, Double.POSITIVE_INFINITY))
    }
}
