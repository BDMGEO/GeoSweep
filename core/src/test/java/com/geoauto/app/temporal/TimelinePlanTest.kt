package com.geoauto.app.temporal

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class TimelinePlanTest {
    @Test fun radarHistoryIsIndependentOfWindowAndCursor() {
        val latest = Instant.ofEpochMilli(300000)
        val plan = TimelinePlan.create(TemporalPlaybackLayer.RADAR_LIVE, 1, listOf(latest, Instant.EPOCH, latest))
        assertEquals(listOf(0L, 300000L), plan.active)
        assertEquals(72, plan.history.size)
        assertEquals(plan.active, plan.history.takeLast(2))
        assertTrue(plan.history.zipWithNext().all { (a, b) -> b - a == 300000L })
    }

    @Test fun observationsKeepIrregularTimesAndEmptyRadarClearsHistory() {
        val plan = TimelinePlan.create(TemporalPlaybackLayer.OBSERVATIONS, 6, listOf(Instant.EPOCH))
        assertEquals(10, plan.cadenceMinutes)
        assertEquals(plan.active, plan.history)
        assertTrue(TimelinePlan.create(TemporalPlaybackLayer.RADAR_HISTORICAL, 3, emptyList()).history.isEmpty())
    }
}
