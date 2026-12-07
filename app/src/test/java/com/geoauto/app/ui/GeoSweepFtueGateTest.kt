package com.geoauto.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoSweepFtueGateTest {

    private class InMemoryFtueStorage : FtuePreferencesStorage {
        private val values = mutableMapOf<String, Boolean>()
        override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
            values[key] ?: defaultValue

        override fun putBoolean(key: String, value: Boolean) {
            values[key] = value
        }
    }

    @Test
    fun coldStartBlocksLocationUntilSafetyNoticeIsAccepted() {
        val storage = InMemoryFtueStorage()
        val gate = GeoSweepFtueGate(storage)

        gate.syncInitialState(hasLocationPermission = false, autoSetupHandoff = false)

        val state = gate.state.value
        assertFalse(state.hasAcceptedSafetyNotice)
        assertTrue(state.showSafetyModal)
        assertFalse(state.showLocationRationale)
        assertEquals(0, state.locationPermissionRequestNonce)
    }

    @Test
    fun acceptingSafetyNoticeSequencesLocationRationaleBeforePermissionRequest() {
        val storage = InMemoryFtueStorage()
        val gate = GeoSweepFtueGate(storage)
        gate.syncInitialState(hasLocationPermission = false, autoSetupHandoff = false)

        gate.onSafetyAccepted(hasLocationPermission = false)

        val afterSafety = gate.state.value
        assertTrue(afterSafety.hasAcceptedSafetyNotice)
        assertTrue(storage.getBoolean(GeoSweepFtueGate.KEY_HAS_ACCEPTED_SAFETY_NOTICE, false))
        assertFalse(afterSafety.showSafetyModal)
        assertTrue(afterSafety.showLocationRationale)
        assertEquals(0, afterSafety.locationPermissionRequestNonce)

        gate.onLocationRationaleConfirmed()
        val afterRationale = gate.state.value
        assertFalse(afterRationale.showLocationRationale)
        assertEquals(1, afterRationale.locationPermissionRequestNonce)
    }

    @Test
    fun denyingLocationShowsNonBlockingBannerAndSupportsSettingsFallback() {
        val storage = InMemoryFtueStorage()
        val gate = GeoSweepFtueGate(storage)
        gate.onSafetyAccepted(hasLocationPermission = false)
        gate.onLocationRationaleConfirmed()

        gate.onLocationPermissionResult(granted = false, shouldShowRequestRationale = true)
        assertTrue(gate.state.value.showGpsOffBanner)
        assertFalse(gate.state.value.openAppSettingsForLocation)

        gate.onLocationPermissionResult(granted = false, shouldShowRequestRationale = false)
        assertTrue(gate.state.value.showGpsOffBanner)
        assertTrue(gate.state.value.openAppSettingsForLocation)

        gate.onLocationPermissionResult(granted = true, shouldShowRequestRationale = false)
        assertFalse(gate.state.value.showGpsOffBanner)
        assertFalse(gate.state.value.openAppSettingsForLocation)
    }

    @Test
    fun autoSetupHandoffAndForegroundNotificationSequencingWorkCleanly() {
        val storage = InMemoryFtueStorage()
        storage.putBoolean(GeoSweepFtueGate.KEY_HAS_ACCEPTED_SAFETY_NOTICE, true)
        val gate = GeoSweepFtueGate(storage)

        gate.onAutoSetupHandoff(hasLocationPermission = false)
        assertTrue(gate.state.value.showLocationRationale)

        gate.onLocationRationaleDismissed()
        assertFalse(gate.state.value.showLocationRationale)
        assertTrue(gate.state.value.showGpsOffBanner)

        val startedImmediately = gate.onStartForegroundTrackingRequested(needsNotificationPermission = true)
        assertFalse(startedImmediately)
        assertTrue(gate.state.value.showNotificationRationale)

        gate.onNotificationRationaleConfirmed()
        assertFalse(gate.state.value.showNotificationRationale)
        assertEquals(1, gate.state.value.notificationPermissionRequestNonce)
    }
}
