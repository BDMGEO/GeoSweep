package com.geoauto.app.networking

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * Policy defining disk-cache retention and explicit refresh handling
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
        if (layerId == "edr-identify" || layerId == "temporal-metadata" ||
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
            path.endsWith("/sprite.json", ignoreCase = true)
        ) {
            return true
        }

        return false
    }

    fun isActiveImageryTileRequest(request: Request): Boolean {
        if (isExcludedRequest(request)) return false
        if (isActiveImageryTileUrl(request.url)) return true
        val layerId = request.header("X-GeoAuto-Layer-Id")
        return layerId == "widget-ogc-overlay" ||
            (layerId != null && (layerId.startsWith("temporal-") || layerId.startsWith("ogc-")))
    }

    fun computeRetentionTtlSeconds(request: Request, response: Response): Long? =
        computeRetentionTtlSeconds(request, response, nowProvider())

    fun computeRetentionTtlSeconds(request: Request, response: Response, now: Instant): Long? {
        if (response.code != 200) return null
        if (!isActiveImageryTileRequest(request)) return null
        // Authenticated tiles are intentionally not cached: OkHttp's disk cache is
        // URL/Vary keyed and would otherwise share bytes between credential sets.
        if (SensitiveRequestHeaders.hasSensitiveHeader(request) ||
            request.tag(CredentialRequestTag::class.java) != null || request.cacheControl.noStore ||
            response.cacheControl.isPrivate || response.header("Set-Cookie") != null
        ) return null
        val rules = response.cacheControl
        if (rules.noStore || rules.noCache || rules.maxAgeSeconds == 0) return null
        // Expires and mandatory validation also apply to unpinned XYZ and live imagery.
        if (rules.maxAgeSeconds < 0 && (response.header("Expires") != null || rules.mustRevalidate)) return null
        if (!isImageContentType(response)) return null

        val frameTimestamp = extractFrameTimestamp(request.url)
        if (frameTimestamp != null && !frameTimestamp.isAfter(now)) {
            // An archive scan's acquisition date is independent of its HTTP freshness.
            return capByServerDirective(ARCHIVE_SECONDS, response)
        }

        return capByServerDirective(SIX_HOURS_SECONDS, response)
    }

    private fun capByServerDirective(policyTtl: Long, response: Response): Long? {
        val maxAge = response.cacheControl.maxAgeSeconds
        if (maxAge < 0) return policyTtl
        return minOf(policyTtl, maxAge.toLong())
    }

    companion object {
        const val ARCHIVE_SECONDS = 7L * 24 * 60 * 60
        const val SIX_HOURS_SECONDS = 6L * 60L * 60L
        const val HEADER_FORCE_REFRESH = "X-GeoSweep-Force-Refresh"
        private val TILE_XYZ_REGEX = Regex("/\\d+/\\d+/\\d+(@\\d+x)?(\\.\\w+)?$")

        fun isImageContentType(response: Response): Boolean {
            val mediaType = response.header("Content-Type")?.substringBefore(';')?.trim()
            return mediaType?.startsWith("image/", ignoreCase = true) == true
        }

        fun isWmsGetMap(url: HttpUrl): Boolean =
            url.queryParameterNames.any { name ->
                name.equals("REQUEST", ignoreCase = true) &&
                    url.queryParameterValues(name).any { it?.equals("GetMap", ignoreCase = true) == true }
            }

        fun isActiveImageryTileUrl(url: HttpUrl): Boolean {
            if (isWmsGetMap(url)) return true
            val path = url.encodedPath
            if (path.contains("/tiles/", ignoreCase = true) && !path.endsWith(".json", ignoreCase = true)) return true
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

/** Consume the internal refresh flag without discarding caller cache restrictions. */
class SixHourImageryRequestInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val flag = request.header(SixHourImageryCachePolicy.HEADER_FORCE_REFRESH)
            ?: return chain.proceed(request)
        val builder = request.newBuilder().removeHeader(SixHourImageryCachePolicy.HEADER_FORCE_REFRESH)
        if (flag == "true" && !request.cacheControl.onlyIfCached && !request.cacheControl.noCache) {
            builder.addHeader("Cache-Control", "no-cache")
        }
        return chain.proceed(builder.build())
    }
}

/**
 * Stamps eligible 200 image responses with a bounded
 * `Cache-Control` and RFC-1123 GMT `Expires` header for persistent disk retention.
 */
class SixHourImageryResponseInterceptor(
    private val policy: SixHourImageryCachePolicy
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        // OkHttp is a private cache and can otherwise store these responses by default.
        if ((response.cacheControl.isPrivate || response.header("Set-Cookie") != null) &&
            policy.isActiveImageryTileRequest(request)
        ) {
            return response.newBuilder().header("Cache-Control", "no-store").build()
        }
        val now = policy.currentNow()
        val ttlSeconds = policy.computeRetentionTtlSeconds(request, response, now) ?: return response
        val expiresHeader = RFC_1123_UTC_FORMATTER.format(now.plusSeconds(ttlSeconds))
        if (response.cacheControl.maxAgeSeconds.toLong() == ttlSeconds) {
            // Preserve additional origin directives when the lifetime is already in bounds.
            return if (response.header("Expires") != null) response
                else response.newBuilder().header("Expires", expiresHeader).build()
        }
        val scope = if (response.cacheControl.isPublic) "public, " else ""
        val mustRevalidate = if (response.cacheControl.mustRevalidate) ", must-revalidate" else ""
        return response.newBuilder()
            .removeHeader("Pragma")
            .header("Cache-Control", "${scope}max-age=$ttlSeconds$mustRevalidate")
            .header("Expires", expiresHeader)
            .build()
    }

    private companion object {
        val RFC_1123_UTC_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.RFC_1123_DATE_TIME.withZone(ZoneOffset.UTC)
    }
}
