package com.geoauto.app.ui.offline

import com.geoauto.app.offline.OfflineBounds
import com.geoauto.app.offline.OfflineRegionSummary
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OfflineBoundsOverlayTest {

    @Test
    fun buildsEmptyFeatureCollectionWhenBoundsNull() {
        val json = JSONObject(buildOfflineBoundsGeoJson(null))
        assertEquals("FeatureCollection", json.getString("type"))
        assertEquals(0, json.getJSONArray("features").length())
    }

    @Test
    fun buildsClosedPolygonFeatureForSelectedBounds() {
        val bounds = OfflineBounds(south = 38.5, west = -76.2, north = 39.4, east = -75.1)
        val json = JSONObject(buildOfflineBoundsGeoJson(bounds))
        assertEquals("FeatureCollection", json.getString("type"))

        val features = json.getJSONArray("features")
        assertEquals(1, features.length())

        val geometry = features.getJSONObject(0).getJSONObject("geometry")
        assertEquals("Polygon", geometry.getString("type"))

        val ring = geometry.getJSONArray("coordinates").getJSONArray(0)
        assertEquals(5, ring.length())
        // First and last vertices match (closed ring) in [lon, lat] order
        assertEquals(-76.2, ring.getJSONArray(0).getDouble(0), 1e-6)
        assertEquals(39.4, ring.getJSONArray(0).getDouble(1), 1e-6)
        assertEquals(-75.1, ring.getJSONArray(1).getDouble(0), 1e-6)
        assertEquals(39.4, ring.getJSONArray(1).getDouble(1), 1e-6)
        assertEquals(-75.1, ring.getJSONArray(2).getDouble(0), 1e-6)
        assertEquals(38.5, ring.getJSONArray(2).getDouble(1), 1e-6)
        assertEquals(-76.2, ring.getJSONArray(3).getDouble(0), 1e-6)
        assertEquals(38.5, ring.getJSONArray(3).getDouble(1), 1e-6)
        assertEquals(-76.2, ring.getJSONArray(4).getDouble(0), 1e-6)
        assertEquals(39.4, ring.getJSONArray(4).getDouble(1), 1e-6)
    }

    @Test
    fun regionSummaryCarriesOptionalBounds() {
        val empty = OfflineRegionSummary(id = 1L, name = "Empty")
        assertNull(empty.bounds)

        val bounds = OfflineBounds(south = 38.5, west = -76.2, north = 39.4, east = -75.1)
        val withBounds = OfflineRegionSummary(id = 2L, name = "Delaware Coast", bounds = bounds)
        assertEquals(bounds, withBounds.bounds)
    }
}
