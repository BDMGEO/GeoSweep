package com.geoauto.app.ogc

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class FairUseBackoffInterceptorCoverageTest {

    @Test
    fun consecutiveIoFailuresEvictTrackedHostWhenAtMaxTrackedHosts() {
        val nowMs = 1_700_000_000_000L
        val interceptor = FairUseBackoffInterceptor(
            clockEpochMs = { nowMs },
            clockElapsedMs = { nowMs },
        )
        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor {
                throw IOException("simulated failure")
            })
            .build()

        // Fill consecutiveIoFailuresByHost to MAX_TRACKED_HOSTS (1 failure each, no cooldown yet).
        for (i in 0 until FairUseBackoffInterceptor.MAX_TRACKED_HOSTS) {
            assertThrows(IOException::class.java) {
                client.newCall(Request.Builder().url("https://io-host-$i.example.test/tile").build())
                    .execute()
                    .close()
            }
        }
        assertEquals(0, interceptor.trackedCooldownHostCount())

        // Hitting an existing tracked host while at capacity takes the !containsKey == false branch.
        assertThrows(IOException::class.java) {
            client.newCall(Request.Builder().url("https://io-host-0.example.test/tile").build())
                .execute()
                .close()
        }
        assertEquals(0, interceptor.trackedCooldownHostCount())

        // Hitting a brand-new host at capacity evicts an existing victim entry before recording 1 failure.
        val overflowRequest = Request.Builder().url("https://io-overflow.example.test/tile").build()
        assertThrows(IOException::class.java) {
            client.newCall(overflowRequest).execute().close()
        }
        assertEquals(0, interceptor.trackedCooldownHostCount())

        // Two additional failures on the overflow host reach CONSECUTIVE_IO_FAILURE_THRESHOLD (3).
        repeat(FairUseBackoffInterceptor.CONSECUTIVE_IO_FAILURE_THRESHOLD - 1) {
            assertThrows(IOException::class.java) {
                client.newCall(overflowRequest).execute().close()
            }
        }
        assertTrue(interceptor.isCoolingDown(overflowRequest.url))
        assertEquals(1, interceptor.trackedCooldownHostCount())
    }

    @Test
    fun canceledCallIoExceptionDoesNotRecordConsecutiveFailure() {
        val nowMs = 1_700_000_000_000L
        val interceptor = FairUseBackoffInterceptor(
            clockEpochMs = { nowMs },
            clockElapsedMs = { nowMs },
        )
        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                chain.call().cancel()
                throw IOException("Canceled")
            })
            .build()

        val request = Request.Builder().url("https://canceled.example.test/tile").build()
        repeat(FairUseBackoffInterceptor.CONSECUTIVE_IO_FAILURE_THRESHOLD) {
            assertThrows(IOException::class.java) {
                client.newCall(request).execute().close()
            }
        }

        assertFalse(interceptor.isCoolingDown(request.url))
        assertNull(interceptor.remainingCooldownSeconds())
        assertEquals(0, interceptor.trackedCooldownHostCount())
    }

    @Test
    fun pureCacheHitWithoutOnlyIfCachedDoesNotResetConsecutiveIoFailures() {
        val nowMs = 1_700_000_000_000L
        val interceptor = FairUseBackoffInterceptor(
            clockEpochMs = { nowMs },
            clockElapsedMs = { nowMs },
        )
        var returnPureCacheHit = false
        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                if (!returnPureCacheHit) {
                    throw IOException("network unavailable")
                }
                val cached = Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .build()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .cacheResponse(cached)
                    .body("cached".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        val request = Request.Builder().url("https://cache-hit.example.test/tile").build()
        repeat(FairUseBackoffInterceptor.CONSECUTIVE_IO_FAILURE_THRESHOLD - 1) {
            assertThrows(IOException::class.java) {
                client.newCall(request).execute().close()
            }
        }

        // A pure cache hit (cacheResponse != null && networkResponse == null) must not reset failure count.
        returnPureCacheHit = true
        client.newCall(request).execute().use { assertEquals(200, it.code) }
        assertFalse(interceptor.isCoolingDown(request.url))

        // One more IOException completes the threshold and trips cooldown.
        returnPureCacheHit = false
        assertThrows(IOException::class.java) {
            client.newCall(request).execute().close()
        }
        assertTrue(interceptor.isCoolingDown(request.url))
        assertEquals(60, interceptor.remainingCooldownSeconds())
    }

    @Test
    fun revalidatedCacheAndNetworkResponseFromTrustedHostUpdatesServerClock() {
        val wallMs = 1_700_000_000_000L
        val serverDate = DateTimeFormatter.RFC_1123_DATE_TIME
            .withZone(ZoneOffset.UTC)
            .format(Instant.ofEpochMilli(wallMs + 120_000L))
        val retryAfterDate = DateTimeFormatter.RFC_1123_DATE_TIME
            .withZone(ZoneOffset.UTC)
            .format(Instant.ofEpochMilli(wallMs + 150_000L))

        val interceptor = FairUseBackoffInterceptor(
            clockEpochMs = { wallMs },
            clockElapsedMs = { 5_000L },
        )
        var nextCode = 200
        var nextDate: String? = serverDate
        var nextRetryAfter: String? = null
        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                val cached = Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .build()
                val network = Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(nextCode)
                    .message(if (nextCode == 200) "Not Modified" else "Bad Gateway")
                    .apply { nextDate?.let { header("Date", it) } }
                    .build()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(nextCode)
                    .message(if (nextCode == 200) "OK" else "Bad Gateway")
                    .cacheResponse(cached)
                    .networkResponse(network)
                    .apply { nextRetryAfter?.let { header("Retry-After", it) } }
                    .body("ok".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        // Revalidated response (cacheResponse != null && networkResponse != null) still updates skew.
        client.newCall(Request.Builder().url("https://geosweep.app/status").build())
            .execute()
            .use { assertEquals(200, it.code) }
        assertEquals(wallMs + 120_000L, interceptor.estimatedServerNowMs())

        // HTTP 502 with networkResponse Date uses originNow for HTTP-date Retry-After calculation.
        nextCode = 502
        nextRetryAfter = retryAfterDate
        client.newCall(Request.Builder().url("https://api.weather.gov/grid").build())
            .execute()
            .use { assertEquals(502, it.code) }
        assertEquals(30, interceptor.remainingCooldownSeconds())

        // Trusted host without Date header leaves skew unchanged.
        nextCode = 200
        nextDate = null
        nextRetryAfter = null
        client.newCall(Request.Builder().url("https://geosweep.app/no-date").build())
            .execute()
            .use { assertEquals(200, it.code) }
        assertEquals(wallMs + 120_000L, interceptor.estimatedServerNowMs())
    }

    @Test
    fun concurrentLongerRetryAfterExtendsExistingCooldownAndReusesSlotAtCapacity() {
        val wallMs = 1_700_000_000_000L
        val elapsedMs = 10_000L
        val interceptor = FairUseBackoffInterceptor(
            clockEpochMs = { wallMs },
            clockElapsedMs = { elapsedMs },
        )

        val firstInFlight = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                val retryAfter = chain.request().header("X-Test-Retry-After") ?: "60"
                if (chain.request().header("X-Hold") == "true") {
                    firstInFlight.countDown()
                    releaseFirst.await(5, TimeUnit.SECONDS)
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(429)
                    .message("Too Many Requests")
                    .header("Retry-After", retryAfter)
                    .body("limited".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        // Pre-populate MAX_TRACKED_HOSTS - 1 hosts.
        for (i in 1 until FairUseBackoffInterceptor.MAX_TRACKED_HOSTS) {
            client.newCall(
                Request.Builder()
                    .url("https://cap-$i.example.test/data")
                    .header("X-Test-Retry-After", "60")
                    .build()
            ).execute().close()
        }
        assertEquals(FairUseBackoffInterceptor.MAX_TRACKED_HOSTS - 1, interceptor.trackedCooldownHostCount())

        val executor = Executors.newSingleThreadExecutor()
        try {
            // Request A for cap-0 pauses upstream before returning a 120s Retry-After.
            val longerFuture = executor.submit {
                client.newCall(
                    Request.Builder()
                        .url("https://cap-0.example.test/data")
                        .header("X-Hold", "true")
                        .header("X-Test-Retry-After", "120")
                        .build()
                ).execute().close()
            }
            assertTrue(firstInFlight.await(5, TimeUnit.SECONDS))

            // Request B for cap-0 completes first with a 10s Retry-After, bringing tracked count to 256.
            client.newCall(
                Request.Builder()
                    .url("https://cap-0.example.test/data")
                    .header("X-Test-Retry-After", "10")
                    .build()
            ).execute().close()
            assertEquals(FairUseBackoffInterceptor.MAX_TRACKED_HOSTS, interceptor.trackedCooldownHostCount())
            assertEquals(60, interceptor.remainingCooldownSeconds())

            // Releasing Request A updates existing cap-0 entry at full capacity (10s <= 120s).
            releaseFirst.countDown()
            longerFuture.get(5, TimeUnit.SECONDS)

            assertEquals(FairUseBackoffInterceptor.MAX_TRACKED_HOSTS, interceptor.trackedCooldownHostCount())
            assertEquals(120, interceptor.remainingCooldownSeconds())
            assertEquals("cap-0.example.test", interceptor.activeCooldown.value?.host)
        } finally {
            releaseFirst.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun evictExpiredAndBoundCooldownsPurgesExpiredEntriesBeforeEvictingActiveHosts() {
        var wallMs = 1_700_000_000_000L
        var elapsedMs = 1_000L
        val interceptor = FairUseBackoffInterceptor(
            clockEpochMs = { wallMs },
            clockElapsedMs = { elapsedMs },
        )

        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                val retryAfter = chain.request().header("X-Test-Retry-After") ?: "60"
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(429)
                    .message("Too Many Requests")
                    .header("Retry-After", retryAfter)
                    .body("limited".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        // 100 short-lived cooldowns (5s) + 156 longer cooldowns (60s) = 256 tracked hosts.
        for (i in 0 until 100) {
            client.newCall(
                Request.Builder()
                    .url("https://exp-$i.example.test/tile")
                    .header("X-Test-Retry-After", "5")
                    .build()
            ).execute().close()
        }
        for (i in 0 until FairUseBackoffInterceptor.MAX_TRACKED_HOSTS - 100) {
            client.newCall(
                Request.Builder()
                    .url("https://act-$i.example.test/tile")
                    .header("X-Test-Retry-After", "60")
                    .build()
            ).execute().close()
        }

        // Advance past the 5s cooldowns while the 60s cooldowns remain active.
        elapsedMs += 10_000L
        wallMs += 10_000L

        // Adding a 257th host triggers removeIf: expired entries return true (purged), active return false (kept).
        client.newCall(
            Request.Builder()
                .url("https://fresh-after-expiry.example.test/tile")
                .header("X-Test-Retry-After", "60")
                .build()
        ).execute().close()

        assertEquals(FairUseBackoffInterceptor.MAX_TRACKED_HOSTS - 100 + 1, interceptor.trackedCooldownHostCount())
        assertFalse(interceptor.isCoolingDown("https://exp-0.example.test/tile".toHttpUrl()))
        assertTrue(interceptor.isCoolingDown("https://act-0.example.test/tile".toHttpUrl()))
        assertTrue(interceptor.isCoolingDown("https://fresh-after-expiry.example.test/tile".toHttpUrl()))
    }

    @Test
    fun defensiveBlankHostEmptyRefreshAndEmptyCooldownMapCleanupBranchesWork() {
        val interceptor = FairUseBackoffInterceptor(
            clockEpochMs = { 1_700_000_000_000L },
            clockElapsedMs = { 1_000L },
        )

        val refreshMethod = FairUseBackoffInterceptor::class.java
            .getDeclaredMethod("refreshActiveCooldownLocked", Long::class.javaPrimitiveType)
            .apply { isAccessible = true }
        val tripMethod = FairUseBackoffInterceptor::class.java
            .getDeclaredMethod(
                "tripCooldownLocked",
                String::class.java,
                String::class.java,
                Long::class.javaPrimitiveType,
                Long::class.javaPrimitiveType,
            )
            .apply { isAccessible = true }
        val cooldownsField = FairUseBackoffInterceptor::class.java
            .getDeclaredField("cooldownsByHost")
            .apply { isAccessible = true }

        // Empty cooldownsByHost during refreshActiveCooldownLocked exercises maxByOrNull == null.
        refreshMethod.invoke(interceptor, 1_000L)
        assertNull(interceptor.activeCooldown.value)

        // Blank host falls back to hostKey.substringBeforeLast(':'), and blank prefix falls back to hostKey.
        tripMethod.invoke(interceptor, "", "derived.example.test:443", 1_000L, 15L)
        assertEquals("derived.example.test", interceptor.activeCooldown.value?.host)

        tripMethod.invoke(interceptor, "   ", ":443", 1_000L, 30L)
        assertEquals(":443", interceptor.activeCooldown.value?.host)

        // If cooldownsByHost is emptied while activeCooldown is still populated, remainingCooldownSeconds resets it.
        @Suppress("UNCHECKED_CAST")
        val map = cooldownsField.get(interceptor) as ConcurrentHashMap<String, *>
        map.clear()
        assertNull(interceptor.remainingCooldownSeconds())
        assertNull(interceptor.activeCooldown.value)
    }
}
