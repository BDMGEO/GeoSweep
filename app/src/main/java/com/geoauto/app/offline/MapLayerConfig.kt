package com.geoauto.app.offline

import com.geoauto.app.BuildConfig
import com.geoauto.app.tiles.TileTemplate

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
        require(TileTemplate.validOgc(urlTemplate, BuildConfig.DEBUG)) {
            "Expected a permitted OGC tile URL with {z}/{y}/{x} ordering."
        }
        require(minZoom >= 0.0 && maxZoom <= 22.0 && minZoom <= maxZoom) {
            "Layer zoom range must be within 0..22."
        }
        require(opacity in 0f..1f) { "Layer opacity must be within 0..1." }
        if (type == MapLayerType.VECTOR) {
            require(!sourceLayer.isNullOrBlank()) { "Vector layers require a source-layer name." }
        }
    }
}
