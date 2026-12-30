package com.geoauto.app.temporal

import java.time.Instant

enum class TemporalPlaybackLayer {
    OBSERVATIONS,
    RADAR_LIVE,
    RADAR_HISTORICAL,
}

class TimelinePlan private constructor(
    val title: String,
    val cadenceMinutes: Int,
    val history: List<Long>,
    val active: List<Long>,
) {
    companion object {
        fun fromEpochs(title: String, cadence: Int, history: List<Long>, active: List<Long>) =
            TimelinePlan(title, cadence.coerceAtLeast(1), history.distinct().sorted(), active.distinct().sorted())

        fun create(layer: TemporalPlaybackLayer, archiveHours: Int, timestamps: List<Instant>): TimelinePlan {
            val active = timestamps.map { it.toEpochMilli() }.distinct().sorted()
            if (layer == TemporalPlaybackLayer.OBSERVATIONS) {
                return TimelinePlan("OGC Observations", 10, active, active)
            }
            val title = if (layer == TemporalPlaybackLayer.RADAR_HISTORICAL) {
                "NEXRAD Archive (${archiveHours}h)"
            } else "NEXRAD Base Reflectivity"
            val history = active.lastOrNull()?.let { alignedEpochs(it, 72, 5) }.orEmpty()
            return TimelinePlan(title, 5, history, active)
        }

        fun alignedEpochs(latest: Long, count: Int, cadenceMinutes: Int): List<Long> =
            List(count.coerceAtLeast(0)) { latest - (count - 1 - it) * (cadenceMinutes * 60_000L) }
    }
}
