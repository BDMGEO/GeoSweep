package com.geoauto.app.temporal

import android.app.Application
import android.os.PowerManager
import androidx.work.BackoffPolicy
import com.geoauto.app.data.DefaultEndpoints
import com.geoauto.app.networking.SafeRedirectAndSizeInterceptor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class TemporalClientsAndCoordinatorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // region TemporalClients (tileCollection, parseTemporalExtent, ExtentClient, Preloader)

    @Test
    fun tileCollectionHandlesValidAndMalformedTemplates() {
        assertEquals(
            "https://ogc.example.test/api" to "radar",
            tileCollection("https://ogc.example.test/api/collections/radar/tiles/WebMercatorQuad/{z}/{y}/{x}?token=abc#frag")
        )
        assertNull(tileCollection("not a url"))
        assertNull(tileCollection("https://ogc.example.test/tiles/{z}/{y}/{x}"))
        assertNull(tileCollection("https://ogc.example.test/collections/radar/items"))
        assertNull(tileCollection("https://ogc.example.test/collections/{id}/tiles/{z}/{y}/{x}"))
        assertNull(tileCollection("https://ogc.example.test/collections/ /tiles/{z}/{y}/{x}"))
    }

    @Test
    fun parseTemporalExtentCoversFormatsOpenEndedBoundsCappingAndOverallIntervalRemoval() {
        assertNull(parseTemporalExtent("{}"))
        assertNull(parseTemporalExtent("""{"extent":{}}"""))
        assertNull(parseTemporalExtent("""{"extent":{"temporal":{"interval":[[null,null],["2026-12-05T12:00:00Z","2026-12-05T11:00:00Z"],"bad"]}}}"""))

        // Leading overall extent NOT removed when a sub-interval extends beyond it
        val keptAll = parseTemporalExtent(
            """{"extent":{"temporal":{"interval":[
                ["2026-12-05T10:00:00Z","2026-12-05T12:00:00Z"],
                ["2026-12-05T11:00:00Z","2026-12-05T13:00:00Z"]
            ]}}}"""
        )!!
        assertEquals(2, keptAll.intervals.size)
        assertEquals(Instant.parse("2026-12-05T10:00:00Z"), keptAll.start)
        assertEquals(Instant.parse("2026-12-05T13:00:00Z"), keptAll.end)

        // Open-ended intervals yield null start / null end
        val openStart = parseTemporalExtent(
            """{"extent":{"temporal":{"interval":[["null","2026-12-05T12:00:00+02:00"]]}}}"""
        )!!
        assertNull(openStart.start)
        assertEquals(Instant.parse("2026-12-05T10:00:00Z"), openStart.end)

        val openEnd = parseTemporalExtent(
            """{"extent":{"temporal":{"interval":[["2026-12-05",null]]}}}"""
        )!!
        assertEquals(Instant.parse("2026-12-05T00:00:00Z"), openEnd.start)
        assertNull(openEnd.end)

        // LocalDateTime, LocalDate, OffsetDateTime, blank, and unparseable values
        val multiFormat = parseTemporalExtent(
            """{"extent":{"temporal":{"values":[
                "2026-12-05T12:30:00",
                "2026-12-05T12:30:00-05:00",
                "2026-12-05",
                "",
                "null",
                "not-a-date"
            ]}}}"""
        )!!
        assertEquals(
            listOf(
                Instant.parse("2026-12-05T12:30:00Z"),
                Instant.parse("2026-12-05T17:30:00Z"),
                Instant.parse("2026-12-05T00:00:00Z")
            ),
            multiFormat.values
        )

        // > 128 intervals capped to the most recent 128
        val base = Instant.parse("2026-01-01T00:00:00Z")
        val ranges = JSONArray().apply {
            repeat(140) { i ->
                val s = base.plusSeconds(i * 600L)
                put(JSONArray().put(s.toString()).put(s.plusSeconds(300L).toString()))
            }
        }
        val capped = parseTemporalExtent(
            JSONObject().put("extent", JSONObject().put("temporal", JSONObject().put("interval", ranges))).toString()
        )!!
        assertEquals(128, capped.intervals.size)
        assertEquals(base.plusSeconds(12 * 600L), capped.start)
    }

    @Test
    fun temporalCollectionExtentClientHandlesSuccessErrorsHtmlOversizedAndCancellation() = runBlocking {
        var handler: (Request) -> Response = { error("unset") }
        val http = OkHttpClient.Builder().addInterceptor { handler(it.request()) }.build()
        val client = TemporalCollectionExtentClient("https://ogc.example.test", http)

        fun resp(req: Request, code: Int, body: String, ct: String = "application/json") =
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("m")
                .header("Content-Type", ct)
                .body(body.toResponseBody(ct.toMediaType())).build()

        handler = {
            assertEquals("temporal-metadata", it.header("X-GeoAuto-Layer-Id"))
            resp(it, 200, """{"extent":{"temporal":{"values":["2026-12-05T12:00:00Z"]}}}""")
        }
        val ok = client.fetch("radar")
        assertNotNull(ok)
        assertEquals(listOf(Instant.parse("2026-12-05T12:00:00Z")), ok!!.values)

        handler = { resp(it, 404, "missing") }
        assertNull(client.fetch("radar"))

        handler = { resp(it, 200, "<html>login</html>", "text/html") }
        assertNull(client.fetch("radar"))

        handler = { req ->
            val big = ByteArray(com.geoauto.app.data.OgcEdrClient.MAX_EDR_BYTES.toInt() + 16) { 'a'.code.toByte() }
                .toResponseBody("application/json".toMediaType())
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .header("Content-Type", "application/json").body(big).build()
        }
        assertNull(client.fetch("radar"))

        handler = { throw IOException("offline") }
        assertNull(client.fetch("radar"))

        // Cancellation rethrown
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val slowHttp = OkHttpClient.Builder().addInterceptor {
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
            throw IOException("canceled")
        }.build()
        val slowClient = TemporalCollectionExtentClient("https://ogc.example.test", slowHttp)
        val caught = CompletableDeferred<Boolean>()
        val job = launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                slowClient.fetch("radar")
                caught.complete(false)
            } catch (_: CancellationException) {
                caught.complete(true)
            }
        }
        assertTrue(entered.await(3, TimeUnit.SECONDS))
        job.cancel()
        release.countDown()
        assertTrue(caught.await())
    }

    @Test
    fun okHttpTemporalFramePreloaderValidatesImagesWmsProbeOversizedAndCancellation() = runBlocking {
        var lastUrl: String? = null
        var handler: (Request) -> Response = { error("unset") }
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            lastUrl = chain.request().url.toString()
            handler(chain.request())
        }.build()

        var dynamicBbox = ""
        val preloader = OkHttpTemporalFramePreloader(
            httpClient = http,
            probeBboxProvider = { dynamicBbox },
            probeTileProvider = { TemporalTileCoordinate(4, 5, 6) }
        )

        val validPng = byteArrayOf(
            -119, 80, 78, 71, 13, 10, 26, 10,
            0, 0, 0, 0,
            'I'.code.toByte(), 'E'.code.toByte(), 'N'.code.toByte(), 'D'.code.toByte(),
            1, 2, 3, 4
        )
        val validWebp = byteArrayOf(
            'R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(),
            8, 0, 0, 0,
            'W'.code.toByte(), 'E'.code.toByte(), 'B'.code.toByte(), 'P'.code.toByte(),
            0, 0, 0, 0
        )

        val xyzLayer = TemporalLayerConfig(
            layerId = "obs",
            layerName = "Obs",
            tileUrlTemplate = "https://ogc.example.test/tiles/{z}/{y}/{x}.png"
        )
        val xyzFrame = TemporalFrame(
            timestamp = Instant.parse("2026-12-05T12:00:00Z"),
            sourceId = "s",
            rasterLayerId = "l",
            tileUrlTemplate = xyzLayer.tileUrlTemplate
        )
        val wmsLayer = IemRadarLayerConfig.create(0.75f)
        val wmsFrame = TemporalFrame(
            timestamp = Instant.parse("2026-12-05T12:00:00Z"),
            sourceId = "ws",
            rasterLayerId = "wl",
            tileUrlTemplate = IemRadarWmsUrlBuilder.build(timestamp = Instant.parse("2026-12-05T12:00:00Z"))
        )

        fun imgResp(req: Request, code: Int, bytes: ByteArray, ct: String = "image/png; charset=binary") =
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("m")
                .header("Content-Type", ct)
                .body(bytes.toResponseBody(ct.toMediaType())).build()

        // 404 & 204 -> MISSING
        handler = { imgResp(it, 404, byteArrayOf()) }
        assertEquals(FrameAvailability.MISSING, preloader.preload(xyzLayer, xyzFrame))
        assertTrue(lastUrl!!.contains("/4/6/5.png"))

        handler = { imgResp(it, 204, byteArrayOf()) }
        assertEquals(FrameAvailability.MISSING, preloader.preload(xyzLayer, xyzFrame))

        // 500 -> FAILED
        handler = { imgResp(it, 500, byteArrayOf()) }
        assertEquals(FrameAvailability.FAILED, preloader.preload(xyzLayer, xyzFrame))

        // Valid PNG with blank dynamicBbox falling back to default bbox and WMS 32x32 shrink
        handler = { imgResp(it, 200, validPng, "image/png; charset=binary") }
        assertEquals(FrameAvailability.AVAILABLE, preloader.preload(wmsLayer, wmsFrame))
        assertTrue(lastUrl!!.contains("WIDTH=32"))
        assertTrue(lastUrl!!.contains("HEIGHT=32"))

        // Custom dynamicBbox + valid WebP
        dynamicBbox = OkHttpTemporalFramePreloader.bboxForLatLon(40.0, -105.0)
        assertTrue(dynamicBbox.split(',').size == 4)
        val tileCoord = OkHttpTemporalFramePreloader.tileForLatLon(40.0, -105.0, 6)
        assertEquals(6, tileCoord.z)

        handler = { imgResp(it, 200, validWebp, "image/webp") }
        assertEquals(FrameAvailability.AVAILABLE, preloader.preload(wmsLayer, wmsFrame))
        assertTrue(lastUrl!!.contains(dynamicBbox))

        // Non-image content-type & corrupt bytes -> FAILED
        handler = { imgResp(it, 200, validPng, "application/json") }
        assertEquals(FrameAvailability.FAILED, preloader.preload(xyzLayer, xyzFrame))

        handler = { imgResp(it, 200, byteArrayOf(1, 2, 3, 4), "image/png") }
        assertEquals(FrameAvailability.FAILED, preloader.preload(xyzLayer, xyzFrame))

        // Oversized (> 5 MiB) -> FAILED
        handler = { req ->
            val oversized = object : ResponseBody() {
                override fun contentType() = "image/png".toMediaType()
                override fun contentLength() = -1L
                override fun source(): BufferedSource =
                    Buffer().write(ByteArray(SafeRedirectAndSizeInterceptor.MAX_TILE_RESPONSE_BYTES.toInt() + 16))
            }
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .header("Content-Type", "image/png").body(oversized).build()
        }
        assertEquals(FrameAvailability.FAILED, preloader.preload(xyzLayer, xyzFrame))

        // Network IOException -> FAILED
        handler = { throw IOException("timeout") }
        assertEquals(FrameAvailability.FAILED, preloader.preload(xyzLayer, xyzFrame))

        // Cancellation rethrown
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val cancelHttp = OkHttpClient.Builder().addInterceptor {
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
            throw IOException("canceled")
        }.build()
        val cancelPreloader = OkHttpTemporalFramePreloader(cancelHttp)
        val caught = CompletableDeferred<Boolean>()
        val job = launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                cancelPreloader.preload(xyzLayer, xyzFrame)
                caught.complete(false)
            } catch (_: CancellationException) {
                caught.complete(true)
            }
        }
        assertTrue(entered.await(3, TimeUnit.SECONDS))
        job.cancel()
        release.countDown()
        assertTrue(caught.await())
    }

    // endregion

    // region PhonePlaybackCoordinator

    @Test
    fun phonePlaybackCoordinatorLoadsObservationsHistoricalHiddenLiveAndObservesTimeline() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val port = object : MapLibreTemporalLayerPort {
            override fun addRasterFrame(spec: TemporalRasterFrameSpec) = Unit
            override fun setRasterOpacity(rasterLayerId: String, opacity: Float) = Unit
            override fun removeRasterFrame(sourceId: String, rasterLayerId: String) = Unit
        }
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = null,
            mapDispatcher = dispatcher
        )
        val tracker = TimeSliceHealthTracker()
        val end = Instant.parse("2026-12-05T18:00:00Z")

        try {
            // 1. RADAR_LIVE when hidden (opacity == 0f) or disabled -> no-op
            val liveCoordinator = PhonePlaybackCoordinator(controller, TemporalPlaybackLayer.RADAR_LIVE, 2, tracker)
            liveCoordinator.load(null, nexradEnabled = false, nexradOpacity = 0.7f, radarHistoryEnd = end, liveWindow = Duration.ofMinutes(30), restoredTimestamp = null)
            assertEquals(0, controller.state.value.totalFrames)
            liveCoordinator.load(null, nexradEnabled = true, nexradOpacity = 0f, radarHistoryEnd = end, liveWindow = Duration.ofMinutes(30), restoredTimestamp = null)
            assertEquals(0, controller.state.value.totalFrames)

            // 2. OBSERVATIONS with invalid/missing template -> no-op
            val obsCoordinator = PhonePlaybackCoordinator(controller, TemporalPlaybackLayer.OBSERVATIONS, 2, tracker)
            obsCoordinator.load(null, true, 0.8f, end, Duration.ofMinutes(30), null)
            obsCoordinator.load("https://example.test/missing-placeholders", true, 0.8f, end, Duration.ofMinutes(30), null)
            assertEquals(0, controller.state.value.totalFrames)

            // 3. OBSERVATIONS with non-collection template (skips AppServicesContainer.httpClient) + nexradEnabled=false -> opacity=0f
            obsCoordinator.load(
                obsTemplate = "https://example.test/tiles/{z}/{y}/{x}.png",
                nexradEnabled = false,
                nexradOpacity = 0.8f,
                radarHistoryEnd = end,
                liveWindow = Duration.ofMinutes(30),
                restoredTimestamp = null
            )
            runCurrent()
            assertTrue(controller.state.value.totalFrames > 0)

            // 4. RADAR_HISTORICAL loads bounded 1..6h window and configures tracker
            val histCoordinator = PhonePlaybackCoordinator(controller, TemporalPlaybackLayer.RADAR_HISTORICAL, 10, tracker)
            val restored = end.minus(Duration.ofMinutes(15))
            histCoordinator.load(
                obsTemplate = null,
                nexradEnabled = true,
                nexradOpacity = 0.72f,
                radarHistoryEnd = end,
                liveWindow = Duration.ofMinutes(30),
                restoredTimestamp = restored
            )
            runCurrent()
            assertEquals(72, controller.state.value.totalFrames)
            assertEquals(restored, controller.state.value.currentTimestamp)
            assertEquals("NEXRAD Archive (10h)", tracker.state.value.layerTitle)
            assertEquals(restored.toEpochMilli(), tracker.state.value.activePlaybackEpochMillis)

            // 5. observeTimeline updates active playback cursor when timestamps are unchanged
            val obsJob = scope.launch { histCoordinator.observeTimeline() }
            runCurrent()
            controller.seekTo(10)
            runCurrent()
            assertEquals(controller.state.value.timestamps[10].toEpochMilli(), tracker.state.value.activePlaybackEpochMillis)
            obsJob.cancel()

            // 6. Null tracker is safe
            val noTrackerCoordinator = PhonePlaybackCoordinator(controller, TemporalPlaybackLayer.RADAR_HISTORICAL, 0, null)
            noTrackerCoordinator.load(null, true, 0.5f, end, Duration.ofMinutes(30), null)
            runCurrent()
            assertEquals(12, controller.state.value.totalFrames) // clamped to 1h -> 12 frames
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    // endregion

    // region TimeSliceTelemetryHooks (Matcher & Interceptor)

    @Test
    fun timeSliceTileUrlMatcherMatchesAllSupportedFormatsAndSkipsPreflight() {
        val latestEpoch = Instant.parse("2026-12-05T18:00:00Z").toEpochMilli()
        var providerEpoch: Long? = latestEpoch
        val matcher = TimeSliceTileUrlMatcher { providerEpoch }

        // 1. WMS GetMap (normal + lowercase + 32x32 preflight skipped + missing TIME/BBOX skipped)
        val wms = matcher.match(
            "https://mesonet.agron.iastate.edu/cgi-bin/wms/nexrad/n0q-t.cgi?REQUEST=GetMap&WIDTH=256&HEIGHT=256&TIME=2026-12-05T17:55:00Z&BBOX=1,2,3,4"
        )!!
        assertEquals(Instant.parse("2026-12-05T17:55:00Z").toEpochMilli(), wms.epochMillis)
        assertEquals("wms:1,2,3,4", wms.tileKey)

        assertNull(
            matcher.match("https://mesonet.agron.iastate.edu/cgi-bin/wms/nexrad/n0q-t.cgi?request=getmap&width=32&height=32&time=2026-12-05T17:55:00Z&bbox=1,2,3,4")
        )
        assertNull(matcher.match("https://mesonet.agron.iastate.edu/cgi-bin/wms/nexrad/n0q-t.cgi?REQUEST=GetMap&BBOX=1,2,3,4"))
        assertNull(matcher.match("https://mesonet.agron.iastate.edu/cgi-bin/wms/nexrad/n0q-t.cgi?REQUEST=GetMap&TIME=bad&BBOX=1,2,3,4"))
        assertNull(matcher.match("https://mesonet.agron.iastate.edu/cgi-bin/wms/nexrad/n0q-t.cgi?REQUEST=GetMap&TIME=2026-12-05T17:55:00Z"))

        // 2. OGC/XYZ with datetime= / TIME= query param (including OffsetDateTime)
        val queryMatch = matcher.match("https://ogc.test/tiles/5/10/12.png?DATETIME=2026-12-05T19:00:00%2B02:00")!!
        assertEquals(Instant.parse("2026-12-05T17:00:00Z").toEpochMilli(), queryMatch.epochMillis)
        assertEquals("5/10/12", queryMatch.tileKey)

        // 3. Raw ISO timestamp in path
        val isoPath = matcher.match("https://ogc.test/2026-12-05T17:45:00Z/6/20/30.png")!!
        assertEquals(Instant.parse("2026-12-05T17:45:00Z").toEpochMilli(), isoPath.epochMillis)
        assertEquals("6/20/30", isoPath.tileKey)

        // 4. Compact 12-digit UTC timestamp
        val compact = matcher.match("https://ogc.test/scan_202612051740/4/1/2.png")!!
        assertEquals(Instant.parse("2026-12-05T17:40:00Z").toEpochMilli(), compact.epochMillis)

        // 5. IEM relative offset (-m15m) & live latest
        val offsetMatch = matcher.match("https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913-m15m/5/8/9.png")!!
        assertEquals(latestEpoch - 15 * 60_000L, offsetMatch.epochMillis)

        val liveMatch = matcher.match("https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913/5/8/9.png")!!
        assertEquals(latestEpoch, liveMatch.epochMillis)

        // Null provider epoch returns null for relative/live IEM URLs
        providerEpoch = null
        assertNull(matcher.match("https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913-m15m/5/8/9.png"))
        assertNull(matcher.match("https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913/5/8/9.png"))
        assertNull(matcher.match("https://ogc.test/no-tile-coords"))
    }

    @Test
    fun timeSliceTelemetryInterceptorRecordsStatusesExceptionsCancellationAndCacheHits() {
        val epoch = Instant.parse("2026-12-05T18:00:00Z").toEpochMilli()
        val tracker = TimeSliceHealthTracker()
        tracker.configureTimeline("NEXRAD", 5, listOf(epoch), listOf(epoch), epoch)
        val matcher = TimeSliceTileUrlMatcher { epoch }
        val interceptor = TimeSliceTelemetryInterceptor(tracker, matcher)

        assertEquals(SliceErrorCategory.RATE_LIMITED_429, TimeSliceTelemetryInterceptor.mapHttpStatusToCategory(429))
        assertEquals(SliceErrorCategory.MISSING_SCAN, TimeSliceTelemetryInterceptor.mapHttpStatusToCategory(204))
        assertEquals(SliceErrorCategory.NOT_FOUND_404, TimeSliceTelemetryInterceptor.mapHttpStatusToCategory(404))
        assertEquals(SliceErrorCategory.UPSTREAM_5XX, TimeSliceTelemetryInterceptor.mapHttpStatusToCategory(503))
        assertEquals(SliceErrorCategory.NETWORK_ERROR, TimeSliceTelemetryInterceptor.mapHttpStatusToCategory(403))

        var action: (okhttp3.Interceptor.Chain) -> Response = { error("unset") }
        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor { chain -> action(chain) }
            .build()

        fun okResp(req: Request, code: Int) = Response.Builder()
            .request(req).protocol(Protocol.HTTP_1_1).code(code).message("m")
            .body("x".toResponseBody("image/png".toMediaType())).build()

        // Widget overlay & only-if-cached & unmatched URLs are ignored by tracker
        action = { okResp(it.request(), 500) }
        client.newCall(
            Request.Builder()
                .url("https://ogc.test/tiles/5/1/1.png?datetime=2026-12-05T18:00:00Z")
                .header("X-GeoAuto-Layer-Id", "widget-ogc-overlay")
                .build()
        ).execute().close()
        client.newCall(
            Request.Builder()
                .url("https://ogc.test/tiles/5/1/1.png?datetime=2026-12-05T18:00:00Z")
                .cacheControl(CacheControl.FORCE_CACHE)
                .build()
        ).execute().close()
        client.newCall(Request.Builder().url("https://ogc.test/unmatched").build()).execute().close()
        assertEquals(TimeSliceStatus.QUEUED, tracker.state.value.allSlices.single().status)

        // 204 failure -> MISSING_SCAN
        action = { okResp(it.request(), 204) }
        client.newCall(Request.Builder().url("https://ogc.test/tiles/5/1/1.png?datetime=2026-12-05T18:00:00Z").build()).execute().close()
        assertEquals(SliceErrorCategory.MISSING_SCAN, tracker.state.value.allSlices.single().errorCategory)

        // SocketTimeoutException uncanceled -> TIMEOUT; canceled -> canceled
        action = { throw SocketTimeoutException("slow") }
        assertThrows(SocketTimeoutException::class.java) {
            client.newCall(Request.Builder().url("https://ogc.test/tiles/5/1/2.png?datetime=2026-12-05T18:00:00Z").build()).execute().close()
        }
        assertEquals(2, tracker.state.value.allSlices.single().failedTiles)

        action = { chain ->
            chain.call().cancel()
            throw SocketTimeoutException("canceled-timeout")
        }
        assertThrows(SocketTimeoutException::class.java) {
            client.newCall(Request.Builder().url("https://ogc.test/tiles/5/1/3.png?datetime=2026-12-05T18:00:00Z").build()).execute().close()
        }
        assertEquals(2, tracker.state.value.allSlices.single().failedTiles)

        // IOException uncanceled -> IO_EXCEPTION; canceled -> canceled
        action = { throw IOException("reset") }
        assertThrows(IOException::class.java) {
            client.newCall(Request.Builder().url("https://ogc.test/tiles/5/1/4.png?datetime=2026-12-05T18:00:00Z").build()).execute().close()
        }
        assertEquals(3, tracker.state.value.allSlices.single().failedTiles)

        action = { chain ->
            chain.call().cancel()
            throw IOException("canceled-io")
        }
        assertThrows(IOException::class.java) {
            client.newCall(Request.Builder().url("https://ogc.test/tiles/5/1/5.png?datetime=2026-12-05T18:00:00Z").build()).execute().close()
        }
        assertEquals(3, tracker.state.value.allSlices.single().failedTiles)

        // Real cache hit with loopback ServerSocket
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).apply { soTimeout = 5000 }
        val port = server.localPort
        val t = Thread {
            try {
                server.accept().use { sock ->
                    val reader = sock.getInputStream().bufferedReader()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    val body = "png".toByteArray()
                    sock.getOutputStream().write(
                        "HTTP/1.1 200 OK\r\nCache-Control: max-age=600\r\nContent-Type: image/png\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray()
                    )
                    sock.getOutputStream().write(body)
                    sock.getOutputStream().flush()
                }
            } catch (_: Exception) {
            }
        }.apply { isDaemon = true; start() }

        val cacheTracker = TimeSliceHealthTracker()
        cacheTracker.configureTimeline("NEXRAD", 5, listOf(epoch), listOf(epoch), epoch)
        val cache = Cache(tempFolder.newFolder("ts_cache"), 512 * 1024L)
        val cachedClient = OkHttpClient.Builder()
            .cache(cache)
            .addInterceptor(TimeSliceTelemetryInterceptor(cacheTracker, matcher))
            .build()
        try {
            val url = "http://127.0.0.1:$port/tiles/5/2/3.png?datetime=2026-12-05T18:00:00Z"
            cachedClient.newCall(Request.Builder().url(url).build()).execute().use { it.body.bytes() }
            assertEquals(0, cacheTracker.state.value.allSlices.single().cachedTiles)
            cachedClient.newCall(Request.Builder().url(url).build()).execute().use { it.body.bytes() }
            assertEquals(1, cacheTracker.state.value.allSlices.single().cachedTiles)
        } finally {
            cache.close()
            cachedClient.connectionPool.evictAll()
            server.close()
            t.join(1000)
        }
    }

    // endregion

    // region TemporalCachePruneWorker

    @Test
    fun temporalCachePruneWorkerConstraintsRequestPowerSaveAndEnqueue() {
        val constraints = TemporalCachePruneWorker.pruneConstraints()
        assertTrue(constraints.requiresBatteryNotLow())

        val req = TemporalCachePruneWorker.buildWorkRequest()
        assertEquals(BackoffPolicy.EXPONENTIAL, req.workSpec.backoffPolicy)
        assertTrue(req.workSpec.constraints.requiresBatteryNotLow())

        val app = RuntimeEnvironment.getApplication()
        val pm = app.getSystemService(PowerManager::class.java)!!
        Shadows.shadowOf(pm).setIsPowerSaveMode(false)
        assertFalse(TemporalCachePruneWorker.isPowerSaveMode(app))
        Shadows.shadowOf(pm).setIsPowerSaveMode(true)
        assertTrue(TemporalCachePruneWorker.isPowerSaveMode(app))
        Shadows.shadowOf(pm).setIsPowerSaveMode(false)

        // enqueue handles uninitialized WorkManager cleanly via runCatching
        TemporalCachePruneWorker.enqueue(app)
    }

    // endregion

    // region IemRadarTimeline, IemRadarScanClient & TemporalModels

    @Test
    fun iemRadarTimelineScanClientAndTemporalModelsEdgeCases() = runBlocking {
        val now = Instant.parse("2026-12-05T12:34:00Z")
        assertEquals(Instant.parse("2026-12-05T12:30:00Z"), IemRadarTimeline.liveEnd(now))
        assertEquals(
            Instant.parse("2026-12-05T12:35:00Z"),
            IemRadarTimeline.liveEndFromDeviceClock(now, serverClockOffsetMs = 5 * 60_000L)
        )
        assertEquals("2026-12-05T12:30:00Z", IemRadarTimeline.formatUtc(now))
        assertThrows(IllegalArgumentException::class.java) { IemRadarTimeline.range(now, Duration.ZERO) }
        assertThrows(IllegalArgumentException::class.java) { IemRadarTimeline.range(now, Duration.ofMinutes(-5)) }
        assertThrows(IllegalArgumentException::class.java) { IemRadarTimeline.range(now, Duration.ofHours(7)) }
        // Near ARCHIVE_START clamps lower bound
        val nearStart = IemRadarTimeline.range(IemRadarTimeline.ARCHIVE_START.plus(Duration.ofMinutes(10)), Duration.ofHours(1))
        assertEquals(2, nearStart.size)

        // IemRadarLayerConfig.refreshOnce skips when opacity == 0f
        val port = object : MapLibreTemporalLayerPort {
            override fun addRasterFrame(spec: TemporalRasterFrameSpec) = Unit
            override fun setRasterOpacity(rasterLayerId: String, opacity: Float) = Unit
            override fun removeRasterFrame(sourceId: String, rasterLayerId: String) = Unit
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val ctrl = TemporalPlaybackController(scope, port, preloader = null, mapDispatcher = Dispatchers.Unconfined)
        try {
            var latestCalls = 0
            IemRadarLayerConfig.refreshOnce(ctrl, IemRadarLayerConfig.create(0f), Duration.ofMinutes(30)) {
                latestCalls++
                now
            }
            assertEquals(0, latestCalls)
            IemRadarLayerConfig.refreshOnce(ctrl, IemRadarLayerConfig.create(0.7f), Duration.ofMinutes(30)) {
                latestCalls++
                now
            }
            assertEquals(1, latestCalls)
            assertEquals(6, ctrl.state.value.totalFrames)
        } finally {
            ctrl.close()
            scope.cancel()
        }

        // IemRadarScanClient edge cases: redirect URL mismatch, oversized, missing meta, wrong site/product, pre-archive, JSON/IO errors
        val scenarios = listOf<(Request) -> Response>(
            // Redirected to different URL
            { req ->
                val otherReq = req.newBuilder().url("https://other.example.test/n0q_0.json").build()
                Response.Builder().request(otherReq).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body("""{"meta":{"site":"USCOMP","product":"N0Q","valid":"2026-12-05T12:30:00Z"}}""".toResponseBody()).build()
            },
            // Oversized > 4096
            { req ->
                Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(" ".repeat(5000).toResponseBody()).build()
            },
            // Missing meta
            { req ->
                Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body("{}".toResponseBody()).build()
            },
            // Wrong site / product
            { req ->
                Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body("""{"meta":{"site":"OTHER","product":"N0Q","valid":"2026-12-05T12:30:00Z"}}""".toResponseBody()).build()
            },
            { req ->
                Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body("""{"meta":{"site":"USCOMP","product":"WRONG","valid":"2026-12-05T12:30:00Z"}}""".toResponseBody()).build()
            },
            // Pre-ARCHIVE_START
            { req ->
                Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body("""{"meta":{"site":"USCOMP","product":"N0Q","valid":"2011-01-01T00:00:00Z"}}""".toResponseBody()).build()
            },
            // Malformed JSON
            { req ->
                Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body("{bad".toResponseBody()).build()
            },
            // IOException
            { _ -> throw IOException("network error") }
        )
        for (scenario in scenarios) {
            val http = OkHttpClient.Builder().addInterceptor { scenario(it.request()) }.build()
            val scanClient = IemRadarScanClient(http, { now })
            assertEquals(IemRadarTimeline.liveEnd(now), scanClient.latest())
        }

        // TemporalModels validation & computed properties
        assertThrows(IllegalArgumentException::class.java) {
            TemporalLayerConfig("  ", "n", "https://t/{z}/{y}/{x}.png")
        }
        assertThrows(IllegalArgumentException::class.java) {
            TemporalLayerConfig("id", "n", "https://t/missing-tokens.png")
        }
        assertThrows(IllegalArgumentException::class.java) {
            TemporalLayerConfig("id", "n", "https://t/{z}/{y}/{x}.png", cadence = Duration.ZERO)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TemporalLayerConfig("id", "n", "https://t/{z}/{y}/{x}.png", tileSize = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TemporalLayerConfig("id", "n", "https://t/{z}/{y}/{x}.png", opacity = 1.5f)
        }
        assertThrows(IllegalArgumentException::class.java) { TemporalTileCoordinate(-1, 0, 0) }
        assertThrows(IllegalArgumentException::class.java) { TemporalTileCoordinate(0, -1, 0) }
        assertThrows(IllegalArgumentException::class.java) { TemporalTileCoordinate(0, 0, -1) }

        val emptyState = PlaybackState()
        assertEquals(0f, emptyState.loadProgress, 0f)
        assertNull(emptyState.currentTimestamp)
        assertNull(emptyState.latestAvailableTimestamp)
        assertFalse(emptyState.isPlaying)
        assertFalse(emptyState.isBuffering)

        val bufferingState = PlaybackState(
            phase = PlaybackPhase.Buffering,
            currentFrameIndex = 0,
            timestamps = listOf(now),
            framesLoaded = 1,
            totalFrames = 2,
            latestPlayableFrameIndex = 0
        )
        assertTrue(bufferingState.isPlaying)
        assertTrue(bufferingState.isBuffering)
        assertEquals(0.5f, bufferingState.loadProgress, 1e-6f)
        assertEquals(now, bufferingState.latestAvailableTimestamp)
    }

    // endregion
}
