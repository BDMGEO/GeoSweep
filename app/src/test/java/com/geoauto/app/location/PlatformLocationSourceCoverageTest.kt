package com.geoauto.app.location

import android.Manifest
import android.app.Application
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import java.util.concurrent.Executor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PlatformLocationSourceCoverageTest {

    private val app: Application
        get() = RuntimeEnvironment.getApplication()

    private val locationManager: LocationManager
        get() = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    @Test
    fun getBestLastKnownLocationReturnsNullWithoutPermissionAndSelectsBestAvailableFix() {
        val source = PlatformLocationSource(app)
        assertNull(source.getBestLastKnownLocation())

        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val shadowLocationManager = Shadows.shadowOf(locationManager)
        shadowLocationManager.setProviderEnabled(LocationManager.FUSED_PROVIDER, false)
        shadowLocationManager.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        shadowLocationManager.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        shadowLocationManager.setProviderEnabled(LocationManager.PASSIVE_PROVIDER, true)

        val gpsFix = location(elapsedMs = 15_000L, accuracy = 8f, provider = LocationManager.GPS_PROVIDER)
        val worsePassiveFix = location(elapsedMs = 5_000L, accuracy = 25f, provider = LocationManager.PASSIVE_PROVIDER)
        shadowLocationManager.setLastKnownLocation(LocationManager.GPS_PROVIDER, gpsFix)
        shadowLocationManager.setLastKnownLocation(LocationManager.PASSIVE_PROVIDER, worsePassiveFix)

        val best = source.getBestLastKnownLocation()
        assertNotNull(best)
        assertEquals(LocationManager.GPS_PROVIDER, best!!.provider)
        assertEquals(15_000L * 1_000_000L, best.elapsedRealtimeNanos)
    }

    @Test
    fun selectedProviderNamesExcludesGpsWithoutFinePermissionAndIncludesAllWhenGranted() {
        val shadowLocationManager = Shadows.shadowOf(locationManager)
        shadowLocationManager.setProviderEnabled(LocationManager.FUSED_PROVIDER, true)
        shadowLocationManager.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        shadowLocationManager.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        shadowLocationManager.setProviderEnabled(LocationManager.PASSIVE_PROVIDER, false)

        val source = PlatformLocationSource(app)
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        assertEquals(
            listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER),
            source.selectedProviderNames(),
        )

        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        assertEquals(
            listOf(
                LocationManager.FUSED_PROVIDER,
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
            ),
            source.selectedProviderNames(),
        )
    }

    @Test
    fun observeLocationClosesWithSecurityExceptionWhenPermissionMissing() = runBlocking {
        val failure = runCatching {
            PlatformLocationSource(app).observeLocation(LocationPowerProfile.BALANCED).toList()
        }.exceptionOrNull()

        assertTrue(failure is SecurityException)
        assertEquals("Location permission was revoked", failure?.message)
    }

    @Test
    fun observeLocationClosesWithIllegalStateWhenNoPermittedProviderIsEnabled() = runBlocking {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        val shadowLocationManager = Shadows.shadowOf(locationManager)
        shadowLocationManager.setProviderEnabled(LocationManager.FUSED_PROVIDER, false)
        shadowLocationManager.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        shadowLocationManager.setProviderEnabled(LocationManager.NETWORK_PROVIDER, false)
        shadowLocationManager.setProviderEnabled(LocationManager.PASSIVE_PROVIDER, false)

        val failure = runCatching {
            PlatformLocationSource(app).observeLocation(LocationPowerProfile.BALANCED).toList()
        }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertEquals("No enabled permitted location provider", failure?.message)
    }

    @Test
    @Config(shadows = [FailingRequestShadowLocationManager::class])
    fun observeLocationClosesWithIllegalStateWhenProviderRegistrationFails() = runBlocking {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val shadowLocationManager = Shadows.shadowOf(locationManager)
        shadowLocationManager.setProviderEnabled(LocationManager.FUSED_PROVIDER, false)
        shadowLocationManager.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        shadowLocationManager.setProviderEnabled(LocationManager.NETWORK_PROVIDER, false)
        shadowLocationManager.setProviderEnabled(LocationManager.PASSIVE_PROVIDER, false)

        val failure = runCatching {
            PlatformLocationSource(app).observeLocation(LocationPowerProfile.BALANCED).toList()
        }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertEquals("Location provider registration failed", failure?.message)
    }

    @Test
    fun observeLocationEmitsBetterFixesIgnoresWorseFixesAndUnregistersOnCancel() = runBlocking {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val shadowLocationManager = Shadows.shadowOf(locationManager)
        shadowLocationManager.setProviderEnabled(LocationManager.FUSED_PROVIDER, false)
        shadowLocationManager.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        shadowLocationManager.setProviderEnabled(LocationManager.NETWORK_PROVIDER, false)
        shadowLocationManager.setProviderEnabled(LocationManager.PASSIVE_PROVIDER, false)

        val emitted = Channel<Location>(Channel.UNLIMITED)
        val job = launch {
            PlatformLocationSource(app).observeLocation(LocationPowerProfile.ACTIVE_HUD).collect {
                emitted.trySend(it)
            }
        }
        try {
            withTimeout(2_000L) {
                while (shadowLocationManager.locationUpdateListeners.isEmpty()) {
                    yield()
                }
            }

            val firstFix = location(elapsedMs = 10_000L, accuracy = 10f, provider = LocationManager.GPS_PROVIDER)
            shadowLocationManager.simulateLocation(firstFix)
            ShadowLooper.idleMainLooper()
            assertEquals(10_000L * 1_000_000L, withTimeout(2_000L) { emitted.receive() }.elapsedRealtimeNanos)

            // Advance past minUpdateIntervalMillis (1s for ACTIVE_HUD) so ShadowLocationManager delivers it,
            // while remaining within the 20s window and >100m worse so isBetterLocation returns false.
            val worseFix = location(elapsedMs = 12_000L, accuracy = 200f, provider = LocationManager.GPS_PROVIDER)
            shadowLocationManager.simulateLocation(worseFix)
            ShadowLooper.idleMainLooper()
            assertTrue(emitted.tryReceive().isFailure)

            val betterFix = location(elapsedMs = 14_000L, accuracy = 5f, provider = LocationManager.GPS_PROVIDER)
            shadowLocationManager.simulateLocation(betterFix)
            ShadowLooper.idleMainLooper()
            assertEquals(14_000L * 1_000_000L, withTimeout(2_000L) { emitted.receive() }.elapsedRealtimeNanos)
        } finally {
            job.cancel()
            job.join()
        }

        assertTrue(shadowLocationManager.locationUpdateListeners.isEmpty())
    }

    @Test
    fun observeLocationClosesWhenCoarsePermissionIsRevokedDuringTracking() = runBlocking {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val shadowLocationManager = Shadows.shadowOf(locationManager)
        shadowLocationManager.setProviderEnabled(LocationManager.FUSED_PROVIDER, false)
        shadowLocationManager.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        shadowLocationManager.setProviderEnabled(LocationManager.NETWORK_PROVIDER, false)
        shadowLocationManager.setProviderEnabled(LocationManager.PASSIVE_PROVIDER, false)

        val failureDeferred = CompletableDeferred<Throwable?>()
        val job = launch {
            try {
                PlatformLocationSource(app).observeLocation(LocationPowerProfile.ACTIVE_HUD).collect { }
                failureDeferred.complete(null)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                failureDeferred.complete(t)
            }
        }
        try {
            withTimeout(2_000L) {
                while (shadowLocationManager.locationUpdateListeners.isEmpty()) {
                    yield()
                }
            }

            Shadows.shadowOf(app).denyPermissions(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            )
            shadowLocationManager.simulateLocation(
                location(elapsedMs = 10_000L, accuracy = 10f, provider = LocationManager.GPS_PROVIDER),
            )
            ShadowLooper.idleMainLooper()

            val failure = withTimeout(2_000L) { failureDeferred.await() }
            assertTrue(failure is SecurityException)
            assertEquals("Location permission changed during tracking", failure?.message)
        } finally {
            job.cancel()
            job.join()
        }
    }

    @Test
    fun observeLocationClosesWhenFinePermissionChangesDuringCoarseTracking() = runBlocking {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        val shadowLocationManager = Shadows.shadowOf(locationManager)
        shadowLocationManager.setProviderEnabled(LocationManager.FUSED_PROVIDER, false)
        shadowLocationManager.setProviderEnabled(LocationManager.GPS_PROVIDER, false)
        shadowLocationManager.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        shadowLocationManager.setProviderEnabled(LocationManager.PASSIVE_PROVIDER, false)

        val failureDeferred = CompletableDeferred<Throwable?>()
        val job = launch {
            try {
                PlatformLocationSource(app).observeLocation(LocationPowerProfile.BALANCED).collect { }
                failureDeferred.complete(null)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                failureDeferred.complete(t)
            }
        }
        try {
            withTimeout(2_000L) {
                while (shadowLocationManager.locationUpdateListeners.isEmpty()) {
                    yield()
                }
            }

            Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
            shadowLocationManager.simulateLocation(
                location(elapsedMs = 10_000L, accuracy = 50f, provider = LocationManager.NETWORK_PROVIDER),
            )
            ShadowLooper.idleMainLooper()

            val failure = withTimeout(2_000L) { failureDeferred.await() }
            assertTrue(failure is SecurityException)
            assertEquals("Location permission changed during tracking", failure?.message)
        } finally {
            job.cancel()
            job.join()
        }
    }

    @Test
    fun isBetterLocationRejectsSignificantlyWorseOrDifferentProviderLessAccurateFixes() {
        val current = location(elapsedMs = 10_000L, accuracy = 15f, provider = LocationManager.GPS_PROVIDER)

        assertTrue(PlatformLocationSource.isBetterLocation(current, null))
        assertTrue(
            PlatformLocationSource.isBetterLocation(
                location(elapsedMs = 35_000L, accuracy = 500f, provider = LocationManager.NETWORK_PROVIDER),
                current,
            ),
        )
        assertFalse(
            PlatformLocationSource.isBetterLocation(
                location(elapsedMs = 9_000L, accuracy = 1f, provider = LocationManager.GPS_PROVIDER),
                current,
            ),
        )
        assertTrue(
            PlatformLocationSource.isBetterLocation(
                location(elapsedMs = 12_000L, accuracy = 15f, provider = LocationManager.NETWORK_PROVIDER),
                current,
            ),
        )
        assertFalse(
            PlatformLocationSource.isBetterLocation(
                location(elapsedMs = 12_000L, accuracy = 200f, provider = LocationManager.GPS_PROVIDER),
                current,
            ),
        )
        assertFalse(
            PlatformLocationSource.isBetterLocation(
                location(elapsedMs = 12_000L, accuracy = 25f, provider = LocationManager.NETWORK_PROVIDER),
                current,
            ),
        )
        assertFalse(
            PlatformLocationSource.isBetterLocation(
                location(elapsedMs = 10_000L, accuracy = 15f, provider = LocationManager.GPS_PROVIDER),
                current,
            ),
        )
        assertFalse(
            PlatformLocationSource.isBetterLocation(
                location(elapsedMs = 12_000L, accuracy = null, provider = LocationManager.NETWORK_PROVIDER),
                current,
            ),
        )
        assertTrue(
            PlatformLocationSource.isBetterLocation(
                current,
                location(elapsedMs = 10_000L, accuracy = null, provider = LocationManager.NETWORK_PROVIDER),
            ),
        )
    }

    private fun location(
        elapsedMs: Long,
        accuracy: Float?,
        provider: String,
    ): Location = Location(provider).apply {
        latitude = 40.0
        longitude = -105.0
        if (accuracy != null) {
            this.accuracy = accuracy
        }
        elapsedRealtimeNanos = elapsedMs * 1_000_000L
    }

    @Implements(LocationManager::class)
    class FailingRequestShadowLocationManager : ShadowLocationManager() {
        @Implementation(minSdk = Build.VERSION_CODES.S)
        override fun requestLocationUpdates(
            provider: String,
            locationRequest: LocationRequest,
            executor: Executor,
            listener: LocationListener,
        ) {
            throw SecurityException("Simulated provider registration failure")
        }
    }
}
