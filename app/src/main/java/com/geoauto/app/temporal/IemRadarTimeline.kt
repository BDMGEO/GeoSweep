package com.geoauto.app.temporal

import okhttp3.HttpUrl.Companion.toHttpUrl
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Builds query parameters using OkHttp so ISO-8601 datetime punctuation is encoded.
 * Existing datetime/f parameters are replaced; OGC `{z}/{y}/{x}` placeholders survive.
 */
object TemporalTileUrlBuilder {
    fun build(template: String, timestamp: Instant): String {
        val tokenMap = mapOf(
            "{z}" to "__TEMPORAL_Z__",
            "{y}" to "__TEMPORAL_Y__",
            "{x}" to "__TEMPORAL_X__"
        )
        var protectedTemplate = template
        tokenMap.forEach { (token, marker) -> protectedTemplate = protectedTemplate.replace(token, marker) }
        val builder = protectedTemplate.toHttpUrl().newBuilder()
            .removeAllQueryParameters("datetime")
            .addQueryParameter("datetime", timestamp.toString())
            .removeAllQueryParameters("f")
            .addQueryParameter("f", "png")
        var result = builder.build().toString()
        tokenMap.forEach { (token, marker) -> result = result.replace(marker, token) }
        return result
    }
}

/** Builds a WMS 1.1.1 tiled request while preserving MapLibre's bbox token. */
object IemRadarWmsUrlBuilder {
    const val ENDPOINT = "https://mesonet.agron.iastate.edu/cgi-bin/wms/nexrad/n0q-t.cgi"
    const val LAYER = "nexrad-n0q-wmst"
    private const val BBOX_TOKEN = "{bbox-epsg-3857}"

    fun build(endpoint: String = ENDPOINT, timestamp: Instant): String {
        val aligned = IemRadarTimeline.floorToFiveMinutes(timestamp)
        val token = "__MAPLIBRE_BBOX_EPSG_3857__"
        val url = endpoint.toHttpUrl().newBuilder()
            .removeAllQueryParameters("SERVICE").addQueryParameter("SERVICE", "WMS")
            .removeAllQueryParameters("VERSION").addQueryParameter("VERSION", "1.1.1")
            .removeAllQueryParameters("REQUEST").addQueryParameter("REQUEST", "GetMap")
            .removeAllQueryParameters("FORMAT").addQueryParameter("FORMAT", "image/png")
            .removeAllQueryParameters("TRANSPARENT").addQueryParameter("TRANSPARENT", "true")
            .removeAllQueryParameters("LAYERS").addQueryParameter("LAYERS", LAYER)
            .removeAllQueryParameters("SRS").addQueryParameter("SRS", "EPSG:3857")
            .removeAllQueryParameters("BBOX").addQueryParameter("BBOX", token)
            .removeAllQueryParameters("WIDTH").addQueryParameter("WIDTH", "256")
            .removeAllQueryParameters("HEIGHT").addQueryParameter("HEIGHT", "256")
            .removeAllQueryParameters("TIME").addQueryParameter("TIME", IemRadarTimeline.formatUtc(aligned))
            .build().toString()
        return url.replace(token, BBOX_TOKEN)
    }
}

/** Five-minute radar frame generation and UTC formatting for the IEM archive. */
object IemRadarTimeline {
    val CADENCE: Duration = Duration.ofMinutes(5)
    val LIVE_WINDOW: Duration = Duration.ofMinutes(30)
    val ARCHIVE_START: Instant = Instant.parse("2012-01-01T00:00:00Z")
    private val UTC_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'")
            .withZone(ZoneOffset.UTC)

    fun floorToFiveMinutes(timestamp: Instant): Instant =
        Instant.ofEpochSecond(Math.floorDiv(timestamp.epochSecond, 300L) * 300L)

    fun liveEnd(now: Instant = Instant.now()): Instant =
        floorToFiveMinutes(now.minus(Duration.ofMinutes(3)))

    fun liveEndFromDeviceClock(deviceNow: Instant, serverClockOffsetMs: Long): Instant =
        liveEnd(deviceNow.plusMillis(serverClockOffsetMs))

    fun formatUtc(timestamp: Instant): String =
        UTC_FORMATTER.format(floorToFiveMinutes(timestamp))

    fun range(end: Instant, duration: Duration): List<Instant> {
        require(!duration.isNegative && !duration.isZero) { "duration must be positive" }
        val alignedEnd = floorToFiveMinutes(end)
        val alignedStart = floorToFiveMinutes(alignedEnd.minus(duration))
            .coerceAtLeast(ARCHIVE_START)
        val count = Duration.between(alignedStart, alignedEnd).toMinutes() / 5
        require(count <= MAX_CONFIGURED_FRAMES) { "radar window exceeds 6 hours" }
        return (1..count.toInt()).map { alignedStart.plus(CADENCE.multipliedBy(it.toLong())) }
    }
}
