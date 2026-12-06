package app.geosweep.domain.geofence

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Lightweight pure-Kotlin coordinate (zero Android/MapLibre dependencies for JVM tests). */
data class LatLon(val lat: Double, val lon: Double)

data class HazardPolygon(
    val id: String,
    val title: String,
    val severity: String,
    /** Exterior polygon ring vertices in order (closed or open). */
    val ring: List<LatLon>
)

data class GeofenceProximityResult(
    val hazardId: String,
    val title: String,
    val isInside: Boolean,
    /** 0.0 when isInside == true; otherwise distance in statute miles to nearest vertex. */
    val distanceMiles: Double,
    /** Initial compass bearing (0..360 deg, 0=North) from user toward hazard. */
    val bearingDeg: Double
)

/**
 * =============================================================================
 * Differentiator #5: Zero-Cloud On-Device Spatial Geofencing Engine
 * =============================================================================
 * PRIVACY & ARCHITECTURE:
 * Evaluates live NWS / OGC API - Features warning polygons 100% locally on the
 * device CPU using ray-casting point-in-polygon + Haversine vertex proximity.
 * Zero user GPS coordinates are ever sent to an external alerting server.
 *
 * ANDROID AUTO INTEGRATION:
 * Pass the closest `GeofenceProximityResult` into `CarTemplateUiState.activeGeofenceAlert`
 * formatted with `R.string.geofence_inside_format` or `R.string.geofence_ahead_format`
 * to trigger a single deduplicated `CarToast`.
 * =============================================================================
 */
object LocalGeofenceEngine {

    fun evaluate(
        userPos: LatLon,
        polygons: List<HazardPolygon>,
        alertRadiusMiles: Double = 10.0
    ): List<GeofenceProximityResult> {
        return polygons.mapNotNull { poly ->
            if (poly.ring.size < 3) return@mapNotNull null

            val inside = isPointInPolygon(userPos, poly.ring)
            var minDist = Double.MAX_VALUE
            var bestBearing = 0.0

            for (vertex in poly.ring) {
                val d = haversineMiles(userPos, vertex)
                if (d < minDist) {
                    minDist = d
                    bestBearing = initialBearingDeg(userPos, vertex)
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
            } else {
                null
            }
        }.sortedBy { it.distanceMiles }
    }

    /**
     * Standard even-odd ray-casting point-in-polygon test in planar (lon, lat).
     * Accurate for regional weather warning polygons (< 200 mi across).
     */
    fun isPointInPolygon(p: LatLon, ring: List<LatLon>): Boolean {
        var inside = false
        var j = ring.lastIndex
        for (i in ring.indices) {
            val xi = ring[i].lon
            val yi = ring[i].lat
            val xj = ring[j].lon
            val yj = ring[j].lat
            val denom = (yj - yi).takeIf { it != 0.0 } ?: 1e-12
            val intersect = ((yi > p.lat) != (yj > p.lat)) &&
                (p.lon < (xj - xi) * (p.lat - yi) / denom + xi)
            if (intersect) inside = !inside
            j = i
        }
        return inside
    }

    /** Great-circle Haversine distance in statute miles. */
    fun haversineMiles(a: LatLon, b: LatLon): Double {
        val earthRadiusMiles = 3958.7613
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) *
            sin(dLon / 2) * sin(dLon / 2)
        return 2.0 * earthRadiusMiles * atan2(sqrt(h), sqrt(1.0 - h))
    }

    /** Initial forward azimuth (compass bearing 0°–360°) from point `a` to `b`. */
    fun initialBearingDeg(a: LatLon, b: LatLon): Double {
        val lat1 = Math.toRadians(a.lat)
        val lat2 = Math.toRadians(b.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val y = sin(dLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }
}
