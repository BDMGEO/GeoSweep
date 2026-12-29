package com.geoauto.app.offline

import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds

data class OfflineBounds(
    val south: Double,
    val west: Double,
    val north: Double,
    val east: Double
) {
    init {
        require(south in -85.051129..85.051129 && north in -85.051129..85.051129 && south < north) {
            "Bounds must have valid Web Mercator latitudes and south < north."
        }
        require(west in -180.0..180.0 && east in -180.0..180.0 && west < east) {
            "Bounds must have west < east and cannot cross the antimeridian."
        }
    }

    internal fun toMapLibreBounds(): LatLngBounds =
        LatLngBounds.Builder()
            .include(LatLng(north, west))
            .include(LatLng(south, east))
            .build()
}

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

sealed interface OfflineRegionPhase {
    data object Idle : OfflineRegionPhase
    data class Downloading(val lastError: String? = null) : OfflineRegionPhase
    data object Complete : OfflineRegionPhase
    data class Failed(val error: String) : OfflineRegionPhase
}

data class OfflineRegionSummary(
    val id: Long,
    val name: String,
    val styleUrl: String? = null,
    val bounds: OfflineBounds? = null,
    val completedResources: Long = 0L,
    val requiredResources: Long = 0L,
    val completedTiles: Long = 0L,
    val completedBytes: Long = 0L,
    val phase: OfflineRegionPhase = OfflineRegionPhase.Idle,
) {
    val isComplete: Boolean
        get() = phase is OfflineRegionPhase.Complete

    val isActive: Boolean
        get() = phase is OfflineRegionPhase.Downloading

    val error: String?
        get() = when (val p = phase) {
            is OfflineRegionPhase.Downloading -> p.lastError
            is OfflineRegionPhase.Failed -> p.error
            OfflineRegionPhase.Idle,
            OfflineRegionPhase.Complete -> null
        }

    val progress: Float
        get() = if (requiredResources <= 0L) 0f
        else (completedResources.toFloat() / requiredResources).coerceIn(0f, 1f)
}
