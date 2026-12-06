package com.geoauto.app.location

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import kotlinx.coroutines.flow.StateFlow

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

    private val fusionState = HeadingFusionState()
    val heading: StateFlow<HeadingReading> = fusionState.heading

    @Volatile
    var mode: HeadingMode = HeadingMode.AUTO
        set(value) {
            field = value
            fusionState.setMode(value)
        }

    private var lastLocation: Location? = null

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
        fusionState.onLocationUpdate(
            hasBearing = location.hasBearing(),
            hasSpeed = location.hasSpeed(),
            speedMetersPerSecond = location.speed,
            bearingDegrees = location.bearing,
            mode = mode,
            nowMs = System.currentTimeMillis()
        )
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ROTATION_VECTOR || mode == HeadingMode.GPS_ONLY) return

        if (!fusionState.shouldProcessCompass(mode, System.currentTimeMillis())) return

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

        fusionState.onCompassHeading(azimuthDeg)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        if (sensor?.type == Sensor.TYPE_ROTATION_VECTOR) {
            fusionState.onCompassAccuracyChanged(
                accuracy != SensorManager.SENSOR_STATUS_UNRELIABLE
            )
        }
    }
}
