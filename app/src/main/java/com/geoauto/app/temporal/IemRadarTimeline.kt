package com.geoauto.app.temporal

import com.geoauto.app.data.DefaultEndpoints
import com.geoauto.app.format.Formatters
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.time.Duration
import java.time.Instant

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
        val url = protectedTemplate.toHttpUrl()
        val builder = url.newBuilder()
        url.queryParameterNames.filter { it.lowercase() in setOf("datetime", "time", "f") }
            .forEach { builder.removeAllQueryParameters(it) }
        builder.addQueryParameter("datetime", timestamp.toString()).addQueryParameter("f", "png")
        var result = builder.build().toString()
        tokenMap.forEach { (token, marker) -> result = result.replace(marker, token) }
        return result
    }
}

/** Builds a WMS 1.1.1 tiled request while preserving MapLibre's bbox token. */
object IemRadarWmsUrlBuilder {
    const val ENDPOINT = DefaultEndpoints.IEM_RADAR_WMS_ENDPOINT
    const val LAYER = DefaultEndpoints.IEM_RADAR_LAYER
    private const val BBOX_TOKEN = "{bbox-epsg-3857}"

    fun build(endpoint: String = ENDPOINT, timestamp: Instant): String {
        val aligned = IemRadarTimeline.floorToFiveMinutes(timestamp)
        val token = "__MAPLIBRE_BBOX_EPSG_3857__"
        val base = endpoint.toHttpUrl()
        val url = base.newBuilder()
            .apply {
                base.queryParameterNames.filter { it.equals("time", true) || it.equals("datetime", true) }
                    .forEach { removeAllQueryParameters(it) }
            }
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
            .addQueryParameter("TIME", IemRadarTimeline.formatUtc(aligned))
            .build().toString()
        return url.replace(token, BBOX_TOKEN)
    }
}

/** Five-minute radar frame generation and UTC formatting for the IEM archive. */
object IemRadarTimeline {
    val CADENCE: Duration = Duration.ofMinutes(5)
    val LIVE_WINDOW: Duration = Duration.ofMinutes(30)
    val ARCHIVE_START: Instant = Instant.parse("2012-01-01T00:00:00Z")
    fun floorToFiveMinutes(timestamp: Instant): Instant =
        floorToCadence(timestamp, CADENCE)

    fun liveEnd(now: Instant = Instant.now()): Instant =
        floorToFiveMinutes(now.minus(Duration.ofMinutes(3)))

    fun liveEndFromDeviceClock(deviceNow: Instant, serverClockOffsetMs: Long): Instant =
        liveEnd(deviceNow.plusMillis(serverClockOffsetMs))

    fun formatUtc(timestamp: Instant): String =
        Formatters.UTC_ISO_SECONDS.format(floorToFiveMinutes(timestamp))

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

/** Shared factory for the built-in IEM NEXRAD N0Q temporal layer config (phone + Android Auto). */
object IemRadarLayerConfig {
    const val LAYER_ID = "iem-nexrad-n0q"
    const val LAYER_NAME = "IEM NEXRAD N0Q"

    fun create(opacity: Float): TemporalLayerConfig = TemporalLayerConfig(
        layerId = LAYER_ID,
        layerName = LAYER_NAME,
        tileUrlTemplate = IemRadarWmsUrlBuilder.ENDPOINT,
        cadence = IemRadarTimeline.CADENCE,
        maxFrames = MAX_CONFIGURED_FRAMES,
        opacity = opacity,
        wmsTimeParameter = true,
    )

    suspend fun refreshOnce(
        controller: TemporalPlaybackController,
        config: TemporalLayerConfig,
        windowDuration: Duration,
        latestScan: suspend () -> Instant,
    ) {
        if (config.opacity == 0f) return
        controller.refreshTimeline(
            config,
            IemRadarTimeline.range(latestScan(), windowDuration),
        )
    }
}
