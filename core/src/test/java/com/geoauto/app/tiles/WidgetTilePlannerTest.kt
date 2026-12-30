package com.geoauto.app.tiles

import org.junit.Assert.*
import org.junit.Test

class WidgetTilePlannerTest {
    @Test fun onlyTilesWithVisiblePixelsArePlanned() {
        // At (0, 0) the center is a tile corner. A 512px square ends exactly on tile edges.
        val tiles = WidgetTilePlanner.plan(512, 512, 0.0, 0.0, 5, "", "{z}/{x}/{y}")
        assertEquals(setOf("5/15/15", "5/16/15", "5/15/16", "5/16/16"),
            WidgetTilePlanner.sources(tiles).toSet())
        for (lon in listOf(-180.0, -75.56, 0.0, 179.99)) {
            for ((width, height) in listOf(240 to 180, 513 to 511, 720 to 540)) {
                val plan = WidgetTilePlanner.plan(width, height, lon, 39.07, 10, "", "{z}/{x}/{y}")
                assertTrue(plan.isNotEmpty())
                assertTrue(plan.all { it.leftPx < width && it.topPx < height &&
                    it.leftPx + 256 > 0 && it.topPx + 256 > 0 })
            }
        }
    }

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
