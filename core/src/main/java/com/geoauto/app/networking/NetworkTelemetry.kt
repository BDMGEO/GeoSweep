package com.geoauto.app.networking

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Interceptor
import okhttp3.Response
import java.util.ArrayDeque

enum class NetworkTransport {
    WIFI,
    CELLULAR,
    VPN,
    OFFLINE,
    UNKNOWN
}

data class NetworkStats(
    val transport: NetworkTransport = NetworkTransport.UNKNOWN,
    val isMetered: Boolean = false,
    val downstreamKbps: Int = 0,
    val upstreamKbps: Int = 0,
    val lastLatencyMs: Long = 0L,
    val averageLatencyMs: Long = 0L,
    val sessionBytesDownloaded: Long = 0L,
    val sessionBytesUploaded: Long = 0L,
    val sessionRequests: Int = 0,
    val recentFailureCount: Int = 0,
    val lastFailure: String? = null,
    val lastFailureEpochMs: Long = 0L,
    val lastFailureHost: String? = null,
    val lastFailureStatusCode: Int? = null,
    val recentFailures: List<String> = emptyList()
)

/**
 * Thread-safe, bounded session telemetry shared by all OkHttp clients.
 * This store owns no Android or UI resources and is safe to share across processes.
 */
class NetworkTelemetryStore(private val failureHistoryLimit: Int = 20) {
    init {
        require(failureHistoryLimit > 0) { "failureHistoryLimit must be positive" }
    }

    private val failures = ArrayDeque<String>(failureHistoryLimit)
    private val latencies = ArrayDeque<Long>(64)
    private var latencySumMs: Long = 0L
    private var recentFailuresSnapshot: List<String> = emptyList()
    private val lock = Any()
    private val _state = MutableStateFlow(NetworkStats())
    val state: StateFlow<NetworkStats> = _state.asStateFlow()

    fun updateNetwork(
        transport: NetworkTransport,
        isMetered: Boolean,
        downstreamKbps: Int,
        upstreamKbps: Int
    ) {
        synchronized(lock) {
            val current = _state.value
            publishLocked(
                current.copy(
                    transport = transport,
                    isMetered = isMetered,
                    downstreamKbps = downstreamKbps.coerceAtLeast(0),
                    upstreamKbps = upstreamKbps.coerceAtLeast(0)
                )
            )
        }
    }

    fun recordRequest(
        latencyMs: Long,
        bytesDownloaded: Long,
        bytesUploaded: Long,
        success: Boolean,
        failureReason: String? = null,
        failureHost: String? = null,
        failureStatusCode: Int? = null,
        failureEpochMs: Long = System.currentTimeMillis()
    ) {
        synchronized(lock) {
            val current = _state.value
            val clampedLatency = latencyMs.coerceAtLeast(0L)
            if (latencies.size >= 64) {
                latencySumMs -= latencies.removeFirst()
            }
            latencies.addLast(clampedLatency)
            latencySumMs += clampedLatency
            val average = if (latencies.isEmpty()) 0L else latencySumMs / latencies.size

            if (!success) {
                if (failures.size >= failureHistoryLimit) failures.removeFirst()
                val reason = failureReason?.take(160) ?: "HTTP request failed"
                failures.addLast(reason)
                recentFailuresSnapshot = failures.toList().takeLast(RECENT_FAILURE_EXPORT_LIMIT)
            }

            publishLocked(
                current.copy(
                    lastLatencyMs = clampedLatency,
                    averageLatencyMs = average,
                    sessionBytesDownloaded = (current.sessionBytesDownloaded + bytesDownloaded.coerceAtLeast(0L)).coerceAtLeast(0L),
                    sessionBytesUploaded = (current.sessionBytesUploaded + bytesUploaded.coerceAtLeast(0L)).coerceAtLeast(0L),
                    sessionRequests = current.sessionRequests + 1,
                    recentFailureCount = failures.size,
                    lastFailure = if (success) current.lastFailure else failures.peekLast(),
                    lastFailureEpochMs = if (success) current.lastFailureEpochMs else failureEpochMs,
                    lastFailureHost = if (success) current.lastFailureHost else failureHost?.takeIf { it.isNotBlank() },
                    lastFailureStatusCode = if (success) current.lastFailureStatusCode else failureStatusCode,
                    recentFailures = recentFailuresSnapshot
                )
            )
        }
    }

    fun resetSessionStats() {
        synchronized(lock) {
            failures.clear()
            latencies.clear()
            latencySumMs = 0L
            recentFailuresSnapshot = emptyList()
            val current = _state.value
            publishLocked(
                current.copy(
                    lastLatencyMs = 0L,
                    averageLatencyMs = 0L,
                    sessionBytesDownloaded = 0L,
                    sessionBytesUploaded = 0L,
                    sessionRequests = 0,
                    recentFailureCount = 0,
                    lastFailure = null,
                    lastFailureEpochMs = 0L,
                    lastFailureHost = null,
                    lastFailureStatusCode = null,
                    recentFailures = emptyList()
                )
            )
        }
    }

    private fun publishLocked(stats: NetworkStats) {
        _state.value = stats
    }

    companion object {
        const val RECENT_FAILURE_EXPORT_LIMIT = 5
    }
}

fun Response.isPureCacheHit(): Boolean =
    cacheResponse != null && networkResponse == null

fun Response.isRevalidated(): Boolean = code == 304 || networkResponse?.code == 304

class TelemetryInterceptor(
    private val telemetry: NetworkTelemetryStore
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val startedNs = System.nanoTime()
        val request = chain.request()
        val uploaded = request.body?.contentLength()?.coerceAtLeast(0L) ?: 0L

        return try {
            val response = chain.proceed(request)
            // Local cache reads and cache-only misses transfer no network bytes.
            if (response.isPureCacheHit() ||
                (response.networkResponse == null && request.cacheControl.onlyIfCached)
            ) return response
            val elapsed = (System.nanoTime() - startedNs) / 1_000_000L
            val reportedLength = if (response.isRevalidated()) 0L else response.body.contentLength()
            val bytes = if (reportedLength >= 0L) reportedLength else 0L
            val success = response.isSuccessful || response.isRevalidated()
            telemetry.recordRequest(
                latencyMs = elapsed,
                bytesDownloaded = bytes,
                bytesUploaded = uploaded,
                success = success,
                failureHost = if (success) null else request.url.host,
                failureStatusCode = if (success) null else response.code
            )
            response
        } catch (error: Exception) {
            val elapsed = (System.nanoTime() - startedNs) / 1_000_000L
            val safeMessage = error::class.java.simpleName
            telemetry.recordRequest(
                latencyMs = elapsed,
                bytesDownloaded = 0L,
                bytesUploaded = uploaded,
                success = false,
                failureReason = safeMessage,
                failureHost = request.url.host,
                failureStatusCode = null
            )
            throw error
        }
    }
}
