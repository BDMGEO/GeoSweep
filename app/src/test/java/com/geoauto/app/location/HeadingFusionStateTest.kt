package com.geoauto.app.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadingFusionStateTest {
    @Test
    fun autoModeUsesGpsOnlyAtDrivingSpeedThreshold() {
        val state = HeadingFusionState()

        state.onLocationUpdate(
            hasBearing = true,
            hasSpeed = true,
            speedMetersPerSecond = 1.99f,
            bearingDegrees = 90f,
            mode = HeadingMode.AUTO,
            nowMs = 1_000L
        )
        assertEquals("COMPASS", state.heading.value.source)

        state.onLocationUpdate(
            hasBearing = true,
            hasSpeed = true,
            speedMetersPerSecond = 2f,
            bearingDegrees = 90f,
            mode = HeadingMode.AUTO,
            nowMs = 2_000L
        )
        assertEquals("GPS_COURSE", state.heading.value.source)
        assertEquals(90f, state.heading.value.trueHeadingDegrees, 0f)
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
            speedMetersPerSecond = 2f,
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
}
