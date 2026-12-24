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
import org.junit.Test

class FairUseBackoffEdgeCasesTest {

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
}
