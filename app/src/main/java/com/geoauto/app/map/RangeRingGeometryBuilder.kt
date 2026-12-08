package com.geoauto.app.map

import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.ogc.AntimeridianRingSplitter
import com.geoauto.app.ogc.LonLat
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

data class RangeRingSpec(
    val miles: Double,
    val label: String,
    val dashPattern: List<Float> = emptyList()
) {
    val meters: Double get() = miles * METERS_PER_MILE

    init {
        require(miles.isFinite() && miles >= 0.0) { "Ring distance must be finite and non-negative" }
        require(dashPattern.all { it.isFinite() && it > 0f }) {
            "Dash pattern lengths must be finite and positive"
        }
    }

    private companion object {
        const val METERS_PER_MILE = 1609.344
    }
}

/**
 * Builds GeoJSON geodesic circles for MapLibre. Coordinates always use GeoJSON's [lon, lat] order.
 */
object RangeRingGeometryBuilder {

    val DEFAULT_RINGS = listOf(
        RangeRingSpec(1.0, "1 mi", emptyList()),
        RangeRingSpec(2.5, "2.5 mi", listOf(8f, 4f)),
        RangeRingSpec(5.0, "5 mi", listOf(2f, 4f))
    )

    private val METRIC_RINGS = listOf(
        RangeRingSpec(1.0, "1.6 km", emptyList()),
        RangeRingSpec(2.5, "4.0 km", listOf(8f, 4f)),
        RangeRingSpec(5.0, "8.0 km", listOf(2f, 4f))
    )

    fun ringsFor(unitSystem: MeasurementSystem): List<RangeRingSpec> = when (unitSystem) {
        MeasurementSystem.IMPERIAL -> DEFAULT_RINGS
        MeasurementSystem.METRIC -> METRIC_RINGS
    }

    private const val EARTH_RADIUS_METERS = 6_371_008.8
    private const val VERTEX_COUNT = 72

    fun buildRingSegments(
        centerLat: Double,
        centerLon: Double,
        ring: RangeRingSpec
    ): List<List<LonLat>> {
        validateCenter(centerLat, centerLon)
        val vertices = sampleRingVertices(centerLat, centerLon, ring)
        return AntimeridianRingSplitter.splitAtAntimeridian(vertices)
    }

    private fun sampleRingVertices(
        centerLat: Double,
        centerLon: Double,
        ring: RangeRingSpec
    ): List<LonLat> = (0..VERTEX_COUNT).map { i ->
        val bearingDeg = (i % VERTEX_COUNT) * (360.0 / VERTEX_COUNT)
        val (lat, lon) = destinationPoint(centerLat, centerLon, ring.meters, bearingDeg)
        LonLat(lon = lon, lat = lat)
    }

    fun buildRingsGeoJson(
        centerLat: Double,
        centerLon: Double,
        rings: List<RangeRingSpec> = DEFAULT_RINGS
    ): String {
        validateCenter(centerLat, centerLon)
        val features = JSONArray()

        for ((index, ring) in rings.withIndex()) {
            val segments = buildRingSegments(centerLat, centerLon, ring)
            val multiLineCoords = JSONArray()
            for (segment in segments) {
                val segmentCoords = JSONArray()
                for (vertex in segment) {
                    segmentCoords.put(JSONArray().apply {
                        put(vertex.lon)
                        put(vertex.lat)
                    })
                }
                multiLineCoords.put(segmentCoords)
            }

            val geometry = JSONObject().apply {
                put("type", "MultiLineString")
                put("coordinates", multiLineCoords)
            }
            val properties = JSONObject().apply {
                put("ringId", "ring-$index")
                put("miles", ring.miles)
                put("label", ring.label)
                put("dashPattern", JSONArray(ring.dashPattern.map { it.toDouble() }))
            }
            features.put(feature(properties, geometry))
        }

        return featureCollection(features)
    }

    fun buildRingLabelsGeoJson(
        centerLat: Double,
        centerLon: Double,
        rings: List<RangeRingSpec> = DEFAULT_RINGS
    ): String {
        validateCenter(centerLat, centerLon)
        val features = JSONArray()

        for (ring in rings) {
            val northernmost = sampleRingVertices(centerLat, centerLon, ring)
                .maxByOrNull { it.lat }
                ?: run {
                    val (lat, lon) = destinationPoint(centerLat, centerLon, ring.meters, 0.0)
                    LonLat(lon = lon, lat = lat)
                }
            val geometry = JSONObject().apply {
                put("type", "Point")
                put("coordinates", JSONArray().put(northernmost.lon).put(northernmost.lat))
            }
            val properties = JSONObject().apply {
                put("label", ring.label)
                put("miles", ring.miles)
            }
            features.put(feature(properties, geometry))
        }

        return featureCollection(features)
    }

    fun buildLocationPointGeoJson(
        lat: Double,
        lon: Double,
        headingDegrees: Float
    ): String {
        validateCenter(lat, lon)
        require(headingDegrees.isFinite()) { "Heading must be finite" }
        val geometry = JSONObject().apply {
            put("type", "Point")
            put("coordinates", JSONArray().put(lon).put(lat))
        }
        val properties = JSONObject().put("heading", headingDegrees.toDouble())
        return featureCollection(JSONArray().put(feature(properties, geometry)))
    }

    /**
     * Builds a zoom-scaled GeoJSON Polygon chevron pointing along [headingDegrees]
     * so the directional orientation arrow renders reliably via MapLibre Fill/Line layers.
     */
    fun buildHeadingArrowGeoJson(
        lat: Double,
        lon: Double,
        headingDegrees: Float,
        zoom: Double = 11.5
    ): String {
        validateCenter(lat, lon)
        require(headingDegrees.isFinite()) { "Heading must be finite" }
        val safeZoom = if (zoom.isFinite()) zoom.coerceIn(1.0, 22.0) else 11.5
        val metersPerPixel = (156_543.03392 * cos(Math.toRadians(lat)).coerceAtLeast(0.05)) /
            2.0.pow(safeZoom)
        val heading = headingDegrees.toDouble()
        val tip = destinationPoint(lat, lon, 25.0 * metersPerPixel, heading)
        val notch = destinationPoint(lat, lon, 14.5 * metersPerPixel, heading)
        val wingBase = destinationPoint(lat, lon, 11.5 * metersPerPixel, heading)
        val rightWing = destinationPoint(wingBase.first, wingBase.second, 8.5 * metersPerPixel, heading + 90.0)
        val leftWing = destinationPoint(wingBase.first, wingBase.second, 8.5 * metersPerPixel, heading - 90.0)

        val ring = JSONArray().apply {
            put(JSONArray().put(tip.second).put(tip.first))
            put(JSONArray().put(rightWing.second).put(rightWing.first))
            put(JSONArray().put(notch.second).put(notch.first))
            put(JSONArray().put(leftWing.second).put(leftWing.first))
            put(JSONArray().put(tip.second).put(tip.first))
        }
        val geometry = JSONObject().apply {
            put("type", "Polygon")
            put("coordinates", JSONArray().put(ring))
        }
        return featureCollection(JSONArray().put(feature(JSONObject(), geometry)))
    }

    fun destinationPoint(
        latDeg: Double,
        lonDeg: Double,
        distanceMeters: Double,
        bearingDeg: Double
    ): Pair<Double, Double> {
        validateCenter(latDeg, lonDeg)
        require(distanceMeters.isFinite() && distanceMeters >= 0.0) {
            "Distance must be finite and non-negative"
        }
        require(bearingDeg.isFinite()) { "Bearing must be finite" }

        if (distanceMeters == 0.0) return latDeg to lonDeg

        val angularDist = distanceMeters / EARTH_RADIUS_METERS
        val bearingRad = Math.toRadians(bearingDeg)
        val lat1 = Math.toRadians(latDeg)
        val lon1 = Math.toRadians(lonDeg)
        val sinLat1 = sin(lat1)
        val cosLat1 = cos(lat1)
        val sinAng = sin(angularDist)
        val cosAng = cos(angularDist)
        val latitudeArgument = sinLat1 * cosAng + cosLat1 * sinAng * cos(bearingRad)
        val lat2 = asin(latitudeArgument.coerceIn(-1.0, 1.0))
        val lon2 = lon1 + atan2(
            sin(bearingRad) * sinAng * cosLat1,
            cosAng - sinLat1 * sin(lat2)
        )

        val outLat = Math.toDegrees(lat2)
        val longitude = Math.toDegrees(lon2)
        val outLon = ((longitude + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
        return outLat to outLon
    }

    private fun validateCenter(latitude: Double, longitude: Double) {
        require(latitude.isFinite() && latitude in -90.0..90.0) {
            "Latitude must be finite and between -90 and 90"
        }
        require(longitude.isFinite() && longitude in -180.0..180.0) {
            "Longitude must be finite and between -180 and 180"
        }
    }

    private fun feature(properties: JSONObject, geometry: JSONObject) =
        JSONObject().apply {
            put("type", "Feature")
            put("properties", properties)
            put("geometry", geometry)
        }

    private fun featureCollection(features: JSONArray) =
        JSONObject().apply {
            put("type", "FeatureCollection")
            put("features", features)
        }.toString()
}
