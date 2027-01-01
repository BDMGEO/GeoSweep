package com.geoauto.app.data

import android.Manifest
import android.content.Context
import android.location.Location
import com.geoauto.app.data.network.NoOgcCredentialProvider
import com.geoauto.app.geo.GeoPoint
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class LocationAndRepoBehaviorTest {

    private val app get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        app.getSharedPreferences(SharedPreferencesLastKnownLocationStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        Shadows.shadowOf(app).denyPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        LiveGeoRepository.attach(
            locationSession = LocationSessionManager(),
            configStore = OgcConfigStore(),
            identifyService = PointIdentifyService(OkHttpClient(), NoOgcCredentialProvider),
        )
        LiveGeoRepository.resetForTests()
    }

    @After
    fun tearDown() {
        LiveGeoRepository.resetForTests()
        if (com.geoauto.app.AppServicesContainer.isInitialized) {
            LiveGeoRepository.attach(
                locationSession = com.geoauto.app.AppServicesContainer.locationSessionManager,
                configStore = com.geoauto.app.AppServicesContainer.ogcConfigStore,
                identifyService = com.geoauto.app.AppServicesContainer.pointIdentifyService,
            )
        } else {
            LiveGeoRepository.attach(
                locationSession = LocationSessionManager(),
                configStore = OgcConfigStore(),
                identifyService = PointIdentifyService(OkHttpClient(), NoOgcCredentialProvider),
            )
        }
        app.getSharedPreferences(SharedPreferencesLastKnownLocationStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test
    fun locationSessionState_derivedPropertiesMatchEveryLocationVariant() {
        val fallback = LocationSessionState(location = LocationState.Fallback(39.0, -75.0))
        assertFalse(fallback.hasGpsFix)
        assertFalse(fallback.hasCachedLocation)
        assertFalse(fallback.locationStale)
        assertEquals(0f, fallback.bearing, 0f)

        val cached = LocationSessionState(location = LocationState.Cached(40.0, -105.0))
        assertFalse(cached.hasGpsFix)
        assertTrue(cached.hasCachedLocation)
        assertFalse(cached.locationStale)
        assertEquals(0f, cached.bearing, 0f)

        val live = LocationSessionState(
            location = LocationState.Live(40.0, -105.0, bearing = 135f, speedMps = 12f),
        )
        assertTrue(live.hasGpsFix)
        assertTrue(live.hasCachedLocation)
        assertFalse(live.locationStale)
        assertEquals(135f, live.bearing, 0f)

        val stale = LocationSessionState(
            location = LocationState.Stale(40.0, -105.0, bearing = 270f, speedMps = 0f),
        )
        assertTrue(stale.hasGpsFix)
        assertTrue(stale.hasCachedLocation)
        assertTrue(stale.locationStale)
        assertEquals(270f, stale.bearing, 0f)
    }

    @Test
    fun locationSessionManager_refcountsIdentityLeasesAndRequiresPermission() {
        val manager = LocationSessionManager()
        val phoneConsumer = Any()
        val carConsumer = Any()

        // Without location permission, acquire fails cleanly
        assertFalse(manager.acquireLocationUpdates(app, phoneConsumer))
        assertFalse(LiveGeoRepository.hasLocationPermission(app))

        // Grant coarse permission -> acquire succeeds
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        assertTrue(LiveGeoRepository.hasLocationPermission(app))
        assertTrue(manager.acquireLocationUpdates(app, phoneConsumer))
        // Repeated acquire for same consumer is idempotent
        assertTrue(manager.acquireLocationUpdates(app, phoneConsumer))
        // Overlapping second consumer shares the active session
        assertTrue(manager.acquireLocationUpdates(app, carConsumer))

        manager.processFixForState(40.015, -105.2705, bearingDegrees = 90f, speedMps = 8f, elapsedRealtimeMs = 1_000L)
        assertTrue(manager.state.value.location is LocationState.Live)

        // Releasing first consumer keeps session live while second consumer holds lease
        manager.releaseLocationUpdates(phoneConsumer)
        assertTrue(manager.state.value.location is LocationState.Live)

        // Releasing final consumer stops session and transitions Live -> Cached
        manager.releaseLocationUpdates(carConsumer)
        assertTrue(manager.state.value.location is LocationState.Cached)
        assertFalse(manager.state.value.hasGpsFix)
    }

    @Test
    fun locationSessionManager_legacyStartStopWithFinePermissionAndSanitizesVelocityAndBearing() {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val manager = LocationSessionManager()
        manager.startLocationUpdates(app)

        manager.processFixForState(
            latitude = 39.7392,
            longitude = -104.9903,
            bearingDegrees = 180f,
            speedMps = -5f, // negative sanitized to 0f
            elapsedRealtimeMs = 10_000L,
        )
        val first = manager.state.value.location as LocationState.Live
        assertEquals(180f, first.bearing, 0f)
        assertEquals(0f, first.speedMps, 0f)

        // Non-finite bearing retains previous bearing; NaN speed sanitizes to 0f
        manager.processFixForState(
            latitude = 39.7400,
            longitude = -104.9910,
            bearingDegrees = Float.NaN,
            speedMps = Float.NaN,
            elapsedRealtimeMs = 12_000L,
        )
        val second = manager.state.value.location as LocationState.Live
        assertEquals(180f, second.bearing, 0f)
        assertEquals(0f, second.speedMps, 0f)

        // Dwell timer resets if speed spikes >= 1.0 m/s before 30s
        manager.processFixForState(39.7401, -104.9910, speedMps = 0.2f, elapsedRealtimeMs = 20_000L)
        manager.processFixForState(39.7402, -104.9910, speedMps = 1.2f, elapsedRealtimeMs = 35_000L) // resets dwell
        manager.processFixForState(39.7402, -104.9910, speedMps = 0.2f, elapsedRealtimeMs = 40_000L) // restarts dwell
        manager.processFixForState(39.7402, -104.9910, speedMps = 0.2f, elapsedRealtimeMs = 69_999L)
        assertEquals(GnssProfile.DRIVING, (manager.state.value.location as LocationState.Live).gnssProfile)
        manager.processFixForState(39.7402, -104.9910, speedMps = 0.2f, elapsedRealtimeMs = 70_000L)
        assertEquals(GnssProfile.STATIONARY, (manager.state.value.location as LocationState.Live).gnssProfile)

        manager.stopLocationUpdates()
        assertTrue(manager.state.value.location is LocationState.Cached)
    }

    @Test
    fun locationSessionManager_sharedPreferencesPersistenceHydratesCoarsenedAndClearsCleanly() {
        val firstSession = LocationSessionManager()
        firstSession.initializePersistence(app)
        firstSession.processFixForState(40.123456, -105.678912, speedMps = 5f, elapsedRealtimeMs = 1_000L)

        val secondSession = LocationSessionManager()
        secondSession.initializePersistence(app)
        val cached = secondSession.state.value.location as LocationState.Cached
        assertEquals(40.123, cached.latitude, 0.0001)
        assertEquals(-105.679, cached.longitude, 0.0001)

        // clearLastKnownLocation downgrades Cached -> Fallback and clears SharedPreferences
        secondSession.clearLastKnownLocation()
        assertTrue(secondSession.state.value.location is LocationState.Fallback)

        val thirdSession = LocationSessionManager()
        thirdSession.initializePersistence(app)
        assertTrue(thirdSession.state.value.location is LocationState.Fallback)

        // Live fix is NOT downgraded by clearLastKnownLocation
        thirdSession.processFixForState(40.5, -105.5, speedMps = 5f, elapsedRealtimeMs = 2_000L)
        thirdSession.clearLastKnownLocation()
        assertTrue(thirdSession.state.value.location is LocationState.Live)

        // Failing store load and invalid stored coords are ignored gracefully
        val brokenStore = object : LastKnownLocationStore {
            override fun load(): Pair<Double, Double>? = error("disk error")
            override fun save(latitude: Double, longitude: Double) = Unit
            override fun clear() = Unit
        }
        val fourthSession = LocationSessionManager()
        fourthSession.initializePersistence(brokenStore)
        assertTrue(fourthSession.state.value.location is LocationState.Fallback)
    }

    @Test
    fun liveGeoRepository_privacyMovementNeverAutoQueriesEdrAndConfigureUpdatesState() {
        val httpCalls = AtomicInteger(0)
        val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            httpCalls.incrementAndGet()
            jsonResponse(chain, """{"current":{"temperature_2m":15.0}}""")
        }).build()

        val loc = LocationSessionManager()
        val cfg = OgcConfigStore()
        val idService = PointIdentifyService(http, NoOgcCredentialProvider)
        LiveGeoRepository.attach(loc, cfg, idService)

        assertSame(loc, LiveGeoRepository.locationSession)
        assertSame(cfg, LiveGeoRepository.configStore)
        assertSame(idService, LiveGeoRepository.identifyService)

        // Moving 50+ km must NEVER trigger an automatic EDR request
        LiveGeoRepository.processFixForState(39.0, -105.0, speedMps = 25f, elapsedRealtimeMs = 1_000L)
        LiveGeoRepository.processFixForState(39.5, -105.0, speedMps = 25f, elapsedRealtimeMs = 5_000L)
        assertEquals(0, httpCalls.get())
        assertTrue(LiveGeoRepository.state.value.identify is IdentifyState.Idle)

        // Configuration updates project immediately
        val layer = MapLayerConfig(
            id = "radar",
            name = "Radar",
            urlTemplate = "https://tiles.example.org/{z}/{y}/{x}.png",
            type = MapLayerType.RASTER,
            cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
            enabled = true,
        )
        LiveGeoRepository.configureEdrEndpoint("https://edr.example.org", "surface")
        LiveGeoRepository.configureOgcLayers("https://ogc.example.org", listOf(layer))
        assertEquals("https://edr.example.org", LiveGeoRepository.state.value.edrBaseUrl)
        assertEquals("surface", LiveGeoRepository.state.value.edrCollectionId)
        assertEquals("https://ogc.example.org", LiveGeoRepository.state.value.ogcBaseUrl)
        assertEquals(listOf(layer), LiveGeoRepository.state.value.ogcLayers)

        assertThrows(IllegalArgumentException::class.java) {
            LiveGeoRepository.configureEdrEndpoint("   ", "surface")
        }
        assertThrows(IllegalArgumentException::class.java) {
            LiveGeoRepository.configureOgcLayers("   ", emptyList())
        }
    }

    @Test
    fun liveGeoRepository_identifySupersedesPreviousInFlightRequestAndPublishesOutcome() {
        val firstStarted = CountDownLatch(1)
        val allowFirstFinish = CountDownLatch(1)
        val callCount = AtomicInteger(0)

        val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val n = callCount.incrementAndGet()
            if (n == 1) {
                firstStarted.countDown()
                allowFirstFinish.await(3, TimeUnit.SECONDS)
                throw IOException("first canceled")
            }
            jsonResponse(
                chain,
                if (chain.request().url.encodedPath.startsWith("/points/")) {
                    """{"properties":{"forecastHourly":"https://api.weather.gov/gridpoints/BOU/1,1/forecast/hourly"}}"""
                } else {
                    """{"properties":{"periods":[{"startTime":"2026-12-29T18:00:00Z","temperature":18.5,"temperatureUnit":"C"}]}}"""
                },
            )
        }).build()

        LiveGeoRepository.attach(
            locationSession = LocationSessionManager(),
            configStore = OgcConfigStore(),
            identifyService = PointIdentifyService(http, NoOgcCredentialProvider),
        )
        // Use a supported US point so both requests exercise the NWS request lifecycle.
        val req1 = LiveGeoRepository.identifyAt(GeoPoint(latitude = 39.0, longitude = -105.0))
        assertTrue(LiveGeoRepository.state.value.identify is IdentifyState.Loading)
        assertEquals(req1, LiveGeoRepository.state.value.identifyRequestId)
        assertTrue(firstStarted.await(3, TimeUnit.SECONDS))

        // Second identify cancels req1 and publishes its own Loading immediately
        val req2 = LiveGeoRepository.identifyAt(lon = -104.0, lat = 40.0)
        assertTrue(req2 > req1)
        assertEquals(req2, LiveGeoRepository.state.value.identifyRequestId)
        allowFirstFinish.countDown()

        val finalState = awaitIdentifyDone(req2)
        assertTrue("Expected Succeeded but got $finalState", finalState is IdentifyState.Succeeded)
        assertEquals(req2, finalState.requestId)
        assertNotNull(LiveGeoRepository.state.value.lastIdentifyCoverage)
        assertTrue(LiveGeoRepository.state.value.identifyAttribution.orEmpty().startsWith("NOAA / NWS Grid Forecast"))
    }

    @Test
    fun liveGeoRepository_identifyExplicitlyAndCurrentPositionHandleOfflineAndPersistenceWrappers() {
        val http = OkHttpClient.Builder().addInterceptor(Interceptor {
            throw IOException("network down")
        }).build()

        LiveGeoRepository.attach(
            locationSession = LocationSessionManager(),
            configStore = OgcConfigStore(),
            identifyService = PointIdentifyService(http, NoOgcCredentialProvider),
        )
        LiveGeoRepository.initializePersistence(app)
        LiveGeoRepository.processFixForState(40.0, -105.0, speedMps = 3f, elapsedRealtimeMs = 1_000L)
        LiveGeoRepository.identifyCurrentPosition()

        val reqId = LiveGeoRepository.state.value.identifyRequestId
        val outcome = awaitIdentifyDone(reqId)
        assertTrue("Expected Offline but got $outcome", outcome is IdentifyState.Offline)

        LiveGeoRepository.identifyExplicitlyAt(-104.0, 39.0)
        val reqId2 = LiveGeoRepository.state.value.identifyRequestId
        assertTrue(reqId2 > reqId)
        assertTrue(awaitIdentifyDone(reqId2) is IdentifyState.Offline)

        LiveGeoRepository.startLocationUpdates(app)
        LiveGeoRepository.stopLocationUpdates()
        assertFalse(LiveGeoRepository.acquireLocationUpdates(app, Any()))
    }

    @Test
    fun locationSessionManager_persistenceThresholdErrorResilienceMarkStaleAndReset() {
        val savedCoords = mutableListOf<Pair<Double, Double>>()
        var throwOnSave = false
        var throwOnClear = false
        val store = object : LastKnownLocationStore {
            override fun load(): Pair<Double, Double>? = null
            override fun save(latitude: Double, longitude: Double) {
                if (throwOnSave) throw IllegalStateException("disk full")
                savedCoords += latitude to longitude
            }

            override fun clear() {
                if (throwOnClear) throw IllegalStateException("clear error")
            }
        }

        val manager = LocationSessionManager()
        manager.initializePersistence(store)

        // Invalid seeds rejected; valid seed persists coarsened coords
        assertFalse(manager.seedLocationForTests(0.0, 0.0))
        assertFalse(manager.seedLocationForTests(95.0, 0.0))
        assertTrue(manager.seedLocationForTests(40.1234, -105.5678))
        assertEquals(1, savedCoords.size)
        assertEquals(40.123, savedCoords[0].first, 1e-6)
        assertEquals(-105.568, savedCoords[0].second, 1e-6)

        // Fix < 250m from last persisted does not trigger another store.save
        manager.processFixForState(40.1238, -105.5678, speedMps = 2f, elapsedRealtimeMs = 1_000L)
        assertEquals(1, savedCoords.size)

        // seedLocationForTests refuses to overwrite an active Live fix
        assertFalse(manager.seedLocationForTests(41.0, -106.0))

        // Fix > 250m triggers another save; throwing store.save is caught cleanly
        manager.processFixForState(40.1300, -105.5678, speedMps = 2f, elapsedRealtimeMs = 2_000L)
        assertEquals(2, savedCoords.size)

        throwOnSave = true
        manager.processFixForState(40.1500, -105.5678, speedMps = 2f, elapsedRealtimeMs = 3_000L)

        // markLocationStale transitions Live -> Stale; calling again is a no-op
        manager.markLocationStale()
        assertTrue(manager.state.value.location is LocationState.Stale)
        manager.markLocationStale()
        assertTrue(manager.state.value.location is LocationState.Stale)

        // Throwing clear does not crash; resetForTests restores Fallback
        throwOnClear = true
        manager.clearLastKnownLocation()
        manager.resetForTests()
        assertTrue(manager.state.value.location is LocationState.Fallback)
    }

    @Test
    fun liveGeoModels_helpersAndDerivedPropertiesCoverAllBoundaryCases() {
        assertFalse(isLocationSampleFresh(0L, 1_000L))
        assertFalse(isLocationSampleFresh(1_000L, -1L))
        assertTrue(isLocationSampleFresh(1_000L, 31_000L))
        assertFalse(isLocationSampleFresh(1_000L, 31_001L))
        assertTrue(isLocationSampleFresh(3_000L, 1_000L))
        assertFalse(isLocationSampleFresh(3_001L, 1_000L))

        assertFalse(shouldRetainPosition(fine = true, hasFix = true, accuracyMeters = null))
        assertFalse(shouldRetainPosition(fine = true, hasFix = true, accuracyMeters = 250f))
        assertTrue(shouldRetainPosition(fine = true, hasFix = true, accuracyMeters = 250.1f))
        assertFalse(shouldRetainPosition(fine = false, hasFix = true, accuracyMeters = 2_000f))
        assertFalse(shouldRetainPosition(fine = true, hasFix = false, accuracyMeters = 500f))
        assertTrue(shouldRetainPosition(fine = false, hasFix = false, accuracyMeters = -0.1f))
        assertTrue(shouldRetainPosition(fine = false, hasFix = false, accuracyMeters = Float.NaN))

        assertTrue(shouldStopForCallbackFailure(3L, 3L))
        assertFalse(shouldStopForCallbackFailure(2L, 3L))

        assertFalse(isValidGeoCoordinate(0.0, 0.0))
        assertTrue(isValidGeoCoordinate(0.0, 10.0))
        assertTrue(isValidGeoCoordinate(90.0, -180.0))
        assertFalse(isValidGeoCoordinate(90.1, 0.0))
        assertFalse(isValidGeoCoordinate(Double.NaN, 0.0))

        val staleGeo = LiveGeoState(
            location = LocationState.Stale(40.0, -105.0, bearing = 45f, speedMps = 3.5f, lastFixTimestampMs = 999L),
            identify = IdentifyState.Loading(requestId = 7L, attribution = "NWS", summary = "Loading"),
        )
        assertEquals(45f, staleGeo.bearing, 0f)
        assertEquals(3.5f, staleGeo.speedMps, 0f)
        assertEquals(999L, staleGeo.lastFixTimestampMs)
        assertTrue(staleGeo.locationStale)
        assertTrue(staleGeo.isIdentifying)
        assertEquals(GnssProfile.DRIVING, staleGeo.gnssProfile)
        assertNull(staleGeo.lastEdrResult)
    }

    @Test
    fun liveGeoRepository_delegatesPersistenceSeedAcquireReleaseClearAndStaleToStateFlow() {
        val savedCoords = mutableListOf<Pair<Double, Double>>()
        var clearCount = 0
        val store = object : LastKnownLocationStore {
            override fun load(): Pair<Double, Double> = 39.5 to -104.5
            override fun save(latitude: Double, longitude: Double) {
                savedCoords += latitude to longitude
            }

            override fun clear() {
                clearCount++
            }
        }

        LiveGeoRepository.initializePersistence(store)
        val hydrated = LiveGeoRepository.state.value.location as LocationState.Cached
        assertEquals(39.5, hydrated.latitude, 1e-6)
        assertEquals(-104.5, hydrated.longitude, 1e-6)

        LiveGeoRepository.clearLastKnownLocation()
        assertEquals(1, clearCount)
        assertTrue(LiveGeoRepository.state.value.location is LocationState.Fallback)

        assertFalse(LiveGeoRepository.seedLocationForTests(0.0, 0.0))
        assertTrue(LiveGeoRepository.seedLocationForTests(40.1234, -105.5678))
        assertTrue(LiveGeoRepository.state.value.location is LocationState.Cached)
        assertEquals(1, savedCoords.size)
        assertEquals(40.123, savedCoords[0].first, 1e-6)
        assertEquals(-105.568, savedCoords[0].second, 1e-6)

        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val consumer = Any()
        assertTrue(LiveGeoRepository.acquireLocationUpdates(app, consumer))

        LiveGeoRepository.processFixForState(40.25, -105.75, bearingDegrees = 90f, speedMps = 10f, elapsedRealtimeMs = 1_000L)
        assertTrue(LiveGeoRepository.state.value.location is LocationState.Live)

        LiveGeoRepository.markLocationStale()
        assertTrue(LiveGeoRepository.state.value.location is LocationState.Stale)

        LiveGeoRepository.releaseLocationUpdates(consumer)
        assertTrue(LiveGeoRepository.state.value.location is LocationState.Cached)
        assertFalse(LiveGeoRepository.state.value.hasGpsFix)
    }

    private fun awaitIdentifyDone(requestId: Long): IdentifyState {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (System.nanoTime() < deadline) {
            val id = LiveGeoRepository.state.value.identify
            if (id.requestId == requestId && id !is IdentifyState.Loading) {
                return id
            }
            Thread.sleep(15)
        }
        return LiveGeoRepository.state.value.identify
    }

    private fun jsonResponse(chain: Interceptor.Chain, body: String, code: Int = 200): Response =
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("Status $code")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
}
