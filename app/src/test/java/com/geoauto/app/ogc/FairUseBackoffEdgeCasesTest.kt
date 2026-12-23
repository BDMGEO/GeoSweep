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
    fun cooldownKeysAreIsolatedByPort() {
        var nowMs = 1_700_000_000_000L
        val interceptor = FairUseBackoffInterceptor(clockEpochMs = { nowMs })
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
        val interceptor = FairUseBackoffInterceptor(clockEpochMs = { nowMs })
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
}
