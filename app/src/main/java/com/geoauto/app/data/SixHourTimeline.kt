package com.geoauto.app.data

import java.time.Duration
import java.time.Instant

object SixHourTimeline {
    val WINDOW: Duration = Duration.ofHours(6)

    fun progressFraction(timestamp: Instant, start: Instant, end: Instant): Float {
        require(end.isAfter(start)) { "Timeline end must be after start" }
        val fraction = Duration.between(start, timestamp).toNanos().toDouble() /
            Duration.between(start, end).toNanos().toDouble()
        return fraction.coerceIn(0.0, 1.0).toFloat()
    }

    fun sixHoursBefore(end: Instant): Instant = end.minus(WINDOW)

    fun isLive(latestFrame: Instant?, now: Instant, staleAfter: Duration): Boolean {
        require(!staleAfter.isNegative) { "Stale threshold must not be negative" }
        return latestFrame != null &&
            Duration.between(latestFrame, now).compareTo(staleAfter) <= 0
    }
}
