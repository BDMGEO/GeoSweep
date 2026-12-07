package com.geoauto.app.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarPlaybackPolicyTest {
    @Test
    fun stationaryThresholdMatchesHalfMeterPerSecond() {
        assertEquals(0.5f, CarPlaybackPolicy.STATIONARY_SPEED_THRESHOLD_MPS)
    }

    @Test
    fun allowsAnimatedRadarWhenParkGearIsEngaged() {
        val unknownSpeed = CarPlaybackPolicy.evaluate(speedMps = null, isParkGearEngaged = true)
        val noisySpeed = CarPlaybackPolicy.evaluate(speedMps = 8.5f, isParkGearEngaged = true)

        assertTrue(unknownSpeed.allowAnimatedRadar)
        assertTrue(noisySpeed.allowAnimatedRadar)
    }

    @Test
    fun allowsAnimatedRadarAtOrBelowStationarySpeedThreshold() {
        val zero = CarPlaybackPolicy.evaluate(speedMps = 0f, isParkGearEngaged = null)
        val atThreshold = CarPlaybackPolicy.evaluate(speedMps = 0.5f, isParkGearEngaged = null)

        assertTrue(zero.allowAnimatedRadar)
        assertTrue(atThreshold.allowAnimatedRadar)
    }

    @Test
    fun blocksAnimatedRadarWhenMovingAboveThreshold() {
        val creeping = CarPlaybackPolicy.evaluate(speedMps = 0.51f, isParkGearEngaged = null)
        val highway = CarPlaybackPolicy.evaluate(speedMps = 29.0f, isParkGearEngaged = false)

        assertFalse(creeping.allowAnimatedRadar)
        assertEquals(CarPlaybackPolicy.STATUS_STATIC_DRIVING, creeping.statusLabel)
        assertFalse(highway.allowAnimatedRadar)
        assertEquals(CarPlaybackPolicy.STATUS_STATIC_DRIVING, highway.statusLabel)
    }

    @Test
    fun failsSafeToStaticDrivingWhenSensorTelemetryIsUnavailableOrInvalid() {
        val unavailable = CarPlaybackPolicy.evaluate(speedMps = null, isParkGearEngaged = null)
        val notParkedUnknownSpeed = CarPlaybackPolicy.evaluate(speedMps = null, isParkGearEngaged = false)
        val nanSpeed = CarPlaybackPolicy.evaluate(speedMps = Float.NaN, isParkGearEngaged = null)
        val negativeSpeed = CarPlaybackPolicy.evaluate(speedMps = -1f, isParkGearEngaged = null)

        listOf(unavailable, notParkedUnknownSpeed, nanSpeed, negativeSpeed).forEach { decision ->
            assertFalse(decision.allowAnimatedRadar)
            assertEquals(CarPlaybackPolicy.STATUS_STATIC_DRIVING, decision.statusLabel)
        }
    }
}
