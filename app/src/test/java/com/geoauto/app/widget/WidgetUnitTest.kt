package com.geoauto.app.widget

import com.geoauto.app.map.WidgetLocationAndRingsDrawer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class WidgetUnitTest {
    @Test
    fun viewportPersistenceNormalizesCenterZoomAndDimensions() {
        val (lat, lon) = WidgetViewportStore.normalizeCenter(90.0, 190.0)
        assertEquals(85.0, lat, 0.0)
        assertEquals(-170.0, lon, 0.0000001)

        assertEquals(2, WidgetViewportStore.normalizeZoom(-5))
        assertEquals(17, WidgetViewportStore.normalizeZoom(30))

        val (width, height) = WidgetViewportStore.normalizeDimensions(20, 900)
        assertEquals(240, width)
        assertEquals(540, height)
    }

    @Test
    fun tileCompositionIsBoundedWrappedAndPreservesUrlOrders() {
        val xyz = WidgetSnapshotRenderer.buildTileRequestPlan(
            width = 720,
            height = 540,
            longitude = -75.5602,
            latitude = 39.0707,
            zoom = 10,
            basemapTemplate = "https://tiles.example/{z}/{x}/{y}.png",
            overlayTemplate = "https://tiles.example/ogc/{tileMatrix}/{tileRow}/{tileCol}"
        )

        assertTrue(xyz.isNotEmpty())
        assertTrue(xyz.size <= WidgetSnapshotRenderer.MAX_TILES_PER_RENDER)
        assertTrue(xyz.all {
            it.basemapUrl.matches(Regex("https://tiles\\.example/10/[0-9]+/[0-9]+\\.png")) &&
                it.overlayUrl!!.matches(Regex("https://tiles\\.example/ogc/10/[0-9]+/[0-9]+"))
        })

        val wrapped = xyz.firstOrNull { it.basemapUrl.contains("/1024/") }
        assertFalse(wrapped != null)
    }

    @Test
    fun ringDrawingInputsUseZoomLatitudeAndVisibilityThreshold() {
        val inputs = WidgetLocationAndRingsDrawer.buildRingDrawingInputs(
            latitude = 47.0,
            zoom = 10,
            tileSizePx = 256
        )

        assertEquals(listOf("1 mi", "2.5 mi", "5 mi"), inputs.map { it.ringLabel })
        assertTrue(inputs.all { it.radiusPx >= 10f })
        assertTrue(inputs[0].radiusPx < inputs[1].radiusPx)
        assertTrue(inputs[1].radiusPx < inputs[2].radiusPx)

        val zoom0 = WidgetLocationAndRingsDrawer.buildRingDrawingInputs(
            latitude = 47.0,
            zoom = 0,
            tileSizePx = 256
        )
        assertTrue(zoom0.size <= inputs.size)
    }

    @Test
    fun snapshotRefreshSchedulingEnforcesWorkManagerMinimum() {
        assertEquals(15L, WidgetSnapshotWorker.normalizePeriodicInterval(1L))
        assertEquals(15L, WidgetSnapshotWorker.normalizePeriodicInterval(15L))
        assertEquals(60L, WidgetSnapshotWorker.normalizePeriodicInterval(60L))
    }

    @Test
    fun resizeConversionAndStoreBoundsRemainStable() {
        val (widthPx, heightPx) = widgetDimensionsFromDp(500, 300, 2f)
        assertEquals(1000, widthPx)
        assertEquals(600, heightPx)

        val bounded = WidgetViewportStore.normalizeDimensions(widthPx, heightPx)
        assertEquals(720, bounded.first)
        assertEquals(540, bounded.second)
    }

    @Test
    fun projectedRingsNearAntimeridianRemainContinuousOnCanvas() {
        val expectedInputs = WidgetLocationAndRingsDrawer.buildRingDrawingInputs(
            latitude = 0.0,
            zoom = 10,
            tileSizePx = 256
        )
        assertEquals(3, expectedInputs.size)

        for (centerLon in listOf(179.99, -179.99)) {
            val projected = WidgetLocationAndRingsDrawer.buildProjectedRings(
                centerPxX = 200f,
                centerPxY = 200f,
                latitude = 0.0,
                longitude = centerLon,
                zoom = 10,
                tileSizePx = 256
            )
            assertEquals(3, projected.size)

            projected.forEachIndexed { index, ring ->
                val expectedRadius = expectedInputs[index].radiusPx
                assertTrue(
                    "Ring ${ring.ringLabel} should split at antimeridian",
                    ring.segments.size >= 2
                )
                for (segment in ring.segments) {
                    assertTrue(segment.points.size >= 2)
                    segment.points.forEachIndexed { ptIdx, (x, y) ->
                        val distFromCenter = hypot(x - 200f, y - 200f)
                        assertEquals(expectedRadius, distFromCenter, 2.5f)
                        if (ptIdx > 0) {
                            val (prevX, prevY) = segment.points[ptIdx - 1]
                            val stepPx = hypot(x - prevX, y - prevY)
                            assertTrue(
                                "Unexpected world-wrap jump ($stepPx px) in ${ring.ringLabel}",
                                stepPx < 25f
                            )
                        }
                    }
                }
                assertTrue(ring.labelX in 180f..230f)
                assertTrue(ring.labelY < 200f)
            }
        }
    }

    @Test
    fun widgetStoreUsesGeoSweepUserAgentAndBasemapAttributions() {
        assertTrue(WidgetViewportStore.DEFAULT_USER_AGENT.startsWith("GeoSweep/"))
        assertEquals(
            "© OpenStreetMap",
            WidgetViewportStore.basemapAttributionForTemplate("https://tile.openstreetmap.org/{z}/{x}/{y}.png")
        )
        assertEquals(
            "© OpenFreeMap · © OSM",
            WidgetViewportStore.basemapAttributionForTemplate("https://tiles.openfreemap.org/styles/dark")
        )
        assertEquals(
            "© MapLibre",
            WidgetViewportStore.basemapAttributionForTemplate("https://demotiles.maplibre.org/style.json")
        )
        assertEquals(
            "© tiles.example.org",
            WidgetViewportStore.basemapAttributionForTemplate("https://tiles.example.org/{z}/{x}/{y}.png")
        )
        assertEquals("© Basemap", WidgetViewportStore.basemapAttributionForTemplate(""))
    }
}
