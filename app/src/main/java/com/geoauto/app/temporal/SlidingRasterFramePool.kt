package com.geoauto.app.temporal

import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.layers.TransitionOptions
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
    private val lock = Any()
    private val mounted = LinkedHashMap<String, TemporalFrame>()

    @Volatile
    var isCarMode: Boolean = isCarMode
        set(value) {
            field = value
            trimToCapacity()
        }

    @Volatile
    var severePressure: Boolean = false
        set(value) {
            field = value
            trimToCapacity()
        }

    val capacity: Int
        get() = if (isCarMode || severePressure) MAX_MOUNTED_CONSTRAINED else MAX_MOUNTED_PHONE

    val mountedCount: Int
        get() = synchronized(lock) { mounted.size }

    val mountedLayerIds: Set<String>
        get() = synchronized(lock) { mounted.keys.toSet() }

    fun isMounted(rasterLayerId: String): Boolean = synchronized(lock) {
        mounted.containsKey(rasterLayerId)
    }

    /**
     * Window around [activeIndex] that wraps at the timeline ends, so the loop from the newest
     * frame back to the oldest stays mounted (and pre-rendered) for a seamless wrap.
     */
    fun windowIndices(totalFrames: Int, activeIndex: Int): List<Int> {
        if (totalFrames <= 0) return emptyList()
        val center = activeIndex.coerceIn(0, totalFrames - 1)
        val ahead = if (isCarMode || severePressure) 1 else 2
        return (-1..ahead)
            .map { offset -> Math.floorMod(center + offset, totalFrames) }
            .distinct()
    }

    fun syncWindow(
        frames: List<TemporalFrame>,
        activeIndex: Int,
        tileSize: Int,
        maxZoom: Float,
        rasterFadeDurationMs: Long = 0L,
        explicitWindowIndices: List<Int>? = null,
        protectedIndex: Int? = null
    ) {
        com.geoauto.app.map.PerfTrace.section("geosweep.framePool.syncWindow") {
            syncWindowInternal(
                frames, activeIndex, tileSize, maxZoom, rasterFadeDurationMs,
                explicitWindowIndices, protectedIndex
            )
        }
    }

    private fun syncWindowInternal(
        frames: List<TemporalFrame>,
        activeIndex: Int,
        tileSize: Int,
        maxZoom: Float,
        rasterFadeDurationMs: Long = 0L,
        explicitWindowIndices: List<Int>? = null,
        protectedIndex: Int? = null
    ) {
        if (frames.isEmpty()) {
            clearAll()
            return
        }

        val toEvict = mutableListOf<TemporalFrame>()
        val toMount = mutableListOf<TemporalFrame>()

        synchronized(lock) {
            val currentCap = capacity
            val range = (explicitWindowIndices ?: windowIndices(frames.size, activeIndex))
                .filter { it in frames.indices }
                .distinct()
                .take(currentCap)
            val desiredFrames = range.map { frames[it] }
            val desiredIds = desiredFrames.mapTo(mutableSetOf()) { it.rasterLayerId }
            val protectedLayerId = protectedIndex?.let { frames.getOrNull(it)?.rasterLayerId }
            val activeLayerId = frames.getOrNull(activeIndex)?.rasterLayerId

            val iterator = mounted.entries.iterator()
            while (iterator.hasNext()) {
                val (layerId, frame) = iterator.next()
                if (layerId !in desiredIds) {
                    toEvict += frame
                    iterator.remove()
                }
            }

            for (frame in desiredFrames) {
                if (mounted.containsKey(frame.rasterLayerId)) continue
                while (mounted.size >= currentCap) {
                    val evictCandidate = mounted.entries.firstOrNull { entry ->
                        entry.key != activeLayerId && entry.key != protectedLayerId
                    } ?: mounted.entries.firstOrNull() ?: break
                    toEvict += evictCandidate.value
                    mounted.remove(evictCandidate.key)
                }
                mounted[frame.rasterLayerId] = frame
                toMount += frame
            }
        }

        for (frame in toEvict) {
            com.geoauto.app.map.PerfTrace.section("geosweep.framePool.evict") {
                layerPort.removeRasterFrame(frame.sourceId, frame.rasterLayerId)
            }
        }

        for (frame in toMount) {
            try {
                com.geoauto.app.map.PerfTrace.section("geosweep.framePool.mount") {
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
                }
            } catch (error: RuntimeException) {
                synchronized(lock) {
                    mounted.remove(frame.rasterLayerId)
                }
                throw error
            }
        }
    }

    private fun trimToCapacity() {
        val evicted = synchronized(lock) {
            val currentCap = capacity
            if (mounted.size <= currentCap) return@synchronized emptyList()
            val toEvict = mutableListOf<TemporalFrame>()
            val iterator = mounted.entries.iterator()
            while (mounted.size > currentCap && iterator.hasNext()) {
                val entry = iterator.next()
                toEvict += entry.value
                iterator.remove()
            }
            toEvict
        }
        for (frame in evicted) {
            com.geoauto.app.map.PerfTrace.section("geosweep.framePool.evict") {
                layerPort.removeRasterFrame(frame.sourceId, frame.rasterLayerId)
            }
        }
    }

    fun clearAll() {
        val entries = synchronized(lock) {
            val snapshot = mounted.values.toList()
            mounted.clear()
            snapshot
        }
        entries.forEach { frame ->
            layerPort.removeRasterFrame(frame.sourceId, frame.rasterLayerId)
        }
    }

    companion object {
        const val MAX_MOUNTED_PHONE = 6
        const val MAX_MOUNTED_CONSTRAINED = 3
        const val RADAR_MAX_ZOOM = 10f

        /**
         * Strictly positive near-zero opacity used for pre-mounted inactive frames in MapLibre.
         * MapLibre skips tile fetching and GPU texture upload for layers at literal `0f`, which
         * causes a blank flash on frame swaps. `0.001f * 255 = 0.255 < 1`, so it rounds to
         * invisible alpha in 8-bit color channels while keeping tiles pre-warmed.
         */
        const val PRELOAD_OPACITY = 0.001f

        /** Zero-duration transition so frame swaps do not trigger MapLibre's 300ms opacity dip. */
        val INSTANT_OPACITY_TRANSITION: TransitionOptions = TransitionOptions(0L, 0L, false)

        fun mapLibreEffectiveOpacity(requestedOpacity: Float): Float {
            val clamped = requestedOpacity.coerceIn(0f, 1f)
            return if (clamped == 0f) PRELOAD_OPACITY else clamped
        }
    }
}

/**
 * MapLibre [Style]-backed port applying zero raster fade duration, instant opacity transitions,
 * pre-warmed inactive frame opacity, and bounded radar maxZoom.
 */
class MapLibreSlidingRasterLayerPort(
    private val style: Style
) : MapLibreTemporalLayerPort {
    private var anchorResolved = false
    private var cachedAnchorLayerId: String? = null

    private fun resolveAnchorLayerId(): String? {
        if (anchorResolved) {
            val cached = cachedAnchorLayerId
            if (cached == null || style.getLayer(cached) != null) return cached
        }
        val resolved = style.layers.firstOrNull {
            it is SymbolLayer && !it.id.startsWith("geoauto-") && !it.id.startsWith("map_identify_")
        }?.id
            ?: "geoauto-range-rings-casing".takeIf { style.getLayer(it) != null }
            ?: "geoauto-range-rings-line".takeIf { style.getLayer(it) != null }
        cachedAnchorLayerId = resolved
        anchorResolved = true
        return resolved
    }

    override fun addRasterFrame(spec: TemporalRasterFrameSpec) {
        if (style.getSource(spec.sourceId) != null) return
        val tileSet = TileSet("2.2.0", spec.tileUrlTemplate).apply {
            minZoom = 0f
            maxZoom = spec.maxZoom
        }
        style.addSource(RasterSource(spec.sourceId, tileSet, spec.tileSize))
        val layer = RasterLayer(spec.rasterLayerId, spec.sourceId).apply {
            setRasterOpacityTransition(SlidingRasterFramePool.INSTANT_OPACITY_TRANSITION)
            setProperties(
                PropertyFactory.rasterOpacity(SlidingRasterFramePool.PRELOAD_OPACITY),
                PropertyFactory.rasterFadeDuration(spec.rasterFadeDurationMs.toFloat())
            )
        }
        try {
            val anchorId = resolveAnchorLayerId()
            if (anchorId != null) {
                style.addLayerBelow(layer, anchorId)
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
            PropertyFactory.rasterOpacity(SlidingRasterFramePool.mapLibreEffectiveOpacity(opacity))
        )
    }

    override fun removeRasterFrame(sourceId: String, rasterLayerId: String) {
        runCatching { style.removeLayer(rasterLayerId) }
        runCatching { style.removeSource(sourceId) }
    }
}
