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

data class HeadingReading(
    val trueHeadingDegrees: Float = 0f,
    val source: String = "COMPASS" // "COMPASS" or "GPS_COURSE"
)

/**
 * Fuses Android Rotation Vector compass orientation (adjusted to True North via GeomagneticField)
 * with GPS course-over-ground when traveling >= 2.0 m/s (~4.5 mph).
 */
class HeadingSensorFusion(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    private val _heading = MutableStateFlow(HeadingReading())
    val heading: StateFlow<HeadingReading> = _heading.asStateFlow()

    private var lastLocation: Location? = null
    private var lastGpsCourseTimeMs: Long = 0L
    private var smoothedHeading: Float = 0f
    private var hasInitialHeading: Boolean = false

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
        if (location.hasBearing() && location.hasSpeed() && location.speed >= DRIVING_SPEED_THRESHOLD_MPS) {
            lastGpsCourseTimeMs = System.currentTimeMillis()
            emitSmoothed(targetDegrees = location.bearing, source = "GPS_COURSE")
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return

        // If actively driving within the last 3 seconds, prefer interference-free GPS travel course
        val recentlyDriving = (System.currentTimeMillis() - lastGpsCourseTimeMs) < 3000L
        if (recentlyDriving) return

        val rotationMatrix = FloatArray(9)
        val orientationAngles = FloatArray(3)
        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
        SensorManager.getOrientation(rotationMatrix, orientationAngles)

        var azimuthDeg = Math.toDegrees(orientationAngles[0].toDouble()).toFloat()
        azimuthDeg = (azimuthDeg + 360f) % 360f

        // Apply magnetic declination so compass azimuth aligns with True North on the map
        val loc = lastLocation
        if (loc != null) {
            val geoField = GeomagneticField(
                loc.latitude.toFloat(),
                loc.longitude.toFloat(),
                loc.altitude.toFloat(),
                System.currentTimeMillis()
            )
            azimuthDeg = (azimuthDeg + geoField.declination + 360f) % 360f
        }

        emitSmoothed(targetDegrees = azimuthDeg, source = "COMPASS")
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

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
            source = source
        )
    }

    private fun lerpAngleDegrees(current: Float, target: Float, alpha: Float): Float {
        var delta = (target - current + 540f) % 360f - 180f
        if (abs(delta) < 0.4f) return current
        return (current + delta * alpha + 360f) % 360f
    }

    companion object {
        private const val DRIVING_SPEED_THRESHOLD_MPS = 2.0f // ~4.5 mph
        private const val SMOOTHING_ALPHA = 0.25f
    }
}
