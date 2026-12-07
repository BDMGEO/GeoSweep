package com.geoauto.app.temporal

import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet

/**
 * Maintains a strictly bounded sliding window of mounted MapLibre raster sources/layers
 * around the active timeline frame index (`<= 6` on phone, `<= 3` in car mode or under
 * memory/thermal pressure). Out-of-window frames are evicted via [MapLibreTemporalLayerPort.removeRasterFrame].
 */
class SlidingRasterFramePool(
    private val layerPort: MapLibreTemporalLayerPort,
    isCarMode: Boolean = false
) {
    private val mounted = LinkedHashMap<String, TemporalFrame>()

    @Volatile
    var isCarMode: Boolean = isCarMode

    @Volatile
    var severePressure: Boolean = false

    val capacity: Int
        get() = if (isCarMode || severePressure) MAX_MOUNTED_CONSTRAINED else MAX_MOUNTED_PHONE

    val mountedCount: Int
        get() = mounted.size

    val mountedLayerIds: Set<String>
        get() = mounted.keys.toSet()

    fun isMounted(rasterLayerId: String): Boolean = mounted.containsKey(rasterLayerId)

    fun windowIndices(totalFrames: Int, activeIndex: Int): IntRange {
        if (totalFrames <= 0) return IntRange.EMPTY
        val center = activeIndex.coerceIn(0, totalFrames - 1)
        return if (isCarMode || severePressure) {
            maxOf(0, center - 1)..minOf(totalFrames - 1, center + 1)
        } else {
            maxOf(0, center - 1)..minOf(totalFrames - 1, center + 3)
        }
    }

    fun syncWindow(
        frames: List<TemporalFrame>,
        activeIndex: Int,
        tileSize: Int,
        maxZoom: Float,
        rasterFadeDurationMs: Long = 0L
    ) {
        if (frames.isEmpty()) {
            clearAll()
            return
        }

        val range = windowIndices(frames.size, activeIndex)
        val desiredFrames = range.map { frames[it] }
        val desiredIds = desiredFrames.mapTo(mutableSetOf()) { it.rasterLayerId }

        val iterator = mounted.entries.iterator()
        while (iterator.hasNext()) {
            val (layerId, frame) = iterator.next()
            if (layerId !in desiredIds) {
                layerPort.removeRasterFrame(frame.sourceId, frame.rasterLayerId)
                iterator.remove()
            }
        }

        val currentCap = capacity
        for (frame in desiredFrames) {
            if (mounted.containsKey(frame.rasterLayerId)) continue
            while (mounted.size >= currentCap) {
                val eldest = mounted.entries.firstOrNull() ?: break
                layerPort.removeRasterFrame(eldest.value.sourceId, eldest.value.rasterLayerId)
                mounted.remove(eldest.key)
            }
            layerPort.addRasterFrame(
                TemporalRasterFrameSpec(
                    sourceId = frame.sourceId,
                    rasterLayerId = frame.rasterLayerId,
                    tileUrlTemplate = frame.tileUrlTemplate,
                    tileSize = tileSize,
                    maxZoom = maxZoom,
                    rasterFadeDurationMs = rasterFadeDurationMs
                )
            )
            layerPort.setRasterOpacity(frame.rasterLayerId, 0f)
            mounted[frame.rasterLayerId] = frame
        }
    }

    fun clearAll() {
        val entries = mounted.values.toList()
        mounted.clear()
        entries.forEach { frame ->
            layerPort.removeRasterFrame(frame.sourceId, frame.rasterLayerId)
        }
    }

    companion object {
        const val MAX_MOUNTED_PHONE = 6
        const val MAX_MOUNTED_CONSTRAINED = 3
        const val RADAR_MAX_ZOOM = 10f
    }
}

/**
 * MapLibre [Style]-backed port applying zero raster fade duration and bounded radar maxZoom.
 */
class MapLibreSlidingRasterLayerPort(
    private val style: Style
) : MapLibreTemporalLayerPort {
    override fun addRasterFrame(spec: TemporalRasterFrameSpec) {
        if (style.getSource(spec.sourceId) != null) return
        val tileSet = TileSet("2.2.0", spec.tileUrlTemplate).apply {
            minZoom = 0f
            maxZoom = spec.maxZoom
        }
        style.addSource(RasterSource(spec.sourceId, tileSet, spec.tileSize))
        val layer = RasterLayer(spec.rasterLayerId, spec.sourceId).apply {
            setProperties(
                PropertyFactory.rasterOpacity(0f),
                PropertyFactory.rasterFadeDuration(spec.rasterFadeDurationMs.toFloat())
            )
        }
        try {
            val firstSymbolLayer = style.layers.firstOrNull { it is SymbolLayer }
            if (firstSymbolLayer != null) {
                style.addLayerBelow(layer, firstSymbolLayer.id)
            } else if (style.getLayer("geoauto-range-rings-line") != null) {
                style.addLayerBelow(layer, "geoauto-range-rings-line")
            } else {
                style.addLayer(layer)
            }
        } catch (error: RuntimeException) {
            runCatching { style.removeSource(spec.sourceId) }
            throw error
        }
    }

    override fun setRasterOpacity(rasterLayerId: String, opacity: Float) {
        style.getLayer(rasterLayerId)?.setProperties(
            PropertyFactory.rasterOpacity(opacity.coerceIn(0f, 1f))
        )
    }

    override fun removeRasterFrame(sourceId: String, rasterLayerId: String) {
        runCatching { style.removeLayer(rasterLayerId) }
        runCatching { style.removeSource(sourceId) }
    }
}
