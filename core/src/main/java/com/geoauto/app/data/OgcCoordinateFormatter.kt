package com.geoauto.app.data

import java.util.Locale

object OgcCoordinateFormatter {
    fun normalizeTileTemplate(template: String): String =
        template
            .replace("{tileMatrixSetId}", "WebMercatorQuad")
            .replace("{tileMatrix}", "{z}")
            .replace("{tileRow}", "{y}")
            .replace("{tileCol}", "{x}")

    fun formatCrs84Point(lon: Double, lat: Double): String {
        require(lon.isFinite() && lon in -180.0..180.0)
        require(lat.isFinite() && lat in -90.0..90.0)
        return String.format(Locale.US, "POINT(%.6f %.6f)", lon, lat)
    }
}
