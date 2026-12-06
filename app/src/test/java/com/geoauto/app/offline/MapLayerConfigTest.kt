package com.geoauto.app.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MapLayerConfigTest {
    @Test
    fun acceptsOgcTileOrderWithRowBeforeColumn() {
        val config = layer(urlTemplate = "https://tiles.example/{tileMatrixSetId}/{z}/{y}/{x}.png")

        assertEquals("static", config.id)
    }

    @Test
    fun rejectsXyzTileOrderForOgcLayer() {
        assertThrows(IllegalArgumentException::class.java) {
            layer(urlTemplate = "https://tiles.example/{z}/{x}/{y}.png")
        }
    }

    @Test
    fun rejectsInvalidConfigurationValues() {
        assertThrows(IllegalArgumentException::class.java) {
            layer(minZoom = -1.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            layer(type = MapLayerType.VECTOR, sourceLayer = null)
        }
    }

    private fun layer(
        urlTemplate: String = "https://tiles.example/tiles/{z}/{y}/{x}.png",
        minZoom: Double = 0.0,
        type: MapLayerType = MapLayerType.RASTER,
        sourceLayer: String? = null
    ) = MapLayerConfig(
        id = "static",
        name = "Static layer",
        urlTemplate = urlTemplate,
        type = type,
        sourceLayer = sourceLayer,
        cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
        minZoom = minZoom
    )
}
