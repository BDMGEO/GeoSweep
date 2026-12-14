package com.geoauto.app.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LiveGeoRepositoryTest {
    @Before
    fun setUp() {
        LiveGeoRepository.resetForTests()
    }

    @After
    fun tearDown() {
        LiveGeoRepository.resetForTests()
    }

    @Test
    fun autoIdentifyDefaultsOffAndIssuesZeroEdrCallsWhileDriving() {
        assertFalse(LiveGeoRepository.state.value.autoIdentifyWhileDrivingEnabled)

        var edrCalls = 0
        val trigger: (Double, Double) -> Unit = { _, _ -> edrCalls++ }

        assertFalse(LiveGeoRepository.processFixForState(39.0707, -75.5602, speedMps = 15f, elapsedRealtimeMs = 1_000L, triggerEdr = trigger))
        assertFalse(LiveGeoRepository.processFixForState(39.1707, -75.5602, speedMps = 15f, elapsedRealtimeMs = 5_000L, triggerEdr = trigger))
        assertEquals(0, edrCalls)
    }

    @Test
    fun enablingAutoIdentifyTriggersOnFirstFixAndAfter500Meters() {
        LiveGeoRepository.setAutoIdentifyWhileDrivingEnabled(true)
        assertTrue(LiveGeoRepository.state.value.autoIdentifyWhileDrivingEnabled)

        var edrCalls = 0
        val trigger: (Double, Double) -> Unit = { _, _ -> edrCalls++ }

        assertTrue(LiveGeoRepository.processFixForState(39.0000, -75.5000, speedMps = 15f, elapsedRealtimeMs = 1_000L, triggerEdr = trigger))
        // ~111m north -> should not trigger
        assertFalse(LiveGeoRepository.processFixForState(39.0010, -75.5000, speedMps = 15f, elapsedRealtimeMs = 3_000L, triggerEdr = trigger))
        // ~1.1km north -> should trigger
        assertTrue(LiveGeoRepository.processFixForState(39.0100, -75.5000, speedMps = 15f, elapsedRealtimeMs = 6_000L, triggerEdr = trigger))
        assertEquals(2, edrCalls)
    }

    @Test
    fun gnssProfileTransitionsBetweenDrivingAndStationaryWithHysteresis() {
        assertEquals(GnssProfile.DRIVING, LiveGeoRepository.state.value.gnssProfile)
        assertEquals(2_000L, GnssProfile.DRIVING.intervalMs)
        assertEquals(5f, GnssProfile.DRIVING.minDistanceMeters, 0f)
        assertEquals(10_000L, GnssProfile.STATIONARY.intervalMs)
        assertEquals(15f, GnssProfile.STATIONARY.minDistanceMeters, 0f)

        // Low speed starts dwell timer
        LiveGeoRepository.processFixForState(39.07, -75.56, speedMps = 0.5f, elapsedRealtimeMs = 10_000L)
        assertEquals(GnssProfile.DRIVING, LiveGeoRepository.state.value.gnssProfile)

        // 29.9s later -> still DRIVING
        LiveGeoRepository.processFixForState(39.07, -75.56, speedMps = 0.8f, elapsedRealtimeMs = 39_999L)
        assertEquals(GnssProfile.DRIVING, LiveGeoRepository.state.value.gnssProfile)

        // 30.0s later -> transitions to STATIONARY
        LiveGeoRepository.processFixForState(39.07, -75.56, speedMps = 0.9f, elapsedRealtimeMs = 40_000L)
        assertEquals(GnssProfile.STATIONARY, LiveGeoRepository.state.value.gnssProfile)

        // Speed <= 1.5 m/s stays STATIONARY
        LiveGeoRepository.processFixForState(39.07, -75.56, speedMps = 1.5f, elapsedRealtimeMs = 45_000L)
        assertEquals(GnssProfile.STATIONARY, LiveGeoRepository.state.value.gnssProfile)

        // Speed > 1.5 m/s promotes back to DRIVING immediately
        LiveGeoRepository.processFixForState(39.0701, -75.56, speedMps = 1.6f, elapsedRealtimeMs = 47_000L)
        assertEquals(GnssProfile.DRIVING, LiveGeoRepository.state.value.gnssProfile)
    }

    @Test
    fun invalidFixesAndDropoutsRetainLastValidCoordinatesAndMarkStale() {
        LiveGeoRepository.processFixForState(38.8977, -77.0365, speedMps = 10f, elapsedRealtimeMs = 1_000L)
        assertFalse(LiveGeoRepository.state.value.locationStale)
        assertTrue(LiveGeoRepository.state.value.hasGpsFix)

        // Invalid (0.0, 0.0) / NaN / out-of-range must retain last valid coordinates and flag locationStale
        LiveGeoRepository.processFixForState(0.0, 0.0, speedMps = 0f, elapsedRealtimeMs = 2_000L)
        assertEquals(38.8977, LiveGeoRepository.state.value.latitude, 0.0)
        assertEquals(-77.0365, LiveGeoRepository.state.value.longitude, 0.0)
        assertTrue(LiveGeoRepository.state.value.locationStale)

        LiveGeoRepository.processFixForState(Double.NaN, -190.0, speedMps = 0f, elapsedRealtimeMs = 3_000L)
        assertEquals(38.8977, LiveGeoRepository.state.value.latitude, 0.0)
        assertEquals(-77.0365, LiveGeoRepository.state.value.longitude, 0.0)
        assertTrue(LiveGeoRepository.state.value.locationStale)

        // Valid recovery clears stale
        LiveGeoRepository.processFixForState(38.9000, -77.0400, speedMps = 12f, elapsedRealtimeMs = 4_000L)
        assertFalse(LiveGeoRepository.state.value.locationStale)
        assertEquals(38.9000, LiveGeoRepository.state.value.latitude, 0.0)
        assertEquals(-77.0400, LiveGeoRepository.state.value.longitude, 0.0)

        // Explicit dropout marks stale without resetting coordinates
        LiveGeoRepository.markLocationStale()
        assertTrue(LiveGeoRepository.state.value.locationStale)
        assertEquals(38.9000, LiveGeoRepository.state.value.latitude, 0.0)
        assertEquals(-77.0400, LiveGeoRepository.state.value.longitude, 0.0)
    }

    @Test
    fun persistenceHydratesColdStartAndThrottlesWritesByDistance() {
        val store = InMemoryLastKnownLocationStore(initial = 40.7128 to -74.0060)
        LiveGeoRepository.initializePersistence(store)

        val hydrated = LiveGeoRepository.state.value
        assertEquals(40.7128, hydrated.latitude, 0.0)
        assertEquals(-74.0060, hydrated.longitude, 0.0)
        assertTrue(hydrated.hasCachedLocation)
        assertFalse(hydrated.hasGpsFix)
        assertEquals(0, store.saveCount)

        // Small live fix (< 250m from hydrated location) should not trigger a disk write
        LiveGeoRepository.processFixForState(40.7135, -74.0060, speedMps = 5f, elapsedRealtimeMs = 1_000L)
        assertTrue(LiveGeoRepository.state.value.hasGpsFix)
        assertEquals(0, store.saveCount)

        // Larger move (>= 250m) should persist the new coordinates
        LiveGeoRepository.processFixForState(40.7180, -74.0060, speedMps = 10f, elapsedRealtimeMs = 4_000L)
        assertEquals(1, store.saveCount)
        assertEquals(40.7180 to -74.0060, store.saved)
    }

    @Test
    fun seededLocationAppliesBeforeLiveFixAndDoesNotOverwriteLiveFix() {
        val store = InMemoryLastKnownLocationStore(initial = null)
        LiveGeoRepository.initializePersistence(store)
        assertFalse(LiveGeoRepository.state.value.hasCachedLocation)

        // Invalid seed coordinates must be ignored
        assertFalse(LiveGeoRepository.seedLocationForTests(0.0, 0.0))
        assertFalse(LiveGeoRepository.seedLocationForTests(Double.NaN, -105.0))
        assertFalse(LiveGeoRepository.state.value.hasCachedLocation)
        assertEquals(0, store.saveCount)

        // Valid seed (e.g. fusedClient.lastLocation) updates state and persists coarsened (~3 decimals)
        assertTrue(LiveGeoRepository.seedLocationForTests(34.0522, -118.2437))
        assertEquals(34.0522, LiveGeoRepository.state.value.latitude, 0.0)
        assertEquals(-118.2437, LiveGeoRepository.state.value.longitude, 0.0)
        assertTrue(LiveGeoRepository.state.value.hasCachedLocation)
        assertFalse(LiveGeoRepository.state.value.hasGpsFix)
        assertEquals(1, store.saveCount)
        assertEquals(34.052 to -118.244, store.saved)

        // Once a live fix arrives, a late seed must not overwrite it
        LiveGeoRepository.processFixForState(34.0600, -118.2500, speedMps = 12f, elapsedRealtimeMs = 2_000L)
        assertTrue(LiveGeoRepository.state.value.hasGpsFix)
        assertFalse(LiveGeoRepository.seedLocationForTests(37.4220, -122.0841))
        assertEquals(34.0600, LiveGeoRepository.state.value.latitude, 0.0)
        assertEquals(-118.2500, LiveGeoRepository.state.value.longitude, 0.0)
    }

    @Test
    fun clearLastKnownLocationWipesPersistedStore() {
        val store = InMemoryLastKnownLocationStore(initial = 40.713 to -74.006)
        LiveGeoRepository.initializePersistence(store)
        assertTrue(LiveGeoRepository.state.value.hasCachedLocation)

        LiveGeoRepository.clearLastKnownLocation()
        assertEquals(null, store.saved)
        assertFalse(LiveGeoRepository.state.value.hasCachedLocation)
    }

    private class InMemoryLastKnownLocationStore(
        initial: Pair<Double, Double>?
    ) : LastKnownLocationStore {
        var saved: Pair<Double, Double>? = initial
        var saveCount: Int = 0

        override fun load(): Pair<Double, Double>? = saved

        override fun save(latitude: Double, longitude: Double) {
            saved = latitude to longitude
            saveCount++
        }

        override fun clear() {
            saved = null
        }
    }
}
