package com.geoauto.app.map

/** Per-style ring-center cache; invalidating it makes the next visible update rebuild the rings. */
internal class RangeRingOverlayCache {
    var centerLatitude: Double = Double.NaN
        private set
    var centerLongitude: Double = Double.NaN
        private set

    val hasCenter: Boolean
        get() = !centerLatitude.isNaN() && !centerLongitude.isNaN()

    fun invalidate() {
        centerLatitude = Double.NaN
        centerLongitude = Double.NaN
    }

    fun shouldRebuild(latitude: Double, longitude: Double, movedMeters: Float): Boolean {
        if (hasCenter && movedMeters < RING_REBUILD_DISTANCE_METERS) return false
        centerLatitude = latitude
        centerLongitude = longitude
        return true
    }

    private companion object {
        const val RING_REBUILD_DISTANCE_METERS = 25f
    }
}
