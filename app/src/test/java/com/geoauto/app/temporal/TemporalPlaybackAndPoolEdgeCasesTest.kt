package com.geoauto.app.temporal

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class TemporalPlaybackAndPoolEdgeCasesTest {

    private class FakeLayerPort : MapLibreTemporalLayerPort {
        val mounted = LinkedHashMap<String, TemporalRasterFrameSpec>()
        val opacities = LinkedHashMap<String, Float>()
        val removed = CopyOnWriteArrayList<Pair<String, String>>()
        val addCalls = AtomicInteger(0)
        var readyPredicate: (String) -> Boolean = { true }
        var throwOnAdd: Boolean = false
        var throwOnOpacity: Boolean = false

        override fun addRasterFrame(spec: TemporalRasterFrameSpec) {
            if (throwOnAdd) throw RuntimeException("maplibre mount failed")
            addCalls.incrementAndGet()
            mounted[spec.rasterLayerId] = spec
        }

        override fun isRasterFrameReady(sourceId: String): Boolean = readyPredicate(sourceId)

        override fun setRasterOpacity(rasterLayerId: String, opacity: Float) {
            if (throwOnOpacity) throw RuntimeException("maplibre opacity failed")
            opacities[rasterLayerId] = opacity
        }

        override fun removeRasterFrame(sourceId: String, rasterLayerId: String) {
            mounted.remove(rasterLayerId)
            opacities.remove(rasterLayerId)
            removed += sourceId to rasterLayerId
        }
    }

    private fun testConfig(
        layerId: String = "radar",
        opacity: Float = 0.8f,
        collectionId: String? = null,
        wms: Boolean = false
    ) = TemporalLayerConfig(
        layerId = layerId,
        layerName = "Radar",
        tileUrlTemplate = if (wms) IemRadarWmsUrlBuilder.ENDPOINT else "https://ogc.example.test/tiles/{z}/{y}/{x}.png",
        collectionId = collectionId,
        cadence = Duration.ofMinutes(5),
        maxFrames = 36,
        opacity = opacity,
        wmsTimeParameter = wms
    )

    // region TemporalPlaybackController Edge Cases

    @Test
    fun loadEmptyTimelineAndNoOpControlsOnEmptyController() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val port = FakeLayerPort()
        val controller = TemporalPlaybackController(scope, port, preloader = null, mapDispatcher = dispatcher)
        try {
            // Controls on empty controller are safe no-ops
            controller.play()
            controller.seekTo(0)
            controller.pause()
            assertEquals(PlaybackPhase.Empty, controller.state.value.phase)
            assertEquals(0, controller.mountedFrameCount)

            // Future-only observed timestamps produce empty timeline
            val now = Instant.parse("2026-12-05T12:00:00Z")
            controller.loadTimeline(testConfig(), now = now, observedTimestamps = listOf(now.plusSeconds(600)))
            runCurrent()
            assertEquals(0, controller.state.value.totalFrames)
            assertEquals(PlaybackPhase.Empty, controller.state.value.phase)
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun retryMountedFramesOpacityToggleAndMountFailuresInOnDemandMode() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val port = FakeLayerPort()
        val controller = TemporalPlaybackController(scope, port, preloader = null, mapDispatcher = dispatcher)
        val t0 = Instant.parse("2026-12-05T12:00:00Z")
        val t1 = t0.plusSeconds(300)
        val t2 = t0.plusSeconds(600)
        try {
            // Mount failure sets tileErrorMessage
            port.throwOnAdd = true
            controller.loadTimeline(testConfig(), now = t2, observedTimestamps = listOf(t0, t1, t2))
            runCurrent()
            assertNotNull(controller.tileErrorMessage.value)

            // Recover and load cleanly
            port.throwOnAdd = false
            controller.loadTimeline(testConfig(opacity = 0.7f), now = t2, observedTimestamps = listOf(t0, t1, t2))
            runCurrent()
            assertNull(controller.tileErrorMessage.value)
            assertEquals(1, controller.mountedFrameCount)

            // retryMountedFrames with unmatched epoch is no-op; with active mounted epoch removes & re-mounts
            val addsBefore = port.addCalls.get()
            controller.retryMountedFrames(listOf(t0.toEpochMilli()))
            assertEquals(addsBefore, port.addCalls.get())

            controller.retryMountedFrames(listOf(t2.toEpochMilli()))
            assertTrue(port.addCalls.get() > addsBefore)

            // On-demand setOpacity(0f) hides and unmounts; setOpacity(0.5f) re-mounts and activates
            controller.setOpacity(0f)
            runCurrent()
            assertEquals(0, controller.mountedFrameCount)

            controller.setOpacity(0.5f)
            runCurrent()
            assertEquals(1, controller.mountedFrameCount)
            assertTrue(port.opacities.values.any { it == 0.5f })

            // Opacity exception surfaces error message
            port.throwOnOpacity = true
            controller.setOpacity(0.9f)
            runCurrent()
            assertEquals("maplibre opacity failed", controller.tileErrorMessage.value)
            port.throwOnOpacity = false

            // Playing in on-demand mode mounts lookahead, pause trims back to 1
            controller.setLoopPause(0L)
            controller.play()
            runCurrent()
            assertTrue(controller.mountedFrameCount <= 2)
            controller.pause()
            runCurrent()
            assertEquals(1, controller.mountedFrameCount)
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun onDemandAwaitViewportBuffersThenAdvancesAndTimesOutWhenStuck() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val port = FakeLayerPort()
        val ready = AtomicBoolean(false)
        port.readyPredicate = { ready.get() }
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = null,
            mapDispatcher = dispatcher,
            frameDurationMs = 100L
        )
        val t0 = Instant.parse("2026-12-05T12:00:00Z")
        val t1 = t0.plusSeconds(300)
        try {
            controller.loadTimeline(testConfig(), now = t1, observedTimestamps = listOf(t0, t1))
            controller.setLoopPause(0L)
            runCurrent()

            // Start playback while tiles are not ready -> enters Buffering
            controller.play()
            advanceTimeBy(100L)
            runCurrent()
            assertEquals(PlaybackPhase.Buffering, controller.state.value.phase)

            // Become ready -> advances to Playing
            ready.set(true)
            advanceTimeBy(60L)
            runCurrent()
            assertEquals(PlaybackPhase.Playing, controller.state.value.phase)

            // Become unready again for > 30s -> times out and pauses with error message
            ready.set(false)
            advanceTimeBy(31_000L)
            runCurrent()
            assertEquals(PlaybackPhase.Paused, controller.state.value.phase)
            assertEquals("Timed out waiting for map tiles", controller.tileErrorMessage.value)
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun lazyRetryLoopRecoversFailedLatestSliceAndAdvancesCursor() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val port = FakeLayerPort()
        val newestAttempts = AtomicInteger(0)
        val t0 = Instant.parse("2026-12-05T12:00:00Z")
        val t1 = t0.plusSeconds(300)
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, frame ->
                if (frame.timestamp == t1) {
                    when (newestAttempts.incrementAndGet()) {
                        1 -> throw RuntimeException("transient failure")
                        2 -> throw RuntimeException("retry failure")
                        else -> FrameAvailability.AVAILABLE
                    }
                } else {
                    FrameAvailability.AVAILABLE
                }
            },
            mapDispatcher = dispatcher,
            lazyRetryInitialDelayMs = 100L
        )
        try {
            controller.loadTimeline(testConfig(), now = t1, observedTimestamps = listOf(t0, t1))
            runCurrent()
            // Newest failed, so paused cursor freezes on t0 (index 0) and hasMissingLatestData == true
            assertEquals(0, controller.state.value.currentFrameIndex)
            assertTrue(controller.state.value.hasMissingLatestData)
            assertNotNull(controller.tileErrorMessage.value)

            // Advance through retry backoff 1 (100ms -> throws) and backoff 2 (200ms -> succeeds)
            advanceTimeBy(500L)
            runCurrent()
            assertEquals(1, controller.state.value.currentFrameIndex)
            assertFalse(controller.state.value.hasMissingLatestData)
            assertNull(controller.tileErrorMessage.value)
            assertEquals(2, controller.state.value.framesLoaded)
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun refreshTimelineCoversEmptyInitialLoadSameTimelineRetryAndDropActiveFrame() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val port = FakeLayerPort()
        val failSecond = AtomicBoolean(true)
        val t0 = Instant.parse("2026-12-05T12:00:00Z")
        val t1 = t0.plusSeconds(300)
        val t2 = t0.plusSeconds(600)
        val t3 = t0.plusSeconds(900)
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, frame ->
                if (frame.timestamp == t1 && failSecond.get()) FrameAvailability.FAILED
                else FrameAvailability.AVAILABLE
            },
            mapDispatcher = dispatcher,
            lazyRetryInitialDelayMs = 0L
        )
        val cfg = testConfig(wms = true)
        try {
            // Empty refresh is ignored
            controller.refreshTimeline(cfg, emptyList())
            assertEquals(0, controller.state.value.totalFrames)

            // Refresh on empty controller performs InitialLoad
            controller.refreshTimeline(cfg, listOf(t0, t1))
            runCurrent()
            assertEquals(2, controller.state.value.totalFrames)
            assertEquals(1, controller.state.value.framesLoaded)

            // Same timeline retries previously failed frame
            failSecond.set(false)
            controller.refreshTimeline(cfg, listOf(t0, t1))
            runCurrent()
            assertEquals(2, controller.state.value.framesLoaded)

            // Same timeline with all AVAILABLE returns early
            val addsBefore = port.addCalls.get()
            controller.refreshTimeline(cfg, listOf(t0, t1))
            runCurrent()
            assertEquals(addsBefore, port.addCalls.get())

            // Slide window completely past t0/t1 so activeFrameToDrop != null
            controller.refreshTimeline(cfg, listOf(t2, t3))
            runCurrent()
            assertEquals(listOf(t2, t3), controller.state.value.timestamps)
            assertEquals(2, controller.state.value.framesLoaded)

            // Refresh with a different layerId triggers fresh InitialLoad
            val otherCfg = testConfig(layerId = "other", wms = true)
            controller.refreshTimeline(otherCfg, listOf(t2, t3))
            runCurrent()
            assertEquals(2, controller.state.value.framesLoaded)
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun loadFromCollectionAndFrameCacheIndexRecording() = runBlocking {
        val port = FakeLayerPort()
        val recorded = CopyOnWriteArrayList<Instant>()
        val recordedLatch = CountDownLatch(1)
        val cacheIndex = object : TemporalFrameCacheIndex {
            override fun loadValidTimestamps(layerId: String, tileUrlTemplate: String, now: Instant) = emptySet<Instant>()
            override fun recordAvailable(layerId: String, tileUrlTemplate: String, timestamp: Instant, now: Instant) {
                recorded += timestamp
                recordedLatch.countDown()
            }
            override fun pruneExpired(now: Instant) = 0
            override fun cachedFrameCount(now: Instant) = recorded.size
            override fun clear() = recorded.clear()
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, _ -> FrameAvailability.AVAILABLE },
            mapDispatcher = Dispatchers.Unconfined,
            lazyRetryInitialDelayMs = 0L,
            frameCacheIndex = cacheIndex
        )
        val now = Instant.parse("2026-12-05T18:00:00Z")
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .header("Content-Type", "application/json")
                .body("""{"extent":{"temporal":{"values":["2026-12-05T17:50:00Z"]}}}""".toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
        val extentClient = TemporalCollectionExtentClient("https://ogc.example.test", http)
        try {
            controller.loadFromCollection(
                config = testConfig(collectionId = "obs"),
                extentClient = extentClient,
                now = now
            )
            assertTrue(recordedLatch.await(3, TimeUnit.SECONDS))
            assertEquals(listOf(Instant.parse("2026-12-05T17:50:00Z")), controller.state.value.timestamps)
            assertTrue(recorded.contains(Instant.parse("2026-12-05T17:50:00Z")))
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun seekToUnloadedFrameSetsSeekingAndBufferingPhases() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val port = FakeLayerPort()
        val gate = CompletableDeferred<Unit>()
        val t0 = Instant.parse("2026-12-05T12:00:00Z")
        val t1 = t0.plusSeconds(300)
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, frame ->
                if (frame.timestamp == t1) gate.await()
                FrameAvailability.AVAILABLE
            },
            mapDispatcher = dispatcher,
            lazyRetryInitialDelayMs = 0L
        )
        try {
            controller.loadTimeline(testConfig(), now = t1, observedTimestamps = listOf(t0, t1))
            runCurrent()
            // No frame available yet -> seekTo(0) while paused enters Seeking
            controller.seekTo(0)
            assertEquals(PlaybackPhase.Seeking, controller.state.value.phase)
            // Start play while no frames available -> playbackLoop enters Buffering
            controller.play()
            runCurrent()
            controller.seekTo(0)
            assertEquals(PlaybackPhase.Buffering, controller.state.value.phase)
            gate.complete(Unit)
            runCurrent()
            assertEquals(2, controller.state.value.framesLoaded)
        } finally {
            controller.pause()
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun selectedTimestampClampedSeekNegativeLoopPauseAndOpacityClamping() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val port = FakeLayerPort()
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, _ -> FrameAvailability.AVAILABLE },
            mapDispatcher = dispatcher,
            lazyRetryInitialDelayMs = 0L
        )
        val t0 = Instant.parse("2026-12-05T12:00:00Z")
        val t1 = t0.plusSeconds(300)
        val t2 = t0.plusSeconds(600)
        try {
            // Memory/thermal pressure on empty controller is a safe no-op
            controller.onMemoryOrThermalPressure(severe = true)
            assertEquals(0, controller.mountedFrameCount)

            // Explicit selectedTimestamp selects that index instead of lastIndex
            controller.loadTimeline(
                config = testConfig(),
                now = t2,
                observedTimestamps = listOf(t0, t1, t2),
                selectedTimestamp = t1
            )
            runCurrent()
            assertEquals(1, controller.state.value.currentFrameIndex)

            // Unknown selectedTimestamp falls back to lastIndex
            controller.loadTimeline(
                config = testConfig(),
                now = t2,
                observedTimestamps = listOf(t0, t1, t2),
                selectedTimestamp = t0.minusSeconds(60)
            )
            runCurrent()
            assertEquals(2, controller.state.value.currentFrameIndex)

            // Negative loop pause clamps to 0; out-of-range seeks clamp to [0, lastIndex]
            controller.setLoopPause(-500L)
            assertEquals(0L, controller.state.value.loopPauseMs)

            controller.seekTo(-10)
            runCurrent()
            assertEquals(0, controller.state.value.currentFrameIndex)

            controller.seekTo(99)
            runCurrent()
            assertEquals(2, controller.state.value.currentFrameIndex)

            // Opacity clamps to [0f, 1f] on active frame
            controller.setOpacity(1.5f)
            runCurrent()
            val lastLayerId = "radar-${t2.epochSecond}-${t2.nano}-layer"
            assertEquals(1f, port.opacities[lastLayerId] ?: -1f, 0f)

            controller.setOpacity(-0.25f)
            runCurrent()
            assertEquals(0f, port.opacities[lastLayerId] ?: -1f, 0f)

            // Activation opacity failure surfaces tileErrorMessage
            port.throwOnOpacity = true
            controller.seekTo(0)
            runCurrent()
            assertEquals("maplibre opacity failed", controller.tileErrorMessage.value)
        } finally {
            port.throwOnOpacity = false
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun refreshTimelineWhilePlayingAndWithSyncErrorUpdatesPhaseAndErrorMessage() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val port = FakeLayerPort()
        val holdNewFrames = AtomicBoolean(false)
        val gate = CompletableDeferred<Unit>()
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, _ ->
                if (holdNewFrames.get()) gate.await()
                FrameAvailability.AVAILABLE
            },
            mapDispatcher = dispatcher,
            frameDurationMs = 200L,
            lazyRetryInitialDelayMs = 0L
        )
        val t0 = Instant.parse("2026-12-05T12:00:00Z")
        val t1 = t0.plusSeconds(300)
        val t2 = t0.plusSeconds(600)
        val t3 = t0.plusSeconds(900)
        val t4 = t0.plusSeconds(1200)
        val t5 = t0.plusSeconds(1500)
        val cfg = testConfig(wms = true)
        try {
            controller.loadTimeline(cfg, now = t1, observedTimestamps = listOf(t0, t1))
            controller.setLoopPause(0L)
            runCurrent()

            controller.play()
            runCurrent()
            assertEquals(PlaybackPhase.Playing, controller.state.value.phase)

            // Sliding while playing onto a window that retains the active available frame stays Playing
            holdNewFrames.set(true)
            controller.refreshTimeline(cfg, listOf(t0, t1, t2))
            assertEquals(PlaybackPhase.Playing, controller.state.value.phase)

            // Sliding while playing onto completely unloaded frames enters Buffering until loaded
            controller.refreshTimeline(cfg, listOf(t3, t4))
            assertEquals(PlaybackPhase.Buffering, controller.state.value.phase)
            gate.complete(Unit)
            runCurrent()
            assertEquals(PlaybackPhase.Playing, controller.state.value.phase)

            // Mount error during refreshTimeline sets tileErrorMessage
            holdNewFrames.set(false)
            port.throwOnAdd = true
            controller.refreshTimeline(cfg, listOf(t3, t4, t5))
            runCurrent()
            assertEquals("maplibre mount failed", controller.tileErrorMessage.value)
        } finally {
            gate.complete(Unit)
            port.throwOnAdd = false
            controller.pause()
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun preloadCacheCutoffPartialFailureRetentionAndMaxLazyRetries() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val port = FakeLayerPort()
        val now = Instant.parse("2026-12-05T18:00:00Z")
        val oldTs = now.minusSeconds(7 * 3600)
        val midTs = now.minusSeconds(600)
        val midFail = AtomicBoolean(true)
        val newAttempts = AtomicInteger(0)
        val cacheRecorded = CopyOnWriteArrayList<Instant>()
        val midRecordedLatch = CountDownLatch(1)
        val cacheIndex = object : TemporalFrameCacheIndex {
            override fun loadValidTimestamps(layerId: String, tileUrlTemplate: String, now: Instant) = emptySet<Instant>()
            override fun recordAvailable(layerId: String, tileUrlTemplate: String, timestamp: Instant, now: Instant) {
                cacheRecorded += timestamp
                if (timestamp == midTs) midRecordedLatch.countDown()
            }
            override fun pruneExpired(now: Instant) = 0
            override fun cachedFrameCount(now: Instant) = cacheRecorded.size
            override fun clear() = cacheRecorded.clear()
        }
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, frame ->
                when (frame.timestamp) {
                    now -> {
                        newAttempts.incrementAndGet()
                        FrameAvailability.FAILED
                    }
                    midTs -> if (midFail.get()) FrameAvailability.FAILED else FrameAvailability.AVAILABLE
                    else -> FrameAvailability.AVAILABLE
                }
            },
            mapDispatcher = dispatcher,
            lazyRetryInitialDelayMs = 1L,
            frameCacheIndex = cacheIndex,
            cacheDispatcher = dispatcher,
        )
        try {
            controller.loadTimeline(
                config = testConfig(wms = true),
                now = now,
                observedTimestamps = listOf(oldTs, midTs, now)
            )
            runCurrent()
            // oldTs (>6h old) succeeded, but failed frames keep tileErrorMessage non-null and oldTs is not cached
            assertEquals(1, controller.state.value.framesLoaded)
            assertNotNull(controller.tileErrorMessage.value)

            // Allow midTs to recover on retry pass 1; tileErrorMessage remains set because now is still FAILED
            midFail.set(false)
            advanceTimeBy(5L)
            runCurrent()
            assertEquals(2, controller.state.value.framesLoaded)
            assertNotNull(controller.tileErrorMessage.value)
            assertTrue(midRecordedLatch.await(3, TimeUnit.SECONDS))
            assertTrue(cacheRecorded.contains(midTs))
            assertFalse(cacheRecorded.contains(oldTs))

            // Exhaust all 5 lazy retry passes; verify loop stops without further attempts
            advanceTimeBy(200L)
            runCurrent()
            assertEquals(6, newAttempts.get())

            advanceTimeBy(60_000L)
            runCurrent()
            assertEquals(6, newAttempts.get())

            // Recovering the final failed frame clears tileErrorMessage
            controller.onFramePreloaded(expectedGeneration = 1L, index = 2, result = FrameAvailability.AVAILABLE)
            runCurrent()
            assertNull(controller.tileErrorMessage.value)
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    // endregion

    // region SlidingRasterFramePool Edge Cases

    @Test
    fun slidingRasterFramePoolWindowWrappingFastPathRollbackAndRemoval() {
        val port = FakeLayerPort()
        val pool = SlidingRasterFramePool(port, isCarMode = false)
        assertTrue(pool.windowIndices(0, 0).isEmpty())
        assertEquals(listOf(4, 0, 1, 2), pool.windowIndices(5, 0))
        pool.isCarMode = true
        assertEquals(listOf(4, 0, 1), pool.windowIndices(5, 0))
        pool.isCarMode = false

        val start = Instant.parse("2026-12-05T12:00:00Z")
        val frames = (0 until 5).map { idx ->
            TemporalFrame(
                timestamp = start.plusSeconds(idx * 300L),
                sourceId = "s-$idx",
                rasterLayerId = "l-$idx",
                tileUrlTemplate = "https://t/$idx/{z}/{y}/{x}.png"
            )
        }

        // Initial mount
        pool.syncWindow(frames, activeIndex = 1, tileSize = 256, maxZoom = 10f)
        assertEquals(setOf("l-0", "l-1", "l-2", "l-3"), pool.mountedLayerIds)
        val addsAfterFirst = port.addCalls.get()

        // Fast path: identical window performs zero add/remove
        pool.syncWindow(frames, activeIndex = 1, tileSize = 256, maxZoom = 10f)
        assertEquals(addsAfterFirst, port.addCalls.get())

        // remove() mounted vs unmounted
        pool.remove("does-not-exist")
        pool.remove("l-0")
        assertFalse(pool.isMounted("l-0"))

        // addRasterFrame throws -> rolls back mounted map
        port.throwOnAdd = true
        assertThrows(RuntimeException::class.java) {
            pool.syncWindow(frames, activeIndex = 4, tileSize = 256, maxZoom = 10f, explicitWindowIndices = listOf(4))
        }
        assertFalse(pool.isMounted("l-4"))
        port.throwOnAdd = false

        // syncWindow with empty frames clears everything
        pool.syncWindow(emptyList(), activeIndex = 0, tileSize = 256, maxZoom = 10f)
        assertEquals(0, pool.mountedCount)
    }

    // endregion

    // region TimeSliceHealthTracker & Models

    @Test
    fun timeSliceHealthTrackerBatchedPublicationRetryCancelAndFormatting() = runTest {
        var clockMs = 1_700_000_000_000L
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val tracker = TimeSliceHealthTracker(publicationScope = scope, clockMillisProvider = { clockMs })
        try {
            assertNull(tracker.latestEpochMillis())
            val t0 = Instant.parse("2026-12-05T16:45:00Z").toEpochMilli()
            val t1 = Instant.parse("2026-12-05T17:00:00Z").toEpochMilli()
            val t2 = Instant.parse("2026-12-05T17:55:00Z").toEpochMilli()
            val t3 = Instant.parse("2026-12-05T18:00:00Z").toEpochMilli()

            tracker.configureTimeline("NEXRAD", 5, listOf(t0, t1, t2, t3), listOf(t2, t3), t3)
            assertEquals(t3, tracker.latestEpochMillis())

            // Relative labels: Now, -5m, -1h, -1h15m
            assertEquals("Now", TimeSliceHealthTracker.formatRelativeLabel(t3, t3))
            assertEquals("-5m", TimeSliceHealthTracker.formatRelativeLabel(t2, t3))
            assertEquals("-1h", TimeSliceHealthTracker.formatRelativeLabel(t1, t3))
            assertEquals("-1h15m", TimeSliceHealthTracker.formatRelativeLabel(t0, t3))
            assertEquals("18:00–18:05 UTC", TimeSliceHealthTracker.formatUtcWindowLabel(t3, 5))
            assertEquals(4, TimeSliceHealthTracker.generateAlignedEpochs(t3, 4, 5).size)

            // Idempotent freshness & active playback updates
            tracker.updateFreshness("LIVE", isStale = false)
            tracker.updateFreshness("STALE", isStale = true)
            assertEquals("STALE", tracker.state.value.statusPillLabel)
            assertTrue(tracker.state.value.isStale)
            tracker.updateActivePlaybackFrame(t3)
            tracker.updateActivePlaybackFrame(t2)
            assertEquals(t2, tracker.state.value.activePlaybackEpochMillis)
            assertEquals(2, tracker.state.value.activeHistoryFrameIndex)
            assertEquals(0, tracker.state.value.activeWindowFrameIndex)

            // Preflight unavailable -> GAP_FAILED, cleared by tile start
            tracker.onSlicePreflightUnavailable(t2, SliceErrorCategory.MISSING_SCAN)
            assertEquals(TimeSliceStatus.GAP_FAILED, tracker.state.value.activeWindowSlices[0].status)
            assertEquals(listOf(t2), tracker.gapEpochs())
            assertEquals("Missing upstream scan", tracker.state.value.activeWindowSlices[0].formattedErrorDetail())

            // Drift tolerance: within half-cadence (+/-2.5m) resolves to nearest epoch; beyond is ignored
            tracker.onTileRequestStarted(t2 + 60_000L, "5/1/1")
            tracker.onTileRequestStarted(t0 - 10 * 60_000L, "5/9/9") // outside half cadence -> ignored
            advanceTimeBy(60L)
            runCurrent()
            assertEquals(TimeSliceStatus.LOADING, tracker.state.value.activeWindowSlices[0].status)

            // Cancel fresh IN_FLIGHT removes tile -> back to QUEUED
            tracker.onTileRequestCanceled(t2, "5/1/1")
            advanceTimeBy(60L)
            runCurrent()
            assertEquals(TimeSliceStatus.QUEUED, tracker.state.value.activeWindowSlices[0].status)

            // Fail tile -> retry start -> cancel restores FAILED with original errorCategory!
            tracker.onTileRequestFailed(t2, "5/1/1", SliceErrorCategory.TIMEOUT)
            tracker.onTileRequestFailed(t2, "5/1/2", SliceErrorCategory.RATE_LIMITED_429)
            tracker.onTileRequestStarted(t2, "5/1/1")
            tracker.onTileRequestCanceled(t2, "5/1/1")
            advanceTimeBy(60L)
            runCurrent()
            val t2Diag = tracker.state.value.activeWindowSlices[0]
            assertEquals(TimeSliceStatus.GAP_FAILED, t2Diag.status)
            assertEquals(SliceErrorCategory.RATE_LIMITED_429, t2Diag.errorCategory)
            assertEquals("HTTP 429 rate-limited (2 tiles missing)", t2Diag.formattedErrorDetail())

            // Partial: one tile loaded, one failed -> PARTIAL
            tracker.onTileRequestSucceeded(t2, "5/1/1", durationMs = 200L, fromCache = false)
            advanceTimeBy(60L)
            runCurrent()
            assertEquals(TimeSliceStatus.PARTIAL, tracker.state.value.activeWindowSlices[0].status)
            assertEquals(50, tracker.state.value.activeWindowSlices[0].loadPercent)

            // Cached-only ready slice on t3
            tracker.onTileRequestSucceeded(t3, "5/2/2", durationMs = 50L, fromCache = true)
            advanceTimeBy(60L)
            runCurrent()
            val t3Diag = tracker.state.value.activeWindowSlices[1]
            assertEquals(TimeSliceStatus.READY, t3Diag.status)
            assertTrue(t3Diag.isPrimarilyCached)
            assertNull(t3Diag.formattedErrorDetail())
            assertEquals(50, tracker.state.value.activeCoveragePercent)
            assertTrue(tracker.state.value.hasTemporalData)
            assertTrue(tracker.state.value.toSanitizedDiagnosticSummary().contains("HTTP 429 rate-limited=1"))

            // Reset stats clears tiles and diagnostics
            tracker.onResetStats()
            assertEquals(0, tracker.state.value.readyHistoryCount)
            assertEquals(0, tracker.state.value.totalGapCount)

            // Layer title change clears previous accumulators cleanly
            tracker.configureTimeline("OGC Observations", 10, listOf(t3), listOf(t3), null)
            assertEquals(-1, tracker.state.value.activeHistoryFrameIndex)
            assertEquals(-1, tracker.state.value.activeWindowFrameIndex)
            assertEquals("OGC Observations", tracker.state.value.layerTitle)
        } finally {
            scope.cancel()
        }
    }

    // endregion
}
