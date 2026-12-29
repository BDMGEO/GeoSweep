package com.geoauto.app.ui

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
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
        assertEquals(FtueStep.AwaitingSafetyNotice, state.step)
        assertEquals(NotificationPrompt.IDLE, state.notificationPrompt)
    }

    @Test
    fun acceptingSafetyNoticeSequencesLocationRationaleBeforePermissionRequest() = runTest {
        val storage = InMemoryFtueStorage()
        val gate = GeoSweepFtueGate(storage)
        gate.syncInitialState(hasLocationPermission = false, autoSetupHandoff = false)

        gate.onSafetyAccepted(hasLocationPermission = false)

        val afterSafety = gate.state.value
        assertTrue(afterSafety.hasAcceptedSafetyNotice)
        assertTrue(storage.getBoolean(GeoSweepFtueGate.KEY_HAS_ACCEPTED_SAFETY_NOTICE, false))
        assertEquals(FtueStep.LocationRationale(LocationResolution.CAN_RETRY), afterSafety.step)

        val effect = async(start = CoroutineStart.UNDISPATCHED) { gate.effects.first() }
        gate.onLocationRationaleConfirmed()

        assertEquals(
            FtueStep.RequestingLocationPermission(LocationResolution.CAN_RETRY),
            gate.state.value.step,
        )
        assertEquals(FtueEffect.RequestLocationPermission, effect.await())
    }

    @Test
    fun denyingLocationShowsNonBlockingBannerAndSupportsSettingsFallback() = runTest {
        val storage = InMemoryFtueStorage()
        val gate = GeoSweepFtueGate(storage)
        gate.onSafetyAccepted(hasLocationPermission = false)
        gate.onLocationRationaleConfirmed()

        gate.onLocationPermissionResult(granted = false, shouldShowRequestRationale = true)
        assertEquals(FtueStep.GpsOff(LocationResolution.CAN_RETRY), gate.state.value.step)

        gate.onLocationPermissionResult(granted = false, shouldShowRequestRationale = false)
        assertEquals(FtueStep.GpsOff(LocationResolution.OPEN_SETTINGS), gate.state.value.step)

        val settingsEffect = async(start = CoroutineStart.UNDISPATCHED) { gate.effects.first() }
        gate.onEnableGpsTapped(hasLocationPermission = false)
        assertEquals(FtueEffect.OpenAppSettings, settingsEffect.await())
        assertEquals(FtueStep.GpsOff(LocationResolution.OPEN_SETTINGS), gate.state.value.step)

        gate.onLocationPermissionResult(granted = true, shouldShowRequestRationale = false)
        assertEquals(FtueStep.LocationGranted, gate.state.value.step)
    }

    @Test
    fun autoSetupHandoffAndForegroundNotificationSequencingWorkCleanly() = runTest {
        val storage = InMemoryFtueStorage()
        storage.putBoolean(GeoSweepFtueGate.KEY_HAS_ACCEPTED_SAFETY_NOTICE, true)
        val gate = GeoSweepFtueGate(storage)

        gate.onAutoSetupHandoff(hasLocationPermission = false)
        assertEquals(FtueStep.LocationRationale(LocationResolution.CAN_RETRY), gate.state.value.step)

        gate.onLocationRationaleDismissed()
        assertEquals(FtueStep.GpsOff(LocationResolution.CAN_RETRY), gate.state.value.step)

        val startedImmediately = gate.onStartForegroundTrackingRequested(needsNotificationPermission = true)
        assertFalse(startedImmediately)
        assertEquals(NotificationPrompt.SHOWING_RATIONALE, gate.state.value.notificationPrompt)

        val notifEffect = async(start = CoroutineStart.UNDISPATCHED) { gate.effects.first() }
        gate.onNotificationRationaleConfirmed()
        assertEquals(NotificationPrompt.IDLE, gate.state.value.notificationPrompt)
        assertEquals(FtueEffect.RequestNotificationPermission, notifEffect.await())
    }

    @Test
    fun permissionResultsAndGpsTapsAreIgnoredWhileAwaitingSafetyNotice() {
        val storage = InMemoryFtueStorage()
        val gate = GeoSweepFtueGate(storage)

        gate.onLocationPermissionResult(granted = false, shouldShowRequestRationale = false)
        assertEquals(FtueStep.AwaitingSafetyNotice, gate.state.value.step)

        gate.onEnableGpsTapped(hasLocationPermission = false)
        assertEquals(FtueStep.AwaitingSafetyNotice, gate.state.value.step)

        gate.onStartForegroundTrackingRequested(needsNotificationPermission = true)
        assertEquals(NotificationPrompt.IDLE, gate.state.value.notificationPrompt)
    }

    @Test
    fun notificationRationaleDoesNotStackOnLocationRationale() {
        val storage = InMemoryFtueStorage()
        val gate = GeoSweepFtueGate(storage)
        gate.onSafetyAccepted(hasLocationPermission = false)

        assertEquals(FtueStep.LocationRationale(LocationResolution.CAN_RETRY), gate.state.value.step)
        gate.onStartForegroundTrackingRequested(needsNotificationPermission = true)
        assertEquals(NotificationPrompt.IDLE, gate.state.value.notificationPrompt)
    }

    @Test
    fun enableGpsFromBannerReplacesBannerWithRationaleInsteadOfStacking() {
        val storage = InMemoryFtueStorage()
        val gate = GeoSweepFtueGate(storage)
        gate.onSafetyAccepted(hasLocationPermission = false)
        gate.onLocationRationaleDismissed()

        assertEquals(FtueStep.GpsOff(LocationResolution.CAN_RETRY), gate.state.value.step)
        gate.onEnableGpsTapped(hasLocationPermission = false)
        assertEquals(FtueStep.LocationRationale(LocationResolution.CAN_RETRY), gate.state.value.step)
    }
}
