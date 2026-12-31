package com.geoauto.app.data

import com.geoauto.app.data.network.OgcCredentialProvider
import com.geoauto.app.data.network.OgcEndpointDiscoveryClient
import com.geoauto.app.data.network.parseCollections
import com.geoauto.app.temporal.FileTemporalFrameCacheIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class CoreClientsAndCacheEdgeCasesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // region OgcEdrClient

    @Test
    fun edrBuildPositionUrlAndInputValidation() = runTest {
        val client = OgcEdrClient(
            httpClient = OkHttpClient(),
            baseUrl = "https://edr.example.test/api/"
        )

        val url = client.buildPositionUrl(
            collectionId = "surface",
            lon = -105.25,
            lat = 40.01,
            parameters = listOf("temp", "wind"),
            datetime = "2026-12-05T12:00:00Z",
            z = "1000"
        )
        assertEquals("/api/collections/surface/position", url.encodedPath)
        assertEquals("temp,wind", url.queryParameter("parameter-name"))
        assertEquals("2026-12-05T12:00:00Z", url.queryParameter("datetime"))
        assertEquals("1000", url.queryParameter("z"))
        assertEquals("json", url.queryParameter("f"))

        assertThrows(IllegalArgumentException::class.java) {
            client.buildPositionUrl("   ", 0.0, 0.0)
        }

        // Validation errors through queryPositionResult -> UpstreamError(0, retryable=false)
        val badCoords = client.queryPositionResult("surface", Double.NaN, 40.0)
        assertTrue(badCoords is EdrResult.UpstreamError && badCoords.httpCode == 0 && !badCoords.retryable)
        val badLon = client.queryPositionResult("surface", 181.0, 40.0)
        assertTrue(badLon is EdrResult.UpstreamError && badLon.httpCode == 0)
        val badLat = client.queryPositionResult("surface", 0.0, -91.0)
        assertTrue(badLat is EdrResult.UpstreamError && badLat.httpCode == 0)
        val badParam = client.queryPositionResult("surface", 0.0, 0.0, parameters = listOf("a,b"))
        assertTrue(badParam is EdrResult.UpstreamError && badParam.httpCode == 0)
        val blankParam = client.queryPositionResult("surface", 0.0, 0.0, parameters = listOf(" "))
        assertTrue(blankParam is EdrResult.UpstreamError && blankParam.httpCode == 0)

        // Validation errors through queryPosition -> Result.failure
        assertTrue(client.queryPosition("", 0.0, 0.0).isFailure)
        assertTrue(client.queryPosition("surface", Double.POSITIVE_INFINITY, 0.0).isFailure)
        assertTrue(client.queryPosition("surface", 200.0, 0.0).isFailure)
        assertTrue(client.queryPosition("surface", 0.0, 95.0).isFailure)
        assertTrue(client.queryPosition("surface", 0.0, 0.0, parameters = listOf("bad,name")).isFailure)
    }

    @Test
    fun edrQueryPositionResultCoversHttpErrorsContentTypesLimitsCredentialsAndSuccess() = runTest {
        var handler: (Request) -> Response = { error("unset") }
        val httpClient = OkHttpClient.Builder()
            .addInterceptor { chain -> handler(chain.request()) }
            .build()
        val client = OgcEdrClient(httpClient, "https://edr.example.test")

        fun buildResponse(
            req: Request,
            code: Int,
            bodyText: String,
            contentType: String? = "application/prs.coverage+json",
            retryAfter: String? = null
        ): Response = Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("msg")
            .apply {
                contentType?.let { header("Content-Type", it) }
                retryAfter?.let { header("Retry-After", it) }
            }
            .body(bodyText.toResponseBody((contentType ?: "application/json").toMediaType()))
            .build()

        // 1. 429 with clamped Retry-After (> 300 -> 300) and 503 with missing Retry-After (default 10)
        handler = { buildResponse(it, 429, "slow down", retryAfter = "999") }
        val rate429 = client.queryPositionResult("c", -105.0, 40.0) as EdrResult.RateLimited
        assertEquals(300L, rate429.retryAfterSeconds)
        assertTrue(client.queryPosition("c", -105.0, 40.0).isFailure)

        handler = { buildResponse(it, 503, "busy", retryAfter = null) }
        val rate503 = client.queryPositionResult("c", -105.0, 40.0) as EdrResult.RateLimited
        assertEquals(10L, rate503.retryAfterSeconds)

        val futureDate = DateTimeFormatter.RFC_1123_DATE_TIME
            .withZone(ZoneOffset.UTC)
            .format(Instant.now().plusSeconds(45))
        handler = { buildResponse(it, 429, "date", retryAfter = futureDate) }
        val rateDate = client.queryPositionResult("c", -105.0, 40.0) as EdrResult.RateLimited
        assertTrue(rateDate.retryAfterSeconds in 1L..300L)

        // 2. 404 (not retryable), 408 (retryable), 500 (retryable)
        handler = { buildResponse(it, 404, "missing") }
        val err404 = client.queryPositionResult("c", -105.0, 40.0) as EdrResult.UpstreamError
        assertEquals(404, err404.httpCode)
        assertFalse(err404.retryable)

        handler = { buildResponse(it, 408, "timeout") }
        assertTrue((client.queryPositionResult("c", -105.0, 40.0) as EdrResult.UpstreamError).retryable)

        handler = { buildResponse(it, 500, "boom") }
        assertTrue((client.queryPositionResult("c", -105.0, 40.0) as EdrResult.UpstreamError).retryable)
        assertTrue(client.queryPosition("c", -105.0, 40.0).isFailure)

        // 3. Captive portal HTML & unexpected content-type
        handler = { buildResponse(it, 200, "<html>login</html>", contentType = "text/html; charset=utf-8") }
        val htmlErr = client.queryPositionResult("c", -105.0, 40.0) as EdrResult.UpstreamError
        assertTrue(htmlErr.retryable)
        assertTrue(htmlErr.message.contains("HTML"))

        handler = { buildResponse(it, 200, "<xml/>", contentType = "application/xml") }
        val xmlErr = client.queryPositionResult("c", -105.0, 40.0) as EdrResult.UpstreamError
        assertFalse(xmlErr.retryable)

        // 4. Declared oversized Content-Length and chunked oversized body
        handler = { req ->
            val bigBody = ByteArray(OgcEdrClient.MAX_EDR_BYTES.toInt() + 16) { 'a'.code.toByte() }
                .toResponseBody("application/json".toMediaType())
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .header("Content-Type", "application/json").body(bigBody).build()
        }
        val declaredOversized = client.queryPositionResult("c", -105.0, 40.0) as EdrResult.UpstreamError
        assertTrue(declaredOversized.message.contains("exceeded"))

        handler = { req ->
            val chunkedBig = object : ResponseBody() {
                override fun contentType() = "application/json".toMediaType()
                override fun contentLength() = -1L
                override fun source(): BufferedSource = Buffer().write(ByteArray(OgcEdrClient.MAX_EDR_BYTES.toInt() + 10) { 'x'.code.toByte() })
            }
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .header("Content-Type", "application/json").body(chunkedBig).build()
        }
        val chunkedOversized = client.queryPositionResult("c", -105.0, 40.0) as EdrResult.UpstreamError
        assertTrue(chunkedOversized.message.contains("exceeded"))

        // 5. Empty body & malformed JSON
        handler = { buildResponse(it, 200, "") }
        val emptyErr = client.queryPositionResult("c", -105.0, 40.0) as EdrResult.UpstreamError
        assertEquals("Empty EDR response", emptyErr.message)

        handler = { buildResponse(it, 200, "{not-json") }
        val parseErr = client.queryPositionResult("c", -105.0, 40.0) as EdrResult.UpstreamError
        assertEquals(0, parseErr.httpCode)

        // 6. IOException -> Offline
        handler = { throw IOException("no route") }
        val offline = client.queryPositionResult("c", -105.0, 40.0) as EdrResult.Offline
        assertEquals("no route", offline.message)
        assertTrue(client.queryPosition("c", -105.0, 40.0).isFailure)

        // 7. Throwing credentialProvider -> UpstreamError
        val failingCredClient = OgcEdrClient(
            httpClient = httpClient,
            baseUrl = "https://edr.example.test",
            credentialProvider = object : OgcCredentialProvider {
                override fun apply(request: Request.Builder, url: HttpUrl) {
                    throw SecurityException("keystore locked")
                }
            }
        )
        val credErr = failingCredClient.queryPositionResult("c", -105.0, 40.0) as EdrResult.UpstreamError
        assertEquals("Could not provide OGC credentials", credErr.message)

        // 8. Success with valid CoverageJSON + timestampIso
        val validCoverage = """
            {
              "domain": { "type": "Domain", "axes": { "t": { "values": ["2026-12-05T12:00:00Z"] } } },
              "parameters": { "temp": { "unit": { "symbol": "C" } } },
              "ranges": { "temp": { "axisNames": ["t"], "shape": [1], "values": [18.5] } }
            }
        """.trimIndent()
        handler = { buildResponse(it, 200, validCoverage) }
        val success = client.queryPositionResult("c", -105.0, 40.0) as EdrResult.Success
        assertEquals("2026-12-05T12:00:00Z", success.timestampIso)
        assertTrue(success.summary.contains("18.5"))
        val identify = client.queryPosition("c", -105.0, 40.0).getOrThrow()
        assertEquals(-105.0, identify.lon, 0.0)
        assertEquals(40.0, identify.lat, 0.0)
        assertNotNull(identify.coverage)
    }

    @Test
    fun edrExecuteCancellableCancelsCallAndPropagatesCancellation() = kotlinx.coroutines.runBlocking {
        val started = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val release = CountDownLatch(1)
        val wasCanceled = AtomicBoolean(false)
        val httpClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                try {
                    val call = chain.call()
                    started.countDown()
                    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
                    while (!call.isCanceled() && System.nanoTime() < deadline && release.count > 0) {
                        Thread.sleep(10)
                    }
                    wasCanceled.set(call.isCanceled())
                    throw IOException("canceled")
                } finally {
                    finished.countDown()
                }
            }
            .build()
        val client = OgcEdrClient(httpClient, "https://edr.example.test")
        val caughtCancellation = CompletableDeferred<Boolean>()
        val job = launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                client.queryPosition("c", -105.0, 40.0)
                caughtCancellation.complete(false)
            } catch (_: CancellationException) {
                caughtCancellation.complete(true)
            }
        }
        try {
            assertTrue("interceptor did not start", started.await(5, TimeUnit.SECONDS))
            job.cancel()
            job.join()
            assertTrue("interceptor did not finish", finished.await(10, TimeUnit.SECONDS))
            assertTrue("expected CancellationException", caughtCancellation.await())
            assertTrue("expected OkHttp call to be canceled", wasCanceled.get())
        } finally {
            job.cancel()
            release.countDown()
        }
    }

    // endregion

    // region FileTemporalFrameCacheIndex

    @Test
    fun temporalFrameCacheHandlesMissingCorruptOversizedBackingCacheAndLimits() {
        val baseDir = tempFolder.newFolder("temporal_cache")
        val indexFile = File(baseDir, "nested/index.json")
        var backingAvailable = true
        val cache = FileTemporalFrameCacheIndex(
            indexFile = indexFile,
            window = Duration.ofHours(6),
            hasBackingCache = { backingAvailable }
        )
        val now = Instant.parse("2026-12-05T18:00:00Z")

        // Missing file baseline
        assertTrue(cache.loadValidTimestamps("radar", "https://t/{z}/{y}/{x}", now).isEmpty())
        assertEquals(0, cache.cachedFrameCount(now))
        assertEquals(0, cache.pruneExpired(now))

        // Record out-of-window (too old and future) -> ignored; valid -> stored & deduplicated
        cache.recordAvailable("radar", "https://t/{z}/{y}/{x}", now.minus(Duration.ofHours(7)), now)
        cache.recordAvailable("radar", "https://t/{z}/{y}/{x}", now.plusSeconds(60), now)
        assertFalse(indexFile.exists())

        val t1 = now.minus(Duration.ofHours(5))
        val t2 = now.minus(Duration.ofMinutes(10))
        cache.recordAvailable("radar", "https://t/{z}/{y}/{x}", t2, now)
        cache.recordAvailable("radar", "https://t/{z}/{y}/{x}", t1, now)
        cache.recordAvailable("radar", "https://t/{z}/{y}/{x}", t1, now) // duplicate
        assertTrue(indexFile.isFile)
        assertEquals(listOf(t1, t2), cache.loadValidTimestamps("radar", "https://t/{z}/{y}/{x}", now).toList())
        assertEquals(2, cache.cachedFrameCount(now))

        // In-memory snapshot cache hit with in-place partial prune, then full prune deleting indexFile
        val laterPartial = now.plus(Duration.ofHours(2))
        assertEquals(1, cache.pruneExpired(laterPartial))
        assertEquals(setOf(t2), cache.loadValidTimestamps("radar", "https://t/{z}/{y}/{x}", laterPartial))

        val laterAllExpired = now.plus(Duration.ofHours(8))
        assertEquals(1, cache.pruneExpired(laterAllExpired))
        assertFalse(indexFile.exists())

        // Corrupt JSON file is deleted cleanly
        indexFile.parentFile!!.mkdirs()
        indexFile.writeText("{corrupt json")
        assertTrue(cache.loadValidTimestamps("radar", "https://t/{z}/{y}/{x}", now).isEmpty())
        assertFalse(indexFile.exists())

        // Blank file returns empty
        indexFile.writeText("   ")
        assertTrue(cache.loadValidTimestamps("radar", "https://t/{z}/{y}/{x}", now).isEmpty())

        // Oversized index file (> 256 KiB) is cleared
        indexFile.writeText(" ".repeat(260 * 1024))
        assertEquals(0, cache.cachedFrameCount(now))
        assertFalse(indexFile.exists())

        // Disk file with non-array entry, invalid string elements, and > MAX_PARSED_KEYS
        val diskObj = JSONObject().apply {
            put("notArray", "ignored")
            put("allInvalid", JSONArray().put("bad").put("alsoBad"))
            put("mixed", JSONArray().put("bad").put(t1.epochSecond).put(now.plusSeconds(999).epochSecond))
            repeat(70) { idx ->
                put("extra-$idx", JSONArray().put(now.minusSeconds(idx.toLong()).epochSecond))
            }
        }
        indexFile.writeText(diskObj.toString())
        val freshCache = FileTemporalFrameCacheIndex(indexFile, Duration.ofHours(6))
        val prunedCount = freshCache.pruneExpired(now)
        assertTrue(prunedCount > 0)
        // Enforces MAX_KEYS (16)
        assertTrue(freshCache.cachedFrameCount(now) <= 16)

        // > 64 distinct entryKeyCache lookups + MAX_KEYS eviction keeping protectedKey
        repeat(70) { idx ->
            cache.recordAvailable("layer-$idx", "https://t/$idx/{z}/{y}/{x}", now.minusSeconds(idx.toLong()), now)
        }
        assertEquals(16, cache.cachedFrameCount(now))

        // hasBackingCache = false clears index on loadValidTimestamps & cachedFrameCount
        backingAvailable = false
        assertTrue(cache.loadValidTimestamps("layer-69", "https://t/69/{z}/{y}/{x}", now).isEmpty())
        assertFalse(indexFile.exists())
        cache.recordAvailable("layer-69", "https://t/69/{z}/{y}/{x}", now, now)
        assertEquals(0, cache.cachedFrameCount(now))
        assertFalse(indexFile.exists())
    }

    // endregion

    // region OgcEndpointDiscoveryClient

    @Test
    fun ogcEndpointDiscoveryClientCoversSuccessErrorsLimitsAndParsing() = kotlinx.coroutines.runBlocking {
        var handler: (Request) -> Response = { error("unset") }
        val httpClient = OkHttpClient.Builder()
            .addInterceptor { chain -> handler(chain.request()) }
            .build()
        val client = OgcEndpointDiscoveryClient(httpClient, "https://ogc.example.test/")

        fun resp(req: Request, code: Int, body: String, ct: String? = "application/json"): Response =
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("msg")
                .apply { ct?.let { header("Content-Type", it) } }
                .body(body.toResponseBody((ct ?: "application/json").toMediaType()))
                .build()

        // Non-2xx
        handler = { resp(it, 502, "bad gateway") }
        assertTrue(client.discoverCollections().isFailure)

        // Captive portal HTML & non-JSON content type
        handler = { resp(it, 200, "<html>portal</html>", "text/html") }
        assertTrue(client.discoverCollections().exceptionOrNull()!!.message!!.contains("HTML"))

        handler = { resp(it, 200, "<xml/>", "application/xml") }
        assertTrue(client.discoverCollections().exceptionOrNull()!!.message!!.contains("Unexpected content type"))

        // Declared oversized & chunked oversized
        handler = { req ->
            val big = ByteArray(OgcEndpointDiscoveryClient.MAX_DISCOVERY_BYTES.toInt() + 10) { 'a'.code.toByte() }
                .toResponseBody("application/json".toMediaType())
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .header("Content-Type", "application/json").body(big).build()
        }
        assertTrue(client.discoverCollections().exceptionOrNull()!!.message!!.contains("exceeded"))

        handler = { req ->
            val chunkedBig = object : ResponseBody() {
                override fun contentType() = "application/json".toMediaType()
                override fun contentLength() = -1L
                override fun source(): BufferedSource =
                    Buffer().write(ByteArray(OgcEndpointDiscoveryClient.MAX_DISCOVERY_BYTES.toInt() + 10) { 'b'.code.toByte() })
            }
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .header("Content-Type", "application/json").body(chunkedBig).build()
        }
        assertTrue(client.discoverCollections().exceptionOrNull()!!.message!!.contains("exceeded"))

        // Blank body
        handler = { resp(it, 200, "   ") }
        assertTrue(client.discoverCollections().exceptionOrNull()!!.message!!.contains("Empty"))

        // Credential provider failure
        val badCredClient = OgcEndpointDiscoveryClient(
            httpClient = httpClient,
            baseUrl = "https://ogc.example.test",
            credentialProvider = object : OgcCredentialProvider {
                override fun apply(request: Request.Builder, url: HttpUrl) {
                    throw RuntimeException("secret error")
                }
            }
        )
        assertEquals("Could not provide OGC credentials", badCredClient.discoverCollections().exceptionOrNull()!!.message)

        // Valid response with missing collections array -> empty list
        handler = { resp(it, 200, "{}") }
        assertTrue(client.discoverCollections().getOrThrow().isEmpty())

        // Valid response with mixed valid/invalid collections and links + caps
        val payload = JSONObject().put("collections", JSONArray().apply {
            put("not-an-object")
            put(JSONObject().put("title", "missing id"))
            put(JSONObject().apply {
                put("id", "radar")
                put("title", "Radar")
                put("description", JSONObject.NULL)
                put("links", JSONArray().apply {
                    put("bad-link")
                    put(JSONObject().put("rel", "tiles")) // missing href
                    put(JSONObject().put("href", "https://ogc.example.test/tiles").put("rel", "tiles").put("type", "image/png"))
                })
            })
        }).toString()
        handler = { resp(it, 200, payload) }
        val discovered = client.discoverCollections().getOrThrow()
        assertEquals(1, discovered.size)
        assertEquals("radar", discovered[0].id)
        assertNull(discovered[0].description)
        assertEquals(1, discovered[0].links.size)
        assertEquals("tiles", discovered[0].links[0].rel)

        // Caps on parseCollections
        val manyCollections = JSONObject().put("collections", JSONArray().apply {
            repeat(OgcEndpointDiscoveryClient.MAX_COLLECTIONS + 10) { idx ->
                val links = JSONArray().apply {
                    if (idx == 0) {
                        repeat(OgcEndpointDiscoveryClient.MAX_LINKS_PER_COLLECTION + 10) { l ->
                            put(JSONObject().put("href", "https://ogc.example.test/l/$l"))
                        }
                    }
                }
                put(JSONObject().put("id", "c-$idx").put("links", links))
            }
        }).toString()
        val capped = parseCollections(manyCollections)
        assertEquals(OgcEndpointDiscoveryClient.MAX_COLLECTIONS, capped.size)
        assertEquals(OgcEndpointDiscoveryClient.MAX_LINKS_PER_COLLECTION, capped[0].links.size)

        // Cancellation propagates instead of being wrapped in Result.failure
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val slowHttp = OkHttpClient.Builder().addInterceptor {
            started.countDown()
            release.await(5, TimeUnit.SECONDS)
            throw IOException("canceled")
        }.build()
        val slowDiscovery = OgcEndpointDiscoveryClient(slowHttp, "https://ogc.example.test")
        val caught = CompletableDeferred<Boolean>()
        val job = launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                slowDiscovery.discoverCollections()
                caught.complete(false)
            } catch (_: CancellationException) {
                caught.complete(true)
            }
        }
        assertTrue(started.await(3, TimeUnit.SECONDS))
        job.cancel()
        release.countDown()
        assertTrue(caught.await())
    }

    // endregion
}
