package com.geoauto.app.car

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarMotionPlaybackGateTest {

    @Test
    fun playFlavor_treatsZeroSpeedAsParked() {
        assertFalse(CarMotionPlaybackGate.evaluateIsMoving(speedMps = 0.0f, enforceParkGate = true))
        assertFalse(CarMotionPlaybackGate.evaluateIsMoving(speedMps = 0.49f, enforceParkGate = true))
    }

    @Test
    fun playFlavor_treatsThresholdAndAboveAsMoving() {
        assertTrue(CarMotionPlaybackGate.evaluateIsMoving(speedMps = 0.5f, enforceParkGate = true))
        assertTrue(CarMotionPlaybackGate.evaluateIsMoving(speedMps = 15.0f, enforceParkGate = true))
    }

    @Test
    fun playFlavor_failsSafeWhenSpeedTelemetryUnavailable() {
        assertTrue(CarMotionPlaybackGate.evaluateIsMoving(speedMps = null, enforceParkGate = true))
    }

    @Test
    fun sideloadFlavor_alwaysAllowsPlaybackRegardlessOfSpeed() {
        assertFalse(CarMotionPlaybackGate.evaluateIsMoving(speedMps = null, enforceParkGate = false))
        assertFalse(CarMotionPlaybackGate.evaluateIsMoving(speedMps = 0.0f, enforceParkGate = false))
        assertFalse(CarMotionPlaybackGate.evaluateIsMoving(speedMps = 30.0f, enforceParkGate = false))
    }
}
