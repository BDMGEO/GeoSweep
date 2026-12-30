package com.geoauto.app.networking

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class CacheStatsPublicationTest {
    @Test fun batchesAccountingAndPublishesInStableOrder() = runTest {
        val tracker = CacheStatsTracker(cacheProvider = { error("No disk I/O expected") }, publicationScope = this)
        for (key in listOf("z", "a")) tracker.registerLayer(key, key, CachePolicy.OFFLINE_CACHEABLE)
        val before = tracker.state.value
        repeat(32) { tracker.addLayerBytes("a", 32768L) }
        assertSame(before, tracker.state.value)
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("a", "z"), tracker.state.value.keys.toList())
        assertEquals(1.0, tracker.state.value.getValue("a").diskSizeMb, 0.0)
    }
}
