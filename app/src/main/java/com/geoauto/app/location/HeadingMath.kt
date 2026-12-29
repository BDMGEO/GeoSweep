package com.geoauto.app.location

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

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
    if (!prevLat.isFinite() || !prevLon.isFinite() || !currLat.isFinite() || !currLon.isFinite()) {
        return null
    }
    if (prevLat !in -90.0..90.0 || currLat !in -90.0..90.0 ||
        prevLon !in -180.0..180.0 || currLon !in -180.0..180.0 ||
        currTimeMs <= prevTimeMs || !minDisplacementMeters.isFinite() || minDisplacementMeters < 0f
    ) return null
    val earthRadiusM = 6_371_008.8
    val lat1 = Math.toRadians(prevLat)
    val lat2 = Math.toRadians(currLat)
    val dLat = lat2 - lat1
    val dLon = Math.toRadians(currLon - prevLon)
    val a = sin(dLat / 2.0) * sin(dLat / 2.0) +
        cos(lat1) * cos(lat2) * sin(dLon / 2.0) * sin(dLon / 2.0)
    val distanceM = (2.0 * earthRadiusM * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))).toFloat()
    if (distanceM < minDisplacementMeters) return null

    val y = sin(dLon) * cos(lat2)
    val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
    val bearingDeg = ((Math.toDegrees(atan2(y, x)) + 360.0) % 360.0).toFloat()
    val dtSec = ((currTimeMs - prevTimeMs).coerceIn(250L, 15_000L)) / 1_000f
    val impliedSpeedMps = distanceM / dtSec
    return DerivedCourse(
        bearingDegrees = bearingDeg,
        speedMetersPerSecond = impliedSpeedMps
    )
}

internal fun applyMagneticDeclination(magneticAzimuthDeg: Float, declinationDeg: Float): Float =
    ((magneticAzimuthDeg + declinationDeg) % 360f + 360f) % 360f
