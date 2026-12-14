package com.geoauto.app.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationForegroundServiceTest {

    @Test
    fun startIfPermittedSkipsServiceStartWhenLocationPermissionMissing() {
        var started = false
        val result = LocationForegroundService.startIfPermitted(
            hasPermission = { false },
            startForegroundServiceAction = { started = true },
            onError = { _, _ -> },
        )
        assertFalse(result)
        assertFalse(started)
    }

    @Test
    fun startIfPermittedStartsServiceWhenLocationPermissionGranted() {
        var started = false
        val result = LocationForegroundService.startIfPermitted(
            hasPermission = { true },
            startForegroundServiceAction = { started = true },
            onError = { _, _ -> },
        )
        assertTrue(result)
        assertTrue(started)
    }

    @Test
    fun startIfPermittedCatchesSecurityExceptionOnApi34Plus() {
        var logged = false
        val result = LocationForegroundService.startIfPermitted(
            hasPermission = { true },
            startForegroundServiceAction = { throw SecurityException("Missing location FGS permission") },
            sdkInt = 34,
            onError = { _, _ -> logged = true },
        )
        assertFalse(result)
        assertTrue(logged)
    }

    @Test
    fun startIfPermittedCatchesIllegalStateExceptionForBackgroundRestriction() {
        var logged = false
        val result = LocationForegroundService.startIfPermitted(
            hasPermission = { true },
            startForegroundServiceAction = { throw IllegalStateException("Background FGS start denied") },
            sdkInt = 31,
            onError = { _, _ -> logged = true },
        )
        assertFalse(result)
        assertTrue(logged)
    }

    @Test
    fun promoteToForegroundStopsSelfWhenSecurityExceptionThrownInRaceWindow() {
        var stopSelfCalled = 0
        var logged = false
        val promoted = LocationForegroundService.promoteToForeground(
            startForegroundAction = { throw SecurityException("Permission revoked mid-start") },
            onFailure = { stopSelfCalled++ },
            sdkInt = 34,
            onError = { _, _ -> logged = true },
        )
        assertFalse(promoted)
        assertEquals(1, stopSelfCalled)
        assertTrue(logged)
    }

    @Test
    fun promoteToForegroundStopsSelfWhenIllegalStateExceptionThrown() {
        var stopSelfCalled = 0
        val promoted = LocationForegroundService.promoteToForeground(
            startForegroundAction = { throw IllegalStateException("Foreground promotion not allowed") },
            onFailure = { stopSelfCalled++ },
            sdkInt = 31,
            onError = { _, _ -> },
        )
        assertFalse(promoted)
        assertEquals(1, stopSelfCalled)
    }

    @Test
    fun promoteToForegroundReturnsTrueWhenPromotionSucceeds() {
        var stopSelfCalled = 0
        val promoted = LocationForegroundService.promoteToForeground(
            startForegroundAction = { /* ok */ },
            onFailure = { stopSelfCalled++ },
            onError = { _, _ -> },
        )
        assertTrue(promoted)
        assertEquals(0, stopSelfCalled)
    }
}
