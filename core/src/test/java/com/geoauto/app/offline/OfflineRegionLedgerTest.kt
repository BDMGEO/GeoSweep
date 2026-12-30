package com.geoauto.app.offline

import org.junit.Assert.*
import org.junit.Test

class OfflineRegionLedgerTest {
    private val a = OfflineRegionSummary(1, "alpha", completedBytes = 60, phase = OfflineRegionPhase.Downloading())
    private val b = OfflineRegionSummary(2, "Beta", completedBytes = 20, phase = OfflineRegionPhase.Complete)

    @Test fun progressUpdatesOnlyChangedRowsAndEnforcesInclusiveBudget() {
        val initial = OfflineRegionLedger.from(listOf(b, a))
        val next = initial.update(a.copy(completedBytes = 80))
        assertEquals(100L, next.bytes)
        assertSame(b, next.rows.last())
        assertTrue(initial.enforceBudget(100, "limit").pause.isEmpty())
        val result = next.enforceBudget(100, "limit")
        assertEquals(listOf(1L), result.pause)
        assertEquals("limit", result.ledger.rows.first().error)
        assertTrue(result.ledger.enforceBudget(100, "limit").pause.isEmpty())
    }

    @Test fun reconcilesInsertRenameDecreaseDeleteAndReset() {
        val ledger = OfflineRegionLedger.from(listOf(b)).update(a)
        val updated = ledger.update(a.copy(name = "Zulu", completedBytes = 10))
        assertEquals(30L, updated.bytes)
        assertEquals(listOf(2L, 1L), updated.rows.map { it.id })
        assertEquals(20L, OfflineRegionLedger.from(updated.rows.take(1)).bytes)
        assertEquals(0L, OfflineRegionLedger.from(emptyList()).bytes)
    }
}
