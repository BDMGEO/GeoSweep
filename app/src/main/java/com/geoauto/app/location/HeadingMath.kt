package com.geoauto.app.location

import com.geoauto.app.geo.GeoPoint
import com.geoauto.app.geo.WebMercator
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

enum class HeadingMode {
    AUTO,
    GPS_ONLY,
    COMPASS_ONLY
}

data class HeadingReading(
    val trueHeadingDegrees: Float = 0f,
    val source: String = "COMPASS",
    val isCompassAccuracyReliable: Boolean = false
)

internal data class DerivedCourse(
    val bearingDegrees: Float,
    val speedMetersPerSecond: Float
)

/**
 * Computes initial great-circle bearing [0, 360) and speed between two consecutive fixes so that
 * movement direction is tracked accurately even when the GNSS provider or simulated route omits
 * explicit bearing/speed fields.
 */
internal fun deriveCourseFromDisplacement(
    prevLat: Double,
    prevLon: Double,
    prevTimeMs: Long,
    currLat: Double,
    currLon: Double,
    currTimeMs: Long,
    minDisplacementMeters: Float = 4.0f
): DerivedCourse? {
    if (!GeoPoint.inBounds(prevLat, prevLon) || !GeoPoint.inBounds(currLat, currLon) ||
        currTimeMs <= prevTimeMs || !minDisplacementMeters.isFinite() || minDisplacementMeters < 0f
    ) return null
    val distanceM = WebMercator.haversineMeters(
        prevLat, prevLon, currLat, currLon, WebMercator.MEAN_EARTH_RADIUS_METERS
    ).toFloat()
    if (distanceM < minDisplacementMeters) return null

    val lat1 = Math.toRadians(prevLat)
    val lat2 = Math.toRadians(currLat)
    val dLon = Math.toRadians(currLon - prevLon)

    val y = sin(dLon) * cos(lat2)
    val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
    val bearingDeg = normalizeHeading(Math.toDegrees(atan2(y, x)).toFloat())
    val dtSec = ((currTimeMs - prevTimeMs).coerceIn(250L, 15_000L)) / 1_000f
    val impliedSpeedMps = distanceM / dtSec
    return DerivedCourse(
        bearingDegrees = bearingDeg,
        speedMetersPerSecond = impliedSpeedMps
    )
}

internal fun normalizeHeading(degrees: Float): Float {
    val wrapped = degrees.mod(360f)
    // Tiny negative angles can round to exactly 360 in single precision.
    return if (wrapped == 360f || wrapped == 0f) 0f else wrapped
}

internal fun applyMagneticDeclination(magneticAzimuthDeg: Float, declinationDeg: Float): Float =
    normalizeHeading(magneticAzimuthDeg + declinationDeg)
