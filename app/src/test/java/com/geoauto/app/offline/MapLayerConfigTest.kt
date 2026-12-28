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
    fun rejectsNonSlashDelimitersAndDuplicatePlaceholders() {
        assertThrows(IllegalArgumentException::class.java) {
            layer(urlTemplate = "https://example.com/tiles/{z}-{y}-{x}.png")
        }
        assertThrows(IllegalArgumentException::class.java) {
            layer(urlTemplate = "https://example.com/tiles/{z}/{y}/{x}/../{x}/{y}.png")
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

    @Test
    fun rejectsBlankNameInvalidIdProtocolZoomAndOpacity() {
        assertThrows(IllegalArgumentException::class.java) {
            MapLayerConfig("bad id", "Static", "https://tiles.example/{z}/{y}/{x}", MapLayerType.RASTER, cachePolicy = CachePolicy.OFFLINE_CACHEABLE)
        }
        assertThrows(IllegalArgumentException::class.java) {
            MapLayerConfig("static", "  ", "https://tiles.example/{z}/{y}/{x}", MapLayerType.RASTER, cachePolicy = CachePolicy.OFFLINE_CACHEABLE)
        }
        assertThrows(IllegalArgumentException::class.java) {
            MapLayerConfig("static", "Static", "ftp://tiles.example/{z}/{y}/{x}", MapLayerType.RASTER, cachePolicy = CachePolicy.OFFLINE_CACHEABLE)
        }
        assertThrows(IllegalArgumentException::class.java) {
            layer(urlTemplate = "http://localhost:8080/{z}/{y}/{x}")
        }
        assertThrows(IllegalArgumentException::class.java) {
            layer(urlTemplate = "http://[::1]:8080/{z}/{y}/{x}")
        }
        assertEquals("static", layer(urlTemplate = "http://127.0.0.1:8080/{z}/{y}/{x}").id)
        assertThrows(IllegalArgumentException::class.java) {
            layer(maxZoom = 23.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            layer(opacity = 1.1f)
        }
    }

    private fun layer(
        urlTemplate: String = "https://tiles.example/tiles/{z}/{y}/{x}.png",
        minZoom: Double = 0.0,
        maxZoom: Double = 22.0,
        type: MapLayerType = MapLayerType.RASTER,
        sourceLayer: String? = null,
        opacity: Float = 1f
    ) = MapLayerConfig(
        id = "static",
        name = "Static layer",
        urlTemplate = urlTemplate,
        type = type,
        sourceLayer = sourceLayer,
        cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
        minZoom = minZoom,
        maxZoom = maxZoom,
        opacity = opacity
    )
}
