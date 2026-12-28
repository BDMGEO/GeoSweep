package com.geoauto.app.offline

import com.geoauto.app.BuildConfig

enum class MapLayerType {
    RASTER,
    VECTOR
}

enum class CachePolicy {
    OFFLINE_CACHEABLE,
    REALTIME_NETWORK_ONLY
}

enum class VectorStyleLayerType(val styleValue: String) {
    LINE("line"),
    FILL("fill"),
    CIRCLE("circle")
}

data class MapLayerConfig(
    val id: String,
    val name: String,
    val urlTemplate: String,
    val type: MapLayerType,
    val sourceLayer: String? = null,
    val cachePolicy: CachePolicy,
    val minZoom: Double = 0.0,
    val maxZoom: Double = 22.0,
    val opacity: Float = 1f,
    val enabled: Boolean = true,
    val vectorStyleLayerType: VectorStyleLayerType = VectorStyleLayerType.LINE,
    val attributionText: String = "",
    val legendUrl: String? = null
) {
    init {
        require(id.matches(Regex("[A-Za-z0-9._-]+"))) { "Layer id contains unsupported characters." }
        require(name.isNotBlank()) { "Layer name cannot be blank." }
        require(isAllowedTileScheme(urlTemplate)) {
            "Tile URL templates must use HTTPS (HTTP is permitted only for 127.0.0.1, or 10.0.2.2 in debug builds)."
        }
        require(minZoom >= 0.0 && maxZoom <= 22.0 && minZoom <= maxZoom) {
            "Layer zoom range must be within 0..22."
        }
        require(opacity in 0f..1f) { "Layer opacity must be within 0..1." }
        if (type == MapLayerType.VECTOR) {
            require(!sourceLayer.isNullOrBlank()) { "Vector layers require a source-layer name." }
        }
        requireOgcTileOrder(urlTemplate)
    }

    private fun isAllowedTileScheme(template: String): Boolean {
        if (template.startsWith("https://", ignoreCase = true)) return true
        if (!template.startsWith("http://", ignoreCase = true)) return false
        val encoded = template.replace("{", "%7B").replace("}", "%7D")
        val host = runCatching { java.net.URI(encoded).host?.lowercase() }.getOrNull() ?: return false
        return host == "127.0.0.1" || (BuildConfig.DEBUG && host == "10.0.2.2")
    }

    private fun requireOgcTileOrder(template: String) {
        val zCount = template.split("{z}").size - 1
        val yCount = template.split("{y}").size - 1
        val xCount = template.split("{x}").size - 1
        require(zCount == 1 && yCount == 1 && xCount == 1 && template.contains("{z}/{y}/{x}")) {
            "Tile template must preserve OGC tileMatrix/tileRow/tileCol ordering: {z}/{y}/{x}."
        }
    }
}
