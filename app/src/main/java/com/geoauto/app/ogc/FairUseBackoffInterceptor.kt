package com.geoauto.app.ogc

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Pillar 4 (HTTP 429/503 Retry-After circuit breaker) + S-15 (HTTP Date clock-skew anchor).
 */
class FairUseBackoffInterceptor(
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
) : Interceptor {

    private val cooldownUntilByHost = ConcurrentHashMap<String, Long>()
    private val lastServerSkewMs = AtomicLong(0L)

    /**
     * Returns deviceTime + skew = estimated server UTC time in epoch ms.
     */
    fun estimatedServerNowMs(): Long = clockEpochMs() + lastServerSkewMs.get()

    /**
     * S-15: Evaluates STALE status (> 25 min lag) anchored to HTTP Date server time rather than raw device clock.
     */
    fun isFrameStale(frameTimestampEpochMs: Long, maxLagMs: Long = 25L * 60L * 1000L): Boolean {
        return (estimatedServerNowMs() - frameTimestampEpochMs) > maxLagMs
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val host = request.url.host
        val nowMs = clockEpochMs()
        val cooldownUntil = cooldownUntilByHost[host] ?: 0L

        if (cooldownUntil > nowMs) {
            return Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(429)
                .message("GeoSweep local rate-limit cooldown active for $host")
                .body("Rate limited".toResponseBody("text/plain".toMediaType()))
                .build()
        }

        val response = chain.proceed(request)

        // S-15: Update clock skew from HTTP Date header when present
        response.header("Date")?.let { dateHeader ->
            runCatching {
                val serverMs = ZonedDateTime.parse(dateHeader, DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant()
                    .toEpochMilli()
                lastServerSkewMs.set(serverMs - clockEpochMs())
            }
        }

        if (response.code == 429 || response.code == 503) {
            val retryAfterSeconds = parseRetryAfterSeconds(response.header("Retry-After"), nowMs) ?: 10L
            cooldownUntilByHost[host] = nowMs + (retryAfterSeconds.coerceIn(1L, 300L) * 1000L)
        }

        return response
    }

    private fun parseRetryAfterSeconds(header: String?, nowMs: Long): Long? {
        if (header.isNullOrBlank()) return null
        header.trim().toLongOrNull()?.let { return it }
        return runCatching {
            val targetMs = ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME)
                .toInstant()
                .toEpochMilli()
            ((targetMs - nowMs) / 1000L).coerceAtLeast(1L)
        }.getOrNull()
    }
}

