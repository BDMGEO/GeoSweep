package app.geosweep.domain.geofence

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class LatLon(val lat: Double, val lon: Double)

data class HazardPolygon(
    val id: String,
    val title: String,
    val severity: String,
    val ring: List<LatLon>
)

data class GeofenceProximityResult(
    val hazardId: String,
    val title: String,
    val isInside: Boolean,
    val distanceMiles: Double,
    val bearingDeg: Double
)

object LocalGeofenceEngine {

    fun evaluate(userPos: LatLon, polygons: List<HazardPolygon>, alertRadiusMiles: Double = 10.0): List<GeofenceProximityResult> {
        return polygons.mapNotNull { poly ->
            if (poly.ring.size < 3) return@mapNotNull null
            val inside = isPointInPolygon(userPos, poly.ring)
            var minDist = Double.MAX_VALUE
            var bestBearing = 0.0
            for (v in poly.ring) {
                val d = haversineMiles(userPos, v)
                if (d < minDist) {
                    minDist = d
                    bestBearing = initialBearingDeg(userPos, v)
                }
            }
            if (inside || minDist <= alertRadiusMiles) {
                GeofenceProximityResult(
                    hazardId = poly.id,
                    title = poly.title,
                    isInside = inside,
                    distanceMiles = if (inside) 0.0 else minDist,
                    bearingDeg = bestBearing
                )
            } else null
        }.sortedBy { it.distanceMiles }
    }

    fun isPointInPolygon(p: LatLon, ring: List<LatLon>): Boolean {
        var inside = false
        var j = ring.lastIndex
        for (i in ring.indices) {
            val xi = ring[i].lon; val yi = ring[i].lat
            val xj = ring[j].lon; val yj = ring[j].lat
            val intersect = ((yi > p.lat) != (yj > p.lat)) &&
                (p.lon < (xj - xi) * (p.lat - yi) / ((yj - yi).takeIf { it != 0.0 } ?: 1e-12) + xi)
            if (intersect) inside = !inside
            j = i
        }
        return inside
    }

    fun haversineMiles(a: LatLon, b: LatLon): Double {
        val r = 3958.7613
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) *
            sin(dLon / 2) * sin(dLon / 2)
        return 2.0 * r * atan2(sqrt(h), sqrt(1.0 - h))
    }

    fun initialBearingDeg(a: LatLon, b: LatLon): Double {
        val lat1 = Math.toRadians(a.lat); val lat2 = Math.toRadians(b.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val y = sin(dLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }
}
