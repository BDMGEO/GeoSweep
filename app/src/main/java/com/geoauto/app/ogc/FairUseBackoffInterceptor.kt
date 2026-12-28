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
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class BackoffCooldownState(
    val host: String,
    val retryUntilEpochMs: Long,
)

/**
 * Pillar 4 (HTTP 429/502/503 Retry-After + consecutive IO/timeout circuit breaker) +
 * S-15 (HTTP Date clock-skew anchor).
 */
class FairUseBackoffInterceptor(
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
    private val clockElapsedMs: () -> Long = { System.nanoTime() / 1_000_000L },
) : Interceptor {

    private val cooldownUntilByHost = ConcurrentHashMap<String, Long>()
    private val cooldownExpiryEpochMsByHost = ConcurrentHashMap<String, Long>()
    private val consecutiveIoFailuresByHost = ConcurrentHashMap<String, AtomicInteger>()
    private val lastServerSkewMs = AtomicLong(0L)

    private val _activeCooldown = MutableStateFlow<BackoffCooldownState?>(null)
    val activeCooldown: StateFlow<BackoffCooldownState?> = _activeCooldown.asStateFlow()

    /**
     * Returns deviceTime + skew = estimated server UTC time in epoch ms.
     */
    fun estimatedServerNowMs(): Long = clockEpochMs() + lastServerSkewMs.get()

    /**
     * S-15: Evaluates STALE status (`>= 10 min` default per [StaleDataPolicy]) anchored to
     * HTTP Date server time rather than raw device clock.
     */
    fun isFrameStale(
        frameTimestampEpochMs: Long,
        maxLagMs: Long = StaleDataPolicy.DEFAULT_THRESHOLD.toMillis(),
    ): Boolean {
        return (estimatedServerNowMs() - frameTimestampEpochMs) >= maxLagMs
    }

    /**
     * Returns all currently active per-host cooldowns sorted longest-remaining first.
     */
    fun activeCooldowns(): List<BackoffCooldownState> {
        val nowElapsedMs = clockElapsedMs()
        val nowEpochMs = clockEpochMs()
        val expiredKeys = cooldownUntilByHost.entries
            .filter { it.value <= nowElapsedMs }
            .map { it.key }
        expiredKeys.forEach { key ->
            cooldownUntilByHost.remove(key)
            cooldownExpiryEpochMsByHost.remove(key)
        }
        return cooldownUntilByHost.entries
            .sortedByDescending { it.value }
            .map { (key, untilMs) ->
                val stableExpiry = cooldownExpiryEpochMsByHost[key]
                    ?: (nowEpochMs + (untilMs - nowElapsedMs))
                BackoffCooldownState(
                    host = key.substringBeforeLast(':').ifBlank { key },
                    retryUntilEpochMs = stableExpiry,
                )
            }
    }

    /**
     * Returns remaining cooldown seconds if an active host cooldown has not expired; otherwise
     * clears [_activeCooldown] and returns null.
     */
    fun remainingCooldownSeconds(): Int? {
        if (_activeCooldown.value == null) return null
        val nowMs = clockElapsedMs()
        val remainingMs = (cooldownUntilByHost.values.maxOrNull() ?: nowMs) - nowMs
        if (remainingMs <= 0L) {
            _activeCooldown.value = null
            return null
        }
        return ((remainingMs + 999L) / 1000L).toInt().coerceAtLeast(1)
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.cacheControl.onlyIfCached) {
            return chain.proceed(request)
        }
        val host = request.url.host
        val hostKey = "${host}:${request.url.port}"
        val nowMs = clockElapsedMs()
        val cooldownUntil = cooldownUntilByHost[hostKey] ?: 0L

        if (cooldownUntil > nowMs) {
            return Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(429)
                .message("GeoSweep local rate-limit cooldown active for $host")
                .header("Retry-After", ((cooldownUntil - nowMs + 999L) / 1000L).toString())
                .header(HEADER_LOCAL_COOLDOWN, "local")
                .body("Rate limited".toResponseBody("text/plain".toMediaType()))
                .build()
        } else if (cooldownUntil > 0L) {
            if (cooldownUntilByHost.remove(hostKey, cooldownUntil)) {
                cooldownExpiryEpochMsByHost.remove(hostKey)
            }
            refreshActiveCooldown(nowMs)
        }

        val response = try {
            chain.proceed(request)
        } catch (io: IOException) {
            if (!chain.call().isCanceled()) recordConsecutiveIoFailure(host, hostKey, clockElapsedMs())
            throw io
        }

        consecutiveIoFailuresByHost.remove(hostKey)

        // S-15: Update clock skew from fresh network HTTP Date header on trusted hosts only (clamped to +/-24h).
        if ((response.cacheResponse == null || response.networkResponse != null) &&
            ServerClockInterceptor.isDefaultTrustedHost(host)
        ) {
            val dateHeader = response.networkResponse?.header("Date") ?: response.header("Date")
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

        return response
    }

    private fun recordConsecutiveIoFailure(host: String, hostKey: String, nowMs: Long) {
        if (consecutiveIoFailuresByHost.size >= MAX_TRACKED_HOSTS && !consecutiveIoFailuresByHost.containsKey(hostKey)) {
            val victim = consecutiveIoFailuresByHost.keys.firstOrNull()
            if (victim != null) consecutiveIoFailuresByHost.remove(victim)
        }
        val count = consecutiveIoFailuresByHost.computeIfAbsent(hostKey) { AtomicInteger(0) }.incrementAndGet()
        if (count >= CONSECUTIVE_IO_FAILURE_THRESHOLD) {
            consecutiveIoFailuresByHost.remove(hostKey)
            tripCooldown(host, hostKey, nowMs, DEFAULT_IO_FAILURE_COOLDOWN_SECONDS)
        }
    }

    private fun tripCooldown(host: String, hostKey: String, nowMs: Long, cooldownSeconds: Long) {
        evictExpiredAndBoundCooldowns(nowMs)
        val cooldownMs = cooldownSeconds * 1000L
        cooldownUntilByHost[hostKey] = nowMs + cooldownMs
        cooldownExpiryEpochMsByHost[hostKey] = clockEpochMs() + cooldownMs
        refreshActiveCooldown(nowMs, fallbackHost = host)
    }

    private fun refreshActiveCooldown(nowMs: Long, fallbackHost: String? = null) {
        val expiredKeys = cooldownUntilByHost.entries
            .filter { it.value <= nowMs }
            .map { it.key }
        expiredKeys.forEach { key ->
            cooldownUntilByHost.remove(key)
            cooldownExpiryEpochMsByHost.remove(key)
        }
        val longest = cooldownUntilByHost.entries.maxByOrNull { it.value }
        _activeCooldown.value = longest?.let { (key, untilMs) ->
            val displayHost = key.substringBeforeLast(':').ifBlank { fallbackHost ?: key }
            val stableExpiry = cooldownExpiryEpochMsByHost[key]
                ?: (clockEpochMs() + (untilMs - nowMs))
            BackoffCooldownState(host = displayHost, retryUntilEpochMs = stableExpiry)
        }
    }

    private fun evictExpiredAndBoundCooldowns(nowMs: Long) {
        val expiredKeys = cooldownUntilByHost.entries
            .filter { it.value <= nowMs }
            .map { it.key }
        expiredKeys.forEach { key ->
            cooldownUntilByHost.remove(key)
            cooldownExpiryEpochMsByHost.remove(key)
        }
        if (cooldownUntilByHost.size >= MAX_TRACKED_HOSTS) {
            val overflow = cooldownUntilByHost.size - MAX_TRACKED_HOSTS + 1
            cooldownUntilByHost.entries
                .sortedBy { it.value }
                .take(overflow)
                .forEach { entry ->
                    if (cooldownUntilByHost.remove(entry.key, entry.value)) {
                        cooldownExpiryEpochMsByHost.remove(entry.key)
                    }
                }
        }
    }

    internal fun trackedCooldownHostCount(): Int = cooldownUntilByHost.size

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

