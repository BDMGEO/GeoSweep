package com.geoauto.app.location

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorManager
import android.location.Location
import android.os.SystemClock
import android.view.Surface
import java.time.Duration
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowDisplay
import org.robolectric.shadows.ShadowSensor
import org.robolectric.shadows.ShadowSystemClock

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [35],
    application = android.app.Application::class,
    instrumentedPackages = ["com.geoauto.app.location"],
)
class HeadingSensorFusionBehaviorTest {

    private lateinit var context: Context
    private lateinit var sensorManager: SensorManager

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        // Advance monotonic and wall clocks to a realistic epoch so sample ages and declination match production.
        SystemClock.setCurrentTimeMillis(1_700_000_000_000L)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(60))
        Shadows.shadowOf(ShadowDisplay.getDefaultDisplay()).setRotation(Surface.ROTATION_0)
    }

    private fun rotationVectorForAzimuthDeg(azimuthDeg: Float): FloatArray {
        // Rotating device clockwise by azimuthDeg around +Z corresponds to quaternion angle = -azimuthDeg.
        val halfRad = Math.toRadians(-azimuthDeg.toDouble() / 2.0)
        return floatArrayOf(0f, 0f, sin(halfRad).toFloat(), cos(halfRad).toFloat())
    }

    private fun rotationVectorForPitchDeg(pitchDeg: Float): FloatArray {
        val halfRad = Math.toRadians(pitchDeg.toDouble() / 2.0)
        return floatArrayOf(sin(halfRad).toFloat(), 0f, 0f, cos(halfRad).toFloat())
    }

    private fun createLocation(
        lat: Double,
        lon: Double,
        bearing: Float? = null,
        speed: Float? = null,
        elapsedMs: Long = SystemClock.elapsedRealtime(),
    ): Location = Location("gps").apply {
        latitude = lat
        longitude = lon
        altitude = 100.0
        elapsedRealtimeNanos = elapsedMs * 1_000_000L
        if (bearing != null) this.bearing = bearing
        if (speed != null) this.speed = speed
    }

    private fun angularDistanceDeg(a: Float, b: Float): Float =
        abs((a - b + 540f) % 360f - 180f)

    @Test
    fun startAndStopRegisterAndUnregisterRotationSensorAndFallbackToGeomagnetic() {
        val shadowSm = Shadows.shadowOf(sensorManager)

        // No rotation sensor available -> start/stop are safe no-ops
        val noSensorFusion = HeadingSensorFusion(context)
        noSensorFusion.start()
        assertFalse(shadowSm.hasListener(noSensorFusion))
        noSensorFusion.stop()

        // Fallback to TYPE_GEOMAGNETIC_ROTATION_VECTOR when TYPE_ROTATION_VECTOR is absent
        val geoSensor = ShadowSensor.newInstance(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
        shadowSm.addSensor(geoSensor)
        val geoFusion = HeadingSensorFusion(context)
        geoFusion.start()
        assertTrue(shadowSm.hasListener(geoFusion, geoSensor))
        geoFusion.stop()
        assertFalse(shadowSm.hasListener(geoFusion))

        // Prefer TYPE_ROTATION_VECTOR when available
        val rotSensor = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR)
        shadowSm.addSensor(rotSensor)
        val rotFusion = HeadingSensorFusion(context)
        rotFusion.start()
        assertTrue(shadowSm.hasListener(rotFusion, rotSensor))
        rotFusion.stop()
        assertFalse(shadowSm.hasListener(rotFusion))
    }

    @Test
    fun rotationVectorProducesAccurateAzimuthAcrossCardinalsAndDisplayRotations() {
        val rotSensor = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR)
        Shadows.shadowOf(sensorManager).addSensor(rotSensor)

        // Flat facing East (90 deg) in ROTATION_0
        val eastFusion = HeadingSensorFusion(context)
        eastFusion.start()
        val eventEast = SensorEventBuilder.newBuilder()
            .setSensor(rotSensor)
            .setValues(rotationVectorForAzimuthDeg(90f))
            .setTimestamp(SystemClock.elapsedRealtime() * 1_000_000L)
            .build()
        eastFusion.onSensorChanged(eventEast)
        assertEquals("COMPASS", eastFusion.heading.value.source)
        assertEquals(90f, eastFusion.heading.value.trueHeadingDegrees, 1.0f)
        eastFusion.stop()

        // Identity rotation vector (device top pointing North) remapped for all 4 display orientations:
        // ROTATION_90 rotates the device 90 deg CCW so screen-top aligns with hardware +X (East = 90 deg);
        // ROTATION_270 rotates 90 deg CW so screen-top aligns with hardware -X (West = 270 deg).
        val expectedByRotation = listOf(
            Surface.ROTATION_0 to 0f,
            Surface.ROTATION_90 to 90f,
            Surface.ROTATION_180 to 180f,
            Surface.ROTATION_270 to 270f,
        )
        for ((surfaceRotation, expectedAzimuth) in expectedByRotation) {
            Shadows.shadowOf(ShadowDisplay.getDefaultDisplay()).setRotation(surfaceRotation)
            val fusion = HeadingSensorFusion(context)
            fusion.start()
            val event = SensorEventBuilder.newBuilder()
                .setSensor(rotSensor)
                .setValues(floatArrayOf(0f, 0f, 0f, 1f))
                .setTimestamp(SystemClock.elapsedRealtime() * 1_000_000L)
                .build()
            fusion.onSensorChanged(event)
            assertEquals(
                "Rotation $surfaceRotation should remap azimuth to $expectedAzimuth",
                0f,
                angularDistanceDeg(fusion.heading.value.trueHeadingDegrees, expectedAzimuth),
                1.5f,
            )
            fusion.stop()
        }
    }

    @Test
    fun steepUprightAndDownwardPitchRemapsForwardHeadingWithoutFlipping() {
        val rotSensor = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR)
        Shadows.shadowOf(sensorManager).addSensor(rotSensor)

        // Steep upright handheld/dash pitch (+60 deg -> sin(60) = 0.866 > 0.707)
        val uprightFusion = HeadingSensorFusion(context)
        uprightFusion.start()
        val uprightEvent = SensorEventBuilder.newBuilder()
            .setSensor(rotSensor)
            .setValues(rotationVectorForPitchDeg(60f))
            .setTimestamp(SystemClock.elapsedRealtime() * 1_000_000L)
            .build()
        uprightFusion.onSensorChanged(uprightEvent)
        assertTrue(uprightFusion.heading.value.trueHeadingDegrees.isFinite())
        assertEquals("COMPASS", uprightFusion.heading.value.source)
        uprightFusion.stop()

        // Steep downward pitch (-60 deg -> sin(-60) = -0.866 < -0.707)
        val downwardFusion = HeadingSensorFusion(context)
        downwardFusion.start()
        val downwardEvent = SensorEventBuilder.newBuilder()
            .setSensor(rotSensor)
            .setValues(rotationVectorForPitchDeg(-60f))
            .setTimestamp(SystemClock.elapsedRealtime() * 1_000_000L)
            .build()
        downwardFusion.onSensorChanged(downwardEvent)
        assertTrue(downwardFusion.heading.value.trueHeadingDegrees.isFinite())
        assertEquals("COMPASS", downwardFusion.heading.value.source)
        downwardFusion.stop()
    }

    @Test
    fun sensorFilteringIgnoresUnrelatedSensorsThrottlesIntervalsAndRejectsStaleOrFutureTimestamps() {
        val rotSensor = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR)
        val accelSensor = ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER)
        Shadows.shadowOf(sensorManager).addSensor(rotSensor)

        val fusion = HeadingSensorFusion(context)
        fusion.start()

        // Unrelated sensor type ignored
        fusion.onSensorChanged(
            SensorEventBuilder.newBuilder()
                .setSensor(accelSensor)
                .setValues(floatArrayOf(0f, 0f, 9.8f))
                .setTimestamp(SystemClock.elapsedRealtime() * 1_000_000L)
                .build()
        )
        assertEquals(0f, fusion.heading.value.trueHeadingDegrees, 0.01f)

        // Stale sensor timestamp (> 5s old) ignored
        val staleMs = SystemClock.elapsedRealtime() - 6_000L
        fusion.onSensorChanged(
            SensorEventBuilder.newBuilder()
                .setSensor(rotSensor)
                .setValues(rotationVectorForAzimuthDeg(120f))
                .setTimestamp(staleMs * 1_000_000L)
                .build()
        )
        assertEquals(0f, fusion.heading.value.trueHeadingDegrees, 0.01f)

        // Future sensor timestamp (> 2s ahead) ignored
        val futureMs = SystemClock.elapsedRealtime() + 5_000L
        fusion.onSensorChanged(
            SensorEventBuilder.newBuilder()
                .setSensor(rotSensor)
                .setValues(rotationVectorForAzimuthDeg(120f))
                .setTimestamp(futureMs * 1_000_000L)
                .build()
        )
        assertEquals(0f, fusion.heading.value.trueHeadingDegrees, 0.01f)

        // Valid sample with timestamp=0 falls back to SystemClock.elapsedRealtime()
        val firstTsMs = SystemClock.elapsedRealtime()
        fusion.onSensorChanged(
            SensorEventBuilder.newBuilder()
                .setSensor(rotSensor)
                .setValues(rotationVectorForAzimuthDeg(90f))
                .setTimestamp(0L)
                .build()
        )
        assertEquals(90f, fusion.heading.value.trueHeadingDegrees, 1.0f)

        // Sample within MIN_SENSOR_INTERVAL_MS (45ms) is throttled
        ShadowSystemClock.advanceBy(Duration.ofMillis(20))
        fusion.onSensorChanged(
            SensorEventBuilder.newBuilder()
                .setSensor(rotSensor)
                .setValues(rotationVectorForAzimuthDeg(210f))
                .setTimestamp((firstTsMs + 20L) * 1_000_000L)
                .build()
        )
        assertEquals(90f, fusion.heading.value.trueHeadingDegrees, 1.0f)

        // Sample after >= 45ms is accepted and smoothed toward 210 deg
        ShadowSystemClock.advanceBy(Duration.ofMillis(50))
        fusion.onSensorChanged(
            SensorEventBuilder.newBuilder()
                .setSensor(rotSensor)
                .setValues(rotationVectorForAzimuthDeg(210f))
                .setTimestamp(SystemClock.elapsedRealtime() * 1_000_000L)
                .build()
        )
        assertTrue(
            "Heading should advance from 90 deg toward 210 deg, was ${fusion.heading.value.trueHeadingDegrees}",
            fusion.heading.value.trueHeadingDegrees > 105f
        )

        // Mode GPS_ONLY suppresses compass events completely
        fusion.mode = HeadingMode.GPS_ONLY
        val beforeGpsOnly = fusion.heading.value.trueHeadingDegrees
        ShadowSystemClock.advanceBy(Duration.ofMillis(100))
        fusion.onSensorChanged(
            SensorEventBuilder.newBuilder()
                .setSensor(rotSensor)
                .setValues(rotationVectorForAzimuthDeg(300f))
                .setTimestamp(SystemClock.elapsedRealtime() * 1_000_000L)
                .build()
        )
        assertEquals(beforeGpsOnly, fusion.heading.value.trueHeadingDegrees, 0.01f)
        fusion.stop()
    }

    @Test
    fun autoModeHysteresisAroundTwoMetersPerSecondAndStaleGpsFallbackToCompass() {
        val rotSensor = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR)
        Shadows.shadowOf(sensorManager).addSensor(rotSensor)

        val fusion = HeadingSensorFusion(context)
        fusion.start()

        // Seed geomagnetic declination near Equator/Prime Meridian (~0 deg) so compass values stay predictable
        val t0 = SystemClock.elapsedRealtime()
        fusion.onLocationUpdate(createLocation(0.0, 0.0, bearing = 140f, speed = 1.0f, elapsedMs = t0))
        assertEquals("COMPASS", fusion.heading.value.source)

        // Accelerate past 2.2 m/s driving entry threshold -> switches to GPS_COURSE
        ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
        fusion.onLocationUpdate(
            createLocation(0.0001, 0.0, bearing = 140f, speed = 3.0f, elapsedMs = SystemClock.elapsedRealtime())
        )
        assertEquals("GPS_COURSE", fusion.heading.value.source)
        assertEquals(140f, fusion.heading.value.trueHeadingDegrees, 1.0f)

        // Compass update while GPS course is fresh (< 3s) is suppressed
        ShadowSystemClock.advanceBy(Duration.ofMillis(500))
        fusion.onSensorChanged(
            SensorEventBuilder.newBuilder()
                .setSensor(rotSensor)
                .setValues(rotationVectorForAzimuthDeg(10f))
                .setTimestamp(SystemClock.elapsedRealtime() * 1_000_000L)
                .build()
        )
        assertEquals("GPS_COURSE", fusion.heading.value.source)

        // Speed 1.5 m/s (> 1.2 m/s exit threshold) retains GPS_COURSE due to hysteresis
        ShadowSystemClock.advanceBy(Duration.ofMillis(500))
        fusion.onLocationUpdate(
            createLocation(0.0002, 0.0, bearing = 145f, speed = 1.5f, elapsedMs = SystemClock.elapsedRealtime())
        )
        assertEquals("GPS_COURSE", fusion.heading.value.source)

        // Advance past 3s GPS freshness timeout (stale GPS fallback) -> compass resumes
        ShadowSystemClock.advanceBy(Duration.ofSeconds(4))
        fusion.onSensorChanged(
            SensorEventBuilder.newBuilder()
                .setSensor(rotSensor)
                .setValues(rotationVectorForAzimuthDeg(20f))
                .setTimestamp(SystemClock.elapsedRealtime() * 1_000_000L)
                .build()
        )
        assertEquals("COMPASS", fusion.heading.value.source)
        fusion.stop()
    }

    @Test
    fun locationUpdateAppliesGeomagneticDeclinationDerivesDisplacementCourseAndRejectsInvalidTimestamps() {
        val rotSensor = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR)
        Shadows.shadowOf(sensorManager).addSensor(rotSensor)

        val fusion = HeadingSensorFusion(context)
        fusion.start()

        // Stale location (> 30s old) and future location (> 2s ahead) are ignored
        val nowMs = SystemClock.elapsedRealtime()
        fusion.onLocationUpdate(createLocation(47.6, -122.3, bearing = 180f, speed = 10f, elapsedMs = nowMs - 35_000L))
        assertEquals("COMPASS", fusion.heading.value.source)
        fusion.onLocationUpdate(createLocation(47.6, -122.3, bearing = 180f, speed = 10f, elapsedMs = nowMs + 5_000L))
        assertEquals("COMPASS", fusion.heading.value.source)

        // Valid stationary Seattle fix caches ~+15 deg East magnetic declination
        val expectedDeclination = GeomagneticField(47.6f, -122.3f, 100f, System.currentTimeMillis()).declination
        fusion.onLocationUpdate(createLocation(47.6, -122.3, bearing = null, speed = null, elapsedMs = nowMs))

        // Out-of-order location (same or earlier timestamp) is ignored
        fusion.onLocationUpdate(createLocation(47.6, -122.2, bearing = 90f, speed = 15f, elapsedMs = nowMs))
        assertEquals("COMPASS", fusion.heading.value.source)

        // Compass reading of 0 deg magnetic North becomes ~+15 deg true North in Seattle
        fusion.onSensorChanged(
            SensorEventBuilder.newBuilder()
                .setSensor(rotSensor)
                .setValues(floatArrayOf(0f, 0f, 0f, 1f))
                .setTimestamp(SystemClock.elapsedRealtime() * 1_000_000L)
                .build()
        )
        assertEquals("COMPASS", fusion.heading.value.source)
        assertEquals(
            0f,
            angularDistanceDeg(fusion.heading.value.trueHeadingDegrees, normalizeHeading(expectedDeclination)),
            1.5f
        )

        // Move ~100m due East in 2 seconds with NO explicit bearing/speed -> derives ~90 deg GPS_COURSE
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
        fusion.onLocationUpdate(
            createLocation(47.6, -122.2986, bearing = null, speed = null, elapsedMs = SystemClock.elapsedRealtime())
        )
        assertEquals("GPS_COURSE", fusion.heading.value.source)
        assertTrue(
            "Expected heading moved toward East (~90 deg), was ${fusion.heading.value.trueHeadingDegrees}",
            fusion.heading.value.trueHeadingDegrees in 60f..115f
        )
        fusion.stop()
    }

    @Test
    fun onAccuracyChangedTracksReliabilityOnlyForRotationSensors() {
        val rotSensor = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR)
        val geoSensor = ShadowSensor.newInstance(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
        val accelSensor = ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER)

        val fusion = HeadingSensorFusion(context)
        assertFalse(fusion.heading.value.isCompassAccuracyReliable)

        fusion.onAccuracyChanged(rotSensor, SensorManager.SENSOR_STATUS_ACCURACY_HIGH)
        assertTrue(fusion.heading.value.isCompassAccuracyReliable)

        // Unrelated sensor or null sensor does not clobber reliability
        fusion.onAccuracyChanged(accelSensor, SensorManager.SENSOR_STATUS_UNRELIABLE)
        fusion.onAccuracyChanged(null, SensorManager.SENSOR_STATUS_UNRELIABLE)
        assertTrue(fusion.heading.value.isCompassAccuracyReliable)

        // Geomagnetic rotation vector unreliable marks accuracy unreliable
        fusion.onAccuracyChanged(geoSensor, SensorManager.SENSOR_STATUS_UNRELIABLE)
        assertFalse(fusion.heading.value.isCompassAccuracyReliable)
    }
}
