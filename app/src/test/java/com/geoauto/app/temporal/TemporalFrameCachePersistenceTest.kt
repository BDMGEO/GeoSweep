package com.geoauto.app.temporal

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

class TemporalFrameCachePersistenceTest {
    private lateinit var tempDir: File
    private lateinit var indexFile: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("temporal_frame_cache_test").toFile()
        indexFile = File(tempDir, "temporal_frame_cache_v1.json")
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun fileIndexPersistsPrunesSixHourWindowChecksBackingCacheAndClears() {
        val now = Instant.parse("2026-12-14T06:00:00Z")
        val layerId = "iem-nexrad-n0q"
        val template = IemRadarWmsUrlBuilder.ENDPOINT

        val expired = now.minus(Duration.ofHours(6)).minusSeconds(1)
        val boundary = now.minus(Duration.ofHours(6))
        val recent = now.minus(Duration.ofMinutes(15))

        val writer = FileTemporalFrameCacheIndex(indexFile)
        writer.recordAvailable(layerId, template, expired, now = now)
        writer.recordAvailable(layerId, template, boundary, now = now)
        writer.recordAvailable(layerId, template, recent, now = now)

        assertTrue(indexFile.isFile)
        assertFalse(File(tempDir, "${indexFile.name}.tmp").exists())

        // Reopen from disk with a brand-new FileTemporalFrameCacheIndex instance.
        val reader = FileTemporalFrameCacheIndex(indexFile)
        val loaded = reader.loadValidTimestamps(layerId, template, now = now)
        assertEquals(setOf(boundary, recent), loaded)
        assertEquals(2, reader.cachedFrameCount(now = now))

        // Advancing time by 5 minutes prunes `boundary` (`now - 6h5m < now - 6h`).
        val later = now.plus(Duration.ofMinutes(5))
        assertEquals(1, reader.pruneExpired(later))
        assertEquals(setOf(recent), reader.loadValidTimestamps(layerId, template, now = later))
        assertEquals(1, reader.cachedFrameCount(now = later))

        // Backing cache gone -> invalidates index and deletes file.
        val backingExists = AtomicBoolean(false)
        val invalidatedReader = FileTemporalFrameCacheIndex(
            indexFile = indexFile,
            hasBackingCache = { backingExists.get() }
        )
        assertTrue(invalidatedReader.loadValidTimestamps(layerId, template, now = later).isEmpty())
        assertEquals(0, invalidatedReader.cachedFrameCount(now = later))
        assertFalse(indexFile.exists())

        // Re-record and verify explicit clear().
        reader.recordAvailable(layerId, template, recent, now = later)
        assertEquals(1, reader.cachedFrameCount(now = later))
        reader.clear()
        assertEquals(0, reader.cachedFrameCount(now = later))
        assertFalse(indexFile.exists())
    }

    @Test
    fun controllerRechecksProbesOnReopenWithoutAssumingViewportCoverage() = runBlocking {
        val t0 = Instant.parse("2026-12-14T05:45:00Z")
        val t1 = Instant.parse("2026-12-14T05:50:00Z")
        val t2 = Instant.parse("2026-12-14T05:55:00Z")
        val t3 = Instant.parse("2026-12-14T06:00:00Z")
        val config = TemporalLayerConfig(
            layerId = "iem-nexrad-n0q",
            layerName = "IEM NEXRAD N0Q",
            tileUrlTemplate = IemRadarWmsUrlBuilder.ENDPOINT,
            cadence = IemRadarTimeline.CADENCE,
            maxFrames = 73,
            opacity = 0.75f,
            wmsTimeParameter = true
        )

        val session1Preloads = CopyOnWriteArrayList<Instant>()
        val scope1 = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val index1 = FileTemporalFrameCacheIndex(indexFile)
        val controller1 = TemporalPlaybackController(
            scope = scope1,
            layerPort = RecordingLayerPort(),
            preloader = TemporalFramePreloader { _, frame ->
                session1Preloads += frame.timestamp
                FrameAvailability.AVAILABLE
            },
            mapDispatcher = Dispatchers.Unconfined,
            frameCacheIndex = index1
        )

        try {
            controller1.loadTimeline(config, now = t2, observedTimestamps = listOf(t0, t1, t2))
            awaitCondition { controller1.state.value.framesLoaded == 3 }
            assertEquals(setOf(t0, t1, t2), session1Preloads.toSet())
        } finally {
            controller1.close()
            scope1.cancel()
        }

        // Session 2: reopen with a brand-new controller and FileTemporalFrameCacheIndex on the same file,
        // sliding the live window forward by 5 minutes. All frames must be checked.
        val session2Preloads = CopyOnWriteArrayList<Instant>()
        val port2 = RecordingLayerPort()
        val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val index2 = FileTemporalFrameCacheIndex(indexFile)
        val controller2 = TemporalPlaybackController(
            scope = scope2,
            layerPort = port2,
            preloader = TemporalFramePreloader { _, frame ->
                session2Preloads += frame.timestamp
                FrameAvailability.AVAILABLE
            },
            mapDispatcher = Dispatchers.Unconfined,
            frameCacheIndex = index2
        )

        try {
            controller2.loadTimeline(config, now = t3, observedTimestamps = listOf(t1, t2, t3))
            awaitCondition { controller2.state.value.framesLoaded == 3 }
            assertEquals(setOf(t1, t2, t3), session2Preloads.toSet())
            assertFalse(controller2.state.value.isBuffering)
            assertEquals(0.75f, port2.opacities[radarLayerId(t3)])
        } finally {
            controller2.close()
            scope2.cancel()
        }

        // Session 3: the same timeline still requires probe validation.
        val session3Preloads = CopyOnWriteArrayList<Instant>()
        val port3 = RecordingLayerPort()
        val scope3 = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller3 = TemporalPlaybackController(
            scope = scope3,
            layerPort = port3,
            preloader = TemporalFramePreloader { _, frame ->
                session3Preloads += frame.timestamp
                FrameAvailability.AVAILABLE
            },
            mapDispatcher = Dispatchers.Unconfined,
            frameCacheIndex = FileTemporalFrameCacheIndex(indexFile)
        )

        try {
            controller3.loadTimeline(config, now = t3, observedTimestamps = listOf(t1, t2, t3))
            awaitCondition { controller3.state.value.framesLoaded == 3 }
            assertEquals(0.75f, port3.opacities[radarLayerId(t3)])
            assertEquals(setOf(t1, t2, t3), session3Preloads.toSet())
        } finally {
            controller3.close()
            scope3.cancel()
        }
    }

    @Test
    fun fileIndexHashesTemplateUrlSoQuerySecretsNeverAppearOnDisk() {
        val now = Instant.parse("2026-12-14T06:00:00Z")
        val layerId = "private-radar"
        val secretTemplate = "https://tiles.example.test/{z}/{y}/{x}.png?api_key=super-secret-token-123"
        val recent = now.minus(Duration.ofMinutes(10))

        val writer = FileTemporalFrameCacheIndex(indexFile)
        writer.recordAvailable(layerId, secretTemplate, recent, now = now)

        val persistedText = indexFile.readText(Charsets.UTF_8)
        assertFalse(persistedText.contains("super-secret-token-123"))
        assertFalse(persistedText.contains("api_key"))
        // Independently computed SHA-256 of secretTemplate, matching existing on-disk keys.
        val expectedDigest = "45d84ee6eba3c170f8420a2a275a8e0cdc2cb7912f2f6887c2eadb3d78ceea0d"
        assertTrue(persistedText.contains("$layerId|$expectedDigest"))

        val reader = FileTemporalFrameCacheIndex(indexFile)
        assertEquals(setOf(recent), reader.loadValidTimestamps(layerId, secretTemplate, now = now))
        assertTrue(
            reader.loadValidTimestamps(
                layerId,
                "https://tiles.example.test/{z}/{y}/{x}.png?api_key=different",
                now = now
            ).isEmpty()
        )
    }

    @Test
    fun fileIndexRejectsOversizedIndexFilesAndCapsPerKeyEntries() {
        val now = Instant.parse("2026-12-14T06:00:00Z")
        val layerId = "iem-nexrad-n0q"
        val template = IemRadarWmsUrlBuilder.ENDPOINT

        // Oversized (> 256 KiB) corrupt file is discarded cleanly without OOM.
        indexFile.writeText("{" + " ".repeat(260 * 1024) + "}", Charsets.UTF_8)
        val reader = FileTemporalFrameCacheIndex(indexFile)
        assertTrue(reader.loadValidTimestamps(layerId, template, now = now).isEmpty())
        assertFalse(indexFile.exists())

        // Array with > 256 entries is capped to 256 on read.
        val entries = (0 until 400).map { now.minusSeconds(it.toLong()).epochSecond }
        val json = """{"$layerId|dummy":[${entries.joinToString(",")}]}"""
        indexFile.writeText(json, Charsets.UTF_8)
        assertEquals(256, reader.cachedFrameCount(now = now))
    }

    @Test
    fun fileIndexPrunesCorruptedInvalidTimestampEntriesAndRemovesStaleKey() {
        val now = Instant.parse("2026-12-14T06:00:00Z")
        val corruptKey = "iem-nexrad-n0q|corrupt"
        val validKey = "iem-nexrad-n0q|valid"
        val recentEpoch = now.minus(Duration.ofMinutes(10)).epochSecond

        // Mixed file: one key with only invalid entries and one key with a valid timestamp.
        indexFile.writeText(
            """{"$corruptKey":["bad",null,{}],"$validKey":[$recentEpoch]}""",
            Charsets.UTF_8
        )
        val reader = FileTemporalFrameCacheIndex(indexFile)
        assertTrue(reader.pruneExpired(now) > 0)
        assertEquals(1, reader.cachedFrameCount(now = now))
        val persistedAfterMixedPrune = indexFile.readText(Charsets.UTF_8)
        assertFalse(persistedAfterMixedPrune.contains(corruptKey))
        assertTrue(persistedAfterMixedPrune.contains(validKey))

        // Corrupt-only file: pruning removes the stale key and deletes the empty index file.
        indexFile.writeText(
            """{"$corruptKey":["not-a-timestamp",null,{}]}""",
            Charsets.UTF_8
        )
        assertTrue(reader.pruneExpired(now) > 0)
        assertFalse(indexFile.exists())
        assertEquals(0, reader.cachedFrameCount(now = now))
    }

    @Test
    fun fileIndexRejectsAndPrunesFutureTimestamps() {
        val now = Instant.parse("2026-12-14T06:00:00Z")
        val layerId = "iem-nexrad-n0q"
        val template = IemRadarWmsUrlBuilder.ENDPOINT
        val valid = now.minus(Duration.ofMinutes(5))
        val futureOneSecond = now.plusSeconds(1)
        val year2100 = Instant.parse("2100-01-01T00:00:00Z")

        val writer = FileTemporalFrameCacheIndex(indexFile)
        writer.recordAvailable(layerId, template, valid, now = now)
        writer.recordAvailable(layerId, template, futureOneSecond, now = now)
        writer.recordAvailable(layerId, template, year2100, now = now)

        assertEquals(setOf(valid), writer.loadValidTimestamps(layerId, template, now = now))
        assertEquals(1, writer.cachedFrameCount(now = now))

        // Corrupt/tampered index file containing a future timestamp is pruned on read.
        indexFile.writeText(
            """{"$layerId|future":[${valid.epochSecond},${year2100.epochSecond}]}""",
            Charsets.UTF_8
        )
        val reader = FileTemporalFrameCacheIndex(indexFile)
        assertEquals(1, reader.pruneExpired(now))
        assertEquals(1, reader.cachedFrameCount(now = now))
        val persisted = indexFile.readText(Charsets.UTF_8)
        assertTrue(persisted.contains(valid.epochSecond.toString()))
        assertFalse(persisted.contains(year2100.epochSecond.toString()))
    }

    private suspend fun awaitCondition(condition: () -> Boolean) {
        withTimeout(3_000L) {
            while (!condition()) delay(5L)
        }
    }

    private fun radarLayerId(timestamp: Instant): String =
        "iem-nexrad-n0q-${timestamp.epochSecond}-${timestamp.nano}-layer"

    private class RecordingLayerPort : MapLibreTemporalLayerPort {
        val opacities = ConcurrentHashMap<String, Float>()

        override fun addRasterFrame(spec: TemporalRasterFrameSpec) {
            opacities[spec.rasterLayerId] = 0f
        }

        override fun setRasterOpacity(rasterLayerId: String, opacity: Float) {
            opacities[rasterLayerId] = opacity
        }

        override fun removeRasterFrame(sourceId: String, rasterLayerId: String) {
            opacities.remove(rasterLayerId)
        }
    }
}
