package com.geoauto.app.temporal

import com.geoauto.app.networking.isPureCacheHit
import com.geoauto.app.networking.isRevalidated
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.net.SocketTimeoutException
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Bridge contract implemented by the repository's TemporalPlaybackController / Repository layer
 * so DiagnosticsSheet can retry failed time slices without coupling directly to MapLibre internals.
 */
interface TimeSliceRetryCoordinator {
    /**
     * Requests a fresh fetch of missing/failed tiles for a single time slice.
     * Implementations MUST respect FairUseBackoffInterceptor HTTP 429 cooldowns.
     */
    fun retrySlice(epochMillis: Long)

    /**
     * Requests a fresh fetch for all failed/partial slices.
     */
    fun retryAllGaps(epochsMillis: List<Long>)
}

/**
 * Extracts a temporal slice epoch and tile coordinate key from radar/OGC tile URLs.
 *
 * Supports GeoSweep upstream formats:
 * 1. WMS 1.1.1 GetMap with `TIME=` & `BBOX=` (IEM NEXRAD `n0q-t.cgi` — skips 32x32 preflight probes)
 * 2. OGC/XYZ tiles with `datetime=` or `time=` query parameter (ISO-8601, including URL-encoded)
 * 3. IEM NEXRAD relative layers: `nexrad-n0q-900913-m10m` (and `nexrad-n0q-900913` -> latest)
 * 4. ISO-8601 timestamps in path or query: `2026-12-27T19:45:00Z`
 * 5. Compact UTC 12-digit timestamps: `202612271945`
 */
class TimeSliceTileUrlMatcher(
    private val latestScanEpochProvider: () -> Long?,
) {
    data class MatchedTile(
        val epochMillis: Long,
        val tileKey: String,
    )

    fun match(url: String): MatchedTile? = matchInternal(url.toHttpUrlOrNull(), url)

    fun match(url: HttpUrl): MatchedTile? = matchInternal(url, url.toString())

    private fun matchInternal(parsedUrl: HttpUrl?, url: String): MatchedTile? {

        // 1. WMS 1.1.1 GetMap (e.g. IEM nexrad/n0q-t.cgi?REQUEST=GetMap&BBOX=...&WIDTH=256&TIME=...)
        if (parsedUrl != null) {
            val isWmsGetMap = parsedUrl.queryParameterNames.any {
                it.equals("REQUEST", ignoreCase = true) &&
                    parsedUrl.queryParameter(it).equals("GetMap", ignoreCase = true)
            }
            if (isWmsGetMap) {
                val width = parsedUrl.queryParameter("WIDTH") ?: parsedUrl.queryParameter("width")
                val height = parsedUrl.queryParameter("HEIGHT") ?: parsedUrl.queryParameter("height")
                // Skip tiny 32x32 preflight probe requests; preflight reports via onSlicePreflightUnavailable.
                if (width == "32" && height == "32") return null

                val timeRaw = parsedUrl.queryParameter("TIME")
                    ?: parsedUrl.queryParameter("time")
                    ?: return null
                val epoch = parseIsoEpochMillis(timeRaw) ?: return null
                val bbox = parsedUrl.queryParameter("BBOX")
                    ?: parsedUrl.queryParameter("bbox")
                    ?: return null
                return MatchedTile(epochMillis = epoch, tileKey = "wms:$bbox")
            }
        }

        val tileCoordMatch = ZXY_REGEX.find(url) ?: return null
        val tileKey = "${tileCoordMatch.groupValues[1]}/${tileCoordMatch.groupValues[2]}/${tileCoordMatch.groupValues[3]}"

        // 2. Check decoded query parameter datetime= / time= (handles TemporalTileUrlBuilder encoded colons)
        if (parsedUrl != null) {
            val queryTime = parsedUrl.queryParameter("datetime")
                ?: parsedUrl.queryParameter("DATETIME")
                ?: parsedUrl.queryParameter("time")
                ?: parsedUrl.queryParameter("TIME")
            if (!queryTime.isNullOrBlank()) {
                parseIsoEpochMillis(queryTime)?.let { return MatchedTile(it, tileKey) }
            }
        }

        // 3. Check raw ISO-8601 timestamp in path or query (e.g., 2026-12-27T19:45:00Z)
        ISO_TIMESTAMP_REGEX.find(url)?.let { match ->
            val parsed = parseIsoEpochMillis(match.value)
            if (parsed != null) return MatchedTile(parsed, tileKey)
        }

        // 4. Check compact 12-digit UTC timestamp (e.g., 202612271945)
        COMPACT_UTC_REGEX.find(url)?.let { match ->
            val parsed = runCatching {
                LocalDateTime.parse(match.groupValues[1], COMPACT_FMT)
                    .toInstant(ZoneOffset.UTC)
                    .toEpochMilli()
            }.getOrNull()
            if (parsed != null) return MatchedTile(parsed, tileKey)
        }

        // 5. Check IEM relative offset token (e.g., -m05m .. -m50m)
        IEM_OFFSET_REGEX.find(url)?.let { match ->
            val latest = latestScanEpochProvider() ?: return null
            val minutesBack = match.groupValues[1].toLongOrNull() ?: return null
            return MatchedTile(latest - (minutesBack * 60_000L), tileKey)
        }

        // 6. Check IEM live latest NEXRAD layer (no -mXXm suffix)
        if (IEM_LIVE_NEXRAD_REGEX.containsMatchIn(url)) {
            val latest = latestScanEpochProvider() ?: return null
            return MatchedTile(latest, tileKey)
        }

        return null
    }

    private fun parseIsoEpochMillis(raw: String): Long? =
        runCatching { Instant.parse(raw.trim()).toEpochMilli() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(raw.trim()).toInstant().toEpochMilli() }.getOrNull()

    companion object {
        private val ZXY_REGEX = Regex("""/(\d{1,2})/(\d+)/(\d+)(?:\.[a-zA-Z0-9]+)?(?:\?|$)""")
        private val ISO_TIMESTAMP_REGEX = Regex("""\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z""")
        private val COMPACT_UTC_REGEX = Regex("""(?:^|[/_=-])(20\d{10})(?:[/_.-]|$)""")
        private val IEM_OFFSET_REGEX = Regex("""nexrad-[a-z0-9]+-900913-m(\d{2})m""", RegexOption.IGNORE_CASE)
        private val IEM_LIVE_NEXRAD_REGEX = Regex("""nexrad-[a-z0-9]+-900913(?:/|$)""", RegexOption.IGNORE_CASE)
        private val COMPACT_FMT: DateTimeFormatter = com.geoauto.app.format.Formatters.UTC_COMPACT
    }
}

/**
 * Lightweight OkHttp Interceptor that reports per-tile request progress, cache hits,
 * latency, and sanitized failure categories directly to [TimeSliceHealthTracker].
 *
 * Attach this inside SharedOkHttpFactory BEFORE FairUseBackoffInterceptor so both local
 * 429 cooldown responses and upstream HTTP / IOException errors are recorded accurately,
 * while never bypassing SSRF/size limits or backoff enforcement.
 */
class TimeSliceTelemetryInterceptor(
    private val tracker: TimeSliceHealthTracker,
    private val urlMatcher: TimeSliceTileUrlMatcher,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        // A widget can be showing live XYZ while the map is on an archive scan.
        // Its requests and local cache probes belong to tile traffic only. In particular,
        // a synthetic cache-only 504 must never overwrite the original network failure.
        if (request.header("X-GeoAuto-Layer-Id") == "widget-ogc-overlay" ||
            request.cacheControl.onlyIfCached
        ) return chain.proceed(request)
        val matched = urlMatcher.match(request.url)
            ?: return chain.proceed(request)

        tracker.onTileRequestStarted(matched.epochMillis, matched.tileKey)
        val startNs = System.nanoTime()

        return try {
            val response = chain.proceed(request)
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
            if (response.isRevalidated() || (response.isSuccessful && response.code != 204)) {
                val fromCache = response.isPureCacheHit()
                tracker.onTileRequestSucceeded(
                    epochMillis = matched.epochMillis,
                    tileKey = matched.tileKey,
                    durationMs = elapsedMs,
                    fromCache = fromCache,
                )
            } else {
                tracker.onTileRequestFailed(
                    epochMillis = matched.epochMillis,
                    tileKey = matched.tileKey,
                    category = mapHttpStatusToCategory(response.code),
                )
            }
            response
        } catch (e: SocketTimeoutException) {
            if (chain.call().isCanceled()) {
                tracker.onTileRequestCanceled(matched.epochMillis, matched.tileKey)
            } else {
                tracker.onTileRequestFailed(
                    epochMillis = matched.epochMillis,
                    tileKey = matched.tileKey,
                    category = SliceErrorCategory.TIMEOUT,
                )
            }
            throw e
        } catch (e: IOException) {
            if (chain.call().isCanceled()) {
                tracker.onTileRequestCanceled(matched.epochMillis, matched.tileKey)
            } else {
                tracker.onTileRequestFailed(
                    epochMillis = matched.epochMillis,
                    tileKey = matched.tileKey,
                    category = SliceErrorCategory.IO_EXCEPTION,
                )
            }
            throw e
        }
    }

    companion object {
        fun mapHttpStatusToCategory(httpCode: Int): SliceErrorCategory = when {
            httpCode == 429 -> SliceErrorCategory.RATE_LIMITED_429
            httpCode == 204 -> SliceErrorCategory.MISSING_SCAN
            httpCode == 404 -> SliceErrorCategory.NOT_FOUND_404
            httpCode in 500..599 -> SliceErrorCategory.UPSTREAM_5XX
            else -> SliceErrorCategory.NETWORK_ERROR
        }
    }
}
