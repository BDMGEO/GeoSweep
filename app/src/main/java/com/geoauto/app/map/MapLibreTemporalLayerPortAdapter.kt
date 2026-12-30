package com.geoauto.app.map

import com.geoauto.app.temporal.MapLibreTemporalLayerPort
import com.geoauto.app.temporal.SlidingRasterFramePool
import com.geoauto.app.temporal.TemporalRasterFrameSpec
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet

/**
 * Shared MapLibre [MapLibreTemporalLayerPort] adapter used by both phone (`MainActivity`)
 * and Android Auto (`CarMapRenderer`) to mount, fade, and remove temporal raster frames.
 */
class MapLibreTemporalLayerPortAdapter(
    private val style: Style,
    private val mapView: MapView,
    private val radarColorMode: RadarColorMode? = null,
    private val symbolAnchorFilter: (SymbolLayer) -> Boolean = { true },
    private val removeSourceOnLayerFailure: Boolean = false,
    private val sourceMinZoom: Float = 0f,
    private val sourceMaxZoom: Float? = null,
) : MapLibreTemporalLayerPort {
    private var anchorResolved = false
    private var cachedAnchorLayerId: String? = null

    // Native cache hits bypass OkHttp. Wait for this view to render the new
    // sources, ignoring the end of any render already in progress at mount.
    private val mounted = mutableSetOf<String>()
    private var renderStarted = false
    private var rendered = false
    private val startListener = MapView.OnWillStartRenderingFrameListener { renderStarted = true }
    private val finishListener = MapView.OnDidFinishRenderingFrameListener { fully, _, _ ->
        if (renderStarted) rendered = fully
    }
    private val idleListener = MapView.OnDidBecomeIdleListener {
        if (renderStarted) rendered = true
    }

    override fun isRasterFrameReady(sourceId: String): Boolean =
        rendered && sourceId in mounted

    private fun resolveAnchorLayerId(): String? {
        if (anchorResolved) {
            val cached = cachedAnchorLayerId
            if (cached == null || style.getLayer(cached) != null) return cached
        }
        val resolved = style.layers.firstOrNull {
            it is SymbolLayer && symbolAnchorFilter(it)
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
            minZoom = sourceMinZoom
            maxZoom = minOf(sourceMaxZoom ?: spec.maxZoom, spec.maxZoom).coerceAtLeast(sourceMinZoom)
        }
        style.addSource(RasterSource(spec.sourceId, tileSet, spec.tileSize))
        try {
            val layer = RasterLayer(spec.rasterLayerId, spec.sourceId).apply {
                setRasterOpacityTransition(SlidingRasterFramePool.INSTANT_OPACITY_TRANSITION)
                setProperties(
                    PropertyFactory.rasterOpacity(SlidingRasterFramePool.PRELOAD_OPACITY),
                    PropertyFactory.rasterFadeDuration(spec.rasterFadeDurationMs.toFloat()),
                )
                if (radarColorMode != null && spec.rasterLayerId.contains("iem-nexrad-n0q")) {
                    RadarColorPalette.applyTo(this, radarColorMode)
                }
            }
            val anchorId = resolveAnchorLayerId()
            if (anchorId != null) {
                style.addLayerBelow(layer, anchorId)
            } else {
                style.addLayer(layer)
            }
            if (mounted.isEmpty()) {
                mapView.addOnWillStartRenderingFrameListener(startListener)
                mapView.addOnDidFinishRenderingFrameListener(finishListener)
                mapView.addOnDidBecomeIdleListener(idleListener)
            }
            mounted.add(spec.sourceId)
            renderStarted = false
            rendered = false
        } catch (error: RuntimeException) {
            if (removeSourceOnLayerFailure) {
                runCatching { style.removeSource(spec.sourceId) }
            }
            throw error
        }
    }

    override fun setRasterOpacity(rasterLayerId: String, opacity: Float) {
        style.getLayer(rasterLayerId)?.setProperties(
            PropertyFactory.rasterOpacity(SlidingRasterFramePool.mapLibreEffectiveOpacity(opacity)),
        )
    }

    override fun removeRasterFrame(sourceId: String, rasterLayerId: String) {
        if (mounted.remove(sourceId) && mounted.isEmpty()) {
            mapView.removeOnWillStartRenderingFrameListener(startListener)
            mapView.removeOnDidFinishRenderingFrameListener(finishListener)
            mapView.removeOnDidBecomeIdleListener(idleListener)
        }
        runCatching { style.removeLayer(rasterLayerId) }
        runCatching { style.removeSource(sourceId) }
    }
}
