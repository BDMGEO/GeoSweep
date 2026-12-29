package com.geoauto.app.networking

import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class SixHourImageryCacheTest {
    private lateinit var tempCacheDir: File
    private lateinit var serverSocket: ServerSocket
    private lateinit var serverThread: Thread
    private val serverRunning = AtomicBoolean(true)
    private var port: Int = 0
    private val serverHits = AtomicInteger(0)
    @Volatile
    private var responseHeaders: Map<String, String> = mapOf("Cache-Control" to "public, max-age=604800")
    @Volatile
    private var responseCode: Int = 200
    @Volatile
    private var responseContentType: String = "image/png"

    private val fixedNow = Instant.parse("2026-12-14T06:00:00Z")

    @Before
    fun setUp() {
        tempCacheDir = Files.createTempDirectory("six_hour_cache_test").toFile()
        serverHits.set(0)
        responseHeaders = mapOf("Cache-Control" to "public, max-age=604800")
        responseCode = 200
        responseContentType = "image/png"

        serverSocket = ServerSocket(0, 16, InetAddress.getLoopbackAddress())
        port = serverSocket.localPort
        serverThread = Thread {
            while (serverRunning.get() && !serverSocket.isClosed) {
                try {
                    val client = serverSocket.accept()
                    client.use { socket ->
                        socket.soTimeout = 3000
                        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.US_ASCII))
                        val requestLine = reader.readLine() ?: return@use
                        if (requestLine.isBlank()) return@use
                        while (true) {
                            val headerLine = reader.readLine() ?: break
                            if (headerLine.isEmpty()) break
                        }
                        serverHits.incrementAndGet()
                        val payload = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
                        val headersText = buildString {
                            append("HTTP/1.1 $responseCode OK\r\n")
                            append("Content-Type: $responseContentType\r\n")
                            append("Content-Length: ${payload.size}\r\n")
                            responseHeaders.forEach { (k, v) -> append("$k: $v\r\n") }
                            append("Connection: close\r\n\r\n")
                        }
                        val out = socket.getOutputStream()
                        out.write(headersText.toByteArray(Charsets.US_ASCII))
                        out.write(payload)
                        out.flush()
                    }
                } catch (_: Exception) {
                    // Socket closed during tearDown
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
    }

    @After
    fun tearDown() {
        serverRunning.set(false)
        runCatching { serverSocket.close() }
        runCatching { serverThread.join(1000) }
        tempCacheDir.deleteRecursively()
    }

    private val traffic = TileTraffic()
    private val backoff = com.geoauto.app.ogc.FairUseBackoffInterceptor()

    private fun buildClient(
        cacheDir: File = tempCacheDir,
        now: Instant = fixedNow,
        extraNetworkInterceptor: Interceptor? = null
    ): Pair<OkHttpClient, Cache> {
        val cache = Cache(cacheDir, 10L * 1024L * 1024L)
        val policy = SixHourImageryCachePolicy { now }
        val loopbackAliasDns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                if (hostname == "radar.example.test" || hostname == "tiles.example.test") {
                    listOf(InetAddress.getLoopbackAddress())
                } else {
                    Dns.SYSTEM.lookup(hostname)
                }
        }
        val builder = OkHttpClient.Builder()
            .cache(cache)
            .dns(loopbackAliasDns)
            .addInterceptor(SixHourImageryRequestInterceptor())
            .addInterceptor(TileReuseInterceptor(
                policy, traffic, Request.Builder().url("http://radar.example.test:$port/radar").build().url
            ) { backoff.activeCooldown.value != null })
            .addInterceptor(backoff)
            .addInterceptor(SafeRedirectAndSizeInterceptor())
            .addNetworkInterceptor(SafeRedirectAndSizeInterceptor())
        if (extraNetworkInterceptor != null) {
            builder.addNetworkInterceptor(extraNetworkInterceptor)
        }
        builder.addNetworkInterceptor(SixHourImageryResponseInterceptor(policy))
        return builder.build() to cache
    }

    @Test
    fun onlyPinnedRadarCanReuseExpiredImagesWithoutMandatoryRevalidation() {
        val (client, cache) = buildClient()
        val endpoint = "http://radar.example.test:$port/radar?REQUEST=GetMap&LAYERS=nexrad-n0q-wmst"
        fun twice(time: String, rules: String, path: String = endpoint) {
            responseHeaders = mapOf("Age" to "600", "Cache-Control" to rules)
            val request = Request.Builder().url("$path&TIME=$time").build()
            repeat(2) {
                client.newCall(request).execute().use { assertEquals(4, it.body.bytes().size) }
            }
        }
        try {
            twice("2026-12-14T05:50:00Z", "max-age=300")
            assertEquals(1, serverHits.get())
            assertEquals(1, traffic.state.value.archiveHits)
            twice("2026-12-14T05:55:00Z", "max-age=300")
            twice("2026-12-14T05:45:00Z", "max-age=300, must-revalidate")
            twice("2026-12-14T05:40:00Z", "max-age=0")
            twice("2026-12-14T05:35:00Z", "no-store")
            twice("2026-12-14T05:30:00Z", "max-age=300", endpoint.replace("/radar?", "/custom?"))
            assertEquals(11, serverHits.get())
        } finally {
            cache.close()
        }
    }

    @Test
    fun simultaneousArchiveRequestsShareOneFillAndReopenDuringCooldown() {
        responseHeaders = emptyMap()
        val url = "http://radar.example.test:$port/tiles/5/1/2.png?TIME=2012-06-01T12:00:00Z"
        val request = Request.Builder().url(url).build()
        val (client, cache) = buildClient()
        val workers = java.util.concurrent.Executors.newFixedThreadPool(6)
        try {
            val gate = java.util.concurrent.CyclicBarrier(6)
            val calls = List(6) {
                workers.submit<Int> {
                    gate.await(5, java.util.concurrent.TimeUnit.SECONDS)
                    client.newCall(request).execute().use { it.body.bytes().size }
                }
            }
            calls.forEach { assertEquals(4, it.get(10, java.util.concurrent.TimeUnit.SECONDS)) }
            assertEquals(1, serverHits.get())
            assertEquals(5, traffic.state.value.hits)
            for (variant in listOf(url.replace("/5/", "/6/"), url.replace("12:00", "12:05"))) {
                client.newCall(request.newBuilder().url(variant).build()).execute().use { it.body.bytes() }
            }
            assertEquals(3, serverHits.get())
        } finally {
            workers.shutdownNow()
            cache.close()
        }
        val (reopened, disk) = buildClient()
        responseCode = 429
        responseHeaders = mapOf("Retry-After" to "120")
        fun code(path: String) = reopened.newCall(request.newBuilder().url(path).build()).execute().use { it.code }
        try {
            assertEquals(429, code(url.replace("/5/", "/7/")))
            assertEquals(200, code(url))
            assertEquals(429, code(url.replace("/5/", "/8/")))
            assertEquals(4, serverHits.get())
            assertEquals(1, traffic.state.value.rateLimited)
            assertEquals(1, traffic.state.value.blocked)
            assertEquals(6, traffic.state.value.hits)
        } finally {
            disk.close()
        }
    }

    @Test
    fun cachedRadarTilePersistsAcrossReopenAndHonorsExplicitRevalidation() {
        val url = "http://radar.example.test:$port/cgi-bin/wms/nexrad/n0q-t.cgi" +
            "?SERVICE=WMS&REQUEST=GetMap&TIME=2026-12-14T05:55:00Z"

        val (client1, cache1) = buildClient()
        client1.newCall(
            Request.Builder()
                .url(url)
                .cacheControl(CacheControl.FORCE_NETWORK)
                .build()
        ).execute().use { resp ->
            assertEquals(200, resp.code)
            assertNotNull(resp.networkResponse)
            assertEquals("public, max-age=604800", resp.header("Cache-Control"))
            assertNotNull(resp.header("Expires"))
            resp.body.bytes()
        }
        assertEquals(1, serverHits.get())
        client1.dispatcher.executorService.shutdown()
        client1.connectionPool.evictAll()
        cache1.close()

        // Reopen brand-new OkHttpClient pointing at the same disk cache directory.
        val (client2, cache2) = buildClient()
        client2.newCall(
            Request.Builder()
                .url(url)
                .build()
        ).execute().use { resp ->
            assertEquals(200, resp.code)
            assertNotNull(resp.cacheResponse)
            assertNull(resp.networkResponse)
            assertEquals(4, resp.body.bytes().size)
        }
        assertEquals(1, serverHits.get())

        client2.newCall(
            Request.Builder().url(url).header("Cache-Control", "no-cache").build()
        ).execute().use { resp ->
            assertEquals(200, resp.code)
            assertNotNull(resp.networkResponse)
            resp.body.bytes()
        }
        assertEquals(2, serverHits.get())

        // The refresh flag alone must bypass the cached response.
        client2.newCall(
            Request.Builder()
                .url(url)
                .header(SixHourImageryCachePolicy.HEADER_FORCE_REFRESH, "true")
                .build()
        ).execute().use { resp ->
            assertEquals(200, resp.code)
            assertNotNull(resp.networkResponse)
            resp.body.bytes()
        }
        assertEquals(3, serverHits.get())

        client2.dispatcher.executorService.shutdown()
        client2.connectionPool.evictAll()
        cache2.close()
    }

    @Test
    fun archiveFrameWithServerNoCacheRequiresNetworkAfterReopen() {
        responseHeaders = mapOf("Cache-Control" to "no-cache")
        val archiveUrl = "http://radar.example.test:$port/cgi-bin/wms/nexrad/n0q-t.cgi" +
            "?SERVICE=WMS&REQUEST=GetMap&TIME=2012-06-01T12:00:00Z"

        val (client1, cache1) = buildClient()
        client1.newCall(Request.Builder().url(archiveUrl).build()).execute().use { resp ->
            assertEquals(200, resp.code)
            assertEquals("no-cache", resp.header("Cache-Control"))
            resp.body.bytes()
        }
        assertEquals(1, serverHits.get())
        client1.dispatcher.executorService.shutdown()
        client1.connectionPool.evictAll()
        cache1.close()

        val (client2, cache2) = buildClient()
        client2.newCall(Request.Builder().url(archiveUrl).build()).execute().use { resp ->
            assertEquals(200, resp.code)
            assertNotNull(resp.networkResponse)
            resp.body.bytes()
        }
        assertEquals(2, serverHits.get())
        client2.dispatcher.executorService.shutdown()
        client2.connectionPool.evictAll()
        cache2.close()
    }

    @Test
    fun policyBoundsArchiveRetentionByDownloadTimeAndServerLifetime() {
        val policy = SixHourImageryCachePolicy { fixedNow }

        // Timestamped frame 2h old (via datetime query param + OffsetDateTime)
        val twoHoursOldReq = Request.Builder()
            .url("https://ogc.example.test/collections/radar/tiles/3/2/1.png?datetime=2026-12-14T04:00:00%2B00:00")
            .build()
        val pngResp = Response.Builder()
            .request(twoHoursOldReq)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("Content-Type", "image/png; charset=utf-8")
            .header("Cache-Control", "public, max-age=604800")
            .body(ByteArray(4).toResponseBody("image/png".toMediaType()))
            .build()
        assertEquals(604_800L, policy.computeRetentionTtlSeconds(twoHoursOldReq, pngResp))

        // Timestamped frame > 6h old -> same lifetime as recent timestamps
        val staleReq = Request.Builder()
            .url("https://ogc.example.test/wms?REQUEST=GetMap&time=2026-12-13T23:59:59Z")
            .build()
        assertEquals(604_800L, policy.computeRetentionTtlSeconds(staleReq, pngResp.newBuilder().request(staleReq).build()))

        // A shorter upstream lifetime takes precedence.
        val activeTileReq = Request.Builder()
            .url("https://tiles.example.test/tiles/5/10/12.webp")
            .header("X-GeoAuto-Layer-Id", "ogc-sat")
            .build()
        val shortAgeResp = Response.Builder()
            .request(activeTileReq)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("Content-Type", "image/webp")
            .header("Cache-Control", "public, max-age=60")
            .body(ByteArray(4).toResponseBody("image/webp".toMediaType()))
            .build()
        assertEquals(60L, policy.computeRetentionTtlSeconds(activeTileReq, shortAgeResp))

        // The policy may shorten a longer server freshness lifetime to six hours.
        val sevenDayResp = shortAgeResp.newBuilder()
            .header("Cache-Control", "public, max-age=604800")
            .build()
        assertEquals(SixHourImageryCachePolicy.SIX_HOURS_SECONDS,
            policy.computeRetentionTtlSeconds(activeTileReq, sevenDayResp))
    }

    @Test
    fun responseInterceptorLeavesCredentialResponsesUnmodified() {
        val policy = SixHourImageryCachePolicy { fixedNow }
        val interceptor = SixHourImageryResponseInterceptor(policy)
        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "image/png")
                    .apply {
                        if (chain.request().header("Authorization") != null) header("Pragma", "no-cache")
                    }
                    .body(ByteArray(4).toResponseBody("image/png".toMediaType()))
                    .build()
            }
            .build()

        client.newCall(
            Request.Builder()
                .url("https://tiles.example.test/1/2/3.png")
                .header("Authorization", "Bearer secret-token")
                .build()
        ).execute().use { resp ->
            assertNull(resp.header("Cache-Control"))
            assertEquals("no-cache", resp.header("Pragma"))
            assertNull(resp.header("Expires"))
        }

        client.newCall(
            Request.Builder()
                .url("https://tiles.example.test/1/2/3.png")
                .header("X-API-Key", "api-key-123")
                .build()
        ).execute().use { resp ->
            assertNull(resp.header("Cache-Control"))
        }

        client.newCall(
            Request.Builder()
                .url("https://tiles.example.test/1/2/3.png")
                .build()
        ).execute().use { resp ->
            assertEquals("max-age=21600", resp.header("Cache-Control"))
        }
    }

    @Test
    fun serverNoCacheAndShortMaxAgeAreRespected() {
        val policy = SixHourImageryCachePolicy { fixedNow }
        val request = Request.Builder().url("https://tiles.example.test/tiles/5/10/12.webp")
            .header("X-GeoAuto-Layer-Id", "ogc-sat").build()
        fun response(cacheControl: String) = Response.Builder().request(request)
            .protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .header("Content-Type", "image/webp").header("Cache-Control", cacheControl)
            .body(ByteArray(4).toResponseBody("image/webp".toMediaType())).build()

        assertNull(policy.computeRetentionTtlSeconds(request, response("private, max-age=120")))
        assertNull(policy.computeRetentionTtlSeconds(request, response("no-cache")))
        assertNull(policy.computeRetentionTtlSeconds(request, response("max-age=0")))
        assertEquals(60L, policy.computeRetentionTtlSeconds(request, response("public, max-age=60")))
        assertEquals(21_600L, policy.computeRetentionTtlSeconds(request, response("public, max-age=604800")))
    }

    @Test
    fun explicitCallerRevalidationIsNotNormalizedAway() {
        val url = "https://tiles.example.test/tiles/1/2/3.png"
        for (cacheControl in listOf("no-cache", "max-age=0")) {
            val request = Request.Builder().url(url).header("Cache-Control", cacheControl).build()
            val client = OkHttpClient.Builder()
                .addInterceptor(SixHourImageryRequestInterceptor())
                .addInterceptor { chain ->
                    assertEquals(cacheControl, chain.request().header("Cache-Control"))
                    Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                        .code(200).message("OK")
                        .body(ByteArray(0).toResponseBody()).build()
                }.build()
            client.newCall(request).execute().close()
        }
    }

    @Test
    fun responseRewritePreservesMustRevalidate() {
        val policy = SixHourImageryCachePolicy { fixedNow }
        val request = Request.Builder().url("https://tiles.example.test/tiles/5/10/12.webp").build()
        val client = OkHttpClient.Builder()
            .addInterceptor(SixHourImageryResponseInterceptor(policy))
            .addInterceptor { chain ->
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").header("Content-Type", "image/webp")
                    .header("Cache-Control", "must-revalidate, max-age=60")
                    .body(ByteArray(4).toResponseBody("image/webp".toMediaType())).build()
            }.build()

        client.newCall(request).execute().use { response ->
            assertEquals("max-age=60, must-revalidate", response.header("Cache-Control"))
        }
    }

    @Test
    fun excludesNoStoreErrorsEdrCatalogLoopbackSpritesFontsStyles() {
        val policy = SixHourImageryCachePolicy { fixedNow }

        val excludedRequests = listOf(
            Request.Builder().url("https://tiles.example.test/1/2/3.png")
                .post("x".toRequestBody("text/plain".toMediaType())).build(),
            Request.Builder().url("http://127.0.0.1:8765/1/2/3.png").build(),
            Request.Builder().url("http://localhost:8080/1/2/3.png").build(),
            Request.Builder().url("https://api.weather.gov/collections/obs/position?coords=POINT(-93%2041)").build(),
            Request.Builder().url("https://edr.example.test/query").header("X-GeoAuto-Layer-Id", "edr-identify").build(),
            Request.Builder().url("https://geosweep.app/ogc_catalog.json").build(),
            Request.Builder().url("https://geosweep.app/default_ogc_catalog.json").build(),
            Request.Builder().url("https://geosweep.app/catalog/v1.json.sig").build(),
            Request.Builder().url("https://tiles.openfreemap.org/fonts/Noto%20Sans/0-255.pbf").build(),
            Request.Builder().url("https://tiles.openfreemap.org/styles/dark").build(),
            Request.Builder().url("https://tiles.openfreemap.org/sprites/sprite.png").build(),
            Request.Builder().url("https://tiles.openfreemap.org/sprites/sprite@2x.png").build(),
            Request.Builder().url("https://tiles.openfreemap.org/sprites/sprite.json").build(),
        )

        excludedRequests.forEach { req ->
            assertTrue("Expected excluded: ${req.url}", policy.isExcludedRequest(req))
        }

        val validTileReq = Request.Builder()
            .url("https://tiles.example.test/tiles/4/5/6.png")
            .build()
        for (code in listOf(404, 429, 500)) {
            val errResp = Response.Builder()
                .request(validTileReq)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("Err")
                .header("Content-Type", "image/png")
                .body(ByteArray(0).toResponseBody())
                .build()
            assertNull(policy.computeRetentionTtlSeconds(validTileReq, errResp))
        }

        val noStoreResp = Response.Builder()
            .request(validTileReq)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("Content-Type", "image/png")
            .header("Cache-Control", "no-store")
            .body(ByteArray(4).toResponseBody("image/png".toMediaType()))
            .build()
        assertNull(policy.computeRetentionTtlSeconds(validTileReq, noStoreResp))

    }

    @Test
    fun cacheTrackingInterceptorInfersLayerIdsAndClearInvokesCallback() {
        val cache = Cache(tempCacheDir, 1024L * 1024L)
        var clearedCallbacks = 0
        val tracker = CacheStatsTracker(
            cacheProvider = { cache },
            onCacheCleared = { clearedCallbacks += 1 }
        )
        val client = OkHttpClient.Builder()
            .addInterceptor(CacheTrackingInterceptor(tracker))
            .addInterceptor { chain ->
                val req = chain.request()
                val contentType = if (req.url.encodedPath.endsWith(".json")) "application/json" else "image/png"
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", contentType)
                    .body(ByteArray(12).toResponseBody(contentType.toMediaType()))
                    .build()
            }
            .build()

        client.newCall(
            Request.Builder()
                .url("https://mesonet.agron.iastate.edu/cgi-bin/wms/nexrad/n0q-t.cgi?REQUEST=GetMap&TIME=2026-12-14T05:55:00Z")
                .build()
        ).execute().close()

        client.newCall(
            Request.Builder()
                .url("https://tiles.example.test/tiles/3/2/1.png")
                .build()
        ).execute().close()

        client.newCall(
            Request.Builder()
                .url("https://example.test/metadata.json")
                .build()
        ).execute().close()

        val recorded = tracker.state.value
        assertEquals(1L, recorded["temporal-iem-nexrad-n0q"]?.cachedTileCount)
        assertEquals(1L, recorded["active-imagery-tiles"]?.cachedTileCount)
        assertEquals(2, recorded.size)

        val clearResult = tracker.clearLayerCache("temporal-iem-nexrad-n0q")
        assertTrue(clearResult.success)
        assertEquals(1, clearedCallbacks)
        val afterClear = tracker.state.value
        assertEquals(0L, afterClear["temporal-iem-nexrad-n0q"]?.cachedTileCount)
        assertEquals(0.0, afterClear["temporal-iem-nexrad-n0q"]?.diskSizeMb ?: 0.0, 0.0001)
        assertEquals(0, afterClear["temporal-iem-nexrad-n0q"]?.sessionNetworkFetches)
        // Whole-cache evictAll() also clears disk stats for other tracked layers while keeping their session counters.
        assertEquals(0L, afterClear["active-imagery-tiles"]?.cachedTileCount)
        assertEquals(0.0, afterClear["active-imagery-tiles"]?.diskSizeMb ?: 0.0, 0.0001)
        assertEquals(1, afterClear["active-imagery-tiles"]?.sessionNetworkFetches)
        cache.close()
    }

    @Test
    fun failedEvictAllPreservesLayerStatsAndSessionCounters() {
        val cache = Cache(tempCacheDir, 1024L * 1024L)
        var clearedCallbacks = 0
        var shouldFailEvict = false
        val tracker = CacheStatsTracker(
            cacheProvider = {
                if (shouldFailEvict) throw java.io.IOException("Simulated eviction failure")
                cache
            },
            onCacheCleared = { clearedCallbacks += 1 }
        )
        val layerId = "temporal-iem-nexrad-n0q"
        val request = Request.Builder()
            .url("https://mesonet.agron.iastate.edu/cgi-bin/wms/nexrad/n0q-t.cgi?REQUEST=GetMap")
            .build()
        val response = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("Content-Type", "image/png")
            .body(ByteArray(1024).toResponseBody("image/png".toMediaType()))
            .build()
        tracker.recordResponse(layerId, response, success = true, bytesOverride = 1024L)
        shouldFailEvict = true
        cache.close()

        val singleResult = tracker.clearLayerCache(layerId)
        assertFalse(singleResult.success)
        assertEquals(0, clearedCallbacks)
        assertEquals(1L, tracker.state.value[layerId]?.cachedTileCount)
        assertEquals(1, tracker.state.value[layerId]?.sessionNetworkFetches)

        val allResult = tracker.clearAllLayerCaches()
        assertFalse(allResult.success)
        assertEquals(0, clearedCallbacks)
        assertEquals(1L, tracker.state.value[layerId]?.cachedTileCount)
        assertEquals(1, tracker.state.value[layerId]?.sessionNetworkFetches)
    }

    @Test
    fun cacheTrackingInterceptorCountsBytesWhenContentLengthIsUnknown() {
        val cache = Cache(tempCacheDir, 1024L * 1024L)
        val tracker = CacheStatsTracker(cacheProvider = { cache })
        val payload = ByteArray(128 * 1024) { 1 } // 0.125 MiB
        val client = OkHttpClient.Builder()
            .addInterceptor(CacheTrackingInterceptor(tracker))
            .addInterceptor { chain ->
                val req = chain.request()
                val unknownLengthBody = object : okhttp3.ResponseBody() {
                    override fun contentType() = "image/png".toMediaType()
                    override fun contentLength(): Long = -1L
                    override fun source() = okio.Buffer().write(payload)
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "image/png")
                    .body(unknownLengthBody)
                    .build()
            }
            .build()

        client.newCall(
            Request.Builder()
                .url("https://mesonet.agron.iastate.edu/cgi-bin/wms/nexrad/n0q-t.cgi?REQUEST=GetMap&TIME=2026-12-14T05:55:00Z")
                .build()
        ).execute().use { response ->
            val read = response.body.bytes()
            assertEquals(payload.size, read.size)
        }

        val stats = tracker.state.value["temporal-iem-nexrad-n0q"]
        assertEquals(1L, stats?.cachedTileCount)
        assertEquals(0.125, stats?.diskSizeMb ?: 0.0, 0.0001)
        cache.close()
    }

    @Test
    fun staleGenerationUpdatesAreIgnoredAfterClearAllLayerCaches() {
        val cache = Cache(tempCacheDir, 1024L * 1024L)
        val tracker = CacheStatsTracker(cacheProvider = { cache })
        val layerId = "temporal-iem-nexrad-n0q"
        tracker.registerLayer(layerId, "NEXRAD Base Reflectivity", CachePolicy.OFFLINE_CACHEABLE)

        val request = Request.Builder()
            .url("https://mesonet.agron.iastate.edu/cgi-bin/wms/nexrad/n0q-t.cgi?REQUEST=GetMap")
            .build()
        val response = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("Content-Type", "image/png")
            .body(ByteArray(1024).toResponseBody("image/png".toMediaType()))
            .build()

        val staleGeneration = tracker.currentClearGeneration()
        tracker.recordResponse(
            layerId = layerId,
            response = response,
            success = true,
            bytesOverride = 1024L * 1024L,
            expectedGeneration = staleGeneration
        )
        assertEquals(1L, tracker.state.value[layerId]?.cachedTileCount)
        assertEquals(1.0, tracker.state.value[layerId]?.diskSizeMb ?: 0.0, 0.0001)

        val clearResult = tracker.clearAllLayerCaches()
        assertTrue(clearResult.success)
        assertEquals(0L, tracker.state.value[layerId]?.cachedTileCount)
        assertEquals(0.0, tracker.state.value[layerId]?.diskSizeMb ?: 0.0, 0.0001)

        tracker.recordResponse(
            layerId = layerId,
            response = response,
            success = true,
            bytesOverride = 512L * 1024L,
            expectedGeneration = staleGeneration
        )
        tracker.addLayerBytes(
            layerId = layerId,
            bytes = 256L * 1024L,
            expectedGeneration = staleGeneration
        )
        assertEquals(0L, tracker.state.value[layerId]?.cachedTileCount)
        assertEquals(0.0, tracker.state.value[layerId]?.diskSizeMb ?: 0.0, 0.0001)

        val currentGeneration = tracker.currentClearGeneration()
        assertTrue(currentGeneration > staleGeneration)
        tracker.addLayerBytes(
            layerId = layerId,
            bytes = 256L * 1024L,
            expectedGeneration = currentGeneration
        )
        assertEquals(0.25, tracker.state.value[layerId]?.diskSizeMb ?: 0.0, 0.0001)
        cache.close()
    }

    @Test
    fun responseInterceptorCapturesSingleNowSnapshotForTtlAndExpires() {
        var calls = 0
        val policy = SixHourImageryCachePolicy {
            calls += 1
            if (calls == 1) fixedNow else fixedNow.plusSeconds(120)
        }
        val frameTime = fixedNow.minusSeconds(3_600)
        val request = Request.Builder()
            .url("https://ogc.example.test/wms?REQUEST=GetMap&TIME=$frameTime")
            .build()
        val client = OkHttpClient.Builder()
            .addInterceptor(SixHourImageryResponseInterceptor(policy))
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "image/png")
                    .header("Cache-Control", "public, max-age=604800")
                    .body(ByteArray(4).toResponseBody("image/png".toMediaType()))
                    .build()
            }
            .build()

        client.newCall(request).execute().use { response ->
            assertEquals(1, calls)
            assertEquals("public, max-age=604800", response.header("Cache-Control"))
            assertEquals("Mon, 21 Dec 2026 06:00:00 GMT", response.header("Expires"))
        }
    }
}
