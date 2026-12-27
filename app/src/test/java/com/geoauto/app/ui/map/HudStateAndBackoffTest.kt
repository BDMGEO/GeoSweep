package com.geoauto.app.ui.map

import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.map.RangeRingGeometryBuilder
import com.geoauto.app.ogc.FairUseBackoffInterceptor
import com.geoauto.app.temporal.StaleDataPolicy
import com.geoauto.app.ui.components.RadarFreshnessStatus
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class HudStateAndBackoffTest {

    @Test
    fun fairUseBackoffPublishesCooldownStateFlowAndExpiresCleanly() {
        var nowMs = 1_700_000_000_000L
        val interceptor = FairUseBackoffInterceptor(clockEpochMs = { nowMs }, clockElapsedMs = { nowMs })
        assertNull(interceptor.activeCooldown.value)
        assertNull(interceptor.remainingCooldownSeconds())

        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(429)
                    .message("Too Many Requests")
                    .header("Retry-After", "45")
                    .body("rate limited".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        client.newCall(Request.Builder().url("https://api.example.test/tiles/0/0/0").build()).execute().close()

        val active = interceptor.activeCooldown.value
        assertNotNull(active)
        assertEquals("api.example.test", active!!.host)
        assertEquals(45, interceptor.remainingCooldownSeconds())

        nowMs += 46_000L
        assertNull(interceptor.remainingCooldownSeconds())
        assertNull(interceptor.activeCooldown.value)
    }

    @Test
    fun rangeRingsSupportBothImperialAndMetricUnitsWithSameGeodesicRadii() {
        val imperial = RangeRingGeometryBuilder.ringsFor(MeasurementSystem.IMPERIAL)
        val metric = RangeRingGeometryBuilder.ringsFor(MeasurementSystem.METRIC)

        assertEquals(listOf("1 mi", "2.5 mi", "5 mi"), imperial.map { it.label })
        assertEquals(listOf("1.6 km", "4.0 km", "8.0 km"), metric.map { it.label })
        assertEquals(imperial.map { it.miles }, metric.map { it.miles })
        assertEquals(imperial.map { it.dashPattern }, metric.map { it.dashPattern })
    }

    @Test
    fun staleDataPolicyTransitionsLiveToStaleAtTenMinutes() {
        val now = Instant.parse("2026-12-07T02:00:00Z")
        val freshTs = Instant.parse("2026-12-07T01:55:00Z")
        val staleTs = Instant.parse("2026-12-07T01:50:00Z")

        val freshStatus = if (StaleDataPolicy.isStale(freshTs, deviceNow = now)) {
            RadarFreshnessStatus.STALE
        } else {
            RadarFreshnessStatus.LIVE
        }
        val staleStatus = if (StaleDataPolicy.isStale(staleTs, deviceNow = now)) {
            RadarFreshnessStatus.STALE
        } else {
            RadarFreshnessStatus.LIVE
        }

        assertEquals(RadarFreshnessStatus.LIVE, freshStatus)
        assertEquals(RadarFreshnessStatus.STALE, staleStatus)
        assertTrue(StaleDataPolicy.ageDuration(staleTs, deviceNow = now).toMinutes() == 10L)
    }

    @Test
    fun staleLabelUsesLatestImageAgeAndDoesNotChangeAcrossPlaybackFrames() {
        val now = Instant.parse("2026-12-07T02:00:00Z")
        val latestTs = Instant.parse("2026-12-07T01:25:00Z") // 35m ago
        val olderFrameTs = Instant.parse("2026-12-07T00:15:00Z") // 105m ago

        val onLatest = resolveHudFreshness(
            isOffline = false,
            hasMissingLatestData = false,
            activeFrameTs = latestTs,
            latestFrameTs = latestTs,
            serverClockOffsetMs = 0L,
            now = now,
            formatTime = { it.toString() },
        )
        val onOlderFrame = resolveHudFreshness(
            isOffline = false,
            hasMissingLatestData = false,
            activeFrameTs = olderFrameTs,
            latestFrameTs = latestTs,
            serverClockOffsetMs = 0L,
            now = now,
            formatTime = { it.toString() },
        )

        assertEquals(RadarFreshnessStatus.STALE, onLatest.status)
        assertEquals("-35m", onLatest.timestampLabel)
        assertEquals(RadarFreshnessStatus.STALE, onOlderFrame.status)
        assertEquals("-35m", onOlderFrame.timestampLabel)
    }

    @Test
    fun staleMissingLatestDataReportsMinutesAgoForLastAvailableImage() {
        val now = Instant.parse("2026-12-07T02:00:00Z")
        val lastAvailableTs = Instant.parse("2026-12-07T01:45:00Z") // 15m ago
        val olderFrameTs = Instant.parse("2026-12-07T01:00:00Z") // 60m ago

        val display = resolveHudFreshness(
            isOffline = false,
            hasMissingLatestData = true,
            activeFrameTs = olderFrameTs,
            latestFrameTs = lastAvailableTs,
            serverClockOffsetMs = 0L,
            now = now,
            formatTime = { it.toString() },
        )

        assertEquals(RadarFreshnessStatus.STALE, display.status)
        assertEquals("-15m", display.timestampLabel)
    }

    @Test
    fun playbackStaysLiveWithGreenDotUntilLatestImageIsOverFiveMinutesOld() {
        val now = Instant.parse("2026-12-07T02:00:45Z")
        val latest3mAgo = Instant.parse("2026-12-07T01:57:45Z") // 3m ago (<= 5m)
        val latest5m45sAgo = Instant.parse("2026-12-07T01:55:00Z") // 5m 45s ago (toMinutes() == 5, not > 5m)
        val latest6mAgo = Instant.parse("2026-12-07T01:54:45Z") // 6m ago (> 5m)
        val historicalTs = Instant.parse("2026-12-07T01:30:00Z") // 30m ago

        val duringPlaybackAt3m = resolveHudFreshness(
            isOffline = false,
            hasMissingLatestData = true,
            activeFrameTs = historicalTs,
            latestFrameTs = latest3mAgo,
            serverClockOffsetMs = 0L,
            now = now,
            formatTime = { "time:$it" },
        )
        val at5m45s = resolveHudFreshness(
            isOffline = false,
            hasMissingLatestData = false,
            activeFrameTs = latest5m45sAgo,
            latestFrameTs = latest5m45sAgo,
            serverClockOffsetMs = 0L,
            now = now,
            formatTime = { "time:$it" },
        )
        val over5mAt6m = resolveHudFreshness(
            isOffline = false,
            hasMissingLatestData = false,
            activeFrameTs = historicalTs,
            latestFrameTs = latest6mAgo,
            serverClockOffsetMs = 0L,
            now = now,
            formatTime = { "time:$it" },
        )

        assertEquals(RadarFreshnessStatus.LIVE, duringPlaybackAt3m.status)
        assertEquals("time:$historicalTs", duringPlaybackAt3m.timestampLabel)
        assertEquals(RadarFreshnessStatus.LIVE, at5m45s.status)
        assertEquals("time:$latest5m45sAgo", at5m45s.timestampLabel)
        assertEquals(RadarFreshnessStatus.STALE, over5mAt6m.status)
        assertEquals("-6m", over5mAt6m.timestampLabel)
    }

    @Test
    fun hudFreshnessDoesNotReportLiveWhenNoFrameHasLoadedYet() {
        val now = Instant.parse("2026-12-07T02:00:00Z")
        val display = resolveHudFreshness(
            isOffline = false,
            hasMissingLatestData = false,
            activeFrameTs = now,
            latestFrameTs = null,
            serverClockOffsetMs = 0L,
            now = now,
            formatTime = { "time:$it" },
        )
        assertEquals(RadarFreshnessStatus.STALE, display.status)
    }

    @Test
    fun timelinePositionReflectsTrueAgeWhenDataIsOutOfDate() {
        val now = Instant.parse("2026-12-07T02:00:00Z")
        val window = java.time.Duration.ofMinutes(30)
        // Latest frame is 15 minutes old (stale relative to Now)
        val timestamps = listOf(
            Instant.parse("2026-12-07T01:20:00Z"),
            Instant.parse("2026-12-07T01:25:00Z"),
            Instant.parse("2026-12-07T01:30:00Z"),
            Instant.parse("2026-12-07T01:35:00Z"),
            Instant.parse("2026-12-07T01:40:00Z"),
            Instant.parse("2026-12-07T01:45:00Z"),
        )

        val latestPos = resolveTimelinePosition(
            timestamps = timestamps,
            frameIndex = timestamps.lastIndex,
            anchorEnd = now,
            windowDuration = window,
        )
        assertEquals(0.5f, latestPos, 0.001f)

        // Frame older than the 30m window clamps to 0f rather than sitting at 1f ("Now")
        val olderThanWindowPos = resolveTimelinePosition(
            timestamps = timestamps,
            frameIndex = 0,
            anchorEnd = now,
            windowDuration = window,
        )
        assertEquals(0f, olderThanWindowPos, 0.001f)

        // Scrubbing back to 0.5f selects the 15-minute-old latest frame
        assertEquals(
            timestamps.lastIndex,
            resolveFrameIndexForTimelinePosition(
                position = 0.5f,
                timestamps = timestamps,
                minPlayableIndex = 0,
                anchorEnd = now,
                windowDuration = window,
            ),
        )
    }

    @Test
    fun timelinePositionFallsBackToFrameIndexForHistoricalArchive() {
        val timestamps = listOf(
            Instant.parse("2026-12-01T00:00:00Z"),
            Instant.parse("2026-12-01T00:05:00Z"),
            Instant.parse("2026-12-01T00:10:00Z"),
            Instant.parse("2026-12-01T00:15:00Z"),
            Instant.parse("2026-12-01T00:20:00Z"),
        )

        val lastPos = resolveTimelinePosition(
            timestamps = timestamps,
            frameIndex = timestamps.lastIndex,
            anchorEnd = null,
            windowDuration = null,
        )
        val midPos = resolveTimelinePosition(
            timestamps = timestamps,
            frameIndex = 2,
            anchorEnd = null,
            windowDuration = null,
        )

        assertEquals(1f, lastPos, 0.001f)
        assertEquals(0.5f, midPos, 0.001f)
        assertEquals(
            3,
            resolveFrameIndexForTimelinePosition(
                position = 0.5f,
                timestamps = timestamps,
                minPlayableIndex = 3,
                anchorEnd = null,
                windowDuration = null,
            ),
        )
    }
}
