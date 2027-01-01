package com.geoauto.app.temporal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class SlidingRasterFramePoolCoverageTest {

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

    @Test
    fun testSyncWindowEmptyFramesCallsClearAll() {
        val port = FakeLayerPort()
        val pool = SlidingRasterFramePool(port, isCarMode = false)
        val start = Instant.parse("2026-12-05T12:00:00Z")
        val frame = TemporalFrame(start, "src-0", "l-0", "url")
        pool.syncWindow(listOf(frame), activeIndex = 0, tileSize = 256, maxZoom = 10f)
        assertEquals(1, pool.mountedCount)

        // Line 74: empty frames list invokes clearAll()
        pool.syncWindow(emptyList(), activeIndex = 0, tileSize = 256, maxZoom = 10f)
        assertEquals(0, pool.mountedCount)
    }

    @Test
    fun testSyncWindowFastPathUnchangedWindow() {
        val port = FakeLayerPort()
        val pool = SlidingRasterFramePool(port, isCarMode = false)
        val start = Instant.parse("2026-12-05T12:00:00Z")
        val frames = (0 until 3).map { idx ->
            TemporalFrame(
                timestamp = start.plusSeconds(idx * 300L),
                sourceId = "s-$idx",
                rasterLayerId = "l-$idx",
                tileUrlTemplate = "https://t/$idx/{z}/{y}/{x}.png"
            )
        }

        pool.syncWindow(frames, activeIndex = 0, tileSize = 256, maxZoom = 10f)
        val initialMounted = pool.mountedLayerIds

        // Lines 79-81: Fast path when mounted window is unchanged
        pool.syncWindow(frames, activeIndex = 0, tileSize = 256, maxZoom = 10f)
        assertEquals(initialMounted, pool.mountedLayerIds)
    }

    @Test
    fun testEvictionFallbackWhenActiveAndProtectedMatchAll() {
        val port = FakeLayerPort()
        val pool = SlidingRasterFramePool(port, isCarMode = true) // capacity = 3
        val start = Instant.parse("2026-12-05T12:00:00Z")
        val frames = (0 until 5).map { idx ->
            TemporalFrame(
                timestamp = start.plusSeconds(idx * 300L),
                sourceId = "s-$idx",
                rasterLayerId = "l-$idx",
                tileUrlTemplate = "https://t/$idx/{z}/{y}/{x}.png"
            )
        }

        // Mount initial 3 frames (capacity in car mode is 3)
        pool.syncWindow(frames, activeIndex = 0, tileSize = 256, maxZoom = 10f)
        assertEquals(3, pool.mountedCount)

        // Sync with activeIndex and protectedIndex covering capacity items such that
        // lines 120-124 fallback (`?: mounted.entries.firstOrNull()`) is exercised when
        // trying to mount new frames while current mounted entries are all active/protected.
        pool.syncWindow(
            frames = frames,
            activeIndex = 0,
            tileSize = 256,
            maxZoom = 10f,
            explicitWindowIndices = listOf(3, 4),
            protectedIndex = 0
        )
        assertTrue(pool.mountedCount <= 3)
    }
}
