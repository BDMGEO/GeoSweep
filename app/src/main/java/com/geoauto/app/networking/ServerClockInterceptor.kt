package com.geoauto.app.networking

import okhttp3.Interceptor
import okhttp3.Response
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicLong

/**
 * Tracks `serverClockOffsetMs` (`serverEpochMs - deviceEpochMs`) from RFC 1123 HTTP `Date`
 * response headers so freshness checks do not drift when device clocks are skewed.
 */
class ServerClockInterceptor(
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() }
) : Interceptor {
    private val offsetMs = AtomicLong(0L)

    val serverClockOffsetMs: Long
        get() = offsetMs.get()

    fun estimatedServerNowMs(): Long = clockEpochMs() + offsetMs.get()

    fun estimatedServerNow(): Instant = Instant.ofEpochMilli(estimatedServerNowMs())

    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        response.header("Date")?.let { dateHeader ->
            parseRfc1123EpochMs(dateHeader)?.let { serverMs ->
                offsetMs.set(serverMs - clockEpochMs())
            }
        }
        return response
    }

    companion object {
        fun parseRfc1123EpochMs(dateHeader: String): Long? =
            runCatching {
                ZonedDateTime.parse(dateHeader.trim(), DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant()
                    .toEpochMilli()
            }.getOrNull()
    }
}
