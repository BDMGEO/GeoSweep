package com.geoauto.app.networking

import okhttp3.Interceptor
import okhttp3.Response
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Tracks `serverClockOffsetMs` (`serverEpochMs - deviceEpochMs`) from RFC 1123 HTTP `Date`
 * response headers served over the network by trusted meteorological/catalog hosts so freshness
 * checks do not drift when device clocks are skewed.
 */
class ServerClockInterceptor(
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
    private val isTrustedHost: (String) -> Boolean = Companion::isDefaultTrustedHost,
    private val maxClockSkewMs: Long = MAX_CLOCK_SKEW_MS
) : Interceptor {
    private val offsetMs = AtomicLong(0L)

    val serverClockOffsetMs: Long
        get() = offsetMs.get()

    fun estimatedServerNowMs(): Long = clockEpochMs() + offsetMs.get()

    fun estimatedServerNow(): Instant = Instant.ofEpochMilli(estimatedServerNowMs())

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        if (response.isPureCacheHit()) {
            return response
        }
        val source = response.networkResponse ?: response
        if (!isTrustedHost(request.url.host) || !isTrustedHost(source.request.url.host)) {
            return response
        }
        val dateHeader = source.header("Date")
        dateHeader?.let { header ->
            parseRfc1123EpochMs(header)?.let { serverMs ->
                val bound = maxClockSkewMs.coerceAtLeast(0L)
                val clampedOffset = (serverMs - clockEpochMs()).coerceIn(-bound, bound)
                offsetMs.set(clampedOffset)
            }
        }
        return response
    }

    companion object {
        const val MAX_CLOCK_SKEW_MS: Long = 24L * 60L * 60L * 1000L

        private val DEFAULT_TRUSTED_HOSTS = setOf(
            "geosweep.app",
            com.geoauto.app.data.DefaultEndpoints.NOAA_NWS_HOST,
            com.geoauto.app.data.DefaultEndpoints.IEM_RADAR_HOST,
            com.geoauto.app.data.DefaultEndpoints.OPENFREEMAP_HOST,
            "tiles.versatiles.org",
            "geo.weather.gc.ca"
        )

        fun isDefaultTrustedHost(host: String): Boolean {
            val normalized = host.trim().lowercase(Locale.ROOT).trimEnd('.')
            if (normalized.isEmpty()) return false
            return normalized in DEFAULT_TRUSTED_HOSTS || normalized.endsWith(".geosweep.app")
        }

        fun parseRfc1123EpochMs(dateHeader: String): Long? =
            runCatching {
                ZonedDateTime.parse(dateHeader.trim(), DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant()
                    .toEpochMilli()
            }.getOrNull()
    }
}
