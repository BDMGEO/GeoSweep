package com.geoauto.app.map

import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType
import com.geoauto.app.offline.VectorStyleLayerType
import java.lang.ref.WeakReference
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.android.style.sources.VectorSource

class OgcLayerStyleController {
    private var appliedLayers: List<MapLayerConfig> = emptyList()
    private var appliedStyleRef: WeakReference<Style>? = null

    fun apply(style: Style, layers: List<MapLayerConfig>) {
        PerfTrace.section("geosweep.ogcLayers.apply") { applyInternal(style, layers) }
    }

    private fun applyInternal(style: Style, layers: List<MapLayerConfig>) {
        if (appliedStyleRef?.get() !== style) {
            appliedLayers = emptyList()
            appliedStyleRef = WeakReference(style)
        }
        val previousEnabled = appliedLayers.filter { it.enabled }
        val nextEnabled = layers.filter { it.enabled }
        val orderChanged = previousEnabled.map { it.id } != nextEnabled.map { it.id }
        val nextById = nextEnabled.associateBy { it.id }
        val previousById = previousEnabled.associateBy { it.id }

        // Remove only layers that were disabled, deleted, or whose source config changed.
        previousEnabled.forEach { old ->
            val next = nextById[old.id]
            if (next == null || !hasSameSource(old, next)) {
                removeLayer(style, old)
            }
        }

        // Add new/changed layers and update opacity on unchanged ones.
        nextEnabled.forEach { next ->
            val old = previousById[next.id]
            when {
                old == null || !hasSameSource(old, next) -> PerfTrace.section("geosweep.ogcLayers.add") { addLayer(style, next) }
                old.opacity != next.opacity -> PerfTrace.section("geosweep.ogcLayers.opacity") { setOpacity(style, next) }
            }
        }

        // When order changed, re-insert only layers from the first diverged index onward
        // without removing their sources so MapLibre preserves cached/decoded tiles.
        if (orderChanged) {
            val keptIds = previousEnabled
                .filter { old ->
                    val next = nextById[old.id]
                    next != null && hasSameSource(old, next)
                }
                .map { it.id }
            var firstMovedIndex = 0
            while (
                firstMovedIndex < keptIds.size &&
                firstMovedIndex < nextEnabled.size &&
                keptIds[firstMovedIndex] == nextEnabled[firstMovedIndex].id
            ) {
                firstMovedIndex += 1
            }
            for (i in firstMovedIndex until nextEnabled.size) {
                val styleLayerId = layerId(nextEnabled[i].id)
                val layer = style.getLayer(styleLayerId) ?: continue
                style.removeLayer(styleLayerId)
                addStyleLayer(style, layer)
            }
        }

        appliedLayers = layers.toList()
    }

    fun reset() {
        appliedLayers = emptyList()
        appliedStyleRef = null
    }

    private fun addLayer(style: Style, config: MapLayerConfig) {
        val sourceId = sourceId(config.id)
        val layerId = layerId(config.id)
        val tileSet = TileSet("2.2.0", config.urlTemplate).apply {
            minZoom = config.minZoom.toFloat()
            maxZoom = config.maxZoom.toFloat()
        }

        when (config.type) {
            MapLayerType.RASTER -> {
                style.addSource(RasterSource(sourceId, tileSet, 256))
                try {
                    addStyleLayer(style, RasterLayer(layerId, sourceId).apply {
                        setProperties(PropertyFactory.rasterOpacity(config.opacity))
                    })
                } catch (error: RuntimeException) {
                    style.removeSource(sourceId)
                    throw error
                }
            }
            MapLayerType.VECTOR -> {
                val sourceLayerName = requireNotNull(config.sourceLayer?.takeIf { it.isNotBlank() }) {
                    "Vector layer '${config.id}' requires a non-blank sourceLayer"
                }
                style.addSource(VectorSource(sourceId, tileSet))
                val vectorLayer = when (config.vectorStyleLayerType) {
                    VectorStyleLayerType.LINE -> LineLayer(layerId, sourceId).apply {
                        setSourceLayer(sourceLayerName)
                        setProperties(
                            PropertyFactory.lineColor(VECTOR_COLOR),
                            PropertyFactory.lineWidth(VECTOR_LINE_WIDTH),
                            PropertyFactory.lineOpacity(config.opacity)
                        )
                    }
                    VectorStyleLayerType.FILL -> FillLayer(layerId, sourceId).apply {
                        setSourceLayer(sourceLayerName)
                        setProperties(
                            PropertyFactory.fillColor(VECTOR_COLOR),
                            PropertyFactory.fillOpacity(config.opacity)
                        )
                    }
                    VectorStyleLayerType.CIRCLE -> CircleLayer(layerId, sourceId).apply {
                        setSourceLayer(sourceLayerName)
                        setProperties(
                            PropertyFactory.circleColor(VECTOR_COLOR),
                            PropertyFactory.circleRadius(VECTOR_CIRCLE_RADIUS),
                            PropertyFactory.circleOpacity(config.opacity)
                        )
                    }
                }
                try {
                    addStyleLayer(style, vectorLayer)
                } catch (error: RuntimeException) {
                    style.removeSource(sourceId)
                    throw error
                }
            }
        }
    }

    private fun addStyleLayer(style: Style, layer: Layer) {
        val anchorId = when {
            style.getLayer(SAFE_LAYER_CASING_ANCHOR_ID) != null -> SAFE_LAYER_CASING_ANCHOR_ID
            style.getLayer(SAFE_LAYER_ANCHOR_ID) != null -> SAFE_LAYER_ANCHOR_ID
            else -> null
        }
        if (anchorId != null) {
            style.addLayerBelow(layer, anchorId)
        } else {
            style.addLayer(layer)
        }
    }

    private fun setOpacity(style: Style, config: MapLayerConfig) {
        val layer = style.getLayer(layerId(config.id)) ?: return
        when (layer) {
            is RasterLayer -> layer.setProperties(PropertyFactory.rasterOpacity(config.opacity))
            is LineLayer -> layer.setProperties(PropertyFactory.lineOpacity(config.opacity))
            is FillLayer -> layer.setProperties(PropertyFactory.fillOpacity(config.opacity))
            is CircleLayer -> layer.setProperties(PropertyFactory.circleOpacity(config.opacity))
        }
    }

    private fun removeLayer(style: Style, config: MapLayerConfig) {
        val styleLayerId = layerId(config.id)
        val sourceId = sourceId(config.id)
        if (style.getLayer(styleLayerId) != null) style.removeLayer(styleLayerId)
        if (style.getSource(sourceId) != null) style.removeSource(sourceId)
    }

    private fun hasSameSource(first: MapLayerConfig, second: MapLayerConfig): Boolean =
        first.urlTemplate == second.urlTemplate &&
            first.type == second.type &&
            first.sourceLayer == second.sourceLayer &&
            first.vectorStyleLayerType == second.vectorStyleLayerType &&
            first.minZoom == second.minZoom &&
            first.maxZoom == second.maxZoom

    private fun sourceId(id: String): String = "$LAYER_ID_PREFIX$id-source"

    private fun layerId(id: String): String = "$LAYER_ID_PREFIX$id-layer"

    private companion object {
        const val LAYER_ID_PREFIX = "geoauto-user-"
        const val SAFE_LAYER_CASING_ANCHOR_ID = "geoauto-range-rings-casing"
        const val SAFE_LAYER_ANCHOR_ID = "geoauto-range-rings-line"
        const val VECTOR_COLOR = "#38BDF8"
        const val VECTOR_LINE_WIDTH = 2.5f
        const val VECTOR_CIRCLE_RADIUS = 5f
    }
}
