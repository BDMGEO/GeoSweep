package com.geoauto.app.ui.offline

import com.geoauto.app.offline.OfflineBounds

enum class OfflineZoomPreset(
    val label: String,
    val minZoom: Double,
    val maxZoom: Double,
) {
    REGIONAL_Z4_Z12("Z4–Z12", 4.0, 12.0),
    DETAILED_Z6_Z14("Z6–Z14", 6.0, 14.0),
}

data class ActiveOfflineDownload(
    val id: Long,
    val regionName: String,
    val zoomRangeLabel: String,
    val completedResources: Long,
    val requiredResources: Long,
    val completedTiles: Long,
    val isPaused: Boolean,
    val error: String? = null,
    val bounds: OfflineBounds? = null,
) {
    val progress: Float
        get() = if (requiredResources > 0L) {
            (completedResources.toFloat() / requiredResources).coerceIn(0f, 1f)
        } else {
            0f
        }
}

data class SavedOfflineRegion(
    val id: Long,
    val name: String,
    val sizeLabel: String,
    val bounds: OfflineBounds? = null,
)
