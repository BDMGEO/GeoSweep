package com.geoauto.app.temporal

import com.geoauto.app.config.NexradHistoryWindow
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

class IemRadarTimelineTest {
    @Test
    fun timestampsFloorToFiveMinuteUtcBoundaries() {
        assertEquals(
            Instant.parse("2026-12-05T12:30:00Z"),
            IemRadarTimeline.floorToFiveMinutes(Instant.parse("2026-12-05T12:34:59.999Z"))
        )
        assertEquals(
            Instant.parse("2026-12-05T12:35:00Z"),
            IemRadarTimeline.floorToFiveMinutes(Instant.parse("2026-12-05T12:35:00Z"))
        )
    }

    @Test
    fun liveEndAppliesSafetyOffsetBeforeFlooring() {
        assertEquals(
            Instant.parse("2026-12-05T12:30:00Z"),
            IemRadarTimeline.liveEnd(Instant.parse("2026-12-05T12:34:59Z"))
        )
    }

    @Test
    fun liveEndUsesTrustedServerClockOffsetBeforeApplyingSafetyOffset() {
        val deviceNow = Instant.parse("2026-12-05T12:37:59Z")
        assertEquals(
            Instant.parse("2026-12-05T12:35:00Z"),
            IemRadarTimeline.liveEndFromDeviceClock(deviceNow, 60_000L),
        )
        assertEquals(
            Instant.parse("2026-12-05T12:30:00Z"),
            IemRadarTimeline.liveEndFromDeviceClock(deviceNow, 0L),
        )
        assertEquals(
            Instant.parse("2026-12-05T12:30:00Z"),
            IemRadarTimeline.liveEndFromDeviceClock(deviceNow, -60_000L),
        )
    }

    @Test
    fun selectableWindowProducesExpectedFiveMinuteFrameCounts() {
        val end = Instant.parse("2026-12-05T18:00:00Z")

        assertEquals(24, IemRadarTimeline.range(end, Duration.ofHours(2)).size)
        val sixHours = IemRadarTimeline.range(end, Duration.ofHours(6))
        assertEquals(72, sixHours.size)
        assertEquals(end, sixHours.last())
        assertEquals(end.minus(Duration.ofHours(6)).plus(Duration.ofMinutes(5)), sixHours.first())
        assertTrue(sixHours.all { it.epochSecond % Duration.ofMinutes(5).seconds == 0L })
    }

    @Test
    fun archiveWindowDoesNotGenerateFramesBeforeJanuary2012() {
        val frames = IemRadarTimeline.range(
            Instant.parse("2012-01-01T00:10:00Z"),
            Duration.ofHours(1)
        )

        assertEquals(listOf(
            Instant.parse("2012-01-01T00:05:00Z"),
            Instant.parse("2012-01-01T00:10:00Z")
        ), frames)
    }

    @Test
    fun wmsUrlIncludesRequiredParametersAndPreservesMapLibreBboxToken() {
        val timestamp = Instant.parse("2026-12-05T12:34:59Z")
        val url = IemRadarWmsUrlBuilder.build(timestamp = timestamp)
        val parsed = url.replace("{bbox-epsg-3857}", "0,0,1,1").toHttpUrl()

        assertTrue(url.contains("BBOX={bbox-epsg-3857}"))
        assertEquals("WMS", parsed.queryParameter("SERVICE"))
        assertEquals("1.1.1", parsed.queryParameter("VERSION"))
        assertEquals("GetMap", parsed.queryParameter("REQUEST"))
        assertEquals("image/png", parsed.queryParameter("FORMAT"))
        assertEquals("true", parsed.queryParameter("TRANSPARENT"))
        assertEquals("nexrad-n0q-wmst", parsed.queryParameter("LAYERS"))
        assertEquals("EPSG:3857", parsed.queryParameter("SRS"))
        assertEquals("256", parsed.queryParameter("WIDTH"))
        assertEquals("256", parsed.queryParameter("HEIGHT"))
        assertEquals("2026-12-05T12:30:00Z", parsed.queryParameter("TIME"))
    }

    @Test
    fun viewportProbeHelpersComputeValidMercatorBboxAndTile() {
        val bbox = OkHttpTemporalFramePreloader.bboxForLatLon(latitude = 39.7392, longitude = -104.9903)
        val parts = bbox.split(",").map { it.toLong() }
        assertEquals(4, parts.size)
        assertTrue(parts[0] < parts[2])
        assertTrue(parts[1] < parts[3])
        // Denver should be around x ~ -11.68M, y ~ 4.83M (not Lake Michigan -9.8M).
        assertTrue(parts[0] in -12_000_000L..-11_400_000L)
        assertTrue(parts[1] in 4_600_000L..5_000_000L)

        assertEquals(
            OkHttpTemporalFramePreloader.DEFAULT_PROBE_BBOX_EPSG3857,
            OkHttpTemporalFramePreloader.bboxForLatLon(Double.NaN, -104.0)
        )

        val tile = OkHttpTemporalFramePreloader.tileForLatLon(latitude = 39.7392, longitude = -104.9903, zoom = 6)
        assertEquals(6, tile.z)
        assertEquals(13, tile.x)
        assertEquals(24, tile.y)
    }

    @Test
    fun liveRefreshAddsAndRemovesOnlyFramesOutsideTheWindow() = runBlocking {
        val firstWindow = (0L..2L).map { Instant.parse("2026-12-05T12:00:00Z").plusSeconds(it * 300) }
        val nextWindow = firstWindow.drop(1) + firstWindow.last().plusSeconds(300)
        val port = RecordingRadarPort()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, _ -> FrameAvailability.AVAILABLE },
            mapDispatcher = Dispatchers.Unconfined
        )
        val config = TemporalLayerConfig(
            layerId = "iem-n0q",
            layerName = "IEM N0Q",
            tileUrlTemplate = IemRadarWmsUrlBuilder.ENDPOINT,
            cadence = IemRadarTimeline.CADENCE,
            maxFrames = 73,
            opacity = 0.75f,
            wmsTimeParameter = true
        )

        try {
            controller.loadTimeline(config, observedTimestamps = firstWindow)
            awaitCondition { controller.state.value.framesLoaded == 3 }
            controller.seekTo(2)
            val retainedLayer = radarLayerId(firstWindow.last())
            awaitCondition { port.opacities[retainedLayer] == 0.75f }
            val addedBeforeRefresh = port.added.size

            controller.refreshTimeline(config, nextWindow)

            awaitCondition {
                controller.state.value.timestamps == nextWindow &&
                    controller.state.value.framesLoaded == 3
            }
            assertEquals(addedBeforeRefresh + 1, port.added.size)
            assertEquals(1, port.removed.size)
            assertEquals(radarLayerId(firstWindow.first()), port.removed.single().second)
            assertEquals(0.75f, port.opacities[retainedLayer] ?: 0f, 0f)
            assertFalse(port.added.drop(addedBeforeRefresh).any { it.rasterLayerId == retainedLayer })
            assertEquals(firstWindow.last(), controller.state.value.currentTimestamp)
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun liveWindowIsThirtyMinutesAndLoadsSixFrames() = runBlocking {
        assertEquals(Duration.ofMinutes(30), IemRadarTimeline.LIVE_WINDOW)
        val end = Instant.parse("2026-12-05T12:30:00Z")
        val frames = IemRadarTimeline.range(end, IemRadarTimeline.LIVE_WINDOW)
        assertEquals(
            listOf(
                Instant.parse("2026-12-05T12:05:00Z"),
                Instant.parse("2026-12-05T12:10:00Z"),
                Instant.parse("2026-12-05T12:15:00Z"),
                Instant.parse("2026-12-05T12:20:00Z"),
                Instant.parse("2026-12-05T12:25:00Z"),
                Instant.parse("2026-12-05T12:30:00Z")
            ),
            frames
        )

        val port = RecordingRadarPort()
        val preloaded = CopyOnWriteArrayList<Instant>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, frame ->
                preloaded += frame.timestamp
                FrameAvailability.AVAILABLE
            },
            mapDispatcher = Dispatchers.Unconfined
        )
        val config = TemporalLayerConfig(
            layerId = "iem-nexrad-n0q",
            layerName = "IEM NEXRAD N0Q",
            tileUrlTemplate = IemRadarWmsUrlBuilder.ENDPOINT,
            cadence = IemRadarTimeline.CADENCE,
            maxFrames = frames.size,
            opacity = 0.75f,
            wmsTimeParameter = true
        )

        try {
            controller.loadTimeline(config, now = end, observedTimestamps = frames)
            awaitCondition { controller.state.value.framesLoaded == 6 && preloaded.size == 6 }
            assertEquals(6, controller.state.value.totalFrames)
            assertEquals(frames.toSet(), preloaded.toSet())
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun freezesOnLastAvailableFrameWhenLatestMissingAndResumesWhenAvailable() = runBlocking {
        val t0 = Instant.parse("2026-12-05T12:20:00Z")
        val t1 = Instant.parse("2026-12-05T12:25:00Z")
        val t2 = Instant.parse("2026-12-05T12:30:00Z")
        val frames = listOf(t0, t1, t2)
        val latestAvailable = AtomicBoolean(false)
        val port = RecordingRadarPort()
        // Unconfined executes this in-memory preloader inline, avoiding wall-clock polling
        // and making the missing -> available transition deterministic under release load.
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, frame ->
                if (frame.timestamp == t2 && !latestAvailable.get()) {
                    FrameAvailability.MISSING
                } else {
                    FrameAvailability.AVAILABLE
                }
            },
            mapDispatcher = Dispatchers.Unconfined
        )
        val config = TemporalLayerConfig(
            layerId = "iem-n0q",
            layerName = "IEM N0Q",
            tileUrlTemplate = IemRadarWmsUrlBuilder.ENDPOINT,
            cadence = IemRadarTimeline.CADENCE,
            maxFrames = 3,
            opacity = 0.75f,
            wmsTimeParameter = true
        )

        try {
            controller.loadTimeline(config, now = t2, observedTimestamps = frames)
            assertTrue(controller.state.value.hasMissingLatestData)
            assertEquals(1, controller.state.value.latestPlayableFrameIndex)
            assertEquals(1, controller.state.value.currentFrameIndex)
            assertEquals(t1, controller.state.value.latestAvailableTimestamp)
            assertEquals(0.75f, port.opacities[radarLayerId(t1)])

            latestAvailable.set(true)
            controller.refreshTimeline(config, frames)
            assertFalse(controller.state.value.hasMissingLatestData)
            assertEquals(2, controller.state.value.latestPlayableFrameIndex)
            assertEquals(2, controller.state.value.currentFrameIndex)
            assertEquals(t2, controller.state.value.latestAvailableTimestamp)
            assertEquals(0.75f, port.opacities[radarLayerId(t2)])
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun lazyRetryRecoversFailedFramesWithinWindow() = runBlocking {
        val t0 = Instant.parse("2026-12-05T12:20:00Z")
        val t1 = Instant.parse("2026-12-05T12:25:00Z")
        val t2 = Instant.parse("2026-12-05T12:30:00Z")
        val frames = listOf(t0, t1, t2)
        var t1Attempts = 0
        val port = RecordingRadarPort()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, frame ->
                if (frame.timestamp == t1 && t1Attempts++ == 0) {
                    FrameAvailability.FAILED
                } else {
                    FrameAvailability.AVAILABLE
                }
            },
            mapDispatcher = Dispatchers.Unconfined,
            lazyRetryInitialDelayMs = 20L
        )
        val config = TemporalLayerConfig(
            layerId = "iem-n0q",
            layerName = "IEM N0Q",
            tileUrlTemplate = IemRadarWmsUrlBuilder.ENDPOINT,
            cadence = IemRadarTimeline.CADENCE,
            maxFrames = 3,
            opacity = 0.75f,
            wmsTimeParameter = true
        )

        try {
            controller.loadTimeline(config, now = t2, observedTimestamps = frames)
            awaitCondition { controller.state.value.framesLoaded == 3 }
            assertEquals(3, controller.state.value.totalFrames)
            assertTrue(t1Attempts >= 2)
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun refreshTimelineExpandsAndContractsLiveRadarWindowWithoutRePreloadingLoadedFrames() = runBlocking {
        val end = Instant.parse("2026-12-05T18:00:00Z")
        val frames30m = IemRadarTimeline.range(end, NexradHistoryWindow.THIRTY_MINUTES.duration)
        val frames6h = IemRadarTimeline.range(end, NexradHistoryWindow.SIX_HOURS.duration)
        assertEquals(6, frames30m.size)
        assertEquals(72, frames6h.size)

        val inFlightTimestamp = frames30m.first()
        val alreadyLoaded30m = frames30m.drop(1).toSet()
        val older6hOnly = (frames6h - frames30m.toSet()).toSet()
        val inFlightStarted = CompletableDeferred<Unit>()
        val suspendInFlight = AtomicBoolean(true)
        val preloaded = CopyOnWriteArrayList<Instant>()
        val port = RecordingRadarPort()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, frame ->
                preloaded += frame.timestamp
                if (frame.timestamp == inFlightTimestamp && suspendInFlight.get()) {
                    inFlightStarted.complete(Unit)
                    CompletableDeferred<Unit>().await()
                }
                FrameAvailability.AVAILABLE
            },
            mapDispatcher = Dispatchers.Unconfined
        )
        val config = TemporalLayerConfig(
            layerId = "iem-n0q",
            layerName = "IEM N0Q",
            tileUrlTemplate = IemRadarWmsUrlBuilder.ENDPOINT,
            cadence = IemRadarTimeline.CADENCE,
            maxFrames = frames6h.size,
            opacity = 0.75f,
            wmsTimeParameter = true
        )

        try {
            controller.loadTimeline(config, now = end, observedTimestamps = frames30m)
            awaitCondition { controller.state.value.framesLoaded == 5 && inFlightStarted.isCompleted }
            assertEquals(6, controller.state.value.totalFrames)
            assertEquals(frames30m, controller.state.value.timestamps)

            suspendInFlight.set(false)
            preloaded.clear()
            controller.refreshTimeline(config, frames6h)

            awaitCondition {
                controller.state.value.totalFrames == 72 &&
                    controller.state.value.framesLoaded == 72
            }
            assertEquals(frames6h, controller.state.value.timestamps)
            assertEquals(67, preloaded.size)
            assertEquals(older6hOnly + inFlightTimestamp, preloaded.toSet())
            assertTrue(alreadyLoaded30m.none { it in preloaded })

            preloaded.clear()
            controller.refreshTimeline(config, frames30m)

            assertEquals(6, controller.state.value.totalFrames)
            assertEquals(6, controller.state.value.framesLoaded)
            assertEquals(frames30m, controller.state.value.timestamps)
            assertTrue(preloaded.isEmpty())
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    private suspend fun awaitCondition(condition: () -> Boolean) {
        withTimeout(3_000L) {
            while (!condition()) delay(5L)
        }
    }

    private fun radarLayerId(timestamp: Instant) =
        "iem-n0q-${timestamp.epochSecond}-${timestamp.nano}-layer"

    private class RecordingRadarPort : MapLibreTemporalLayerPort {
        val added = CopyOnWriteArrayList<TemporalRasterFrameSpec>()
        val removed = CopyOnWriteArrayList<Pair<String, String>>()
        val opacities = ConcurrentHashMap<String, Float>()

        override fun addRasterFrame(spec: TemporalRasterFrameSpec) {
            added += spec
            opacities[spec.rasterLayerId] = 0f
        }

        override fun setRasterOpacity(rasterLayerId: String, opacity: Float) {
            opacities[rasterLayerId] = opacity
        }

        override fun removeRasterFrame(sourceId: String, rasterLayerId: String) {
            removed += sourceId to rasterLayerId
            opacities.remove(rasterLayerId)
        }
    }
}
