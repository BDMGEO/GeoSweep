package com.geoauto.app.location

import android.Manifest
import android.location.Location
import com.geoauto.app.data.GnssProfile
import com.geoauto.app.data.LocationSessionManager
import com.geoauto.app.data.LocationState
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class PlatformLocationSourceTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Test
    fun sourceRequiresPermissionAndGnssMonitorReportsFinePermissionRequirement() = runBlocking {
        val source = PlatformLocationSource(app)
        assertFalse(source.hasCoarsePermission())
        assertEquals(GnssMonitorState.FinePermissionRequired, GnssStatusMonitor(app).observeGnssStatus().first())
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        assertTrue(source.hasCoarsePermission())
        assertFalse(source.hasFinePermission())
    }

    @Test
    fun locationOrderingPrefersNewerFixThenBetterAccuracyWithinTimeWindow() {
        val old = location(1_000L, 20f)
        assertTrue(PlatformLocationSource.isBetterLocation(location(2_000L, 30f), old))
        assertTrue(PlatformLocationSource.isBetterLocation(location(1_500L, 10f), old))
        assertFalse(PlatformLocationSource.isBetterLocation(location(0L, 1f), old))
    }

    @Test
    fun managerAcceptsFreshPlatformAndMockLocationSamplesAndRetainsProfileCadence() {
        org.robolectric.shadows.ShadowSystemClock.advanceBy(40_000L, java.util.concurrent.TimeUnit.MILLISECONDS)
        val events = java.util.concurrent.CopyOnWriteArrayList<Long>()
        val eventLatch = java.util.concurrent.CountDownLatch(2)
        val manager = LocationSessionManager { _, _, _, _, timestamp -> events += timestamp; eventLatch.countDown() }
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val lease = Any()
        assertTrue(manager.acquireLocationUpdates(app, lease))
        val now = android.os.SystemClock.elapsedRealtime()
        manager.processPlatformLocationForTests(location(now, 8f, provider = "usb-rtk").apply {
            latitude = 40.0; longitude = -105.0; speed = 0f
        })
        val live = manager.state.value.location as LocationState.Live
        assertEquals("usb-rtk", live.provider)
        assertEquals(8f, live.accuracyMeters!!, 0f)
        assertEquals(GnssProfile.DRIVING, live.gnssProfile)
        manager.processPlatformLocationForTests(location(now - 1_000L, 1f).apply { latitude = 41.0 })
        assertEquals(40.0, manager.state.value.latitude, 0.0)
        manager.processPlatformLocationForTests(location(now - 31_000L, 3f))
        assertEquals(40.0, manager.state.value.latitude, 0.0)
        manager.processPlatformLocationForTests(location(now + 3_000L, 3f))
        assertEquals(40.0, manager.state.value.latitude, 0.0)
        manager.processPlatformLocationForTests(location(now + 500L, 300f).apply { latitude = 41.0 })
        assertTrue(manager.state.value.location is LocationState.Stale)
        assertEquals(40.0, manager.state.value.latitude, 0.0)
        manager.processPlatformLocationForTests(location(now + 1_000L, 8f, provider = "usb-rtk").apply { latitude = 40.01 })
        assertEquals(40.01, manager.state.value.latitude, 0.0)
        assertEquals("usb-rtk", (manager.state.value.location as LocationState.Live).provider)
        manager.markLocationStale()
        assertTrue(manager.state.value.location is LocationState.Stale)
        assertTrue(eventLatch.await(3, java.util.concurrent.TimeUnit.SECONDS))
        assertEquals(2, events.size)
        assertTrue(events.all { it > 0L })
        manager.releaseLocationUpdates(lease)
        assertTrue(manager.state.value.location is LocationState.Cached)
        manager.processPlatformLocationForTests(location(now + 1_500L, 8f).apply { latitude = 42.0 })
        assertEquals(40.01, manager.state.value.latitude, 0.0)
    }

    @Test
    fun persistenceAndProfileTransitionsRemainAvailableWithPlatformBackend() {
        val manager = LocationSessionManager()
        val saved = mutableListOf<Pair<Double, Double>>()
        manager.initializePersistence(object : com.geoauto.app.data.LastKnownLocationStore {
            override fun load(): Pair<Double, Double>? = null
            override fun save(latitude: Double, longitude: Double) { saved += latitude to longitude }
            override fun clear() = Unit
        })
        assertTrue(manager.seedLocationForTests(40.0, -105.0))
        assertFalse(manager.seedLocationForTests(91.0, 0.0))
        manager.processFixForState(40.001, -105.0, speedMps = 0.2f, elapsedRealtimeMs = 1_000L)
        manager.processFixForState(40.002, -105.0, speedMps = 0.2f, elapsedRealtimeMs = 31_000L)
        assertEquals(GnssProfile.STATIONARY, (manager.state.value.location as LocationState.Live).gnssProfile)
        manager.processFixForState(40.003, -105.0, speedMps = 2f, elapsedRealtimeMs = 32_000L)
        assertEquals(GnssProfile.DRIVING, (manager.state.value.location as LocationState.Live).gnssProfile)
        assertTrue(saved.isNotEmpty())
        manager.clearLastKnownLocation()
        assertTrue(manager.state.value.location is LocationState.Live)
    }

    @Test
    fun coarsePermissionAllowsCoarseAccuracyAndRevocationBlocksNewLeases() {
        org.robolectric.shadows.ShadowSystemClock.advanceBy(40_000L, java.util.concurrent.TimeUnit.MILLISECONDS)
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        val manager = LocationSessionManager()
        val lease = Any()
        assertTrue(manager.acquireLocationUpdates(app, lease))
        val now = android.os.SystemClock.elapsedRealtime()
        manager.processPlatformLocationForTests(location(now, 800f, provider = "network"))
        assertTrue(manager.state.value.location is LocationState.Live)
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        assertFalse(manager.acquireLocationUpdates(app, Any()))
        manager.releaseLocationUpdates(lease)
        assertTrue(manager.state.value.location is LocationState.Cached)
    }

    @Test
    fun watchdogMarksAnIdleLiveFixStaleAndReleaseKeepsCachedCoordinates() {
        org.robolectric.shadows.ShadowSystemClock.advanceBy(40_000L, java.util.concurrent.TimeUnit.MILLISECONDS)
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val manager = LocationSessionManager()
        val lease = Any()
        assertTrue(manager.acquireLocationUpdates(app, lease))
        val now = android.os.SystemClock.elapsedRealtime()
        manager.processPlatformLocationForTests(location(now, 10f))
        assertTrue(manager.state.value.location is LocationState.Live)
        org.robolectric.shadows.ShadowSystemClock.advanceBy(35_000L, java.util.concurrent.TimeUnit.MILLISECONDS)
        val deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(4)
        while (System.nanoTime() < deadline && manager.state.value.location !is LocationState.Stale) Thread.sleep(30)
        assertTrue(manager.state.value.location is LocationState.Stale)
        manager.releaseLocationUpdates(lease)
        assertTrue(manager.state.value.location is LocationState.Cached)
    }

    private fun location(elapsedMs: Long, accuracy: Float, provider: String = "gps") = Location(provider).apply {
        latitude = 40.0; longitude = -105.0; this.accuracy = accuracy
        elapsedRealtimeNanos = elapsedMs * 1_000_000L
    }
}
