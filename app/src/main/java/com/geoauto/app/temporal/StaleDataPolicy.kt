package com.geoauto.app.temporal

import com.geoauto.app.networking.ServerClockInterceptor
import java.time.Duration
import java.time.Instant

/**
 * Evaluates whether meteorological/OGC data is stale using an inclusive `>= 10 min` threshold
 * anchored to the server's HTTP `Date` clock offset when available.
 */
object StaleDataPolicy {
    val DEFAULT_THRESHOLD: Duration = Duration.ofMinutes(10)

    fun isStale(
        dataTimestamp: Instant?,
        deviceNow: Instant = Instant.now(),
        serverClockOffsetMs: Long = 0L,
        threshold: Duration = DEFAULT_THRESHOLD
    ): Boolean {
        require(!threshold.isNegative) { "Stale threshold must not be negative." }
        if (dataTimestamp == null) return true
        val age = ageDuration(dataTimestamp, deviceNow, serverClockOffsetMs)
        return age >= threshold
    }

    fun isStale(
        dataTimestamp: Instant?,
        serverClock: ServerClockInterceptor,
        deviceNow: Instant = Instant.now(),
        threshold: Duration = DEFAULT_THRESHOLD
    ): Boolean = isStale(
        dataTimestamp = dataTimestamp,
        deviceNow = deviceNow,
        serverClockOffsetMs = serverClock.serverClockOffsetMs,
        threshold = threshold
    )

    fun ageDuration(
        dataTimestamp: Instant,
        deviceNow: Instant = Instant.now(),
        serverClockOffsetMs: Long = 0L
    ): Duration {
        val anchoredNow = deviceNow.plusMillis(serverClockOffsetMs)
        return Duration.between(dataTimestamp, anchoredNow)
    }
}
