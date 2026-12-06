package com.geoauto.app.offline

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
