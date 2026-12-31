package com.geoauto.app.tiles

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetTilePlannerCoverageTest {
    @Test
    fun tileRequestDefaultsOverlayCropToNull() {
        val request = WidgetTilePlanner.TileRequest(
            leftPx = 12f,
            topPx = 24f,
            basemapUrl = "https://example.com/base/2/1/1.png",
            overlayUrl = "https://example.com/overlay/2/1/1.png"
        )

        assertEquals(12f, request.leftPx, 0f)
        assertEquals(24f, request.topPx, 0f)
        assertEquals("https://example.com/base/2/1/1.png", request.basemapUrl)
        assertEquals("https://example.com/overlay/2/1/1.png", request.overlayUrl)
        assertNull(request.overlayCrop)
    }

    @Test
    fun planOmitsOverlayWhenTemplateIsBlankOrZoomIsBelowOverlayMinZoom() {
        val blankOverlayTiles = WidgetTilePlanner.plan(
            width = 512,
            height = 512,
            longitude = 0.0,
            latitude = 0.0,
            zoom = 5,
            basemapTemplate = "base/{z}/{x}/{y}",
            overlayTemplate = "   "
        )
        assertTrue(blankOverlayTiles.isNotEmpty())
        assertTrue(blankOverlayTiles.all { it.overlayUrl == null && it.overlayCrop == null })
        assertTrue(WidgetTilePlanner.sources(blankOverlayTiles).isEmpty())

        val belowMinZoomTiles = WidgetTilePlanner.plan(
            width = 512,
            height = 512,
            longitude = 0.0,
            latitude = 0.0,
            zoom = 3,
            basemapTemplate = "base/{z}/{x}/{y}",
            overlayTemplate = "overlay/{z}/{x}/{y}",
            overlayMinZoom = 5
        )
        assertTrue(belowMinZoomTiles.isNotEmpty())
        assertTrue(belowMinZoomTiles.all { it.basemapUrl.startsWith("base/3/") })
        assertTrue(belowMinZoomTiles.all { it.overlayUrl == null && it.overlayCrop == null })
    }

    @Test
    fun planSkipsTilesBeyondSouthPoleMaxIndex() {
        val tiles = WidgetTilePlanner.plan(
            width = 720,
            height = 540,
            longitude = 0.0,
            latitude = -90.0,
            zoom = 2,
            basemapTemplate = "{z}/{x}/{y}",
            overlayTemplate = "{x}/{y}"
        )

        assertTrue(tiles.isNotEmpty())
        assertTrue(tiles.all { tile ->
            val y = tile.basemapUrl.substringAfterLast('/').toInt()
            y in 0..3
        })
        assertTrue(WidgetTilePlanner.sources(tiles).all { source ->
            val y = source.substringAfterLast('/').toInt()
            y in 0..3
        })
    }

    @Test
    fun planReturnsEmptyListWhenLongitudeOrLatitudeIsNaN() {
        val nanLonTiles = WidgetTilePlanner.plan(
            width = 512,
            height = 512,
            longitude = Double.NaN,
            latitude = 0.0,
            zoom = 5,
            basemapTemplate = "{z}/{x}/{y}",
            overlayTemplate = "{z}/{x}/{y}"
        )
        assertTrue(nanLonTiles.isEmpty())

        val nanLatTiles = WidgetTilePlanner.plan(
            width = 512,
            height = 512,
            longitude = 0.0,
            latitude = Double.NaN,
            zoom = 5,
            basemapTemplate = "{z}/{x}/{y}",
            overlayTemplate = "{z}/{x}/{y}"
        )
        assertTrue(nanLatTiles.isEmpty())
    }
}
