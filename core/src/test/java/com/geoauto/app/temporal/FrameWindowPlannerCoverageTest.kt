package com.geoauto.app.temporal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class FrameWindowPlannerCoverageTest {
    private val times = (0L..3L).map { Instant.ofEpochSecond(it) }

    @Test
    fun normalizePreservesStrictlyIncreasingAndSortsPartialDuplicates() {
        assertEquals(emptyList<Instant>(), FrameWindowPlanner.normalize(emptyList()))
        assertEquals(listOf(times[0]), FrameWindowPlanner.normalize(listOf(times[0])))

        val sorted = listOf(times[0], times[1], times[2])
        assertEquals(sorted, FrameWindowPlanner.normalize(sorted))

        val duplicateTail = listOf(times[0], times[1], times[1])
        assertEquals(listOf(times[0], times[1]), FrameWindowPlanner.normalize(duplicateTail))
    }

    @Test(expected = IllegalArgumentException::class)
    fun planRejectsEmptyNextWindow() {
        FrameWindowPlanner.plan(
            previous = listOf(times[0]),
            next = emptyList(),
            availability = emptyMap(),
            current = null,
            visibleIndex = null,
            playing = false,
            preload = false,
        )
    }

    @Test
    fun planPausedWithNonLatestCurrentAndNullVisibleIndexKeepsMappedCurrent() {
        val delta = FrameWindowPlanner.plan(
            previous = times.take(3),
            next = times.take(3),
            availability = emptyMap(),
            current = times[0],
            visibleIndex = null,
            playing = false,
            preload = false,
        )

        assertEquals(listOf(0, 1, 2), delta.previousIndices)
        assertEquals(0, delta.currentIndex)
        assertNull(delta.visibleIndex)
        assertTrue(delta.pending.isEmpty())
    }

    @Test
    fun planFallsBackToLastIndexWhenMappedCurrentAndAvailableFramesAreMissing() {
        val delta = FrameWindowPlanner.plan(
            previous = times.take(2),
            next = times.take(3),
            availability = mapOf(
                0 to FrameAvailability.FAILED,
                1 to FrameAvailability.MISSING,
            ),
            current = null,
            visibleIndex = null,
            playing = false,
            preload = false,
        )

        assertEquals(listOf(0, 1, null), delta.previousIndices)
        assertEquals(2, delta.currentIndex)
        assertNull(delta.visibleIndex)
        assertEquals(
            mapOf(
                0 to FrameAvailability.FAILED,
                1 to FrameAvailability.MISSING,
            ),
            delta.availability,
        )
    }
}
