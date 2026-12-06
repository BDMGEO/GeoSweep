package com.geoauto.app.map

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

data class RangeRingSpec(
    val miles: Double,
    val label: String
) {
    val meters: Double get() = miles * 1609.344
}

/**
 * Generates WGS84 spherical geodesic polygons and label anchor points for
 * concentric distance rings at 1 mi, 2.5 mi, and 5 mi around the current GPS fix.
 */
object RangeRingGeometryBuilder {

    val DEFAULT_RINGS = listOf(
        RangeRingSpec(1.0, "1 mi"),
        RangeRingSpec(2.5, "2.5 mi"),
        RangeRingSpec(5.0, "5 mi")
    )

    private const val EARTH_RADIUS_METERS = 6371008.8
    private const val VERTEX_COUNT = 72 // Every 5 degrees around 360°

    fun buildRingsGeoJson(
        centerLat: Double,
        centerLon: Double,
        rings: List<RangeRingSpec> = DEFAULT_RINGS
    ): String {
        val features = JSONArray()

        for (ring in rings) {
            val outerRingCoords = JSONArray()
            for (i in 0..VERTEX_COUNT) {
                val bearingDeg = (i % VERTEX_COUNT) * (360.0 / VERTEX_COUNT)
                val (lat, lon) = destinationPoint(centerLat, centerLon, ring.meters, bearingDeg)
                outerRingCoords.put(JSONArray().apply {
                    put(lon) // GeoJSON strict axis order: [lon, lat]
                    put(lat)
                })
            }

            val polygonCoords = JSONArray().apply { put(outerRingCoords) }
            val polygonGeometry = JSONObject().apply {
                put("type", "Polygon")
                put("coordinates", polygonCoords)
            }
            val polygonProps = JSONObject().apply {
                put("miles", ring.miles)
                put("label", ring.label)
            }
            features.put(JSONObject().apply {
                put("type", "Feature")
                put("properties", polygonProps)
                put("geometry", polygonGeometry)
            })
        }

        return JSONObject().apply {
            put("type", "FeatureCollection")
            put("features", features)
        }.toString()
    }

    fun buildRingLabelsGeoJson(
        centerLat: Double,
        centerLon: Double,
        rings: List<RangeRingSpec> = DEFAULT_RINGS
    ): String {
        val features = JSONArray()

        for (ring in rings) {
            // Place distance badge on the north edge (0° bearing) of each ring
            val (labelLat, labelLon) = destinationPoint(centerLat, centerLon, ring.meters, 0.0)
            val pointGeometry = JSONObject().apply {
                put("type", "Point")
                put("coordinates", JSONArray().apply {
                    put(labelLon)
                    put(labelLat)
                })
            }
            val props = JSONObject().apply {
                put("label", ring.label)
                put("miles", ring.miles)
            }
            features.put(JSONObject().apply {
                put("type", "Feature")
                put("properties", props)
                put("geometry", pointGeometry)
            })
        }

        return JSONObject().apply {
            put("type", "FeatureCollection")
            put("features", features)
        }.toString()
    }

    fun buildLocationPointGeoJson(
        lat: Double,
        lon: Double,
        headingDegrees: Float
    ): String {
        val pointGeometry = JSONObject().apply {
            put("type", "Point")
            put("coordinates", JSONArray().apply {
                put(lon)
                put(lat)
            })
        }
        val props = JSONObject().apply {
            put("heading", headingDegrees.toDouble())
        }
        val feature = JSONObject().apply {
            put("type", "Feature")
            put("properties", props)
            put("geometry", pointGeometry)
        }
        return JSONObject().apply {
            put("type", "FeatureCollection")
            put("features", JSONArray().apply { put(feature) })
        }.toString()
    }

    fun destinationPoint(
        latDeg: Double,
        lonDeg: Double,
        distanceMeters: Double,
        bearingDeg: Double
    ): Pair<Double, Double> {
        val angularDist = distanceMeters / EARTH_RADIUS_METERS
        val bearingRad = Math.toRadians(bearingDeg)
        val lat1 = Math.toRadians(latDeg)
        val lon1 = Math.toRadians(lonDeg)

        val sinLat1 = sin(lat1)
        val cosLat1 = cos(lat1)
        val sinAng = sin(angularDist)
        val cosAng = cos(angularDist)

        val lat2 = asin(sinLat1 * cosAng + cosLat1 * sinAng * cos(bearingRad))
        val lon2 = lon1 + atan2(
            sin(bearingRad) * sinAng * cosLat1,
            cosAng - sinLat1 * sin(lat2)
        )

        val outLat = Math.toDegrees(lat2)
        val outLon = ((Math.toDegrees(lon2) + 540.0) % 360.0) - 180.0
        return outLat to outLon
    }
}
