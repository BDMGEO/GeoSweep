package com.geoauto.app.networking

import com.geoauto.app.catalog.CatalogLayer
import com.geoauto.app.catalog.CatalogRateLimitPolicy
import com.geoauto.app.data.DefaultEndpoints
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.IOException
import java.io.InterruptedIOException
import java.time.Instant
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** One budget for all IEM layers and surfaces. Wait only on OkHttp workers, before backoff. */
internal class IemRequestPacer(
    private val nanoTime: () -> Long = System::nanoTime,
) {
    private class Waiting(val timestamp: Instant)
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private val queue = mutableListOf<Waiting>()
    private var running = 0
    private var lastStart: Long? = null
    private var limits = CatalogRateLimitPolicy()

    fun configure(layers: List<CatalogLayer>) {
        val policies = layers.filter {
            it.tileUrlTemplate?.toHttpUrlOrNull()?.host == DefaultEndpoints.IEM_RADAR_HOST
        }.map { it.rateLimitPolicy } + CatalogRateLimitPolicy()
        lock.withLock {
            limits = CatalogRateLimitPolicy(
                policies.minOf { it.maxRequestsPerSecond }.coerceAtLeast(1),
                policies.minOf { it.concurrencyCap }.coerceAtLeast(1),
            )
            changed.signalAll()
        }
    }

    fun applies(request: Request): Boolean =
        request.url.host == DefaultEndpoints.IEM_RADAR_HOST && !request.cacheControl.onlyIfCached

    fun <T> runPaced(request: Request, canceled: () -> Boolean, send: () -> T): T {
        if (!applies(request)) return send()
        val priority = when {
            request.url.toString() == DefaultEndpoints.IEM_RADAR_METADATA -> Instant.MAX
            else -> SixHourImageryCachePolicy.extractFrameTimestamp(request.url) ?: Instant.MIN
        }
        try {
            acquire(Waiting(priority), canceled)
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException("Interrupted waiting for IEM")
        }
        return try {
            send()
        } finally {
            lock.withLock {
                running--
                changed.signalAll()
            }
        }
    }

    private fun acquire(entry: Waiting, canceled: () -> Boolean) = lock.withLock {
        queue.add(entry)
        try {
            while (true) {
                if (canceled()) throw IOException("Canceled")
                val now = nanoTime()
                val interval = 1L + 999_999_999L / limits.maxRequestsPerSecond
                val remaining = lastStart?.let { interval - (now - it) } ?: 0L
                // The first equal timestamp wins. Never accumulate burst credits while idle.
                if (running < limits.concurrencyCap && remaining <= 0 &&
                    queue.maxByOrNull { it.timestamp } === entry
                ) {
                    lastStart = now
                    running++
                    return@withLock
                }
                val poll = 50_000_000L
                changed.awaitNanos(if (remaining > 0) minOf(poll, remaining) else poll)
            }
        } finally {
            queue.remove(entry)
            changed.signalAll()
        }
    }
}
