package com.geoauto.app.ogc

import com.geoauto.app.networking.ServerClockInterceptor
import com.geoauto.app.temporal.StaleDataPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

data class BackoffCooldownState(
    val host: String,
    val retryUntilEpochMs: Long,
)

private data class HostCooldown(
    val host: String,
    val untilElapsedMs: Long,
    val untilEpochMs: Long,
)

/**
 * Pillar 4 (HTTP 429/502/503 Retry-After + consecutive IO/timeout circuit breaker) +
 * S-15 (HTTP Date clock-skew anchor).
 */
class FairUseBackoffInterceptor(
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
    private val clockElapsedMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val serverClockNowMs: (() -> Long)? = null,
) : Interceptor {

    private val stateLock = Any()
    private val cooldownsByHost = ConcurrentHashMap<String, HostCooldown>()
    private val consecutiveIoFailuresByHost = ConcurrentHashMap<String, Int>()
    // Only contains keys that previously had an entry in cooldownsByHost (bounded by MAX_TRACKED_HOSTS).
    private val halfOpenProbes = mutableSetOf<String>()
    private val lastServerSkewMs = AtomicLong(0L)

    private val _activeCooldown = MutableStateFlow<BackoffCooldownState?>(null)
    val activeCooldown: StateFlow<BackoffCooldownState?> = _activeCooldown.asStateFlow()

    /**
     * Returns deviceTime + skew = estimated server UTC time in epoch ms.
     */
    fun estimatedServerNowMs(): Long =
        serverClockNowMs?.invoke() ?: (clockEpochMs() + lastServerSkewMs.get())

    /**
     * S-15: Evaluates STALE status (`>= 10 min` default per [StaleDataPolicy]) anchored to
     * HTTP Date server time rather than raw device clock.
     */
    fun isFrameStale(
        frameTimestampEpochMs: Long,
        maxLagMs: Long = StaleDataPolicy.DEFAULT_THRESHOLD.toMillis(),
    ): Boolean {
        require(maxLagMs >= 0L) { "maxLagMs must not be negative." }
        return (estimatedServerNowMs() - frameTimestampEpochMs) >= maxLagMs
    }

    /**
     * Returns all currently active per-host cooldowns sorted longest-remaining first.
     */
    fun activeCooldowns(): List<BackoffCooldownState> {
        val nowElapsedMs = clockElapsedMs()
        return synchronized(stateLock) {
            cooldownsByHost.entries.removeIf { it.value.untilElapsedMs <= nowElapsedMs }
            cooldownsByHost.values
                .sortedByDescending { it.untilElapsedMs }
                .map { cooldown ->
                    BackoffCooldownState(
                        host = cooldown.host,
                        retryUntilEpochMs = cooldown.untilEpochMs,
                    )
                }
        }
    }

    /**
     * Returns remaining cooldown seconds if an active host cooldown has not expired; otherwise
     * clears [_activeCooldown] and returns null.
     */
    fun remainingCooldownSeconds(): Int? {
        val nowMs = clockElapsedMs()
        return synchronized(stateLock) {
            if (_activeCooldown.value == null) return@synchronized null
            val removed = cooldownsByHost.entries.removeIf { it.value.untilElapsedMs <= nowMs }
            val longest = cooldownsByHost.values.maxByOrNull { it.untilElapsedMs }
            if (longest == null) {
                _activeCooldown.value = null
                return@synchronized null
            }
            if (removed) {
                _activeCooldown.value = BackoffCooldownState(
                    host = longest.host,
                    retryUntilEpochMs = longest.untilEpochMs,
                )
            }
            val remainingMs = longest.untilElapsedMs - nowMs
            if (remainingMs <= 0L) {
                _activeCooldown.value = null
                return@synchronized null
            }
            ((remainingMs + 999L) / 1000L).toInt().coerceAtLeast(1)
        }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.cacheControl.onlyIfCached) {
            return chain.proceed(request)
        }
        val host = request.url.host
        val hostKey = "${host}:${request.url.port}"
        val nowMs = clockElapsedMs()
        var isHalfOpenProbe = false
        var localCooldownRetryAfterSeconds: Long? = null

        synchronized(stateLock) {
            val existingCooldown = cooldownsByHost[hostKey]
            if (existingCooldown != null && existingCooldown.untilElapsedMs > nowMs) {
                localCooldownRetryAfterSeconds =
                    ((existingCooldown.untilElapsedMs - nowMs + 999L) / 1000L).coerceAtLeast(1L)
            } else {
                if (existingCooldown != null) {
                    cooldownsByHost.remove(hostKey, existingCooldown)
                    refreshActiveCooldownLocked(nowMs)
                    if (hostKey in halfOpenProbes) {
                        localCooldownRetryAfterSeconds = 1L
                    } else {
                        halfOpenProbes.add(hostKey)
                        isHalfOpenProbe = true
                    }
                } else if (hostKey in halfOpenProbes) {
                    localCooldownRetryAfterSeconds = 1L
                }
            }
        }

        if (localCooldownRetryAfterSeconds != null) {
            return Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(429)
                .message("GeoSweep local rate-limit cooldown active for $host")
                .header("Retry-After", localCooldownRetryAfterSeconds.toString())
                .header(HEADER_LOCAL_COOLDOWN, "local")
                .body("Rate limited".toResponseBody("text/plain".toMediaType()))
                .build()
        }

        val response: Response
        try {
            response = try {
                chain.proceed(request)
            } catch (io: IOException) {
                if (!chain.call().isCanceled()) recordConsecutiveIoFailure(host, hostKey, clockElapsedMs())
                throw io
            }

            synchronized(stateLock) {
                consecutiveIoFailuresByHost.remove(hostKey)
            }

            // S-15: Update clock skew from fresh network HTTP Date header on trusted hosts only (clamped to +/-24h).
            val clockSource = response.networkResponse ?: response
            if ((response.cacheResponse == null || response.networkResponse != null) &&
                ServerClockInterceptor.isDefaultTrustedHost(host) &&
                ServerClockInterceptor.isDefaultTrustedHost(clockSource.request.url.host)
            ) {
                val dateHeader = clockSource.header("Date")
                dateHeader?.let { header ->
                    runCatching {
                        val serverMs = ZonedDateTime.parse(header.trim(), DateTimeFormatter.RFC_1123_DATE_TIME)
                            .toInstant()
                            .toEpochMilli()
                        val clampedSkew = (serverMs - clockEpochMs()).coerceIn(
                            -ServerClockInterceptor.MAX_CLOCK_SKEW_MS,
                            ServerClockInterceptor.MAX_CLOCK_SKEW_MS,
                        )
                        lastServerSkewMs.set(clampedSkew)
                    }
                }
            }

            if (response.code == 429 || response.code == 502 || response.code == 503) {
                val retryAfterSeconds = parseRetryAfterSeconds(response.header("Retry-After"), clockEpochMs()) ?: 10L
                tripCooldown(host, hostKey, clockElapsedMs(), retryAfterSeconds.coerceIn(1L, 300L))
            }
        } finally {
            if (isHalfOpenProbe) {
                synchronized(stateLock) {
                    halfOpenProbes.remove(hostKey)
                }
            }
        }

        return response
    }

    private fun recordConsecutiveIoFailure(host: String, hostKey: String, nowMs: Long) {
        synchronized(stateLock) {
            if (consecutiveIoFailuresByHost.size >= MAX_TRACKED_HOSTS &&
                !consecutiveIoFailuresByHost.containsKey(hostKey)
            ) {
                val victim = consecutiveIoFailuresByHost.keys.firstOrNull()
                if (victim != null) consecutiveIoFailuresByHost.remove(victim)
            }
            val next = (consecutiveIoFailuresByHost[hostKey] ?: 0) + 1
            if (next >= CONSECUTIVE_IO_FAILURE_THRESHOLD) {
                consecutiveIoFailuresByHost.remove(hostKey)
                tripCooldownLocked(host, hostKey, nowMs, DEFAULT_IO_FAILURE_COOLDOWN_SECONDS)
            } else {
                consecutiveIoFailuresByHost[hostKey] = next
            }
        }
    }

    private fun tripCooldown(host: String, hostKey: String, nowMs: Long, cooldownSeconds: Long) {
        synchronized(stateLock) {
            tripCooldownLocked(host, hostKey, nowMs, cooldownSeconds)
        }
    }

    private fun tripCooldownLocked(host: String, hostKey: String, nowMs: Long, cooldownSeconds: Long) {
        evictExpiredAndBoundCooldownsLocked(nowMs, hostKey)
        val cooldownMs = cooldownSeconds * 1000L
        val newUntilElapsedMs = nowMs + cooldownMs
        val newCooldown = HostCooldown(
            host = host.ifBlank { hostKey.substringBeforeLast(':').ifBlank { hostKey } },
            untilElapsedMs = newUntilElapsedMs,
            untilEpochMs = clockEpochMs() + cooldownMs,
        )
        val existing = cooldownsByHost[hostKey]
        if (existing == null || existing.untilElapsedMs <= newUntilElapsedMs) {
            cooldownsByHost[hostKey] = newCooldown
        }
        refreshActiveCooldownLocked(nowMs)
    }

    private fun refreshActiveCooldownLocked(nowMs: Long) {
        cooldownsByHost.entries.removeIf { it.value.untilElapsedMs <= nowMs }
        val longest = cooldownsByHost.values.maxByOrNull { it.untilElapsedMs }
        _activeCooldown.value = longest?.let {
            BackoffCooldownState(host = it.host, retryUntilEpochMs = it.untilEpochMs)
        }
    }

    private fun evictExpiredAndBoundCooldownsLocked(nowMs: Long, hostKey: String) {
        cooldownsByHost.entries.removeIf { it.value.untilElapsedMs <= nowMs }
        if (cooldownsByHost.size >= MAX_TRACKED_HOSTS && !cooldownsByHost.containsKey(hostKey)) {
            val overflow = cooldownsByHost.size - MAX_TRACKED_HOSTS + 1
            cooldownsByHost.entries
                .sortedBy { it.value.untilElapsedMs }
                .take(overflow)
                .forEach { entry ->
                    cooldownsByHost.remove(entry.key, entry.value)
                }
        }
    }

    internal fun trackedCooldownHostCount(): Int = synchronized(stateLock) { cooldownsByHost.size }

    private fun parseRetryAfterSeconds(header: String?, nowMs: Long): Long? {
        if (header.isNullOrBlank()) return null
        val trimmed = header.trim()
        trimmed.toLongOrNull()?.let { return it }
        return runCatching {
            val targetMs = ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME)
                .toInstant()
                .toEpochMilli()
            ((targetMs - nowMs) / 1000L).coerceAtLeast(1L)
        }.getOrNull()
    }

    companion object {
        const val CONSECUTIVE_IO_FAILURE_THRESHOLD = 3
        const val DEFAULT_IO_FAILURE_COOLDOWN_SECONDS = 60L
        const val MAX_TRACKED_HOSTS = 256
        const val HEADER_LOCAL_COOLDOWN = "X-GeoSweep-Cooldown"
    }
}

