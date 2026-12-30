package com.geoauto.app.data

import com.geoauto.app.geo.GeoPoint
import java.util.Locale

object OgcCoordinateFormatter {
    fun normalizeTileTemplate(template: String): String =
        template
            .replace("{tileMatrixSetId}", "WebMercatorQuad")
            .replace("{tileMatrix}", "{z}")
            .replace("{tileRow}", "{y}")
            .replace("{tileCol}", "{x}")

    fun formatCrs84Point(lon: Double, lat: Double): String {
        require(GeoPoint.inBounds(lat, lon))
        return String.format(Locale.US, "POINT(%.6f %.6f)", lon, lat)
    }
}
