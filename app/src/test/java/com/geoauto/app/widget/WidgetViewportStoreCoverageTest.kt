package com.geoauto.app.widget

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WidgetViewportStoreCoverageTest {

    private lateinit var appContext: Context

    @Before
    fun setUp() {
        appContext = RuntimeEnvironment.getApplication()
    }

    @After
    fun tearDown() = runBlocking {
        WidgetViewportStore.deleteWidgetState(appContext, WidgetViewportStore.DEFAULT_APP_WIDGET_ID)
        WidgetViewportStore.deleteWidgetState(appContext, 55)
        WidgetViewportStore.deleteWidgetState(appContext, 56)
    }

    @Test
    fun frameFile_usesDefaultAppWidgetIdAndCreatesDirByDefault() {
        val noCreate = WidgetViewportStore.frameFile(appContext, createDir = false)
        assertEquals("frame_${WidgetViewportStore.DEFAULT_APP_WIDGET_ID}.png", noCreate.name)
        assertFalse(noCreate.parentFile!!.exists())

        val created = WidgetViewportStore.frameFile(appContext)
        assertTrue(created.parentFile!!.isDirectory)
        assertEquals(noCreate.absolutePath, created.absolutePath)
    }

    @Test
    fun basemapAttributionForTemplate_fallsBackToUriHostWhenNotHttpOrHttps() {
        assertEquals(
            "© tiles.example.org",
            WidgetViewportStore.basemapAttributionForTemplate("custom://TILES.EXAMPLE.ORG/{z}/{x}/{y}.png"),
        )
        assertEquals(
            "© CARTO · © OpenStreetMap",
            WidgetViewportStore.basemapAttributionForTemplate("//a.cartocdn.com/{z}/{x}/{y}.png"),
        )
        assertEquals(
            "© Basemap",
            WidgetViewportStore.basemapAttributionForTemplate("custom:///tiles/{z}/{x}/{y}.png"),
        )
    }

    @Test
    fun defaultAppWidgetIdOverloads_readUpdatePanZoomFollowDimensionsAndConfig(): Unit = runBlocking {
        val initial = WidgetViewportStore.get(appContext)
        assertEquals(39.0707, initial.latitude, 0.0001)
        assertEquals(initial, WidgetViewportStore.observe(appContext).first())

        WidgetViewportStore.updateCenter(appContext, 40.7128, -74.0060)
        val afterDefaultCenter = WidgetViewportStore.get(appContext)
        assertEquals(40.7128, afterDefaultCenter.latitude, 0.0001)
        assertEquals(-74.0060, afterDefaultCenter.longitude, 0.0001)
        assertTrue(afterDefaultCenter.followGps)

        WidgetViewportStore.updateCenter(appContext, 41.0, -75.0, followGps = false)
        assertFalse(WidgetViewportStore.get(appContext).followGps)

        WidgetViewportStore.panByFraction(appContext, 0.25, -0.25)
        val afterPan = WidgetViewportStore.get(appContext)
        assertFalse(afterPan.followGps)
        assertTrue(afterPan.latitude > 41.0)
        assertTrue(afterPan.longitude < -75.0)

        WidgetViewportStore.adjustZoom(appContext, 2)
        assertEquals(12, WidgetViewportStore.get(appContext).zoom)

        WidgetViewportStore.setFollowGps(appContext, false, 0.0, 0.0)
        assertFalse(WidgetViewportStore.get(appContext).followGps)

        WidgetViewportStore.setFollowGps(appContext, true, 38.8977, -77.0365)
        val afterFollow = WidgetViewportStore.get(appContext)
        assertTrue(afterFollow.followGps)
        assertEquals(38.8977, afterFollow.latitude, 0.0001)
        assertEquals(-77.0365, afterFollow.longitude, 0.0001)

        assertTrue(WidgetViewportStore.updateDimensions(appContext, 600, 400))
        val afterDims = WidgetViewportStore.get(appContext)
        assertEquals(600, afterDims.widthPx)
        assertEquals(400, afterDims.heightPx)

        val osmTemplate = "https://tiles.openstreetmap.org/{z}/{x}/{y}.png"
        WidgetViewportStore.setBasemapConfig(appContext, osmTemplate, "GeoSweepCoverage/1.0")
        val afterConfig = WidgetViewportStore.get(appContext)
        assertEquals(osmTemplate, afterConfig.basemapTileTemplateUrl)
        assertEquals("GeoSweepCoverage/1.0", afterConfig.userAgent)

        val settings = WidgetViewportStore.getSettings(appContext)
        assertEquals(WidgetLocationSource.CURRENT_GPS, settings.locationSource)
        assertEquals(12f, settings.zoomLevel, 0.001f)
        assertEquals(WidgetFeedMode.LIVE, WidgetViewportStore.getFeedMode(appContext))
    }

    @Test
    fun renderDefaults_exerciseDefaultParametersForMarkRenderedAndRecordRenderOutcome(): Unit = runBlocking {
        val beforeDefaultMark = System.currentTimeMillis()
        WidgetViewportStore.markRendered(appContext)
        val afterDefaultMark = WidgetViewportStore.get(appContext)
        assertTrue(afterDefaultMark.lastRenderedEpochMs >= beforeDefaultMark)
        assertEquals(afterDefaultMark.lastRenderedEpochMs, afterDefaultMark.lastUpdatedMs)
        assertFalse(afterDefaultMark.offlineCached)

        WidgetViewportStore.markRendered(appContext, epochMs = 1_700_000_000_000L)
        assertEquals(1_700_000_000_000L, WidgetViewportStore.get(appContext).lastRenderedEpochMs)

        val beforeWidgetMark = System.currentTimeMillis()
        WidgetViewportStore.markRendered(appContext, appWidgetId = 55)
        assertTrue(WidgetViewportStore.get(appContext, 55).lastRenderedEpochMs >= beforeWidgetMark)

        val beforeDefaultOutcome = System.currentTimeMillis()
        WidgetViewportStore.recordRenderOutcome(appContext)
        val afterDefaultOutcome = WidgetViewportStore.get(appContext)
        assertTrue(afterDefaultOutcome.lastRenderedEpochMs >= beforeDefaultOutcome)
        assertEquals(afterDefaultOutcome.lastRenderedEpochMs, afterDefaultOutcome.lastUpdatedMs)
        assertFalse(afterDefaultOutcome.offlineCached)

        val beforeWidgetOutcome = System.currentTimeMillis()
        WidgetViewportStore.recordRenderOutcome(appContext, appWidgetId = 56)
        assertTrue(WidgetViewportStore.get(appContext, 56).lastRenderedEpochMs >= beforeWidgetOutcome)

        WidgetViewportStore.recordRenderOutcome(appContext, renderedEpochMs = 1_700_000_500_000L)
        val afterEpochOutcome = WidgetViewportStore.get(appContext)
        assertEquals(1_700_000_500_000L, afterEpochOutcome.lastRenderedEpochMs)
        assertEquals(1_700_000_500_000L, afterEpochOutcome.lastUpdatedMs)
        assertFalse(afterEpochOutcome.offlineCached)
    }

    @Test
    fun synchronousDataStore_coversInternalDefaultAndTailCallPaths(): Unit = runBlocking {
        val syncDataStore = SynchronousPreferencesDataStore()
        val id = 101

        WidgetViewportStore.updateCenterInDataStore(syncDataStore, id, 42.3601, -71.0589)
        WidgetViewportStore.markRenderedInDataStore(syncDataStore, id, epochMs = 1_700_000_123_456L)

        val vp = WidgetViewportStore.getFromDataStore(syncDataStore, id)
        assertEquals(42.3601, vp.latitude, 0.0001)
        assertEquals(-71.0589, vp.longitude, 0.0001)
        assertTrue(vp.followGps)
        assertEquals(1_700_000_123_456L, vp.lastRenderedEpochMs)
        assertEquals(1_700_000_123_456L, vp.lastUpdatedMs)
        assertFalse(vp.offlineCached)
    }

    private class SynchronousPreferencesDataStore(
        initial: Preferences = emptyPreferences(),
    ) : DataStore<Preferences> {
        private val state = MutableStateFlow(initial)

        override val data: Flow<Preferences>
            get() = state

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            val updated = transform(state.value)
            state.value = updated
            return updated
        }
    }
}
