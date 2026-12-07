package com.geoauto.app.map

/**
 * Checks whether coordinates lie within the Contiguous United States (CONUS) coverage envelope
 * (`24.0..50.0` N, `-126.0..-66.0` W) used by CONUS radar feeds such as IEM NEXRAD N0Q.
 */
object ConusCoverageGuard {
    const val MIN_LAT = 24.0
    const val MAX_LAT = 50.0
    const val MIN_LON = -126.0
    const val MAX_LON = -66.0

    fun isInsideConus(lat: Double, lon: Double): Boolean =
        lat.isFinite() &&
            lon.isFinite() &&
            lat in MIN_LAT..MAX_LAT &&
            lon in MIN_LON..MAX_LON

    fun coverageWarning(lat: Double, lon: Double): String? =
        if (isInsideConus(lat, lon)) {
            null
        } else {
            "Outside CONUS radar coverage (24°–50°N, 126°–66°W); NEXRAD tiles may be unavailable here."
        }
}
