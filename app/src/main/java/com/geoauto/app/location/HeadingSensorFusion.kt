package com.geoauto.app.location

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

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

/**
 * Fuses Android's true-north-corrected rotation vector with GPS course-over-ground.
 * Create one instance per owner and pair start()/stop() with that owner's lifecycle.
 */
class HeadingSensorFusion(context: Context) : SensorEventListener {

    private val sensorManager =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationSensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    private val _heading = MutableStateFlow(HeadingReading())
    val heading: StateFlow<HeadingReading> = _heading.asStateFlow()

    @Volatile
    var mode: HeadingMode = HeadingMode.AUTO
        set(value) {
            field = value
            if (value == HeadingMode.GPS_ONLY) emitLastGpsCourse()
        }

    private var lastLocation: Location? = null
    private var lastGpsCourseTimeMs: Long = 0L
    private var lastGpsCourseDegrees: Float? = null
    private var smoothedHeading: Float = 0f
    private var hasInitialHeading: Boolean = false
    private var compassAccuracyReliable: Boolean = false

    fun start() {
        rotationSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
    }

    fun onLocationUpdate(location: Location) {
        lastLocation = location
        if (location.hasBearing() &&
            location.hasSpeed() &&
            location.speed >= DRIVING_SPEED_THRESHOLD_MPS
        ) {
            lastGpsCourseTimeMs = System.currentTimeMillis()
            lastGpsCourseDegrees = location.bearing
            if (mode != HeadingMode.COMPASS_ONLY) emitGpsCourse(location.bearing)
        } else if (mode == HeadingMode.GPS_ONLY && location.hasBearing()) {
            lastGpsCourseDegrees = location.bearing
            lastGpsCourseTimeMs = System.currentTimeMillis()
            emitGpsCourse(location.bearing)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ROTATION_VECTOR || mode == HeadingMode.GPS_ONLY) return

        if (mode == HeadingMode.AUTO && isGpsCourseFresh()) return

        val rotationMatrix = FloatArray(9)
        val orientationAngles = FloatArray(3)
        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
        SensorManager.getOrientation(rotationMatrix, orientationAngles)

        var azimuthDeg = (Math.toDegrees(orientationAngles[0].toDouble()).toFloat() + 360f) % 360f
        lastLocation?.let { location ->
            val geoField = GeomagneticField(
                location.latitude.toFloat(),
                location.longitude.toFloat(),
                location.altitude.toFloat(),
                System.currentTimeMillis()
            )
            azimuthDeg = (azimuthDeg + geoField.declination + 360f) % 360f
        }

        emitSmoothed(azimuthDeg, "COMPASS")
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        if (sensor?.type == Sensor.TYPE_ROTATION_VECTOR) {
            compassAccuracyReliable = accuracy != SensorManager.SENSOR_STATUS_UNRELIABLE
            _heading.value = _heading.value.copy(isCompassAccuracyReliable = compassAccuracyReliable)
        }
    }

    private fun emitLastGpsCourse() {
        lastGpsCourseDegrees?.let(::emitGpsCourse)
    }

    private fun emitGpsCourse(degrees: Float) {
        emitSmoothed(degrees, "GPS_COURSE")
    }

    private fun isGpsCourseFresh(): Boolean =
        lastGpsCourseTimeMs != 0L &&
            System.currentTimeMillis() - lastGpsCourseTimeMs < GPS_COURSE_FRESHNESS_MS

    private fun emitSmoothed(targetDegrees: Float, source: String) {
        val normalizedTarget = (targetDegrees % 360f + 360f) % 360f
        if (!hasInitialHeading) {
            smoothedHeading = normalizedTarget
            hasInitialHeading = true
        } else {
            smoothedHeading = lerpAngleDegrees(smoothedHeading, normalizedTarget, SMOOTHING_ALPHA)
        }
        _heading.value = HeadingReading(
            trueHeadingDegrees = smoothedHeading,
            source = source,
            isCompassAccuracyReliable = compassAccuracyReliable
        )
    }

    private fun lerpAngleDegrees(current: Float, target: Float, alpha: Float): Float {
        val delta = (target - current + 540f) % 360f - 180f
        if (abs(delta) < 0.4f) return current
        return (current + delta * alpha + 360f) % 360f
    }

    companion object {
        private const val DRIVING_SPEED_THRESHOLD_MPS = 2.0f
        private const val GPS_COURSE_FRESHNESS_MS = 3_000L
        private const val SMOOTHING_ALPHA = 0.25f
    }
}
