package com.geoauto.app.temporal

import kotlin.math.roundToInt

/**
 * Health state of an individual radar/OGC temporal scan slice.
 */
enum class TimeSliceStatus {
    READY,
    LOADING,
    PARTIAL,
    GAP_FAILED,
    QUEUED,
}

/**
 * Sanitized error categories safe for UI display and diagnostics export.
 * Never store raw OGC endpoint URLs, query parameters, or credentials.
 */
enum class SliceErrorCategory(val displayLabel: String) {
    IO_EXCEPTION("IOException"),
    TIMEOUT("Timeout"),
    RATE_LIMITED_429("HTTP 429 rate-limited"),
    UPSTREAM_5XX("HTTP 5xx upstream"),
    NOT_FOUND_404("HTTP 404 unavailable"),
    MISSING_SCAN("Missing upstream scan"),
    NETWORK_ERROR("Network error"),
}

/**
 * Immutable diagnostic snapshot for one temporal slice (e.g., a 5-minute NEXRAD scan).
 */
data class TimeSliceDiagnostic(
    val epochMillis: Long,
    val relativeLabel: String,         // e.g. "-30m", "-10m", "Now"
    val utcWindowLabel: String,        // e.g. "19:45–19:50 UTC"
    val status: TimeSliceStatus,
    val loadedTiles: Int,
    val totalTiles: Int,
    val failedTiles: Int = 0,
    val inFlightTiles: Int = 0,
    val cachedTiles: Int = 0,
    val loadDurationMs: Long? = null,
    val errorCategory: SliceErrorCategory? = null,
) {
    val loadProgress: Float
        get() = when {
            status == TimeSliceStatus.READY -> 1f
            totalTiles <= 0 -> 0f
            else -> (loadedTiles.toFloat() / totalTiles.toFloat()).coerceIn(0f, 1f)
        }

    val loadPercent: Int
        get() = (loadProgress * 100f).roundToInt()

    val isPrimarilyCached: Boolean
        get() = loadedTiles > 0 && cachedTiles >= loadedTiles

    val isGapOrPartial: Boolean
        get() = status == TimeSliceStatus.GAP_FAILED || status == TimeSliceStatus.PARTIAL

    val missingTilesCount: Int
        get() = when {
            failedTiles > 0 -> failedTiles
            totalTiles > loadedTiles -> (totalTiles - loadedTiles).coerceAtLeast(0)
            else -> 0
        }

    fun formattedErrorDetail(): String? {
        val category = errorCategory ?: return null
        val missing = missingTilesCount
        return if (missing > 0) {
            val noun = if (missing == 1) "tile" else "tiles"
            "${category.displayLabel} ($missing $noun missing)"
        } else {
            category.displayLabel
        }
    }
}

/**
 * Top-level UI state rendered by TimeSliceHealthCard inside DiagnosticsSheet.
 */
data class TimeSliceHealthUiState(
    val layerTitle: String = "NEXRAD Base Reflectivity",
    val cadenceMinutes: Int = 5,
    val statusPillLabel: String = "LIVE",
    val isStale: Boolean = false,
    val activeWindowStartLabel: String = "-30m",
    val activeWindowSlices: List<TimeSliceDiagnostic> = emptyList(),
    val history6hSlices: List<TimeSliceDiagnostic> = emptyList(),
    val activePlaybackEpochMillis: Long? = null,
    val averageLoadSeconds: Float? = null,
) {
    val hasTemporalData: Boolean
        get() = history6hSlices.isNotEmpty() || activeWindowSlices.isNotEmpty()

    val allSlices: List<TimeSliceDiagnostic>
        get() = history6hSlices.ifEmpty { activeWindowSlices }

    val readyHistoryCount: Int
        get() = allSlices.count { it.status == TimeSliceStatus.READY }

    val totalGapCount: Int
        get() = allSlices.count { it.isGapOrPartial }

    val activeCoveragePercent: Int
        get() {
            val scope = activeWindowSlices.ifEmpty { history6hSlices }
            if (scope.isEmpty()) return 0
            val ready = scope.count { it.status == TimeSliceStatus.READY }
            return ((ready.toFloat() / scope.size.toFloat()) * 100f).roundToInt()
        }

    val activeHistoryFrameIndex: Int
        get() {
            val target = activePlaybackEpochMillis ?: return -1
            return allSlices.indexOfFirst { it.epochMillis == target }
        }

    val activeWindowFrameIndex: Int
        get() {
            val target = activePlaybackEpochMillis ?: return -1
            return activeWindowSlices.indexOfFirst { it.epochMillis == target }
        }

    /**
     * Produces a secret-free, single-block summary safe for "Copy Sanitized Diagnostics".
     */
    fun toSanitizedDiagnosticSummary(): String {
        val avgText = averageLoadSeconds?.let { String.format(java.util.Locale.US, "%.2fs", it) } ?: "n/a"
        val errorHistogram = allSlices.asSequence()
            .mapNotNull { it.errorCategory?.displayLabel }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .joinToString(", ") { "${it.key}=${it.value}" }
            .ifEmpty { "none" }

        return buildString {
            appendLine("TimeSliceHealth:")
            appendLine("  layer=$layerTitle cadence=${cadenceMinutes}m freshness=$statusPillLabel")
            appendLine("  activeWindowCoverage=${activeCoveragePercent}% readyHistory=$readyHistoryCount/${allSlices.size} gaps=$totalGapCount avgLoad=$avgText")
            append("  errorCategories=$errorHistogram")
        }
    }
}
