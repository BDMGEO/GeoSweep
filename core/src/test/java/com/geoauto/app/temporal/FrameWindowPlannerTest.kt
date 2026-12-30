package com.geoauto.app.temporal

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class FrameWindowPlannerTest {
    private val times = (0L..3L).map { Instant.ofEpochSecond(it) }

    @Test fun rollsAvailabilityRetriesAndVisibilityByTimestamp() {
        val next = FrameWindowPlanner.normalize(listOf(times[3], times[2], times[1], times[2]))
        val delta = FrameWindowPlanner.plan(
            times.take(3), next,
            mapOf(1 to FrameAvailability.AVAILABLE, 2 to FrameAvailability.MISSING),
            current = times[0], visibleIndex = 0, playing = true, preload = true,
        )
        assertEquals(listOf(1, 2, null), delta.previousIndices)
        assertEquals(0, delta.currentIndex)
        assertNull(delta.visibleIndex)
        assertEquals(listOf(1, 2), delta.pending)
        assertEquals(FrameAvailability.MISSING, delta.availability[1])
    }

    @Test fun pausedLiveFollowsLatestWhilePlayingKeepsCursor() {
        fun plan(playing: Boolean) = FrameWindowPlanner.plan(
            times.take(3), times.drop(1), emptyMap(), times[2], 2, playing, preload = false,
        )
        assertEquals(2, plan(false).currentIndex)
        assertEquals(1, plan(true).currentIndex)
        assertEquals(1, plan(true).visibleIndex)
        assertTrue(plan(false).pending.isEmpty())
    }
}
