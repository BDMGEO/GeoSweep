package com.geoauto.app.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class OgcAndTimelineRegressionTest {
    @Test
    fun ogcTileCoordinatesKeepRowBeforeColumn() {
        assertEquals(
            "https://example.test/tiles/WebMercatorQuad/{z}/{y}/{x}",
            OgcCoordinateFormatter.normalizeTileTemplate(
                "https://example.test/tiles/{tileMatrixSetId}/{tileMatrix}/{tileRow}/{tileCol}"
            )
        )
    }

    @Test
    fun edrPointUsesLongitudeThenLatitude() {
        assertEquals(
            "POINT(-122.1234 47.9876)",
            OgcCoordinateFormatter.formatCrs84Point(-122.1234, 47.9876)
        )
    }

    @Test
    fun sixHourTimelineProgressIsLinearAndClamped() {
        val end = Instant.parse("2026-12-05T18:00:00Z")
        val start = SixHourTimeline.sixHoursBefore(end)
        assertEquals(0.0f, SixHourTimeline.progressFraction(start, start, end), 0.0001f)
        assertEquals(
            0.5f,
            SixHourTimeline.progressFraction(start.plusSeconds(3 * 60 * 60), start, end),
            0.0001f
        )
        assertEquals(1.0f, SixHourTimeline.progressFraction(end, start, end), 0.0001f)
        assertEquals(
            0.0f,
            SixHourTimeline.progressFraction(start.minusSeconds(1), start, end),
            0.0001f
        )
        assertEquals(
            1.0f,
            SixHourTimeline.progressFraction(end.plusSeconds(1), start, end),
            0.0001f
        )
    }
}
