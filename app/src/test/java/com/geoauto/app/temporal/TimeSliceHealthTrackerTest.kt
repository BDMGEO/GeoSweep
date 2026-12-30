package com.geoauto.app.temporal

import com.geoauto.app.ui.diagnostics.mapXToSliceIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class TimeSliceHealthTrackerTest {

    private val baseLatestEpoch = 1_766_865_000_000L // aligned 5-minute UTC boundary

    @Test
    fun configureTimeline_populates72HistoryAnd7ActiveSlicesAsQueued() {
        val tracker = TimeSliceHealthTracker(clockMillisProvider = { baseLatestEpoch })
        val history = TimeSliceHealthTracker.generateAlignedEpochs(baseLatestEpoch, sliceCount = 72)
        val active = history.takeLast(7)

        tracker.configureTimeline(
            layerTitle = "NEXRAD Base Reflectivity",
            cadenceMinutes = 5,
            history6hEpochsUtc = history,
            activeWindowEpochsUtc = active,
            activePlaybackEpochUtc = active.last(),
        )

        val ui = tracker.state.value
        assertEquals(72, ui.history6hSlices.size)
        assertEquals(7, ui.activeWindowSlices.size)
        assertEquals(0, ui.activeCoveragePercent)
        assertEquals(0, ui.readyHistoryCount)
        assertEquals(0, ui.totalGapCount)
        assertTrue(ui.history6hSlices.all { it.status == TimeSliceStatus.QUEUED })
        assertEquals("-30m", ui.activeWindowStartLabel)
        assertEquals(71, ui.activeHistoryFrameIndex)
        assertEquals(6, ui.activeWindowFrameIndex)
    }

    @Test
    fun tileLifecycle_transitionsQueuedToLoadingToReadyWithoutDoubleCounting() {
        val tracker = TimeSliceHealthTracker(clockMillisProvider = { baseLatestEpoch })
        val epochs = TimeSliceHealthTracker.generateAlignedEpochs(baseLatestEpoch, sliceCount = 7)
        val target = epochs[4] // -10m

        tracker.configureTimeline(
            layerTitle = "NEXRAD Base Reflectivity",
            cadenceMinutes = 5,
            history6hEpochsUtc = epochs,
            activeWindowEpochsUtc = epochs,
        )

        tracker.onTileRequestStarted(target, "6/18/24")
        tracker.onTileRequestStarted(target, "6/18/25")

        var slice = tracker.state.value.history6hSlices[4]
        assertEquals(TimeSliceStatus.LOADING, slice.status)
        assertEquals(0, slice.loadedTiles)
        assertEquals(2, slice.totalTiles)
        assertEquals(2, slice.inFlightTiles)

        tracker.onTileRequestSucceeded(target, "6/18/24", durationMs = 400L, fromCache = false)
        slice = tracker.state.value.history6hSlices[4]
        assertEquals(TimeSliceStatus.LOADING, slice.status)
        assertEquals(1, slice.loadedTiles)
        assertEquals(0.5f, slice.loadProgress, 0.001f)

        tracker.onTileRequestSucceeded(target, "6/18/25", durationMs = 600L, fromCache = false)
        // Duplicate completion for same tileKey must not push loadedTiles past totalTiles
        tracker.onTileRequestSucceeded(target, "6/18/25", durationMs = 600L, fromCache = false)

        slice = tracker.state.value.history6hSlices[4]
        assertEquals(TimeSliceStatus.READY, slice.status)
        assertEquals(2, slice.loadedTiles)
        assertEquals(2, slice.totalTiles)
        assertEquals(500L, slice.loadDurationMs)
        assertNull(slice.errorCategory)
        assertEquals(0.5f, tracker.state.value.averageLoadSeconds ?: 0f, 0.01f)
    }

    @Test
    fun partialAndFullFailures_reportGapsAndSanitizedErrorCategories() {
        val tracker = TimeSliceHealthTracker(clockMillisProvider = { baseLatestEpoch })
        val epochs = TimeSliceHealthTracker.generateAlignedEpochs(baseLatestEpoch, sliceCount = 7)
        val partialEpoch = epochs[5] // -5m
        val failedEpoch = epochs[4]  // -10m

        tracker.configureTimeline(
            layerTitle = "NEXRAD Base Reflectivity",
            cadenceMinutes = 5,
            history6hEpochsUtc = epochs,
            activeWindowEpochsUtc = epochs,
        )

        // Partial: 2 loaded, 1 IOException
        tracker.onTileRequestStarted(partialEpoch, "6/18/24")
        tracker.onTileRequestStarted(partialEpoch, "6/18/25")
        tracker.onTileRequestStarted(partialEpoch, "6/19/24")
        tracker.onTileRequestSucceeded(partialEpoch, "6/18/24", 300L, fromCache = false)
        tracker.onTileRequestSucceeded(partialEpoch, "6/18/25", 350L, fromCache = false)
        tracker.onTileRequestFailed(partialEpoch, "6/19/24", SliceErrorCategory.IO_EXCEPTION)

        // Full failure via preflight
        tracker.onSlicePreflightUnavailable(failedEpoch, SliceErrorCategory.MISSING_SCAN)

        val ui = tracker.state.value
        assertEquals(2, ui.totalGapCount)
        assertEquals(TimeSliceStatus.PARTIAL, ui.history6hSlices[5].status)
        assertEquals("IOException (1 tile missing)", ui.history6hSlices[5].formattedErrorDetail())
        assertEquals(TimeSliceStatus.GAP_FAILED, ui.history6hSlices[4].status)
        assertEquals("Missing upstream scan", ui.history6hSlices[4].formattedErrorDetail())

        // Scheduling a retry cannot make an unmounted or failed frame healthy.
        val retried = tracker.gapEpochs()
        assertEquals(listOf(failedEpoch, partialEpoch), retried)
        assertEquals(ui, tracker.state.value)
        tracker.onTileRequestStarted(partialEpoch, "6/19/24")
        assertEquals(TimeSliceStatus.LOADING, tracker.state.value.history6hSlices[5].status)
        tracker.onTileRequestCanceled(partialEpoch, "6/19/24")
        assertEquals(TimeSliceStatus.PARTIAL, tracker.state.value.history6hSlices[5].status)
        assertEquals(3, tracker.state.value.history6hSlices[5].totalTiles)
        tracker.onTileRequestStarted(partialEpoch, "6/19/24")
        tracker.onTileRequestSucceeded(partialEpoch, "6/19/24", 150L, false)
        assertEquals(listOf(failedEpoch), tracker.gapEpochs())
        assertEquals(TimeSliceStatus.READY, tracker.state.value.history6hSlices[5].status)
        assertEquals(TimeSliceStatus.GAP_FAILED, tracker.state.value.history6hSlices[4].status)
    }

    @Test
    fun sanitizedDiagnosticSummary_containsMetricsAndNeverLeaksUrlsOrTokens() {
        val tracker = TimeSliceHealthTracker(clockMillisProvider = { baseLatestEpoch })
        val epochs = TimeSliceHealthTracker.generateAlignedEpochs(baseLatestEpoch, sliceCount = 4)
        tracker.configureTimeline("NEXRAD Base Reflectivity", 5, epochs, epochs)
        tracker.updateFreshness("STALE -6m", isStale = true)
        tracker.onTileRequestFailed(epochs[2], "6/18/24", SliceErrorCategory.RATE_LIMITED_429)

        val summary = tracker.state.value.toSanitizedDiagnosticSummary()
        assertTrue(summary.contains("NEXRAD Base Reflectivity"))
        assertTrue(summary.contains("STALE -6m"))
        assertTrue(summary.contains("HTTP 429 rate-limited=1"))
        assertFalse(summary.contains("http://"))
        assertFalse(summary.contains("https://"))
        assertFalse(summary.contains("Bearer"))
    }

    @Test
    fun tileUrlMatcher_parsesWmsGetMapIemRelativeIsoAndCompactTimestamps() {
        val matcher = TimeSliceTileUrlMatcher(latestScanEpochProvider = { baseLatestEpoch })

        // WMS 1.1.1 GetMap (actual GeoSweep IEM radar URL format)
        val wmsTile = matcher.match(
            "https://mesonet.agron.iastate.edu/cgi-bin/wms/nexrad/n0q-t.cgi?SERVICE=WMS&VERSION=1.1.1&REQUEST=GetMap&FORMAT=image/png&TRANSPARENT=true&LAYERS=nexrad-n0q-wmst&SRS=EPSG:3857&BBOX=-9800000,4700000,-9700000,4800000&WIDTH=256&HEIGHT=256&TIME=2026-12-27T19:45:00Z"
        )
        assertNotNull(wmsTile)
        assertEquals(Instant.parse("2026-12-27T19:45:00Z").toEpochMilli(), wmsTile!!.epochMillis)
        assertEquals("wms:-9800000,4700000,-9700000,4800000", wmsTile.tileKey)

        // WMS 32x32 preflight probes are skipped so they don't mix with 256x256 viewport tiles
        val wmsProbe = matcher.match(
            "https://mesonet.agron.iastate.edu/cgi-bin/wms/nexrad/n0q-t.cgi?SERVICE=WMS&VERSION=1.1.1&REQUEST=GetMap&BBOX=-9800000,4700000,-9700000,4800000&WIDTH=32&HEIGHT=32&TIME=2026-12-27T19:45:00Z"
        )
        assertNull(wmsProbe)

        val iemOffset = matcher.match(
            "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913-m15m/6/18/24.png"
        )
        assertNotNull(iemOffset)
        assertEquals(baseLatestEpoch - 15 * 60_000L, iemOffset!!.epochMillis)
        assertEquals("6/18/24", iemOffset.tileKey)

        val iemLive = matcher.match(
            "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913/7/36/48.png"
        )
        assertNotNull(iemLive)
        assertEquals(baseLatestEpoch, iemLive!!.epochMillis)
        assertEquals("7/36/48", iemLive.tileKey)

        val iso = matcher.match(
            "https://ogc.example.org/collections/radar/tiles/WebMercatorQuad/6/18/24.png?time=2026-12-27T19:45:00Z"
        )
        assertNotNull(iso)
        assertEquals("6/18/24", iso!!.tileKey)

        val encodedDatetime = matcher.match(
            "https://ogc.example.org/collections/radar/tiles/WebMercatorQuad/6/18/24.png?datetime=2026-12-27T19%3A45%3A00Z&f=png"
        )
        assertNotNull(encodedDatetime)
        assertEquals(Instant.parse("2026-12-27T19:45:00Z").toEpochMilli(), encodedDatetime!!.epochMillis)
        assertEquals("6/18/24", encodedDatetime.tileKey)

        val basemap = matcher.match("https://tiles.openfreemap.org/planet/2026/6/18/24.pbf")
        assertNull(basemap)
    }

    @Test
    fun canceledInFlightTile_isRemovedWithoutCreatingFalseGap() {
        val tracker = TimeSliceHealthTracker(clockMillisProvider = { baseLatestEpoch })
        val epochs = TimeSliceHealthTracker.generateAlignedEpochs(baseLatestEpoch, sliceCount = 4)
        val target = epochs.last()

        tracker.configureTimeline("NEXRAD Base Reflectivity", 5, epochs, epochs)
        tracker.onTileRequestStarted(target, "wms:1,2,3,4")
        assertEquals(TimeSliceStatus.LOADING, tracker.state.value.history6hSlices.last().status)

        tracker.onTileRequestCanceled(target, "wms:1,2,3,4")
        val slice = tracker.state.value.history6hSlices.last()
        assertEquals(TimeSliceStatus.QUEUED, slice.status)
        assertEquals(0, slice.totalTiles)
        assertEquals(0, tracker.state.value.totalGapCount)
        assertNull(slice.errorCategory)
    }

    @Test
    fun mapXToSliceIndex_clampsOutOfBoundsAndMapsProportionally() {
        assertEquals(0, mapXToSliceIndex(-10f, 360f, 72))
        assertEquals(0, mapXToSliceIndex(0f, 360f, 72))
        assertEquals(36, mapXToSliceIndex(180f, 360f, 72))
        assertEquals(71, mapXToSliceIndex(360f, 360f, 72))
        assertEquals(71, mapXToSliceIndex(999f, 360f, 72))
        assertEquals(0, mapXToSliceIndex(50f, 0f, 72))
    }

    @Test
    fun configureTimeline_coercesCadenceBeforeCheckingLayerChanged() {
        val tracker = TimeSliceHealthTracker(clockMillisProvider = { baseLatestEpoch })
        val epochs = TimeSliceHealthTracker.generateAlignedEpochs(baseLatestEpoch, sliceCount = 3, cadenceMinutes = 1)
        val target = epochs.last()

        tracker.configureTimeline("NEXRAD Base Reflectivity", cadenceMinutes = 1, epochs, epochs)
        tracker.onTileRequestStarted(target, "6/18/24")
        tracker.onTileRequestSucceeded(target, "6/18/24", durationMs = 250L, fromCache = false)
        assertEquals(TimeSliceStatus.READY, tracker.state.value.history6hSlices.last().status)

        // Passing cadenceMinutes = 0 coerces to 1 and must not wipe existing accumulators
        tracker.configureTimeline("NEXRAD Base Reflectivity", cadenceMinutes = 0, epochs, epochs)
        val slice = tracker.state.value.history6hSlices.last()
        assertEquals(1, tracker.state.value.cadenceMinutes)
        assertEquals(TimeSliceStatus.READY, slice.status)
        assertEquals(1, slice.loadedTiles)
        assertEquals(250L, slice.loadDurationMs)
    }

    @Test
    fun resolveNearestEpoch_doesNotOverflowLongDifference() {
        val tracker = TimeSliceHealthTracker(clockMillisProvider = { baseLatestEpoch })
        val epochs = TimeSliceHealthTracker.generateAlignedEpochs(baseLatestEpoch, sliceCount = 3, cadenceMinutes = 5)
        tracker.configureTimeline("NEXRAD Base Reflectivity", cadenceMinutes = 5, epochs, epochs)

        // |baseLatestEpoch - Long.MIN_VALUE| overflows signed Long and must not match any epoch
        tracker.onTileRequestStarted(Long.MIN_VALUE, "overflow/1")
        tracker.onTileRequestSucceeded(Long.MIN_VALUE, "overflow/1", durationMs = 100L, fromCache = false)

        assertTrue(tracker.state.value.history6hSlices.all { it.totalTiles == 0 })
        assertTrue(tracker.state.value.history6hSlices.all { it.status == TimeSliceStatus.QUEUED })
    }
}
