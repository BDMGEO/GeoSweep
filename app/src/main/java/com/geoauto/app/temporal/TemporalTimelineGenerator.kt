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
    val intervals = serverExtent?.intervals.orEmpty().ifEmpty {
        listOf(serverExtent?.start to serverExtent?.end)
    }
    val observed = observedTimestamps.ifEmpty { serverExtent?.values.orEmpty() }
    if (observed.isNotEmpty()) {
        val valid = observed.filter { time ->
            time <= now && intervals.any { (from, to) ->
                (from == null || time >= from) && (to == null || time <= to)
            }
        }
        val latest = valid.maxOrNull() ?: return emptyList()
        val start = minOf(serverExtent?.end ?: latest, now).minusSeconds(windowSeconds)
        return FrameWindowPlanner.normalize(valid.filter { it >= start }).takeLast(boundedCount)
    }

    // Work in whole scan steps. An arbitrary window boundary or a sampled wall-clock
    // offset need not be a valid scan, even for a perfectly regular source.
    val step = cadence.toMillis()
    require(step > 0L) { "cadence must be at least one millisecond" }
    val ranges = intervals.mapNotNull { (from, to) ->
        if (from != null && from > now) return@mapNotNull null
        val end = when {
            to != null && to <= now -> to
            to != null -> {
                val ahead = Duration.between(now, to).toMillis()
                val candidate = to.minusMillis(ahead / step * step)
                if (candidate > now) candidate.minusMillis(step) else candidate
            }
            from != null -> from.plusMillis(Duration.between(from, now).toMillis() / step * step)
            else -> floorToCadence(now, cadence)
        }
        from to end
    }
    val start = (ranges.maxOfOrNull { it.second } ?: return emptyList()).minusSeconds(windowSeconds)
    val candidates = ranges.flatMap { (from, end) ->
        val lower = maxOf(from ?: start, start)
        if (lower > end) return@flatMap emptyList()
        val steps = Duration.between(lower, end).toMillis() / step
        val count = minOf(steps + 1, boundedCount.toLong()).toInt()
        List(count) { index ->
            val offset = if (count == 1) 0 else steps - index * steps / (count - 1)
            end.minusMillis(offset * step)
        }
    }
    return FrameWindowPlanner.normalize(candidates).takeLast(boundedCount)
}

internal fun floorToCadence(instant: Instant, cadence: Duration): Instant {
    val millis = cadence.toMillis()
    require(millis > 0) { "cadence must be at least one millisecond" }
    val epochMillis = instant.toEpochMilli()
    return Instant.ofEpochMilli(Math.floorDiv(epochMillis, millis) * millis)
}

