package com.geoauto.app.temporal

/** Each epoch contributes once, even when both timeline strips display it. */
class SliceDurationAverage {
    private var included = emptySet<Long>()
    private val samples = mutableMapOf<Long, TimeSliceDiagnostic>()
    private var total = 0.0
    private var networkTotal = 0.0
    private var networkCount = 0

    fun reset(epochs: List<Long>) {
        included = epochs.toSet()
        samples.clear()
        total = 0.0
        networkTotal = 0.0
        networkCount = 0
    }

    fun update(slice: TimeSliceDiagnostic) {
        if (slice.epochMillis !in included) return
        samples.remove(slice.epochMillis)?.let { adjust(it, -1) }
        if ((slice.loadDurationMs ?: 0L) > 0L) {
            samples[slice.epochMillis] = slice
            adjust(slice, 1)
        }
    }

    private fun adjust(slice: TimeSliceDiagnostic, sign: Int) {
        val delta = requireNotNull(slice.loadDurationMs).toDouble() * sign
        total += delta
        if (!slice.isPrimarilyCached) {
            networkTotal += delta
            networkCount += sign
        }
    }

    val seconds: Float?
        get() = when {
            networkCount > 0 -> (networkTotal / networkCount / 1000).toFloat()
            samples.isNotEmpty() -> (total / samples.size / 1000).toFloat()
            else -> null
        }
}
