package com.geoauto.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.geoauto.app.temporal.TemporalTileUrlBuilder
import java.time.Duration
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

    @Test
    fun staleLagUsesAnInclusiveTenMinuteThreshold() {
        val latest = Instant.parse("2026-12-05T17:50:00Z")
        val threshold = Duration.ofMinutes(10)

        assertTrue(SixHourTimeline.isLive(latest, latest.plusSeconds(600), threshold))
        assertFalse(SixHourTimeline.isLive(latest, latest.plusSeconds(601), threshold))
        assertFalse(SixHourTimeline.isLive(null, latest.plusSeconds(601), threshold))
    }

    @Test
    fun temporalTileUrlUsesIsoDatetimeAndKeepsOgcPlaceholderOrder() {
        val timestamp = Instant.parse("2026-12-05T17:47:12Z")

        val url = TemporalTileUrlBuilder.build(
            "https://example.test/tiles/{z}/{y}/{x}?datetime=old&f=json",
            timestamp
        )

        assertEquals(
            "https://example.test/tiles/{z}/{y}/{x}?datetime=2026-12-05T17%3A47%3A12Z&f=png",
            url
        )
    }
}
