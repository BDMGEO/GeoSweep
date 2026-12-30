package com.geoauto.app.temporal

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
    private val publicationScope: CoroutineScope? = null,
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
    private var publicationPending = false
    private val durations = SliceDurationAverage()

    // Batch routine traffic only. Failures, resets and timeline changes publish immediately.
    private fun schedulePublicationLocked() {
        val scope = publicationScope ?: return publishLocked()
        if (publicationPending) return
        publicationPending = true
        scope.launch {
            delay(50)
            synchronized(lock) {
                publicationPending = false
                if (dirtyEpochs.isNotEmpty()) publishLocked()
            }
        }
    }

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
    ) = configureTimeline(
        TimelinePlan.fromEpochs(layerTitle, cadenceMinutes, history6hEpochsUtc, activeWindowEpochsUtc),
        activePlaybackEpochUtc,
    )

    internal fun configureTimeline(plan: TimelinePlan, activePlaybackEpochUtc: Long?) {
        synchronized(lock) {
            val safeCadence = plan.cadenceMinutes
            val layerChanged = layerTitle != plan.title || cadenceMinutes != safeCadence
            layerTitle = plan.title
            cadenceMinutes = safeCadence
            historyEpochs = plan.history
            activeWindowEpochs = plan.active
            this.activePlaybackEpochMillis = activePlaybackEpochUtc

            if (layerChanged) {
                accumulators.clear()
                cachedDiagnostics.clear()
                dirtyEpochs.clear()
            }

            durations.reset(historyEpochs.ifEmpty { activeWindowEpochs })
            cachedDiagnostics.values.forEach(durations::update)
            val retained = (this.historyEpochs + this.activeWindowEpochs).toHashSet()
            utcLabelCache.keys.removeAll { it.first !in retained || it.second != safeCadence }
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
            _state.value = _state.value.copy(statusPillLabel = statusPillLabel, isStale = isStale)
        }
    }

    /**
     * Updates the active playback marker dot shown beneath the time-slice strips.
     */
    fun updateActivePlaybackFrame(epochMillis: Long?) {
        synchronized(lock) {
            if (this.activePlaybackEpochMillis == epochMillis) return
            this.activePlaybackEpochMillis = epochMillis
            _state.value = _state.value.copy(activePlaybackEpochMillis = epochMillis)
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
            schedulePublicationLocked()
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
            schedulePublicationLocked()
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
                schedulePublicationLocked()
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
        val candidates = historyEpochs.ifEmpty { activeWindowEpochs }
        val index = candidates.binarySearch(epochMillis)
        if (index >= 0) return candidates[index]
        val insertion = index.inv()
        val earlier = candidates.getOrNull(insertion - 1)
        val later = candidates.getOrNull(insertion)
        val maxDriftMs = (cadenceMinutes * 60_000L) / 2L
        // Sorted neighbors make negative differences possible only on Long overflow.
        val before = earlier?.let { epochMillis - it }?.takeIf { it in 0L..maxDriftMs }
        val after = later?.let { it - epochMillis }?.takeIf { it in 0L..maxDriftMs }
        return when {
            before != null && (after == null || before <= after) -> earlier
            after != null -> later
            else -> null
        }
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
            durations.update(built)
            cachedDiagnostics[epoch] = built
            dirtyEpochs.remove(epoch)
            return built
        }

        val historyDiagnostics = historyEpochs.map(::diagnosticFor)
        val activeDiagnostics = activeWindowEpochs.map(::diagnosticFor)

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
            averageLoadSeconds = durations.seconds,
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
        var durationTotal = 0.0
        var durationCount = 0

        for (t in tiles) {
            when (t.state) {
                TileState.LOADED_NETWORK -> {
                    loadedNetwork++
                    t.durationMs?.let { durationTotal += it; durationCount++ }
                }
                TileState.LOADED_CACHE -> {
                    loadedCache++
                    t.durationMs?.let { durationTotal += it; durationCount++ }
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

        val avgDurationMs = if (durationCount > 0) {
            (durationTotal / durationCount).roundToLong()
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
        private val UTC_HH_MM: DateTimeFormatter = com.geoauto.app.format.Formatters.UTC_HH_MM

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
        ): List<Long> = TimelinePlan.alignedEpochs(latestAlignedEpochMillis, sliceCount, cadenceMinutes)
    }
}
