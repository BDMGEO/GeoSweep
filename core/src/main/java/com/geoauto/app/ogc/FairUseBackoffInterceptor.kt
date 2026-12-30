package com.geoauto.app.ogc

import com.geoauto.app.networking.retryAfterSeconds
import com.geoauto.app.networking.isPureCacheHit
import com.geoauto.app.networking.ServerClockInterceptor
import com.geoauto.app.temporal.StaleDataPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Interceptor
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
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

    fun isCoolingDown(url: HttpUrl): Boolean = synchronized(stateLock) {
        val key = "${url.host}:${url.port}"
        key in halfOpenProbes || cooldownsByHost[key]?.let { it.untilElapsedMs > clockElapsedMs() } == true
    }

    // Keep expired entries until the next probe or capacity eviction. Polling Diagnostics
    // must not lift the single-request gate at the end of a cooldown.
    fun activeCooldowns(): List<BackoffCooldownState> {
        val nowElapsedMs = clockElapsedMs()
        return synchronized(stateLock) {
            cooldownsByHost.values
                .filter { it.untilElapsedMs > nowElapsedMs }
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
            val longest = cooldownsByHost.values.maxByOrNull { it.untilElapsedMs }
            if (longest == null || longest.untilElapsedMs <= nowMs) {
                _activeCooldown.value = null
                return@synchronized null
            }
            val remainingMs = longest.untilElapsedMs - nowMs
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
        var probe: HostCooldown? = null
        var localCooldownRetryAfterSeconds: Long? = null

        synchronized(stateLock) {
            val existingCooldown = cooldownsByHost[hostKey]
            when {
                existingCooldown != null && existingCooldown.untilElapsedMs > nowMs ->
                    localCooldownRetryAfterSeconds = (existingCooldown.untilElapsedMs - nowMs + 999L) / 1000L
                hostKey in halfOpenProbes -> localCooldownRetryAfterSeconds = 1L
                existingCooldown != null -> {
                    refreshActiveCooldownLocked(nowMs)
                    halfOpenProbes.add(hostKey)
                    probe = existingCooldown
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

            // A local read says nothing about the health of the origin. Leave the probe due.
            if (response.isPureCacheHit()) return response
            synchronized(stateLock) {
                probe?.let { cooldownsByHost.remove(hostKey, it) }
                consecutiveIoFailuresByHost.remove(hostKey)
            }

            // S-15: Update clock skew from fresh network HTTP Date header on trusted hosts only (clamped to +/-24h).
            val clockSource = response.networkResponse ?: response
            if ((response.cacheResponse == null || response.networkResponse != null) &&
                ServerClockInterceptor.isDefaultTrustedHost(host) &&
                ServerClockInterceptor.isDefaultTrustedHost(clockSource.request.url.host)
            ) {
                clockSource.header("Date")?.let(ServerClockInterceptor::parseRfc1123EpochMs)?.let { serverMs ->
                    val clampedSkew = (serverMs - clockEpochMs()).coerceIn(
                        -ServerClockInterceptor.MAX_CLOCK_SKEW_MS,
                        ServerClockInterceptor.MAX_CLOCK_SKEW_MS,
                    )
                    lastServerSkewMs.set(clampedSkew)
                }
            }

            if (response.code == 429 || response.code == 502 || response.code == 503) {
                val originNow = clockSource.header("Date")?.let(ServerClockInterceptor::parseRfc1123EpochMs)
                    ?: clockEpochMs()
                val retrySeconds = retryAfterSeconds(response.header("Retry-After"), originNow) ?: 10L
                tripCooldown(host, hostKey, clockElapsedMs(), retrySeconds.coerceIn(1L, Int.MAX_VALUE.toLong()))
            }
        } finally {
            if (probe != null) {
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
        val longest = cooldownsByHost.values.maxByOrNull { it.untilElapsedMs }?.takeIf { it.untilElapsedMs > nowMs }
        _activeCooldown.value = longest?.let {
            BackoffCooldownState(host = it.host, retryUntilEpochMs = it.untilEpochMs)
        }
    }

    private fun evictExpiredAndBoundCooldownsLocked(nowMs: Long, hostKey: String) {
        if (cooldownsByHost.size >= MAX_TRACKED_HOSTS && !cooldownsByHost.containsKey(hostKey)) {
            cooldownsByHost.entries.removeIf { it.value.untilElapsedMs <= nowMs }
            val overflow = cooldownsByHost.size - MAX_TRACKED_HOSTS + 1
            repeat(overflow) {
                val earliest = cooldownsByHost.entries.minByOrNull { it.value.untilElapsedMs } ?: return
                cooldownsByHost.remove(earliest.key, earliest.value)
            }
        }
    }

    fun trackedCooldownHostCount(): Int = synchronized(stateLock) {
        val nowMs = clockElapsedMs()
        cooldownsByHost.values.count { it.untilElapsedMs > nowMs }
    }

    companion object {
        const val CONSECUTIVE_IO_FAILURE_THRESHOLD = 3
        const val DEFAULT_IO_FAILURE_COOLDOWN_SECONDS = 60L
        const val MAX_TRACKED_HOSTS = 256
        const val HEADER_LOCAL_COOLDOWN = "X-GeoSweep-Cooldown"
    }
}

