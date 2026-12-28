package com.geoauto.app.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RangeRingOverlayCacheTest {
    @Test
    fun firstVisibleUpdateRebuildsAndSmallMovesReuseTheCurrentCenter() {
        val cache = RangeRingOverlayCache()

        assertTrue(cache.shouldRebuild(47.0, -122.0, 0f))
        assertTrue(cache.hasCenter)
        assertFalse(cache.shouldRebuild(47.0001, -122.0, 24.9f))
        assertEquals(47.0, cache.centerLatitude, 0.0)
        assertEquals(-122.0, cache.centerLongitude, 0.0)
    }

    @Test
    fun thresholdMoveAndStyleLifecycleInvalidationRebuildRings() {
        val cache = RangeRingOverlayCache()
        assertTrue(cache.shouldRebuild(47.0, -122.0, Float.MAX_VALUE))
        assertTrue(cache.shouldRebuild(47.0002, -122.0, 25f))
        assertEquals(47.0002, cache.centerLatitude, 0.0)

        cache.invalidate()
        assertFalse(cache.hasCenter)
        assertTrue(cache.shouldRebuild(47.0002, -122.0, 0f))
        assertEquals(47.0002, cache.centerLatitude, 0.0)
    }
}
