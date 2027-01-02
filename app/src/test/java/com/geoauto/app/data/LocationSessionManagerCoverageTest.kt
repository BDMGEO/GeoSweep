package com.geoauto.app.data

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import timber.log.Timber
import org.robolectric.shadows.ShadowSystemClock

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LocationSessionManagerCoverageTest {

    private val app: Application
        get() = RuntimeEnvironment.getApplication()

    private val locationManager: LocationManager
        get() = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private val createdManagers = mutableListOf<LocationSessionManager>()

    private val logTree = Timber.DebugTree()

    @Before
    fun setUp() {
        Timber.plant(logTree)
        ShadowLog.clear()
        Shadows.shadowOf(app).denyPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        app.getSharedPreferences(SharedPreferencesLastKnownLocationStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @After
    fun tearDown() {
        Timber.uproot(logTree)
        createdManagers.forEach { it.resetForTests() }
        createdManagers.clear()
        ShadowLog.clear()
        app.getSharedPreferences(SharedPreferencesLastKnownLocationStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    private fun newManager(
        onValidFix: ((Double, Double, Float, Float, Long) -> Unit)? = null,
    ): LocationSessionManager = LocationSessionManager(onValidFix).also { createdManagers += it }

    private fun locationSample(
        latitude: Double,
        longitude: Double,
        elapsedMs: Long,
        accuracy: Float = 8f,
        speedMps: Float = 0f,
        provider: String = LocationManager.GPS_PROVIDER,
    ): Location = Location(provider).apply {
        this.latitude = latitude
        this.longitude = longitude
        this.accuracy = accuracy
        this.speed = speedMps
        this.elapsedRealtimeNanos = elapsedMs * 1_000_000L
    }

    private fun awaitCondition(timeoutMs: Long = 3_000L, predicate: () -> Boolean): Boolean {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (System.nanoTime() < deadline) {
            if (predicate()) return true
            Thread.sleep(20)
        }
        return predicate()
    }

    private fun throwingLocationContext(exceptionToThrow: RuntimeException): Context =
        object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this

            override fun getSystemService(name: String): Any? {
                if (name == Context.LOCATION_SERVICE) throw exceptionToThrow
                return super.getSystemService(name)
            }
        }

    @Test
    fun coroutineExceptionHandlerLogsUncaughtFailureFromOnValidFix() {
        runBlocking {
            ShadowSystemClock.advanceBy(60_000L, TimeUnit.MILLISECONDS)
            Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
            Shadows.shadowOf(locationManager).setProviderEnabled(LocationManager.GPS_PROVIDER, true)

            val callbackInvoked = CountDownLatch(1)
            val manager = newManager { _, _, _, _, _ ->
                callbackInvoked.countDown()
                throw IllegalStateException("simulated callback failure")
            }
            val lease = Any()
            assertTrue(manager.acquireLocationUpdates(app, lease))

            manager.processPlatformLocationForTests(
                locationSample(40.0, -105.0, SystemClock.elapsedRealtime(), speedMps = 4f),
            )
            assertTrue(callbackInvoked.await(3, TimeUnit.SECONDS))
            assertTrue(
                awaitCondition {
                    ShadowLog.getLogsForTag("LocationSessionManager")
                        .any { it.msg.contains("Uncaught coroutine failure (IllegalStateException)") }
                },
            )
            manager.releaseLocationUpdates(lease)
        }
    }

    @Test
    fun startLocationUpdatesResetsExistingLiveProfileAndHydratesFreshLastKnownLocation() {
        runBlocking {
            ShadowSystemClock.advanceBy(60_000L, TimeUnit.MILLISECONDS)
            Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
            val shadowLm = Shadows.shadowOf(locationManager)
            shadowLm.setProviderEnabled(LocationManager.GPS_PROVIDER, true)

            val now = SystemClock.elapsedRealtime()
            shadowLm.setLastKnownLocation(
                LocationManager.GPS_PROVIDER,
                locationSample(40.1234, -105.5678, now, accuracy = 10f),
            )

            // Cold start with Fallback seeds from fresh platform last-known location and persists coarsened coords
            val saved = mutableListOf<Pair<Double, Double>>()
            val store = object : LastKnownLocationStore {
                override fun load(): Pair<Double, Double>? = null
                override fun save(latitude: Double, longitude: Double) {
                    saved += latitude to longitude
                }

                override fun clear() = Unit
            }
            val coldManager = newManager()
            coldManager.initializePersistence(store)
            val coldLease = Any()
            assertTrue(coldManager.acquireLocationUpdates(app, coldLease))
            val cached = coldManager.state.value.location as LocationState.Cached
            assertEquals(40.1234, cached.latitude, 1e-6)
            assertEquals(-105.5678, cached.longitude, 1e-6)
            assertEquals(listOf(40.123 to -105.568), saved)
            coldManager.releaseLocationUpdates(coldLease)

            // Already-Live session resets gnssProfile to DRIVING and skips overwriting Live fix with cached seed
            val liveManager = newManager()
            val savedWhileLive = mutableListOf<Pair<Double, Double>>()
            liveManager.initializePersistence(object : LastKnownLocationStore {
                override fun load(): Pair<Double, Double>? = null
                override fun save(latitude: Double, longitude: Double) {
                    savedWhileLive += latitude to longitude
                }

                override fun clear() = Unit
            })
            liveManager.processFixForState(41.0, -106.0, speedMps = 0.2f, elapsedRealtimeMs = 1_000L)
            liveManager.processFixForState(41.0, -106.0, speedMps = 0.2f, elapsedRealtimeMs = 31_000L)
            assertEquals(GnssProfile.STATIONARY, (liveManager.state.value.location as LocationState.Live).gnssProfile)

            val liveLease = Any()
            assertTrue(liveManager.acquireLocationUpdates(app, liveLease))
            val liveAfterStart = liveManager.state.value.location as LocationState.Live
            assertEquals(GnssProfile.DRIVING, liveAfterStart.gnssProfile)
            assertEquals(41.0, liveAfterStart.latitude, 1e-6)
            assertTrue(savedWhileLive.none { it.first == 40.123 && it.second == -105.568 })
            liveManager.releaseLocationUpdates(liveLease)
        }
    }

    @Test
    fun startLocationUpdatesIgnoresStaleOrInvalidLastKnownLocations() {
        runBlocking {
            ShadowSystemClock.advanceBy(100_000L, TimeUnit.MILLISECONDS)
            Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
            val shadowLm = Shadows.shadowOf(locationManager)
            shadowLm.setProviderEnabled(LocationManager.GPS_PROVIDER, true)

            val now = SystemClock.elapsedRealtime()
            shadowLm.setLastKnownLocation(
                LocationManager.GPS_PROVIDER,
                locationSample(0.0, 0.0, now),
            )
            val invalidCoordManager = newManager()
            assertTrue(invalidCoordManager.acquireLocationUpdates(app, Any()))
            assertTrue(invalidCoordManager.state.value.location is LocationState.Fallback)

            shadowLm.setLastKnownLocation(
                LocationManager.GPS_PROVIDER,
                locationSample(40.0, -105.0, now - 40_000L),
            )
            val staleCoordManager = newManager()
            assertTrue(staleCoordManager.acquireLocationUpdates(app, Any()))
            assertTrue(staleCoordManager.state.value.location is LocationState.Fallback)
        }
    }

    @Test
    fun startLocationUpdatesStopsCleanlyWhenPlatformInitThrowsSecurityOrRuntimeException() {
        runBlocking {
            Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)

            val securityManager = newManager()
            securityManager.processFixForState(40.0, -105.0, speedMps = 5f, elapsedRealtimeMs = 1_000L)
            assertTrue(
                securityManager.acquireLocationUpdates(
                    throwingLocationContext(SecurityException("blocked")),
                    Any(),
                ),
            )
            assertTrue(securityManager.state.value.location is LocationState.Cached)

            val runtimeManager = newManager()
            runtimeManager.processFixForState(40.0, -105.0, speedMps = 5f, elapsedRealtimeMs = 1_000L)
            assertTrue(
                runtimeManager.acquireLocationUpdates(
                    throwingLocationContext(IllegalStateException("missing location service")),
                    Any(),
                ),
            )
            assertTrue(runtimeManager.state.value.location is LocationState.Cached)
        }
    }

    @Test
    fun observeLocationsMarksStaleOnRuntimeExceptionAndStopsOnSecurityException() {
        runBlocking {
            ShadowSystemClock.advanceBy(60_000L, TimeUnit.MILLISECONDS)
            Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
            val shadowLm = Shadows.shadowOf(locationManager)

            // No enabled providers -> PlatformLocationSource.observeLocation closes with IllegalStateException
            listOf(
                LocationManager.FUSED_PROVIDER,
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER,
            ).forEach { shadowLm.setProviderEnabled(it, false) }

            val runtimeManager = newManager()
            runtimeManager.processFixForState(40.0, -105.0, speedMps = 5f, elapsedRealtimeMs = 1_000L)
            val runtimeLease = Any()
            assertTrue(runtimeManager.acquireLocationUpdates(app, runtimeLease))
            assertTrue(awaitCondition { runtimeManager.state.value.location is LocationState.Stale })
            runtimeManager.releaseLocationUpdates(runtimeLease)

            // Enabled provider -> listener triggers SecurityException when fine permission is revoked mid-session
            shadowLm.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
            val securityManager = newManager()
            val securityLease = Any()
            assertTrue(securityManager.acquireLocationUpdates(app, securityLease))
            assertTrue(awaitCondition { shadowLm.locationUpdateListeners.isNotEmpty() })

            val t0 = SystemClock.elapsedRealtime()
            shadowLm.simulateLocation(locationSample(40.01, -105.01, t0, speedMps = 5f))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertTrue(awaitCondition { securityManager.state.value.location is LocationState.Live })

            Shadows.shadowOf(app).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
            ShadowSystemClock.advanceBy(1_000L, TimeUnit.MILLISECONDS)
            shadowLm.simulateLocation(locationSample(40.02, -105.02, t0 + 1_000L, speedMps = 5f))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertTrue(awaitCondition { securityManager.state.value.location is LocationState.Cached })
        }
    }

    @Test
    fun applyLocationSampleReObservesWithStationaryPowerProfileAndSupportsDefaultArgs() {
        runBlocking {
            ShadowSystemClock.advanceBy(60_000L, TimeUnit.MILLISECONDS)
            Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
            val shadowLm = Shadows.shadowOf(locationManager)
            shadowLm.setProviderEnabled(LocationManager.GPS_PROVIDER, true)

            val manager = newManager()
            val lease = Any()
            assertTrue(manager.acquireLocationUpdates(app, lease))
            assertTrue(awaitCondition { shadowLm.locationUpdateListeners.isNotEmpty() })

            val t0 = SystemClock.elapsedRealtime()
            manager.processPlatformLocationForTests(
                locationSample(40.0, -105.0, t0, speedMps = 0.2f),
            )
            assertEquals(GnssProfile.DRIVING, (manager.state.value.location as LocationState.Live).gnssProfile)

            ShadowSystemClock.advanceBy(31_000L, TimeUnit.MILLISECONDS)
            manager.processPlatformLocationForTests(
                locationSample(40.0001, -105.0, t0 + 31_000L, speedMps = 0.2f),
            )
            assertEquals(GnssProfile.STATIONARY, (manager.state.value.location as LocationState.Live).gnssProfile)

            manager.processPlatformLocationForTests(
                locationSample(40.001, -105.0, t0 + 32_000L, speedMps = 3.0f),
            )
            assertEquals(GnssProfile.DRIVING, (manager.state.value.location as LocationState.Live).gnssProfile)
            manager.releaseLocationUpdates(lease)

            val defaultArgsManager = newManager()
            defaultArgsManager.processFixForState(39.5, -104.5)
            val live = defaultArgsManager.state.value.location as LocationState.Live
            assertEquals(39.5, live.latitude, 1e-6)
            assertEquals(-104.5, live.longitude, 1e-6)
            assertEquals(0f, live.speedMps, 0f)
        }
    }
}
