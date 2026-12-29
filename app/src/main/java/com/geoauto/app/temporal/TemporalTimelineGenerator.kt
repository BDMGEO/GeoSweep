package com.geoauto.app.temporal

import java.time.Duration
import java.time.Instant

/**
 * Generates a rolling six-hour timeline. Explicit timestamps retain non-uniform cadence;
 * otherwise frames are cadence-spaced and anchored at the server's latest extent end.
 */
fun generateTimeline(
    now: Instant,
    cadence: Duration,
    maxFrames: Int = MAX_GENERATED_FRAMES,
    serverExtent: TemporalExtent? = null,
    observedTimestamps: List<Instant> = emptyList(),
    windowSeconds: Long = SIX_HOURS_SECONDS,
): List<Instant> {
    require(!cadence.isZero && !cadence.isNegative) { "cadence must be positive" }
    require(windowSeconds > 0L) { "windowSeconds must be positive" }
    val boundedCount = maxFrames.coerceIn(1, MAX_GENERATED_FRAMES)
    val observedLatest = observedTimestamps.maxOrNull()
    val end = serverExtent?.end ?: observedLatest ?: floorToCadence(now, cadence)
    if (boundedCount == 1) return listOf(end)
    val start = end.minusSeconds(windowSeconds)

    if (observedTimestamps.isNotEmpty()) {
        val timestamps = observedTimestamps.asSequence()
            .filter { !it.isBefore(start) && !it.isAfter(end) }
            .distinct()
            .sorted()
            .toList()
            .takeLast(boundedCount)
        if (timestamps.isNotEmpty()) return timestamps
    }

    val cadenceMillis = cadence.toMillis().coerceAtLeast(1L)
    val windowMillis = windowSeconds * 1_000L
    val estimatedCount = windowMillis / cadenceMillis + 1L
    val candidates = mutableListOf<Instant>()
    if (estimatedCount <= 10_000L) {
        var cursor = end
        while (!cursor.isBefore(start)) {
            candidates.add(cursor)
            cursor = cursor.minusMillis(cadenceMillis)
        }
        candidates.reverse()
        if (candidates.firstOrNull() != start) candidates.add(0, start)
    } else {
        // Avoid allocating an unbounded list for accidentally sub-second cadences.
        repeat(boundedCount) { index ->
            val offset = windowMillis * index / (boundedCount - 1).coerceAtLeast(1)
            candidates.add(start.plusMillis(offset))
        }
    }

    if (candidates.size <= boundedCount) return candidates
    return (0 until boundedCount).map { index ->
        val sourceIndex = index.toLong() * (candidates.lastIndex) / (boundedCount - 1).coerceAtLeast(1)
        candidates[sourceIndex.toInt()]
    }
}

internal fun floorToCadence(instant: Instant, cadence: Duration): Instant {
    val millis = cadence.toMillis()
    require(millis > 0) { "cadence must be at least one millisecond" }
    val epochMillis = instant.toEpochMilli()
    return Instant.ofEpochMilli(Math.floorDiv(epochMillis, millis) * millis)
}

