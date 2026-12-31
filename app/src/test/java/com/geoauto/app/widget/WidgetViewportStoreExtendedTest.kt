package com.geoauto.app.widget

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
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
@Config(sdk = [35], application = Application::class)
class WidgetViewportStoreExtendedTest {

    private lateinit var appContext: Context

    @Before
    fun setUp() {
        appContext = RuntimeEnvironment.getApplication()
    }

    @Test
    fun frameFile_createsDirectoryOnlyWhenRequested() {
        val noCreate = WidgetViewportStore.frameFile(appContext, appWidgetId = 7, createDir = false)
        assertEquals("frame_7.png", noCreate.name)
        assertFalse(noCreate.parentFile!!.exists())

        val created = WidgetViewportStore.frameFile(appContext, appWidgetId = 7, createDir = true)
        assertTrue(created.parentFile!!.isDirectory)
        assertEquals(noCreate.absolutePath, created.absolutePath)
    }

    @Test
    fun basemapAttributionForTemplate_handlesSubdomainsCaseAndMalformedUrls() {
        assertEquals(
            "© CARTO · © OpenStreetMap",
            WidgetViewportStore.basemapAttributionForTemplate("  HTTPS://A.B.CARTOCDN.COM/dark/{z}/{x}/{y}.png  "),
        )
        assertEquals(
            "© VersaTiles · © OpenStreetMap",
            WidgetViewportStore.basemapAttributionForTemplate("https://versatiles.org/tiles/{z}/{x}/{y}.png"),
        )
        assertEquals(
            "© OpenStreetMap",
            WidgetViewportStore.basemapAttributionForTemplate("https://openstreetmap.org/{z}/{x}/{y}.png"),
        )
        assertEquals(
            "© OpenFreeMap · © OpenStreetMap",
            WidgetViewportStore.basemapAttributionForTemplate("https://openfreemap.org/{z}/{x}/{y}.png"),
        )
        assertEquals(
            "© MapLibre",
            WidgetViewportStore.basemapAttributionForTemplate("https://maplibre.org/{z}/{x}/{y}.png"),
        )
        assertEquals(
            "© Basemap",
            WidgetViewportStore.basemapAttributionForTemplate(":::not-a-valid-url:::"),
        )
        assertEquals(
            "© Basemap",
            WidgetViewportStore.basemapAttributionForTemplate("   "),
        )
    }

    @Test
    fun appFallbackCenter_roundsClampsAndIgnoresInvalidOrOriginCoordinates() = runBlocking {
        assertNull(WidgetViewportStore.getAppFallbackCenter(appContext))

        // Invalid or null-island coordinates must be ignored.
        WidgetViewportStore.recordAppFallbackCenter(appContext, 0.0, 0.0)
        WidgetViewportStore.recordAppFallbackCenter(appContext, Double.NaN, -75.0)
        WidgetViewportStore.recordAppFallbackCenter(appContext, 39.0, Double.POSITIVE_INFINITY)
        assertNull(WidgetViewportStore.getAppFallbackCenter(appContext))

        // Valid coordinates are clamped, wrapped, and coarsened to 3 decimal places.
        WidgetViewportStore.recordAppFallbackCenter(appContext, 89.1234, 185.6789)
        val fallback = WidgetViewportStore.getAppFallbackCenter(appContext)
        assertEquals(85.0, fallback!!.first, 0.0001)
        assertEquals(-174.321, fallback.second, 0.0001)
    }

    @Test
    fun updateCenter_preservesOrChangesFollowGpsAndValidatesCoordinates(): Unit = runBlocking {
        val id = 10
        WidgetViewportStore.updateCenter(appContext, 40.5, -105.2, followGps = false, appWidgetId = id)
        val first = WidgetViewportStore.get(appContext, id)
        assertEquals(40.5, first.latitude, 0.0001)
        assertEquals(-105.2, first.longitude, 0.0001)
        assertFalse(first.followGps)

        // followGps = null preserves previous false value; non-finite lon normalizes to 0.0.
        WidgetViewportStore.updateCenter(appContext, -95.0, Double.NaN, followGps = null, appWidgetId = id)
        val second = WidgetViewportStore.get(appContext, id)
        assertEquals(-85.0, second.latitude, 0.0001)
        assertEquals(0.0, second.longitude, 0.0001)
        assertFalse(second.followGps)

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                WidgetViewportStore.updateCenter(appContext, Double.NaN, -75.0, appWidgetId = id)
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                WidgetViewportStore.updateCenter(appContext, Double.POSITIVE_INFINITY, -75.0, appWidgetId = id)
            }
        }
    }

    @Test
    fun panByFraction_scalesByZoomDisablesFollowGpsClampsLatAndWrapsLon() = runBlocking {
        val id = 11
        WidgetViewportStore.updateCenter(appContext, 0.0, 179.5, followGps = true, appWidgetId = id)
        // Zoom 2 -> spanDeg = 180 / 4 = 45 degrees.
        WidgetViewportStore.adjustZoom(appContext, delta = -8, appWidgetId = id)
        assertEquals(2, WidgetViewportStore.get(appContext, id).zoom)

        WidgetViewportStore.panByFraction(appContext, dLatFactor = 2.5, dLonFactor = 0.5, appWidgetId = id)
        val panned = WidgetViewportStore.get(appContext, id)
        assertEquals(85.0, panned.latitude, 0.0001)
        assertTrue("Expected longitude to wrap negative past +180, got ${panned.longitude}", panned.longitude < 0.0)
        assertFalse(panned.followGps)
    }

    @Test
    fun setFollowGps_updatesCoordinatesOnlyWhenEnabled() = runBlocking {
        val id = 12
        WidgetViewportStore.updateCenter(appContext, 38.0, -77.0, followGps = true, appWidgetId = id)

        WidgetViewportStore.setFollowGps(appContext, enabled = false, currentLat = 10.0, currentLon = 20.0, appWidgetId = id)
        val disabled = WidgetViewportStore.get(appContext, id)
        assertFalse(disabled.followGps)
        assertEquals(38.0, disabled.latitude, 0.0001)
        assertEquals(-77.0, disabled.longitude, 0.0001)

        WidgetViewportStore.setFollowGps(appContext, enabled = true, currentLat = 34.05, currentLon = -118.24, appWidgetId = id)
        val enabled = WidgetViewportStore.get(appContext, id)
        assertTrue(enabled.followGps)
        assertEquals(34.05, enabled.latitude, 0.0001)
        assertEquals(-118.24, enabled.longitude, 0.0001)
    }

    @Test
    fun updateDimensions_clampsBoundsAndReportsWhetherValuesChanged() = runBlocking {
        val id = 13
        assertTrue(WidgetViewportStore.updateDimensions(appContext, widthPx = 100, heightPx = 999, appWidgetId = id))
        val clamped = WidgetViewportStore.get(appContext, id)
        assertEquals(240, clamped.widthPx)
        assertEquals(540, clamped.heightPx)

        // Same post-clamp dimensions report unchanged (false).
        assertFalse(WidgetViewportStore.updateDimensions(appContext, widthPx = 50, heightPx = 1200, appWidgetId = id))
        assertTrue(WidgetViewportStore.updateDimensions(appContext, widthPx = 500, heightPx = 300, appWidgetId = id))
        assertFalse(WidgetViewportStore.updateDimensions(appContext, widthPx = 500, heightPx = 300, appWidgetId = id))
    }

    @Test
    fun setBasemapConfig_defaultsBlanksAcceptsOgcMatrixSetAndRejectsInvalidTemplatesAndAgents() = runBlocking {
        val id = 14
        // Blank inputs fall back to defaults.
        WidgetViewportStore.setBasemapConfig(appContext, "   ", "   ", appWidgetId = id)
        val defaults = WidgetViewportStore.get(appContext, id)
        assertEquals(WidgetViewportStore.DEFAULT_BASEMAP_TILE_TEMPLATE_URL, defaults.basemapTileTemplateUrl)
        assertEquals(WidgetViewportStore.DEFAULT_USER_AGENT, defaults.userAgent)

        // Valid OGC template with {tileMatrixSetId} accepted.
        val ogcUrl = "https://maps.example.org/tiles/{tileMatrixSetId}/{tileMatrix}/{tileRow}/{tileCol}.png"
        WidgetViewportStore.setBasemapConfig(appContext, ogcUrl, "GeoSweepCustom/2.0", appWidgetId = id)
        val saved = WidgetViewportStore.get(appContext, id)
        assertEquals(ogcUrl, saved.basemapTileTemplateUrl)
        assertEquals("GeoSweepCustom/2.0", saved.userAgent)

        val invalidTemplates = listOf(
            "https://example.org/" + "a".repeat(2_040) + "/{z}/{x}/{y}.png",
            "http://tiles.example.org/{z}/{x}/{y}.png",
            "https://user:pass@tiles.example.org/{z}/{x}/{y}.png",
            "https://tiles.example.org/{z}/{x}.png",
            "https://tiles.example.org/{tileMatrix}/{tileRow}.png",
            "https://tiles.example.org/{s}/{z}/{x}/{y}.png",
            "https://tiles.example.org/{z}/{x}/{y}.png?token=abc",
            "https://tiles.example.org/{z}/{x}/{y}.png#section",
        )
        for (badTemplate in invalidTemplates) {
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking {
                    WidgetViewportStore.setBasemapConfig(appContext, badTemplate, "GeoSweep/1.0", appWidgetId = id)
                }
            }
        }

        val invalidAgents = listOf(
            "A".repeat(257),
            "GeoSweep/1.0\nInjected: header",
            "GeoSweep/\u00e9",
        )
        for (badAgent in invalidAgents) {
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking {
                    WidgetViewportStore.setBasemapConfig(
                        appContext,
                        WidgetViewportStore.DEFAULT_BASEMAP_TILE_TEMPLATE_URL,
                        badAgent,
                        appWidgetId = id,
                    )
                }
            }
        }
    }

    @Test
    fun renderOutcomeAndOfflineFlags_preservePreviousLastUpdatedWhenNullOrNonPositive() = runBlocking {
        val id = 15
        WidgetViewportStore.markRendered(appContext, epochMs = 1_700_000_000_000L, appWidgetId = id)
        val afterMark = WidgetViewportStore.get(appContext, id)
        assertEquals(1_700_000_000_000L, afterMark.lastRenderedEpochMs)
        assertEquals(1_700_000_000_000L, afterMark.lastUpdatedMs)
        assertFalse(afterMark.offlineCached)

        WidgetViewportStore.recordRenderOutcome(
            context = appContext,
            appWidgetId = id,
            renderedEpochMs = 1_700_000_100_000L,
            updatedEpochMs = null,
            offlineCached = true,
        )
        val afterNullUpdate = WidgetViewportStore.get(appContext, id)
        assertEquals(1_700_000_100_000L, afterNullUpdate.lastRenderedEpochMs)
        assertEquals(1_700_000_000_000L, afterNullUpdate.lastUpdatedMs)
        assertTrue(afterNullUpdate.offlineCached)

        WidgetViewportStore.recordRenderOutcome(
            context = appContext,
            appWidgetId = id,
            renderedEpochMs = 1_700_000_200_000L,
            updatedEpochMs = 0L,
            offlineCached = false,
        )
        assertEquals(1_700_000_000_000L, WidgetViewportStore.get(appContext, id).lastUpdatedMs)

        WidgetViewportStore.markOfflineCached(appContext, id, true)
        assertTrue(WidgetViewportStore.get(appContext, id).offlineCached)
    }

    @Test
    fun saveAndGetSettings_roundTripsGpsAndPinnedModesWithValidation() = runBlocking {
        val id = 16
        WidgetViewportStore.saveSettings(
            context = appContext,
            appWidgetId = id,
            settings = WidgetSettings(
                locationSource = WidgetLocationSource.PINNED_COORDINATE,
                pinnedLabel = "   ",
                pinnedLat = 39.7392,
                pinnedLon = -104.9903,
                zoomLevel = 11.6f,
                showRangeRings = false,
                showBlueLocationDot = false,
                startInLiveMode = false,
            ),
        )
        val pinned = WidgetViewportStore.getSettings(appContext, id)
        assertEquals(WidgetLocationSource.PINNED_COORDINATE, pinned.locationSource)
        assertEquals("Pinned Location", pinned.pinnedLabel)
        assertEquals(39.7392, pinned.pinnedLat!!, 0.0001)
        assertEquals(-104.9903, pinned.pinnedLon!!, 0.0001)
        assertEquals(12f, pinned.zoomLevel, 0.001f)
        assertFalse(pinned.showRangeRings)
        assertFalse(pinned.showBlueLocationDot)
        assertFalse(pinned.startInLiveMode)

        // Non-finite pinned coordinates do not overwrite existing valid lat/lon.
        WidgetViewportStore.saveSettings(
            context = appContext,
            appWidgetId = id,
            settings = WidgetSettings(
                locationSource = WidgetLocationSource.PINNED_COORDINATE,
                pinnedLabel = "Denver",
                pinnedLat = Double.NaN,
                pinnedLon = -100.0,
                zoomLevel = 9f,
            ),
        )
        val preservedCoords = WidgetViewportStore.getSettings(appContext, id)
        assertEquals("Denver", preservedCoords.pinnedLabel)
        assertEquals(39.7392, preservedCoords.pinnedLat!!, 0.0001)

        // Switching back to CURRENT_GPS resets pinnedLabel and hides pinnedLat/Lon.
        WidgetViewportStore.saveSettings(
            context = appContext,
            appWidgetId = id,
            settings = WidgetSettings(
                locationSource = WidgetLocationSource.CURRENT_GPS,
                pinnedLabel = "Ignored",
                zoomLevel = 10f,
                showRangeRings = true,
                showBlueLocationDot = true,
                startInLiveMode = true,
            ),
        )
        val gps = WidgetViewportStore.getSettings(appContext, id)
        assertEquals(WidgetLocationSource.CURRENT_GPS, gps.locationSource)
        assertEquals("Current Location", gps.pinnedLabel)
        assertNull(gps.pinnedLat)
        assertNull(gps.pinnedLon)
    }

    @Test
    fun feedModeAndFetchingFlags_handleCorruptStoredEnumAndContextOperations() = runBlocking {
        val id = 17
        assertEquals(WidgetFeedMode.LIVE, WidgetViewportStore.getFeedMode(appContext, id))
        WidgetViewportStore.setFeedMode(appContext, id, WidgetFeedMode.OFFLINE)
        assertEquals(WidgetFeedMode.OFFLINE, WidgetViewportStore.getFeedMode(appContext, id))
        WidgetViewportStore.setFetchingSingleFrame(appContext, id, true)
        assertTrue(WidgetViewportStore.observe(appContext, id).first().isFetchingSingleFrame)

        // Verify corrupt enum string in DataStore falls back cleanly to LIVE.
        val tempDir = Files.createTempDirectory("widget_corrupt_enum_").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val ds = PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { File(tempDir, "corrupt.preferences_pb") },
            )
            ds.edit { prefs ->
                prefs[stringPreferencesKey("widget_99_feed_mode")] = "NOT_A_VALID_MODE"
            }
            assertEquals(WidgetFeedMode.LIVE, WidgetViewportStore.getFromDataStore(ds, 99).feedMode)
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun deleteWidgetState_removesPrimaryAndLegacyFrameFilesWithoutAffectingSiblings() = runBlocking {
        val targetId = 18
        val siblingId = 19
        WidgetViewportStore.updateCenter(appContext, 40.0, -105.0, followGps = false, appWidgetId = targetId)
        WidgetViewportStore.setFeedMode(appContext, targetId, WidgetFeedMode.PAUSED)
        WidgetViewportStore.updateCenter(appContext, 35.0, -97.0, followGps = false, appWidgetId = siblingId)

        val primaryFrame = WidgetViewportStore.frameFile(appContext, targetId).apply { writeText("primary") }
        val legacyFrame = File(appContext.filesDir, "widget_map_frame_${targetId}.png").apply { writeText("legacy") }
        val siblingFrame = WidgetViewportStore.frameFile(appContext, siblingId).apply { writeText("sibling") }

        WidgetViewportStore.deleteWidgetState(appContext, targetId)

        assertFalse(primaryFrame.exists())
        assertFalse(legacyFrame.exists())
        assertTrue(siblingFrame.exists())
        assertEquals(39.0707, WidgetViewportStore.get(appContext, targetId).latitude, 0.0001)
        assertEquals(WidgetFeedMode.LIVE, WidgetViewportStore.get(appContext, targetId).feedMode)
        assertEquals(35.0, WidgetViewportStore.get(appContext, siblingId).latitude, 0.0001)
    }

    @Test
    fun concurrentContextUpdates_preserveAllIndependentFields() = runBlocking {
        val id = 20
        val jobs = listOf(
            async(Dispatchers.IO) { WidgetViewportStore.updateDimensions(appContext, 480, 320, id) },
            async(Dispatchers.IO) { WidgetViewportStore.setFeedMode(appContext, id, WidgetFeedMode.PAUSED) },
            async(Dispatchers.IO) { WidgetViewportStore.setFetchingSingleFrame(appContext, id, true) },
            async(Dispatchers.IO) { WidgetViewportStore.adjustZoom(appContext, 3, id) },
            async(Dispatchers.IO) { WidgetViewportStore.markOfflineCached(appContext, id, true) },
        )
        jobs.awaitAll()

        val vp = WidgetViewportStore.get(appContext, id)
        assertEquals(480, vp.widthPx)
        assertEquals(320, vp.heightPx)
        assertEquals(WidgetFeedMode.PAUSED, vp.feedMode)
        assertTrue(vp.isFetchingSingleFrame)
        assertEquals(13, vp.zoom)
        assertTrue(vp.offlineCached)
    }

    @Test
    fun observeFromDataStore_suppressesUnrelatedAndNoOpEditsAndEmitsTargetChanges() = runBlocking {
        val tempDir = Files.createTempDirectory("widget_observe_distinct_").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val ds = PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { File(tempDir, "observe.preferences_pb") },
            )
            val targetId = 31
            val siblingId = 32
            val emissions = mutableListOf<WidgetViewport>()
            val firstReceived = CompletableDeferred<Unit>()
            val secondReceived = CompletableDeferred<Unit>()

            val collector = launch {
                WidgetViewportStore.observeFromDataStore(ds, targetId).collect { vp ->
                    emissions.add(vp)
                    if (emissions.size == 1) firstReceived.complete(Unit)
                    if (emissions.size == 2) secondReceived.complete(Unit)
                }
            }

            withTimeout(5_000L) { firstReceived.await() }

            // Unrelated widget edit, unrelated preference key, and no-op target edit
            // must all be suppressed by distinctUntilChanged().
            WidgetViewportStore.updateCenterInDataStore(ds, siblingId, 12.0, 34.0, followGps = false)
            ds.edit { it[stringPreferencesKey("unrelated_key")] = "value" }
            WidgetViewportStore.adjustZoomInDataStore(ds, targetId, delta = 0)

            // Actual state change on targetId triggers the second emission.
            WidgetViewportStore.adjustZoomInDataStore(ds, targetId, delta = 3)
            withTimeout(5_000L) { secondReceived.await() }
            collector.cancel()

            assertEquals(2, emissions.size)
            assertEquals(10, emissions[0].zoom)
            assertEquals(13, emissions[1].zoom)
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun appFallbackCenter_handlesSingleZeroAxisAndIncompleteOrInvalidStoredPairs() = runBlocking {
        // Only (0.0, 0.0) is rejected; single zero axis points on equator or prime meridian are valid.
        WidgetViewportStore.recordAppFallbackCenter(appContext, 0.0, -75.1234)
        val equator = WidgetViewportStore.getAppFallbackCenter(appContext)
        assertEquals(0.0, equator!!.first, 0.0001)
        assertEquals(-75.123, equator.second, 0.0001)

        WidgetViewportStore.recordAppFallbackCenter(appContext, 51.4778, 0.0)
        val primeMeridian = WidgetViewportStore.getAppFallbackCenter(appContext)
        assertEquals(51.478, primeMeridian!!.first, 0.0001)
        assertEquals(0.0, primeMeridian.second, 0.0001)

        // Verify defensive null returns when DataStore contains partial, zero-origin, or NaN entries.
        val tempDir = Files.createTempDirectory("widget_fallback_partial_").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val ds = PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { File(tempDir, "fallback.preferences_pb") },
            )
            val latKey = doublePreferencesKey("widget_app_fallback_lat")
            val lonKey = doublePreferencesKey("widget_app_fallback_lon")

            ds.edit { it[latKey] = 40.0 }
            assertNull(WidgetViewportStore.getAppFallbackCenterFromDataStore(ds))

            ds.edit {
                it.remove(latKey)
                it[lonKey] = -105.0
            }
            assertNull(WidgetViewportStore.getAppFallbackCenterFromDataStore(ds))

            ds.edit {
                it[latKey] = 0.0
                it[lonKey] = 0.0
            }
            assertNull(WidgetViewportStore.getAppFallbackCenterFromDataStore(ds))

            ds.edit {
                it[latKey] = Double.NaN
                it[lonKey] = -105.0
            }
            assertNull(WidgetViewportStore.getAppFallbackCenterFromDataStore(ds))
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun saveSettings_guardsCoordsByModeAndNormalizesBoundsAndLabels() = runBlocking {
        val id = 21

        // Out-of-range pinned coords normalize; label trims; zoom clamps to lower bound (2).
        WidgetViewportStore.saveSettings(
            context = appContext,
            appWidgetId = id,
            settings = WidgetSettings(
                locationSource = WidgetLocationSource.PINNED_COORDINATE,
                pinnedLabel = "  Station 4  ",
                pinnedLat = 95.0,
                pinnedLon = 190.0,
                zoomLevel = 0.2f,
            ),
        )
        val clampedLow = WidgetViewportStore.getSettings(appContext, id)
        assertEquals("Station 4", clampedLow.pinnedLabel)
        assertEquals(85.0, clampedLow.pinnedLat!!, 0.0001)
        assertEquals(-170.0, clampedLow.pinnedLon!!, 0.0001)
        assertEquals(2f, clampedLow.zoomLevel, 0.001f)

        // Null lat, null lon, or non-finite lon must preserve existing stored coordinates; zoom clamps to 17.
        WidgetViewportStore.saveSettings(
            context = appContext,
            appWidgetId = id,
            settings = WidgetSettings(
                locationSource = WidgetLocationSource.PINNED_COORDINATE,
                pinnedLabel = "Keep Coords",
                pinnedLat = null,
                pinnedLon = -100.0,
                zoomLevel = 25.4f,
            ),
        )
        val afterNullLat = WidgetViewportStore.getSettings(appContext, id)
        assertEquals(85.0, afterNullLat.pinnedLat!!, 0.0001)
        assertEquals(-170.0, afterNullLat.pinnedLon!!, 0.0001)
        assertEquals(17f, afterNullLat.zoomLevel, 0.001f)

        WidgetViewportStore.saveSettings(
            context = appContext,
            appWidgetId = id,
            settings = WidgetSettings(
                locationSource = WidgetLocationSource.PINNED_COORDINATE,
                pinnedLabel = "Keep Coords",
                pinnedLat = 35.0,
                pinnedLon = null,
                zoomLevel = 10f,
            ),
        )
        assertEquals(-170.0, WidgetViewportStore.getSettings(appContext, id).pinnedLon!!, 0.0001)

        WidgetViewportStore.saveSettings(
            context = appContext,
            appWidgetId = id,
            settings = WidgetSettings(
                locationSource = WidgetLocationSource.PINNED_COORDINATE,
                pinnedLabel = "Keep Coords",
                pinnedLat = 35.0,
                pinnedLon = Double.POSITIVE_INFINITY,
                zoomLevel = 10f,
            ),
        )
        assertEquals(85.0, WidgetViewportStore.getSettings(appContext, id).pinnedLat!!, 0.0001)

        // CURRENT_GPS must ignore any passed pinnedLat/pinnedLon rather than overwriting stored coords.
        WidgetViewportStore.saveSettings(
            context = appContext,
            appWidgetId = id,
            settings = WidgetSettings(
                locationSource = WidgetLocationSource.CURRENT_GPS,
                pinnedLabel = "Ignored",
                pinnedLat = 12.34,
                pinnedLon = 56.78,
                zoomLevel = 10f,
            ),
        )
        val gpsSettings = WidgetViewportStore.getSettings(appContext, id)
        assertNull(gpsSettings.pinnedLat)
        assertNull(gpsSettings.pinnedLon)
        val storedViewport = WidgetViewportStore.get(appContext, id)
        assertEquals(85.0, storedViewport.latitude, 0.0001)
        assertEquals(-170.0, storedViewport.longitude, 0.0001)
    }
}
