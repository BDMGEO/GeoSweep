package com.geoauto.app.diagnostics

import android.content.Context
import android.content.ContextWrapper
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.GeoAutoApplication
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.networking.SharedOkHttpFactory
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class AppBootAndContainerBehaviorTest {

    private val app get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        clearBootHealthPrefs()
        BootHealth.markHealthy()
    }

    @After
    fun tearDown() {
        clearBootHealthPrefs()
        BootHealth.markHealthy()
        LiveGeoRepository.resetForTests()
        SharedOkHttpFactory.resetForTests(app)
    }

    private fun clearBootHealthPrefs() {
        app.getSharedPreferences("geoauto_boot_health", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test
    fun bootHealth_tracksCrashLoopThresholdClockRollbackAndUiLaunchDeduplication() {
        val store = SharedPreferencesBootHealthStore(app)
        val now = 1_700_000_050_000L

        // Empty -> not persisted
        assertFalse(BootHealth.isSafeModePersisted(app, nowMs = now))

        // 2 recent starts -> below default threshold (3)
        store.saveFailureTimestamps(listOf(now - 3_000L, now - 1_000L))
        assertFalse(BootHealth.isSafeModePersisted(app, nowMs = now))

        // 3 recent starts inside 10s window -> safe mode persisted
        store.saveFailureTimestamps(listOf(now - 5_000L, now - 2_000L, now - 500L))
        assertTrue(BootHealth.isSafeModePersisted(app, nowMs = now))

        // 1 start outside 10s window -> only 2 inside -> false
        store.saveFailureTimestamps(listOf(now - 20_000L, now - 2_000L, now - 500L))
        assertFalse(BootHealth.isSafeModePersisted(app, nowMs = now))

        // Clock rollback (any stored timestamp > nowMs) -> returns false cleanly
        store.saveFailureTimestamps(listOf(now - 2_000L, now - 1_000L, now + 5_000L))
        assertFalse(BootHealth.isSafeModePersisted(app, nowMs = now))

        // recordStart enters safeMode on 3rd consecutive start and markHealthy clears it
        clearBootHealthPrefs()
        BootHealth.recordStart(app)
        assertFalse(BootHealth.safeMode)
        BootHealth.recordStart(app)
        assertFalse(BootHealth.safeMode)
        BootHealth.recordStart(app)
        assertTrue(BootHealth.safeMode)
        assertTrue(BootHealth.isSafeModePersisted(app))

        BootHealth.markHealthy()
        assertFalse(BootHealth.safeMode)
        assertFalse(BootHealth.isSafeModePersisted(app))
        assertEquals(emptyList<Long>(), store.loadFailureTimestamps())

        // recordUiLaunch deduplicates repeated calls within the same process
        clearBootHealthPrefs()
        BootHealth.recordUiLaunch(app)
        val countAfterFirst = store.loadFailureTimestamps().size
        BootHealth.recordUiLaunch(app)
        val countAfterSecond = store.loadFailureTimestamps().size
        assertEquals(countAfterFirst, countAfterSecond)
    }

    @Test
    fun geoAutoApplication_defersMapLibreAndContainerInitWhenSafeModePersisted() {
        val now = System.currentTimeMillis()
        SharedPreferencesBootHealthStore(app).saveFailureTimestamps(
            listOf(now - 2_000L, now - 1_000L, now - 100L),
        )
        assertTrue(BootHealth.isSafeModePersisted(app))

        val geoAutoApp = GeoAutoApplication()
        val attachBase = ContextWrapper::class.java.getDeclaredMethod("attachBaseContext", Context::class.java)
        attachBase.isAccessible = true
        attachBase.invoke(geoAutoApp, app)

        // Returns early before calling MapLibre.getInstance(this) (which would fail without native JNI)
        geoAutoApp.onCreate()
        assertTrue(BootHealth.isSafeModePersisted(geoAutoApp))
    }

    @Test
    fun driveTrackLoggingController_handlesPrefsInvalidCoordsNonFiniteFieldsThrottleAndIoErrors() {
        app.getSharedPreferences("geoauto_drive_track_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()
        val prefStore = SharedPreferencesDriveTrackPreferenceStore(app)
        assertFalse(prefStore.isEnabled())
        prefStore.setEnabled(true)
        assertTrue(SharedPreferencesDriveTrackPreferenceStore(app).isEnabled())
        prefStore.setEnabled(false)
        assertFalse(SharedPreferencesDriveTrackPreferenceStore(app).isEnabled())

        val dir = Files.createTempDirectory("drive_tracks_edge").toFile()
        try {
            var nowMs = 1_700_000_000_000L
            val controller = DriveTrackLoggingController(
                logDir = dir,
                preferenceStore = prefStore,
                clockEpochMs = { nowMs },
            )
            controller.setEnabled(true)

            // Out-of-bounds coordinates rejected
            assertFalse(controller.recordLocationIfOptedIn(95.0, -105.0, 0f, 0f))
            assertFalse(controller.recordLocationIfOptedIn(40.0, -190.0, 0f, 0f))
            assertFalse(controller.recordLocationIfOptedIn(Double.NaN, -105.0, 0f, 0f))
            assertEquals(0, controller.state.value.fileCount)

            // Non-finite bearing/speed omitted cleanly from JSON properties
            assertTrue(controller.recordLocationIfOptedIn(40.0, -105.0, Float.NaN, Float.POSITIVE_INFINITY, nowMs))
            assertEquals(1, controller.state.value.fileCount)
            val bytesAfterFirst = controller.state.value.totalBytes
            assertTrue(bytesAfterFirst > 0L)

            val activeFile = File(dir, "drive_track_active.geojsonl")
            val json = JSONObject(activeFile.readText().trim().removePrefix("\u001e"))
            val props = json.getJSONObject("properties")
            assertFalse(props.has("bearingDegrees"))
            assertFalse(props.has("speedMps"))

            // Within 10s interval on same file: state totalBytes stays throttled
            nowMs += 2_000L
            assertTrue(controller.recordLocationIfOptedIn(40.01, -105.01, 45f, 10f, nowMs))
            assertEquals(bytesAfterFirst, controller.state.value.totalBytes)

            // Past 10s interval: state refreshes totalBytes
            nowMs += 10_000L
            assertTrue(controller.recordLocationIfOptedIn(40.02, -105.02, 46f, 11f, nowMs))
            val bytesAfterRefresh = controller.state.value.totalBytes
            assertTrue(bytesAfterRefresh > bytesAfterFirst)

            // Clock rollback also forces state refresh
            nowMs -= 5_000L
            assertTrue(controller.recordLocationIfOptedIn(40.03, -105.03, 47f, 12f, nowMs))
            assertTrue(controller.state.value.totalBytes > bytesAfterRefresh)

            // Non-.geojsonl file is ignored in fileCount but cleaned up by deleteAllTracks
            File(dir, "stray.tmp").writeText("ignore")
            controller.setEnabled(true) // force refresh
            assertEquals(1, controller.state.value.fileCount)
            assertEquals(2, controller.deleteAllTracks())
            assertEquals(0, controller.deleteAllTracks())
        } finally {
            dir.deleteRecursively()
        }

        // IOException when logDir is a regular file returns false without throwing
        val blockingFile = Files.createTempFile("drive_tracks_blocked", ".tmp").toFile()
        try {
            prefStore.setEnabled(true)
            val brokenController = DriveTrackLoggingController(blockingFile, prefStore)
            assertFalse(brokenController.recordLocationIfOptedIn(40.0, -105.0, 0f, 0f))
        } finally {
            blockingFile.delete()
        }
    }

    @Test
    fun appServicesContainer_initializesAllServicesIdempotentlyAndWiresLiveGeoRepository() {
        val wasInitializedBefore = AppServicesContainer.isInitialized
        if (!wasInitializedBefore) {
            SharedOkHttpFactory.resetForTests(app)
        }
        AppServicesContainer.initialize(app)

        assertTrue(AppServicesContainer.isInitialized)
        assertNotNull(AppServicesContainer.httpClient)
        assertNotNull(AppServicesContainer.radarScans)
        assertNotNull(AppServicesContainer.networkTelemetry)
        assertNotNull(AppServicesContainer.cacheStats)
        assertNotNull(AppServicesContainer.networkMonitor)
        assertNotNull(AppServicesContainer.offlineCacheManager)
        assertNotNull(AppServicesContainer.credentialProvider)
        assertNotNull(AppServicesContainer.catalogRepository)
        assertNotNull(AppServicesContainer.driveTrackLogging)
        assertNotNull(AppServicesContainer.preferencesStore)
        assertNotNull(AppServicesContainer.ogcMapConfigurationStore)
        assertNotNull(AppServicesContainer.ogcConfigStore)
        assertNotNull(AppServicesContainer.locationSessionManager)
        assertNotNull(AppServicesContainer.pointIdentifyService)
        assertNotNull(AppServicesContainer.temporalFrameCache)
        assertNotNull(AppServicesContainer.renderSurfaceArbiter)
        assertNotNull(AppServicesContainer.diagnosticsLogger)
        assertNotNull(AppServicesContainer.timeSliceHealthTracker)
        assertSame(SharedOkHttpFactory.serverClockInterceptor, AppServicesContainer.serverClockInterceptor)
        assertSame(SharedOkHttpFactory.fairUseBackoffInterceptor, AppServicesContainer.fairUseBackoffInterceptor)
        assertSame(SharedOkHttpFactory.tileTraffic, AppServicesContainer.tileTraffic)

        // Second initialize() is idempotent
        val firstClient = AppServicesContainer.httpClient
        val firstLocation = AppServicesContainer.locationSessionManager
        AppServicesContainer.initialize(app)
        assertSame(firstClient, AppServicesContainer.httpClient)
        assertSame(firstLocation, AppServicesContainer.locationSessionManager)

        // Cache clear callback clears temporalFrameCache cleanly
        val clearResult = AppServicesContainer.cacheStats.clearAllLayerCaches()
        assertTrue(clearResult.success)

        // LiveGeoRepository was attached to container-owned components on initial initialization
        if (!wasInitializedBefore) {
            assertSame(AppServicesContainer.locationSessionManager, LiveGeoRepository.locationSession)
            assertSame(AppServicesContainer.ogcConfigStore, LiveGeoRepository.configStore)
            assertSame(AppServicesContainer.pointIdentifyService, LiveGeoRepository.identifyService)
        }
    }
}
