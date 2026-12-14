package com.geoauto.app.config

import java.time.Duration

/**
 * Selectable live NEXRAD default history windows in descending lookback order
 * (`-6hr` through `-30 min`), aligned to IEM N0Q 5-minute UTC radar scans.
 */
enum class NexradHistoryWindow(
    val duration: Duration,
    val label: String,
    val summaryLabel: String,
    val accessibilityLabel: String,
) {
    SIX_HOURS(Duration.ofHours(6), "-6hr", "6h", "6 hours"),
    FIVE_HOURS(Duration.ofHours(5), "-5hr", "5h", "5 hours"),
    FOUR_HOURS(Duration.ofHours(4), "-4hr", "4h", "4 hours"),
    THREE_HOURS(Duration.ofHours(3), "-3hr", "3h", "3 hours"),
    TWO_HOURS(Duration.ofHours(2), "-2hr", "2h", "2 hours"),
    ONE_HOUR(Duration.ofHours(1), "-1hr", "1h", "1 hour"),
    THIRTY_MINUTES(Duration.ofMinutes(30), "-30 min", "30m", "30 minutes");

    /** Evenly spaced, proportionally accurate scrubber axis ticks for this window. */
    fun timelineTicks(): List<String> = when (this) {
        SIX_HOURS -> listOf("-6h", "-4h", "-2h", "Now")
        FIVE_HOURS -> listOf("-5h", "-2.5h", "Now")
        FOUR_HOURS -> listOf("-4h", "-2h", "Now")
        THREE_HOURS -> listOf("-3h", "-2h", "-1h", "Now")
        TWO_HOURS -> listOf("-2h", "-1h", "Now")
        ONE_HOUR -> listOf("-1h", "-40m", "-20m", "Now")
        THIRTY_MINUTES -> listOf("-30m", "-20m", "-10m", "Now")
    }

    companion object {
        val DEFAULT: NexradHistoryWindow = THIRTY_MINUTES

        fun fromName(raw: String?): NexradHistoryWindow =
            entries.firstOrNull { it.name == raw } ?: DEFAULT
    }
}
