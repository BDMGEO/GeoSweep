package com.geoauto.app.temporal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeSliceHealthModelsCoverageTest {

    private fun makeSlice(
        epochMillis: Long = 1_700_000_000_000L,
        relativeLabel: String = "-5m",
        utcWindowLabel: String = "19:50–19:55 UTC",
        status: TimeSliceStatus = TimeSliceStatus.READY,
        loadedTiles: Int = 4,
        totalTiles: Int = 4,
        failedTiles: Int = 0,
        inFlightTiles: Int = 0,
        cachedTiles: Int = 0,
        loadDurationMs: Long? = null,
        errorCategory: SliceErrorCategory? = null,
    ) = TimeSliceDiagnostic(
        epochMillis = epochMillis,
        relativeLabel = relativeLabel,
        utcWindowLabel = utcWindowLabel,
        status = status,
        loadedTiles = loadedTiles,
        totalTiles = totalTiles,
        failedTiles = failedTiles,
        inFlightTiles = inFlightTiles,
        cachedTiles = cachedTiles,
        loadDurationMs = loadDurationMs,
        errorCategory = errorCategory,
    )

    @Test
    fun timeSliceStatus_allEntriesCovered() {
        assertEquals(
            listOf(
                TimeSliceStatus.READY,
                TimeSliceStatus.LOADING,
                TimeSliceStatus.PARTIAL,
                TimeSliceStatus.GAP_FAILED,
                TimeSliceStatus.QUEUED,
            ),
            TimeSliceStatus.values().toList(),
        )
        assertEquals(TimeSliceStatus.GAP_FAILED, TimeSliceStatus.valueOf("GAP_FAILED"))
    }

    @Test
    fun sliceErrorCategory_allEntriesAndDisplayLabels() {
        val expected = mapOf(
            SliceErrorCategory.IO_EXCEPTION to "IOException",
            SliceErrorCategory.TIMEOUT to "Timeout",
            SliceErrorCategory.RATE_LIMITED_429 to "HTTP 429 rate-limited",
            SliceErrorCategory.UPSTREAM_5XX to "HTTP 5xx upstream",
            SliceErrorCategory.NOT_FOUND_404 to "HTTP 404 unavailable",
            SliceErrorCategory.MISSING_SCAN to "Missing upstream scan",
            SliceErrorCategory.NETWORK_ERROR to "Network error",
        )
        assertEquals(expected.size, SliceErrorCategory.values().size)
        for ((category, label) in expected) {
            assertEquals(label, category.displayLabel)
            assertEquals(category, SliceErrorCategory.valueOf(category.name))
        }
    }

    @Test
    fun timeSliceDiagnostic_defaultsAndDataClassSemantics() {
        val minimal = TimeSliceDiagnostic(
            epochMillis = 1000L,
            relativeLabel = "Now",
            utcWindowLabel = "20:00–20:05 UTC",
            status = TimeSliceStatus.QUEUED,
            loadedTiles = 0,
            totalTiles = 8,
        )
        assertEquals(1000L, minimal.epochMillis)
        assertEquals("Now", minimal.relativeLabel)
        assertEquals("20:00–20:05 UTC", minimal.utcWindowLabel)
        assertEquals(TimeSliceStatus.QUEUED, minimal.status)
        assertEquals(0, minimal.loadedTiles)
        assertEquals(8, minimal.totalTiles)
        assertEquals(0, minimal.failedTiles)
        assertEquals(0, minimal.inFlightTiles)
        assertEquals(0, minimal.cachedTiles)
        assertNull(minimal.loadDurationMs)
        assertNull(minimal.errorCategory)

        val same = minimal.copy()
        assertEquals(minimal, same)
        assertEquals(minimal.hashCode(), same.hashCode())
        assertTrue(minimal.toString().contains("utcWindowLabel=20:00–20:05 UTC"))

        val modified = minimal.copy(
            failedTiles = 2,
            inFlightTiles = 1,
            cachedTiles = 3,
            loadDurationMs = 420L,
            errorCategory = SliceErrorCategory.TIMEOUT,
        )
        assertNotEquals(minimal, modified)
        assertEquals(2, modified.failedTiles)
        assertEquals(1, modified.inFlightTiles)
        assertEquals(3, modified.cachedTiles)
        assertEquals(420L, modified.loadDurationMs)
        assertEquals(SliceErrorCategory.TIMEOUT, modified.errorCategory)
    }

    @Test
    fun timeSliceDiagnostic_loadProgressAndPercentBranches() {
        val readyEvenZeroTotal = makeSlice(status = TimeSliceStatus.READY, loadedTiles = 0, totalTiles = 0)
        assertEquals(1f, readyEvenZeroTotal.loadProgress, 0.0001f)
        assertEquals(100, readyEvenZeroTotal.loadPercent)

        val loadingZeroTotal = makeSlice(status = TimeSliceStatus.LOADING, loadedTiles = 2, totalTiles = 0)
        assertEquals(0f, loadingZeroTotal.loadProgress, 0.0001f)
        assertEquals(0, loadingZeroTotal.loadPercent)

        val loadingNegativeTotal = makeSlice(status = TimeSliceStatus.LOADING, loadedTiles = 2, totalTiles = -5)
        assertEquals(0f, loadingNegativeTotal.loadProgress, 0.0001f)
        assertEquals(0, loadingNegativeTotal.loadPercent)

        val partial = makeSlice(status = TimeSliceStatus.PARTIAL, loadedTiles = 2, totalTiles = 3)
        assertEquals(2f / 3f, partial.loadProgress, 0.0001f)
        assertEquals(67, partial.loadPercent)

        val clampedNegativeLoaded = makeSlice(status = TimeSliceStatus.LOADING, loadedTiles = -2, totalTiles = 4)
        assertEquals(0f, clampedNegativeLoaded.loadProgress, 0.0001f)
        assertEquals(0, clampedNegativeLoaded.loadPercent)

        val clampedOverLoaded = makeSlice(status = TimeSliceStatus.LOADING, loadedTiles = 7, totalTiles = 4)
        assertEquals(1f, clampedOverLoaded.loadProgress, 0.0001f)
        assertEquals(100, clampedOverLoaded.loadPercent)
    }

    @Test
    fun timeSliceDiagnostic_isPrimarilyCachedAndIsGapOrPartial() {
        assertFalse(makeSlice(loadedTiles = 0, cachedTiles = 0).isPrimarilyCached)
        assertFalse(makeSlice(loadedTiles = 0, cachedTiles = 2).isPrimarilyCached)
        assertFalse(makeSlice(loadedTiles = 4, cachedTiles = 3).isPrimarilyCached)
        assertTrue(makeSlice(loadedTiles = 4, cachedTiles = 4).isPrimarilyCached)
        assertTrue(makeSlice(loadedTiles = 4, cachedTiles = 5).isPrimarilyCached)

        assertTrue(makeSlice(status = TimeSliceStatus.GAP_FAILED).isGapOrPartial)
        assertTrue(makeSlice(status = TimeSliceStatus.PARTIAL).isGapOrPartial)
        assertFalse(makeSlice(status = TimeSliceStatus.READY).isGapOrPartial)
        assertFalse(makeSlice(status = TimeSliceStatus.LOADING).isGapOrPartial)
        assertFalse(makeSlice(status = TimeSliceStatus.QUEUED).isGapOrPartial)
    }

    @Test
    fun timeSliceDiagnostic_missingTilesCountAndFormattedErrorDetail() {
        val explicitFailed = makeSlice(
            status = TimeSliceStatus.GAP_FAILED,
            loadedTiles = 1,
            totalTiles = 4,
            failedTiles = 2,
            errorCategory = SliceErrorCategory.UPSTREAM_5XX,
        )
        assertEquals(2, explicitFailed.missingTilesCount)
        assertEquals("HTTP 5xx upstream (2 tiles missing)", explicitFailed.formattedErrorDetail())

        val singleDerivedMissing = makeSlice(
            status = TimeSliceStatus.PARTIAL,
            loadedTiles = 3,
            totalTiles = 4,
            failedTiles = 0,
            errorCategory = SliceErrorCategory.NOT_FOUND_404,
        )
        assertEquals(1, singleDerivedMissing.missingTilesCount)
        assertEquals("HTTP 404 unavailable (1 tile missing)", singleDerivedMissing.formattedErrorDetail())

        val zeroMissingWithError = makeSlice(
            status = TimeSliceStatus.GAP_FAILED,
            loadedTiles = 4,
            totalTiles = 4,
            failedTiles = 0,
            errorCategory = SliceErrorCategory.MISSING_SCAN,
        )
        assertEquals(0, zeroMissingWithError.missingTilesCount)
        assertEquals("Missing upstream scan", zeroMissingWithError.formattedErrorDetail())

        val overLoadedNoFailed = makeSlice(
            status = TimeSliceStatus.READY,
            loadedTiles = 5,
            totalTiles = 4,
            failedTiles = 0,
            errorCategory = null,
        )
        assertEquals(0, overLoadedNoFailed.missingTilesCount)
        assertNull(overLoadedNoFailed.formattedErrorDetail())
    }

    @Test
    fun uiState_defaultsAndDataClassSemantics() {
        val state = TimeSliceHealthUiState()
        assertEquals("NEXRAD Base Reflectivity", state.layerTitle)
        assertEquals(5, state.cadenceMinutes)
        assertEquals("LIVE", state.statusPillLabel)
        assertFalse(state.isStale)
        assertEquals("-30m", state.activeWindowStartLabel)
        assertTrue(state.activeWindowSlices.isEmpty())
        assertTrue(state.history6hSlices.isEmpty())
        assertNull(state.activePlaybackEpochMillis)
        assertNull(state.averageLoadSeconds)

        assertFalse(state.hasTemporalData)
        assertTrue(state.allSlices.isEmpty())
        assertEquals(0, state.readyHistoryCount)
        assertEquals(0, state.totalGapCount)
        assertEquals(0, state.activeCoveragePercent)
        assertEquals(-1, state.activeHistoryFrameIndex)
        assertEquals(-1, state.activeWindowFrameIndex)

        val copySame = state.copy()
        assertEquals(state, copySame)
        assertEquals(state.hashCode(), copySame.hashCode())
        assertTrue(state.toString().contains("layerTitle=NEXRAD Base Reflectivity"))

        val customized = state.copy(
            layerTitle = "MRMS Echo Top",
            cadenceMinutes = 2,
            statusPillLabel = "STALE",
            isStale = true,
            activeWindowStartLabel = "-15m",
            activePlaybackEpochMillis = 999L,
            averageLoadSeconds = 1.5f,
        )
        assertNotEquals(state, customized)
        assertEquals("MRMS Echo Top", customized.layerTitle)
        assertEquals(2, customized.cadenceMinutes)
        assertEquals("STALE", customized.statusPillLabel)
        assertTrue(customized.isStale)
        assertEquals("-15m", customized.activeWindowStartLabel)
        assertEquals(999L, customized.activePlaybackEpochMillis)
        assertEquals(1.5f, customized.averageLoadSeconds!!, 0.0001f)
    }

    @Test
    fun uiState_windowAndHistoryFallbackProperties() {
        val w1 = makeSlice(epochMillis = 100L, status = TimeSliceStatus.READY)
        val w2 = makeSlice(epochMillis = 200L, status = TimeSliceStatus.PARTIAL)
        val w3 = makeSlice(epochMillis = 300L, status = TimeSliceStatus.READY)
        val windowOnly = TimeSliceHealthUiState(
            activeWindowSlices = listOf(w1, w2, w3),
            activePlaybackEpochMillis = 200L,
        )
        assertTrue(windowOnly.hasTemporalData)
        assertSame(windowOnly.activeWindowSlices, windowOnly.allSlices)
        assertEquals(2, windowOnly.readyHistoryCount)
        assertEquals(1, windowOnly.totalGapCount)
        assertEquals(67, windowOnly.activeCoveragePercent)
        assertEquals(1, windowOnly.activeHistoryFrameIndex)
        assertEquals(1, windowOnly.activeWindowFrameIndex)

        val h1 = makeSlice(epochMillis = 10L, status = TimeSliceStatus.GAP_FAILED)
        val h2 = makeSlice(epochMillis = 20L, status = TimeSliceStatus.READY)
        val historyOnly = TimeSliceHealthUiState(
            history6hSlices = listOf(h1, h2),
            activePlaybackEpochMillis = 20L,
        )
        assertTrue(historyOnly.hasTemporalData)
        assertSame(historyOnly.history6hSlices, historyOnly.allSlices)
        assertEquals(1, historyOnly.readyHistoryCount)
        assertEquals(1, historyOnly.totalGapCount)
        assertEquals(50, historyOnly.activeCoveragePercent)
        assertEquals(1, historyOnly.activeHistoryFrameIndex)
        assertEquals(-1, historyOnly.activeWindowFrameIndex)

        val bothWithMiss = TimeSliceHealthUiState(
            activeWindowSlices = listOf(w1),
            history6hSlices = listOf(h1, h2, w1),
            activePlaybackEpochMillis = 9999L,
        )
        assertTrue(bothWithMiss.hasTemporalData)
        assertSame(bothWithMiss.history6hSlices, bothWithMiss.allSlices)
        assertEquals(2, bothWithMiss.readyHistoryCount)
        assertEquals(1, bothWithMiss.totalGapCount)
        assertEquals(100, bothWithMiss.activeCoveragePercent)
        assertEquals(-1, bothWithMiss.activeHistoryFrameIndex)
        assertEquals(-1, bothWithMiss.activeWindowFrameIndex)
    }

    @Test
    fun uiState_toSanitizedDiagnosticSummary_emptyAndPopulated() {
        val emptySummary = TimeSliceHealthUiState().toSanitizedDiagnosticSummary()
        val expectedEmpty = listOf(
            "TimeSliceHealth:",
            "  layer=NEXRAD Base Reflectivity cadence=5m freshness=LIVE",
            "  activeWindowCoverage=0% readyHistory=0/0 gaps=0 avgLoad=n/a",
            "  errorCategories=none",
        ).joinToString("\n")
        assertEquals(expectedEmpty, emptySummary)

        val slices = listOf(
            makeSlice(epochMillis = 1L, status = TimeSliceStatus.READY, errorCategory = null),
            makeSlice(epochMillis = 2L, status = TimeSliceStatus.GAP_FAILED, errorCategory = SliceErrorCategory.TIMEOUT),
            makeSlice(epochMillis = 3L, status = TimeSliceStatus.PARTIAL, errorCategory = SliceErrorCategory.RATE_LIMITED_429),
            makeSlice(epochMillis = 4L, status = TimeSliceStatus.GAP_FAILED, errorCategory = SliceErrorCategory.TIMEOUT),
        )
        val populatedState = TimeSliceHealthUiState(
            layerTitle = "NEXRAD Composite",
            cadenceMinutes = 10,
            statusPillLabel = "STALE",
            isStale = true,
            activeWindowSlices = slices.takeLast(2),
            history6hSlices = slices,
            averageLoadSeconds = 1.234f,
        )
        val expectedPopulated = listOf(
            "TimeSliceHealth:",
            "  layer=NEXRAD Composite cadence=10m freshness=STALE",
            "  activeWindowCoverage=0% readyHistory=1/4 gaps=3 avgLoad=1.23s",
            "  errorCategories=Timeout=2, HTTP 429 rate-limited=1",
        ).joinToString("\n")
        assertEquals(expectedPopulated, populatedState.toSanitizedDiagnosticSummary())
    }
}
