package com.geoauto.app.offline

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

object OfflineStyleComposer {
    const val MAX_BASE_STYLE_JSON_CHARS = 2 * 1024 * 1024

    /**
     * Keeps the supplied baseline style and adds only enabled cacheable layers. Relative
     * glyph, sprite, and source URLs are resolved against the original style URL; their
     * availability offline depends on the provider serving those resources during download.
     * This package does not bundle fallback font or sprite assets.
     */
    fun compose(
        baseStyleJson: String,
        baseStyleUrl: String,
        cacheableLayers: List<MapLayerConfig>
    ): String {
        require(baseStyleUrl.isNotBlank()) { "Base style URL is required to resolve relative resources." }
        require(baseStyleJson.length <= MAX_BASE_STYLE_JSON_CHARS) {
            "Base style JSON exceeds maximum allowed size."
        }

        val style = JSONObject(baseStyleJson)
        require(style.optInt("version", -1) == 8) { "Only MapLibre style specification v8 is supported." }

        resolveStyleResources(style, baseStyleUrl)
        val layers = cacheableLayers
            .filter { it.enabled && it.cachePolicy == CachePolicy.OFFLINE_CACHEABLE }
        val sourceIds = style.optJSONObject("sources") ?: JSONObject().also {
            style.put("sources", it)
        }
        val styleLayers = style.optJSONArray("layers") ?: JSONArray().also {
            style.put("layers", it)
        }
        val existingLayerIds = (0 until styleLayers.length())
            .mapNotNull { styleLayers.optJSONObject(it)?.optString("id") }
            .toMutableSet()

        layers.forEach { config ->
            val sourceId = "${config.id}-source"
            require(!sourceIds.has(sourceId)) { "Offline source id already exists: $sourceId" }
            require(!existingLayerIds.contains(config.id)) { "Offline layer id already exists: ${config.id}" }

            sourceIds.put(sourceId, buildSource(config))
            styleLayers.put(buildStyleLayer(config, sourceId))
            existingLayerIds.add(config.id)
        }
        return style.toString()
    }

    private fun resolveStyleResources(style: JSONObject, baseStyleUrl: String) {
        style.optString("glyphs").takeIf { it.isNotBlank() }?.let {
            style.put("glyphs", resolveResourceUrl(baseStyleUrl, it))
        }
        style.optString("sprite").takeIf { it.isNotBlank() }?.let {
            style.put("sprite", resolveResourceUrl(baseStyleUrl, it))
        }

        val sources = style.optJSONObject("sources") ?: return
        val keys = sources.keys()
        while (keys.hasNext()) {
            val source = sources.optJSONObject(keys.next()) ?: continue
            source.optString("url").takeIf { it.isNotBlank() }?.let {
                source.put("url", resolveResourceUrl(baseStyleUrl, it))
            }
            source.optJSONArray("tiles")?.let { tiles ->
                for (index in 0 until tiles.length()) {
                    val tileUrl = tiles.optString(index)
                    if (tileUrl.isNotBlank()) {
                        tiles.put(index, resolveResourceUrl(baseStyleUrl, tileUrl))
                    }
                }
            }
        }
    }

    private fun resolveResourceUrl(baseStyleUrl: String, resourceUrl: String): String {
        val uriSafeUrl = resourceUrl.replace("{", "%7B").replace("}", "%7D")
        val resource = URI(uriSafeUrl)
        if (resource.isAbsolute || resourceUrl.startsWith("asset://")) return resourceUrl
        return URI(baseStyleUrl).resolve(resource).toString()
            .replace("%7B", "{", ignoreCase = true)
            .replace("%7D", "}", ignoreCase = true)
    }

    private fun buildSource(config: MapLayerConfig): JSONObject {
        val source = JSONObject()
            .put("type", if (config.type == MapLayerType.RASTER) "raster" else "vector")
            .put("tiles", JSONArray().put(config.urlTemplate))
            .put("minzoom", config.minZoom)
            .put("maxzoom", config.maxZoom)
        if (config.type == MapLayerType.RASTER) source.put("tileSize", 256)
        return source
    }

    private fun buildStyleLayer(config: MapLayerConfig, sourceId: String): JSONObject {
        val isRaster = config.type == MapLayerType.RASTER
        val layerType = if (isRaster) "raster" else config.vectorStyleLayerType.styleValue
        val layer = JSONObject()
            .put("id", config.id)
            .put("type", layerType)
            .put("source", sourceId)
            .put("minzoom", config.minZoom)
            .put("maxzoom", config.maxZoom)

        if (!isRaster) layer.put("source-layer", config.sourceLayer)
        val opacityProperty = when (layerType) {
            "raster" -> "raster-opacity"
            "line" -> "line-opacity"
            "fill" -> "fill-opacity"
            else -> "circle-opacity"
        }
        val paint = JSONObject().put(opacityProperty, config.opacity)
        when (layerType) {
            "line" -> {
                paint.put("line-color", "#ff6d00")
                paint.put("line-width", 2.5)
            }
            "fill" -> paint.put("fill-color", "#ff6d00")
            "circle" -> {
                paint.put("circle-color", "#ff6d00")
                paint.put("circle-radius", 4)
            }
        }
        layer.put("paint", paint)
        return layer
    }
}
