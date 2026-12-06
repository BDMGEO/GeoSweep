package com.geoauto.app.temporal

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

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
    fun missingFramesAreSkippedWithoutBlockingPlayback() = runBlocking {
        val timestamps = listOf(
            Instant.parse("2026-12-05T12:00:00Z"),
            Instant.parse("2026-12-05T14:00:00Z"),
            Instant.parse("2026-12-05T18:00:00Z")
        )
        val port = RecordingLayerPort()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, frame ->
                if (frame.timestamp == timestamps[1]) FrameAvailability.MISSING
                else FrameAvailability.AVAILABLE
            },
            mapDispatcher = Dispatchers.Unconfined,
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
    fun activeOpacitySwapsAndCloseRemovesEveryInstalledFrame() = runBlocking {
        val timestamps = listOf(
            Instant.parse("2026-12-05T12:00:00Z"),
            Instant.parse("2026-12-05T14:00:00Z"),
            Instant.parse("2026-12-05T18:00:00Z")
        )
        val port = RecordingLayerPort()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = TemporalPlaybackController(
            scope = scope,
            layerPort = port,
            preloader = TemporalFramePreloader { _, _ -> FrameAvailability.AVAILABLE },
            mapDispatcher = Dispatchers.Unconfined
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

    private suspend fun awaitCondition(condition: () -> Boolean) {
        withTimeout(3_000L) {
            while (!condition()) delay(5L)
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

    private class RecordingLayerPort : MapLibreTemporalLayerPort {
        val opacities = ConcurrentHashMap<String, Float>()
        val removed = CopyOnWriteArrayList<Pair<String, String>>()

        override fun addRasterFrame(spec: TemporalRasterFrameSpec) {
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
