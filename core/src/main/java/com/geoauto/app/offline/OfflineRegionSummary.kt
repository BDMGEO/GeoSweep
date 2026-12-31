package com.geoauto.app.offline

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
    val minZoom: Double = 0.0,
    val maxZoom: Double = 24.0,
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
