package com.geoauto.app.networking

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class ServerClockInterceptorCoverageTest {

    private fun rfc1123(epochMs: Long): String =
        DateTimeFormatter.RFC_1123_DATE_TIME
            .withZone(ZoneOffset.UTC)
            .format(Instant.ofEpochMilli(epochMs))

    @Test
    fun pureCacheHitDoesNotUpdateServerClock() {
        val deviceMs = 1_700_000_000_000L
        val interceptor = ServerClockInterceptor(clockEpochMs = { deviceMs })
        val cachedDate = rfc1123(deviceMs + 30_000L)

        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                val cached = Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Date", cachedDate)
                    .build()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .cacheResponse(cached)
                    .header("Date", cachedDate)
                    .body("cached".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        client.newCall(Request.Builder().url("https://geosweep.app/cached").build())
            .execute()
            .use { response ->
                assertEquals(200, response.code)
            }

        assertEquals(0L, interceptor.serverClockOffsetMs)
        assertEquals(deviceMs, interceptor.estimatedServerNowMs())
    }

    @Test
    fun networkResponseDateTakesPrecedenceOverOuterResponse() {
        val deviceMs = 1_700_000_000_000L
        val interceptor = ServerClockInterceptor(clockEpochMs = { deviceMs })
        val cachedDate = rfc1123(deviceMs - 10_000L)
        val networkDate = rfc1123(deviceMs + 45_000L)

        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                val cached = Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Date", cachedDate)
                    .build()
                val network = Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(304)
                    .message("Not Modified")
                    .header("Date", networkDate)
                    .build()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .cacheResponse(cached)
                    .networkResponse(network)
                    .header("Date", cachedDate)
                    .body("revalidated".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        client.newCall(Request.Builder().url("https://geosweep.app/revalidated").build())
            .execute()
            .use { response ->
                assertEquals(200, response.code)
            }

        assertEquals(45_000L, interceptor.serverClockOffsetMs)
        assertEquals(deviceMs + 45_000L, interceptor.estimatedServerNowMs())
    }

    @Test
    fun redirectFromTrustedHostToUntrustedSourceHostDoesNotUpdateServerClock() {
        val deviceMs = 1_700_000_000_000L
        val interceptor = ServerClockInterceptor(clockEpochMs = { deviceMs })
        val serverDate = rfc1123(deviceMs + 30_000L)

        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor {
                val untrustedRequest = Request.Builder()
                    .url("https://untrusted.example.test/target")
                    .build()
                val network = Response.Builder()
                    .request(untrustedRequest)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Date", serverDate)
                    .build()
                Response.Builder()
                    .request(untrustedRequest)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .networkResponse(network)
                    .header("Date", serverDate)
                    .body("redirected".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        client.newCall(Request.Builder().url("https://geosweep.app/redirect").build())
            .execute()
            .use { response ->
                assertEquals(200, response.code)
            }

        assertEquals(0L, interceptor.serverClockOffsetMs)
    }

    @Test
    fun trustedResponseWithoutDateHeaderLeavesServerClockUnchanged() {
        val deviceMs = 1_700_000_000_000L
        val interceptor = ServerClockInterceptor(clockEpochMs = { deviceMs })

        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("ok".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        client.newCall(Request.Builder().url("https://geosweep.app/no-date").build())
            .execute()
            .use { response ->
                assertEquals(200, response.code)
            }

        assertEquals(0L, interceptor.serverClockOffsetMs)
    }

    @Test
    fun trustedResponseWithUnparseableDateHeaderLeavesServerClockUnchanged() {
        val deviceMs = 1_700_000_000_000L
        val interceptor = ServerClockInterceptor(clockEpochMs = { deviceMs })

        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Date", "not-an-rfc1123-date")
                    .body("ok".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        client.newCall(Request.Builder().url("https://geosweep.app/bad-date").build())
            .execute()
            .use { response ->
                assertEquals(200, response.code)
            }

        assertEquals(0L, interceptor.serverClockOffsetMs)
    }
}
