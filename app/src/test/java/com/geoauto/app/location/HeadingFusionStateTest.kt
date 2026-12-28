package com.geoauto.app.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class HeadingFusionStateTest {
    @Test
    fun autoModeUsesDualThresholdSpeedHysteresisAroundTwoMetersPerSecond() {
        val state = HeadingFusionState()

        // 1.5 m/s < 2.2 m/s entry threshold -> stays in COMPASS mode
        state.onLocationUpdate(
            hasBearing = true,
            hasSpeed = true,
            speedMetersPerSecond = 1.5f,
            bearingDegrees = 90f,
            mode = HeadingMode.AUTO,
            nowMs = 1_000L
        )
        assertEquals("COMPASS", state.heading.value.source)
        assertTrue(state.shouldProcessCompass(HeadingMode.AUTO, 1_000L))

        // 2.3 m/s >= 2.2 m/s entry threshold -> switches to GPS_COURSE
        state.onLocationUpdate(
            hasBearing = true,
            hasSpeed = true,
            speedMetersPerSecond = 2.3f,
            bearingDegrees = 90f,
            mode = HeadingMode.AUTO,
            nowMs = 2_000L
        )
        assertEquals("GPS_COURSE", state.heading.value.source)
        assertEquals(90f, state.heading.value.trueHeadingDegrees, 0f)
        assertFalse(state.shouldProcessCompass(HeadingMode.AUTO, 2_500L))

        // 1.4 m/s stays > 1.2 m/s exit threshold -> hysteresis retains GPS_COURSE
        state.onLocationUpdate(
            hasBearing = true,
            hasSpeed = true,
            speedMetersPerSecond = 1.4f,
            bearingDegrees = 95f,
            mode = HeadingMode.AUTO,
            nowMs = 3_000L
        )
        assertEquals("GPS_COURSE", state.heading.value.source)
        assertFalse(state.shouldProcessCompass(HeadingMode.AUTO, 3_500L))

        // 1.1 m/s <= 1.2 m/s exit threshold -> yields back to COMPASS cleanly
        state.onLocationUpdate(
            hasBearing = true,
            hasSpeed = true,
            speedMetersPerSecond = 1.1f,
            bearingDegrees = 95f,
            mode = HeadingMode.AUTO,
            nowMs = 4_000L
        )
        assertTrue(state.shouldProcessCompass(HeadingMode.AUTO, 4_000L))
    }

    @Test
    fun magneticDeclinationAdjustmentHandlesSeattleEastAndHalifaxWestSigns() {
        // Seattle (47.6, -122.3) has ~+15.0 deg East declination; Halifax (44.6, -63.6) has ~-16.5 deg West
        assertEquals(15f, applyMagneticDeclination(0f, 15f), 0.001f)
        assertEquals(343.5f, applyMagneticDeclination(0f, -16.5f), 0.001f)
        assertEquals(2.0f, applyMagneticDeclination(350f, 12f), 0.001f)
    }

    @Test
    fun gpsOnlyAcceptsBearingWithoutSpeedAndModeSwitchPublishesLastCourse() {
        val state = HeadingFusionState()
        state.onLocationUpdate(
            hasBearing = true,
            hasSpeed = true,
            speedMetersPerSecond = 4f,
            bearingDegrees = 120f,
            mode = HeadingMode.COMPASS_ONLY,
            nowMs = 1_000L
        )
        assertEquals(HeadingReading(), state.heading.value)

        state.setMode(HeadingMode.GPS_ONLY)
        assertEquals("GPS_COURSE", state.heading.value.source)
        assertEquals(120f, state.heading.value.trueHeadingDegrees, 0f)

        state.onLocationUpdate(
            hasBearing = true,
            hasSpeed = false,
            speedMetersPerSecond = 0f,
            bearingDegrees = 150f,
            mode = HeadingMode.GPS_ONLY,
            nowMs = 2_000L
        )
        assertEquals(127.5f, state.heading.value.trueHeadingDegrees, 0.001f)
    }

    @Test
    fun autoModeSuppressesCompassUntilGpsCourseIsThreeSecondsOld() {
        val state = HeadingFusionState()
        state.onLocationUpdate(
            hasBearing = true,
            hasSpeed = true,
            speedMetersPerSecond = 3f,
            bearingDegrees = 40f,
            mode = HeadingMode.AUTO,
            nowMs = 1_000L
        )

        assertFalse(state.shouldProcessCompass(HeadingMode.AUTO, 3_999L))
        assertTrue(state.shouldProcessCompass(HeadingMode.AUTO, 4_000L))
        assertFalse(state.shouldProcessCompass(HeadingMode.GPS_ONLY, 4_000L))
        assertTrue(state.shouldProcessCompass(HeadingMode.COMPASS_ONLY, 1_001L))
    }

    @Test
    fun compassOnlyDoesNotPublishGpsButGpsOnlyCanStillUseRememberedCourse() {
        val state = HeadingFusionState()
        state.onLocationUpdate(
            hasBearing = true,
            hasSpeed = true,
            speedMetersPerSecond = 2.3f,
            bearingDegrees = 350f,
            mode = HeadingMode.COMPASS_ONLY,
            nowMs = 1_000L
        )
        assertEquals(HeadingReading(), state.heading.value)

        state.onCompassHeading(10f)
        assertEquals(10f, state.heading.value.trueHeadingDegrees, 0f)
        state.setMode(HeadingMode.GPS_ONLY)
        assertEquals("GPS_COURSE", state.heading.value.source)
        assertEquals(5f, state.heading.value.trueHeadingDegrees, 0.001f)
    }

    @Test
    fun compassAccuracyAndHeadingNormalizationAreRetained() {
        val state = HeadingFusionState()
        state.onCompassAccuracyChanged(true)
        state.onCompassHeading(-10f)

        assertTrue(state.heading.value.isCompassAccuracyReliable)
        assertEquals(350f, state.heading.value.trueHeadingDegrees, 0f)

        state.onCompassAccuracyChanged(false)
        assertFalse(state.heading.value.isCompassAccuracyReliable)
    }

    @Test
    fun displacementDerivedCourseMatchesMovementDirectionAndIgnoresJitter() {
        // Sub-4m jitter is ignored
        val jitter = deriveCourseFromDisplacement(
            prevLat = 39.0707,
            prevLon = -75.5602,
            prevTimeMs = 1_000L,
            currLat = 39.07071,
            currLon = -75.5602,
            currTimeMs = 2_000L
        )
        assertEquals(null, jitter)

        // Moving due East (~86 m) -> bearing ~90 deg
        val east = deriveCourseFromDisplacement(
            prevLat = 39.0707,
            prevLon = -75.5612,
            prevTimeMs = 1_000L,
            currLat = 39.0707,
            currLon = -75.5602,
            currTimeMs = 3_000L
        )!!
        assertEquals(90f, east.bearingDegrees, 0.5f)
        assertTrue(east.speedMetersPerSecond > 20f)

        // Moving due South (~111 m) -> bearing 180 deg
        val south = deriveCourseFromDisplacement(
            prevLat = 39.0717,
            prevLon = -75.5602,
            prevTimeMs = 1_000L,
            currLat = 39.0707,
            currLon = -75.5602,
            currTimeMs = 3_000L
        )!!
        assertEquals(180f, south.bearingDegrees, 0.5f)
    }

    @Test
    fun displacementCourseRejectsOutOfOrderAndInvalidSamples() {
        assertEquals(
            null,
            deriveCourseFromDisplacement(39.0, -75.0, 2_000L, 39.001, -75.0, 1_000L)
        )
        assertEquals(
            null,
            deriveCourseFromDisplacement(91.0, -75.0, 1_000L, 39.001, -75.0, 2_000L)
        )
        assertEquals(
            null,
            deriveCourseFromDisplacement(39.0, -75.0, 1_000L, 39.001, -75.0, 1_000L)
        )
    }

    @Test
    fun ignoresNonFiniteCompassAndGpsHeadingsWithoutPoisoningState() {
        val state = HeadingFusionState()
        state.onCompassHeading(45f)
        assertEquals(45f, state.heading.value.trueHeadingDegrees, 0f)

        state.onCompassHeading(Float.NaN)
        state.onCompassHeading(Float.POSITIVE_INFINITY)
        state.onCompassHeading(Float.NEGATIVE_INFINITY)
        assertEquals(45f, state.heading.value.trueHeadingDegrees, 0f)

        state.onLocationUpdate(
            hasBearing = true,
            hasSpeed = true,
            speedMetersPerSecond = 5f,
            bearingDegrees = Float.NaN,
            mode = HeadingMode.AUTO,
            nowMs = 2_000L
        )
        assertEquals(45f, state.heading.value.trueHeadingDegrees, 0f)
        assertEquals("COMPASS", state.heading.value.source)
        assertTrue(state.shouldProcessCompass(HeadingMode.AUTO, 2_100L))

        state.onLocationUpdate(
            hasBearing = true,
            hasSpeed = true,
            speedMetersPerSecond = 5f,
            bearingDegrees = Float.POSITIVE_INFINITY,
            mode = HeadingMode.GPS_ONLY,
            nowMs = 2_200L
        )
        assertEquals(45f, state.heading.value.trueHeadingDegrees, 0f)
    }

    @Test
    fun gpsCourseIsNotFreshWhenClockJumpsBackward() {
        val state = HeadingFusionState()
        state.onLocationUpdate(
            hasBearing = true,
            hasSpeed = true,
            speedMetersPerSecond = 4f,
            bearingDegrees = 90f,
            mode = HeadingMode.AUTO,
            nowMs = 5_000L
        )

        assertFalse(state.shouldProcessCompass(HeadingMode.AUTO, 5_500L))
        assertTrue(state.shouldProcessCompass(HeadingMode.AUTO, 4_999L))
    }

    @Test
    fun concurrentLocationAndCompassUpdatesRemainFiniteWithoutExceptions() {
        val state = HeadingFusionState()
        val startLatch = CountDownLatch(1)
        val doneLatch = CountDownLatch(2)
        val failure = AtomicReference<Throwable?>(null)
        val iterations = 1_000

        val locationThread = Thread {
            try {
                startLatch.await()
                for (i in 1..iterations) {
                    val mode = if (i % 3 == 0) HeadingMode.GPS_ONLY else HeadingMode.AUTO
                    state.onLocationUpdate(
                        hasBearing = true,
                        hasSpeed = true,
                        speedMetersPerSecond = if (i % 2 == 0) 5.0f else 0.5f,
                        bearingDegrees = (i * 7f) % 360f,
                        mode = mode,
                        nowMs = i * 100L
                    )
                    if (i % 10 == 0) {
                        state.setMode(mode)
                    }
                    val current = state.heading.value.trueHeadingDegrees
                    check(current.isFinite() && current in 0f..<360f) {
                        "Invalid heading from location thread: $current"
                    }
                }
            } catch (t: Throwable) {
                failure.compareAndSet(null, t)
            } finally {
                doneLatch.countDown()
            }
        }

        val compassThread = Thread {
            try {
                startLatch.await()
                for (i in 1..iterations) {
                    if (state.shouldProcessCompass(HeadingMode.AUTO, i * 100L)) {
                        state.onCompassHeading((i * 13f) % 360f)
                    } else {
                        state.onCompassHeading((i * 5f - 180f))
                    }
                    if (i % 25 == 0) {
                        state.onCompassAccuracyChanged(i % 50 == 0)
                    }
                    val current = state.heading.value.trueHeadingDegrees
                    check(current.isFinite() && current in 0f..<360f) {
                        "Invalid heading from compass thread: $current"
                    }
                }
            } catch (t: Throwable) {
                failure.compareAndSet(null, t)
            } finally {
                doneLatch.countDown()
            }
        }

        locationThread.start()
        compassThread.start()
        startLatch.countDown()

        assertTrue("Concurrent test timed out", doneLatch.await(10, TimeUnit.SECONDS))
        assertNull("Unexpected failure during concurrent updates: ${failure.get()}", failure.get())
        val finalHeading = state.heading.value.trueHeadingDegrees
        assertTrue("Final heading must be finite", finalHeading.isFinite())
        assertTrue("Final heading out of range: $finalHeading", finalHeading in 0f..<360f)
    }
}
