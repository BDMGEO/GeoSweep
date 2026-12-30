package com.geoauto.app.geo

/** Geographic degrees. Wire protocols choose their own coordinate ordering. */
data class GeoPoint(val latitude: Double, val longitude: Double) {
    companion object {
        fun inBounds(latitude: Double, longitude: Double): Boolean =
            latitude in -90.0..90.0 && longitude in -180.0..180.0
    }
}
