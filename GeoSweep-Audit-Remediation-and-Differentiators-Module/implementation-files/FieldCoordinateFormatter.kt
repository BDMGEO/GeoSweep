package app.geosweep.domain.coords

import kotlin.math.abs
import kotlin.math.floor

object FieldCoordinateFormatter {

    fun toDecimalDegrees(lat: Double, lon: Double): String =
        "%.5f, %.5f".format(lat, lon)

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
