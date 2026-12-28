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
    private const val LABEL_CLOCK_BEARING_DEGREES = 300.0

    fun buildRingSegments(
        centerLat: Double,
        centerLon: Double,
        ring: RangeRingSpec
    ): List<List<LonLat>> {
        validateCenter(centerLat, centerLon)
        val vertices = sampleRingVertices(centerLat, centerLon, ring)
        return AntimeridianRingSplitter.splitAtAntimeridian(vertices)
    }

    private fun buildDashedRingSegments(
        centerLat: Double,
        centerLon: Double,
        ring: RangeRingSpec
    ): List<List<LonLat>> {
        val dashLen = ring.dashPattern.getOrElse(0) { 8f }.toDouble().coerceAtLeast(1.0)
        val gapLen = ring.dashPattern.getOrElse(1) { 4f }.toDouble().coerceAtLeast(1.0)
        val isMidRing = dashLen >= gapLen
        val dashCount = if (isMidRing) 32 else 60
        val dashFraction = if (isMidRing) 0.45 else 0.35
        val cycleDeg = 360.0 / dashCount
        val dashDeg = cycleDeg * dashFraction
        val out = ArrayList<List<LonLat>>(dashCount)
        for (i in 0 until dashCount) {
            val startDeg = i * cycleDeg
            val midDeg = startDeg + dashDeg * 0.5
            val endDeg = startDeg + dashDeg
            val (lat0, lon0) = destinationPoint(centerLat, centerLon, ring.meters, startDeg)
            val (lat1, lon1) = destinationPoint(centerLat, centerLon, ring.meters, midDeg)
            val (lat2, lon2) = destinationPoint(centerLat, centerLon, ring.meters, endDeg)
            val arc = listOf(LonLat(lon0, lat0), LonLat(lon1, lat1), LonLat(lon2, lat2))
            out.addAll(AntimeridianRingSplitter.splitAtAntimeridian(arc))
        }
        return out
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
        rings: List<RangeRingSpec> = DEFAULT_RINGS,
        dashedSegments: Boolean = false
    ): String {
        validateCenter(centerLat, centerLon)
        return buildString(rings.size * 2048) {
            append("{\"type\":\"FeatureCollection\",\"features\":[")
            for ((index, ring) in rings.withIndex()) {
                if (index > 0) append(',')
                val segments = if (dashedSegments && ring.dashPattern.size >= 2) {
                    buildDashedRingSegments(centerLat, centerLon, ring)
                } else {
                    buildRingSegments(centerLat, centerLon, ring)
                }
                append("{\"type\":\"Feature\",\"properties\":{\"ringId\":\"ring-")
                append(index)
                append("\",\"miles\":")
                append(ring.miles)
                append(",\"label\":\"")
                appendJsonEscaped(ring.label)
                append("\",\"dashPattern\":[")
                for (dIdx in ring.dashPattern.indices) {
                    if (dIdx > 0) append(',')
                    append(ring.dashPattern[dIdx].toDouble())
                }
                append("]},\"geometry\":{\"type\":\"MultiLineString\",\"coordinates\":[")
                for (sIdx in segments.indices) {
                    if (sIdx > 0) append(',')
                    append('[')
                    val segment = segments[sIdx]
                    for (vIdx in segment.indices) {
                        if (vIdx > 0) append(',')
                        val vertex = segment[vIdx]
                        append('[')
                        append(vertex.lon)
                        append(',')
                        append(vertex.lat)
                        append(']')
                    }
                    append(']')
                }
                append("]}}")
            }
            append("]}")
        }
    }

    private fun StringBuilder.appendJsonEscaped(value: String) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    data class RingLabelPlacement(
        val label: String,
        val latitude: Double,
        val longitude: Double,
    )

    fun buildRingLabelPlacements(
        centerLat: Double,
        centerLon: Double,
        rings: List<RangeRingSpec> = DEFAULT_RINGS,
    ): List<RingLabelPlacement> {
        validateCenter(centerLat, centerLon)
        return rings.map { ring ->
            val (labelLat, labelLon) = destinationPoint(
                centerLat,
                centerLon,
                ring.meters,
                LABEL_CLOCK_BEARING_DEGREES
            )
            RingLabelPlacement(
                label = ring.label,
                latitude = labelLat,
                longitude = labelLon,
            )
        }
    }

    fun buildRingLabelsGeoJson(
        centerLat: Double,
        centerLon: Double,
        rings: List<RangeRingSpec> = DEFAULT_RINGS
    ): String {
        val placements = buildRingLabelPlacements(centerLat, centerLon, rings)
        return buildString(placements.size * 160) {
            append("{\"type\":\"FeatureCollection\",\"features\":[")
            for ((index, placement) in placements.withIndex()) {
                if (index > 0) append(',')
                val ring = rings[index]
                append("{\"type\":\"Feature\",\"properties\":{\"ringId\":\"ring-")
                append(index)
                append("\",\"iconId\":\"geoauto-ring-label-")
                append(index)
                append("\",\"label\":\"")
                appendJsonEscaped(placement.label)
                append("\",\"miles\":")
                append(ring.miles)
                append("},\"geometry\":{\"type\":\"Point\",\"coordinates\":[")
                append(placement.longitude)
                append(',')
                append(placement.latitude)
                append("]}}")
            }
            append("]}")
        }
    }

    fun buildLocationPointGeoJson(
        lat: Double,
        lon: Double,
        headingDegrees: Float
    ): String {
        validateCenter(lat, lon)
        require(headingDegrees.isFinite()) { "Heading must be finite" }
        return buildString(128) {
            append("{\"type\":\"FeatureCollection\",\"features\":[{\"type\":\"Feature\",\"properties\":{\"heading\":")
            append(headingDegrees.toDouble())
            append("},\"geometry\":{\"type\":\"Point\",\"coordinates\":[")
            append(lon)
            append(',')
            append(lat)
            append("]}}]}")
        }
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
        // MapLibre GL uses 512dp tiles: 40_075_016.686 / 512 = 78_271.51696 m/dp at zoom 0.
        val metersPerDp = (78_271.51696 * cos(Math.toRadians(lat)).coerceAtLeast(0.05)) /
            2.0.pow(safeZoom)
        val heading = headingDegrees.toDouble()
        // Brand proportions from geosweep-lockup-horizontal-dark.svg (dotRadius = 8.0dp):
        // wingBase ~1.44x, notch ~1.94x, tip ~3.56x (partially breaks the 1 mi ring at fit zoom).
        val tip = destinationPoint(lat, lon, 28.5 * metersPerDp, heading)
        val notch = destinationPoint(lat, lon, 15.5 * metersPerDp, heading)
        val wingBase = destinationPoint(lat, lon, 11.5 * metersPerDp, heading)
        val rightWing = destinationPoint(wingBase.first, wingBase.second, 9.0 * metersPerDp, heading + 90.0)
        val leftWing = destinationPoint(wingBase.first, wingBase.second, 9.0 * metersPerDp, heading - 90.0)

        var lon0 = tip.second; val lat0 = tip.first
        var lon1 = rightWing.second; val lat1 = rightWing.first
        var lon2 = notch.second; val lat2 = notch.first
        var lon3 = leftWing.second; val lat3 = leftWing.first
        val hasAntimeridianJump =
            kotlin.math.abs(lon1 - lon0) > 180.0 ||
                kotlin.math.abs(lon2 - lon1) > 180.0 ||
                kotlin.math.abs(lon3 - lon2) > 180.0 ||
                kotlin.math.abs(lon0 - lon3) > 180.0
        if (hasAntimeridianJump) {
            fun unwrap(vLon: Double): Double {
                var u = vLon
                while (u - lon > 180.0) u -= 360.0
                while (u - lon < -180.0) u += 360.0
                return u
            }
            lon0 = unwrap(lon0)
            lon1 = unwrap(lon1)
            lon2 = unwrap(lon2)
            lon3 = unwrap(lon3)
        }

        return buildString(256) {
            append("{\"type\":\"FeatureCollection\",\"features\":[{\"type\":\"Feature\",\"properties\":{},\"geometry\":{\"type\":\"Polygon\",\"coordinates\":[[[")
            append(lon0); append(','); append(lat0); append("],[")
            append(lon1); append(','); append(lat1); append("],[")
            append(lon2); append(','); append(lat2); append("],[")
            append(lon3); append(','); append(lat3); append("],[")
            append(lon0); append(','); append(lat0)
            append("]]]}}]}")
        }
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
        if (kotlin.math.abs(latDeg) >= 90.0 - 1e-9) {
            val isNorthPole = latDeg > 0.0
            val ringLat = if (isNorthPole) {
                (90.0 - Math.toDegrees(angularDist)).coerceIn(-90.0, 90.0)
            } else {
                (-90.0 + Math.toDegrees(angularDist)).coerceIn(-90.0, 90.0)
            }
            val rawLon = if (isNorthPole) lonDeg + 180.0 - bearingDeg else lonDeg + bearingDeg
            val wrappedLon = ((rawLon + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
            return ringLat to wrappedLon
        }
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
