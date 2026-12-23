package com.geoauto.app.networking

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * Policy defining 6-hour disk-cache retention and cache-first request normalization
 * for active radar and raster imagery tiles across app close/reopen.
 */
class SixHourImageryCachePolicy(
    private val nowProvider: () -> Instant = { Instant.now() }
) {
    internal fun currentNow(): Instant = nowProvider()

    fun isExcludedRequest(request: Request): Boolean {
        if (!request.method.equals("GET", ignoreCase = true)) return true
        val url = request.url
        if (SafeRedirectAndSizeInterceptor.isLoopbackHost(url.host)) return true

        val path = url.encodedPath
        val layerId = request.header("X-GeoAuto-Layer-Id")
        if (layerId == "edr-identify" ||
            path.endsWith("/position", ignoreCase = true) ||
            url.queryParameterNames.any { it.equals("coords", ignoreCase = true) }
        ) {
            return true
        }

        if (path.contains("ogc_catalog", ignoreCase = true) ||
            path.contains("default_ogc_catalog", ignoreCase = true) ||
            path.endsWith(".sig", ignoreCase = true)
        ) {
            return true
        }

        if (path.contains("/fonts/", ignoreCase = true) ||
            path.contains("/styles/", ignoreCase = true) ||
            path.endsWith("/sprite.png", ignoreCase = true) ||
            path.endsWith("/sprite@2x.png", ignoreCase = true) ||
            path.endsWith("/sprite.json", ignoreCase = true) ||
            path.equals("sprite.png", ignoreCase = true) ||
            path.equals("sprite@2x.png", ignoreCase = true) ||
            path.equals("sprite.json", ignoreCase = true)
        ) {
            return true
        }

        return false
    }

    fun isActiveImageryTileRequest(request: Request): Boolean {
        if (isExcludedRequest(request)) return false
        if (isActiveImageryTileUrl(request.url)) return true
        val layerId = request.header("X-GeoAuto-Layer-Id")
        return layerId != null && (layerId.startsWith("temporal-") || layerId.startsWith("ogc-"))
    }

    fun computeRetentionTtlSeconds(request: Request, response: Response): Long? {
        if (response.code != 200) return null
        if (isExcludedRequest(request)) return null
        // Authenticated tiles are intentionally not cached: OkHttp's disk cache is
        // URL/Vary keyed and would otherwise share bytes between credential sets.
        if (hasCredential(request)) return null
        if (response.cacheControl.noStore || response.cacheControl.noCache) return null
        val mediaType = response.header("Content-Type")?.substringBefore(';')?.trim()
        if (mediaType?.startsWith("image/", ignoreCase = true) != true) return null

        val frameTimestamp = extractFrameTimestamp(request.url)
        if (frameTimestamp != null) {
            val remaining = Duration.between(
                nowProvider(),
                frameTimestamp.plusSeconds(SIX_HOURS_SECONDS)
            ).seconds
            return if (remaining > 0L) {
                capByServerDirective(remaining.coerceIn(1L, SIX_HOURS_SECONDS), response)
            } else {
                null
            }
        }

        if (isActiveImageryTileRequest(request)) {
            return capByServerDirective(SIX_HOURS_SECONDS, response)
        }

        return null
    }

    fun shouldNormalizeRequestCacheControl(request: Request): Boolean {
        if (isExcludedRequest(request)) return false
        if (hasCredential(request)) return false
        if (request.header(HEADER_FORCE_REFRESH) == "true") return false
        if (request.cacheControl.onlyIfCached) return false
        // Explicit caller revalidation is part of the request contract.
        if (request.cacheControl.noCache || request.cacheControl.maxAgeSeconds == 0) return false

        val frameTimestamp = extractFrameTimestamp(request.url)
        if (frameTimestamp != null) {
            val now = nowProvider()
            return !frameTimestamp.isBefore(now.minusSeconds(SIX_HOURS_SECONDS)) &&
                !frameTimestamp.isAfter(now.plusSeconds(MAX_FUTURE_SKEW_SECONDS))
        }

        return isActiveImageryTileRequest(request)
    }

    private fun capByServerDirective(policyTtl: Long, response: Response): Long? {
        val maxAge = response.cacheControl.maxAgeSeconds
        if (maxAge < 0) return policyTtl
        if (maxAge == 0) return null
        return minOf(policyTtl, maxAge.toLong())
    }

    private fun hasCredential(request: Request): Boolean = SensitiveRequestHeaders.hasSensitiveHeader(request)

    companion object {
        const val SIX_HOURS_SECONDS = 6L * 60L * 60L
        const val HEADER_FORCE_REFRESH = "X-GeoSweep-Force-Refresh"
        private const val MAX_FUTURE_SKEW_SECONDS = 300L
        private val TILE_XYZ_REGEX = Regex("/\\d+/\\d+/\\d+(\\.\\w+)?$")

        fun isActiveImageryTileUrl(url: HttpUrl): Boolean {
            if (extractFrameTimestamp(url) != null) return true
            val isWmsGetMap = url.queryParameterNames.any { name ->
                name.equals("REQUEST", ignoreCase = true) &&
                    url.queryParameterValues(name).any { it?.equals("GetMap", ignoreCase = true) == true }
            }
            if (isWmsGetMap) return true
            val path = url.encodedPath
            if (path.contains("/tiles/", ignoreCase = true)) return true
            return TILE_XYZ_REGEX.containsMatchIn(path)
        }

        fun extractFrameTimestamp(url: HttpUrl): Instant? {
            val timeParamName = url.queryParameterNames.firstOrNull { it.equals("TIME", ignoreCase = true) }
                ?: url.queryParameterNames.firstOrNull { it.equals("datetime", ignoreCase = true) }
                ?: return null
            val raw = url.queryParameterValues(timeParamName).firstOrNull()?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: return null
            return try {
                Instant.parse(raw)
            } catch (_: DateTimeParseException) {
                try {
                    OffsetDateTime.parse(raw).toInstant()
                } catch (_: DateTimeParseException) {
                    null
                }
            }
        }
    }
}

/**
 * Strips `Cache-Control: no-cache` / `max-age=0` and `Pragma` on eligible active imagery
 * requests so OkHttp serves valid 6-hour cached tiles from disk before hitting the network.
 */
class SixHourImageryRequestInterceptor(
    private val policy: SixHourImageryCachePolicy
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (policy.shouldNormalizeRequestCacheControl(request) &&
            (request.cacheControl.noCache || request.cacheControl.maxAgeSeconds == 0)
        ) {
            val normalized = request.newBuilder()
                .removeHeader("Cache-Control")
                .removeHeader("Pragma")
                .build()
            return chain.proceed(normalized)
        }
        return chain.proceed(request)
    }
}

/**
 * Stamps eligible 200 image responses with a 6-hour (or remaining frame-window)
 * `Cache-Control` and RFC-1123 GMT `Expires` header for persistent disk retention.
 */
class SixHourImageryResponseInterceptor(
    private val policy: SixHourImageryCachePolicy
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        val ttlSeconds = policy.computeRetentionTtlSeconds(request, response) ?: return response
        val scope = if (request.header("Authorization") != null || request.header("X-API-Key") != null) {
            "private"
        } else {
            "public"
        }
        val expiresHeader = RFC_1123_UTC_FORMATTER.format(policy.currentNow().plusSeconds(ttlSeconds))
        val mustRevalidate = if (response.cacheControl.mustRevalidate) ", must-revalidate" else ""
        return response.newBuilder()
            .removeHeader("Pragma")
            .header("Cache-Control", "$scope, max-age=$ttlSeconds$mustRevalidate")
            .header("Expires", expiresHeader)
            .build()
    }

    private companion object {
        val RFC_1123_UTC_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.RFC_1123_DATE_TIME.withZone(ZoneOffset.UTC)
    }
}
