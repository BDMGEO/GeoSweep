package com.geoauto.app.temporal

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

@OptIn(ExperimentalCoroutinesApi::class)
class TemporalPlaybackControllerTest {
    @Test
    fun fallbackEndIsFlooredToCadenceAndEndsAtSixHoursBeforeNow() {
        val now = Instant.parse("2026-12-05T18:12:34Z")
        val cadence = Duration.ofMinutes(15)

        val timeline = generateTimeline(now = now, cadence = cadence)

        assertEquals(Instant.parse("2026-12-05T18:00:00Z"), timeline.last())
        assertEquals(Instant.parse("2026-12-05T12:00:00Z"), timeline.first())
        assertEquals(25, timeline.size)
    }

    @Test
    fun longCadenceProducesTheWindowEndpointsWithinThePoolLimit() {
        val timeline = generateTimeline(
            now = Instant.parse("2026-12-05T18:12:34Z"),
            cadence = Duration.ofMinutes(30),
            maxFrames = 36
        )

        assertEquals(13, timeline.size)
        assertEquals(Instant.parse("2026-12-05T12:00:00Z"), timeline.first())
        assertEquals(Instant.parse("2026-12-05T18:00:00Z"), timeline.last())
    }

    @Test
    fun serverExtentEndAnchorsTheSixHourWindow() {
        val serverEnd = Instant.parse("2026-12-05T17:47:00Z")
        val timeline = generateTimeline(
            now = Instant.parse("2026-12-05T18:12:00Z"),
            cadence = Duration.ofMinutes(15),
            serverExtent = TemporalExtent(
                start = Instant.parse("2026-12-04T00:00:00Z"),
                end = serverEnd
            )
        )

        assertEquals(25, timeline.size)
        assertEquals(serverEnd.minus(Duration.ofHours(6)), timeline.first())
        assertEquals(serverEnd, timeline.last())
    }

    @Test
    fun irregularObservedTimestampsAreSortedDeduplicatedAndKeptOffCadenceGrid() {
        val serverEnd = Instant.parse("2026-12-05T17:00:00Z")
        val observed = listOf(
            Instant.parse("2026-12-05T14:17:00Z"),
            Instant.parse("2026-12-05T12:03:00Z"),
            Instant.parse("2026-12-05T16:59:00Z"),
            Instant.parse("2026-12-05T14:17:00Z"),
            Instant.parse("2026-12-05T17:01:00Z"),
            Instant.parse("2026-12-05T10:59:00Z")
        )

        val timeline = generateTimeline(
            now = serverEnd.plusSeconds(3_600),
            cadence = Duration.ofMinutes(15),
            serverExtent = TemporalExtent(null, serverEnd),
            observedTimestamps = observed
        )

        assertEquals(
            listOf(
                Instant.parse("2026-12-05T12:03:00Z"),
                Instant.parse("2026-12-05T14:17:00Z"),
                Instant.parse("2026-12-05T16:59:00Z")
            ),
            timeline
        )
    }

    @Test
    fun generatedFrameCountNeverExceedsThePoolLimit() {
        val end = Instant.parse("2026-12-05T18:00:00Z")
        val timeline = generateTimeline(
            now = end,
            cadence = Duration.ofMinutes(1),
            maxFrames = 500
        )

        assertEquals(36, timeline.size)
        assertEquals(end.minus(Duration.ofHours(6)), timeline.first())
        assertEquals(end, timeline.last())
    }

    @Test
    fun missingFramesAreSkippedWithoutBlockingPlayback() = runTest {
        val timestamps = listOf(
            Instant.parse("2026-12-05T12:00:00Z"),
            Instant.parse("2026-12-05T14:00:00Z"),
            Instant.parse("2026-12-05T18:00:00Z")
        )
        val port = RecordingLayerPort()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, frame ->
                if (frame.timestamp == timestamps[1]) FrameAvailability.MISSING
                else FrameAvailability.AVAILABLE
            },
            mapDispatcher = dispatcher,
            frameDurationMs = 250L
        )

        try {
            controller.loadTimeline(
                config(),
                now = timestamps.last(),
                observedTimestamps = timestamps
            )
            awaitCondition {
                controller.state.value.framesLoaded == 2 &&
                    controller.state.value.missingFrameIndices.contains(1)
            }

            controller.seekTo(1)
            awaitCondition { controller.state.value.currentFrameIndex == 1 }
            assertTrue(controller.state.value.missingFrameIndices.contains(1))
            assertEquals(0f, port.opacities[frameLayerId(timestamps[1])] ?: 0f, 0f)

            controller.play()
            awaitCondition { controller.state.value.currentFrameIndex == 2 }

            assertTrue(controller.state.value.missingFrameIndices.contains(1))
            assertFalse(controller.state.value.isBuffering)
        } finally {
            controller.pause()
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun activeOpacitySwapsAndCloseRemovesEveryInstalledFrame() = runTest {
        val timestamps = listOf(
            Instant.parse("2026-12-05T12:00:00Z"),
            Instant.parse("2026-12-05T14:00:00Z"),
            Instant.parse("2026-12-05T18:00:00Z")
        )
        val port = RecordingLayerPort()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, _ -> FrameAvailability.AVAILABLE },
            mapDispatcher = dispatcher
        )

        try {
            controller.loadTimeline(
                config(opacity = 0.65f),
                now = timestamps.last(),
                observedTimestamps = timestamps
            )
            awaitCondition { port.opacities.values.any { it == 0.65f } }
            val firstLayerId = frameLayerId(timestamps[0])

            controller.seekTo(2)
            val lastLayerId = frameLayerId(timestamps[2])
            awaitCondition { port.opacities[lastLayerId] == 0.65f }

            assertEquals(0f, port.opacities[firstLayerId] ?: 0f, 0f)
            assertEquals(0.65f, port.opacities[lastLayerId] ?: 0f, 0f)

            controller.close()

            assertEquals(3, port.removed.size)
            assertEquals(3, port.removed.map { it.first }.toSet().size)
            assertEquals(0, controller.state.value.totalFrames)
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun mountedLayersNeverExceedSlidingWindowCap() = runTest {
        val start = Instant.parse("2026-12-05T12:00:00Z")
        val timestamps = (0L until 72L).map { start.plusSeconds(it * 300L) }
        val port = RecordingLayerPort()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val phoneController = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, _ -> FrameAvailability.AVAILABLE },
            mapDispatcher = dispatcher,
            isCarMode = false
        )
        val radarConfig = TemporalLayerConfig(
            layerId = "iem-nexrad-n0q",
            layerName = "IEM N0Q",
            tileUrlTemplate = IemRadarWmsUrlBuilder.ENDPOINT,
            cadence = IemRadarTimeline.CADENCE,
            maxFrames = 73,
            wmsTimeParameter = true
        )

        try {
            phoneController.loadTimeline(radarConfig, now = timestamps.last(), observedTimestamps = timestamps)
            awaitCondition { phoneController.state.value.framesLoaded == 72 }

            assertTrue(port.peakMounted <= SlidingRasterFramePool.MAX_MOUNTED_PHONE)
            assertTrue(port.mounted.size <= SlidingRasterFramePool.MAX_MOUNTED_PHONE)
            assertTrue(port.addedSpecs.all { it.maxZoom == 10f && it.rasterFadeDurationMs == 0L })

            for (target in listOf(5, 25, 50, 71, 0)) {
                phoneController.seekTo(target)
                awaitCondition { port.opacities[radarLayerId(timestamps[target])] == 1f }
                assertTrue(
                    "Mounted layers (${port.mounted.size}) exceeded phone cap 6 at index $target",
                    port.mounted.size <= SlidingRasterFramePool.MAX_MOUNTED_PHONE
                )
            }
            assertTrue(port.peakMounted <= SlidingRasterFramePool.MAX_MOUNTED_PHONE)

            // Severe memory/thermal pressure drops cap to <= 3
            phoneController.seekTo(30)
            awaitCondition { port.opacities[radarLayerId(timestamps[30])] == 1f }
            phoneController.onMemoryOrThermalPressure(severe = true)
            assertTrue(
                "Mounted layers (${port.mounted.size}) exceeded pressure cap 3",
                port.mounted.size <= SlidingRasterFramePool.MAX_MOUNTED_CONSTRAINED
            )

            phoneController.seekTo(40)
            awaitCondition { port.opacities[radarLayerId(timestamps[40])] == 1f }
            assertTrue(port.mounted.size <= SlidingRasterFramePool.MAX_MOUNTED_CONSTRAINED)

            // Car mode also enforces <= 3 cap from initial load
            val carPort = RecordingLayerPort()
            val carController = TemporalPlaybackController(
                scope = scope,
                layerPort = carPort,
                preloader = TemporalFramePreloader { _, _ -> FrameAvailability.AVAILABLE },
                mapDispatcher = dispatcher,
                isCarMode = true
            )
            carController.loadTimeline(radarConfig, now = timestamps.last(), observedTimestamps = timestamps)
            awaitCondition { carController.state.value.framesLoaded == 72 }
            carController.seekTo(20)
            awaitCondition { carPort.opacities[radarLayerId(timestamps[20])] == 1f }
            assertTrue(carPort.peakMounted <= SlidingRasterFramePool.MAX_MOUNTED_CONSTRAINED)
            carController.close()
        } finally {
            phoneController.close()
            scope.cancel()
        }
    }

    @Test
    fun tileErrorMessageSurfacesOnFailureAndClears() = runTest {
        val timestamps = listOf(
            Instant.parse("2026-12-05T12:00:00Z"),
            Instant.parse("2026-12-05T12:05:00Z")
        )
        val port = RecordingLayerPort()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, _ -> FrameAvailability.FAILED },
            mapDispatcher = dispatcher
        )

        try {
            controller.loadTimeline(config(), now = timestamps.last(), observedTimestamps = timestamps)
            awaitCondition { controller.tileErrorMessage.value != null }
            assertNotNull(controller.tileErrorMessage.value)

            controller.clearTileError()
            assertNull(controller.tileErrorMessage.value)
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun preloadsNewestToOldestAndBlocksEmptySlicesBeforeFirstTimestep() = runTest {
        val start = Instant.parse("2026-12-05T12:00:00Z")
        val timestamps = (0L until 6L).map { start.plusSeconds(it * 300L) }
        val preloadOrder = CopyOnWriteArrayList<Instant>()
        val port = RecordingLayerPort()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        // Slices 0 and 1 before first available timestep (index 2) are empty/missing.
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, frame ->
                preloadOrder += frame.timestamp
                if (frame.timestamp < timestamps[2]) FrameAvailability.MISSING
                else FrameAvailability.AVAILABLE
            },
            mapDispatcher = dispatcher,
            frameDurationMs = 40L,
            maxConcurrentPreloads = 1
        )

        try {
            controller.loadTimeline(
                config(),
                now = timestamps.last(),
                observedTimestamps = timestamps
            )
            // Starts on newest frame immediately
            assertEquals(5, controller.state.value.currentFrameIndex)

            awaitCondition {
                controller.state.value.framesLoaded == 4 &&
                    controller.state.value.missingFrameIndices.size == 2
            }

            // With maxConcurrentPreloads = 1, preload strictly executed newest-to-oldest
            assertEquals(timestamps.reversed(), preloadOrder.toList())
            assertEquals(2, controller.state.value.firstPlayableFrameIndex)

            // Seeking into empty slices 0 or 1 before first timestep (2) clamps to 2
            controller.seekTo(0)
            assertEquals(2, controller.state.value.currentFrameIndex)
            awaitCondition { port.opacities[frameLayerId(timestamps[2])] == 1f }

            // Playing from newest frame (5) wraps seamlessly to first playable timestep (2), never 0 or 1
            controller.seekTo(5)
            awaitCondition { port.opacities[frameLayerId(timestamps[5])] == 1f }
            controller.setLoopPause(0L)
            controller.play()
            awaitCondition {
                controller.state.value.currentFrameIndex == 2 &&
                    port.opacities[frameLayerId(timestamps[2])] == 1f
            }
            assertEquals(1f, port.opacities[frameLayerId(timestamps[2])] ?: 0f, 0f)
        } finally {
            controller.pause()
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun atomicStateUpdatesPreserveSpeedLoopPauseAndPlaybackAcrossConcurrentChanges() = runTest {
        val start = Instant.parse("2026-12-05T12:00:00Z")
        val timestamps = (0L until 6L).map { start.plusSeconds(it * 300L) }
        val port = RecordingLayerPort()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, _ -> FrameAvailability.AVAILABLE },
            mapDispatcher = dispatcher,
            frameDurationMs = 20L
        )

        try {
            controller.loadTimeline(config(), now = timestamps.last(), observedTimestamps = timestamps)
            awaitCondition { controller.state.value.framesLoaded == timestamps.size }

            controller.play()
            controller.setPlaybackSpeed(PlaybackSpeed.FOUR)
            controller.setLoopPause(250L)
            controller.seekTo(2)

            val snapshot = controller.state.value
            assertTrue(snapshot.isPlaying)
            assertEquals(PlaybackSpeed.FOUR, snapshot.playbackSpeed)
            assertEquals(250L, snapshot.loopPauseMs)
        } finally {
            controller.pause()
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun expandingAndShrinkingHistoryWindowPreservesCurrentTimestampAndActivatesLatestInWindow() = runTest {
        val end = Instant.parse("2026-12-05T18:00:00Z")
        val thirtyMin = IemRadarTimeline.range(end, Duration.ofMinutes(30)) // 6 frames
        val twoHours = IemRadarTimeline.range(end, Duration.ofHours(2)) // 24 frames
        val port = RecordingLayerPort()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, frame ->
                if (frame.timestamp == end) FrameAvailability.MISSING else FrameAvailability.AVAILABLE
            },
            mapDispatcher = dispatcher
        )
        val radarConfig = TemporalLayerConfig(
            layerId = "iem-nexrad-n0q",
            layerName = "IEM N0Q",
            tileUrlTemplate = IemRadarWmsUrlBuilder.ENDPOINT,
            cadence = IemRadarTimeline.CADENCE,
            maxFrames = 73,
            wmsTimeParameter = true
        )

        try {
            // Start on 30-min window with the newest slice missing so latest available is index 4 (17:55Z).
            controller.loadTimeline(radarConfig, now = end, observedTimestamps = thirtyMin)
            awaitCondition {
                controller.state.value.framesLoaded == 5 &&
                    controller.state.value.missingFrameIndices.contains(5)
            }
            val activeTsBeforeExpand = controller.state.value.currentTimestamp
            assertEquals(thirtyMin[4], activeTsBeforeExpand)
            awaitCondition { port.opacities[radarLayerId(thirtyMin[4])] == 1f }

            // Expand to 2 hours: current timestamp and visible frame stay at 17:55Z (mapped index 22), never jumping to 0.
            controller.refreshTimeline(radarConfig, twoHours)
            assertEquals(24, controller.state.value.totalFrames)
            assertEquals(activeTsBeforeExpand, controller.state.value.currentTimestamp)
            assertEquals(22, controller.state.value.currentFrameIndex)
            awaitCondition { controller.state.value.framesLoaded == 23 }
            assertEquals(activeTsBeforeExpand, controller.state.value.currentTimestamp)
            assertEquals(1f, port.opacities[radarLayerId(thirtyMin[4])] ?: 0f, 0f)

            // Seek to an older frame outside the 30-min window, then shrink back to 30 min.
            val oldTimestamp = twoHours[2]
            controller.seekTo(2)
            awaitCondition { port.opacities[radarLayerId(oldTimestamp)] == 1f }

            controller.refreshTimeline(radarConfig, thirtyMin)
            assertEquals(6, controller.state.value.totalFrames)
            // Must land on latest AVAILABLE in-window frame (17:55Z, index 4), not the missing newest slice (index 5).
            assertEquals(thirtyMin[4], controller.state.value.currentTimestamp)
            assertEquals(4, controller.state.value.currentFrameIndex)
            awaitCondition { port.opacities[radarLayerId(thirtyMin[4])] == 1f }
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun mapLibreEffectiveOpacityKeepsInactiveFramesPreWarmedAndTransitionInstant() {
        assertEquals(0L, SlidingRasterFramePool.INSTANT_OPACITY_TRANSITION.duration)
        assertEquals(0L, SlidingRasterFramePool.INSTANT_OPACITY_TRANSITION.delay)
        assertTrue(SlidingRasterFramePool.PRELOAD_OPACITY > 0f)
        assertTrue(SlidingRasterFramePool.PRELOAD_OPACITY < 0.01f)
        assertEquals(
            SlidingRasterFramePool.PRELOAD_OPACITY,
            SlidingRasterFramePool.mapLibreEffectiveOpacity(0f),
            0f
        )
        assertEquals(
            SlidingRasterFramePool.PRELOAD_OPACITY,
            SlidingRasterFramePool.mapLibreEffectiveOpacity(-0.25f),
            0f
        )
        assertEquals(0.72f, SlidingRasterFramePool.mapLibreEffectiveOpacity(0.72f), 0f)
        assertEquals(1f, SlidingRasterFramePool.mapLibreEffectiveOpacity(1.5f), 0f)
    }

    @Test
    fun slidingRasterFramePoolEvictsExcessWhenCarModeOrSeverePressureChanges() {
        val port = RecordingLayerPort()
        val pool = SlidingRasterFramePool(layerPort = port, isCarMode = false)
        val start = Instant.parse("2026-12-05T12:00:00Z")
        val frames = (0 until 6).map { idx ->
            val ts = start.plusSeconds(idx * 300L)
            TemporalFrame(
                timestamp = ts,
                sourceId = "src-$idx",
                rasterLayerId = "layer-$idx",
                tileUrlTemplate = "https://example.test/$idx/{z}/{x}/{y}.png"
            )
        }

        pool.syncWindow(
            frames = frames,
            activeIndex = 5,
            tileSize = 256,
            maxZoom = SlidingRasterFramePool.RADAR_MAX_ZOOM,
            explicitWindowIndices = (0..5).toList()
        )
        assertEquals(6, pool.mountedCount)
        assertEquals(6, port.mounted.size)

        // Enabling car mode without calling syncWindow must immediately trim to <= 3
        pool.isCarMode = true
        assertEquals(SlidingRasterFramePool.MAX_MOUNTED_CONSTRAINED, pool.capacity)
        assertEquals(SlidingRasterFramePool.MAX_MOUNTED_CONSTRAINED, pool.mountedCount)
        assertEquals(SlidingRasterFramePool.MAX_MOUNTED_CONSTRAINED, port.mounted.size)
        assertEquals(3, port.removed.size)

        // Re-expand to phone mode and verify severePressure setter also trims immediately
        pool.isCarMode = false
        pool.syncWindow(
            frames = frames,
            activeIndex = 5,
            tileSize = 256,
            maxZoom = SlidingRasterFramePool.RADAR_MAX_ZOOM,
            explicitWindowIndices = (0..5).toList()
        )
        assertEquals(6, pool.mountedCount)
        assertEquals(6, port.mounted.size)

        pool.severePressure = true
        assertEquals(SlidingRasterFramePool.MAX_MOUNTED_CONSTRAINED, pool.capacity)
        assertEquals(SlidingRasterFramePool.MAX_MOUNTED_CONSTRAINED, pool.mountedCount)
        assertEquals(SlidingRasterFramePool.MAX_MOUNTED_CONSTRAINED, port.mounted.size)
    }

    @Test
    fun closeCancelsActivePreloadAndLeavesCleanEmptyState() = runTest {
        val start = Instant.parse("2026-12-05T12:00:00Z")
        val timestamps = (0L until 4L).map { start.plusSeconds(it * 300L) }
        val port = RecordingLayerPort()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, _ ->
                delay(500L)
                FrameAvailability.AVAILABLE
            },
            mapDispatcher = dispatcher
        )

        try {
            controller.loadTimeline(config(), now = timestamps.last(), observedTimestamps = timestamps)
            runCurrent()
            controller.close()
            advanceTimeBy(50L)
            runCurrent()
            assertEquals(0, controller.state.value.totalFrames)
            assertEquals(0, controller.state.value.framesLoaded)
            assertFalse(controller.state.value.isPlaying)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun sameWindowRefreshPreservesPendingHistoryWhenNewestScanFailed() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val history = kotlinx.coroutines.CompletableDeferred<Unit>()
        val newest = Instant.parse("2026-12-05T12:30:00Z")
        val times = listOf(newest.minusSeconds(300), newest)
        val layer = config().copy(wmsTimeParameter = true)
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = RecordingLayerPort(),
            preloader = TemporalFramePreloader { _, frame ->
                if (frame.timestamp == newest) FrameAvailability.FAILED else {
                    history.await()
                    FrameAvailability.AVAILABLE
                }
            },
            mapDispatcher = dispatcher,
            lazyRetryInitialDelayMs = 0L
        )
        try {
            controller.loadTimeline(layer, observedTimestamps = times)
            controller.refreshTimeline(layer, times)
            history.complete(Unit)
            assertEquals(1, controller.state.value.framesLoaded)
            assertEquals(times.first(), controller.state.value.currentTimestamp)
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun staleSeekDoesNotActivateFrameAfterLoadTimeline() = runTest {
        val start = Instant.parse("2026-12-05T12:00:00Z")
        val timestamps = listOf(start, start.plusSeconds(300L))
        val mapDispatcher = HoldableMapDispatcher()
        val port = RecordingLayerPort()
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, _ -> FrameAvailability.AVAILABLE },
            mapDispatcher = mapDispatcher,
            lazyRetryInitialDelayMs = 0L
        )

        try {
            controller.loadTimeline(config(), now = timestamps.last(), observedTimestamps = timestamps)
            awaitCondition { controller.state.value.framesLoaded == 2 }
            awaitCondition { port.opacities[frameLayerId(timestamps[1])] == 1f }

            // Hold the map-dispatcher task emitted by the stale seekTo(0).
            mapDispatcher.holdNext = true
            controller.seekTo(0)
            awaitCondition { mapDispatcher.heldCount() == 1 }
            mapDispatcher.holdNext = false

            // Reload a new timeline (bumping generation) before the stale seek runs on mapDispatcher.
            controller.loadTimeline(config(), now = timestamps.last(), observedTimestamps = timestamps)
            awaitCondition { controller.state.value.framesLoaded == 2 }
            awaitCondition { port.opacities[frameLayerId(timestamps[1])] == 1f }

            val opacityEventsBefore = port.opacityCalls.size
            val addedSpecsBefore = port.addedSpecs.size

            // Execute the stale seekTo(0) task; generation check must ignore it.
            mapDispatcher.releaseAll()
            advanceTimeBy(50L)
            runCurrent()

            assertEquals(opacityEventsBefore, port.opacityCalls.size)
            assertEquals(addedSpecsBefore, port.addedSpecs.size)
            assertEquals(1, controller.state.value.currentFrameIndex)
            assertEquals(1f, port.opacities[frameLayerId(timestamps[1])] ?: 0f, 0f)
        } finally {
            mapDispatcher.releaseAll()
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun rapidPauseAndPlayDoesNotRunDuplicatePlaybackLoops() = runTest {
        val start = Instant.parse("2026-12-05T12:00:00Z")
        val timestamps = (0L until 4L).map { start.plusSeconds(it * 300L) }
        val port = RecordingLayerPort()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, _ -> FrameAvailability.AVAILABLE },
            mapDispatcher = dispatcher,
            frameDurationMs = 40L,
            lazyRetryInitialDelayMs = 0L
        )

        try {
            controller.loadTimeline(config(), now = timestamps.last(), observedTimestamps = timestamps)
            awaitCondition { controller.state.value.framesLoaded == timestamps.size }
            awaitCondition { port.opacities[frameLayerId(timestamps.last())] == 1f }
            controller.setLoopPause(0L)
            port.opacityCalls.clear()

            repeat(10) {
                controller.play()
                controller.pause()
            }
            controller.play()
            advanceTimeBy(220L)
            runCurrent()
            controller.pause()

            val activeTransitions = port.opacityCalls.count { it.second == 1f }
            advanceTimeBy(120L)
            runCurrent()
            val transitionsAfterPause = port.opacityCalls.count { it.second == 1f }

            assertTrue("Expected playback to advance at least twice, got $activeTransitions", activeTransitions >= 2)
            assertTrue("Duplicate playback loops detected: $activeTransitions transitions in 220ms", activeTransitions <= 12)
            assertEquals("Paused playback continued advancing", activeTransitions, transitionsAfterPause)
        } finally {
            controller.pause()
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun playbackFrameActivationDispatchedBeforePauseDoesNotEmitOpacityAfterPause() = runTest {
        val start = Instant.parse("2026-12-05T12:00:00Z")
        val timestamps = listOf(start, start.plusSeconds(300L))
        val mapDispatcher = HoldableMapDispatcher()
        val port = RecordingLayerPort()
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, _ -> FrameAvailability.AVAILABLE },
            mapDispatcher = mapDispatcher,
            frameDurationMs = 40L,
            lazyRetryInitialDelayMs = 0L
        )

        try {
            controller.loadTimeline(config(), now = timestamps.last(), observedTimestamps = timestamps)
            awaitCondition { controller.state.value.framesLoaded == timestamps.size }
            awaitCondition { port.opacities[frameLayerId(timestamps.last())] == 1f }
            controller.setLoopPause(0L)
            port.opacityCalls.clear()
            val addedSpecsBefore = port.addedSpecs.size

            // Hold the map-dispatcher task emitted by playbackLoop's activateIfAvailable().
            mapDispatcher.holdNext = true
            controller.play()
            awaitCondition { mapDispatcher.heldCount() == 1 }
            mapDispatcher.holdNext = false

            // Pause before mapDispatcher executes the already-dispatched activation.
            controller.pause()
            mapDispatcher.releaseAll()
            advanceTimeBy(50L)
            runCurrent()

            assertEquals(
                "Activation dispatched before pause must not emit setRasterOpacity(1f) after pause",
                0,
                port.opacityCalls.count { it.second == 1f }
            )
            assertEquals(addedSpecsBefore, port.addedSpecs.size)
        } finally {
            mapDispatcher.releaseAll()
            controller.pause()
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun lazyRetryResultDoesNotDowngradeAvailableFrame() = runTest {
        val start = Instant.parse("2026-12-05T12:00:00Z")
        val timestamps = listOf(start, start.plusSeconds(300L))
        val port = RecordingLayerPort()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, _ -> FrameAvailability.AVAILABLE },
            mapDispatcher = dispatcher,
            lazyRetryInitialDelayMs = 0L
        )

        try {
            controller.loadTimeline(config(), now = timestamps.last(), observedTimestamps = timestamps)
            awaitCondition { controller.state.value.framesLoaded == 2 }
            assertTrue(controller.state.value.missingFrameIndices.isEmpty())
            assertNull(controller.tileErrorMessage.value)

            // First loadTimeline() on a fresh controller installs generation 1.
            controller.onFramePreloaded(
                expectedGeneration = 1L,
                index = 0,
                result = FrameAvailability.FAILED,
                fromLazyRetry = true
            )
            assertEquals(2, controller.state.value.framesLoaded)
            assertTrue(controller.state.value.missingFrameIndices.isEmpty())
            assertNull(controller.tileErrorMessage.value)

            controller.onFramePreloaded(
                expectedGeneration = 1L,
                index = 0,
                result = FrameAvailability.MISSING,
                fromLazyRetry = true
            )
            assertEquals(2, controller.state.value.framesLoaded)
            assertTrue(controller.state.value.missingFrameIndices.isEmpty())
            assertNull(controller.tileErrorMessage.value)
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun setOpacityDoesNotUpdateStaleFrameAfterCloseOrLoadTimeline() = runTest {
        val start = Instant.parse("2026-12-05T12:00:00Z")
        val timestamps = listOf(start, start.plusSeconds(300L))
        val mapDispatcher = HoldableMapDispatcher()
        val port = RecordingLayerPort()
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, _ -> FrameAvailability.AVAILABLE },
            mapDispatcher = mapDispatcher,
            lazyRetryInitialDelayMs = 0L
        )

        try {
            controller.loadTimeline(config(opacity = 1f), now = timestamps.last(), observedTimestamps = timestamps)
            awaitCondition { controller.state.value.framesLoaded == 2 }
            awaitCondition { port.opacities[frameLayerId(timestamps[1])] == 1f }

            // Hold setOpacity before loadTimeline() bumps generation.
            mapDispatcher.holdNext = true
            controller.setOpacity(0.25f)
            awaitCondition { mapDispatcher.heldCount() == 1 }
            mapDispatcher.holdNext = false

            controller.loadTimeline(config(opacity = 0.8f), now = timestamps.last(), observedTimestamps = timestamps)
            awaitCondition { controller.state.value.framesLoaded == 2 }
            awaitCondition { port.opacities[frameLayerId(timestamps[1])] == 0.8f }

            val callsBeforeReloadRelease = port.opacityCalls.size
            mapDispatcher.releaseAll()
            advanceTimeBy(50L)
            runCurrent()

            assertEquals(callsBeforeReloadRelease, port.opacityCalls.size)
            assertEquals(0.8f, port.opacities[frameLayerId(timestamps[1])] ?: 0f, 0f)

            // Hold setOpacity before close() clears the timeline.
            mapDispatcher.holdNext = true
            controller.setOpacity(0.15f)
            awaitCondition { mapDispatcher.heldCount() == 1 }
            mapDispatcher.holdNext = false

            controller.close()
            val callsBeforeCloseRelease = port.opacityCalls.size
            mapDispatcher.releaseAll()
            advanceTimeBy(50L)
            runCurrent()

            assertEquals(callsBeforeCloseRelease, port.opacityCalls.size)
        } finally {
            mapDispatcher.releaseAll()
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun lazyRetryLoopDoesNotConsumeAttemptsWhilePreloadJobIsActive() = runTest {
        val start = Instant.parse("2026-12-05T12:00:00Z")
        val timestamps = listOf(start, start.plusSeconds(300L))
        val historyGate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val newestCalls = java.util.concurrent.atomic.AtomicInteger(0)
        val port = RecordingLayerPort()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, frame ->
                if (frame.timestamp == timestamps[0]) {
                    historyGate.await()
                    FrameAvailability.AVAILABLE
                } else {
                    if (newestCalls.incrementAndGet() == 1) {
                        FrameAvailability.FAILED
                    } else {
                        FrameAvailability.AVAILABLE
                    }
                }
            },
            mapDispatcher = dispatcher,
            maxConcurrentPreloads = 2,
            lazyRetryInitialDelayMs = 15L
        )

        try {
            controller.loadTimeline(config(), now = timestamps.last(), observedTimestamps = timestamps)
            awaitCondition { newestCalls.get() == 1 }

            // Hold preloadJob active longer than 5 * lazyRetryInitialDelayMs (5 * 15ms = 75ms).
            advanceTimeBy(180L)
            runCurrent()
            assertEquals("Lazy retry must not run while preloadJob is active", 1, newestCalls.get())

            // Once preloadJob finishes, lazy retry should still have its full attempts and recover frame 1.
            historyGate.complete(Unit)
            awaitCondition { controller.state.value.framesLoaded == 2 }
            assertEquals(2, newestCalls.get())
            assertNull(controller.tileErrorMessage.value)
        } finally {
            historyGate.complete(Unit)
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun loadTimelineRequestsAndMountsOnlyLatestFrameBeforeStartingBackfill() = runTest {
        val start = Instant.parse("2026-12-05T12:00:00Z")
        val timestamps = (0L until 8L).map { start.plusSeconds(it * 300L) }
        val latest = timestamps.last()
        val latestGate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val started = CopyOnWriteArrayList<Instant>()
        val port = RecordingLayerPort()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, frame ->
                started += frame.timestamp
                if (frame.timestamp == latest) {
                    latestGate.await()
                }
                FrameAvailability.AVAILABLE
            },
            mapDispatcher = dispatcher,
            maxConcurrentPreloads = 3
        )

        try {
            controller.loadTimeline(
                config(),
                now = latest,
                observedTimestamps = timestamps
            )
            runCurrent()

            // Before the latest frame completes, no backfill probe should have started and
            // only the single latest frame should be mounted in MapLibre.
            assertEquals(listOf(latest), started.toList())
            assertEquals(1, port.mounted.size)
            assertEquals(1, port.peakMounted)
            assertTrue(port.mounted.contains(frameLayerId(latest)))

            // Once the latest frame finishes, backfill proceeds for all remaining frames.
            latestGate.complete(Unit)
            awaitCondition { controller.state.value.framesLoaded == timestamps.size }
            assertEquals(timestamps.size, started.toSet().size)
            assertEquals(1f, port.opacities[frameLayerId(latest)] ?: 0f, 0f)
        } finally {
            latestGate.complete(Unit)
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun coldViewportKeepsVisibleFrameUntilNeighborLoadsEvenAtFourTimesSpeed() = runTest {
        val port = RecordingLayerPort()
        val controller = TemporalPlaybackController(this, port, mapDispatcher = StandardTestDispatcher(testScheduler))
        val times = IemRadarTimeline.range(Instant.parse("2026-12-05T12:30:00Z"), IemRadarTimeline.LIVE_WINDOW)
        val first = times.first()
        val source = radarLayerId(first).removeSuffix("-layer") + "-source"
        port.loading.add(source)
        try {
            controller.refreshTimeline(IemRadarLayerConfig.create(0.7f), times)
            controller.setPlaybackSpeed(PlaybackSpeed.FOUR)
            controller.play()
            advanceTimeBy(800)
            assertEquals(PlaybackPhase.Buffering, controller.state.value.phase)
            assertEquals(times.last(), controller.state.value.currentTimestamp)
            assertEquals(0.7f, port.opacities[radarLayerId(times.last())])
            assertEquals(setOf(radarLayerId(times.last()), radarLayerId(first)), port.mounted)
            port.loading.remove(source)
            runCurrent()
            assertEquals(first, controller.state.value.currentTimestamp)
            assertEquals(PlaybackPhase.Playing, controller.state.value.phase)
            assertEquals(0.7f, port.opacities[radarLayerId(first)])
            advanceTimeBy(100)
            runCurrent()
            assertEquals(times[1], controller.state.value.currentTimestamp)
            assertEquals(2, port.peakMounted)
        } finally {
            controller.close()
        }
    }

    @Test
    fun stalledViewportCanBePausedAndTimesOutWithoutAdvancing() = runTest {
        val port = RecordingLayerPort()
        val controller = TemporalPlaybackController(this, port, mapDispatcher = StandardTestDispatcher(testScheduler))
        val times = IemRadarTimeline.range(Instant.parse("2026-12-05T12:30:00Z"), IemRadarTimeline.LIVE_WINDOW)
        controller.refreshTimeline(IemRadarLayerConfig.create(0.7f), times)
        port.loading.add(port.addedSpecs.single().sourceId)
        controller.play()
        runCurrent()
        controller.pause()
        advanceTimeBy(31_000)
        assertNull(controller.tileErrorMessage.value)
        assertEquals(1, port.mounted.size)
        controller.play()
        advanceTimeBy(31_000)
        assertNotNull(controller.tileErrorMessage.value)
        assertEquals(PlaybackPhase.Paused, controller.state.value.phase)
        assertEquals(times.last(), controller.state.value.currentTimestamp)
        assertEquals(1, port.mounted.size)
        controller.close()
    }

    @Test
    fun carPlaybackWrapsWithOneNeighborAndRetriesOnlyTheFailedScan() = runTest {
        val port = RecordingLayerPort()
        val controller = TemporalPlaybackController(
            this, port, isCarMode = true, mapDispatcher = StandardTestDispatcher(testScheduler)
        )
        val start = Instant.parse("2026-12-05T12:00:00Z")
        val times = List(72) { start.plusSeconds(it * 300L) }
        val radar = IemRadarLayerConfig.create(0.72f)
        try {
            controller.refreshTimeline(radar, times)
            assertEquals(setOf(radarLayerId(times.last())), port.mounted)
            controller.play()
            runCurrent()
            assertEquals(setOf(radarLayerId(times[0]), radarLayerId(times[1])), port.mounted)
            port.removed.clear()
            controller.retryMountedFrames(listOf(times[1].toEpochMilli(), times[30].toEpochMilli()))
            assertEquals(listOf(radarLayerId(times[1])), port.removed.map { it.second })
            assertEquals(0.72f, port.opacities[radarLayerId(times[0])])
            controller.onMemoryOrThermalPressure(true)
            assertEquals(setOf(radarLayerId(times[0])), port.mounted)
            controller.onMemoryOrThermalPressure(false)
            assertEquals(2, port.mounted.size)
            controller.pause()
            runCurrent()
            assertEquals(setOf(radarLayerId(times[0])), port.mounted)
            controller.close()
            assertTrue(port.mounted.isEmpty())
            controller.refreshTimeline(radar, times)
            assertEquals(setOf(radarLayerId(times.last())), port.mounted)
            assertEquals(2, port.peakMounted)
        } finally {
            controller.close()
        }
    }

    @Test
    fun viewportOnlyTimelineMountsOnePausedFrameAndOnePlaybackNeighbor() = runTest {
        val port = RecordingLayerPort()
        val controller = TemporalPlaybackController(this, port, mapDispatcher = StandardTestDispatcher(testScheduler))
        val start = Instant.parse("2026-12-05T12:00:00Z")
        val times = List(8) { start.plusSeconds(it * 300L) }
        try {
            controller.loadTimeline(config(), now = times.last(), observedTimestamps = times)
            assertEquals(setOf(frameLayerId(times.last())), port.mounted)
            assertEquals(0, controller.state.value.framesLoaded)
            val next = times.last().plusSeconds(300)
            controller.refreshTimeline(config(), times + next)
            assertEquals(setOf(frameLayerId(next)), port.mounted)
            assertEquals(1f, port.opacities[frameLayerId(next)] ?: 0f, 0f)
            controller.setOpacity(0f)
            runCurrent()
            assertTrue(port.mounted.isEmpty())
            controller.setOpacity(1f)
            runCurrent()
            assertEquals(setOf(frameLayerId(next)), port.mounted)
            controller.seekTo(2)
            runCurrent()
            controller.refreshTimeline(config(), times + next + next.plusSeconds(300))
            assertEquals(setOf(frameLayerId(times[2])), port.mounted)
            controller.play()
            runCurrent()
            assertEquals(2, port.mounted.size)
            controller.pause()
            runCurrent()
            assertEquals(1, port.mounted.size)
            assertTrue(port.peakMounted <= 2)
        } finally {
            controller.close()
        }
    }

    private fun TestScope.awaitCondition(
        timeoutMs: Long = 3_000L,
        stepMs: Long = 5L,
        condition: () -> Boolean
    ) {
        testScheduler.runCurrent()
        var elapsed = 0L
        while (!condition()) {
            if (elapsed >= timeoutMs) {
                throw AssertionError("Timed out after ${timeoutMs}ms (virtual time) waiting for condition")
            }
            testScheduler.advanceTimeBy(stepMs)
            testScheduler.runCurrent()
            elapsed += stepMs
        }
    }

    private fun config(opacity: Float = 1f) = TemporalLayerConfig(
        layerId = "radar",
        layerName = "Radar",
        tileUrlTemplate = "https://example.test/tiles/{z}/{y}/{x}",
        opacity = opacity
    )

    private fun frameLayerId(timestamp: Instant): String =
        "radar-${timestamp.epochSecond}-${timestamp.nano}-layer"

    private fun radarLayerId(timestamp: Instant): String =
        "iem-nexrad-n0q-${timestamp.epochSecond}-${timestamp.nano}-layer"

    private class HoldableMapDispatcher : kotlinx.coroutines.CoroutineDispatcher() {
        private val held = java.util.ArrayDeque<Runnable>()
        @Volatile var holdNext = false

        override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
            synchronized(held) {
                if (holdNext) {
                    held.addLast(block)
                    return
                }
            }
            block.run()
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
        override fun isRasterFrameReady(sourceId: String) = sourceId !in loading

        val opacities = ConcurrentHashMap<String, Float>()
        val opacityCalls = CopyOnWriteArrayList<Pair<String, Float>>()
        val mounted = ConcurrentHashMap.newKeySet<String>()
        val addedSpecs = CopyOnWriteArrayList<TemporalRasterFrameSpec>()
        val removed = CopyOnWriteArrayList<Pair<String, String>>()
        @Volatile var peakMounted = 0

        override fun addRasterFrame(spec: TemporalRasterFrameSpec) {
            addedSpecs += spec
            mounted.add(spec.rasterLayerId)
            peakMounted = maxOf(peakMounted, mounted.size)
            opacities[spec.rasterLayerId] = 0f
        }

        override fun setRasterOpacity(rasterLayerId: String, opacity: Float) {
            opacities[rasterLayerId] = opacity
            opacityCalls += rasterLayerId to opacity
        }

        override fun removeRasterFrame(sourceId: String, rasterLayerId: String) {
            removed += sourceId to rasterLayerId
            mounted.remove(rasterLayerId)
            opacities.remove(rasterLayerId)
        }
    }

    @Test
    fun pausingDuringBufferingClearsBufferingPhase() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        try {
            val port = RecordingLayerPort()
            val controller = TemporalPlaybackController(
                scope = scope,
                layerPort = port,
                preloader = { _, _ ->
                    delay(10_000L)
                    FrameAvailability.AVAILABLE
                },
                mapDispatcher = dispatcher,
            )
            val t0 = Instant.parse("2026-12-05T18:00:00Z")
            val t1 = Instant.parse("2026-12-05T18:10:00Z")
            controller.loadTimeline(
                config = TemporalLayerConfig(
                    layerId = "radar",
                    layerName = "Radar",
                    tileUrlTemplate = "https://example.com/{z}/{y}/{x}.png",
                ),
                now = t1,
                observedTimestamps = listOf(t0, t1),
            )
            controller.play()
            runCurrent()
            assertEquals(PlaybackPhase.Buffering, controller.state.value.phase)
            assertTrue(controller.state.value.isBuffering)

            controller.pause()
            assertEquals(PlaybackPhase.Paused, controller.state.value.phase)
            assertFalse(controller.state.value.isPlaying)
            assertFalse(controller.state.value.isBuffering)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun pausedSeekStaysSeekingWhenUnrelatedFrameFinishesPreload() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        try {
            val port = RecordingLayerPort()
            val controller = TemporalPlaybackController(
                scope = scope,
                layerPort = port,
                preloader = { _, _ ->
                    delay(10_000L)
                    FrameAvailability.AVAILABLE
                },
                mapDispatcher = dispatcher,
            )
            val t0 = Instant.parse("2026-12-05T18:00:00Z")
            val t1 = Instant.parse("2026-12-05T18:10:00Z")
            controller.loadTimeline(
                config = TemporalLayerConfig(
                    layerId = "radar",
                    layerName = "Radar",
                    tileUrlTemplate = "https://example.com/{z}/{y}/{x}.png",
                ),
                now = t1,
                observedTimestamps = listOf(t0, t1),
            )
            controller.seekTo(0)
            assertEquals(PlaybackPhase.Seeking, controller.state.value.phase)
            assertTrue(controller.state.value.isBuffering)

            // Unrelated frame (index 1) finishes while index 0 is still unloaded
            controller.onFramePreloaded(expectedGeneration = 1L, index = 1, result = FrameAvailability.AVAILABLE)
            assertEquals(PlaybackPhase.Seeking, controller.state.value.phase)
            assertTrue(controller.state.value.isBuffering)

            // Now target frame (index 0) finishes
            controller.onFramePreloaded(expectedGeneration = 1L, index = 0, result = FrameAvailability.AVAILABLE)
            assertEquals(PlaybackPhase.Paused, controller.state.value.phase)
            assertFalse(controller.state.value.isBuffering)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun refreshTimelineClearsBufferingWhenSlidingToAvailableFrames() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        try {
            val port = RecordingLayerPort()
            val controller = TemporalPlaybackController(
                scope = scope,
                layerPort = port,
                preloader = { _, _ ->
                    delay(10_000L)
                    FrameAvailability.AVAILABLE
                },
                mapDispatcher = dispatcher,
            )
            val t0 = Instant.parse("2026-12-05T18:00:00Z")
            val t1 = Instant.parse("2026-12-05T18:10:00Z")
            val config = TemporalLayerConfig(
                layerId = "radar",
                layerName = "Radar",
                tileUrlTemplate = "https://example.com/{z}/{y}/{x}.png",
            )
            controller.loadTimeline(config = config, now = t1, observedTimestamps = listOf(t0, t1))
            controller.onFramePreloaded(expectedGeneration = 1L, index = 0, result = FrameAvailability.AVAILABLE)
            controller.seekTo(1)
            assertEquals(PlaybackPhase.Seeking, controller.state.value.phase)

            // Slide window to only the already-available t0 frame
            controller.refreshTimeline(config, listOf(t0))
            assertEquals(PlaybackPhase.Paused, controller.state.value.phase)
            assertFalse(controller.state.value.isBuffering)
        } finally {
            scope.cancel()
        }
    }
}
