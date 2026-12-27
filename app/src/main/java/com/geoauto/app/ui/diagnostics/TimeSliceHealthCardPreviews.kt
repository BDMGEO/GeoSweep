package com.geoauto.app.ui.diagnostics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.geoauto.app.temporal.SliceErrorCategory
import com.geoauto.app.temporal.TimeSliceDiagnostic
import com.geoauto.app.temporal.TimeSliceHealthTracker
import com.geoauto.app.temporal.TimeSliceHealthUiState
import com.geoauto.app.temporal.TimeSliceStatus

private fun sampleStaleWithGapsState(): TimeSliceHealthUiState {
    val latestEpoch = 1_766_865_000_000L // 2025-12-27 19:50 UTC aligned
    val epochs = TimeSliceHealthTracker.generateAlignedEpochs(latestEpoch, sliceCount = 72)

    val history = epochs.mapIndexed { idx, epoch ->
        val rel = TimeSliceHealthTracker.formatRelativeLabel(epoch, latestEpoch)
        val utc = TimeSliceHealthTracker.formatUtcWindowLabel(epoch, 5)
        when {
            idx == 69 -> TimeSliceDiagnostic(
                epochMillis = epoch,
                relativeLabel = rel,
                utcWindowLabel = utc,
                status = TimeSliceStatus.GAP_FAILED,
                loadedTiles = 14,
                totalTiles = 18,
                failedTiles = 4,
                loadDurationMs = 560L,
                errorCategory = SliceErrorCategory.IO_EXCEPTION,
            )
            idx == 70 -> TimeSliceDiagnostic(
                epochMillis = epoch,
                relativeLabel = rel,
                utcWindowLabel = utc,
                status = TimeSliceStatus.PARTIAL,
                loadedTiles = 13,
                totalTiles = 18,
                failedTiles = 5,
                loadDurationMs = 640L,
                errorCategory = SliceErrorCategory.RATE_LIMITED_429,
            )
            idx == 71 -> TimeSliceDiagnostic(
                epochMillis = epoch,
                relativeLabel = rel,
                utcWindowLabel = utc,
                status = TimeSliceStatus.LOADING,
                loadedTiles = 5,
                totalTiles = 18,
                inFlightTiles = 13,
                loadDurationMs = 280L,
            )
            idx in listOf(34, 46, 48, 49) -> TimeSliceDiagnostic(
                epochMillis = epoch,
                relativeLabel = rel,
                utcWindowLabel = utc,
                status = TimeSliceStatus.GAP_FAILED,
                loadedTiles = 0,
                totalTiles = 18,
                failedTiles = 18,
                errorCategory = SliceErrorCategory.MISSING_SCAN,
            )
            idx in listOf(55, 63) -> TimeSliceDiagnostic(
                epochMillis = epoch,
                relativeLabel = rel,
                utcWindowLabel = utc,
                status = TimeSliceStatus.PARTIAL,
                loadedTiles = 12,
                totalTiles = 18,
                failedTiles = 6,
                loadDurationMs = 490L,
                errorCategory = SliceErrorCategory.TIMEOUT,
            )
            else -> TimeSliceDiagnostic(
                epochMillis = epoch,
                relativeLabel = rel,
                utcWindowLabel = utc,
                status = TimeSliceStatus.READY,
                loadedTiles = 18,
                totalTiles = 18,
                cachedTiles = if (idx < 60) 18 else 0,
                loadDurationMs = 420L,
            )
        }
    }

    return TimeSliceHealthUiState(
        layerTitle = "NEXRAD Base Reflectivity",
        cadenceMinutes = 5,
        statusPillLabel = "STALE -6m",
        isStale = true,
        activeWindowStartLabel = "-30m",
        activeWindowSlices = history.takeLast(7),
        history6hSlices = history,
        activePlaybackEpochMillis = epochs[68],
        averageLoadSeconds = 0.42f,
    )
}

@Preview(name = "Night HUD — Stale With Gaps", showBackground = true, widthDp = 390)
@Composable
private fun PreviewTimeSliceHealthNight() {
    MaterialTheme {
        Box(
            modifier = Modifier
                .background(Color(0xFF090F1A))
                .padding(16.dp),
        ) {
            TimeSliceHealthCard(
                state = sampleStaleWithGapsState(),
                onRetrySlice = {},
                onRetryAllGaps = {},
                isDarkHud = true,
            )
        }
    }
}

@Preview(name = "Daylight — High Contrast", showBackground = true, widthDp = 390)
@Composable
private fun PreviewTimeSliceHealthDaylight() {
    MaterialTheme {
        Box(
            modifier = Modifier
                .background(Color(0xFFF8FAFC))
                .padding(16.dp),
        ) {
            TimeSliceHealthCard(
                state = sampleStaleWithGapsState(),
                onRetrySlice = {},
                onRetryAllGaps = {},
                isDarkHud = false,
            )
        }
    }
}

@Preview(name = "Night HUD — 2.0x Font Scale", showBackground = true, widthDp = 390, fontScale = 2.0f)
@Composable
private fun PreviewTimeSliceHealthLargeFont() {
    MaterialTheme {
        Box(
            modifier = Modifier
                .background(Color(0xFF090F1A))
                .padding(16.dp),
        ) {
            TimeSliceHealthCard(
                state = sampleStaleWithGapsState(),
                onRetrySlice = {},
                onRetryAllGaps = {},
                isDarkHud = true,
            )
        }
    }
}
