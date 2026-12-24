package com.geoauto.app.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PerfTraceTest {
    @Before
    fun setUp() {
        PerfTrace.reset()
    }

    @Test
    fun recordsCountLastAverageAndMax() {
        PerfTrace.record("geosweep.playback.activateFrame", 2_000_000L)
        PerfTrace.record("geosweep.playback.activateFrame", 6_000_000L)
        PerfTrace.record("geosweep.playback.activateFrame", 4_000_000L)

        // Without active collectors, snapshot() and refresh() expose the latest stats lazily.
        val stats = PerfTrace.snapshot().single()
        assertEquals("geosweep.playback.activateFrame", stats.name)
        assertEquals(3L, stats.count)
        assertEquals(4.0, stats.lastMs, 0.001)
        assertEquals(4.0, stats.avgMs, 0.001)
        assertEquals(6.0, stats.maxMs, 0.001)

        PerfTrace.refresh()
        assertEquals(stats, PerfTrace.stats.value.single())
    }

    @Test
    fun sectionReturnsBlockResultAndResetsCleanly() {
        val result = PerfTrace.section("geosweep.framePool.syncWindow") { 42 }
        assertEquals(42, result)
        assertEquals(1L, PerfTrace.snapshot().single().count)
        assertTrue(PerfTrace.snapshot().single().lastMs >= 0.0)

        PerfTrace.reset()
        assertTrue(PerfTrace.snapshot().isEmpty())
        assertTrue(PerfTrace.stats.value.isEmpty())
    }
}
