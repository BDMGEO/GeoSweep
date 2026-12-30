package com.geoauto.app.offline

/** Full refreshes reconcile persisted totals. Progress replaces a single row in name order. */
class OfflineRegionLedger private constructor(
    val rows: List<OfflineRegionSummary>,
    val bytes: Long,
) {
    companion object {
        fun from(rows: List<OfflineRegionSummary>) =
            OfflineRegionLedger(rows.sortedBy { it.name.lowercase() }, rows.sumOf { it.completedBytes })
    }

    fun update(row: OfflineRegionSummary): OfflineRegionLedger {
        val index = rows.indexOfFirst { it.id == row.id }
        if (index < 0) return from(rows + row)
        val previous = rows[index]
        if (row == previous) return this
        val next = rows.toMutableList()
        next[index] = row
        if (previous.name != row.name) next.sortBy { it.name.lowercase() }
        return OfflineRegionLedger(next, bytes - previous.completedBytes + row.completedBytes)
    }

    fun enforceBudget(limit: Long, message: String): BudgetResult {
        if (bytes < limit) return BudgetResult(this, emptyList())
        val pause = rows.filter { it.isActive }.map { it.id }
        if (pause.isEmpty()) return BudgetResult(this, pause)
        val bounded = rows.map {
            if (it.isActive) it.copy(phase = OfflineRegionPhase.Failed(message)) else it
        }
        return BudgetResult(OfflineRegionLedger(bounded, bytes), pause)
    }

    data class BudgetResult(val ledger: OfflineRegionLedger, val pause: List<Long>)
}
