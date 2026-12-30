package com.geoauto.app.widget

object SnapshotPublicationPolicy {
    // Bundled boundaries always cover the viewport. Count placements, not unique parent URLs.
    fun keepForBundledMap(requested: Int, loaded: Int, hasExistingFrame: Boolean): Boolean =
        shouldKeepPrevious(
            tileRequestCount = requested,
            basemapSuccessCount = requested,
            overlaySuccessCount = loaded,
            missingTiles = loaded < requested,
            hasExistingFrame = hasExistingFrame,
            overlayRequestCount = requested,
        )

    /**
     * Decides whether to discard a render and keep the previous frame.
     * - Nothing loaded: abort.
     * - No previous frame: always publish something (a partial or radar-less frame beats the placeholder).
     * - Previous frame exists and radar was requested: replace it whenever at least half of the radar
     *   tiles loaded, so a few failed basemap tiles no longer pin the widget to a stale radar frame.
     * - Previous frame exists and no radar requested: replace it when at least half of the basemap loaded.
     */
    fun shouldKeepPrevious(
        tileRequestCount: Int,
        basemapSuccessCount: Int,
        overlaySuccessCount: Int,
        missingTiles: Boolean,
        hasExistingFrame: Boolean,
        overlayRequestCount: Int = 0
    ): Boolean {
        if (tileRequestCount <= 0) return false
        if (basemapSuccessCount == 0 && overlaySuccessCount == 0) return true
        if (!hasExistingFrame || !missingTiles) return false
        if (overlayRequestCount > 0) return overlaySuccessCount * 2 < overlayRequestCount
        return basemapSuccessCount * 2 < tileRequestCount
    }
}
