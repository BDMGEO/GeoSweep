package com.geoauto.app.geo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebMercatorTest {
    @Test
    fun tileCoordMatchesExpectedOriginAndMidLatitude() {
        val origin = WebMercator.latLonToTile(0.0, 0.0, zoom = 2)
        assertEquals(WebMercator.TileCoord(z = 2, x = 2, y = 2), origin)

        val nyc = WebMercator.latLonToTile(40.7128, -74.0060, zoom = 10)
        assertEquals(10, nyc.z)
        assertEquals(301, nyc.x)
        assertEquals(385, nyc.y)
    }

    @Test
    fun projectedTileBoundariesChooseTheEasternAndSouthernTiles() {
        val side = 1L shl 17
        assertEquals(side / 2L, WebMercator.tileX(0.0, side))
        assertEquals(side / 2L, WebMercator.tileY(0.0, side))
        assertEquals(side / 2L - 1, WebMercator.tileX(-1e-8, side))
        assertEquals(side / 2L - 1, WebMercator.tileY(1e-8, side))
        assertEquals(side / 2L, WebMercator.tileY(-1e-8, side))
    }

    @Test
    fun tileXAndTileYClampSafelyAtPolesAndAntimeridian() {
        val tilesPerSide = 1L shl 5
        assertEquals(0L, WebMercator.tileX(-180.0, tilesPerSide))
        assertEquals(tilesPerSide - 1L, WebMercator.tileX(180.0, tilesPerSide))
        assertEquals(0L, WebMercator.tileY(90.0, tilesPerSide))
        assertEquals(tilesPerSide - 1L, WebMercator.tileY(-90.0, tilesPerSide))
    }

    @Test
    fun bboxForLatLonEpsg3857FallsBackForInvalidInputs() {
        assertEquals(
            WebMercator.DEFAULT_PROBE_BBOX_EPSG3857,
            WebMercator.bboxForLatLonEpsg3857(Double.NaN, 0.0)
        )
        assertEquals(
            WebMercator.DEFAULT_PROBE_BBOX_EPSG3857,
            WebMercator.bboxForLatLonEpsg3857(40.0, -75.0, halfSpanMeters = 0.0)
        )

        val bbox = WebMercator.bboxForLatLonEpsg3857(0.0, 0.0, halfSpanMeters = 50_000.0)
        assertEquals("-50000,-50000,50000,50000", bbox)
    }

    @Test
    fun haversineMetersComputesExpectedDistance() {
        val samePoint = WebMercator.haversineMeters(39.0707, -75.5602, 39.0707, -75.5602)
        assertEquals(0.0, samePoint, 1e-6)

        // One degree of latitude is ~111.19 km on a 6,371 km sphere.
        val oneDegLat = WebMercator.haversineMeters(0.0, 0.0, 1.0, 0.0)
        assertEquals(111_194.9, oneDegLat, 50.0)
    }

    @Test
    fun ringsFitZoomMatchesExpectedBoundsAndFallbacks() {
        val zoom = WebMercator.ringsFitZoom(
            minDimensionDp = 320.0,
            latitude = 39.0707,
            outerRadiusMeters = 8_046.72,
            margin = 1.24,
            minZoom = 3.0,
            maxZoom = 16.0,
            defaultZoom = 9.8
        )
        assertTrue("Expected zoom in [3.0, 16.0], got $zoom", zoom in 3.0..16.0)

        val fallback = WebMercator.ringsFitZoom(
            minDimensionDp = 320.0,
            latitude = 39.0707,
            outerRadiusMeters = 0.0,
            margin = 1.24,
            minZoom = 3.0,
            maxZoom = 16.0,
            defaultZoom = 9.8
        )
        assertEquals(9.8, fallback, 0.0)
    }

    @Test
    fun continuousWorldProjectionRoundTrips() {
        val scale = (1 shl 10).toDouble()
        val x = WebMercator.lonToWorld(-75.5602, scale)
        val y = WebMercator.latToWorld(39.0707, scale)
        assertEquals(-75.5602, WebMercator.worldToLon(x, scale), 1e-6)
        assertEquals(39.0707, WebMercator.worldToLat(y, scale), 1e-6)
    }
}
