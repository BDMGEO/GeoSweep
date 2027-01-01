package com.geoauto.app.temporal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SliceDurationAverageCoverageTest {
    private fun slice(
        epochMillis: Long,
        loadDurationMs: Long? = 1000L,
        loadedTiles: Int = 4,
        cachedTiles: Int = 0,
    ): TimeSliceDiagnostic = TimeSliceDiagnostic(
        epochMillis = epochMillis,
        relativeLabel = "-5m",
        utcWindowLabel = "12:00–12:05 UTC",
        status = TimeSliceStatus.READY,
        loadedTiles = loadedTiles,
        totalTiles = 4,
        cachedTiles = cachedTiles,
        loadDurationMs = loadDurationMs,
    )

    @Test
    fun `initial state and ignored epochs before reset return null`() {
        val avg = SliceDurationAverage()
        assertNull(avg.seconds)

        avg.update(slice(epochMillis = 1000L, loadDurationMs = 2000L))
        assertNull(avg.seconds)

        avg.reset(emptyList())
        avg.update(slice(epochMillis = 1000L, loadDurationMs = 2000L))
        assertNull(avg.seconds)
    }

    @Test
    fun `non-positive and null load durations are ignored`() {
        val avg = SliceDurationAverage()
        avg.reset(listOf(100L, 200L, 300L))

        avg.update(slice(epochMillis = 100L, loadDurationMs = null))
        avg.update(slice(epochMillis = 200L, loadDurationMs = 0L))
        avg.update(slice(epochMillis = 300L, loadDurationMs = -250L))

        assertNull(avg.seconds)
    }

    @Test
    fun `single network slice and duplicate updates compute single-epoch average`() {
        val avg = SliceDurationAverage()
        avg.reset(listOf(100L, 100L))

        avg.update(slice(epochMillis = 100L, loadDurationMs = 1500L))
        assertEquals(1.5f, avg.seconds!!, 0.0001f)

        // Updating the same epoch again replaces the prior sample instead of double-counting.
        avg.update(slice(epochMillis = 100L, loadDurationMs = 2500L))
        assertEquals(2.5f, avg.seconds!!, 0.0001f)
    }

    @Test
    fun `cached slices are used only when no network slices exist`() {
        val avg = SliceDurationAverage()
        avg.reset(listOf(100L, 200L, 300L))

        // Primarily cached: loadedTiles > 0 and cachedTiles >= loadedTiles
        avg.update(slice(epochMillis = 100L, loadDurationMs = 400L, loadedTiles = 4, cachedTiles = 4))
        avg.update(slice(epochMillis = 200L, loadDurationMs = 800L, loadedTiles = 4, cachedTiles = 5))
        assertEquals(0.6f, avg.seconds!!, 0.0001f)

        // Adding a network slice switches the reported average to network slices only.
        avg.update(slice(epochMillis = 300L, loadDurationMs = 3000L, loadedTiles = 4, cachedTiles = 2))
        assertEquals(3.0f, avg.seconds!!, 0.0001f)
    }

    @Test
    fun `updating existing slice to cached or invalid duration adjusts totals accurately`() {
        val avg = SliceDurationAverage()
        avg.reset(listOf(100L, 200L))

        avg.update(slice(epochMillis = 100L, loadDurationMs = 2000L, loadedTiles = 4, cachedTiles = 0))
        avg.update(slice(epochMillis = 200L, loadDurationMs = 4000L, loadedTiles = 4, cachedTiles = 0))
        assertEquals(3.0f, avg.seconds!!, 0.0001f)

        // Convert epoch 200 from network to primarily cached; only epoch 100 remains network.
        avg.update(slice(epochMillis = 200L, loadDurationMs = 1000L, loadedTiles = 4, cachedTiles = 4))
        assertEquals(2.0f, avg.seconds!!, 0.0001f)

        // Remove epoch 100 by supplying a null duration; falls back to cached epoch 200.
        avg.update(slice(epochMillis = 100L, loadDurationMs = null))
        assertEquals(1.0f, avg.seconds!!, 0.0001f)

        // Remove epoch 200 by supplying a non-positive duration; no samples remain.
        avg.update(slice(epochMillis = 200L, loadDurationMs = 0L))
        assertNull(avg.seconds)
    }

    @Test
    fun `reset clears prior state and shifts included epoch window`() {
        val avg = SliceDurationAverage()
        avg.reset(listOf(100L, 200L))
        avg.update(slice(epochMillis = 100L, loadDurationMs = 5000L))
        avg.update(slice(epochMillis = 200L, loadDurationMs = 1000L))
        assertEquals(3.0f, avg.seconds!!, 0.0001f)

        // Window shifts forward: 100L drops out, 200L and 300L are in the new window.
        avg.reset(listOf(200L, 300L))
        assertNull(avg.seconds)

        avg.update(slice(epochMillis = 100L, loadDurationMs = 9000L))
        assertNull(avg.seconds)

        avg.update(slice(epochMillis = 200L, loadDurationMs = 1200L))
        avg.update(slice(epochMillis = 300L, loadDurationMs = 1800L))
        assertEquals(1.5f, avg.seconds!!, 0.0001f)
    }
}
