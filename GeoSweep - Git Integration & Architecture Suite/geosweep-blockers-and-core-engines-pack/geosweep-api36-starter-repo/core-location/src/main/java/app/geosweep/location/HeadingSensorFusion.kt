package app.geosweep.location

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import app.geosweep.ogc.AntimeridianRingSplitter
import app.geosweep.ogc.LonLat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class HeadingMode {
    AUTO,
    COMPASS_ONLY,
    GPS_COURSE_ONLY,
    NORTH_UP,
}

data class FusedHeadingState(
    val bearingDeg: Float = 0f,
    val speedMps: Float = 0f,
    val source: String = "NORTH_UP",
)

/**
 * F-19 & G-09:
 * Fuses Android TYPE_ROTATION_VECTOR with GPS course-over-ground.
 * Enforces stationary bearing lock (< 2.0 m/s) in GPS mode to prevent map spin at red lights.
 */
class HeadingSensorFusion(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationVector = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)

    private var mode: HeadingMode = HeadingMode.AUTO
    private var lastCompassAzimuthDeg: Float = 0f
    private var lastGpsBearingDeg: Float = 0f
    private var lastSpeedMps: Float = 0f

    private val _heading = MutableStateFlow(FusedHeadingState())
    val heading: StateFlow<FusedHeadingState> = _heading.asStateFlow()

    fun setHeadingMode(newMode: HeadingMode) {
        mode = newMode
        recompute()
    }

    fun start() {
        rotationVector?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
    }

    fun onGpsFix(speedMps: Float, bearingDeg: Float?) {
        lastSpeedMps = speedMps
        // F-19: Only update GPS course when moving >= 2.0 m/s (stationary bearing lock)
        if (speedMps >= STATIONARY_SPEED_LOCK_MPS && bearingDeg != null && bearingDeg.isFinite()) {
            lastGpsBearingDeg = normalizeDegrees(bearingDeg)
        }
        recompute()
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return
        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
        SensorManager.getOrientation(rotationMatrix, orientationAngles)
        val azimuthDeg = Math.toDegrees(orientationAngles[0].toDouble()).toFloat()
        lastCompassAzimuthDeg = normalizeDegrees(azimuthDeg)
        recompute()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun recompute() {
        val next = when (mode) {
            HeadingMode.NORTH_UP -> FusedHeadingState(0f, lastSpeedMps, "NORTH_UP")
            HeadingMode.COMPASS_ONLY -> FusedHeadingState(lastCompassAzimuthDeg, lastSpeedMps, "COMPASS")
            HeadingMode.GPS_COURSE_ONLY -> FusedHeadingState(lastGpsBearingDeg, lastSpeedMps, "GPS_LOCKED")
            HeadingMode.AUTO -> {
                if (lastSpeedMps >= STATIONARY_SPEED_LOCK_MPS) {
                    FusedHeadingState(lastGpsBearingDeg, lastSpeedMps, "GPS_COURSE")
                } else {
                    FusedHeadingState(lastCompassAzimuthDeg, lastSpeedMps, "COMPASS")
                }
            }
        }
        _heading.value = next
    }

    private fun normalizeDegrees(deg: Float): Float = ((deg % 360f) + 360f) % 360f

    companion object {
        const val STATIONARY_SPEED_LOCK_MPS = 2.0f
    }
}

/**
 * S-13: Generates WGS84 geodesic 1.0, 2.5, and 5.0 mile range rings split cleanly across +/-180 deg.
 */
object RangeRingGeometryBuilder {
    private const val EARTH_RADIUS_METERS = 6_371_008.8
    private const val METERS_PER_MILE = 1609.344
    val DEFAULT_RADII_MILES = listOf(1.0, 2.5, 5.0)

    fun buildRingSegments(
        centerLat: Double,
        centerLon: Double,
        radiusMiles: Double,
        vertexCount: Int = 72,
    ): List<List<LonLat>> {
        val angularDistance = (radiusMiles * METERS_PER_MILE) / EARTH_RADIUS_METERS
        val lat1 = Math.toRadians(centerLat)
        val lon1 = Math.toRadians(centerLon)

        val ring = ArrayList<LonLat>(vertexCount + 1)
        for (i in 0..vertexCount) {
            val bearing = 2.0 * Math.PI * i / vertexCount
            val sinLat2 = sin(lat1) * cos(angularDistance) +
                cos(lat1) * sin(angularDistance) * cos(bearing)
            val lat2 = asin(sinLat2.coerceIn(-1.0, 1.0))
            val y = sin(bearing) * sin(angularDistance) * cos(lat1)
            val x = cos(angularDistance) - sin(lat1) * sin(lat2)
            val lon2 = lon1 + atan2(y, x)
            val lonDeg = ((Math.toDegrees(lon2) + 540.0) % 360.0) - 180.0
            ring.add(LonLat(lon = lonDeg, lat = Math.toDegrees(lat2)))
        }
        return AntimeridianRingSplitter.splitAtAntimeridian(ring)
    }
}

/**
 * D-02: Regular class instantiated ONCE PER MAP SURFACE (never a Kotlin `object` singleton),
 * preventing Phone and Android Auto from skipping each other's 25 m ring redraw threshold.
 */
class LocationAndRangeOverlayManager(
    private val minRedrawDistanceMeters: Float = 25f,
) {
    private var lastRingCenterLat: Double = Double.NaN
    private var lastRingCenterLon: Double = Double.NaN

    fun shouldRebuildRings(lat: Double, lon: Double): Boolean {
        if (!lastRingCenterLat.isFinite() || !lastRingCenterLon.isFinite()) return true
        val moved = haversineMeters(lastRingCenterLat, lastRingCenterLon, lat, lon)
        return moved >= minRedrawDistanceMeters
    }

    fun buildRingsIfMoved(lat: Double, lon: Double): Map<Double, List<List<LonLat>>>? {
        if (!shouldRebuildRings(lat, lon)) return null
        lastRingCenterLat = lat
        lastRingCenterLon = lon
        return RangeRingGeometryBuilder.DEFAULT_RADII_MILES.associateWith { miles ->
            RangeRingGeometryBuilder.buildRingSegments(lat, lon, miles)
        }
    }

    fun reset() {
        lastRingCenterLat = Double.NaN
        lastRingCenterLon = Double.NaN
    }

    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return (6_371_008.8 * c).toFloat()
    }
}
