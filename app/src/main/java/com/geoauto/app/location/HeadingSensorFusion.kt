package com.geoauto.app.location

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.location.Location
import android.os.SystemClock
import android.view.Display
import android.view.Surface
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs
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
 * explicit [Location.getBearing] / [Location.getSpeed] fields.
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

/**
 * Fuses Android's rotation-vector compass (remapped for screen rotation and upright handheld/dash
 * tilt) with GPS course-over-ground (including displacement-derived bearing fallback).
 * Create one instance per owner and pair start()/stop() with that owner's lifecycle.
 */
class HeadingSensorFusion(context: Context) : SensorEventListener {

    private val appContext = context.applicationContext
    private val sensorManager =
        appContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationSensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)

    private val displayManager =
        appContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager

    private fun currentDisplayRotation(): Int =
        displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0

    private val fusionLock = Any()
    private val fusionState = HeadingFusionState()
    val heading: StateFlow<HeadingReading> = fusionState.heading

    @Volatile
    var mode: HeadingMode = HeadingMode.AUTO
        set(value) {
            synchronized(fusionLock) {
                field = value
                fusionState.setMode(value)
            }
        }

    private var lastLocation: Location? = null
    private var lastLocationElapsedMs: Long = 0L
    private var lastCompassSampleElapsedMs: Long = 0L
    private var cachedDeclinationDeg: Float = 0f
    private var lastDeclinationUpdateMs: Long = 0L

    private val rotationMatrix = FloatArray(9)
    private val screenMatrix = FloatArray(9)
    private val tiltAdjustedMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)

    fun start() {
        synchronized(fusionLock) {
            lastCompassSampleElapsedMs = 0L
        }
        rotationSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
    }

    fun onLocationUpdate(location: Location) {
        synchronized(fusionLock) {
            val nowWallMs = System.currentTimeMillis()
            val nowElapsedMs = SystemClock.elapsedRealtime()
            val sampleElapsedMs = location.elapsedRealtimeNanos.takeIf { it > 0L }
                ?.div(1_000_000L) ?: nowElapsedMs
            val locationAgeMs = nowElapsedMs - sampleElapsedMs
            if (locationAgeMs > MAX_LOCATION_SAMPLE_AGE_MS || locationAgeMs < -FUTURE_SAMPLE_TOLERANCE_MS) return
            val previous = lastLocation
            val previousElapsed = lastLocationElapsedMs
            if (previous != null && sampleElapsedMs <= previousElapsed) return

            if (nowWallMs - lastDeclinationUpdateMs > DECLINATION_CACHE_TTL_MS || previous == null) {
                cachedDeclinationDeg = GeomagneticField(
                    location.latitude.toFloat(),
                    location.longitude.toFloat(),
                    location.altitude.toFloat(),
                    nowWallMs
                ).declination
                lastDeclinationUpdateMs = nowWallMs
            }

            var hasBearing = location.hasBearing()
            var hasSpeed = location.hasSpeed()
            var speedMps = if (hasSpeed) location.speed else 0f
            var bearingDeg = if (hasBearing) location.bearing else 0f

            if ((!hasBearing || !hasSpeed || speedMps < WALKING_MOVEMENT_MPS) && previous != null && previousElapsed > 0L) {
                val derived = deriveCourseFromDisplacement(
                    prevLat = previous.latitude,
                    prevLon = previous.longitude,
                    prevTimeMs = previousElapsed,
                    currLat = location.latitude,
                    currLon = location.longitude,
                    currTimeMs = sampleElapsedMs
                )
                if (derived != null) {
                    if (!hasBearing || speedMps < WALKING_MOVEMENT_MPS) {
                        bearingDeg = derived.bearingDegrees
                        hasBearing = true
                    }
                    if (!hasSpeed || derived.speedMetersPerSecond > speedMps) {
                        speedMps = maxOf(speedMps, derived.speedMetersPerSecond)
                        hasSpeed = true
                    }
                }
            }

            if (previous == null || previous.distanceTo(location) >= 3.0f || nowElapsedMs - previousElapsed >= 4_000L) {
                lastLocation = Location(location)
                lastLocationElapsedMs = sampleElapsedMs
            }

            fusionState.onLocationUpdate(
                hasBearing = hasBearing,
                hasSpeed = hasSpeed,
                speedMetersPerSecond = speedMps,
                bearingDegrees = bearingDeg,
                mode = mode,
                nowMs = nowWallMs - (nowElapsedMs - sampleElapsedMs).coerceAtLeast(0L)
            )
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val sensorType = event.sensor.type
        if (sensorType != Sensor.TYPE_ROTATION_VECTOR &&
            sensorType != Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR
        ) {
            return
        }

        val displayRotation = currentDisplayRotation()
        synchronized(fusionLock) {
            val currentMode = mode
            if (currentMode == HeadingMode.GPS_ONLY) {
                return
            }

            val nowElapsedMs = event.timestamp.takeIf { it > 0L }?.div(1_000_000L)
                ?: SystemClock.elapsedRealtime()
            if (lastCompassSampleElapsedMs != 0L &&
                (nowElapsedMs <= lastCompassSampleElapsedMs ||
                    nowElapsedMs - lastCompassSampleElapsedMs < MIN_SENSOR_INTERVAL_MS)
            ) {
                return
            }
            val nowWallMs = System.currentTimeMillis()
            val sampleAgeMs = SystemClock.elapsedRealtime() - nowElapsedMs
            if (sampleAgeMs > MAX_SENSOR_SAMPLE_AGE_MS || sampleAgeMs < -FUTURE_SAMPLE_TOLERANCE_MS ||
                !fusionState.shouldProcessCompass(currentMode, nowWallMs - sampleAgeMs)
            ) return
            lastCompassSampleElapsedMs = nowElapsedMs

            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)

            // 1. Remap hardware axes to current display rotation (portrait / landscape / reverse).
            val (axisX, axisY) = when (displayRotation) {
                Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
                Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
                Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
                else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
            }
            SensorManager.remapCoordinateSystem(rotationMatrix, axisX, axisY, screenMatrix)

            // 2. Compensate for steep upright pitch (> ~45 deg, e.g. handheld viewing or dash mount)
            // so the heading tracks the forward camera/user line-of-sight instead of flipping 180 deg.
            val pitchUpComponent = screenMatrix[7]
            val finalMatrix = when {
                pitchUpComponent > UPRIGHT_TILT_SIN_THRESHOLD -> {
                    SensorManager.remapCoordinateSystem(
                        screenMatrix,
                        SensorManager.AXIS_X,
                        SensorManager.AXIS_Z,
                        tiltAdjustedMatrix
                    )
                    tiltAdjustedMatrix
                }
                pitchUpComponent < -UPRIGHT_TILT_SIN_THRESHOLD -> {
                    SensorManager.remapCoordinateSystem(
                        screenMatrix,
                        SensorManager.AXIS_X,
                        SensorManager.AXIS_MINUS_Z,
                        tiltAdjustedMatrix
                    )
                    tiltAdjustedMatrix
                }
                else -> screenMatrix
            }

            SensorManager.getOrientation(finalMatrix, orientationAngles)
            val magneticAzimuthDeg = (Math.toDegrees(orientationAngles[0].toDouble()).toFloat() + 360f) % 360f
            val trueAzimuthDeg = applyMagneticDeclination(magneticAzimuthDeg, cachedDeclinationDeg)

            fusionState.onCompassHeading(trueAzimuthDeg)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        if (sensor?.type == Sensor.TYPE_ROTATION_VECTOR ||
            sensor?.type == Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR
        ) {
            fusionState.onCompassAccuracyChanged(
                accuracy != SensorManager.SENSOR_STATUS_UNRELIABLE
            )
        }
    }

    private companion object {
        const val MIN_SENSOR_INTERVAL_MS = 45L
        const val MAX_SENSOR_SAMPLE_AGE_MS = 5_000L
        const val MAX_LOCATION_SAMPLE_AGE_MS = 30_000L
        const val FUTURE_SAMPLE_TOLERANCE_MS = 2_000L
        const val DECLINATION_CACHE_TTL_MS = 60_000L
        const val UPRIGHT_TILT_SIN_THRESHOLD = 0.707f
        const val WALKING_MOVEMENT_MPS = 1.4f
        const val MIN_DERIVED_COURSE_SPEED_MPS = 2.05f
    }
}
