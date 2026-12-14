package com.geoauto.app.offline

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineStyleComposerTest {
    @Test
    fun includesOnlyEnabledOfflineCacheableLayers() {
        val cacheable = layer("static-reference")
        val networkOnly = layer(
            id = "live-radar",
            cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY
        )
        val disabled = layer(id = "disabled-reference", enabled = false)

        val style = JSONObject(
            OfflineStyleComposer.compose(
                baseStyleJson = """{"version":8,"sources":{},"layers":[]}""",
                baseStyleUrl = "https://maps.example/styles/base/style.json",
                cacheableLayers = listOf(cacheable, networkOnly, disabled)
            )
        )
        val sources = style.getJSONObject("sources")
        val layers = style.getJSONArray("layers")

        assertTrue(sources.has("static-reference-source"))
        assertFalse(sources.has("live-radar-source"))
        assertFalse(sources.has("disabled-reference-source"))
        assertEquals(1, layers.length())
        assertEquals("static-reference", layers.getJSONObject(0).getString("id"))
    }

    @Test
    fun resolvesBaseStyleRelativeResourcesAgainstStyleUrl() {
        val baseStyle = """
            {
              "version": 8,
              "glyphs": "../fonts/{fontstack}/{range}.pbf",
              "sprite": "../sprites/sprite",
              "sources": {
                "base": {
                  "type": "vector",
                  "url": "../tileset.json",
                  "tiles": ["../tiles/{z}/{y}/{x}.pbf"]
                }
              },
              "layers": []
            }
        """.trimIndent()

        val style = JSONObject(
            OfflineStyleComposer.compose(
                baseStyleJson = baseStyle,
                baseStyleUrl = "https://maps.example/styles/base/style.json",
                cacheableLayers = emptyList()
            )
        )

        assertEquals(
            "https://maps.example/styles/fonts/{fontstack}/{range}.pbf",
            style.getString("glyphs")
        )
        assertEquals("https://maps.example/styles/sprites/sprite", style.getString("sprite"))
        val baseSource = style.getJSONObject("sources").getJSONObject("base")
        assertEquals("https://maps.example/styles/tileset.json", baseSource.getString("url"))
        assertEquals(
            "https://maps.example/styles/tiles/{z}/{y}/{x}.pbf",
            baseSource.getJSONArray("tiles").getString(0)
        )
    }

    @Test
    fun composesRasterAndVectorSourcesWithStyleSpecificPaint() {
        val raster = layer("radar")
        val vector = MapLayerConfig(
            id = "roads",
            name = "Roads",
            urlTemplate = "https://tiles.example/vector/{z}/{y}/{x}.pbf",
            type = MapLayerType.VECTOR,
            sourceLayer = "transportation",
            cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
            vectorStyleLayerType = VectorStyleLayerType.LINE,
            opacity = 0.75f
        )

        val style = JSONObject(
            OfflineStyleComposer.compose(
                """{"version":8,"sources":{},"layers":[]}""",
                "https://maps.example/styles/base/style.json",
                listOf(raster, vector)
            )
        )
        val sources = style.getJSONObject("sources")
        val rasterSource = sources.getJSONObject("radar-source")
        assertEquals("raster", rasterSource.getString("type"))
        assertEquals(256, rasterSource.getInt("tileSize"))

        val vectorSource = sources.getJSONObject("roads-source")
        assertEquals("vector", vectorSource.getString("type"))
        assertEquals("https://tiles.example/vector/{z}/{y}/{x}.pbf",
            vectorSource.getJSONArray("tiles").getString(0))

        val roads = style.getJSONArray("layers").getJSONObject(1)
        assertEquals("line", roads.getString("type"))
        assertEquals("transportation", roads.getString("source-layer"))
        assertEquals(0.75, roads.getJSONObject("paint").getDouble("line-opacity"), 0.0001)
        assertEquals("#ff6d00", roads.getJSONObject("paint").getString("line-color"))
    }

    @Test
    fun rejectsUnsupportedStyleAndDuplicateSourceOrLayerIds() {
        assertThrows(IllegalArgumentException::class.java) {
            OfflineStyleComposer.compose(
                """{"version":7,"sources":{},"layers":[]}""",
                "https://maps.example/style.json",
                emptyList()
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            OfflineStyleComposer.compose(
                """{"version":8,"sources":{"static-source":{}},"layers":[]}""",
                "https://maps.example/style.json",
                listOf(layer("static"))
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            OfflineStyleComposer.compose(
                """{"version":8,"sources":{},"layers":[{"id":"static","type":"raster"}]}""",
                "https://maps.example/style.json",
                listOf(layer("static"))
            )
        }
    }

    @Test
    fun rejectsOversizedBaseStyleJsonInComposerAndRequest() {
        val oversized = "{" + " ".repeat(OfflineStyleComposer.MAX_BASE_STYLE_JSON_CHARS + 1) + "}"
        assertThrows(IllegalArgumentException::class.java) {
            OfflineStyleComposer.compose(
                baseStyleJson = oversized,
                baseStyleUrl = "https://maps.example/style.json",
                cacheableLayers = emptyList()
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            OfflineRegionRequest(
                name = "Oversized",
                bounds = OfflineBounds(40.0, -80.0, 41.0, -79.0),
                baseStyleJson = oversized,
                baseStyleUrl = "https://maps.example/style.json"
            )
        }
    }

    private fun layer(
        id: String = "static",
        cachePolicy: CachePolicy = CachePolicy.OFFLINE_CACHEABLE,
        enabled: Boolean = true
    ) = MapLayerConfig(
        id = id,
        name = id,
        urlTemplate = "https://tiles.example/tiles/{z}/{y}/{x}.png",
        type = MapLayerType.RASTER,
        cachePolicy = cachePolicy,
        enabled = enabled
    )
}
