package com.geoauto.app.map

import android.os.Trace
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PerfSectionStats(
    val name: String,
    val count: Long,
    val lastMs: Double,
    val avgMs: Double,
    val maxMs: Double,
)

/**
 * Perfetto/systrace section helper with bounded in-memory timing stats for Diagnostics.
 * Falls back to a no-op trace call where `android.os.Trace` is unavailable (JVM unit tests).
 */
internal object PerfTrace {
    private const val MAX_TRACKED_SECTIONS = 32
    private const val NANOS_PER_MS = 1_000_000.0

    private class MutableSectionStats(val name: String) {
        var count: Long = 0L
        var totalNanos: Long = 0L
        var lastNanos: Long = 0L
        var maxNanos: Long = 0L

        fun record(elapsedNanos: Long) {
            val bounded = elapsedNanos.coerceAtLeast(0L)
            count += 1L
            totalNanos += bounded
            lastNanos = bounded
            if (bounded > maxNanos) maxNanos = bounded
        }

        fun snapshot(): PerfSectionStats = PerfSectionStats(
            name = name,
            count = count,
            lastMs = lastNanos / NANOS_PER_MS,
            avgMs = if (count > 0L) (totalNanos / count.toDouble()) / NANOS_PER_MS else 0.0,
            maxMs = maxNanos / NANOS_PER_MS,
        )
    }

    private val lock = Any()
    private val sections = LinkedHashMap<String, MutableSectionStats>()
    private val _stats = MutableStateFlow<List<PerfSectionStats>>(emptyList())
    val stats: StateFlow<List<PerfSectionStats>> = _stats.asStateFlow()

    inline fun <T> section(name: String, block: () -> T): T {
        val startNanos = System.nanoTime()
        val started = begin(name)
        try {
            return block()
        } finally {
            if (started) end()
            record(name, System.nanoTime() - startNanos)
        }
    }

    @PublishedApi
    internal fun record(name: String, elapsedNanos: Long) {
        val shouldPublish = _stats.subscriptionCount.value > 0
        val snapshot = synchronized(lock) {
            val entry = sections[name] ?: run {
                if (sections.size >= MAX_TRACKED_SECTIONS) return
                MutableSectionStats(name).also { sections[name] = it }
            }
            entry.record(elapsedNanos)
            if (shouldPublish) sections.values.map { it.snapshot() } else null
        }
        if (snapshot != null) {
            _stats.value = snapshot
        }
    }

    fun snapshot(): List<PerfSectionStats> = synchronized(lock) {
        sections.values.map { it.snapshot() }
    }

    fun refresh() {
        _stats.value = snapshot()
    }

    fun reset() {
        synchronized(lock) {
            sections.clear()
        }
        _stats.value = emptyList()
    }

    @PublishedApi
    internal fun begin(name: String): Boolean = try {
        Trace.beginSection(name)
        true
    } catch (_: RuntimeException) {
        false
    }

    @PublishedApi
    internal fun end() {
        try {
            Trace.endSection()
        } catch (_: RuntimeException) {
        }
    }
}
