package com.geoauto.app.temporal

import org.junit.Assert.assertEquals
import org.junit.Test

class TimelinePlanCoverageTest {
    @Test
    fun fromEpochsSortsDeduplicatesAndClampsCadence() {
        val plan = TimelinePlan.fromEpochs(
            title = "Custom Plan",
            cadence = 0,
            history = listOf(300_000L, 100_000L, 300_000L, 200_000L),
            active = listOf(400_000L, 200_000L, 400_000L)
        )

        assertEquals("Custom Plan", plan.title)
        assertEquals(1, plan.cadenceMinutes)
        assertEquals(listOf(100_000L, 200_000L, 300_000L), plan.history)
        assertEquals(listOf(200_000L, 400_000L), plan.active)
    }

    @Test
    fun fromEpochsPreservesPositiveCadenceAndHandlesEmptyLists() {
        val plan = TimelinePlan.fromEpochs(
            title = "Empty Plan",
            cadence = 15,
            history = emptyList(),
            active = emptyList()
        )

        assertEquals("Empty Plan", plan.title)
        assertEquals(15, plan.cadenceMinutes)
        assertEquals(emptyList<Long>(), plan.history)
        assertEquals(emptyList<Long>(), plan.active)
    }
}
