package com.geoauto.app.networking

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.FutureTask

class NetworkHardeningTest {

    @Test
    fun networkTelemetryStoreRejectsNonPositiveFailureHistoryLimit() {
        assertThrows(IllegalArgumentException::class.java) {
            NetworkTelemetryStore(failureHistoryLimit = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            NetworkTelemetryStore(failureHistoryLimit = -1)
        }
        val store = NetworkTelemetryStore(failureHistoryLimit = 1)
        store.recordRequest(latencyMs = 10L, bytesDownloaded = 0L, bytesUploaded = 0L, success = false)
        assertEquals(1, store.state.value.recentFailureCount)
    }

    @Test
    fun decodedBodyLimitRejectsCompressedOversizedTile() {
        val payload = ByteArrayOutputStream().also { output ->
            GZIPOutputStream(output).use { gzip ->
                gzip.write(ByteArray(SafeRedirectAndSizeInterceptor.MAX_TILE_RESPONSE_BYTES.toInt() + 1))
            }
        }.toByteArray()
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).apply { soTimeout = 10_000 }
        val serve = FutureTask {
            server.accept().use { socket ->
                socket.soTimeout = 5_000
                val reader = socket.getInputStream().bufferedReader()
                while (!reader.readLine().isNullOrEmpty()) { /* consume request headers */ }
                val out = socket.getOutputStream()
                out.write("HTTP/1.1 200 OK\r\nContent-Encoding: gzip\r\nConnection: close\r\nContent-Length: ${payload.size}\r\n\r\n".toByteArray())
                try {
                    out.write(payload)
                    out.flush()
                } catch (_: IOException) {
                    // Client may close the socket early once decoded bytes exceed the cap.
                }
            }
        }
        Thread(serve).apply { isDaemon = true; start() }
        val client = OkHttpClient.Builder()
            .addInterceptor(SafeRedirectAndSizeInterceptor())
            .addNetworkInterceptor(SafeRedirectAndSizeInterceptor())
            .build()
        try {
            val request = Request.Builder().url("http://127.0.0.1:${server.localPort}/tile.png").build()
            client.newCall(request).execute().use { response ->
                assertThrows(IOException::class.java) { response.body!!.bytes() }
            }
            serve.get()
        } finally {
            client.connectionPool.evictAll()
            server.close()
        }
    }

    @Test
    fun blocksNonLoopbackRedirectTo127001LocalhostAndIpv6Loopback() {
        for (target in listOf(
            "http://127.0.0.1:8765/secret.json",
            "http://localhost:8765/secret.json",
            "http://[::1]:8765/secret.json",
            "http://0.0.0.0:8765/secret.json",
            "http://[::]:8765/secret.json",
            "http://192.168.1.10/secret.json",
            "http://10.0.0.1/secret.json",
            "http://172.16.0.5/secret.json",
            "http://169.254.169.254/latest/meta-data/",
            "http://[fe80::1]/secret.json",
            "http://[fd00::1]/secret.json",
            "http://printer.local/secret.json"
        )) {
            val client = OkHttpClient.Builder()
                .addInterceptor(SafeRedirectAndSizeInterceptor())
                .addInterceptor(Interceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(302)
                        .message("Found")
                        .header("Location", target)
                        .body("".toResponseBody())
                        .build()
                })
                .build()

            val ex = assertThrows(IOException::class.java) {
                client.newCall(Request.Builder().url("https://example.test/tile").build()).execute()
            }
            assertTrue(ex.message.orEmpty().contains("Blocked unsafe redirect"))
        }
    }

    @Test
    fun allowsSafeNonLoopbackRedirectResponse() {
        val client = OkHttpClient.Builder()
            .followRedirects(false)
            .addInterceptor(SafeRedirectAndSizeInterceptor())
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(302)
                    .message("Found")
                    .header("Location", "https://cdn.example.test/tile.png")
                    .body("".toResponseBody())
                    .build()
            })
            .build()

        client.newCall(Request.Builder().url("https://example.test/tile").build()).execute().use { resp ->
            assertEquals(302, resp.code)
        }
    }

    @Test
    fun rejectsEdrResponseExceedingFiveTwelveKibViaHeaderAndStreamingBody() {
        assertEquals(512L * 1024L, SafeRedirectAndSizeInterceptor.MAX_EDR_RESPONSE_BYTES)
        val overCap = SafeRedirectAndSizeInterceptor.MAX_EDR_RESPONSE_BYTES + 1024L

        // 1. Content-Length exceeds 512 KiB
        val headerClient = OkHttpClient.Builder()
            .addInterceptor(SafeRedirectAndSizeInterceptor())
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Length", overCap.toString())
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val edrRequest = Request.Builder()
            .url("https://api.weather.gc.ca/collections/test/position?coords=POINT(-75.0%2039.0)")
            .header("X-GeoAuto-Layer-Id", "edr-identify")
            .build()
        assertThrows(IOException::class.java) {
            headerClient.newCall(edrRequest).execute()
        }

        // 2. Unknown Content-Length streaming > 512 KiB
        val streamClient = OkHttpClient.Builder()
            .addInterceptor(SafeRedirectAndSizeInterceptor())
            .addInterceptor(Interceptor { chain ->
                val payload = ByteArray(overCap.toInt()) { 'a'.code.toByte() }
                val unknownLengthBody = object : okhttp3.ResponseBody() {
                    override fun contentType() = "application/json".toMediaType()
                    override fun contentLength() = -1L
                    override fun source(): BufferedSource = Buffer().write(payload)
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(unknownLengthBody)
                    .build()
            })
            .build()

        streamClient.newCall(edrRequest).execute().use { resp ->
            assertThrows(IOException::class.java) {
                resp.body?.string()
            }
        }
    }

    @Test
    fun enforcesFiveMibCapOnTilesWhileAllowingThreeMibTiles() {
        val threeMib = ByteArray(3 * 1024 * 1024) { 1 }
        val overFiveMib = SafeRedirectAndSizeInterceptor.MAX_TILE_RESPONSE_BYTES + 1L

        val okTileClient = OkHttpClient.Builder()
            .addInterceptor(SafeRedirectAndSizeInterceptor())
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(threeMib.toResponseBody("image/png".toMediaType()))
                    .build()
            })
            .build()

        okTileClient.newCall(Request.Builder().url("https://tiles.example.test/1/1/1.png").build())
            .execute().use { resp ->
                assertEquals(threeMib.size, resp.body!!.bytes().size)
            }

        val oversizedTileClient = OkHttpClient.Builder()
            .addInterceptor(SafeRedirectAndSizeInterceptor())
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Length", overFiveMib.toString())
                    .body(ByteArray(16).toResponseBody("image/png".toMediaType()))
                    .build()
            })
            .build()

        assertThrows(IOException::class.java) {
            oversizedTileClient.newCall(
                Request.Builder().url("https://tiles.example.test/1/1/1.png").build()
            ).execute()
        }
    }

    @Test
    fun serverClockInterceptorTracksOffsetFromRfc1123DateHeader() {
        val serverUtcMs = 1_796_565_600_000L // Sun, 06 Dec 2026 14:00:00 GMT
        val deviceClockMs = serverUtcMs + 15L * 60L * 1000L // device 15 min ahead
        val interceptor = ServerClockInterceptor(clockEpochMs = { deviceClockMs })
        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Date", "Sun, 06 Dec 2026 14:00:00 GMT")
                    .body("ok".toResponseBody())
                    .build()
            })
            .build()

        client.newCall(Request.Builder().url("https://api.weather.gov/ping").build()).execute().close()
        assertEquals(-15L * 60L * 1000L, interceptor.serverClockOffsetMs)
        assertEquals(serverUtcMs, interceptor.estimatedServerNowMs())
    }

    @Test
    fun redirectedResponseCannotSetRadarClockFromUntrustedHost() {
        val clock = ServerClockInterceptor(clockEpochMs = { 0L })
        val client = OkHttpClient.Builder().addInterceptor(clock).addInterceptor { chain ->
            val finalRequest = chain.request().newBuilder().url("https://other.example.test/").build()
            Response.Builder().request(finalRequest).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").header("Date", "Sun, 06 Dec 2026 14:00:00 GMT")
                .body("ok".toResponseBody()).build()
        }.build()
        client.newCall(Request.Builder().url("https://api.weather.gov/ping").build()).execute().close()
        assertEquals(0L, clock.serverClockOffsetMs)
    }

    @Test
    fun serverClockInterceptorIgnoresUntrustedHostCacheHitsAndClampsExtremeSkew() {
        val serverUtcMs = 1_796_565_600_000L // Sun, 06 Dec 2026 14:00:00 GMT
        val deviceClockMs = serverUtcMs + 15L * 60L * 1000L
        val interceptor = ServerClockInterceptor(clockEpochMs = { deviceClockMs })

        // 1. Untrusted host is ignored
        val untrustedClient = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Date", "Sun, 06 Dec 2026 14:00:00 GMT")
                    .body("ok".toResponseBody())
                    .build()
            })
            .build()
        untrustedClient.newCall(Request.Builder().url("https://untrusted.example.test/ping").build())
            .execute().close()
        assertEquals(0L, interceptor.serverClockOffsetMs)

        // 2. Cache-only response from trusted host is ignored
        val cacheOnlyClient = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                val cached = Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Date", "Sun, 06 Dec 2026 14:00:00 GMT")
                    .build()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Date", "Sun, 06 Dec 2026 14:00:00 GMT")
                    .cacheResponse(cached)
                    .body("ok".toResponseBody())
                    .build()
            })
            .build()
        cacheOnlyClient.newCall(Request.Builder().url("https://edr.geosweep.app/ping").build())
            .execute().close()
        assertEquals(0L, interceptor.serverClockOffsetMs)

        // 3. Extreme Date skew from trusted host is clamped to +/-24h
        val extremeClock = ServerClockInterceptor(clockEpochMs = { serverUtcMs })
        val extremeClient = OkHttpClient.Builder()
            .addInterceptor(extremeClock)
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Date", "Wed, 06 Dec 2034 14:00:00 GMT")
                    .body("ok".toResponseBody())
                    .build()
            })
            .build()
        extremeClient.newCall(Request.Builder().url("https://geosweep.app/catalog/v1.json").build())
            .execute().close()
        assertEquals(ServerClockInterceptor.MAX_CLOCK_SKEW_MS, extremeClock.serverClockOffsetMs)
    }

    @Test
    fun networkTransitionTrackerEvictsOnlyWhenActiveNetworkOrTransportChanges() {
        val tracker = NetworkMonitor.NetworkTransitionTracker()
        assertFalse(tracker.recordAndShouldEvict(NetworkTransport.WIFI, "101-WIFI"))
        assertFalse(tracker.recordAndShouldEvict(NetworkTransport.WIFI, "101-WIFI"))
        assertTrue(tracker.recordAndShouldEvict(NetworkTransport.CELLULAR, "202-CELLULAR"))
        assertFalse(tracker.recordAndShouldEvict(NetworkTransport.CELLULAR, "202-CELLULAR"))
        assertTrue(tracker.recordAndShouldEvict(NetworkTransport.OFFLINE, "offline"))
        tracker.reset()
        assertFalse(tracker.recordAndShouldEvict(NetworkTransport.WIFI, "101-WIFI"))
    }

    @Test
    fun networkLifecycleGateIgnoresLateCallbacksAfterStop() {
        val telemetry = NetworkTelemetryStore()
        val gate = NetworkMonitor.NetworkLifecycleGate(telemetry)
        var evictions = 0

        // Before start(): updates are ignored
        assertFalse(
            gate.publishIfStarted(NetworkTransport.WIFI, "1-WIFI", false, 1000, 500) { evictions++ }
        )
        assertEquals(0, evictions)

        // While started: updates apply and transport transitions evict
        assertTrue(gate.start {})
        assertTrue(
            gate.publishIfStarted(NetworkTransport.WIFI, "1-WIFI", false, 1000, 500) { evictions++ }
        )
        assertEquals(NetworkTransport.WIFI, telemetry.state.value.transport)
        assertEquals(0, evictions)

        assertTrue(
            gate.publishIfStarted(NetworkTransport.CELLULAR, "2-CELLULAR", true, 500, 100) { evictions++ }
        )
        assertEquals(NetworkTransport.CELLULAR, telemetry.state.value.transport)
        assertEquals(1, evictions)

        // After stop(): late offline and network callbacks are dropped without repopulating tracker
        assertTrue(gate.stop {})
        assertFalse(
            gate.publishIfStarted(NetworkTransport.OFFLINE, "offline", false, 0, 0) { evictions++ }
        )
        assertFalse(
            gate.publishIfStarted(NetworkTransport.WIFI, "3-WIFI", false, 2000, 1000) { evictions++ }
        )
        assertEquals(NetworkTransport.CELLULAR, telemetry.state.value.transport)
        assertEquals(1, evictions)

        // On restart: tracker was reset and not repopulated, so first update does not evict
        assertTrue(gate.start {})
        assertTrue(
            gate.publishIfStarted(NetworkTransport.WIFI, "4-WIFI", false, 2000, 1000) { evictions++ }
        )
        assertEquals(NetworkTransport.WIFI, telemetry.state.value.transport)
        assertEquals(1, evictions)
    }

    @Test
    fun localNetworkGuardDetectsLanHostsAndMapsApi36BlockGuidance() {
        assertTrue(LocalNetworkGuard.isLocalOrLanHost("sensor.local"))
        assertTrue(LocalNetworkGuard.isLocalOrLanHost("192.168.1.42"))
        assertTrue(LocalNetworkGuard.isLocalOrLanHost("10.0.2.2"))
        assertTrue(LocalNetworkGuard.isLocalOrLanHost("172.16.5.10"))
        assertTrue(LocalNetworkGuard.isLocalOrLanHost("169.254.1.1"))
        assertTrue(LocalNetworkGuard.isLocalOrLanHost("[fe80::1]"))
        assertFalse(LocalNetworkGuard.isLocalOrLanHost("172.32.0.1"))
        assertFalse(LocalNetworkGuard.isLocalOrLanHost("api.weather.gc.ca"))

        val lanBlocked = LocalNetworkGuard.mapErrorIfLanBlocked(
            host = "192.168.1.50",
            error = IOException("java.net.SocketException: Operation not permitted (EPERM)"),
            sdkInt = 36
        )
        assertNotNull(lanBlocked)
        assertTrue(lanBlocked!!.contains("Local Network"))

        val econnaborted = LocalNetworkGuard.mapErrorIfLanBlocked(
            host = "my-pygeoapi.local",
            error = IOException("Software caused connection abort (ECONNABORTED)"),
            sdkInt = 36
        )
        assertNotNull(econnaborted)
        assertTrue(econnaborted!!.contains("Tailscale MagicDNS"))

        assertNull(
            LocalNetworkGuard.mapErrorIfLanBlocked(
                host = "api.weather.gc.ca",
                error = SecurityException("blocked"),
                sdkInt = 36
            )
        )
    }

    @Test
    fun defaultUserAgentIncludesAppIdentityAndSupportContact() {
        val ua = SharedOkHttpFactory.defaultUserAgent()
        assertTrue(ua.startsWith("GeoSweep/"))
        assertTrue(ua.contains("https://geosweep.app"))
        assertTrue(ua.contains("support@geosweep.app"))
    }

    @Test
    fun originDnsPrioritizesIpv4BeforeIpv6WhileRetainingIpv6Fallback() {
        val v6Primary = InetAddress.getByAddress(
            "mesonet.agron.iastate.edu",
            byteArrayOf(0x26, 0x10, 0x01, 0x30, 0x01, 0x08, 0x04, 0x80.toByte(), 0, 0, 0, 0, 0x81.toByte(), 0xba.toByte(), 0x5a, 0x01)
        )
        val v4Primary = InetAddress.getByAddress(
            "mesonet.agron.iastate.edu",
            byteArrayOf(129.toByte(), 186.toByte(), 90, 1)
        )
        val dns = OriginDns(object : okhttp3.Dns {
            override fun lookup(hostname: String): List<InetAddress> = listOf(v6Primary, v4Primary)
        })
        val resolved = dns.lookup("mesonet.agron.iastate.edu")
        assertEquals(listOf(v4Primary, v6Primary), resolved)

        val v6OnlyDns = OriginDns(object : okhttp3.Dns {
            override fun lookup(hostname: String): List<InetAddress> = listOf(v6Primary)
        })
        assertEquals(listOf(v6Primary), v6OnlyDns.lookup("ipv6-only.example.org"))
    }
}
