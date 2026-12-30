package com.geoauto.app.temporal

import java.time.Instant

enum class FrameAvailability {
    AVAILABLE,
    MISSING,
    FAILED
}

data class FrameWindowDelta(
    val previousIndices: List<Int?>,
    val availability: Map<Int, FrameAvailability>,
    val pending: List<Int>,
    val currentIndex: Int,
    val visibleIndex: Int?,
)

object FrameWindowPlanner {
    fun normalize(timestamps: List<Instant>): List<Instant> =
        if ((1 until timestamps.size).all { timestamps[it - 1] < timestamps[it] }) {
            timestamps.toList()
        } else timestamps.distinct().sorted()

    /** Both windows are in chronological order. A paused live cursor follows the newest frame. */
    fun plan(
        previous: List<Instant>,
        next: List<Instant>,
        availability: Map<Int, FrameAvailability>,
        current: Instant?,
        visibleIndex: Int?,
        playing: Boolean,
        preload: Boolean,
    ): FrameWindowDelta {
        require(next.isNotEmpty())
        val retained = mutableMapOf<Int, FrameAvailability>()
        val pending = mutableListOf<Int>()
        var mappedCurrent: Int? = null
        var mappedVisible: Int? = null
        var latestAvailable: Int? = null
        var prior = 0
        val indices = next.mapIndexed { index, time ->
            while (prior < previous.size && previous[prior] < time) prior++
            val old = prior.takeIf { previous.getOrNull(it) == time }
            val status = old?.let(availability::get)
            if (status != null) retained[index] = status
            if (status == FrameAvailability.AVAILABLE) latestAvailable = index
            else if (preload) pending += index
            if (time == current) mappedCurrent = index
            if (old != null && old == visibleIndex) mappedVisible = index
            old
        }
        val selected = if (!preload && !playing && current == previous.lastOrNull()) {
            next.lastIndex
        } else mappedCurrent ?: latestAvailable ?: next.lastIndex
        return FrameWindowDelta(indices, retained, pending, selected, mappedVisible)
    }
}
