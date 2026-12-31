package com.geoauto.app.ui

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.config.GeoSweepPreferencesStore
import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.config.NexradHistoryWindow
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.diagnostics.BootHealth
import com.geoauto.app.diagnostics.CrashLoopSafeModeGuard
import com.geoauto.app.map.RadarColorMode
import com.geoauto.app.offline.OfflineCacheManager
import com.geoauto.app.ui.theme.ThemeMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class MainActivityLifecycleAndDeepLinkTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private data class WidgetTargetSnapshot(
        val latitude: Double,
        val longitude: Double,
        val zoom: Double,
    )

    private fun activePreferencesStore(context: Context): GeoSweepPreferencesStore =
        if (AppServicesContainer.isInitialized) {
            AppServicesContainer.preferencesStore
        } else {
            GeoSweepPreferencesStore(context)
        }

    private fun readWidgetLaunchTarget(activity: MainActivity): WidgetTargetSnapshot? {
        val getter = MainActivity::class.java.getDeclaredMethod("getWidgetLaunchTarget")
        getter.isAccessible = true
        val raw = getter.invoke(activity) ?: return null
        val cls = raw.javaClass
        val lat = cls.getDeclaredMethod("getLatitude").apply { isAccessible = true }.invoke(raw) as Double
        val lon = cls.getDeclaredMethod("getLongitude").apply { isAccessible = true }.invoke(raw) as Double
        val zoom = cls.getDeclaredMethod("getZoom").apply { isAccessible = true }.invoke(raw) as Double
        return WidgetTargetSnapshot(latitude = lat, longitude = lon, zoom = zoom)
    }

    private fun readDeepLinkTarget(activity: MainActivity): DeepLinkTarget? {
        val getter = MainActivity::class.java.getDeclaredMethod("getDeepLinkTarget")
        getter.isAccessible = true
        return getter.invoke(activity) as? DeepLinkTarget
    }

    private fun readAutoSetupHandoffNonce(activity: MainActivity): Int {
        val getter = MainActivity::class.java.getDeclaredMethod("getAutoSetupHandoffNonce")
        getter.isAccessible = true
        return getter.invoke(activity) as Int
    }

    private fun enterSafeModeForJvmLifecycleTests(context: Context) {
        context.getSharedPreferences("geoauto_boot_health", Context.MODE_PRIVATE).edit().clear().commit()
        repeat(CrashLoopSafeModeGuard.DEFAULT_THRESHOLD) {
            BootHealth.recordStart(context)
        }
        assertTrue(BootHealth.safeMode)
    }

    @Before
    fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        LiveGeoRepository.resetForTests()
        AppServicesContainer.diagnosticsLogger.clear()
        app.getSharedPreferences(GeoSweepPreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        activePreferencesStore(app).apply {
            setThemeMode(ThemeMode.AUTO)
            setUnitSystem(MeasurementSystem.IMPERIAL)
            setNexradHistoryWindow(NexradHistoryWindow.DEFAULT)
        }
        // Enter Safe Mode so MainActivity executes onCreate/setContent/onNewIntent/onSaveInstanceState
        // without calling native MapLibre.getInstance() (libmaplibre.so JNI is unavailable on JVM).
        enterSafeModeForJvmLifecycleTests(app)
    }

    @After
    fun tearDown() {
        val app = RuntimeEnvironment.getApplication()
        BootHealth.markHealthy()
        app.getSharedPreferences("geoauto_boot_health", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences(GeoSweepPreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        activePreferencesStore(app).apply {
            setThemeMode(ThemeMode.AUTO)
            setUnitSystem(MeasurementSystem.IMPERIAL)
            setNexradHistoryWindow(NexradHistoryWindow.DEFAULT)
        }
        AppServicesContainer.diagnosticsLogger.clear()
        LiveGeoRepository.resetForTests()
    }

    @Test
    fun onCreate_inSafeMode_rendersRecoveryUiSyncsPreferencesToViewModelAndSavesState() {
        val app = RuntimeEnvironment.getApplication()
        activePreferencesStore(app).apply {
            setThemeMode(ThemeMode.DAYLIGHT)
            setUnitSystem(MeasurementSystem.METRIC)
            setNexradHistoryWindow(NexradHistoryWindow.SIX_HOURS)
        }

        val controller = Robolectric.buildActivity(MainActivity::class.java)
        try {
            controller.create().start().resume().visible()
            composeRule.waitForIdle()

            composeRule.onNodeWithText("Safe-Mode Recovery").assertIsDisplayed()

            val activity = controller.get()
            val vm = ViewModelProvider(activity)[MainViewModel::class.java]
            assertEquals(ThemeMode.DAYLIGHT.name, vm.themeModeName.value)
            assertEquals(MeasurementSystem.METRIC.name, vm.unitSystemName.value)
            assertEquals(NexradHistoryWindow.SIX_HOURS.name, vm.nexradHistoryWindowName.value)

            val savedBundle = Bundle()
            controller.saveInstanceState(savedBundle)
            assertNotNull(savedBundle)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun onCreate_safeModeRecoveryCallbacks_clearVolatileCacheResetCatalogAndCopySanitizedDiagnostics() {
        val app = RuntimeEnvironment.getApplication()
        val ephemeralFile = File(OfflineCacheManager.ephemeralTileCacheDir(app), "stale_tile.png")
        ephemeralFile.parentFile?.mkdirs()
        ephemeralFile.writeText("cached-bytes")
        assertTrue(ephemeralFile.exists())

        AppServicesContainer.diagnosticsLogger.record(
            timestampMillis = 1_700_000_000_000L,
            method = "GET",
            url = "https://user:topsecret@radar.example.org/tiles/1/2/3?token=leak123",
            statusCode = 503,
            durationMillis = 142L,
            errorClass = "IOException",
        )

        val controller = Robolectric.buildActivity(MainActivity::class.java)
        try {
            controller.create().start().resume().visible()
            composeRule.waitForIdle()

            composeRule.onNodeWithText("Reset Catalog to Defaults").performScrollTo().performClick()
            composeRule.onNodeWithText("Catalog Restored").performScrollTo().assertIsDisplayed()

            composeRule.onNodeWithText("Clear Ephemeral Tile Cache").performScrollTo().performClick()
            composeRule.onNodeWithText("Ephemeral Cache Cleared").performScrollTo().assertIsDisplayed()

            val deadline = System.currentTimeMillis() + 2_000L
            while (ephemeralFile.exists() && System.currentTimeMillis() < deadline) {
                Thread.sleep(10L)
            }
            assertFalse("Expected Clear Ephemeral Tile Cache to delete ephemeral cache directory", ephemeralFile.exists())

            composeRule.onNodeWithText("Export Crash Diagnostics").performScrollTo().performClick()
            composeRule.onNodeWithText("Crash Diagnostics Exported").performScrollTo().assertIsDisplayed()

            val clipboard = controller.get().getSystemService(ClipboardManager::class.java)
            val clip = clipboard?.primaryClip
            assertNotNull("Expected diagnostics clip to be written to ClipboardManager", clip)
            assertEquals("GeoSweep diagnostics", clip!!.description.label.toString())
            assertTrue(
                "Expected IS_SENSITIVE extra on exported diagnostics clip",
                clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true,
            )
            val copiedText = clip.getItemAt(0).text.toString()
            assertTrue(copiedText.contains("radar.example.org"))
            assertTrue(copiedText.contains("503"))
            assertFalse(copiedText.contains("topsecret"))
            assertFalse(copiedText.contains("leak123"))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun onCreateAndOnNewIntent_extractWidgetLaunchTargetWithExplicitDefaultAndRejectedBounds() {
        val launchIntent = Intent().apply {
            putExtra("lat", 39.7392)
            putExtra("lon", -104.9903)
            putExtra("zoom", 12.5)
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java, launchIntent)
        try {
            controller.create().start().resume().visible()
            composeRule.waitForIdle()

            val activity = controller.get()
            val initial = readWidgetLaunchTarget(activity)
            assertNotNull(initial)
            assertEquals(39.7392, initial!!.latitude, 0.0001)
            assertEquals(-104.9903, initial.longitude, 0.0001)
            assertEquals(12.5, initial.zoom, 0.0001)

            // Missing zoom falls back to default 10.0.
            controller.newIntent(
                Intent().apply {
                    putExtra("lat", 40.015)
                    putExtra("lon", -105.2705)
                },
            )
            val defaultZoom = readWidgetLaunchTarget(activity)
            assertEquals(WidgetTargetSnapshot(40.015, -105.2705, 10.0), defaultZoom)

            // Out-of-range zoom (> 22.0) or NaN zoom falls back to 10.0.
            controller.newIntent(
                Intent().apply {
                    putExtra("lat", 40.015)
                    putExtra("lon", -105.2705)
                    putExtra("zoom", 25.0)
                },
            )
            assertEquals(10.0, readWidgetLaunchTarget(activity)!!.zoom, 0.0001)

            controller.newIntent(
                Intent().apply {
                    putExtra("lat", 40.015)
                    putExtra("lon", -105.2705)
                    putExtra("zoom", Double.NaN)
                },
            )
            assertEquals(10.0, readWidgetLaunchTarget(activity)!!.zoom, 0.0001)

            // Out-of-bounds latitude clears the widget launch target.
            controller.newIntent(
                Intent().apply {
                    putExtra("lat", 95.0)
                    putExtra("lon", -105.2705)
                    putExtra("zoom", 10.0)
                },
            )
            assertNull(readWidgetLaunchTarget(activity))

            // Missing coordinates also yields null.
            controller.newIntent(Intent())
            assertNull(readWidgetLaunchTarget(activity))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun onCreateAndOnNewIntent_parseDeepLinkTargetsAndUpdateActivityIntent() {
        val initialUri = "geosweep://preset?lat=40.015&lon=-105.2705&zoom=11.5&preset=iem-nexrad-n0q&cud=true"
        val launchIntent = Intent(Intent.ACTION_VIEW, Uri.parse(initialUri))
        val controller = Robolectric.buildActivity(MainActivity::class.java, launchIntent)
        try {
            controller.create().start().resume().visible()
            composeRule.waitForIdle()

            val activity = controller.get()
            val firstTarget = readDeepLinkTarget(activity)
            assertNotNull(firstTarget)
            assertEquals(40.015, firstTarget!!.latitude ?: 0.0, 0.0001)
            assertEquals(-105.2705, firstTarget.longitude ?: 0.0, 0.0001)
            assertEquals(11.5, firstTarget.zoom ?: 0.0, 0.0001)
            assertEquals("iem-nexrad-n0q", firstTarget.presetId)
            assertEquals(RadarColorMode.CUD_COLORBLIND_SAFE, firstTarget.radarColorMode)

            val httpsUri = "https://geosweep.app/open?mode=observations&endpoint=https://ogc.example.org"
            controller.newIntent(Intent(Intent.ACTION_VIEW, Uri.parse(httpsUri)))
            assertEquals(httpsUri, activity.intent.dataString)
            val secondTarget = readDeepLinkTarget(activity)
            assertNotNull(secondTarget)
            assertEquals("observations", secondTarget!!.playbackMode)
            assertEquals("https://ogc.example.org", secondTarget.ogcEndpoint)
            assertNull(secondTarget.latitude)

            // Rejected external host clears the active deep link target.
            controller.newIntent(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://evil.example/open?lat=40&lon=-105")),
            )
            assertNull(readDeepLinkTarget(activity))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun onNewIntent_autoSetupHandoffEnforcesInternalTokenForPrimaryAndLegacyExtras() {
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        try {
            controller.create().start().resume().visible()
            composeRule.waitForIdle()

            val activity = controller.get()
            assertEquals(0, readAutoSetupHandoffNonce(activity))

            // Missing token must be rejected.
            controller.newIntent(
                Intent().apply {
                    putExtra(GeoSweepFtueGate.EXTRA_AUTO_SETUP_HANDOFF, true)
                },
            )
            assertEquals(0, readAutoSetupHandoffNonce(activity))

            // Forged token must be rejected.
            controller.newIntent(
                Intent().apply {
                    putExtra(GeoSweepFtueGate.EXTRA_AUTO_SETUP_HANDOFF, true)
                    putExtra(MainActivity.EXTRA_AUTO_SETUP_HANDOFF_TOKEN, "forged-token")
                },
            )
            assertEquals(0, readAutoSetupHandoffNonce(activity))

            // Valid token without handoff flag must not increment nonce.
            controller.newIntent(
                Intent().apply {
                    putExtra(GeoSweepFtueGate.EXTRA_AUTO_SETUP_HANDOFF, false)
                    putExtra(MainActivity.EXTRA_AUTO_SETUP_HANDOFF_TOKEN, MainActivity.INTERNAL_HANDOFF_TOKEN)
                },
            )
            assertEquals(0, readAutoSetupHandoffNonce(activity))

            // Primary handoff extra with valid internal token increments nonce.
            controller.newIntent(
                Intent().apply {
                    putExtra(GeoSweepFtueGate.EXTRA_AUTO_SETUP_HANDOFF, true)
                    putExtra(MainActivity.EXTRA_AUTO_SETUP_HANDOFF_TOKEN, MainActivity.INTERNAL_HANDOFF_TOKEN)
                },
            )
            assertEquals(1, readAutoSetupHandoffNonce(activity))

            // Legacy handoff extra with valid internal token also increments nonce.
            controller.newIntent(
                Intent().apply {
                    putExtra("app.geosweep.extra.AUTO_SETUP_HANDOFF", true)
                    putExtra(MainActivity.EXTRA_AUTO_SETUP_HANDOFF_TOKEN, MainActivity.INTERNAL_HANDOFF_TOKEN)
                },
            )
            assertEquals(2, readAutoSetupHandoffNonce(activity))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun onCreate_withNonNullSavedInstanceState_skipsRehandlingInitialIntentUntilNewIntent() {
        val intent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("geosweep://open?lat=40.015&lon=-105.2705&zoom=9.5"),
        ).apply {
            putExtra("lat", 40.015)
            putExtra("lon", -105.2705)
            putExtra("zoom", 9.5)
            putExtra(GeoSweepFtueGate.EXTRA_AUTO_SETUP_HANDOFF, true)
            putExtra(MainActivity.EXTRA_AUTO_SETUP_HANDOFF_TOKEN, MainActivity.INTERNAL_HANDOFF_TOKEN)
        }
        val savedState = Bundle().apply { putBoolean("restored", true) }
        val controller = Robolectric.buildActivity(MainActivity::class.java, intent)
        try {
            controller.create(savedState).start().resume().visible()
            composeRule.waitForIdle()

            val activity = controller.get()
            assertNull(readWidgetLaunchTarget(activity))
            assertNull(readDeepLinkTarget(activity))
            assertEquals(0, readAutoSetupHandoffNonce(activity))

            // Delivering a new intent afterward must still be processed normally.
            controller.newIntent(intent)
            assertNotNull(readWidgetLaunchTarget(activity))
            assertNotNull(readDeepLinkTarget(activity))
            assertEquals(1, readAutoSetupHandoffNonce(activity))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    @Config(sdk = [28], application = android.app.Application::class)
    fun recommendedHudTimeoutMillis_belowApi29_returnsBaseTimeoutDirectly() {
        val app = RuntimeEnvironment.getApplication()
        assertEquals(5_000L, recommendedHudTimeoutMillis(app))
        assertEquals(8_000L, recommendedHudTimeoutMillis(app, 8_000L))
    }
}
