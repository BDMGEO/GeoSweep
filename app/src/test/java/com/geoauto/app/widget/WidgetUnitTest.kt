package com.geoauto.app.widget

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import com.geoauto.app.map.WidgetLocationAndRingsDrawer
import com.geoauto.app.config.MeasurementSystem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.hypot

class WidgetUnitTest {

    companion object {
        private lateinit var sharedTempRoot: File
        private val subdirCounter = AtomicInteger(0)

        @JvmStatic
        @BeforeClass
        fun setUpTempRoot() {
            sharedTempRoot = Files.createTempDirectory("widget_unit_test_").toFile()
        }

        @JvmStatic
        @AfterClass
        fun tearDownTempRoot() {
            if (::sharedTempRoot.isInitialized) {
                sharedTempRoot.deleteRecursively()
            }
        }

        private fun newTestSubdir(name: String): File =
            File(sharedTempRoot, "${name}_${subdirCounter.incrementAndGet()}").apply { mkdirs() }
    }
    @Test
    fun viewportPersistenceNormalizesCenterZoomAndDimensions() {
        val (lat, lon) = WidgetViewportStore.normalizeCenter(90.0, 190.0)
        assertEquals(85.0, lat, 0.0)
        assertEquals(-170.0, lon, 0.0000001)

        assertEquals(2, WidgetViewportStore.normalizeZoom(-5))
        assertEquals(17, WidgetViewportStore.normalizeZoom(30))

        val (width, height) = WidgetViewportStore.normalizeDimensions(20, 900)
        assertEquals(240, width)
        assertEquals(540, height)
    }

    @Test
    fun tileCompositionIsBoundedWrappedAndPreservesUrlOrders() {
        val xyz = WidgetSnapshotRenderer.buildTileRequestPlan(
            width = 720,
            height = 540,
            longitude = -75.5602,
            latitude = 39.0707,
            zoom = 10,
            basemapTemplate = "https://tiles.example/{z}/{x}/{y}.png",
            overlayTemplate = "https://tiles.example/ogc/{tileMatrix}/{tileRow}/{tileCol}"
        )

        assertTrue(xyz.isNotEmpty())
        assertTrue(xyz.size <= WidgetSnapshotRenderer.MAX_TILES_PER_RENDER)
        assertTrue(xyz.all {
            it.basemapUrl.matches(Regex("https://tiles\\.example/10/[0-9]+/[0-9]+\\.png")) &&
                it.overlayUrl!!.matches(Regex("https://tiles\\.example/ogc/10/[0-9]+/[0-9]+"))
        })

        val wrapped = xyz.firstOrNull { it.basemapUrl.contains("/1024/") }
        assertFalse(wrapped != null)
    }

    @Test
    fun tileCompositionRespectsOverlayMinAndMaxZoom() {
        val belowMin = WidgetSnapshotRenderer.buildTileRequestPlan(
            width = 256,
            height = 256,
            longitude = -75.5602,
            latitude = 39.0707,
            zoom = 5,
            basemapTemplate = "https://tiles.example/{z}/{x}/{y}.png",
            overlayTemplate = "https://overlay.example/{z}/{y}/{x}.png",
            overlayMaxZoom = 10,
            overlayMinZoom = 8
        )
        assertTrue(belowMin.isNotEmpty())
        assertTrue(belowMin.all { it.overlayUrl == null && it.overlayCrop == null })

        val aboveMax = WidgetSnapshotRenderer.buildTileRequestPlan(
            width = 256,
            height = 256,
            longitude = -75.5602,
            latitude = 39.0707,
            zoom = 12,
            basemapTemplate = "https://tiles.example/{z}/{x}/{y}.png",
            overlayTemplate = "https://overlay.example/{z}/{y}/{x}.png",
            overlayMaxZoom = 10,
            overlayMinZoom = 4
        )
        assertTrue(aboveMax.isNotEmpty())
        assertTrue(aboveMax.all { it.overlayUrl!!.startsWith("https://overlay.example/10/") })
    }

    @Test
    fun ringDrawingInputsUseZoomLatitudeAndVisibilityThreshold() {
        val inputs = WidgetLocationAndRingsDrawer.buildRingDrawingInputs(
            latitude = 47.0,
            zoom = 10,
            tileSizePx = 256
        )

        assertEquals(listOf("1 mi", "2.5 mi", "5 mi"), inputs.map { it.ringLabel })
        assertTrue(inputs.all { it.radiusPx >= 10f })
        assertTrue(inputs[0].radiusPx < inputs[1].radiusPx)
        assertTrue(inputs[1].radiusPx < inputs[2].radiusPx)

        val metricInputs = WidgetLocationAndRingsDrawer.buildRingDrawingInputs(
            latitude = 47.0,
            zoom = 10,
            tileSizePx = 256,
            unitSystem = MeasurementSystem.METRIC,
        )
        assertEquals(listOf("1.6 km", "4.0 km", "8.0 km"), metricInputs.map { it.ringLabel })

        val zoom0 = WidgetLocationAndRingsDrawer.buildRingDrawingInputs(
            latitude = 47.0,
            zoom = 0,
            tileSizePx = 256
        )
        assertTrue(zoom0.size <= inputs.size)
    }

    @Test
    fun snapshotRefreshSchedulingEnforcesWorkManagerMinimum() {
        assertEquals(15L, WidgetSnapshotWorker.normalizePeriodicInterval(1L))
        assertEquals(15L, WidgetSnapshotWorker.normalizePeriodicInterval(15L))
        assertEquals(60L, WidgetSnapshotWorker.normalizePeriodicInterval(60L))

        val periodic = WidgetSnapshotWorker.periodicSyncConstraints()
        assertEquals(NetworkType.UNMETERED, periodic.requiredNetworkType)
        assertTrue(periodic.requiresBatteryNotLow())

        val interactive = WidgetSnapshotWorker.connectedConstraints()
        assertEquals(NetworkType.CONNECTED, interactive.requiredNetworkType)
    }

    @Test
    fun widgetFollowGpsUsesOnlyRecentValidFixes() {
        val original = WidgetViewport(latitude = 39.0, longitude = -75.0, followGps = true)
        val followed = WidgetSnapshotRenderer.resolveFollowGpsViewport(
            viewport = original,
            hasRecentLocation = true,
            latitude = 40.0,
            longitude = -76.0
        )
        assertEquals(40.0, followed.latitude, 0.0)
        assertEquals(-76.0, followed.longitude, 0.0)

        val manualViewport = original.copy(followGps = false)
        assertEquals(
            manualViewport,
            WidgetSnapshotRenderer.resolveFollowGpsViewport(manualViewport, true, 40.0, -76.0)
        )
        assertEquals(
            original,
            WidgetSnapshotRenderer.resolveFollowGpsViewport(
                original, false, 40.0, -76.0
            )
        )
        assertEquals(
            original,
            WidgetSnapshotRenderer.resolveFollowGpsViewport(
                original, true, Double.NaN, -76.0
            )
        )
    }

    @Test
    fun widgetRefreshesReplacePerWidgetToAvoidDuplicateWorkStacking() {
        assertEquals(ExistingWorkPolicy.REPLACE, WidgetSnapshotWorker.oneTimeWorkPolicy())
        assertEquals("geosweep_widget_42", WidgetSnapshotWorker.uniqueWorkName(42))
        assertTrue(WidgetSnapshotWorker.shouldRetryOfflineFallback(0))
        assertTrue(WidgetSnapshotWorker.shouldRetryOfflineFallback(2))
        assertFalse(WidgetSnapshotWorker.shouldRetryOfflineFallback(3))
    }

    @Test
    fun resizeConversionAndStoreBoundsRemainStable() {
        val (widthPx, heightPx) = widgetDimensionsFromDp(500, 300, 2f)
        assertEquals(1000, widthPx)
        assertEquals(600, heightPx)

        val bounded = WidgetViewportStore.normalizeDimensions(widthPx, heightPx)
        assertEquals(720, bounded.first)
        assertEquals(540, bounded.second)
    }

    @Test
    fun projectedRingsNearAntimeridianRemainContinuousOnCanvas() {
        val expectedInputs = WidgetLocationAndRingsDrawer.buildRingDrawingInputs(
            latitude = 0.0,
            zoom = 10,
            tileSizePx = 256
        )
        assertEquals(3, expectedInputs.size)

        for (centerLon in listOf(179.99, -179.99)) {
            val projected = WidgetLocationAndRingsDrawer.buildProjectedRings(
                centerPxX = 200f,
                centerPxY = 200f,
                latitude = 0.0,
                longitude = centerLon,
                zoom = 10,
                tileSizePx = 256
            )
            assertEquals(3, projected.size)

            projected.forEachIndexed { index, ring ->
                val expectedRadius = expectedInputs[index].radiusPx
                assertTrue(
                    "Ring ${ring.ringLabel} should split at antimeridian",
                    ring.segments.size >= 2
                )
                for (segment in ring.segments) {
                    assertTrue(segment.points.size >= 2)
                    segment.points.forEachIndexed { ptIdx, (x, y) ->
                        val distFromCenter = hypot(x - 200f, y - 200f)
                        assertEquals(expectedRadius, distFromCenter, 2.5f)
                        if (ptIdx > 0) {
                            val (prevX, prevY) = segment.points[ptIdx - 1]
                            val stepPx = hypot(x - prevX, y - prevY)
                            assertTrue(
                                "Unexpected world-wrap jump ($stepPx px) in ${ring.ringLabel}",
                                stepPx < 25f
                            )
                        }
                    }
                }
                assertTrue(ring.labelX < 200f)
                assertTrue(ring.labelY < 200f)
            }
        }
    }

    @Test
    fun widgetStoreUsesGeoSweepUserAgentAndBasemapAttributions() {
        assertTrue(WidgetViewportStore.DEFAULT_USER_AGENT.startsWith("GeoSweep/"))
        assertTrue(WidgetViewportStore.DEFAULT_BASEMAP_TILE_TEMPLATE_URL.contains("cartocdn.com"))
        assertEquals(
            "© CARTO · © OpenStreetMap",
            WidgetViewportStore.basemapAttributionForTemplate(WidgetViewportStore.DEFAULT_BASEMAP_TILE_TEMPLATE_URL)
        )
        assertEquals(
            "© VersaTiles · © OpenStreetMap",
            WidgetViewportStore.basemapAttributionForTemplate("https://tiles.versatiles.org/tiles/osm/{z}/{x}/{y}.png")
        )
        assertEquals(
            "© OpenStreetMap",
            WidgetViewportStore.basemapAttributionForTemplate("https://tile.openstreetmap.org/{z}/{x}/{y}.png")
        )
        assertEquals(
            "© OpenFreeMap · © OpenStreetMap",
            WidgetViewportStore.basemapAttributionForTemplate("https://tiles.openfreemap.org/styles/dark")
        )
        assertEquals(
            "© MapLibre",
            WidgetViewportStore.basemapAttributionForTemplate("https://demotiles.maplibre.org/style.json")
        )
        assertEquals(
            "© tiles.example.org",
            WidgetViewportStore.basemapAttributionForTemplate("https://tiles.example.org/{z}/{x}/{y}.png")
        )
        assertEquals("© Basemap", WidgetViewportStore.basemapAttributionForTemplate(""))
    }

    @Test
    fun supportedTileTemplateAcceptsXyzAndOgcOnly() {
        assertTrue(WidgetSnapshotRenderer.isSupportedTileTemplate("https://tiles.example/{z}/{x}/{y}.png"))
        assertTrue(WidgetSnapshotRenderer.isSupportedTileTemplate("https://tiles.example/{tileMatrix}/{tileRow}/{tileCol}"))
        assertFalse(WidgetSnapshotRenderer.isSupportedTileTemplate("https://wms.example/wms?bbox={bbox-epsg-3857}"))
        assertFalse(WidgetSnapshotRenderer.isSupportedTileTemplate(""))
    }

    @Test
    fun snapshotRenderAllowsOverlayOnlyWhenBasemapFailsWithoutExistingFrame() {
        assertFalse(
            com.geoauto.app.widget.SnapshotPublicationPolicy.shouldKeepPrevious(
                tileRequestCount = 6,
                basemapSuccessCount = 0,
                overlaySuccessCount = 6,
                missingTiles = true,
                hasExistingFrame = false
            )
        )
        assertTrue(
            com.geoauto.app.widget.SnapshotPublicationPolicy.shouldKeepPrevious(
                tileRequestCount = 6,
                basemapSuccessCount = 0,
                overlaySuccessCount = 6,
                missingTiles = true,
                hasExistingFrame = true
            )
        )
        assertTrue(
            com.geoauto.app.widget.SnapshotPublicationPolicy.shouldKeepPrevious(
                tileRequestCount = 6,
                basemapSuccessCount = 0,
                overlaySuccessCount = 0,
                missingTiles = true,
                hasExistingFrame = false
            )
        )
        assertFalse(
            com.geoauto.app.widget.SnapshotPublicationPolicy.shouldKeepPrevious(
                tileRequestCount = 6,
                basemapSuccessCount = 6,
                overlaySuccessCount = 6,
                missingTiles = false,
                hasExistingFrame = true
            )
        )
    }

    @Test
    fun snapshotRenderReplacesStaleFrameWhenRadarLoadsDespiteBasemapGaps() {
        // A couple of failed basemap tiles must not pin the widget to an old radar frame.
        assertFalse(
            com.geoauto.app.widget.SnapshotPublicationPolicy.shouldKeepPrevious(
                tileRequestCount = 12,
                basemapSuccessCount = 10,
                overlaySuccessCount = 12,
                missingTiles = true,
                hasExistingFrame = true,
                overlayRequestCount = 12
            )
        )
        // Mostly-failed radar keeps the previous frame instead of publishing a radar-less map.
        assertTrue(
            com.geoauto.app.widget.SnapshotPublicationPolicy.shouldKeepPrevious(
                tileRequestCount = 12,
                basemapSuccessCount = 12,
                overlaySuccessCount = 0,
                missingTiles = true,
                hasExistingFrame = true,
                overlayRequestCount = 12
            )
        )
        assertTrue(
            com.geoauto.app.widget.SnapshotPublicationPolicy.shouldKeepPrevious(
                tileRequestCount = 12,
                basemapSuccessCount = 12,
                overlaySuccessCount = 5,
                missingTiles = true,
                hasExistingFrame = true,
                overlayRequestCount = 12
            )
        )
        // First render with radar failures still publishes a frame (labelled "Radar unavailable").
        assertFalse(
            com.geoauto.app.widget.SnapshotPublicationPolicy.shouldKeepPrevious(
                tileRequestCount = 12,
                basemapSuccessCount = 12,
                overlaySuccessCount = 0,
                missingTiles = true,
                hasExistingFrame = false,
                overlayRequestCount = 12
            )
        )
    }

    @Test
    fun widgetRadarOpacityStaysLegible() {
        assertEquals(0.5f, WidgetSnapshotRenderer.widgetRadarOpacity(0f), 0.0001f)
        assertEquals(0.75f, WidgetSnapshotRenderer.widgetRadarOpacity(0.75f), 0.0001f)
        assertEquals(1f, WidgetSnapshotRenderer.widgetRadarOpacity(2f), 0.0001f)
        assertEquals(0.75f, WidgetSnapshotRenderer.widgetRadarOpacity(Float.NaN), 0.0001f)
    }

    @Test
    fun perWidgetViewportIsolationAndDeletionPreserveSiblingInstances() = runBlocking {
        val dsDir = newTestSubdir("ds")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(dsDir, "widget_test.preferences_pb") }
        )
        try {
            WidgetViewportStore.updateCenterInDataStore(dataStore, appWidgetId = 101, lat = 40.0, lon = -105.0, followGps = false)
            WidgetViewportStore.adjustZoomInDataStore(dataStore, appWidgetId = 101, delta = 2)
            WidgetViewportStore.markRenderedInDataStore(dataStore, appWidgetId = 101, epochMs = 1_700_000_000_000L)

            WidgetViewportStore.updateCenterInDataStore(dataStore, appWidgetId = 202, lat = 35.2, lon = -97.4, followGps = true)
            WidgetViewportStore.markOfflineCachedInDataStore(dataStore, appWidgetId = 202, offlineCached = true)

            val vp101 = WidgetViewportStore.getFromDataStore(dataStore, 101)
            val vp202 = WidgetViewportStore.getFromDataStore(dataStore, 202)
            assertEquals(40.0, vp101.latitude, 0.0001)
            assertEquals(-105.0, vp101.longitude, 0.0001)
            assertEquals(12, vp101.zoom)
            assertFalse(vp101.followGps)
            assertFalse(vp101.offlineCached)
            assertEquals(1_700_000_000_000L, vp101.lastUpdatedMs)

            assertEquals(35.2, vp202.latitude, 0.0001)
            assertEquals(-97.4, vp202.longitude, 0.0001)
            assertEquals(10, vp202.zoom)
            assertTrue(vp202.followGps)
            assertTrue(vp202.offlineCached)

            val frame101 = File(dsDir, "frame_101.png").apply { writeText("png-101") }
            val frame202 = File(dsDir, "frame_202.png").apply { writeText("png-202") }

            WidgetViewportStore.deleteWidgetStateFromDataStore(dataStore, frame101, appWidgetId = 101)

            assertFalse(frame101.exists())
            assertTrue(frame202.exists())
            val reset101 = WidgetViewportStore.getFromDataStore(dataStore, 101)
            assertEquals(39.0707, reset101.latitude, 0.0001)
            val still202 = WidgetViewportStore.getFromDataStore(dataStore, 202)
            assertEquals(35.2, still202.latitude, 0.0001)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun widgetWorkerUsesPerInstanceUniqueWorkNameAndOfflineBadgeFormatting() {
        assertEquals("geosweep_widget_42", WidgetSnapshotWorker.uniqueWorkName(42))
        val clock = java.text.SimpleDateFormat("h:mm a", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
        assertEquals("LIVE", formatWidgetDisplayStatusPill(false, 0L, clock))
        assertEquals("Offline - Cached", formatWidgetDisplayStatusPill(true, 0L, clock))
        assertEquals("Offline - 1:00 PM", formatWidgetDisplayStatusPill(true, 46_800_000L, clock))
        clock.applyPattern("HH:mm")
        assertEquals("LIVE 13:00", formatWidgetDisplayStatusPill(false, 46_800_000L, clock))
    }

    @Test
    fun basemapConfigRejectsQueryParametersAndFragments(): Unit = runBlocking {
        val dsDir = newTestSubdir("ds_basemap")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(dsDir, "widget_basemap_test.preferences_pb") }
        )
        try {
            WidgetViewportStore.setBasemapConfigInDataStore(
                dataStore = dataStore,
                appWidgetId = 55,
                tileTemplateUrl = "https://tiles.example.org/{z}/{x}/{y}.png",
                userAgent = "GeoSweep/1.0.0"
            )
            assertEquals(
                "https://tiles.example.org/{z}/{x}/{y}.png",
                WidgetViewportStore.getFromDataStore(dataStore, 55).basemapTileTemplateUrl
            )

            assertThrows(IllegalArgumentException::class.java) {
                runBlocking {
                    WidgetViewportStore.setBasemapConfigInDataStore(
                        dataStore = dataStore,
                        appWidgetId = 55,
                        tileTemplateUrl = "https://tiles.example.org/{z}/{x}/{y}.png?key=secret",
                        userAgent = "GeoSweep/1.0.0"
                    )
                }
            }
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking {
                    WidgetViewportStore.setBasemapConfigInDataStore(
                        dataStore = dataStore,
                        appWidgetId = 55,
                        tileTemplateUrl = "https://tiles.example.org/{z}/{x}/{y}.png#frag",
                        userAgent = "GeoSweep/1.0.0"
                    )
                }
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun basemapConfigRejectsMalformedOrDuplicateOgcPlaceholders(): Unit = runBlocking {
        val dsDir = newTestSubdir("ds_basemap_ogc")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(dsDir, "widget_basemap_ogc_test.preferences_pb") }
        )
        try {
            WidgetViewportStore.setBasemapConfigInDataStore(
                dataStore = dataStore,
                appWidgetId = 56,
                tileTemplateUrl = "https://example.com/tiles/{tileMatrix}/{tileRow}/{tileCol}.png",
                userAgent = "GeoSweep/1.0.0"
            )
            assertEquals(
                "https://example.com/tiles/{tileMatrix}/{tileRow}/{tileCol}.png",
                WidgetViewportStore.getFromDataStore(dataStore, 56).basemapTileTemplateUrl
            )

            val invalidTemplates = listOf(
                "https://example.com/tiles/{tileMatrix}-{tileRow}-{tileCol}.png",
                "https://example.com/tiles/{tileMatrix}/{tileMatrix}/{tileRow}/{tileCol}.png",
                "https://example.com/tiles/{tileMatrix}/{tileRow}/{tileCol}/{tileRow}.png",
                "https://example.com/tiles/{tileMatrix}/{tileRow}/{tileCol}/{tileCol}.png",
                "https://example.com/tiles/{tileMatrix}/{tileRow}/{tileCol}/../{tileCol}/{tileRow}.png"
            )
            for (invalid in invalidTemplates) {
                assertThrows(IllegalArgumentException::class.java) {
                    runBlocking {
                        WidgetViewportStore.setBasemapConfigInDataStore(
                            dataStore = dataStore,
                            appWidgetId = 56,
                            tileTemplateUrl = invalid,
                            userAgent = "GeoSweep/1.0.0"
                        )
                    }
                }
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun observeViewportStreamEmitsAtomicRenderOutcomesAndAppFallbackCenter() = runBlocking {
        val dsDir = newTestSubdir("ds_observe")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(dsDir, "widget_observe_test.preferences_pb") }
        )
        try {
            WidgetViewportStore.recordAppFallbackCenterInDataStore(dataStore, 32.7767, -96.7970)
            val fallback = WidgetViewportStore.getAppFallbackCenterFromDataStore(dataStore)
            assertEquals(32.777, fallback!!.first, 0.0001)
            assertEquals(-96.797, fallback.second, 0.0001)

            val original = WidgetViewport(latitude = 39.0707, longitude = -75.5602, followGps = true)
            val resolvedNoGps = WidgetSnapshotRenderer.resolveFollowGpsViewport(
                viewport = original,
                hasRecentLocation = false,
                latitude = 39.0707,
                longitude = -75.5602,
                fallbackLatitude = fallback.first,
                fallbackLongitude = fallback.second
            )
            assertEquals(32.777, resolvedNoGps.latitude, 0.0001)
            assertEquals(-96.797, resolvedNoGps.longitude, 0.0001)

            val resolvedWithGps = WidgetSnapshotRenderer.resolveFollowGpsViewport(
                viewport = original,
                hasRecentLocation = true,
                latitude = 35.2226,
                longitude = -97.4395,
                fallbackLatitude = fallback.first,
                fallbackLongitude = fallback.second
            )
            assertEquals(35.2226, resolvedWithGps.latitude, 0.0001)
            assertEquals(-97.4395, resolvedWithGps.longitude, 0.0001)

            WidgetViewportStore.recordRenderOutcomeInDataStore(
                dataStore = dataStore,
                appWidgetId = 77,
                renderedEpochMs = 1_798_089_000_000L,
                updatedEpochMs = 1_798_088_700_000L,
                offlineCached = true
            )
            val observed = WidgetViewportStore.getFromDataStore(dataStore, 77)
            assertEquals(1_798_089_000_000L, observed.lastRenderedEpochMs)
            assertEquals(1_798_088_700_000L, observed.lastUpdatedMs)
            assertTrue(observed.offlineCached)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun parseHttpTimestampPrefersLastModifiedAndFallsBackToDate() {
        val req = okhttp3.Request.Builder().url("https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913/6/18/24.png").build()
        val withLastModified = okhttp3.Response.Builder()
            .request(req)
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("Date", "Thu, 24 Dec 2026 05:15:00 GMT")
            .header("Last-Modified", "Thu, 24 Dec 2026 05:10:00 GMT")
            .build()
        assertEquals(
            java.time.Instant.parse("2026-12-24T05:10:00Z"),
            WidgetSnapshotRenderer.parseHttpTimestamp(withLastModified)
        )

        val withDateOnly = okhttp3.Response.Builder()
            .request(req)
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("Date", "Thu, 24 Dec 2026 05:15:00 GMT")
            .build()
        assertEquals(
            java.time.Instant.parse("2026-12-24T05:15:00Z"),
            WidgetSnapshotRenderer.parseHttpTimestamp(withDateOnly)
        )
    }

    @Test
    fun concurrentAdjustZoomInDataStoreAccumulatesWithoutLostUpdates() = runBlocking {
        val dsDir = newTestSubdir("ds_concurrent_zoom")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(dsDir, "widget_zoom_test.preferences_pb") }
        )
        try {
            val appWidgetId = 303
            // Starting zoom defaults to 10; 5 concurrent +1 edits should reach 15 (within [2, 17]).
            val jobs = (1..5).map {
                async(Dispatchers.IO) {
                    WidgetViewportStore.adjustZoomInDataStore(dataStore, appWidgetId, delta = 1)
                }
            }
            jobs.awaitAll()
            assertEquals(15, WidgetViewportStore.getFromDataStore(dataStore, appWidgetId).zoom)

            // Consecutive negative deltas should also accumulate cleanly back down.
            WidgetViewportStore.adjustZoomInDataStore(dataStore, appWidgetId, delta = -2)
            WidgetViewportStore.adjustZoomInDataStore(dataStore, appWidgetId, delta = -3)
            assertEquals(10, WidgetViewportStore.getFromDataStore(dataStore, appWidgetId).zoom)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun locationOverlaysDrawWheneverEnabledWithValidCoordinates() {
        assertTrue(
            WidgetSnapshotRenderer.shouldDrawLocationOverlays(
                showRangeRings = true,
                showBlueLocationDot = true,
                latitude = 39.0707,
                longitude = -75.5602,
            )
        )
        assertTrue(
            WidgetSnapshotRenderer.shouldDrawLocationOverlays(
                showRangeRings = true,
                showBlueLocationDot = false,
                latitude = 39.0707,
                longitude = -75.5602,
            )
        )
        assertTrue(
            WidgetSnapshotRenderer.shouldDrawLocationOverlays(
                showRangeRings = false,
                showBlueLocationDot = true,
                latitude = 39.0707,
                longitude = -75.5602,
            )
        )
        assertFalse(
            WidgetSnapshotRenderer.shouldDrawLocationOverlays(
                showRangeRings = false,
                showBlueLocationDot = false,
                latitude = 39.0707,
                longitude = -75.5602,
            )
        )
        assertFalse(
            WidgetSnapshotRenderer.shouldDrawLocationOverlays(
                showRangeRings = true,
                showBlueLocationDot = true,
                latitude = Double.NaN,
                longitude = -75.5602,
            )
        )
        assertFalse(
            WidgetSnapshotRenderer.shouldDrawLocationOverlays(
                showRangeRings = true,
                showBlueLocationDot = true,
                latitude = 95.0,
                longitude = -75.5602,
            )
        )
    }

    @Test
    fun panPreviewCenterMovesOppositeDragAndWrapsAntimeridian() {
        val (northLat, westLon) = panPreviewCenter(
            lat = 39.0,
            lon = -75.0,
            zoom = 10,
            dragDxPx = 128f,
            dragDyPx = 128f,
            tileSizePx = 256,
        )
        assertTrue("Dragging map down should pan north", northLat > 39.0)
        assertTrue("Dragging map right should pan west", westLon < -75.0)

        val (clampedLat, wrappedLon) = panPreviewCenter(
            lat = 0.0,
            lon = -179.9,
            zoom = 6,
            dragDxPx = 500f,
            dragDyPx = 0f,
            tileSizePx = 256,
        )
        assertEquals(0.0, clampedLat, 0.0001)
        assertTrue("Longitude should wrap east of antimeridian", wrappedLon > 0.0)

        val (safeNanLat, safeNanLon) = panPreviewCenter(
            lat = 39.0,
            lon = -75.0,
            zoom = 10,
            dragDxPx = Float.NaN,
            dragDyPx = Float.POSITIVE_INFINITY,
            tileSizePx = 256,
        )
        assertTrue(safeNanLat.isFinite() && safeNanLat in -85.0..85.0)
        assertTrue(safeNanLon.isFinite() && safeNanLon in -180.0..180.0)
    }

    @Test
    fun clearSingleFrameFetchTokenDropsActiveTokenWithoutAffectingSiblings() {
        WidgetSnapshotWorker.clearSingleFrameFetchTokensForTest()
        try {
            WidgetSnapshotWorker.registerSingleFrameFetchToken(10, "t-10")
            WidgetSnapshotWorker.registerSingleFrameFetchToken(20, "t-20")
            assertTrue(WidgetSnapshotWorker.hasActiveSingleFrameToken(10))
            assertTrue(WidgetSnapshotWorker.hasActiveSingleFrameToken(20))

            WidgetSnapshotWorker.clearSingleFrameFetchToken(10)
            assertFalse(WidgetSnapshotWorker.hasActiveSingleFrameToken(10))
            assertTrue(WidgetSnapshotWorker.hasActiveSingleFrameToken(20))
            assertFalse(WidgetSnapshotWorker.consumeIfMatchingFetchToken(10, "t-10"))
            assertTrue(WidgetSnapshotWorker.consumeIfMatchingFetchToken(20, "t-20"))
        } finally {
            WidgetSnapshotWorker.clearSingleFrameFetchTokensForTest()
        }
    }

    @Test
    fun resolveStatusTimestampMsPrefersActualTileTimestampAndAppliesServerClockOffset() {
        val tileInstant = java.time.Instant.parse("2026-12-28T04:50:00Z")
        val deviceNowMs = java.time.Instant.parse("2026-12-28T05:00:00Z").toEpochMilli()

        // Prefers actual server tile timestamp over render wall-clock
        assertEquals(
            tileInstant.toEpochMilli(),
            WidgetSnapshotRenderer.resolveStatusTimestampMs(
                radarUnavailable = false,
                previousUpdatedMs = 100L,
                tileTimestamp = tileInstant,
                serverClockOffsetMs = 60_000L,
                deviceNowMs = deviceNowMs,
            ),
        )

        // Falls back to server-clock-anchored now when tile headers are absent
        assertEquals(
            deviceNowMs + 60_000L,
            WidgetSnapshotRenderer.resolveStatusTimestampMs(
                radarUnavailable = false,
                previousUpdatedMs = 100L,
                tileTimestamp = null,
                serverClockOffsetMs = 60_000L,
                deviceNowMs = deviceNowMs,
            ),
        )

        // Preserves previous timestamp when radar is completely unavailable
        assertEquals(
            100L,
            WidgetSnapshotRenderer.resolveStatusTimestampMs(
                radarUnavailable = true,
                previousUpdatedMs = 100L,
                tileTimestamp = tileInstant,
                serverClockOffsetMs = 60_000L,
                deviceNowMs = deviceNowMs,
            ),
        )
    }
}
