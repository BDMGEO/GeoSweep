package com.geoauto.app.temporal

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToLong

/**
 * Thread-safe per-slice telemetry aggregator backing TimeSliceHealthCard.
 *
 * Accepts timeline declarations from TemporalPlaybackController, freshness state from
 * StaleDataPolicy / HUD freshness resolver, and per-tile lifecycle callbacks from OkHttp,
 * emitting immutable TimeSliceHealthUiState snapshots via StateFlow.
 */
class TimeSliceHealthTracker(
    private val clockMillisProvider: () -> Long = { System.currentTimeMillis() },
) {
    private enum class TileState {
        IN_FLIGHT,
        LOADED_NETWORK,
        LOADED_CACHE,
        FAILED,
    }

    private data class MutableTileRecord(
        var state: TileState,
        var durationMs: Long? = null,
        var errorCategory: SliceErrorCategory? = null,
    )

    private class MutableSliceAccumulator(
        val epochMillis: Long,
    ) {
        val tiles: MutableMap<String, MutableTileRecord> = LinkedHashMap()
        var preflightUnavailableCategory: SliceErrorCategory? = null
        var firstRequestStartMs: Long? = null
        var lastCompletionMs: Long? = null
    }

    private val lock = Any()

    private var layerTitle: String = "NEXRAD Base Reflectivity"
    private var cadenceMinutes: Int = 5
    private var statusPillLabel: String = "LIVE"
    private var isStale: Boolean = false
    private var activePlaybackEpochMillis: Long? = null
    private var historyEpochs: List<Long> = emptyList()
    private var activeWindowEpochs: List<Long> = emptyList()

    private val accumulators: MutableMap<Long, MutableSliceAccumulator> = LinkedHashMap()
    private val cachedDiagnostics: MutableMap<Long, TimeSliceDiagnostic> = LinkedHashMap()
    private val dirtyEpochs: MutableSet<Long> = HashSet()
    private var lastReferenceLatestEpoch: Long = Long.MIN_VALUE
    private val utcLabelCache: MutableMap<Pair<Long, Int>, String> = HashMap()

    private val _state = MutableStateFlow(TimeSliceHealthUiState())
    val state: StateFlow<TimeSliceHealthUiState> = _state.asStateFlow()

    /**
     * Configures or refreshes the rolling 6-hour archive timeline and active playback window.
     * Existing per-slice tile telemetry for overlapping epochs is preserved automatically.
     */
    fun configureTimeline(
        layerTitle: String,
        cadenceMinutes: Int,
        history6hEpochsUtc: List<Long>,
        activeWindowEpochsUtc: List<Long>,
        activePlaybackEpochUtc: Long? = activeWindowEpochsUtc.lastOrNull(),
    ) {
        synchronized(lock) {
            val safeCadence = cadenceMinutes.coerceAtLeast(1)
            val layerChanged = this.layerTitle != layerTitle || this.cadenceMinutes != safeCadence
            this.layerTitle = layerTitle
            this.cadenceMinutes = safeCadence
            this.historyEpochs = history6hEpochsUtc.distinct().sorted()
            this.activeWindowEpochs = activeWindowEpochsUtc.distinct().sorted()
            this.activePlaybackEpochMillis = activePlaybackEpochUtc

            if (layerChanged) {
                accumulators.clear()
                cachedDiagnostics.clear()
                dirtyEpochs.clear()
            }

            val retained = (this.historyEpochs + this.activeWindowEpochs).toHashSet()
            accumulators.keys.retainAll(retained)
            cachedDiagnostics.keys.retainAll(retained)
            dirtyEpochs.retainAll(retained)
            for (epoch in retained) {
                if (!accumulators.containsKey(epoch)) {
                    accumulators[epoch] = MutableSliceAccumulator(epoch)
                    dirtyEpochs.add(epoch)
                }
            }
            publishLocked()
        }
    }

    /**
     * Updates the freshness pill badge anchored to server HTTP Date clock offset.
     */
    fun updateFreshness(
        statusPillLabel: String,
        isStale: Boolean,
    ) {
        synchronized(lock) {
            if (this.statusPillLabel == statusPillLabel && this.isStale == isStale) return
            this.statusPillLabel = statusPillLabel
            this.isStale = isStale
            publishLocked()
        }
    }

    /**
     * Updates the active playback marker dot shown beneath the time-slice strips.
     */
    fun updateActivePlaybackFrame(epochMillis: Long?) {
        synchronized(lock) {
            if (this.activePlaybackEpochMillis == epochMillis) return
            this.activePlaybackEpochMillis = epochMillis
            publishLocked()
        }
    }

    /**
     * Marks a slice unavailable when the HTTP preloader detects a missing upstream radar volume.
     */
    fun onSlicePreflightUnavailable(
        epochMillis: Long,
        category: SliceErrorCategory = SliceErrorCategory.MISSING_SCAN,
    ) {
        synchronized(lock) {
            val acc = findOrCreateAccumulatorLocked(epochMillis) ?: return
            acc.preflightUnavailableCategory = category
            dirtyEpochs.add(acc.epochMillis)
            publishLocked()
        }
    }

    /**
     * Records the start of a tile fetch for [epochMillis].
     */
    fun onTileRequestStarted(
        epochMillis: Long,
        tileKey: String,
    ) {
        synchronized(lock) {
            val acc = findOrCreateAccumulatorLocked(epochMillis) ?: return
            acc.preflightUnavailableCategory = null
            if (acc.firstRequestStartMs == null) {
                acc.firstRequestStartMs = clockMillisProvider()
            }
            val existing = acc.tiles[tileKey]
            if (existing == null) {
                acc.tiles[tileKey] = MutableTileRecord(state = TileState.IN_FLIGHT)
            } else if (existing.state == TileState.FAILED) {
                existing.state = TileState.IN_FLIGHT
                existing.errorCategory = null
            }
            dirtyEpochs.add(acc.epochMillis)
            publishLocked()
        }
    }

    /**
     * Records a successful tile response (network or OkHttp disk cache).
     */
    fun onTileRequestSucceeded(
        epochMillis: Long,
        tileKey: String,
        durationMs: Long,
        fromCache: Boolean,
    ) {
        synchronized(lock) {
            val acc = findOrCreateAccumulatorLocked(epochMillis) ?: return
            acc.preflightUnavailableCategory = null
            val now = clockMillisProvider()
            acc.lastCompletionMs = now
            val newState = if (fromCache) TileState.LOADED_CACHE else TileState.LOADED_NETWORK
            val record = acc.tiles.getOrPut(tileKey) { MutableTileRecord(state = newState) }
            record.state = newState
            record.durationMs = durationMs.coerceAtLeast(0L)
            record.errorCategory = null
            dirtyEpochs.add(acc.epochMillis)
            publishLocked()
        }
    }

    /**
     * Records a failed tile fetch with a sanitized [SliceErrorCategory].
     */
    fun onTileRequestFailed(
        epochMillis: Long,
        tileKey: String,
        category: SliceErrorCategory,
    ) {
        synchronized(lock) {
            val acc = findOrCreateAccumulatorLocked(epochMillis) ?: return
            val record = acc.tiles.getOrPut(tileKey) { MutableTileRecord(state = TileState.FAILED) }
            record.state = TileState.FAILED
            record.errorCategory = category
            dirtyEpochs.add(acc.epochMillis)
            publishLocked()
        }
    }

    /**
     * Removes an in-flight tile entry when OkHttp cancels the request (e.g. rapid pan/scrub)
     * so canceled requests never stick in LOADING or produce false IOException gaps.
     */
    fun onTileRequestCanceled(
        epochMillis: Long,
        tileKey: String,
    ) {
        synchronized(lock) {
            val resolved = resolveNearestEpochLocked(epochMillis) ?: return
            val acc = accumulators[resolved] ?: return
            val existing = acc.tiles[tileKey] ?: return
            if (existing.state == TileState.IN_FLIGHT) {
                acc.tiles.remove(tileKey)
                dirtyEpochs.add(acc.epochMillis)
                publishLocked()
            }
        }
    }

    /**
     * Clears failed tile entries for a single slice right before triggering a manual retry.
     */
    fun onSliceRetryRequested(epochMillis: Long) {
        synchronized(lock) {
            val resolved = resolveNearestEpochLocked(epochMillis) ?: return
            val acc = accumulators[resolved] ?: return
            acc.preflightUnavailableCategory = null
            val iterator = acc.tiles.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.value.state == TileState.FAILED) {
                    iterator.remove()
                }
            }
            dirtyEpochs.add(acc.epochMillis)
            publishLocked()
        }
    }

    /**
     * Clears failed tile entries for all slices currently in GAP_FAILED or PARTIAL status.
     * Returns the epoch timestamps that should be re-fetched by the caller.
     */
    fun onRetryAllGapsRequested(): List<Long> {
        synchronized(lock) {
            val retried = mutableListOf<Long>()
            val snapshot = _state.value.allSlices
            for (slice in snapshot) {
                if (slice.isGapOrPartial) {
                    val acc = accumulators[slice.epochMillis] ?: continue
                    acc.preflightUnavailableCategory = null
                    acc.tiles.entries.removeAll { it.value.state == TileState.FAILED }
                    dirtyEpochs.add(acc.epochMillis)
                    retried += slice.epochMillis
                }
            }
            if (retried.isNotEmpty()) {
                publishLocked()
            }
            return retried
        }
    }

    /**
     * Resets all collected tile telemetry (wire to "Reset Cache Stats" / "Clear Cache").
     */
    fun onResetStats() {
        synchronized(lock) {
            for (acc in accumulators.values) {
                acc.tiles.clear()
                acc.preflightUnavailableCategory = null
                acc.firstRequestStartMs = null
                acc.lastCompletionMs = null
            }
            cachedDiagnostics.clear()
            dirtyEpochs.clear()
            publishLocked()
        }
    }

    /**
     * Returns the latest configured epoch UTC millis, if any.
     */
    fun latestEpochMillis(): Long? = synchronized(lock) {
        historyEpochs.lastOrNull() ?: activeWindowEpochs.lastOrNull()
    }

    /**
     * Resolves an epoch matching the configured timeline (tolerant up to half a cadence step).
     */
    private fun findOrCreateAccumulatorLocked(epochMillis: Long): MutableSliceAccumulator? {
        val resolved = resolveNearestEpochLocked(epochMillis) ?: return null
        return accumulators.getOrPut(resolved) { MutableSliceAccumulator(resolved) }
    }

    private fun resolveNearestEpochLocked(epochMillis: Long): Long? {
        if (accumulators.containsKey(epochMillis)) return epochMillis
        if (historyEpochs.isEmpty() && activeWindowEpochs.isEmpty()) return null
        val candidates = historyEpochs.ifEmpty { activeWindowEpochs }
        val maxDriftMs = (cadenceMinutes * 60_000L) / 2L
        var best: Long? = null
        var bestDiff = Long.MAX_VALUE
        for (candidate in candidates) {
            val diff = if (candidate >= epochMillis) {
                (candidate - epochMillis).let { if (it < 0L) Long.MAX_VALUE else it }
            } else {
                (epochMillis - candidate).let { if (it < 0L) Long.MAX_VALUE else it }
            }
            if (diff < bestDiff && diff <= maxDriftMs) {
                bestDiff = diff
                best = candidate
            }
        }
        return best
    }

    private fun publishLocked() {
        val referenceLatestEpoch = historyEpochs.lastOrNull()
            ?: activeWindowEpochs.lastOrNull()
            ?: clockMillisProvider()

        val referenceChanged = referenceLatestEpoch != lastReferenceLatestEpoch
        if (referenceChanged) {
            lastReferenceLatestEpoch = referenceLatestEpoch
            cachedDiagnostics.clear()
            dirtyEpochs.clear()
        }

        fun diagnosticFor(epoch: Long): TimeSliceDiagnostic {
            val cached = cachedDiagnostics[epoch]
            if (cached != null && epoch !in dirtyEpochs) {
                return cached
            }
            val built = buildDiagnosticLocked(epoch, referenceLatestEpoch)
            cachedDiagnostics[epoch] = built
            dirtyEpochs.remove(epoch)
            return built
        }

        val historyDiagnostics = historyEpochs.map(::diagnosticFor)
        val activeDiagnostics = activeWindowEpochs.map(::diagnosticFor)

        val networkDurations = (historyDiagnostics.ifEmpty { activeDiagnostics })
            .mapNotNull { slice ->
                if (!slice.isPrimarilyCached) slice.loadDurationMs else null
            }
            .filter { it > 0L }

        val avgSeconds = if (networkDurations.isNotEmpty()) {
            (networkDurations.average() / 1000.0).toFloat()
        } else {
            val fallbackAny = (historyDiagnostics.ifEmpty { activeDiagnostics })
                .mapNotNull { it.loadDurationMs }
                .filter { it > 0L }
            if (fallbackAny.isNotEmpty()) (fallbackAny.average() / 1000.0).toFloat() else null
        }

        val activeStartLabel = activeDiagnostics.firstOrNull()?.relativeLabel ?: "-30m"

        _state.value = TimeSliceHealthUiState(
            layerTitle = layerTitle,
            cadenceMinutes = cadenceMinutes,
            statusPillLabel = statusPillLabel,
            isStale = isStale,
            activeWindowStartLabel = activeStartLabel,
            activeWindowSlices = activeDiagnostics,
            history6hSlices = historyDiagnostics,
            activePlaybackEpochMillis = activePlaybackEpochMillis,
            averageLoadSeconds = avgSeconds,
        )
    }

    private fun buildDiagnosticLocked(
        epochMillis: Long,
        referenceLatestEpoch: Long,
    ): TimeSliceDiagnostic {
        val acc = accumulators[epochMillis]
        val tiles = acc?.tiles?.values ?: emptyList()

        val totalTiles = tiles.size
        var loadedNetwork = 0
        var loadedCache = 0
        var failed = 0
        var inFlight = 0
        var dominantError: SliceErrorCategory? = acc?.preflightUnavailableCategory
        val durations = mutableListOf<Long>()

        for (t in tiles) {
            when (t.state) {
                TileState.LOADED_NETWORK -> {
                    loadedNetwork++
                    t.durationMs?.let { durations += it }
                }
                TileState.LOADED_CACHE -> {
                    loadedCache++
                    t.durationMs?.let { durations += it }
                }
                TileState.FAILED -> {
                    failed++
                    if (dominantError == null || t.errorCategory == SliceErrorCategory.RATE_LIMITED_429) {
                        dominantError = t.errorCategory
                    }
                }
                TileState.IN_FLIGHT -> inFlight++
            }
        }

        val loadedTotal = loadedNetwork + loadedCache
        val status = when {
            inFlight > 0 -> TimeSliceStatus.LOADING
            acc?.preflightUnavailableCategory != null && loadedTotal == 0 -> TimeSliceStatus.GAP_FAILED
            totalTiles == 0 -> TimeSliceStatus.QUEUED
            failed == 0 && loadedTotal >= totalTiles -> TimeSliceStatus.READY
            loadedTotal > 0 && (failed > 0 || loadedTotal < totalTiles) -> TimeSliceStatus.PARTIAL
            else -> TimeSliceStatus.GAP_FAILED
        }

        val avgDurationMs = if (durations.isNotEmpty()) {
            durations.average().roundToLong()
        } else {
            null
        }

        val utcLabelKey = epochMillis to cadenceMinutes
        val utcWindowLabel = utcLabelCache.getOrPut(utcLabelKey) {
            formatUtcWindowLabel(epochMillis, cadenceMinutes)
        }

        return TimeSliceDiagnostic(
            epochMillis = epochMillis,
            relativeLabel = formatRelativeLabel(epochMillis, referenceLatestEpoch),
            utcWindowLabel = utcWindowLabel,
            status = status,
            loadedTiles = loadedTotal,
            totalTiles = totalTiles,
            failedTiles = failed,
            inFlightTiles = inFlight,
            cachedTiles = loadedCache,
            loadDurationMs = avgDurationMs,
            errorCategory = if (status == TimeSliceStatus.READY) null else dominantError,
        )
    }

    companion object {
        private val UTC_HH_MM: DateTimeFormatter =
            DateTimeFormatter.ofPattern("HH:mm", Locale.US).withZone(ZoneOffset.UTC)

        fun formatRelativeLabel(epochMillis: Long, latestEpochMillis: Long): String {
            val diffMinutes = ((latestEpochMillis - epochMillis) / 60_000L).coerceAtLeast(0L)
            return when {
                diffMinutes == 0L -> "Now"
                diffMinutes < 60L -> "-${diffMinutes}m"
                diffMinutes % 60L == 0L -> "-${diffMinutes / 60L}h"
                else -> "-${diffMinutes / 60L}h${diffMinutes % 60L}m"
            }
        }

        fun formatUtcWindowLabel(epochMillis: Long, cadenceMinutes: Int): String {
            val start = Instant.ofEpochMilli(epochMillis)
            val end = start.plusSeconds(cadenceMinutes * 60L)
            return "${UTC_HH_MM.format(start)}–${UTC_HH_MM.format(end)} UTC"
        }

        /**
         * Utility to generate evenly spaced 5-minute UTC scan epochs ending at [latestAlignedEpochMillis].
         */
        fun generateAlignedEpochs(
            latestAlignedEpochMillis: Long,
            sliceCount: Int,
            cadenceMinutes: Int = 5,
        ): List<Long> {
            val stepMs = cadenceMinutes * 60_000L
            return List(sliceCount.coerceAtLeast(0)) { index ->
                val stepsBack = (sliceCount - 1) - index
                latestAlignedEpochMillis - (stepsBack * stepMs)
            }
        }
    }
}
