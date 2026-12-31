package com.geoauto.app.widget

import android.app.Application
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.work.Configuration
import androidx.work.ExperimentalConfigurationApi
import androidx.work.impl.WorkManagerImpl
import androidx.work.impl.close
import androidx.work.impl.utils.taskexecutor.TaskExecutor
import androidx.work.impl.utils.taskexecutor.WorkManagerTaskExecutor
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.config.GeoSweepPreferencesStore
import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.diagnostics.SharedPreferencesBootHealthStore
import com.geoauto.app.networking.SharedOkHttpFactory
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [35],
    application = Application::class,
    shadows = [WidgetSnapshotRendererBehaviorTest.ClosingShadowIoBridge::class],
)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetSnapshotRendererBehaviorTest {

    /**
     * Closes FileDescriptors released via `IoBridge.closeAndSignalBlockedThreads` so Windows does
     * not keep decoded PNGs locked across Robolectric's no-op `ShadowBlockGuardOs.close`, without
     * replacing `BlockGuardOs` / `Linux` on pre-initialized `Libcore` singletons.
     */
    @Implements(className = "libcore.io.IoBridge", isInAndroidSdk = false)
    class ClosingShadowIoBridge {
        companion object {
            @JvmStatic
            @Implementation
            fun closeAndSignalBlockedThreads(fd: FileDescriptor?) {
                closeHostFileDescriptor(fd)
            }
        }
    }

    private lateinit var appContext: Context
    private var testWorkManager: WorkManagerImpl? = null

    @Before
    @OptIn(ExperimentalConfigurationApi::class)
    fun setUp() {
        appContext = RuntimeEnvironment.getApplication()
        resetAppServices(appContext)
        WidgetSingleFrameTokens.clearAllForTest()
        SharedPreferencesBootHealthStore(appContext).saveFailureTimestamps(emptyList())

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
        for (id in listOf(10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 901)) {
            WidgetDecodedBitmapCache.invalidate(id)
        }
        SharedPreferencesBootHealthStore(appContext).saveFailureTimestamps(emptyList())
        WidgetSingleFrameTokens.clearAllForTest()
        resetAppServices(appContext)
        testWorkManager?.let {
            runCatching { it.close() }
        }
        testWorkManager = null
        WorkManagerImpl.setDelegate(null)
    }

    @Test
    fun renderToCacheFile_skipsInitializationWhenSafeModePersisted() = runBlocking {
        val widgetId = 10
        bindWidget(widgetId)
        val now = System.currentTimeMillis()
        SharedPreferencesBootHealthStore(appContext)
            .saveFailureTimestamps(listOf(now - 2_000L, now - 1_000L, now))

        val result = WidgetSnapshotRenderer.renderToCacheFile(appContext, widgetId)

        assertFalse(AppServicesContainer.isInitialized)
        assertFalse(result.offlineFallback)
        assertFalse(result.file.exists())
    }

    @Test
    fun renderToCacheFile_returnsEarlyWhenWidgetIsNotInstalled() = runBlocking {
        AppServicesContainer.initialize(appContext)
        val hits = AtomicInteger(0)
        setAppHttpClient(fakeClient { chain ->
            hits.incrementAndGet()
            pngResponse(chain.request(), createPngBytes(256, 256, Color.RED))
        })

        val result = WidgetSnapshotRenderer.renderToCacheFile(appContext, appWidgetId = 901)

        assertFalse(result.offlineFallback)
        assertFalse(result.file.exists())
        assertEquals(0, hits.get())
    }

    @Test
    fun renderToCacheFile_rendersAtomicPngInvalidatesCacheAndDrawsLocationDotLast() = runBlocking {
        val widgetId = 11
        bindWidget(widgetId)
        WidgetViewportStore.updateCenter(appContext, lat = 39.0707, lon = -75.5602, followGps = false, appWidgetId = widgetId)
        WidgetViewportStore.updateDimensions(appContext, widthPx = 320, heightPx = 240, appWidgetId = widgetId)

        // Seed an older PNG so WidgetDecodedBitmapCache holds an entry before render.
        val outFile = WidgetViewportStore.frameFile(appContext, widgetId)
        outFile.writeBytes(createPngBytes(320, 240, Color.GREEN))
        val cachedBefore = WidgetDecodedBitmapCache.load(outFile, widgetId, 1L, 320, 240)
        assertNotNull(cachedBefore)

        AppServicesContainer.initialize(appContext)
        val tileBytes = createPngBytes(256, 256, Color.RED)
        val requestedUrls = CopyOnWriteArrayList<String>()
        val lastModifiedHeader = "Thu, 24 Dec 2026 05:10:00 GMT"
        setAppHttpClient(fakeClient { chain ->
            val req = chain.request()
            requestedUrls.add(req.url.toString())
            pngResponse(req, tileBytes, lastModified = lastModifiedHeader)
        })

        val result = WidgetSnapshotRenderer.renderToCacheFile(appContext, widgetId)

        assertFalse(result.offlineFallback)
        assertTrue(result.file.isFile)
        assertTrue(result.file.length() > 0L)
        assertTrue(requestedUrls.isNotEmpty())
        assertTrue(requestedUrls.all { it.contains("nexrad-n0q-900913") })

        // Atomic move must not leave temporary files behind.
        val leftoverTmp = result.file.parentFile?.listFiles().orEmpty()
            .filter { it.name.endsWith(".tmp") }
        assertTrue("Expected no leftover .tmp files, found $leftoverTmp", leftoverTmp.isEmpty())

        val decoded = BitmapFactory.decodeFile(result.file.absolutePath)
        assertNotNull(decoded)
        assertEquals(320, decoded.width)
        assertEquals(240, decoded.height)

        // Location blue dot core (#38BDF8) must sit on top of the solid red radar tile at center.
        val centerPixel = decoded.getPixel(160, 120)
        assertEquals(Color.rgb(56, 189, 248), centerPixel)
        decoded.recycle()

        val updatedViewport = WidgetViewportStore.get(appContext, widgetId)
        assertTrue(updatedViewport.lastRenderedEpochMs > 0L)
        assertEquals(
            Instant.parse("2026-12-24T05:10:00Z").toEpochMilli(),
            updatedViewport.lastUpdatedMs,
        )
        assertFalse(updatedViewport.offlineCached)

        // Cache was invalidated during atomic commit, so reload decodes a distinct bitmap.
        val cachedAfter = WidgetDecodedBitmapCache.load(
            file = outFile,
            appWidgetId = widgetId,
            lastRenderedEpochMs = updatedViewport.lastRenderedEpochMs,
            widthPx = 320,
            heightPx = 240,
        )
        assertNotNull(cachedAfter)
        assertNotSame(cachedBefore, cachedAfter)
    }

    @Test
    fun renderToCacheFile_usesActiveCatalogTemporalOverlayWhenEnabled() = runBlocking {
        val widgetId = 12
        bindWidget(widgetId)
        WidgetViewportStore.updateCenter(appContext, lat = 39.0, lon = -98.0, followGps = false, appWidgetId = widgetId)
        WidgetViewportStore.updateDimensions(appContext, widthPx = 256, heightPx = 256, appWidgetId = widgetId)

        AppServicesContainer.initialize(appContext)
        AppServicesContainer.preferencesStore.setActiveTemporalOverlayIds(setOf("iem-goes-east-ir"))
        AppServicesContainer.preferencesStore.setTemporalOverlayOpacity(0.8f)

        val tileBytes = createPngBytes(256, 256, Color.BLUE)
        val requestedUrls = CopyOnWriteArrayList<String>()
        setAppHttpClient(fakeClient { chain ->
            requestedUrls.add(chain.request().url.toString())
            pngResponse(chain.request(), tileBytes)
        })

        val result = WidgetSnapshotRenderer.renderToCacheFile(appContext, widgetId)

        assertFalse(result.offlineFallback)
        assertTrue(requestedUrls.isNotEmpty())
        assertTrue(requestedUrls.all { it.contains("goes_east_conus_ch13") })
    }

    @Test
    fun renderToCacheFile_usesCustomOgcRasterLayerZoomBoundsAndEncodesQueryParams() = runBlocking {
        val widgetId = 13
        bindWidget(widgetId)
        WidgetViewportStore.updateCenter(appContext, lat = 40.0, lon = -105.0, followGps = false, appWidgetId = widgetId)
        WidgetViewportStore.updateDimensions(appContext, widthPx = 256, heightPx = 256, appWidgetId = widgetId)
        WidgetViewportStore.setBasemapConfig(
            context = appContext,
            tileTemplateUrl = WidgetViewportStore.DEFAULT_BASEMAP_TILE_TEMPLATE_URL,
            userAgent = "GeoSweepTestAgent/1.0",
            appWidgetId = widgetId,
        )

        AppServicesContainer.initialize(appContext)
        AppServicesContainer.preferencesStore.setUnitSystem(MeasurementSystem.METRIC)
        AppServicesContainer.ogcConfigStore.configureOgcLayers(
            endpoint = "https://custom.example",
            layers = listOf(
                MapLayerConfig(
                    id = "custom_radar",
                    name = "Custom Radar",
                    urlTemplate = "https://custom.example/tiles/{z}/{y}/{x}.png?style=radar 1",
                    type = MapLayerType.RASTER,
                    cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
                    minZoom = 4.0,
                    maxZoom = 8.0,
                    opacity = 0.65f,
                    enabled = true,
                ),
            ),
        )

        val tileBytes = createPngBytes(256, 256, Color.CYAN)
        val capturedRequests = CopyOnWriteArrayList<Request>()
        setAppHttpClient(fakeClient { chain ->
            capturedRequests.add(chain.request())
            pngResponse(chain.request(), tileBytes)
        })

        val result = WidgetSnapshotRenderer.renderToCacheFile(appContext, widgetId)

        assertFalse(result.offlineFallback)
        assertTrue(capturedRequests.isNotEmpty())
        assertTrue(capturedRequests.all { it.url.toString().startsWith("https://custom.example/tiles/8/") })
        assertTrue(capturedRequests.all { it.url.encodedQuery == "style=radar%201" })
        assertTrue(capturedRequests.all { it.header("User-Agent") == "GeoSweepTestAgent/1.0" })
        assertTrue(capturedRequests.all { it.header("Accept") == "image/png, image/webp" })
        assertTrue(capturedRequests.all { it.header("X-GeoAuto-Layer-Id") == "widget-ogc-overlay" })
    }

    @Test
    fun renderToCacheFile_rendersWithoutNetworkWhenOverlayDisabledAndOverlaysHidden() = runBlocking {
        val widgetId = 14
        bindWidget(widgetId)
        WidgetViewportStore.saveSettings(
            context = appContext,
            appWidgetId = widgetId,
            settings = WidgetSettings(
                locationSource = WidgetLocationSource.PINNED_COORDINATE,
                pinnedLabel = "Quiet",
                pinnedLat = 39.0,
                pinnedLon = -105.0,
                zoomLevel = 9f,
                showRangeRings = false,
                showBlueLocationDot = false,
            ),
        )
        WidgetViewportStore.updateDimensions(appContext, widthPx = 240, heightPx = 180, appWidgetId = widgetId)

        AppServicesContainer.initialize(appContext)
        AppServicesContainer.preferencesStore.setNexradEnabled(false)
        AppServicesContainer.preferencesStore.setActivePlaybackLayerName(
            GeoSweepPreferencesStore.PLAYBACK_LAYER_OBSERVATIONS
        )
        val requestCount = AtomicInteger(0)
        setAppHttpClient(fakeClient { chain ->
            requestCount.incrementAndGet()
            errorResponse(chain.request(), 500)
        })

        val result = WidgetSnapshotRenderer.renderToCacheFile(appContext, widgetId)

        assertFalse(result.offlineFallback)
        assertEquals(0, requestCount.get())
        assertTrue(result.file.isFile)
        val decoded = BitmapFactory.decodeFile(result.file.absolutePath)
        assertNotNull(decoded)
        assertEquals(240, decoded.width)
        assertEquals(180, decoded.height)
        // Blue dot disabled: center must not be painted with blue dot core color.
        assertFalse(decoded.getPixel(120, 90) == Color.rgb(56, 189, 248))
        decoded.recycle()
        assertTrue(WidgetViewportStore.get(appContext, widgetId).lastUpdatedMs > 0L)
    }

    @Test
    fun renderToCacheFile_followsLiveGpsFixAndAppFallbackCenterAndPersistsCenter() = runBlocking {
        val liveWidgetId = 15
        val fallbackWidgetId = 16
        bindWidget(liveWidgetId)
        bindWidget(fallbackWidgetId)
        WidgetViewportStore.updateDimensions(appContext, 240, 180, liveWidgetId)
        WidgetViewportStore.updateDimensions(appContext, 240, 180, fallbackWidgetId)

        AppServicesContainer.initialize(appContext)
        AppServicesContainer.preferencesStore.setNexradEnabled(false)
        setAppHttpClient(fakeClient { chain -> pngResponse(chain.request(), createPngBytes(64, 64, Color.BLUE)) })

        // 1. Live GPS fix updates followGps widget center.
        AppServicesContainer.locationSessionManager.processFixForState(
            latitude = 35.2226,
            longitude = -97.4395,
            elapsedRealtimeMs = 1_000L,
        )
        WidgetSnapshotRenderer.renderToCacheFile(appContext, liveWidgetId)
        val liveVp = WidgetViewportStore.get(appContext, liveWidgetId)
        assertEquals(35.2226, liveVp.latitude, 0.0001)
        assertEquals(-97.4395, liveVp.longitude, 0.0001)
        assertTrue(liveVp.followGps)

        // 2. Without recent GPS fix, followGps uses persisted app fallback center.
        AppServicesContainer.locationSessionManager.resetForTests()
        WidgetViewportStore.recordAppFallbackCenter(appContext, 32.7767, -96.7970)
        WidgetSnapshotRenderer.renderToCacheFile(appContext, fallbackWidgetId)
        val fallbackVp = WidgetViewportStore.get(appContext, fallbackWidgetId)
        assertEquals(32.777, fallbackVp.latitude, 0.0001)
        assertEquals(-96.797, fallbackVp.longitude, 0.0001)
    }

    @Test
    fun renderToCacheFile_preservesExistingFrameOn429_500_504AndCorruptPayload() = runBlocking {
        val widgetId = 17
        bindWidget(widgetId)
        WidgetViewportStore.updateCenter(appContext, 39.0707, -75.5602, followGps = false, appWidgetId = widgetId)
        WidgetViewportStore.updateDimensions(appContext, 240, 180, widgetId)
        WidgetViewportStore.recordRenderOutcome(
            context = appContext,
            appWidgetId = widgetId,
            renderedEpochMs = 1_700_000_000_000L,
            updatedEpochMs = 1_700_000_000_000L,
            offlineCached = false,
        )
        val existingBytes = createPngBytes(240, 180, Color.MAGENTA)
        val outFile = WidgetViewportStore.frameFile(appContext, widgetId)
        outFile.writeBytes(existingBytes)

        AppServicesContainer.initialize(appContext)
        val failureScenarios: List<(Request) -> Response> = listOf(
            { req -> errorResponse(req, 429) },
            { req -> errorResponse(req, 500) },
            { req -> errorResponse(req, 504) },
            { req ->
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "image/png")
                    .body("not-a-valid-png".toByteArray().toResponseBody("image/png".toMediaType()))
                    .build()
            },
        )

        for (scenario in failureScenarios) {
            WidgetViewportStore.markOfflineCached(appContext, widgetId, false)
            setAppHttpClient(fakeClient { chain -> scenario(chain.request()) })

            val result = WidgetSnapshotRenderer.renderToCacheFile(appContext, widgetId)

            assertTrue(result.offlineFallback)
            assertArrayEquals(existingBytes, outFile.readBytes())
            val vp = WidgetViewportStore.get(appContext, widgetId)
            assertTrue(vp.offlineCached)
            assertEquals(1_700_000_000_000L, vp.lastUpdatedMs)
        }
    }

    @Test
    fun renderToCacheFile_publishesInitialFallbackFrameWhenNoPreviousFrameExists() = runBlocking {
        val widgetId = 18
        bindWidget(widgetId)
        WidgetViewportStore.updateCenter(appContext, 39.0707, -75.5602, followGps = false, appWidgetId = widgetId)
        WidgetViewportStore.updateDimensions(appContext, 240, 180, widgetId)

        AppServicesContainer.initialize(appContext)
        setAppHttpClient(fakeClient { chain -> errorResponse(chain.request(), 500) })

        val result = WidgetSnapshotRenderer.renderToCacheFile(appContext, widgetId)

        assertTrue(result.offlineFallback)
        assertTrue(result.file.isFile)
        assertTrue(result.file.length() > 0L)
        val vp = WidgetViewportStore.get(appContext, widgetId)
        assertTrue(vp.offlineCached)
        assertEquals(0L, vp.lastUpdatedMs)
    }

    @Test
    fun renderToCacheFile_fallsBackToOnlyIfCachedStaleTileWhenForceRefreshFails() = runBlocking {
        val widgetId = 19
        bindWidget(widgetId)
        WidgetViewportStore.updateCenter(appContext, 39.0707, -75.5602, followGps = false, appWidgetId = widgetId)
        WidgetViewportStore.updateDimensions(appContext, 240, 180, widgetId)

        AppServicesContainer.initialize(appContext)
        val cachedTileBytes = createPngBytes(256, 256, Color.YELLOW)
        val primaryMaxAges = CopyOnWriteArrayList<Int>()
        val staleFallbackHits = AtomicInteger(0)

        setAppHttpClient(fakeClient { chain ->
            val req = chain.request()
            if (req.cacheControl.onlyIfCached) {
                staleFallbackHits.incrementAndGet()
                pngResponse(req, cachedTileBytes, dateHeader = "Thu, 24 Dec 2026 04:55:00 GMT")
            } else {
                primaryMaxAges.add(req.cacheControl.maxAgeSeconds)
                errorResponse(req, 504)
            }
        })

        val result = WidgetSnapshotRenderer.renderToCacheFile(
            context = appContext,
            appWidgetId = widgetId,
            forceRefresh = true,
        )

        assertTrue(result.offlineFallback)
        assertTrue(result.file.isFile)
        assertTrue(primaryMaxAges.isNotEmpty())
        assertTrue("forceRefresh should request max-age=0", primaryMaxAges.all { it == 0 })
        assertTrue("Expected only-if-cached fallback attempts", staleFallbackHits.get() > 0)
        assertEquals(
            Instant.parse("2026-12-24T04:55:00Z").toEpochMilli(),
            WidgetViewportStore.get(appContext, widgetId).lastUpdatedMs,
        )
    }

    @Test
    fun decodeBoundedTileResponse_rejectsErrorsNonImageOversizedAndCorruptAndAcceptsValidPng() {
        val req = Request.Builder().url("https://tiles.example/6/18/24.png").build()
        val valid64 = createPngBytes(64, 64, Color.GREEN)
        val oversized600 = createPngBytes(600, 600, Color.BLUE)
        val oversizedBytes = ByteArray(1_048_577) { 0x42 }

        assertNull(WidgetSnapshotRenderer.decodeBoundedTileResponse(errorResponse(req, 429)))
        assertNull(WidgetSnapshotRenderer.decodeBoundedTileResponse(errorResponse(req, 500)))
        assertNull(WidgetSnapshotRenderer.decodeBoundedTileResponse(errorResponse(req, 504)))

        val htmlResp = Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("Content-Type", "text/html; charset=utf-8")
            .body("<html>oops</html>".toResponseBody("text/html".toMediaType()))
            .build()
        assertNull(WidgetSnapshotRenderer.decodeBoundedTileResponse(htmlResp))

        val corruptResp = Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("Content-Type", "image/png")
            .body(byteArrayOf(1, 2, 3, 4).toResponseBody("image/png".toMediaType()))
            .build()
        assertNull(WidgetSnapshotRenderer.decodeBoundedTileResponse(corruptResp))

        val hugeDimsResp = pngResponse(req, oversized600)
        assertNull(WidgetSnapshotRenderer.decodeBoundedTileResponse(hugeDimsResp))

        val hugeBytesResp = Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("Content-Type", "image/png")
            .body(oversizedBytes.toResponseBody("image/png".toMediaType()))
            .build()
        assertNull(WidgetSnapshotRenderer.decodeBoundedTileResponse(hugeBytesResp))

        val validWithParams = Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("Content-Type", "image/png; charset=binary")
            .body(valid64.toResponseBody("image/png".toMediaType()))
            .build()
        val decoded = WidgetSnapshotRenderer.decodeBoundedTileResponse(validWithParams)
        assertNotNull(decoded)
        assertEquals(64, decoded!!.width)
        assertEquals(64, decoded.height)
        decoded.recycle()

        val validWithoutContentType = Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(valid64.toResponseBody(null))
            .build()
        val decodedNoHeader = WidgetSnapshotRenderer.decodeBoundedTileResponse(validWithoutContentType)
        assertNotNull(decodedNoHeader)
        decodedNoHeader!!.recycle()
    }

    @Test
    fun parseHttpTimestamp_usesCacheResponseDateAndReturnsNullOnMissingOrInvalid() {
        val req = Request.Builder().url("https://tiles.example/6/18/24.png").build()
        val cacheResp = Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("Date", "Thu, 24 Dec 2026 04:00:00 GMT")
            .build()
        val withCacheResponse = Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("Date", "Thu, 24 Dec 2026 05:00:00 GMT")
            .cacheResponse(cacheResp)
            .build()
        assertEquals(
            Instant.parse("2026-12-24T04:00:00Z"),
            WidgetSnapshotRenderer.parseHttpTimestamp(withCacheResponse),
        )

        val missingHeaders = Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .build()
        assertNull(WidgetSnapshotRenderer.parseHttpTimestamp(missingHeaders))

        val malformedHeader = Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("Date", "not-an-rfc1123-date")
            .build()
        assertNull(WidgetSnapshotRenderer.parseHttpTimestamp(malformedHeader))
    }

    @Test
    fun deleteWidgetAndMarkFailedIfInstalled_enforceInstallationAndCleanup() = runBlocking {
        val installedId = 20
        val uninstalledId = 21
        bindWidget(installedId)
        WidgetViewportStore.updateCenter(appContext, 41.0, -104.0, followGps = false, appWidgetId = installedId)
        WidgetViewportStore.updateCenter(appContext, 42.0, -103.0, followGps = false, appWidgetId = uninstalledId)
        val frame = WidgetViewportStore.frameFile(appContext, installedId)
        frame.writeBytes(createPngBytes(256, 256, Color.RED))
        assertNotNull(WidgetDecodedBitmapCache.load(frame, installedId, 10L, 256, 256))

        WidgetSnapshotRenderer.markFailedIfInstalled(appContext, installedId)
        WidgetSnapshotRenderer.markFailedIfInstalled(appContext, uninstalledId)
        assertTrue(WidgetViewportStore.get(appContext, installedId).offlineCached)
        assertFalse(WidgetViewportStore.get(appContext, uninstalledId).offlineCached)

        WidgetSnapshotRenderer.deleteWidget(appContext, installedId)
        assertFalse(frame.exists())
        assertNull(WidgetDecodedBitmapCache.load(frame, installedId, 10L, 256, 256))
        assertEquals(39.0707, WidgetViewportStore.get(appContext, installedId).latitude, 0.01)
    }

    @Test
    fun locationOverlayRenderer_drawsRangeRingsBeforeBlueDotAndRespectsFlags() {
        val ringFillPaint = Paint().apply {
            style = Paint.Style.FILL
            color = Color.RED
        }

        // 1. Both enabled: rings callback executes first, then blue dot overwrites center.
        val bothBitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        val bothCanvas = Canvas(bothBitmap)
        bothCanvas.drawColor(Color.BLACK)
        var ringCalls = 0
        WidgetLocationOverlayRenderer.drawOverlays(
            canvas = bothCanvas,
            centerX = 50f,
            centerY = 50f,
            density = 1f,
            showRangeRings = true,
            showBlueLocationDot = true,
            drawRangeRings = {
                ringCalls++
                bothCanvas.drawCircle(50f, 50f, 25f, ringFillPaint)
            },
        )
        assertEquals(1, ringCalls)
        assertEquals(Color.rgb(56, 189, 248), bothBitmap.getPixel(50, 50))
        // Border pixel at (57, 50) is anti-aliased white over red ring fill.
        val borderPx = bothBitmap.getPixel(57, 50)
        assertTrue(Color.red(borderPx) > 220 && Color.green(borderPx) > 220 && Color.blue(borderPx) > 220)
        assertEquals(Color.RED, bothBitmap.getPixel(70, 50))
        bothBitmap.recycle()

        // 2. Rings only: callback runs, center keeps ring color (no blue dot).
        val ringsOnlyBitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        val ringsOnlyCanvas = Canvas(ringsOnlyBitmap)
        ringsOnlyCanvas.drawColor(Color.BLACK)
        var ringsOnlyCalls = 0
        WidgetLocationOverlayRenderer.drawOverlays(
            canvas = ringsOnlyCanvas,
            centerX = 50f,
            centerY = 50f,
            density = 1f,
            showRangeRings = true,
            showBlueLocationDot = false,
            drawRangeRings = {
                ringsOnlyCalls++
                ringsOnlyCanvas.drawCircle(50f, 50f, 10f, ringFillPaint)
            },
        )
        assertEquals(1, ringsOnlyCalls)
        assertEquals(Color.RED, ringsOnlyBitmap.getPixel(50, 50))
        ringsOnlyBitmap.recycle()

        // 3. Dot only: rings callback skipped, blue dot drawn.
        val dotOnlyBitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        val dotOnlyCanvas = Canvas(dotOnlyBitmap)
        dotOnlyCanvas.drawColor(Color.BLACK)
        var dotOnlyRingCalls = 0
        WidgetLocationOverlayRenderer.drawOverlays(
            canvas = dotOnlyCanvas,
            centerX = 50f,
            centerY = 50f,
            density = 1f,
            showRangeRings = false,
            showBlueLocationDot = true,
            drawRangeRings = { dotOnlyRingCalls++ },
        )
        assertEquals(0, dotOnlyRingCalls)
        assertEquals(Color.rgb(56, 189, 248), dotOnlyBitmap.getPixel(50, 50))
        assertEquals(Color.BLACK, dotOnlyBitmap.getPixel(90, 90))
        dotOnlyBitmap.recycle()

        // 4. Both disabled: neither callback nor dot drawn.
        val noneBitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        val noneCanvas = Canvas(noneBitmap)
        noneCanvas.drawColor(Color.BLACK)
        var noneRingCalls = 0
        WidgetLocationOverlayRenderer.drawOverlays(
            canvas = noneCanvas,
            centerX = 50f,
            centerY = 50f,
            density = 1f,
            showRangeRings = false,
            showBlueLocationDot = false,
            drawRangeRings = { noneRingCalls++ },
        )
        assertEquals(0, noneRingCalls)
        assertEquals(Color.BLACK, noneBitmap.getPixel(50, 50))
        noneBitmap.recycle()
    }

    private fun bindWidget(appWidgetId: Int) {
        val manager = AppWidgetManager.getInstance(appContext)
        val info = AppWidgetProviderInfo().apply {
            provider = ComponentName(appContext, GeoMapAppWidgetReceiver::class.java)
        }
        Shadows.shadowOf(manager).addBoundWidget(appWidgetId, info)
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

    private fun createPngBytes(width: Int, height: Int, color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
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

    private fun pngResponse(
        request: Request,
        bytes: ByteArray,
        lastModified: String? = null,
        dateHeader: String? = null,
    ): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .header("Content-Type", "image/png")
        .apply {
            if (lastModified != null) header("Last-Modified", lastModified)
            if (dateHeader != null) header("Date", dateHeader)
        }
        .body(bytes.toResponseBody("image/png".toMediaType()))
        .build()

    private fun errorResponse(request: Request, code: Int): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("HTTP $code")
        .body(ByteArray(0).toResponseBody("text/plain".toMediaType()))
        .build()
}

private fun closeHostFileDescriptor(fd: FileDescriptor?) {
    if (fd != null &&
        fd !== FileDescriptor.`in` &&
        fd !== FileDescriptor.out &&
        fd !== FileDescriptor.err &&
        fd.valid()
    ) {
        runCatching { FileInputStream(fd).close() }
    }
}
