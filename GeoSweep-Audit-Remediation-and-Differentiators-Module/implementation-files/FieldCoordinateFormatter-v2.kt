package app.geosweep.domain.coords

import kotlin.math.abs
import kotlin.math.floor

/**
 * =============================================================================
 * Differentiator #6: Scientific Provenance & Field Coordinate Formatter
 * =============================================================================
 * Pure-Kotlin formatter powering the 1-tap Provenance Sheet on phone screens.
 * Converts any WGS84 map tap or GPS fix into:
 *   1. Decimal Degrees (`39.07070, -75.56020`)
 *   2. Degrees-Minutes-Seconds (`39°04'14.5"N  75°33'36.7"W`)
 *   3. OGC CRS84 WKT (`POINT(-75.56020 39.07070)`) — strictly lon first, lat second!
 * =============================================================================
 */
object FieldCoordinateFormatter {

    fun toDecimalDegrees(lat: Double, lon: Double): String =
        "%.5f, %.5f".format(lat, lon)

    /** Strictly CRS84 longitude-first WKT for OGC API - EDR & GIS paste workflows. */
    fun toOgcWkt(lat: Double, lon: Double): String =
        "POINT(%.5f %.5f)".format(lon, lat)

    fun toDms(lat: Double, lon: Double): String {
        val latHem = if (lat >= 0) "N" else "S"
        val lonHem = if (lon >= 0) "E" else "W"
        return "${formatAxisDms(abs(lat))}$latHem  ${formatAxisDms(abs(lon))}$lonHem"
    }

    private fun formatAxisDms(value: Double): String {
        val deg = floor(value).toInt()
        val minFloat = (value - deg) * 60.0
        val min = floor(minFloat).toInt()
        val sec = (minFloat - min) * 60.0
        return "%d°%02d'%04.1f\"".format(deg, min, sec)
    }
}
