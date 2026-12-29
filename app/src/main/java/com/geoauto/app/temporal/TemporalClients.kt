package com.geoauto.app.temporal

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException

/**
 * Queries `/collections/{id}?f=json` and extracts the newest temporal interval endpoint.
 * Null/open interval ends are treated as unavailable, allowing the caller's fallback.
 */
class TemporalCollectionExtentClient(
    private val baseUrl: String,
    private val httpClient: OkHttpClient
) {
    suspend fun fetch(collectionId: String): TemporalExtent? = withContext(Dispatchers.IO) {
        runCatching {
            val collectionUrl = baseUrl.toHttpUrl().newBuilder()
                .addPathSegment("collections")
                .addPathSegment(collectionId)
                .addQueryParameter("f", "json")
                .build()
            val request = Request.Builder()
                .url(collectionUrl)
                .header("Accept", "application/json")
                .header("X-GeoAuto-Layer-Id", "temporal-metadata")
                .build()
            com.geoauto.app.data.OgcEdrClient.executeCancellable(httpClient.newCall(request)).use { response ->
                if (!response.isSuccessful) return@use null
                val contentType = response.header("Content-Type")?.lowercase().orEmpty()
                if (contentType.contains("text/html")) return@use null
                val responseBody = response.body
                val body = com.geoauto.app.data.OgcEdrClient.readBoundedUtf8(
                    responseBody,
                    com.geoauto.app.data.OgcEdrClient.MAX_EDR_BYTES
                ) ?: return@use null
                parseTemporalExtent(body)
            }
        }.getOrNull()
    }
}

fun parseTemporalExtent(collectionJson: String): TemporalExtent? {
    val root = JSONObject(collectionJson)
    val interval = root.optJSONObject("extent")
        ?.optJSONObject("temporal")
        ?.optJSONArray("interval")
        ?: return null

    var earliest: Instant? = null
    var latest: Instant? = null
    val maxIntervals = minOf(interval.length(), 128)
    for (index in 0 until maxIntervals) {
        val pair = interval.optJSONArray(index) ?: continue
        val start = parseInstant(pair.optString(0))
        val end = parseInstant(pair.optString(1))
        if (start != null && (earliest == null || start.isBefore(earliest))) earliest = start
        if (end != null && (latest == null || end.isAfter(latest))) latest = end
    }
    return if (earliest == null && latest == null) null else TemporalExtent(earliest, latest)
}

private val FLEXIBLE_ISO_FORMATTER: DateTimeFormatter = DateTimeFormatterBuilder()
    .append(DateTimeFormatter.ISO_LOCAL_DATE)
    .optionalStart()
    .appendLiteral('T')
    .append(DateTimeFormatter.ISO_LOCAL_TIME)
    .optionalStart()
    .appendOffsetId()
    .optionalEnd()
    .optionalEnd()
    .toFormatter()

private fun parseInstant(value: String?): Instant? {
    if (value.isNullOrBlank() || value.equals("null", ignoreCase = true)) return null
    return try {
        when (val parsed = FLEXIBLE_ISO_FORMATTER.parseBest(
            value,
            Instant::from,
            OffsetDateTime::from,
            LocalDateTime::from,
            LocalDate::from,
        )) {
            is Instant -> parsed
            is OffsetDateTime -> parsed.toInstant()
            is LocalDateTime -> parsed.toInstant(ZoneOffset.UTC)
            is LocalDate -> parsed.atStartOfDay().toInstant(ZoneOffset.UTC)
            else -> null
        }
    } catch (_: DateTimeParseException) {
        null
    }
}

/**
 * Optional endpoint probe. A caller can inject this as the controller preloader; MapLibre
 * still owns viewport tile loading. HTTP 404 and 204 classify a timestamp as a skippable gap.
 */
class OkHttpTemporalFramePreloader(
    private val httpClient: OkHttpClient,
    private val probeBboxEpsg3857: String = DEFAULT_PROBE_BBOX_EPSG3857,
    private val probeBboxProvider: (() -> String)? = null,
    private val probeTileProvider: ((TemporalLayerConfig) -> TemporalTileCoordinate)? = null
) : TemporalFramePreloader {
    override suspend fun preload(
        layer: TemporalLayerConfig,
        frame: TemporalFrame
    ): FrameAvailability = withContext(Dispatchers.IO) {
        val activeBbox = probeBboxProvider?.invoke()?.takeIf { it.isNotBlank() } ?: probeBboxEpsg3857
        val activeTile = probeTileProvider?.invoke(layer) ?: layer.probeTile
        val baseProbeUrl = frame.tileUrlTemplate
            .replace("{z}", activeTile.z.toString())
            .replace("{y}", activeTile.y.toString())
            .replace("{x}", activeTile.x.toString())
            .replace("{bbox-epsg-3857}", activeBbox)
        val url = if (layer.wmsTimeParameter) {
            baseProbeUrl
                .replace("WIDTH=256", "WIDTH=32")
                .replace("HEIGHT=256", "HEIGHT=32")
        } else {
            baseProbeUrl
        }
        val request = Request.Builder()
            .url(url)
            .header("Accept", "image/png, image/webp")
            .header("X-GeoAuto-Layer-Id", "temporal-${layer.layerId}")
            .get()
            .build()
        try {
            com.geoauto.app.data.OgcEdrClient.executeCancellable(httpClient.newCall(request)).use { response ->
                when {
                    response.code == 404 || response.code == 204 -> FrameAvailability.MISSING
                    response.isSuccessful -> {
                        val contentType = response.header("Content-Type").orEmpty()
                        val hasImage = response.body.source().use { body ->
                            if (body.request(com.geoauto.app.networking.SafeRedirectAndSizeInterceptor.MAX_TILE_RESPONSE_BYTES + 1)) false
                            else {
                                val bytes = body.readByteArray()
                                val png = bytes.size >= 20 &&
                                    bytes.matchesAt(0, PNG_SIGNATURE) &&
                                    bytes.matchesAt(bytes.size - 8, PNG_IEND)
                                val webp = bytes.size >= 16 &&
                                    bytes.matchesAt(0, WEBP_RIFF) &&
                                    bytes.matchesAt(8, WEBP_FOURCC)
                                png || webp
                            }
                        } == true
                        if (contentType.substringBefore(';').trim().startsWith("image/") && hasImage) {
                            FrameAvailability.AVAILABLE
                        } else {
                            FrameAvailability.FAILED
                        }
                    }
                    else -> FrameAvailability.FAILED
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            FrameAvailability.FAILED
        }
    }

    companion object {
        const val DEFAULT_PROBE_BBOX_EPSG3857 = "-9800000,4700000,-9700000,4800000"
        private const val HALF_WORLD_METERS = 20_037_508.342789244
        private val PNG_SIGNATURE = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)
        private val PNG_IEND = byteArrayOf('I'.code.toByte(), 'E'.code.toByte(), 'N'.code.toByte(), 'D'.code.toByte())
        private val WEBP_RIFF = byteArrayOf('R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte())
        private val WEBP_FOURCC = byteArrayOf('W'.code.toByte(), 'E'.code.toByte(), 'B'.code.toByte(), 'P'.code.toByte())

        private fun ByteArray.matchesAt(offset: Int, expected: ByteArray): Boolean {
            if (offset < 0 || offset + expected.size > size) return false
            for (i in expected.indices) {
                if (this[offset + i] != expected[i]) return false
            }
            return true
        }

        /**
         * Builds a compact EPSG:3857 bbox centered around `(latitude, longitude)` so WMS probes
         * verify availability for the user's current viewport region rather than a fixed box.
         */
        fun bboxForLatLon(latitude: Double, longitude: Double, halfSpanMeters: Double = 50_000.0): String {
            if (!latitude.isFinite() || !longitude.isFinite() || !halfSpanMeters.isFinite() || halfSpanMeters <= 0.0) {
                return DEFAULT_PROBE_BBOX_EPSG3857
            }
            val clampedLat = latitude.coerceIn(-85.05112878, 85.05112878)
            val clampedLon = longitude.coerceIn(-180.0, 180.0)
            val x = clampedLon * HALF_WORLD_METERS / 180.0
            val sinLat = kotlin.math.sin(Math.toRadians(clampedLat))
            val y = kotlin.math.ln((1.0 + sinLat) / (1.0 - sinLat)) * (HALF_WORLD_METERS / (2.0 * Math.PI))
            val minX = (x - halfSpanMeters).coerceIn(-HALF_WORLD_METERS, HALF_WORLD_METERS).toLong()
            val maxX = (x + halfSpanMeters).coerceIn(-HALF_WORLD_METERS, HALF_WORLD_METERS).toLong()
            val minY = (y - halfSpanMeters).coerceIn(-HALF_WORLD_METERS, HALF_WORLD_METERS).toLong()
            val maxY = (y + halfSpanMeters).coerceIn(-HALF_WORLD_METERS, HALF_WORLD_METERS).toLong()
            if (minX >= maxX || minY >= maxY) return DEFAULT_PROBE_BBOX_EPSG3857
            return "$minX,$minY,$maxX,$maxY"
        }

        /** Converts `(latitude, longitude, zoom)` to a Web Mercator tile coordinate. */
        fun tileForLatLon(latitude: Double, longitude: Double, zoom: Int): TemporalTileCoordinate {
            val z = zoom.coerceIn(0, 18)
            val n = 1 shl z
            val clampedLat = latitude.coerceIn(-85.05112878, 85.05112878)
            val clampedLon = ((longitude + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
            val x = (((clampedLon + 180.0) / 360.0) * n).toInt().coerceIn(0, n - 1)
            val latRad = Math.toRadians(clampedLat)
            val y = (((1.0 - kotlin.math.ln(kotlin.math.tan(latRad) + 1.0 / kotlin.math.cos(latRad)) / Math.PI) / 2.0) * n)
                .toInt().coerceIn(0, n - 1)
            return TemporalTileCoordinate(z = z, x = x, y = y)
        }
    }
}
