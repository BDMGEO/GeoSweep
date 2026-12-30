package com.geoauto.app.networking

import com.geoauto.app.catalog.CatalogLayer
import com.geoauto.app.catalog.CatalogRateLimitPolicy
import com.geoauto.app.data.DefaultEndpoints
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class IemRequestPacerTest {
    private fun radar(minute: String) = Request.Builder().url(
        DefaultEndpoints.IEM_RADAR_WMS_ENDPOINT + "?REQUEST=GetMap&TIME=2026-12-05T12:${minute}:00Z"
    ).build()

    @Test
    fun queuedLatestBeatsHistoryAndSharedCapHoldsUntilCompletion() {
        val clock = AtomicLong()
        val pacer = IemRequestPacer(clock::get)
        pacer.configure(listOf(CatalogLayer(
            id = "radar", title = "Radar", protocol = "XYZ_TEMPORAL", attribution = "IEM",
            tileUrlTemplate = DefaultEndpoints.IEM_RADAR_XYZ_TEMPLATE,
            rateLimitPolicy = CatalogRateLimitPolicy(2, 1),
        )))
        val pool = Executors.newFixedThreadPool(2)
        val sent = java.util.concurrent.CopyOnWriteArrayList<String>()
        val queued = CountDownLatch(2)
        try {
            val jobs = pacer.runPaced(Request.Builder().url(DefaultEndpoints.IEM_RADAR_METADATA).build(), { false }) {
                listOf("05", "55").map { minute ->
                    pool.submit {
                        var first = true
                        pacer.runPaced(radar(minute), {
                            if (first) queued.countDown()
                            first = false
                            false
                        }) {
                            sent.add(minute)
                            clock.addAndGet(500_000_000)
                        }
                    }
                }.also {
                    assertTrue(queued.await(3, TimeUnit.SECONDS))
                    clock.set(500_000_000)
                    assertTrue(sent.isEmpty())
                }
            }
            jobs.forEach { it.get(3, TimeUnit.SECONDS) }
            assertEquals(listOf("55", "05"), sent)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun idleTimeNeverBuysABurstAndCancellationDoesNotConsumeASlot() {
        val clock = AtomicLong()
        val pacer = IemRequestPacer(clock::get)
        val request = radar("30")
        val starts = mutableListOf<Long>()
        repeat(2) {
            pacer.runPaced(request, { false }) { starts.add(clock.get()) }
            clock.addAndGet(10_000_000_000)
        }
        clock.set(10_249_999_999)
        var checks = 0
        try {
            pacer.runPaced(request, { ++checks > 1 }) { error("Too early") }
            error("Expected cancellation")
        } catch (_: IOException) {
            assertEquals(2, checks)
        }
        clock.incrementAndGet()
        pacer.runPaced(request, { false }) { starts.add(clock.get()) }
        assertEquals(listOf(0L, 10_000_000_000L, 10_250_000_000L), starts)
        val other = Request.Builder().url("https://example.test/tiles/1/1/1").build()
        pacer.runPaced(other, { error("Unrelated host was queued") }) {}
    }
}
