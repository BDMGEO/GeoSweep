package com.geoauto.app.location

import android.Manifest
import android.app.Application
import android.content.Context
import android.location.GnssStatus
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import androidx.core.location.GnssStatusCompat
import java.util.concurrent.TimeUnit
import java.util.concurrent.Executor
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowLocationManager
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowSystemClock

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class GnssStatusMonitorCoverageTest {

    private val app: Application
        get() = RuntimeEnvironment.getApplication()

    private val locationManager: LocationManager
        get() = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    @Test
    fun constellationMappingCoversAllKnownAndUnknownTypes() {
        assertEquals(GnssConstellation.GPS, GnssConstellation.fromCompat(GnssStatusCompat.CONSTELLATION_GPS))
        assertEquals(GnssConstellation.GALILEO, GnssConstellation.fromCompat(GnssStatusCompat.CONSTELLATION_GALILEO))
        assertEquals(GnssConstellation.GLONASS, GnssConstellation.fromCompat(GnssStatusCompat.CONSTELLATION_GLONASS))
        assertEquals(GnssConstellation.BEIDOU, GnssConstellation.fromCompat(GnssStatusCompat.CONSTELLATION_BEIDOU))
        assertEquals(GnssConstellation.QZSS, GnssConstellation.fromCompat(GnssStatusCompat.CONSTELLATION_QZSS))
        assertEquals(GnssConstellation.SBAS, GnssConstellation.fromCompat(GnssStatusCompat.CONSTELLATION_SBAS))
        assertEquals(GnssConstellation.NAVIC, GnssConstellation.fromCompat(GnssStatusCompat.CONSTELLATION_IRNSS))
        assertEquals(GnssConstellation.OTHER, GnssConstellation.fromCompat(GnssStatusCompat.CONSTELLATION_UNKNOWN))
        assertEquals(GnssConstellation.OTHER, GnssConstellation.fromCompat(99))

        assertEquals(
            listOf("GPS", "Galileo", "GLONASS", "BeiDou", "QZSS", "SBAS", "NavIC", "Other"),
            GnssConstellation.entries.map { it.label },
        )
    }

    @Test
    fun observeGnssStatusEmitsFinePermissionRequiredAndClosesWhenPermissionMissing() = runBlocking {
        val monitor = GnssStatusMonitor(app)
        assertFalse(monitor.hasFinePermission())
        assertEquals(listOf(GnssMonitorState.FinePermissionRequired), monitor.observeGnssStatus().toList())
    }

    @Test
    fun observeGnssStatusEmitsHardwareUnavailableWhenGpsProviderMissing() = runBlocking {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        Shadows.shadowOf(locationManager).removeProvider(LocationManager.GPS_PROVIDER)

        val states = GnssStatusMonitor(app).observeGnssStatus().toList()
        assertEquals(listOf(GnssMonitorState.HardwareUnavailable), states)
    }

    @Test
    fun observeGnssStatusEmitsLocationDisabledWhenGpsProviderDisabled() = runBlocking {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        Shadows.shadowOf(locationManager).setProviderEnabled(LocationManager.GPS_PROVIDER, false)

        val states = GnssStatusMonitor(app).observeGnssStatus().toList()
        assertEquals(listOf(GnssMonitorState.LocationDisabled), states)
    }

    @Test
    @Config(shadows = [FailingRegisterShadowLocationManager::class])
    fun observeGnssStatusEmitsCallbackFailedWhenRegistrationReturnsFalse() = runBlocking {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        Shadows.shadowOf(locationManager).setProviderEnabled(LocationManager.GPS_PROVIDER, true)

        val states = GnssStatusMonitor(app).observeGnssStatus().toList()
        assertEquals(listOf(GnssMonitorState.Standby, GnssMonitorState.CallbackFailed), states)
    }

    @Test
    fun observeGnssStatusTracksLifecycleSatellitesTtffAndUnregistersOnCancel() = runBlocking {
        ShadowSystemClock.advanceBy(1_500L, TimeUnit.MILLISECONDS)
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val shadowLocationManager = Shadows.shadowOf(locationManager)
        shadowLocationManager.setProviderEnabled(LocationManager.GPS_PROVIDER, true)

        val emitted = Channel<GnssMonitorState>(Channel.UNLIMITED)
        val job = launch {
            GnssStatusMonitor(app).observeGnssStatus().collect { emitted.trySend(it) }
        }
        try {
            assertEquals(GnssMonitorState.Standby, withTimeout(2_000L) { emitted.receive() })

            shadowLocationManager.simulateGnssStatusStarted()
            ShadowLooper.idleMainLooper()
            assertEquals(GnssMonitorState.Standby, withTimeout(2_000L) { emitted.receive() })

            shadowLocationManager.simulateGnssStatusFirstFix(420)
            ShadowLooper.idleMainLooper()

            val firstStatus = buildGnssStatus(
                SatelliteSpec(GnssStatus.CONSTELLATION_GPS, svid = 1, cn0DbHz = 30f, usedInFix = true),
                SatelliteSpec(GnssStatus.CONSTELLATION_GPS, svid = 2, cn0DbHz = 40f, usedInFix = true),
                SatelliteSpec(GnssStatus.CONSTELLATION_GPS, svid = 3, cn0DbHz = 0f, usedInFix = true),
                SatelliteSpec(GnssStatus.CONSTELLATION_GALILEO, svid = 4, cn0DbHz = 25f, usedInFix = false),
                SatelliteSpec(GnssStatus.CONSTELLATION_GLONASS, svid = 5, cn0DbHz = 35f, usedInFix = true),
                SatelliteSpec(GnssStatus.CONSTELLATION_BEIDOU, svid = 6, cn0DbHz = 20f, usedInFix = false),
                SatelliteSpec(GnssStatus.CONSTELLATION_QZSS, svid = 7, cn0DbHz = 22f, usedInFix = false),
                SatelliteSpec(GnssStatus.CONSTELLATION_SBAS, svid = 8, cn0DbHz = 18f, usedInFix = false),
                SatelliteSpec(GnssStatus.CONSTELLATION_IRNSS, svid = 9, cn0DbHz = 27f, usedInFix = false),
                SatelliteSpec(GnssStatus.CONSTELLATION_UNKNOWN, svid = 10, cn0DbHz = 15f, usedInFix = false),
            )
            shadowLocationManager.simulateGnssStatus(firstStatus)
            ShadowLooper.idleMainLooper()

            val active = withTimeout(2_000L) { emitted.receive() } as GnssMonitorState.Active
            assertEquals(10, active.visibleTotal)
            assertEquals(4, active.usedInFixTotal)
            assertEquals(420, active.ttffMillis)
            assertEquals(35f, active.meanUsedCn0DbHz!!, 0.01f)
            assertEquals(SystemClock.elapsedRealtime(), active.updatedAtRealtimeMs)
            assertEquals(10, active.signals.size)
            assertEquals("GPS", active.signals.first().constellation)
            assertEquals(1, active.signals.first().svid)
            assertEquals(30f, active.signals.first().cn0DbHz, 0.01f)
            assertEquals(45f, active.signals.first().elevationDeg, 0.01f)
            assertEquals(180f, active.signals.first().azimuthDeg, 0.01f)
            assertTrue(active.signals.first().used)
            assertNull(active.signals.first().carrierHz)
            assertTrue(active.signals.first().hasEphemeris)
            assertTrue(active.signals.first().hasAlmanac)
            assertEquals(
                listOf(
                    ConstellationStats(GnssConstellation.GPS, visibleCount = 3, usedInFixCount = 3),
                    ConstellationStats(GnssConstellation.GALILEO, visibleCount = 1, usedInFixCount = 0),
                    ConstellationStats(GnssConstellation.GLONASS, visibleCount = 1, usedInFixCount = 1),
                    ConstellationStats(GnssConstellation.BEIDOU, visibleCount = 1, usedInFixCount = 0),
                    ConstellationStats(GnssConstellation.QZSS, visibleCount = 1, usedInFixCount = 0),
                    ConstellationStats(GnssConstellation.SBAS, visibleCount = 1, usedInFixCount = 0),
                    ConstellationStats(GnssConstellation.NAVIC, visibleCount = 1, usedInFixCount = 0),
                    ConstellationStats(GnssConstellation.OTHER, visibleCount = 1, usedInFixCount = 0),
                ),
                active.constellations,
            )

            shadowLocationManager.simulateGnssStatusStopped()
            ShadowLooper.idleMainLooper()
            assertEquals(GnssMonitorState.Standby, withTimeout(2_000L) { emitted.receive() })

            val noPositiveUsedCn0Status = buildGnssStatus(
                SatelliteSpec(GnssStatus.CONSTELLATION_GPS, svid = 11, cn0DbHz = 0f, usedInFix = true),
                SatelliteSpec(GnssStatus.CONSTELLATION_GALILEO, svid = 12, cn0DbHz = 28f, usedInFix = false),
            )
            shadowLocationManager.simulateGnssStatus(noPositiveUsedCn0Status)
            ShadowLooper.idleMainLooper()

            val postStopActive = withTimeout(2_000L) { emitted.receive() } as GnssMonitorState.Active
            assertEquals(2, postStopActive.visibleTotal)
            assertEquals(1, postStopActive.usedInFixTotal)
            assertNull(postStopActive.ttffMillis)
            assertNull(postStopActive.meanUsedCn0DbHz)
        } finally {
            job.cancel()
            job.join()
        }

        shadowLocationManager.simulateGnssStatusStarted()
        ShadowLooper.idleMainLooper()
        assertTrue(emitted.tryReceive().isFailure)
    }

    @Test
    fun statusObserverUsesTtffCapturedBySharedForegroundSession() = runBlocking {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val shadow = Shadows.shadowOf(locationManager)
        shadow.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        GnssSessionTtff.record(735)
        val states = Channel<GnssMonitorState>(Channel.UNLIMITED)
        val job = launch { GnssStatusMonitor(app).observeGnssStatus().collect { states.trySend(it) } }
        try {
            withTimeout(2_000L) { states.receive() }
            shadow.simulateGnssStatus(buildGnssStatus(
                SatelliteSpec(GnssStatus.CONSTELLATION_GPS, 1, 32f, true),
            ))
            ShadowLooper.idleMainLooper()
            val active = withTimeout(2_000L) { states.receive() } as GnssMonitorState.Active
            assertEquals(735, active.ttffMillis)
        } finally {
            job.cancel()
            job.join()
            GnssSessionTtff.reset()
        }
    }

    @Test
    fun sharedSessionTrackerGuardsStartAndResetsTtffOnStop() {
        val tracker = GnssSessionTracker(app)
        assertFalse(tracker.start())
        assertNull(GnssSessionTtff.startedAtMs)

        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val shadow = Shadows.shadowOf(locationManager)
        shadow.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        assertTrue(tracker.start())
        assertTrue(GnssSessionTtff.startedAtMs != null)
        assertFalse(tracker.start())

        shadow.simulateGnssStatusFirstFix(815)
        ShadowLooper.idleMainLooper()
        assertEquals(815, GnssSessionTtff.currentMillis)

        tracker.stop()
        assertNull(GnssSessionTtff.currentMillis)
        assertNull(GnssSessionTtff.startedAtMs)
        tracker.stop()
    }

    private data class SatelliteSpec(
        val constellation: Int,
        val svid: Int,
        val cn0DbHz: Float,
        val usedInFix: Boolean,
    )

    private fun buildGnssStatus(vararg satellites: SatelliteSpec): GnssStatus {
        val builder = GnssStatus.Builder()
        satellites.forEach { sat ->
            builder.addSatellite(
                sat.constellation,
                sat.svid,
                sat.cn0DbHz,
                45f,
                180f,
                true,
                true,
                sat.usedInFix,
                false,
                0f,
                false,
                0f,
            )
        }
        return builder.build()
    }

    @Implements(LocationManager::class)
    class FailingRegisterShadowLocationManager : ShadowLocationManager() {
        @Implementation(minSdk = Build.VERSION_CODES.R)
        override fun registerGnssStatusCallback(
            executor: Executor,
            listener: GnssStatus.Callback,
        ): Boolean = false
    }
}
