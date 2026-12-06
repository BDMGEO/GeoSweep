package com.geoauto.app.ogc

import kotlin.math.abs

data class LonLat(val lon: Double, val lat: Double)

/**
 * S-13: Splits any ring vertex sequence crossing the +/-180 deg antimeridian
 * into separate continuous segments suitable for a GeoJSON MultiLineString.
 */
object AntimeridianRingSplitter {

    fun splitAtAntimeridian(ringVertices: List<LonLat>): List<List<LonLat>> {
        if (ringVertices.size < 2) return listOf(ringVertices)
        val segments = mutableListOf<MutableList<LonLat>>()
        var current = mutableListOf(ringVertices.first())

        for (i in 1 until ringVertices.size) {
            val prev = ringVertices[i - 1]
            val next = ringVertices[i]
            val deltaLon = next.lon - prev.lon

            if (abs(deltaLon) > 180.0) {
                // Crossing antimeridian: interpolate latitude at +/-180 deg boundary
                val boundaryPrevLon = if (prev.lon > 0) 180.0 else -180.0
                val boundaryNextLon = -boundaryPrevLon
                val adjustedNextLon = if (deltaLon > 180.0) next.lon - 360.0 else next.lon + 360.0
                val t = (boundaryPrevLon - prev.lon) / (adjustedNextLon - prev.lon)
                val crossLat = prev.lat + t * (next.lat - prev.lat)

                current.add(LonLat(boundaryPrevLon, crossLat))
                segments.add(current)

                current = mutableListOf(LonLat(boundaryNextLon, crossLat), next)
            } else {
                current.add(next)
            }
        }
        if (current.isNotEmpty()) segments.add(current)
        return segments
    }
}

