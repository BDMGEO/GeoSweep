package com.geoauto.app.widget

import android.app.Activity
import android.app.Application
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.impl.WorkManagerImpl
import androidx.work.impl.close
import androidx.work.impl.utils.taskexecutor.TaskExecutor
import androidx.work.impl.utils.taskexecutor.WorkManagerTaskExecutor
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.config.GeoSweepPreferencesStore
import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.data.LocationSessionManager
import com.geoauto.app.data.LocationSessionState
import com.geoauto.app.data.LocationState
import com.geoauto.app.diagnostics.BootHealth
import com.geoauto.app.diagnostics.CrashLoopSafeModeGuard
import com.geoauto.app.diagnostics.SharedPreferencesBootHealthStore
import com.geoauto.app.networking.SharedOkHttpFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class GeoWidgetConfigActivityCoverageTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var appContext: Context
    private var testWorkManager: WorkManagerImpl? = null
    private val isSwitch = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)

    private val testWidgetIds = listOf(201, 202, 203, 204, 205, 206, 207, 208)

    @Before
    fun setUp() {
        appContext = RuntimeEnvironment.getApplication()
        resetAppServices(appContext)
        LiveGeoRepository.resetForTests()
        WidgetSingleFrameTokens.clearAllForTest()
        BootHealth.markHealthy()
        SharedPreferencesBootHealthStore(appContext).saveFailureTimestamps(emptyList())
        appContext.getSharedPreferences(GeoSweepPreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()

        runBlocking {
            clearAppFallbackCenter(appContext)
            testWidgetIds.forEach { WidgetViewportStore.deleteWidgetState(appContext, it) }
        }

        val directExecutor = Executor { it.run() }
        val config = Configuration.Builder()
            .setExecutor(directExecutor)
            .setTaskExecutor(directExecutor)
            .setGreedySchedulerEnabled(false)
            .build()
        val taskExecutor = WorkManagerTaskExecutor(directExecutor)
        testWorkManager = (Class.forName("androidx.work.impl.WorkManagerImplExtKt")
            .getMethod(
                "createTestWorkManager",
                Context::class.java,
                Configuration::class.java,
                TaskExecutor::class.java,
            )
            .invoke(null, appContext, config, taskExecutor) as WorkManagerImpl)
            .also { WorkManagerImpl.setDelegate(it) }
    }

    @After
    fun tearDown() {
        runBlocking {
            clearAppFallbackCenter(appContext)
            testWidgetIds.forEach { id ->
                WidgetViewportStore.deleteWidgetState(appContext, id)
                WidgetDecodedBitmapCache.invalidate(id)
            }
        }
        WidgetSingleFrameTokens.clearAllForTest()
        BootHealth.markHealthy()
        SharedPreferencesBootHealthStore(appContext).saveFailureTimestamps(emptyList())
        appContext.getSharedPreferences(GeoSweepPreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        LiveGeoRepository.resetForTests()
        resetAppServices(appContext)
        testWorkManager?.let {
            runCatching { it.close() }
        }
        testWorkManager = null
        WorkManagerImpl.setDelegate(null)
    }

    @Test
    fun uninitializedContainer_withoutLiveOrFallbackCenter_usesDefaultCenterImperialAndSavesLiveMode() {
        runBlocking {
            val widgetId = 201
            bindWidget(widgetId)
            persistSafeModeForTest()
            WidgetSnapshotWorker.registerSingleFrameFetchToken(widgetId, "stale-token-201")

            val controller = launchConfigActivity(widgetId)
            try {
                val activity = controller.get()
                awaitComposeReady(activity)

                assertEquals(Activity.RESULT_CANCELED, Shadows.shadowOf(activity).resultCode)
                composeRule.onNodeWithText("Widget Settings").assertIsDisplayed()
                composeRule.onNodeWithText("39.071, -75.560 · Z10").performScrollTo().assertIsDisplayed()
                composeRule.onNodeWithText("Range Rings (1 mi, 2.5 mi, and 5 mi)")
                    .performScrollTo()
                    .assertIsDisplayed()
                composeRule.onNodeWithText("LIVE").performScrollTo().assertIsDisplayed()

                // Exercise onSettingsChange callback inside GeoWidgetConfigActivity.
                composeRule.onNodeWithContentDescription("Zoom in").performScrollTo().performClick()
                composeRule.onNodeWithText("39.071, -75.560 · Z11").performScrollTo().assertIsDisplayed()

                // Exercise onSaveWidget -> saveAndFinish(..., startInLiveMode = true).
                composeRule.onNodeWithText("Save Widget").performScrollTo().performClick()
                awaitFinishing(activity)

                val shadowActivity = Shadows.shadowOf(activity)
                assertEquals(Activity.RESULT_OK, shadowActivity.resultCode)
                assertEquals(
                    widgetId,
                    shadowActivity.resultIntent?.getIntExtra(
                        AppWidgetManager.EXTRA_APPWIDGET_ID,
                        AppWidgetManager.INVALID_APPWIDGET_ID,
                    ),
                )

                val saved = WidgetViewportStore.get(appContext, widgetId)
                assertEquals(11, saved.zoom)
                assertEquals(WidgetFeedMode.LIVE, saved.feedMode)
                assertFalse(saved.isFetchingSingleFrame)
                assertTrue(saved.startInLiveMode)
                assertFalse(WidgetSnapshotWorker.hasActiveSingleFrameToken(widgetId))

                val periodicInfos = WorkManager.getInstance(appContext)
                    .getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniquePeriodicWorkName(widgetId))
                    .get()
                assertTrue(periodicInfos.any { it.state == WorkInfo.State.ENQUEUED })
            } finally {
                controller.pause().stop().destroy()
            }
        }
    }

    @Test
    fun uninitializedContainer_withAppFallbackCenter_usesPersistedFallbackAndSavesPausedMode() {
        runBlocking {
            val widgetId = 202
            bindWidget(widgetId)
            persistSafeModeForTest()
            WidgetViewportStore.recordAppFallbackCenter(appContext, 41.8781, -87.6298)
            WidgetSnapshotWorker.schedulePeriodicUpdates(appContext, widgetId)

            val controller = launchConfigActivity(widgetId)
            try {
                val activity = controller.get()
                awaitComposeReady(activity)

                composeRule.onNodeWithText("41.878, -87.630 · Z10").performScrollTo().assertIsDisplayed()
                composeRule.onNodeWithText("Range Rings (1 mi, 2.5 mi, and 5 mi)")
                    .performScrollTo()
                    .assertIsDisplayed()

                // Toggle "Live Background Updates" off -> PAUSED mode branch in saveAndFinish.
                val liveUpdatesSwitch = composeRule.onAllNodes(isSwitch)[2]
                liveUpdatesSwitch.performScrollTo().assertIsOn().performClick()
                liveUpdatesSwitch.assertIsOff()
                composeRule.onNodeWithText("PAUSED").performScrollTo().assertIsDisplayed()

                composeRule.onNodeWithText("Save Widget").performScrollTo().performClick()
                awaitFinishing(activity)

                val shadowActivity = Shadows.shadowOf(activity)
                assertEquals(Activity.RESULT_OK, shadowActivity.resultCode)
                assertEquals(
                    widgetId,
                    shadowActivity.resultIntent?.getIntExtra(
                        AppWidgetManager.EXTRA_APPWIDGET_ID,
                        AppWidgetManager.INVALID_APPWIDGET_ID,
                    ),
                )

                val saved = WidgetViewportStore.get(appContext, widgetId)
                assertEquals(WidgetFeedMode.PAUSED, saved.feedMode)
                assertTrue(saved.isFetchingSingleFrame)
                assertFalse(saved.startInLiveMode)
                assertTrue(WidgetSnapshotWorker.hasActiveSingleFrameToken(widgetId))

                val wm = WorkManager.getInstance(appContext)
                val periodicInfos = wm
                    .getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniquePeriodicWorkName(widgetId))
                    .get()
                assertTrue(periodicInfos.none { it.state == WorkInfo.State.ENQUEUED })

                val singleFrameInfos = wm
                    .getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniqueWorkName(widgetId))
                    .get()
                assertTrue(singleFrameInfos.any { it.state == WorkInfo.State.ENQUEUED })
            } finally {
                controller.pause().stop().destroy()
            }
        }
    }

    @Test
    fun uninitializedContainer_withCachedLocation_usesCachedCoordinatesOverAppFallback() {
        runBlocking {
            val widgetId = 203
            WidgetViewportStore.recordAppFallbackCenter(appContext, 32.7767, -96.7970)
            assertTrue(LiveGeoRepository.seedLocationForTests(47.6062, -122.3321))

            val controller = launchConfigActivity(widgetId)
            try {
                val activity = controller.get()
                awaitComposeReady(activity)

                composeRule.onNodeWithText("47.606, -122.332 · Z10").performScrollTo().assertIsDisplayed()
                assertEquals(Activity.RESULT_CANCELED, Shadows.shadowOf(activity).resultCode)
            } finally {
                controller.pause().stop().destroy()
            }
        }
    }

    @Test
    fun initializedContainer_usesContainerLocationAndMetricUnitsAndSavesPinnedLiveWidget() {
        runBlocking {
            val widgetId = 204
            bindWidget(widgetId)
            AppServicesContainer.initialize(appContext)
            AppServicesContainer.preferencesStore.setUnitSystem(MeasurementSystem.METRIC)
            AppServicesContainer.preferencesStore.setNexradEnabled(false)
            setAppHttpClient(fakeClient { chain -> pngResponse(chain.request(), createPngBytes(Color.BLUE)) })
            AppServicesContainer.locationSessionManager.processFixForState(
                latitude = 35.2226,
                longitude = -97.4395,
                elapsedRealtimeMs = 1_000L,
            )

            val controller = launchConfigActivity(widgetId)
            try {
                val activity = controller.get()
                awaitComposeReady(activity)

                composeRule.onNodeWithText("35.223, -97.440 · Z10").performScrollTo().assertIsDisplayed()
                composeRule.onNodeWithText("Range Rings (1.6 km, 4.0 km, and 8.0 km)")
                    .performScrollTo()
                    .assertIsDisplayed()

                composeRule.onNodeWithText("Pick Location").performScrollTo().performClick()
                composeRule.onNodeWithText("Location label")
                    .performScrollTo()
                    .performTextReplacement("Norman Radar")

                composeRule.onNodeWithText("Save Widget").performScrollTo().performClick()
                awaitFinishing(activity)

                val shadowActivity = Shadows.shadowOf(activity)
                assertEquals(Activity.RESULT_OK, shadowActivity.resultCode)
                assertEquals(
                    widgetId,
                    shadowActivity.resultIntent?.getIntExtra(
                        AppWidgetManager.EXTRA_APPWIDGET_ID,
                        AppWidgetManager.INVALID_APPWIDGET_ID,
                    ),
                )

                val savedVp = WidgetViewportStore.get(appContext, widgetId)
                assertFalse(savedVp.followGps)
                assertEquals("Norman Radar", savedVp.pinnedLabel)
                assertEquals(35.2226, savedVp.latitude, 0.0001)
                assertEquals(-97.4395, savedVp.longitude, 0.0001)
                assertEquals(WidgetFeedMode.LIVE, savedVp.feedMode)

                // Allow immediate refreshNow() coroutine to finish rendering before tearDown().
                val frameFile = WidgetViewportStore.frameFile(appContext, widgetId, createDir = false)
                val renderDeadline = System.currentTimeMillis() + 3_000L
                while (!frameFile.exists() && System.currentTimeMillis() < renderDeadline) {
                    Thread.sleep(20L)
                }
                assertTrue("Expected refreshNow() to write widget frame PNG", frameFile.exists())
            } finally {
                controller.pause().stop().destroy()
            }
        }
    }

    @Test
    fun nonFiniteAndNullIslandLiveStates_fallBackToDefaultCenter() {
        val invalidStates = listOf(
            205 to LocationState.Live(latitude = 0.0, longitude = 0.0),
            206 to LocationState.Live(latitude = Double.NaN, longitude = -75.0),
            207 to LocationState.Live(latitude = 35.0, longitude = Double.POSITIVE_INFINITY),
        )
        for ((widgetId, locationState) in invalidStates) {
            setLiveGeoLocationStateForTest(locationState)
            val controller = launchConfigActivity(widgetId)
            try {
                val activity = controller.get()
                awaitComposeReady(activity)
                composeRule.onNodeWithText("39.071, -75.560 · Z10").performScrollTo().assertIsDisplayed()
            } finally {
                controller.pause().stop().destroy()
                LiveGeoRepository.resetForTests()
            }
        }
    }

    @Test
    fun reconfiguringExistingPausedPinnedWidget_hydratesSavedSettingsIntoUi() {
        runBlocking {
            val widgetId = 208
            WidgetViewportStore.saveSettings(
                appContext,
                widgetId,
                WidgetSettings(
                    locationSource = WidgetLocationSource.PINNED_COORDINATE,
                    pinnedLabel = "Austin Tower",
                    pinnedLat = 30.2672,
                    pinnedLon = -97.7431,
                    zoomLevel = 11f,
                    showRangeRings = false,
                    showBlueLocationDot = false,
                    startInLiveMode = false,
                ),
            )

            val controller = launchConfigActivity(widgetId)
            try {
                val activity = controller.get()
                awaitComposeReady(activity)

                composeRule.onNodeWithText("30.267, -97.743 · Z11").performScrollTo().assertIsDisplayed()
                composeRule.onNodeWithText("PAUSED").performScrollTo().assertIsDisplayed()
                composeRule.onNode(hasText("Austin Tower") and isSelectable())
                    .performScrollTo()
                    .assertIsSelected()
                composeRule.onNodeWithText("Map Zoom: Z11").performScrollTo().assertIsDisplayed()

                val switches = composeRule.onAllNodes(isSwitch)
                switches[0].performScrollTo().assertIsOff()
                switches[1].performScrollTo().assertIsOff()
                switches[2].performScrollTo().assertIsOff()
            } finally {
                controller.pause().stop().destroy()
            }
        }
    }

    private fun launchConfigActivity(appWidgetId: Int): ActivityController<GeoWidgetConfigActivity> {
        val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        }
        return Robolectric.buildActivity(GeoWidgetConfigActivity::class.java, intent)
            .create()
            .start()
            .resume()
            .visible()
    }

    private fun awaitComposeReady(activity: GeoWidgetConfigActivity, timeoutMs: Long = 5_000L) {
        val contentRoot = activity.findViewById<ViewGroup>(android.R.id.content)
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!hasComposeView(contentRoot) && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(15L)
        }
        assertTrue("Expected GeoWidgetConfigActivity to call setContent", hasComposeView(contentRoot))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        composeRule.waitForIdle()
    }

    private fun awaitFinishing(activity: GeoWidgetConfigActivity, timeoutMs: Long = 5_000L) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!activity.isFinishing && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            composeRule.waitForIdle()
            Thread.sleep(15L)
        }
        assertTrue("Expected GeoWidgetConfigActivity to finish within ${timeoutMs}ms", activity.isFinishing)
    }

    private fun hasComposeView(view: View?): Boolean {
        if (view == null) return false
        if (view is ComposeView) return true
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                if (hasComposeView(view.getChildAt(i))) return true
            }
        }
        return false
    }

    private fun persistSafeModeForTest() {
        appContext.getSharedPreferences("geoauto_boot_health", Context.MODE_PRIVATE)
            .edit().clear().commit()
        repeat(CrashLoopSafeModeGuard.DEFAULT_THRESHOLD) {
            BootHealth.recordStart(appContext)
        }
        assertTrue(BootHealth.isSafeModePersisted(appContext))
    }

    private fun bindWidget(appWidgetId: Int) {
        val manager = AppWidgetManager.getInstance(appContext)
        val info = AppWidgetProviderInfo().apply {
            provider = ComponentName(appContext, GeoMapAppWidgetReceiver::class.java)
        }
        Shadows.shadowOf(manager).addBoundWidget(appWidgetId, info)
    }

    private suspend fun clearAppFallbackCenter(context: Context) {
        val ktClass = Class.forName("com.geoauto.app.widget.WidgetViewportStoreKt")
        val getter = ktClass.declaredMethods.firstOrNull { method ->
            method.name.startsWith("getWidgetDataStore") &&
                method.parameterTypes.contentEquals(arrayOf(Context::class.java))
        }
        assertNotNull("Expected WidgetViewportStoreKt.getWidgetDataStore(Context)", getter)
        getter!!.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val dataStore = getter.invoke(null, context.applicationContext) as DataStore<Preferences>
        dataStore.edit { prefs ->
            prefs.remove(doublePreferencesKey("widget_app_fallback_lat"))
            prefs.remove(doublePreferencesKey("widget_app_fallback_lon"))
        }
    }

    private fun setLiveGeoLocationStateForTest(locationState: LocationState) {
        val session = LiveGeoRepository.locationSession
        val stateField = LocationSessionManager::class.java.getDeclaredField("_state").apply {
            isAccessible = true
        }
        @Suppress("UNCHECKED_CAST")
        val flow = stateField.get(session) as MutableStateFlow<LocationSessionState>
        flow.value = LocationSessionState(location = locationState)
    }

    private fun fakeClient(handler: (Interceptor.Chain) -> Response): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain -> handler(chain) })
            .build()

    private fun setAppHttpClient(client: OkHttpClient) {
        AppServicesContainer::class.java.getDeclaredField("httpClient").apply {
            isAccessible = true
            set(AppServicesContainer, client)
        }
    }

    private fun resetAppServices(context: Context) {
        if (AppServicesContainer.isInitialized) {
            runCatching { AppServicesContainer.networkMonitor.stop() }
            runCatching { AppServicesContainer.locationSessionManager.resetForTests() }
        }
        SharedOkHttpFactory.resetForTests(context)
        AppServicesContainer::class.java.getDeclaredField("initialized").apply {
            isAccessible = true
            setBoolean(AppServicesContainer, false)
        }
    }

    private fun createPngBytes(color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        return try {
            Canvas(bmp).drawColor(color)
            ByteArrayOutputStream().use { baos ->
                check(bmp.compress(Bitmap.CompressFormat.PNG, 100, baos))
                baos.toByteArray()
            }
        } finally {
            bmp.recycle()
        }
    }

    private fun pngResponse(request: Request, bytes: ByteArray): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .header("Content-Type", "image/png")
        .body(bytes.toResponseBody("image/png".toMediaType()))
        .build()
}
