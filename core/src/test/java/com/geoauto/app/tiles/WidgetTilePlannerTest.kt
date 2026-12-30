package com.geoauto.app.tiles

import org.junit.Assert.*
import org.junit.Test

class WidgetTilePlannerTest {
    @Test fun parentTilesAreFetchedOnceWithDistinctChildCrops() {
        val tiles = WidgetTilePlanner.plan(720, 540, 0.0, 0.0, 11, "", "{z}/{x}/{y}", 10)
        val urls = WidgetTilePlanner.sources(tiles)
        assertEquals(tiles.map { it.overlayUrl }.distinct(), urls)
        assertTrue(urls.size < tiles.size)
        val crops = tiles.filter { it.overlayUrl == "10/512/512" }.map { it.overlayCrop }
        assertEquals(4, crops.toSet().size)
        assertTrue(WidgetTilePlanner.Crop(0f, 0f, .5f, .5f) in crops)
        assertTrue(WidgetTilePlanner.Crop(.5f, .5f, 1f, 1f) in crops)
    }

    @Test fun wrapAndLatitudeClampKeepSourcesInBounds() {
        val tiles = WidgetTilePlanner.plan(720, 540, 180.0, 90.0, 2, "", "{x}/{y}")
        val urls = WidgetTilePlanner.sources(tiles)
        val westernTiles = WidgetTilePlanner.plan(720, 540, -180.0, 90.0, 2, "", "{x}/{y}")
        assertEquals(urls, WidgetTilePlanner.sources(westernTiles))
        assertTrue("0/0" in urls && "3/0" in urls)
        assertTrue(urls.all { url -> url.split("/").all { it.toInt() in 0..3 } })
        assertTrue(WidgetTilePlanner.sources(tiles.map { it.copy(overlayUrl = null) }).isEmpty())
    }
}
