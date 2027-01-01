package com.geoauto.app.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

class NexradHistoryWindowCoverageTest {
    @Test
    fun entriesAreOrderedFromLongestToShortestAndExposeExpectedMetadata() {
        val expectedOrder = listOf(
            NexradHistoryWindow.SIX_HOURS,
            NexradHistoryWindow.FIVE_HOURS,
            NexradHistoryWindow.FOUR_HOURS,
            NexradHistoryWindow.THREE_HOURS,
            NexradHistoryWindow.TWO_HOURS,
            NexradHistoryWindow.ONE_HOUR,
            NexradHistoryWindow.THIRTY_MINUTES,
        )
        assertEquals(expectedOrder, NexradHistoryWindow.entries)

        for (i in 0 until NexradHistoryWindow.entries.size - 1) {
            assertTrue(
                NexradHistoryWindow.entries[i].duration > NexradHistoryWindow.entries[i + 1].duration
            )
        }

        assertEquals(Duration.ofHours(6), NexradHistoryWindow.SIX_HOURS.duration)
        assertEquals("-6hr", NexradHistoryWindow.SIX_HOURS.label)
        assertEquals("6h", NexradHistoryWindow.SIX_HOURS.summaryLabel)
        assertEquals("6 hours", NexradHistoryWindow.SIX_HOURS.accessibilityLabel)

        assertEquals(Duration.ofHours(5), NexradHistoryWindow.FIVE_HOURS.duration)
        assertEquals("-5hr", NexradHistoryWindow.FIVE_HOURS.label)
        assertEquals("5h", NexradHistoryWindow.FIVE_HOURS.summaryLabel)
        assertEquals("5 hours", NexradHistoryWindow.FIVE_HOURS.accessibilityLabel)

        assertEquals(Duration.ofHours(4), NexradHistoryWindow.FOUR_HOURS.duration)
        assertEquals("-4hr", NexradHistoryWindow.FOUR_HOURS.label)
        assertEquals("4h", NexradHistoryWindow.FOUR_HOURS.summaryLabel)
        assertEquals("4 hours", NexradHistoryWindow.FOUR_HOURS.accessibilityLabel)

        assertEquals(Duration.ofHours(3), NexradHistoryWindow.THREE_HOURS.duration)
        assertEquals("-3hr", NexradHistoryWindow.THREE_HOURS.label)
        assertEquals("3h", NexradHistoryWindow.THREE_HOURS.summaryLabel)
        assertEquals("3 hours", NexradHistoryWindow.THREE_HOURS.accessibilityLabel)

        assertEquals(Duration.ofHours(2), NexradHistoryWindow.TWO_HOURS.duration)
        assertEquals("-2hr", NexradHistoryWindow.TWO_HOURS.label)
        assertEquals("2h", NexradHistoryWindow.TWO_HOURS.summaryLabel)
        assertEquals("2 hours", NexradHistoryWindow.TWO_HOURS.accessibilityLabel)

        assertEquals(Duration.ofHours(1), NexradHistoryWindow.ONE_HOUR.duration)
        assertEquals("-1hr", NexradHistoryWindow.ONE_HOUR.label)
        assertEquals("1h", NexradHistoryWindow.ONE_HOUR.summaryLabel)
        assertEquals("1 hour", NexradHistoryWindow.ONE_HOUR.accessibilityLabel)

        assertEquals(Duration.ofMinutes(30), NexradHistoryWindow.THIRTY_MINUTES.duration)
        assertEquals("-30 min", NexradHistoryWindow.THIRTY_MINUTES.label)
        assertEquals("30m", NexradHistoryWindow.THIRTY_MINUTES.summaryLabel)
        assertEquals("30 minutes", NexradHistoryWindow.THIRTY_MINUTES.accessibilityLabel)
    }

    @Test
    fun timelineTicksCoverEveryWindowBranch() {
        assertEquals(
            listOf("-6h", "-4h", "-2h", "Now"),
            NexradHistoryWindow.SIX_HOURS.timelineTicks(),
        )
        assertEquals(
            listOf("-5h", "-2.5h", "Now"),
            NexradHistoryWindow.FIVE_HOURS.timelineTicks(),
        )
        assertEquals(
            listOf("-4h", "-2h", "Now"),
            NexradHistoryWindow.FOUR_HOURS.timelineTicks(),
        )
        assertEquals(
            listOf("-3h", "-2h", "-1h", "Now"),
            NexradHistoryWindow.THREE_HOURS.timelineTicks(),
        )
        assertEquals(
            listOf("-2h", "-1h", "Now"),
            NexradHistoryWindow.TWO_HOURS.timelineTicks(),
        )
        assertEquals(
            listOf("-1h", "-40m", "-20m", "Now"),
            NexradHistoryWindow.ONE_HOUR.timelineTicks(),
        )
        assertEquals(
            listOf("-30m", "-20m", "-10m", "Now"),
            NexradHistoryWindow.THIRTY_MINUTES.timelineTicks(),
        )
    }

    @Test
    fun defaultIsThirtyMinutesAndFromNameResolvesKnownOrFallsBackToDefault() {
        assertEquals(NexradHistoryWindow.THIRTY_MINUTES, NexradHistoryWindow.DEFAULT)

        for (window in NexradHistoryWindow.entries) {
            assertEquals(window, NexradHistoryWindow.fromName(window.name))
            assertEquals(window, NexradHistoryWindow.valueOf(window.name))
        }

        assertEquals(NexradHistoryWindow.DEFAULT, NexradHistoryWindow.fromName(null))
        assertEquals(NexradHistoryWindow.DEFAULT, NexradHistoryWindow.fromName(""))
        assertEquals(NexradHistoryWindow.DEFAULT, NexradHistoryWindow.fromName("   "))
        assertEquals(NexradHistoryWindow.DEFAULT, NexradHistoryWindow.fromName("six_hours"))
        assertEquals(NexradHistoryWindow.DEFAULT, NexradHistoryWindow.fromName(" SIX_HOURS "))
        assertEquals(NexradHistoryWindow.DEFAULT, NexradHistoryWindow.fromName("UNKNOWN"))
    }
}
