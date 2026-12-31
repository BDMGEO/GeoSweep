package com.geoauto.app.temporal

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext

@OptIn(ExperimentalCoroutinesApi::class)
class TemporalPlaybackControllerCoverageTest {

    @Test
    fun secondaryCarModeConstructorUsesDefaultMainMapDispatcher() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val port = RecordingLayerPort()
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            isCarMode = true
        )
        val t0 = Instant.parse("2026-12-05T12:00:00Z")
        val t1 = t0.plusSeconds(300)
        try {
            controller.loadTimeline(config(), now = t1, observedTimestamps = listOf(t0, t1))
            runCurrent()
            assertEquals(2, controller.state.value.totalFrames)
            assertEquals(1, controller.mountedFrameCount)
        } finally {
            controller.close()
            scope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun onMemoryOrThermalPressureClearsVisibleFrameWhenPendingSeekEvictsIt() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val port = RecordingLayerPort()
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = null,
            mapDispatcher = dispatcher
        )
        val t0 = Instant.parse("2026-12-05T12:00:00Z")
        val t1 = t0.plusSeconds(300)
        val t2 = t0.plusSeconds(600)
        try {
            controller.loadTimeline(config(opacity = 0.8f), now = t2, observedTimestamps = listOf(t0, t1, t2))
            runCurrent()
            assertEquals(setOf(frameLayerId(t2)), port.mounted)

            // Queue seekTo(0) without draining seekJob so visibleFrameIndex still points to t2.
            controller.seekTo(0)
            controller.onMemoryOrThermalPressure(severe = true)
            runCurrent()

            assertEquals(setOf(frameLayerId(t0)), port.mounted)
            assertEquals(0.8f, port.opacities[frameLayerId(t0)] ?: 0f, 0f)
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun loadFromCollectionUsesDefaultNowWhenOmitted() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val port = RecordingLayerPort()
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = null,
            mapDispatcher = dispatcher
        )
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(404)
                .message("Not Found")
                .body("{}".toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
        val extentClient = TemporalCollectionExtentClient("https://ogc.example.test", http)
        try {
            controller.loadFromCollection(
                config = config(collectionId = "obs"),
                extentClient = extentClient
            )
            runCurrent()
            assertTrue(controller.state.value.totalFrames > 0)
            assertEquals(1, controller.mountedFrameCount)
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun refreshTimelinePreservesSeekingPhaseWhenSlidingWhileTargetUnloaded() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val port = RecordingLayerPort()
        val gate = CompletableDeferred<Unit>()
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, _ ->
                gate.await()
                FrameAvailability.AVAILABLE
            },
            mapDispatcher = dispatcher,
            lazyRetryInitialDelayMs = 0L
        )
        val t0 = Instant.parse("2026-12-05T12:00:00Z")
        val t1 = t0.plusSeconds(300)
        val t2 = t0.plusSeconds(600)
        try {
            controller.loadTimeline(config(), now = t1, observedTimestamps = listOf(t0, t1))
            runCurrent()
            controller.seekTo(0)
            assertEquals(PlaybackPhase.Seeking, controller.state.value.phase)

            controller.refreshTimeline(config(), listOf(t0, t1, t2))
            assertEquals(PlaybackPhase.Seeking, controller.state.value.phase)
            assertEquals(0, controller.state.value.currentFrameIndex)
        } finally {
            gate.complete(Unit)
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun refreshTimelineSurfacesTileErrorMessageWhenMapSyncThrows() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val port = RecordingLayerPort()
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = null,
            mapDispatcher = dispatcher
        )
        val t0 = Instant.parse("2026-12-05T12:00:00Z")
        val t1 = t0.plusSeconds(300)
        val t2 = t0.plusSeconds(600)
        try {
            controller.loadTimeline(config(), now = t1, observedTimestamps = listOf(t0, t1))
            runCurrent()

            port.throwOnAdd = RuntimeException("window sync failed")
            controller.refreshTimeline(config(), listOf(t0, t1, t2))
            runCurrent()
            assertEquals("window sync failed", controller.tileErrorMessage.value)

            port.throwOnAdd = RuntimeException()
            controller.refreshTimeline(config(), listOf(t0, t1, t2, t2.plusSeconds(300)))
            runCurrent()
            assertEquals("Unable to activate temporal tile layer", controller.tileErrorMessage.value)
        } finally {
            port.throwOnAdd = null
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun playbackLoopContinuesAfterBufferingDelayWhenNoPlayableFrameExists() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val port = RecordingLayerPort()
        val gate = CompletableDeferred<Unit>()
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, _ ->
                gate.await()
                FrameAvailability.AVAILABLE
            },
            mapDispatcher = dispatcher,
            frameDurationMs = 50L,
            lazyRetryInitialDelayMs = 0L
        )
        val t0 = Instant.parse("2026-12-05T12:00:00Z")
        val t1 = t0.plusSeconds(300)
        try {
            controller.loadTimeline(config(), now = t1, observedTimestamps = listOf(t0, t1))
            controller.setLoopPause(0L)
            controller.play()
            advanceTimeBy(150L)
            runCurrent()
            assertEquals(PlaybackPhase.Buffering, controller.state.value.phase)

            gate.complete(Unit)
            advanceTimeBy(60L)
            runCurrent()
            assertEquals(PlaybackPhase.Playing, controller.state.value.phase)
        } finally {
            gate.complete(Unit)
            controller.pause()
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun playbackLoopSkipsAdvanceWhenTargetChangesDuringAwaitViewport() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val t0 = Instant.parse("2026-12-05T12:00:00Z")
        val t1 = t0.plusSeconds(300)
        val t2 = t0.plusSeconds(600)
        val redirected = AtomicBoolean(false)
        lateinit var controller: TemporalPlaybackController
        val port = RecordingLayerPort().apply {
            onReadyCheck = { sourceId ->
                if (sourceId == frameSourceId(t0) && redirected.compareAndSet(false, true)) {
                    controller.seekTo(1)
                }
                true
            }
        }
        controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = null,
            mapDispatcher = dispatcher,
            frameDurationMs = 100L
        )
        try {
            controller.loadTimeline(config(), now = t2, observedTimestamps = listOf(t0, t1, t2))
            controller.setLoopPause(0L)
            runCurrent()

            controller.play()
            runCurrent()
            controller.pause()

            assertTrue(redirected.get())
            assertEquals(2, controller.state.value.currentFrameIndex)
            assertFalse(controller.state.value.isPlaying)
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun playbackLoopExitsCleanlyOnViewportTimeoutWithSharedDispatcher() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val port = RecordingLayerPort()
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = null,
            mapDispatcher = dispatcher
        )
        val t0 = Instant.parse("2026-12-05T12:00:00Z")
        val t1 = t0.plusSeconds(300)
        try {
            controller.loadTimeline(config(), now = t1, observedTimestamps = listOf(t0, t1))
            runCurrent()
            port.loading.add(frameSourceId(t1))

            controller.play()
            advanceTimeBy(31_000L)
            runCurrent()

            assertEquals(PlaybackPhase.Paused, controller.state.value.phase)
            assertNotNull(controller.tileErrorMessage.value)
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun playableWindowIndicesFillsRemainingSlotsWithOlderAndTrailingAvailableFrames() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val start = Instant.parse("2026-12-05T12:00:00Z")
        val timestamps = (0L until 6L).map { start.plusSeconds(it * 300L) }

        // Older-neighbor backfill (line 769): frame 5 missing, visible=2, center=5 -> mounts frame 4.
        val portA = RecordingLayerPort()
        val controllerA = TemporalPlaybackController(
            scope = scope,
            layerPort = portA,
            preloader = TemporalFramePreloader { _, frame ->
                if (frame.timestamp == timestamps[5]) FrameAvailability.MISSING
                else FrameAvailability.AVAILABLE
            },
            mapDispatcher = dispatcher,
            lazyRetryInitialDelayMs = 0L
        )
        try {
            controllerA.loadTimeline(config(), now = timestamps.last(), observedTimestamps = timestamps)
            runCurrent()
            controllerA.seekTo(2)
            runCurrent()
            controllerA.seekTo(5)
            runCurrent()

            assertEquals(6, portA.mounted.size)
            assertTrue(portA.mounted.contains(frameLayerId(timestamps[4])))
        } finally {
            controllerA.close()
        }

        // Trailing-newest backfill (line 777): all available, visible=3, pending seekTo(0), sync via pressure.
        val portB = RecordingLayerPort()
        val controllerB = TemporalPlaybackController(
            scope = scope,
            layerPort = portB,
            preloader = TemporalFramePreloader { _, _ -> FrameAvailability.AVAILABLE },
            mapDispatcher = dispatcher,
            lazyRetryInitialDelayMs = 0L
        )
        try {
            controllerB.loadTimeline(config(), now = timestamps.last(), observedTimestamps = timestamps)
            runCurrent()
            controllerB.seekTo(3)
            runCurrent()

            controllerB.seekTo(0)
            controllerB.onMemoryOrThermalPressure(severe = false)
            runCurrent()

            assertEquals(6, portB.mounted.size)
            assertTrue(portB.mounted.contains(frameLayerId(timestamps[5])))
        } finally {
            controllerB.close()
            scope.cancel()
        }
    }

    @Test
    fun launchNewestFirstPreloadSkipsWhenGenerationChangesDuringMount() = runTest {
        val mapDispatcher = HoldableMapDispatcher().apply { holdOnDispatchIndex = 2 }
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + testDispatcher)
        val port = RecordingLayerPort()
        val preloaded = AtomicInteger(0)
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, _ ->
                preloaded.incrementAndGet()
                FrameAvailability.AVAILABLE
            },
            mapDispatcher = mapDispatcher,
            lazyRetryInitialDelayMs = 0L
        )
        val t0 = Instant.parse("2026-12-05T12:00:00Z")
        val t1 = t0.plusSeconds(300)
        try {
            val loadJob = scope.launch {
                controller.loadTimeline(config(), now = t1, observedTimestamps = listOf(t0, t1))
            }
            runCurrent()
            assertEquals(1, mapDispatcher.heldCount())

            controller.close()
            mapDispatcher.releaseAll()
            runCurrent()
            loadJob.join()

            assertEquals(0, preloaded.get())
            assertEquals(PlaybackPhase.Empty, controller.state.value.phase)
        } finally {
            mapDispatcher.releaseAll()
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun lazyRetryLoopRethrowsCancellationExceptionWhenClosedDuringPreload() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val port = RecordingLayerPort()
        val attempts = AtomicInteger(0)
        val retryStarted = CompletableDeferred<Unit>()
        val retryHang = CompletableDeferred<FrameAvailability>()
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, _ ->
                if (attempts.incrementAndGet() == 1) {
                    FrameAvailability.FAILED
                } else {
                    retryStarted.complete(Unit)
                    retryHang.await()
                }
            },
            mapDispatcher = dispatcher,
            lazyRetryInitialDelayMs = 50L
        )
        val t0 = Instant.parse("2026-12-05T12:00:00Z")
        try {
            controller.loadTimeline(config(), now = t0, observedTimestamps = listOf(t0))
            runCurrent()
            advanceTimeBy(60L)
            runCurrent()
            assertTrue(retryStarted.isCompleted)

            controller.close()
            runCurrent()
            assertEquals(PlaybackPhase.Empty, controller.state.value.phase)
        } finally {
            retryHang.cancel()
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun syncWindowToExitsEarlyWhenPausedDuringFrameActivation() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val t0 = Instant.parse("2026-12-05T12:00:00Z")
        val t1 = t0.plusSeconds(300)
        val pausedDuringActivate = AtomicBoolean(false)
        lateinit var controller: TemporalPlaybackController
        val port = RecordingLayerPort().apply {
            onSetOpacity = { rasterLayerId, opacity ->
                if (rasterLayerId == frameLayerId(t0) &&
                    opacity == 1f &&
                    pausedDuringActivate.compareAndSet(false, true)
                ) {
                    controller.pause()
                }
            }
        }
        controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, _ -> FrameAvailability.AVAILABLE },
            mapDispatcher = dispatcher,
            frameDurationMs = 100L,
            lazyRetryInitialDelayMs = 0L
        )
        try {
            controller.loadTimeline(config(), now = t1, observedTimestamps = listOf(t0, t1))
            runCurrent()

            controller.play()
            runCurrent()

            assertTrue(pausedDuringActivate.get())
            assertEquals(PlaybackPhase.Paused, controller.state.value.phase)
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    private fun config(
        opacity: Float = 1f,
        collectionId: String? = null
    ) = TemporalLayerConfig(
        layerId = "radar",
        layerName = "Radar",
        tileUrlTemplate = "https://example.test/tiles/{z}/{y}/{x}",
        collectionId = collectionId,
        opacity = opacity
    )

    private fun frameLayerId(timestamp: Instant): String =
        "radar-${timestamp.epochSecond}-${timestamp.nano}-layer"

    private fun frameSourceId(timestamp: Instant): String =
        "radar-${timestamp.epochSecond}-${timestamp.nano}-source"

    private class HoldableMapDispatcher : CoroutineDispatcher() {
        private val held = ArrayDeque<Runnable>()
        @Volatile var holdNext = false
        @Volatile var holdOnDispatchIndex: Int? = null
        private var dispatchCount = 0

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            val shouldHold = synchronized(held) {
                dispatchCount += 1
                if (holdNext || dispatchCount == holdOnDispatchIndex) {
                    held.addLast(block)
                    true
                } else {
                    false
                }
            }
            if (!shouldHold) {
                block.run()
            }
        }

        fun heldCount(): Int = synchronized(held) { held.size }

        fun releaseAll() {
            while (true) {
                val task = synchronized(held) { held.pollFirst() } ?: break
                task.run()
            }
        }
    }

    private class RecordingLayerPort : MapLibreTemporalLayerPort {
        val loading = mutableSetOf<String>()
        val opacities = ConcurrentHashMap<String, Float>()
        val mounted = ConcurrentHashMap.newKeySet<String>()
        val removed = CopyOnWriteArrayList<Pair<String, String>>()
        var throwOnAdd: RuntimeException? = null
        var onReadyCheck: ((String) -> Boolean)? = null
        var onSetOpacity: ((String, Float) -> Unit)? = null

        override fun isRasterFrameReady(sourceId: String): Boolean {
            if (sourceId in loading) return false
            return onReadyCheck?.invoke(sourceId) ?: true
        }

        override fun addRasterFrame(spec: TemporalRasterFrameSpec) {
            throwOnAdd?.let { throw it }
            mounted.add(spec.rasterLayerId)
            opacities[spec.rasterLayerId] = 0f
        }

        override fun setRasterOpacity(rasterLayerId: String, opacity: Float) {
            opacities[rasterLayerId] = opacity
            onSetOpacity?.invoke(rasterLayerId, opacity)
        }

        override fun removeRasterFrame(sourceId: String, rasterLayerId: String) {
            removed += sourceId to rasterLayerId
            mounted.remove(rasterLayerId)
            opacities.remove(rasterLayerId)
        }
    }
}
