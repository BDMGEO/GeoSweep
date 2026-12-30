package com.geoauto.app.temporal

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class TimeSlicePublicationTest {
    @Test fun nearestEpochPrefersEarlierTiesAndRejectsOutOfRangeEvents() {
        val tracker = TimeSliceHealthTracker()
        tracker.configureTimeline("Radar", 5, listOf(300_000L, 0L), listOf(75_000L))
        tracker.onTileRequestSucceeded(75_000L, "exact-active", 50L, false)
        tracker.onTileRequestSucceeded(150_000L, "tie", 50L, false)
        tracker.onTileRequestSucceeded(150_001L, "later", 50L, false)
        tracker.onTileRequestSucceeded(450_001L, "outside", 50L, false)
        tracker.onTileRequestSucceeded(Long.MIN_VALUE, "overflow", 50L, false)
        assertEquals(listOf(1, 1), tracker.state.value.history6hSlices.map { it.loadedTiles })
        assertEquals(1, tracker.state.value.activeWindowSlices.single().loadedTiles)
    }

    @Test fun nearestEpochUsesActiveWindowWhenHistoryIsEmpty() {
        val tracker = TimeSliceHealthTracker()
        tracker.configureTimeline("Radar", 5, emptyList(), listOf(300_000L))
        tracker.onTileRequestSucceeded(150_000L, "left", 50L, false)
        tracker.onTileRequestSucceeded(450_000L, "right", 50L, false)
        tracker.onTileRequestSucceeded(149_999L, "outside", 50L, false)
        assertEquals(2, tracker.state.value.activeWindowSlices.single().loadedTiles)
    }

    @Test fun averageReplacesRetriesAndFallsBackToCacheAfterWindowRolls() {
        val tracker = TimeSliceHealthTracker()
        val epochs = listOf(0L, 300000L)
        tracker.configureTimeline("Radar", 5, epochs, epochs)
        tracker.onTileRequestSucceeded(0L, "network", 200L, false)
        tracker.onTileRequestSucceeded(300000L, "cache", 50L, true)
        assertEquals(0.2f, tracker.state.value.averageLoadSeconds)
        tracker.onTileRequestSucceeded(0L, "network", 400L, false)
        assertEquals(0.4f, tracker.state.value.averageLoadSeconds)
        tracker.configureTimeline("Radar", 5, epochs.takeLast(1), epochs.takeLast(1))
        assertEquals(0.05f, tracker.state.value.averageLoadSeconds)
    }

    @Test fun burstPublishesOnceAndFailureFlushesPendingCounts() = runTest {
        val tracker = TimeSliceHealthTracker(publicationScope = this)
        tracker.configureTimeline("Radar", 5, listOf(0L), listOf(0L))
        val before = tracker.state.value
        repeat(30) {
            tracker.onTileRequestStarted(0L, "$it")
            tracker.onTileRequestSucceeded(0L, "$it", 200L, false)
        }
        assertSame(before, tracker.state.value)
        testScheduler.advanceUntilIdle()
        val after = tracker.state.value
        assertEquals(30, after.activeWindowSlices.single().loadedTiles)
        assertEquals(0.2f, after.averageLoadSeconds)
        tracker.updateActivePlaybackFrame(null)
        assertSame(after.activeWindowSlices, tracker.state.value.activeWindowSlices)
        tracker.onTileRequestStarted(0L, "last")
        tracker.onTileRequestFailed(0L, "last", SliceErrorCategory.RATE_LIMITED_429)
        assertEquals(1, tracker.state.value.history6hSlices.single().failedTiles)
        tracker.onResetStats()
        testScheduler.advanceUntilIdle()
        assertNull(tracker.state.value.averageLoadSeconds)
    }
}
