package com.geoauto.app.offline

import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds

internal fun OfflineBounds.toMapLibreBounds(): LatLngBounds =
    LatLngBounds.Builder()
        .include(LatLng(north, west))
        .include(LatLng(south, east))
        .build()

data class OfflineRegionRequest(
    val name: String,
    val bounds: OfflineBounds,
    val baseStyleJson: String,
    val baseStyleUrl: String,
    val cacheableLayers: List<MapLayerConfig> = emptyList(),
    val minZoom: Double = 6.0,
    val maxZoom: Double = 14.0,
    val pixelRatio: Float = 1f,
    /** Enables MapLibre's additional CJK glyph requests; the default keeps region downloads smaller. */
    val includeIdeographs: Boolean = false,
    /** Keep the transfer queued until Android reports an unmetered network. */
    val wifiUnmeteredOnly: Boolean = true
) {
    init {
        require(name.isNotBlank()) { "Region name cannot be blank." }
        require(baseStyleJson.length <= OfflineStyleComposer.MAX_BASE_STYLE_JSON_CHARS) {
            "Base style JSON exceeds maximum allowed size."
        }
        require(minZoom >= 0.0 && maxZoom <= 18.0 && minZoom <= maxZoom) {
            "Offline zoom range must be within 0..18."
        }
        require(pixelRatio > 0f) { "Pixel ratio must be greater than zero." }
    }
}

data class OfflineCacheLimits(
    val maxRegions: Int = 8,
    val maxStoredBytes: Long = 256L * 1024L * 1024L,
    val maxEstimatedTiles: Long = 20_000L,
    val maxMapLibreTileCount: Long = 60_000L,
    val estimatedBytesPerTile: Long = 24L * 1024L
) {
    init {
        require(maxRegions > 0)
        require(maxStoredBytes > 0)
        require(maxEstimatedTiles > 0)
        require(maxMapLibreTileCount > 0)
        require(estimatedBytesPerTile > 0)
    }
}
