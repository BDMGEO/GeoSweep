package com.geoauto.app.location

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.location.Location
import android.os.Looper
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
import org.robolectric.shadows.ShadowDisplayManager
import org.robolectric.shadows.ShadowSensor
import org.robolectric.shadows.ShadowSystemClock

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [35],
    application = android.app.Application::class,
    instrumentedPackages = ["com.geoauto.app.location"],
)
class HeadingSensorFusionCoverageTest {

    private lateinit var context: Context
    private lateinit var sensorManager: SensorManager

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        SystemClock.setCurrentTimeMillis(1_700_000_000_000L)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(60))
        Shadows.shadowOf(ShadowDisplay.getDefaultDisplay()).setRotation(Surface.ROTATION_0)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun rotationVectorForAzimuthDeg(azimuthDeg: Float): FloatArray {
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
    fun startAndStopHandleMissingGeomagneticAndRotationVectorSensors() {
        val shadowSm = Shadows.shadowOf(sensorManager)

        val noSensorFusion = HeadingSensorFusion(context)
        noSensorFusion.start()
        assertFalse(shadowSm.hasListener(noSensorFusion))
        noSensorFusion.stop()

        val geoSensor = ShadowSensor.newInstance(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
        shadowSm.addSensor(geoSensor)
        val geoFusion = HeadingSensorFusion(context)
        geoFusion.start()
        assertTrue(shadowSm.hasListener(geoFusion, geoSensor))
        geoFusion.stop()
        assertFalse(shadowSm.hasListener(geoFusion))

        val rotSensor = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR)
        shadowSm.addSensor(rotSensor)
        val rotFusion = HeadingSensorFusion(context)
        rotFusion.start()
        assertTrue(shadowSm.hasListener(rotFusion, rotSensor))
        rotFusion.stop()
        assertFalse(shadowSm.hasListener(rotFusion))
    }

    @Test
    fun displayListenerUpdatesRotationOnlyForDefaultDisplayAndIgnoresOtherDisplays() {
        val rotSensor = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR)
        Shadows.shadowOf(sensorManager).addSensor(rotSensor)
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager

        val fusion = HeadingSensorFusion(context)
        fusion.start()

        val secondaryId = ShadowDisplayManager.addDisplay("w400dp-h800dp")
        try {
            val secondaryDisplay = displayManager.getDisplay(secondaryId)!!
            Shadows.shadowOf(secondaryDisplay).setRotation(Surface.ROTATION_90)
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            fusion.onSensorChanged(
                SensorEventBuilder.newBuilder()
                    .setSensor(rotSensor)
                    .setValues(floatArrayOf(0f, 0f, 0f, 1f))
                    .setTimestamp(SystemClock.elapsedRealtime() * 1_000_000L)
                    .build()
            )
            assertEquals(0f, angularDistanceDeg(fusion.heading.value.trueHeadingDegrees, 0f), 1.5f)

            Shadows.shadowOf(ShadowDisplay.getDefaultDisplay()).setRotation(Surface.ROTATION_90)
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            ShadowSystemClock.advanceBy(Duration.ofMillis(100))
            fusion.onSensorChanged(
                SensorEventBuilder.newBuilder()
                    .setSensor(rotSensor)
                    .setValues(floatArrayOf(0f, 0f, 0f, 1f))
                    .setTimestamp(SystemClock.elapsedRealtime() * 1_000_000L)
                    .build()
            )
            assertTrue(
                "Default display rotation change should shift heading toward 90 deg, was ${fusion.heading.value.trueHeadingDegrees}",
                fusion.heading.value.trueHeadingDegrees in 15f..30f
            )
        } finally {
            ShadowDisplayManager.removeDisplay(secondaryId)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            fusion.stop()
        }
    }

    @Test
    fun modeSetterAndSensorTypeFilteringCoverGpsOnlyGeomagneticAndFreshGpsSuppression() {
        val rotSensor = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR)
        val geoSensor = ShadowSensor.newInstance(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
        val accelSensor = ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER)
        Shadows.shadowOf(sensorManager).addSensor(rotSensor)

        val fusion = HeadingSensorFusion(context)
        fusion.start()

        // Unrelated sensor is ignored
        fusion.onSensorChanged(
            SensorEventBuilder.newBuilder()
                .setSensor(accelSensor)
                .setValues(floatArrayOf(0f, 0f, 9.8f))
                .setTimestamp(SystemClock.elapsedRealtime() * 1_000_000L)
                .build()
        )
        assertEquals(0f, fusion.heading.value.trueHeadingDegrees, 0.01f)

        // GPS_ONLY ignores compass events
        fusion.mode = HeadingMode.GPS_ONLY
        assertEquals(HeadingMode.GPS_ONLY, fusion.mode)
        fusion.onSensorChanged(
            SensorEventBuilder.newBuilder()
                .setSensor(rotSensor)
                .setValues(rotationVectorForAzimuthDeg(120f))
                .setTimestamp(SystemClock.elapsedRealtime() * 1_000_000L)
                .build()
        )
        assertEquals(0f, fusion.heading.value.trueHeadingDegrees, 0.01f)

        // COMPASS_ONLY accepts TYPE_GEOMAGNETIC_ROTATION_VECTOR
        fusion.mode = HeadingMode.COMPASS_ONLY
        assertEquals(HeadingMode.COMPASS_ONLY, fusion.mode)
        fusion.onSensorChanged(
            SensorEventBuilder.newBuilder()
                .setSensor(geoSensor)
                .setValues(rotationVectorForAzimuthDeg(90f))
                .setTimestamp(SystemClock.elapsedRealtime() * 1_000_000L)
                .build()
        )
        assertEquals("COMPASS", fusion.heading.value.source)
        assertEquals(90f, fusion.heading.value.trueHeadingDegrees, 1.5f)

        // AUTO suppresses compass while a driving GPS course is fresh
        fusion.mode = HeadingMode.AUTO
        fusion.onLocationUpdate(
            createLocation(0.0, 0.0, bearing = 180f, speed = 4.0f, elapsedMs = SystemClock.elapsedRealtime())
        )
        assertEquals("GPS_COURSE", fusion.heading.value.source)

        ShadowSystemClock.advanceBy(Duration.ofMillis(200))
        fusion.onSensorChanged(
            SensorEventBuilder.newBuilder()
                .setSensor(rotSensor)
                .setValues(rotationVectorForAzimuthDeg(30f))
                .setTimestamp(SystemClock.elapsedRealtime() * 1_000_000L)
                .build()
        )
        assertEquals("GPS_COURSE", fusion.heading.value.source)
        fusion.stop()
    }

    @Test
    fun sensorTimestampValidationThrottlesDuplicatesAndRejectsStaleOrFutureSamples() {
        val rotSensor = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR)
        Shadows.shadowOf(sensorManager).addSensor(rotSensor)

        val fusion = HeadingSensorFusion(context)
        fusion.start()

        // Stale sample (> 5s old) rejected
        fusion.onSensorChanged(
            SensorEventBuilder.newBuilder()
                .setSensor(rotSensor)
                .setValues(rotationVectorForAzimuthDeg(120f))
                .setTimestamp((SystemClock.elapsedRealtime() - 6_000L) * 1_000_000L)
                .build()
        )
        assertEquals(0f, fusion.heading.value.trueHeadingDegrees, 0.01f)

        // Future sample (> 2s ahead) rejected
        fusion.onSensorChanged(
            SensorEventBuilder.newBuilder()
                .setSensor(rotSensor)
                .setValues(rotationVectorForAzimuthDeg(120f))
                .setTimestamp((SystemClock.elapsedRealtime() + 5_000L) * 1_000_000L)
                .build()
        )
        assertEquals(0f, fusion.heading.value.trueHeadingDegrees, 0.01f)

        // Zero timestamp falls back to SystemClock.elapsedRealtime()
        val t0 = SystemClock.elapsedRealtime()
        fusion.onSensorChanged(
            SensorEventBuilder.newBuilder()
                .setSensor(rotSensor)
                .setValues(rotationVectorForAzimuthDeg(90f))
                .setTimestamp(0L)
                .build()
        )
        assertEquals(90f, fusion.heading.value.trueHeadingDegrees, 1.5f)

        // Duplicate / non-increasing timestamp rejected
        fusion.onSensorChanged(
            SensorEventBuilder.newBuilder()
                .setSensor(rotSensor)
                .setValues(rotationVectorForAzimuthDeg(200f))
                .setTimestamp(t0 * 1_000_000L)
                .build()
        )
        assertEquals(90f, fusion.heading.value.trueHeadingDegrees, 1.5f)

        // Interval < MIN_SENSOR_INTERVAL_MS (45ms) throttled
        ShadowSystemClock.advanceBy(Duration.ofMillis(20))
        fusion.onSensorChanged(
            SensorEventBuilder.newBuilder()
                .setSensor(rotSensor)
                .setValues(rotationVectorForAzimuthDeg(200f))
                .setTimestamp((t0 + 20L) * 1_000_000L)
                .build()
        )
        assertEquals(90f, fusion.heading.value.trueHeadingDegrees, 1.5f)

        // Interval >= 45ms accepted
        ShadowSystemClock.advanceBy(Duration.ofMillis(50))
        fusion.onSensorChanged(
            SensorEventBuilder.newBuilder()
                .setSensor(rotSensor)
                .setValues(rotationVectorForAzimuthDeg(210f))
                .setTimestamp(SystemClock.elapsedRealtime() * 1_000_000L)
                .build()
        )
        assertTrue(
            "Expected heading to move toward 210 deg, was ${fusion.heading.value.trueHeadingDegrees}",
            fusion.heading.value.trueHeadingDegrees > 105f
        )
        fusion.stop()
    }

    @Test
    fun displayRotationRemappingTiltCompensationAndDeclinationCoverAllMatrixBranches() {
        val rotSensor = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR)
        Shadows.shadowOf(sensorManager).addSensor(rotSensor)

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
            fusion.onSensorChanged(
                SensorEventBuilder.newBuilder()
                    .setSensor(rotSensor)
                    .setValues(floatArrayOf(0f, 0f, 0f, 1f))
                    .setTimestamp(SystemClock.elapsedRealtime() * 1_000_000L)
                    .build()
            )
            assertEquals(
                "Rotation $surfaceRotation should remap azimuth to $expectedAzimuth",
                0f,
                angularDistanceDeg(fusion.heading.value.trueHeadingDegrees, expectedAzimuth),
                1.5f
            )
            fusion.stop()
        }

        // Upright (+60 deg) and downward (-60 deg) pitch compensation with Seattle declination
        Shadows.shadowOf(ShadowDisplay.getDefaultDisplay()).setRotation(Surface.ROTATION_0)
        val expectedDeclination = GeomagneticField(47.6f, -122.3f, 100f, System.currentTimeMillis()).declination

        val flatDeclinationFusion = HeadingSensorFusion(context)
        flatDeclinationFusion.start()
        flatDeclinationFusion.onLocationUpdate(createLocation(47.6, -122.3))
        flatDeclinationFusion.onSensorChanged(
            SensorEventBuilder.newBuilder()
                .setSensor(rotSensor)
                .setValues(floatArrayOf(0f, 0f, 0f, 1f))
                .setTimestamp(SystemClock.elapsedRealtime() * 1_000_000L)
                .build()
        )
        assertEquals(
            0f,
            angularDistanceDeg(flatDeclinationFusion.heading.value.trueHeadingDegrees, normalizeHeading(expectedDeclination)),
            1.5f
        )
        flatDeclinationFusion.stop()

        val uprightFusion = HeadingSensorFusion(context)
        uprightFusion.start()
        uprightFusion.onLocationUpdate(createLocation(47.6, -122.3))
        uprightFusion.onSensorChanged(
            SensorEventBuilder.newBuilder()
                .setSensor(rotSensor)
                .setValues(rotationVectorForPitchDeg(60f))
                .setTimestamp(SystemClock.elapsedRealtime() * 1_000_000L)
                .build()
        )
        assertTrue(uprightFusion.heading.value.trueHeadingDegrees.isFinite())
        assertEquals("COMPASS", uprightFusion.heading.value.source)
        uprightFusion.stop()

        val downwardFusion = HeadingSensorFusion(context)
        downwardFusion.start()
        downwardFusion.onLocationUpdate(createLocation(47.6, -122.3))
        downwardFusion.onSensorChanged(
            SensorEventBuilder.newBuilder()
                .setSensor(rotSensor)
                .setValues(rotationVectorForPitchDeg(-60f))
                .setTimestamp(SystemClock.elapsedRealtime() * 1_000_000L)
                .build()
        )
        assertTrue(downwardFusion.heading.value.trueHeadingDegrees.isFinite())
        assertEquals("COMPASS", downwardFusion.heading.value.source)
        downwardFusion.stop()
    }

    @Test
    fun onAccuracyChangedTracksRotationAndGeomagneticSensorsAndIgnoresOthers() {
        val rotSensor = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR)
        val geoSensor = ShadowSensor.newInstance(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
        val accelSensor = ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER)

        val fusion = HeadingSensorFusion(context)
        assertFalse(fusion.heading.value.isCompassAccuracyReliable)

        fusion.onAccuracyChanged(rotSensor, SensorManager.SENSOR_STATUS_ACCURACY_HIGH)
        assertTrue(fusion.heading.value.isCompassAccuracyReliable)

        fusion.onAccuracyChanged(accelSensor, SensorManager.SENSOR_STATUS_UNRELIABLE)
        fusion.onAccuracyChanged(null, SensorManager.SENSOR_STATUS_UNRELIABLE)
        assertTrue(fusion.heading.value.isCompassAccuracyReliable)

        fusion.onAccuracyChanged(geoSensor, SensorManager.SENSOR_STATUS_UNRELIABLE)
        assertFalse(fusion.heading.value.isCompassAccuracyReliable)
    }
}
