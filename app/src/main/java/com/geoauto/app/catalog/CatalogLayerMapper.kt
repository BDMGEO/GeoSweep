package com.geoauto.app.catalog

import com.geoauto.app.data.OgcCoordinateFormatter
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType

/**
 * Maps OGC-ordered ({z}/{y}/{x}) catalog layers into [MapLayerConfig] presets.
 * Non-OGC ZXY layers (for example IEM XYZ temporal tiles) return null so the layer manager
 * preserves strict {z}/{y}/{x} validation.
 */
object CatalogLayerMapper {
    fun toMapLayerConfig(
        layer: CatalogLayer,
        existingLayers: List<MapLayerConfig>
    ): MapLayerConfig? {
        if (!layer.tileIndexOrder.equals("ZYX", ignoreCase = true)) return null

        val rawTemplate = layer.tileUrlTemplate?.takeIf { it.isNotBlank() }
            ?: layer.baseCollectionUrl?.takeIf { it.isNotBlank() }?.let { base ->
                val tms = layer.tileMatrixSet.trim()
                if (!isSafeTileMatrixSet(tms)) return null
                "${base.trimEnd('/')}/tiles/$tms/{z}/{y}/{x}"
            }
            ?: return null

        val normalizedTemplate = OgcCoordinateFormatter.normalizeTileTemplate(rawTemplate)
        val id = uniqueLayerId(layer.id, existingLayers)
        val name = layer.title.trim().ifBlank { layer.id }

        return runCatching {
            MapLayerConfig(
                id = id,
                name = name,
                urlTemplate = normalizedTemplate,
                type = MapLayerType.RASTER,
                cachePolicy = if (layer.offlineCacheable) {
                    CachePolicy.OFFLINE_CACHEABLE
                } else {
                    CachePolicy.REALTIME_NETWORK_ONLY
                },
                opacity = layer.defaultOpacity.coerceIn(0f, 1f),
                attributionText = layer.attribution
            )
        }.getOrNull()
    }

    private val SAFE_TILE_MATRIX_SET_REGEX = Regex("^[A-Za-z0-9._-]+$")

    private fun isSafeTileMatrixSet(value: String): Boolean {
        if (value.isBlank() || value == "." || value == "..") return false
        if (value.contains("..") || value.contains('/') || value.contains('\\') ||
            value.contains('{') || value.contains('}') || value.contains('?') || value.contains('#')
        ) {
            return false
        }
        return SAFE_TILE_MATRIX_SET_REGEX.matches(value)
    }

    private fun uniqueLayerId(baseId: String, existingLayers: List<MapLayerConfig>): String {
        val base = baseId.replace(Regex("[^A-Za-z0-9._-]"), "-")
            .ifBlank { "catalog-layer" }
        val existing = existingLayers.mapTo(mutableSetOf()) { it.id }
        if (base !in existing) return base
        var suffix = 2
        while ("$base-$suffix" in existing) suffix++
        return "$base-$suffix"
    }
}
