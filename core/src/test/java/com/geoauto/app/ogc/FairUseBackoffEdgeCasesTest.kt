package com.geoauto.app.ogc

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class FairUseBackoffEdgeCasesTest {

    @Test
    fun longRetryAfterAndOriginDateAreHonoredPerHost() {
        var elapsed = 0L
        val gate = FairUseBackoffInterceptor(clockEpochMs = { 0L }, clockElapsedMs = { elapsed })
        val client = OkHttpClient.Builder().addInterceptor(gate).addInterceptor { chain ->
            val request = chain.request()
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(429).message("Limited")
                .header("Date", "Sun, 27 Dec 2026 11:00:00 GMT")
                .header("Retry-After", if (request.url.host == "long.test") "900" else "Sun, 27 Dec 2026 11:06:00 GMT")
                .body("".toResponseBody()).build()
        }.build()
        val numeric = Request.Builder().url("https://long.test/").build()
        val date = Request.Builder().url("https://date.test/").build()
        client.newCall(numeric).execute().close()
        assertTrue(!gate.isCoolingDown(date.url))
        client.newCall(date).execute().close()
        elapsed = 359_999L
        assertTrue(gate.isCoolingDown(date.url))
        assertEquals(541, gate.remainingCooldownSeconds())
        elapsed = 360_000L
        assertTrue(!gate.isCoolingDown(date.url))
        assertTrue(gate.isCoolingDown(numeric.url))
    }

    @Test
    fun cooldownUsesElapsedTimeWhenWallClockChanges() {
        var wallMs = 1_700_000_000_000L
        var elapsedMs = 10_000L
        val interceptor = FairUseBackoffInterceptor(clockEpochMs = { wallMs }, clockElapsedMs = { elapsedMs })
        var upstreamCalls = 0
        val client = OkHttpClient.Builder().addInterceptor(interceptor).addInterceptor(Interceptor { chain ->
            upstreamCalls++
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(429).message("Too Many Requests").header("Retry-After", "30")
                .body("limited".toResponseBody("text/plain".toMediaType())).build()
        }).build()
        val request = Request.Builder().url("https://example.test/").build()
        client.newCall(request).execute().close()
        wallMs += 3_600_000L
        elapsedMs += 5_000L
        assertEquals(25, interceptor.remainingCooldownSeconds())
        client.newCall(request).execute().close()
        assertEquals(1, upstreamCalls)
        wallMs -= 7_200_000L
        elapsedMs += 26_000L
        assertNull(interceptor.remainingCooldownSeconds())
        client.newCall(request).execute().close()
        assertEquals(2, upstreamCalls)
    }

    @Test
    fun cooldownKeysAreIsolatedByPort() {
        var nowMs = 1_700_000_000_000L
        val interceptor = FairUseBackoffInterceptor(clockEpochMs = { nowMs }, clockElapsedMs = { nowMs })
        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                val port = chain.request().url.port
                val code = if (port == 8080) 429 else 200
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 429) "Too Many Requests" else "OK")
                    .header("Retry-After", " 30 ")
                    .body("body".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        client.newCall(Request.Builder().url("https://api.example.test:8080/a").build()).execute().use {
            assertEquals(429, it.code)
        }
        client.newCall(Request.Builder().url("https://api.example.test:9090/b").build()).execute().use {
            assertEquals(200, it.code)
        }
        assertEquals(1, interceptor.trackedCooldownHostCount())
    }

    @Test
    fun activeCooldownTracksLongestRemainingHost() {
        var nowMs = 1_700_000_000_000L
        val interceptor = FairUseBackoffInterceptor(clockEpochMs = { nowMs }, clockElapsedMs = { nowMs })
        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                val retry = if (chain.request().url.host == "long.example.test") "120" else "15"
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(429)
                    .message("Too Many Requests")
                    .header("Retry-After", retry)
                    .body("limited".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        client.newCall(Request.Builder().url("https://long.example.test/a").build()).execute().close()
        client.newCall(Request.Builder().url("https://short.example.test/b").build()).execute().close()

        val active = interceptor.activeCooldown.value
        assertNotNull(active)
        assertEquals("long.example.test", active!!.host)
        assertEquals(120, interceptor.remainingCooldownSeconds())

        nowMs += 121_000L
        assertNull(interceptor.remainingCooldownSeconds())
    }

    @Test
    fun onlyIfCachedDiskReadsBypassHostCooldown() {
        val nowMs = 1_700_000_000_000L
        val interceptor = FairUseBackoffInterceptor(clockEpochMs = { nowMs }, clockElapsedMs = { nowMs })
        var downstreamCalls = 0
        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                downstreamCalls++
                val code = if (chain.request().cacheControl.onlyIfCached) 200 else 429
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "Too Many Requests")
                    .header("Retry-After", "60")
                    .body("tile".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        client.newCall(Request.Builder().url("https://mesonet.agron.iastate.edu/tile.png").build()).execute().use {
            assertEquals(429, it.code)
        }
        // Network call is blocked by local cooldown:
        client.newCall(Request.Builder().url("https://mesonet.agron.iastate.edu/tile.png").build()).execute().use {
            assertEquals(429, it.code)
        }
        assertEquals(1, downstreamCalls)

        // Local disk-cache fallback (only-if-cached) is allowed through to OkHttp's CacheInterceptor:
        client.newCall(
            Request.Builder()
                .url("https://mesonet.agron.iastate.edu/tile.png")
                .cacheControl(okhttp3.CacheControl.FORCE_CACHE)
                .build()
        ).execute().use {
            assertEquals(200, it.code)
        }
        assertEquals(2, downstreamCalls)
    }

    @Test
    fun shorterRetryAfterOrIoFailureDoesNotShortenActiveLongerCooldown() {
        val wallMs = 1_700_000_000_000L
        var elapsedMs = 5_000L
        val interceptor = FairUseBackoffInterceptor(clockEpochMs = { wallMs }, clockElapsedMs = { elapsedMs })

        val gate = CountDownLatch(1)
        val inFlight = CountDownLatch(1)
        val callCount = AtomicInteger(0)

        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                val n = callCount.incrementAndGet()
                if (n == 1) {
                    inFlight.countDown()
                    gate.await(5, TimeUnit.SECONDS)
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(429)
                        .message("Too Many Requests")
                        .header("Retry-After", "10")
                        .body("short".toResponseBody("text/plain".toMediaType()))
                        .build()
                } else {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(429)
                        .message("Too Many Requests")
                        .header("Retry-After", "120")
                        .body("long".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
            })
            .build()

        val executor = Executors.newSingleThreadExecutor()
        try {
            val request = Request.Builder().url("https://race.example.test/data").build()
            val firstFuture = executor.submit {
                client.newCall(request).execute().close()
            }
            assertTrue(inFlight.await(5, TimeUnit.SECONDS))

            // Second request returns first and sets a 120s cooldown.
            client.newCall(request).execute().close()
            val expectedExpiry = wallMs + 120_000L
            assertEquals(120, interceptor.remainingCooldownSeconds())
            assertEquals(expectedExpiry, interceptor.activeCooldown.value?.retryUntilEpochMs)

            // First request finishes later with a shorter 10s Retry-After; must NOT shorten the 120s cooldown.
            gate.countDown()
            firstFuture.get(5, TimeUnit.SECONDS)

            assertEquals(120, interceptor.remainingCooldownSeconds())
            assertEquals(expectedExpiry, interceptor.activeCooldown.value?.retryUntilEpochMs)
            assertEquals(listOf(BackoffCooldownState("race.example.test", expectedExpiry)), interceptor.activeCooldowns())

            // Advancing slightly should still preserve the longer cooldown expiry.
            elapsedMs += 10_000L
            assertEquals(110, interceptor.remainingCooldownSeconds())
            assertEquals(expectedExpiry, interceptor.activeCooldown.value?.retryUntilEpochMs)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun concurrentIoFailureCooldownDoesNotShortenActiveLongerRetryAfter() {
        val wallMs = 1_700_000_000_000L
        val elapsedMs = 20_000L
        val interceptor = FairUseBackoffInterceptor(clockEpochMs = { wallMs }, clockElapsedMs = { elapsedMs })

        val failureGate = CountDownLatch(1)
        val failuresInFlight = CountDownLatch(FairUseBackoffInterceptor.CONSECUTIVE_IO_FAILURE_THRESHOLD)
        val callCount = AtomicInteger(0)

        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                val n = callCount.incrementAndGet()
                if (n <= FairUseBackoffInterceptor.CONSECUTIVE_IO_FAILURE_THRESHOLD) {
                    failuresInFlight.countDown()
                    failureGate.await(5, TimeUnit.SECONDS)
                    throw IOException("timeout #$n")
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(429)
                    .message("Too Many Requests")
                    .header("Retry-After", "180")
                    .body("long".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        val executor = Executors.newFixedThreadPool(FairUseBackoffInterceptor.CONSECUTIVE_IO_FAILURE_THRESHOLD)
        try {
            val request = Request.Builder().url("https://io-race.example.test/data").build()
            val futures = (1..FairUseBackoffInterceptor.CONSECUTIVE_IO_FAILURE_THRESHOLD).map {
                executor.submit {
                    runCatching { client.newCall(request).execute().close() }
                }
            }
            assertTrue(failuresInFlight.await(5, TimeUnit.SECONDS))

            // Establish a 180s Retry-After cooldown while the 3 IO requests are still in flight.
            client.newCall(request).execute().close()
            val expectedExpiry = wallMs + 180_000L
            assertEquals(180, interceptor.remainingCooldownSeconds())
            assertEquals(expectedExpiry, interceptor.activeCooldown.value?.retryUntilEpochMs)

            // Release the 3 IO failures (which would otherwise trip a 60s cooldown).
            failureGate.countDown()
            futures.forEach { it.get(5, TimeUnit.SECONDS) }

            assertEquals(180, interceptor.remainingCooldownSeconds())
            assertEquals(expectedExpiry, interceptor.activeCooldown.value?.retryUntilEpochMs)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun unifiedCooldownExpiryEpochStaysConsistentAndCleansUpOnExpiry() {
        var wallMs = 1_700_000_000_000L
        var elapsedMs = 1_000L
        val interceptor = FairUseBackoffInterceptor(clockEpochMs = { wallMs }, clockElapsedMs = { elapsedMs })

        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(429)
                    .message("Too Many Requests")
                    .header("Retry-After", "45")
                    .body("limited".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        client.newCall(Request.Builder().url("https://unified.example.test/a").build()).execute().close()
        val expectedExpiry = wallMs + 45_000L
        assertEquals(1, interceptor.trackedCooldownHostCount())

        // Even if the wall clock jumps forward while elapsed time has not expired,
        // retryUntilEpochMs stays tied to the original unified HostCooldown record.
        wallMs += 500_000L
        elapsedMs += 10_000L
        assertEquals(expectedExpiry, interceptor.activeCooldown.value?.retryUntilEpochMs)
        assertEquals(listOf(BackoffCooldownState("unified.example.test", expectedExpiry)), interceptor.activeCooldowns())
        assertEquals(35, interceptor.remainingCooldownSeconds())

        // Once elapsed time passes expiry, remainingCooldownSeconds cleans up the unified map and flow.
        elapsedMs += 36_000L
        assertNull(interceptor.remainingCooldownSeconds())
        assertNull(interceptor.activeCooldown.value)
        assertEquals(emptyList<BackoffCooldownState>(), interceptor.activeCooldowns())
        assertEquals(0, interceptor.trackedCooldownHostCount())
    }

    @Test
    fun threeConsecutiveIoFailuresTripCooldownOnceAndResetProperly() {
        var wallMs = 1_700_000_000_000L
        var elapsedMs = 1_000L
        val interceptor = FairUseBackoffInterceptor(clockEpochMs = { wallMs }, clockElapsedMs = { elapsedMs })

        var shouldFail = true
        val upstreamCalls = AtomicInteger(0)
        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                upstreamCalls.incrementAndGet()
                if (shouldFail) throw IOException("boom")
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("ok".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        val request = Request.Builder().url("https://flaky.example.test/tile").build()

        // 2 failures do not trip cooldown; a success resets the counter.
        repeat(2) { runCatching { client.newCall(request).execute().close() } }
        assertNull(interceptor.activeCooldown.value)
        shouldFail = false
        client.newCall(request).execute().use { assertEquals(200, it.code) }
        assertEquals(3, upstreamCalls.get())

        // 2 more failures after the reset still must NOT trip cooldown.
        shouldFail = true
        repeat(2) { runCatching { client.newCall(request).execute().close() } }
        assertNull(interceptor.activeCooldown.value)
        assertEquals(0, interceptor.trackedCooldownHostCount())

        // 3rd consecutive failure trips cooldown (60s).
        runCatching { client.newCall(request).execute().close() }
        assertEquals(60, interceptor.remainingCooldownSeconds())
        assertEquals(1, interceptor.trackedCooldownHostCount())
        assertEquals(6, upstreamCalls.get())

        // While cooldown is active, requests are rejected locally without hitting upstream.
        client.newCall(request).execute().use {
            assertEquals(429, it.code)
            assertEquals("local", it.header(FairUseBackoffInterceptor.HEADER_LOCAL_COOLDOWN))
        }
        assertEquals(6, upstreamCalls.get())

        // After cooldown expires, counter was already reset so 1 failure does not re-trip cooldown.
        elapsedMs += 61_000L
        wallMs += 61_000L
        runCatching { client.newCall(request).execute().close() }
        assertEquals(7, upstreamCalls.get())
        assertNull(interceptor.remainingCooldownSeconds())
        assertEquals(0, interceptor.trackedCooldownHostCount())
    }

    @Test
    fun trackedCooldownHostCountNeverExceedsMaxTrackedHostsUnderConcurrency() {
        val wallMs = 1_700_000_000_000L
        val elapsedMs = 10_000L
        val interceptor = FairUseBackoffInterceptor(clockEpochMs = { wallMs }, clockElapsedMs = { elapsedMs })
        val totalHosts = FairUseBackoffInterceptor.MAX_TRACKED_HOSTS + 64

        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(429)
                    .message("Too Many Requests")
                    .header("Retry-After", "60")
                    .body("limited".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        val startGate = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(8)
        try {
            val futures = (0 until totalHosts).map { index ->
                executor.submit {
                    startGate.await(5, TimeUnit.SECONDS)
                    client.newCall(
                        Request.Builder().url("https://host-$index.example.test/data").build()
                    ).execute().close()
                    assertTrue(interceptor.trackedCooldownHostCount() <= FairUseBackoffInterceptor.MAX_TRACKED_HOSTS)
                }
            }
            startGate.countDown()
            futures.forEach { it.get(10, TimeUnit.SECONDS) }
            assertEquals(FairUseBackoffInterceptor.MAX_TRACKED_HOSTS, interceptor.trackedCooldownHostCount())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun untrustedRedirectTargetHostDoesNotSkewEstimatedServerNowMs() {
        val wallMs = 1_700_000_000_000L
        val skewedDate = DateTimeFormatter.RFC_1123_DATE_TIME
            .withZone(ZoneOffset.UTC)
            .format(Instant.ofEpochMilli(wallMs + 7_200_000L))
        val interceptor = FairUseBackoffInterceptor(clockEpochMs = { wallMs }, clockElapsedMs = { 5_000L })

        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                val redirectRequest = Request.Builder()
                    .url("https://untrusted.example.test/redirect")
                    .build()
                val networkResponse = Response.Builder()
                    .request(redirectRequest)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Date", skewedDate)
                    .build()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Date", skewedDate)
                    .networkResponse(networkResponse)
                    .body("ok".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        client.newCall(Request.Builder().url("https://api.weather.gov/points/40,-105").build())
            .execute()
            .use { assertEquals(200, it.code) }

        assertEquals(wallMs, interceptor.estimatedServerNowMs())
    }

    @Test(expected = IllegalArgumentException::class)
    fun isFrameStaleRejectsNegativeMaxLagMs() {
        val interceptor = FairUseBackoffInterceptor(clockEpochMs = { 1_700_000_000_000L })
        interceptor.isFrameStale(frameTimestampEpochMs = 1_700_000_000_000L, maxLagMs = -1L)
    }

    @Test
    fun estimatedServerNowMsPrefersInjectedServerClockProvider() {
        val deviceNow = 1_700_000_000_000L
        val sharedServerNow = deviceNow + 45_000L
        val interceptor = FairUseBackoffInterceptor(
            clockEpochMs = { deviceNow },
            serverClockNowMs = { sharedServerNow },
        )
        assertEquals(sharedServerNow, interceptor.estimatedServerNowMs())
        assertTrue(interceptor.isFrameStale(sharedServerNow - 600_000L))
    }

    @Test
    fun expiredCooldownAllowsSingleHalfOpenProbeAndBlocksConcurrentStampede() {
        var wallMs = 1_700_000_000_000L
        var elapsedMs = 1_000L
        val interceptor = FairUseBackoffInterceptor(clockEpochMs = { wallMs }, clockElapsedMs = { elapsedMs })

        val probeStarted = CountDownLatch(1)
        val releaseProbe = CountDownLatch(1)
        val upstreamCalls = AtomicInteger(0)
        val returnCode = AtomicInteger(429)

        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                val callNum = upstreamCalls.incrementAndGet()
                if (callNum == 2) {
                    probeStarted.countDown()
                    releaseProbe.await(5, TimeUnit.SECONDS)
                }
                val code = returnCode.get()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "Too Many Requests")
                    .header("Retry-After", "10")
                    .body("body".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        val request = Request.Builder().url("https://halfopen.example.test/tile").build()

        // Initial 429 trips a 10s cooldown.
        client.newCall(request).execute().use { assertEquals(429, it.code) }
        assertEquals(1, upstreamCalls.get())

        // Advance past cooldown expiry so the next call becomes the single half-open probe.
        elapsedMs += 11_000L
        wallMs += 11_000L
        assertNull(interceptor.remainingCooldownSeconds())
        assertTrue(interceptor.activeCooldowns().isEmpty())
        returnCode.set(200)

        val executor = Executors.newSingleThreadExecutor()
        try {
            val probeFuture = executor.submit<Int> {
                client.newCall(request).execute().use { it.code }
            }
            assertTrue(probeStarted.await(5, TimeUnit.SECONDS))

            // Concurrent caller while probe is in flight must get synthetic 429 with local marker.
            client.newCall(request).execute().use {
                assertEquals(429, it.code)
                assertEquals("local", it.header(FairUseBackoffInterceptor.HEADER_LOCAL_COOLDOWN))
                assertEquals("1", it.header("Retry-After"))
            }
            assertEquals(2, upstreamCalls.get())

            // Release probe (200 OK); subsequent requests proceed normally.
            releaseProbe.countDown()
            assertEquals(200, probeFuture.get(5, TimeUnit.SECONDS))

            client.newCall(request).execute().use { assertEquals(200, it.code) }
            assertEquals(3, upstreamCalls.get())
        } finally {
            releaseProbe.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun halfOpenProbeFailureReleasesGateAndReTrippedProbeRestoresCooldown() {
        var wallMs = 1_700_000_000_000L
        var elapsedMs = 2_000L
        val interceptor = FairUseBackoffInterceptor(clockEpochMs = { wallMs }, clockElapsedMs = { elapsedMs })

        val probeStarted = CountDownLatch(1)
        val releaseProbe = CountDownLatch(1)
        val upstreamCalls = AtomicInteger(0)
        val mode = java.util.concurrent.atomic.AtomicReference("429")

        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                val callNum = upstreamCalls.incrementAndGet()
                if (callNum == 2) {
                    probeStarted.countDown()
                    releaseProbe.await(5, TimeUnit.SECONDS)
                    throw IOException("probe network failure")
                }
                if (mode.get() == "429") {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(429)
                        .message("Too Many Requests")
                        .header("Retry-After", "10")
                        .body("limited".toResponseBody("text/plain".toMediaType()))
                        .build()
                } else {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("ok".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
            })
            .build()

        val request = Request.Builder().url("https://halfopen-fail.example.test/tile").build()

        // Trip initial 10s cooldown.
        client.newCall(request).execute().use { assertEquals(429, it.code) }

        // Expire cooldown and launch a failing IO probe.
        elapsedMs += 11_000L
        wallMs += 11_000L
        val executor = Executors.newSingleThreadExecutor()
        try {
            val probeFuture = executor.submit<Result<Int>> {
                runCatching { client.newCall(request).execute().use { it.code } }
            }
            assertTrue(probeStarted.await(5, TimeUnit.SECONDS))

            // Concurrent caller blocked by half-open gate.
            client.newCall(request).execute().use {
                assertEquals(429, it.code)
                assertEquals("local", it.header(FairUseBackoffInterceptor.HEADER_LOCAL_COOLDOWN))
                assertEquals("1", it.header("Retry-After"))
            }

            // Release probe to throw IOException; gate must be released cleanly.
            releaseProbe.countDown()
            assertTrue(probeFuture.get(5, TimeUnit.SECONDS).isFailure)

            // Next request reaches upstream (not stuck in half-open) and re-trips cooldown on 429.
            client.newCall(request).execute().use {
                assertEquals(429, it.code)
                assertNull(it.header(FairUseBackoffInterceptor.HEADER_LOCAL_COOLDOWN))
            }
            assertEquals(10, interceptor.remainingCooldownSeconds())
            assertEquals(3, upstreamCalls.get())

            // After cooldown expires again, 200 OK succeeds cleanly.
            mode.set("200")
            elapsedMs += 11_000L
            wallMs += 11_000L
            client.newCall(request).execute().use { assertEquals(200, it.code) }
            assertEquals(4, upstreamCalls.get())
        } finally {
            releaseProbe.countDown()
            executor.shutdownNow()
        }
    }
}
