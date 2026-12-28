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
                val denom = adjustedNextLon - prev.lon
                val rawT = if (denom == 0.0) 0.5 else (boundaryPrevLon - prev.lon) / denom
                val t = if (rawT.isFinite()) rawT.coerceIn(0.0, 1.0) else 0.5
                val rawCrossLat = prev.lat + t * (next.lat - prev.lat)
                val crossLat = if (rawCrossLat.isFinite()) {
                    rawCrossLat.coerceIn(-90.0, 90.0)
                } else {
                    prev.lat.coerceIn(-90.0, 90.0)
                }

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

