package com.geoauto.app.data

import java.time.Duration
import java.time.Instant

object SixHourTimeline {
    val WINDOW: Duration = Duration.ofHours(6)

    fun progressFraction(timestamp: Instant, start: Instant, end: Instant): Float {
        require(end.isAfter(start)) { "Timeline end must be after start" }
        val elapsedSeconds = durationSecondsDouble(Duration.between(start, timestamp))
        val windowSeconds = durationSecondsDouble(Duration.between(start, end))
        if (!windowSeconds.isFinite() || windowSeconds <= 0.0) {
            return if (timestamp.isBefore(start)) 0.0f else 1.0f
        }
        val fraction = elapsedSeconds / windowSeconds
        return if (fraction.isNaN()) 0.0f else fraction.coerceIn(0.0, 1.0).toFloat()
    }

    private fun durationSecondsDouble(duration: Duration): Double =
        duration.seconds.toDouble() + duration.nano.toDouble() / 1_000_000_000.0

    fun sixHoursBefore(end: Instant): Instant = end.minus(WINDOW)

    fun isLive(latestFrame: Instant?, now: Instant, staleAfter: Duration): Boolean {
        require(!staleAfter.isNegative) { "Stale threshold must not be negative" }
        return latestFrame != null &&
            Duration.between(latestFrame, now).compareTo(staleAfter) <= 0
    }
}
