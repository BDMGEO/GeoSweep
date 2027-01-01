package com.geoauto.app.data

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class OgcEdrClientCoverageTest {

    @Test
    fun queryPositionResultValidatesCoordinateBoundsAndParameters() = runTest {
        val httpClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "application/json")
                    .body("""{"ranges":{}}""".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val client = OgcEdrClient(httpClient, "https://edr.example.test")

        listOf(
            0.0 to Double.NaN,
            0.0 to Double.POSITIVE_INFINITY,
            0.0 to Double.NEGATIVE_INFINITY,
            Double.NaN to 0.0,
            Double.POSITIVE_INFINITY to 0.0,
            Double.NEGATIVE_INFINITY to 0.0,
            -181.0 to 40.0,
            181.0 to 40.0,
            0.0 to -91.0,
            0.0 to 91.0
        ).forEach { (lon, lat) ->
            val err = client.queryPositionResult("surface", lon, lat) as EdrResult.UpstreamError
            assertEquals(0, err.httpCode)
            assertEquals(false, err.retryable)
        }

        val badMixedParams = client.queryPositionResult(
            collectionId = "surface",
            lon = -105.0,
            lat = 40.0,
            parameters = listOf("temp", "bad,param")
        ) as EdrResult.UpstreamError
        assertEquals(0, badMixedParams.httpCode)

        val blankSecondParam = client.queryPositionResult(
            collectionId = "surface",
            lon = -105.0,
            lat = 40.0,
            parameters = listOf("temp", " ")
        ) as EdrResult.UpstreamError
        assertEquals(0, blankSecondParam.httpCode)

        val validResult = client.queryPositionResult(
            collectionId = "surface",
            lon = -105.0,
            lat = 40.0,
            parameters = listOf("temp", "wind")
        )
        assertTrue(validResult is EdrResult.Success)
    }

    @Test
    fun queryPositionValidatesCoordinateBoundsAndParameters() = runTest {
        val httpClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "application/json")
                    .body("""{"ranges":{}}""".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val client = OgcEdrClient(httpClient, "https://edr.example.test")

        listOf(
            0.0 to Double.NaN,
            0.0 to Double.POSITIVE_INFINITY,
            0.0 to Double.NEGATIVE_INFINITY,
            Double.NaN to 0.0,
            Double.POSITIVE_INFINITY to 0.0,
            Double.NEGATIVE_INFINITY to 0.0,
            -181.0 to 0.0,
            181.0 to 0.0,
            0.0 to -91.0,
            0.0 to 91.0
        ).forEach { (lon, lat) ->
            assertTrue(client.queryPosition("surface", lon, lat).isFailure)
        }

        assertTrue(client.queryPosition("surface", 0.0, 0.0, parameters = listOf(" ")).isFailure)
        assertTrue(client.queryPosition("surface", 0.0, 0.0, parameters = listOf("temp", "")).isFailure)

        val success = client.queryPosition(
            collectionId = "surface",
            lon = -105.0,
            lat = 40.0,
            parameters = listOf("temp", "wind"),
            datetime = "2026-12-05T12:00:00Z",
            z = "1000"
        )
        assertTrue(success.isSuccess)
    }

    @Test
    fun queryPositionResultHandlesMissingOrBlankContentTypeAndTimestampEdgeCases() = runTest {
        var handler: (Request) -> Response = { error("unset") }
        val httpClient = OkHttpClient.Builder()
            .addInterceptor { chain -> handler(chain.request()) }
            .build()
        val client = OgcEdrClient(httpClient, "https://edr.example.test")

        // Missing Content-Type header and no "t" axis
        handler = { req ->
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("""{"domain":{"type":"Domain","axes":{}},"ranges":{}}""".toResponseBody(null))
                .build()
        }
        val noHeaderResult = client.queryPositionResult("c", -105.0, 40.0) as EdrResult.Success
        assertNull(noHeaderResult.timestampIso)

        // Blank Content-Type header and empty "t" axis values
        handler = { req ->
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("Content-Type", "   ")
                .body("""{"domain":{"type":"Domain","axes":{"t":{"values":[]}}},"ranges":{}}""".toResponseBody(null))
                .build()
        }
        val blankHeaderResult = client.queryPositionResult("c", -105.0, 40.0) as EdrResult.Success
        assertNull(blankHeaderResult.timestampIso)

        // Non-TextValue last entry in "t" axis
        handler = { req ->
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("Content-Type", "application/json")
                .body("""{"domain":{"type":"Domain","axes":{"t":{"values":[42.5]}}},"ranges":{}}""".toResponseBody("application/json".toMediaType()))
                .build()
        }
        val numericTimeResult = client.queryPositionResult("c", -105.0, 40.0) as EdrResult.Success
        assertNull(numericTimeResult.timestampIso)
    }

    @Test
    fun queryPositionResultUsesDefaultMessagesWhenExceptionMessageIsNull() = runTest {
        var handler: (Request) -> Response = { error("unset") }
        val httpClient = OkHttpClient.Builder()
            .addInterceptor { chain -> handler(chain.request()) }
            .build()
        val client = OgcEdrClient(httpClient, "https://edr.example.test")

        // IOException with null message -> "Network unavailable"
        handler = { throw IOException() }
        val offline = client.queryPositionResult("c", -105.0, 40.0) as EdrResult.Offline
        assertEquals("Network unavailable", offline.message)

        // IllegalArgumentException with null message -> "Invalid EDR request"
        handler = { req ->
            val badBody = object : ResponseBody() {
                override fun contentType() = "application/json".toMediaType()
                override fun contentLength(): Long = throw IllegalArgumentException()
                override fun source(): BufferedSource = Buffer()
            }
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("Content-Type", "application/json")
                .body(badBody)
                .build()
        }
        val invalidReq = client.queryPositionResult("c", -105.0, 40.0) as EdrResult.UpstreamError
        assertEquals(0, invalidReq.httpCode)
        assertEquals("Invalid EDR request", invalidReq.message)
        assertEquals(false, invalidReq.retryable)

        // Generic Exception with null message -> "Malformed EDR response"
        handler = { req ->
            val badBody = object : ResponseBody() {
                override fun contentType() = "application/json".toMediaType()
                override fun contentLength(): Long = throw IllegalStateException()
                override fun source(): BufferedSource = Buffer()
            }
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("Content-Type", "application/json")
                .body(badBody)
                .build()
        }
        val malformed = client.queryPositionResult("c", -105.0, 40.0) as EdrResult.UpstreamError
        assertEquals(0, malformed.httpCode)
        assertEquals("Malformed EDR response", malformed.message)
        assertEquals(false, malformed.retryable)
    }

    @Test
    fun executeCancellableClosesResponseWhenCancelledAfterResumeAndWhenInactive() = runTest {
        // 1. Continuation active during onResponse, then job cancelled before resumed coroutine runs -> onCancellation closes body
        val resumedBodyClosed = AtomicBoolean(false)
        val resumedLatch = CountDownLatch(1)
        val resumeClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val body = object : ResponseBody() {
                    override fun contentType() = "application/json".toMediaType()
                    override fun contentLength() = 2L
                    override fun source(): BufferedSource = Buffer().writeUtf8("{}")
                    override fun close() {
                        resumedBodyClosed.set(true)
                        super.close()
                    }
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body)
                    .build()
            }
            .build()

        val realCall1 = resumeClient.newCall(Request.Builder().url("https://edr.example.test/collections/c/position").build())
        val wrappedCall1 = object : Call by realCall1 {
            override fun enqueue(responseCallback: Callback) {
                realCall1.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        responseCallback.onFailure(call, e)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        responseCallback.onResponse(call, response)
                        resumedLatch.countDown()
                    }
                })
            }
        }

        val job1 = launch {
            OgcEdrClient.executeCancellable(wrappedCall1)
        }
        testScheduler.runCurrent()
        assertTrue("expected onResponse to complete", resumedLatch.await(5, TimeUnit.SECONDS))
        job1.cancel()
        testScheduler.advanceUntilIdle()
        assertTrue("expected resumed response to be closed on cancellation", resumedBodyClosed.get())

        // 2. Continuation already inactive when onResponse fires -> else branch closes response directly
        val inactiveBodyClosed = AtomicBoolean(false)
        val interceptorStarted = CountDownLatch(1)
        val releaseInterceptor = CountDownLatch(1)
        val callbackDone = CountDownLatch(1)
        val inactiveClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                interceptorStarted.countDown()
                releaseInterceptor.await(5, TimeUnit.SECONDS)
                val body = object : ResponseBody() {
                    override fun contentType() = "application/json".toMediaType()
                    override fun contentLength() = 2L
                    override fun source(): BufferedSource = Buffer().writeUtf8("{}")
                    override fun close() {
                        inactiveBodyClosed.set(true)
                        super.close()
                    }
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body)
                    .build()
            }
            .build()

        val realCall2 = inactiveClient.newCall(Request.Builder().url("https://edr.example.test/collections/c/position").build())
        val wrappedCall2 = object : Call by realCall2 {
            override fun enqueue(responseCallback: Callback) {
                realCall2.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        responseCallback.onFailure(call, e)
                        callbackDone.countDown()
                    }

                    override fun onResponse(call: Call, response: Response) {
                        responseCallback.onResponse(call, response)
                        callbackDone.countDown()
                    }
                })
            }
        }

        val job2 = launch {
            OgcEdrClient.executeCancellable(wrappedCall2)
        }
        testScheduler.runCurrent()
        assertTrue("expected interceptor to start", interceptorStarted.await(5, TimeUnit.SECONDS))
        job2.cancel()
        releaseInterceptor.countDown()
        assertTrue("expected onResponse to finish", callbackDone.await(5, TimeUnit.SECONDS))
        testScheduler.advanceUntilIdle()
        assertTrue("expected inactive-continuation response to be closed", inactiveBodyClosed.get())
    }

    @Test
    fun buildPositionUrlOmitsBlankDatetimeAndZ() {
        val client = OgcEdrClient(OkHttpClient(), "https://edr.example.test")

        val blankUrl = client.buildPositionUrl(
            collectionId = "surface",
            lon = -105.0,
            lat = 40.0,
            datetime = "   ",
            z = ""
        )
        assertNull(blankUrl.queryParameter("datetime"))
        assertNull(blankUrl.queryParameter("z"))

        val emptyAndBlankUrl = client.buildPositionUrl(
            collectionId = "surface",
            lon = -105.0,
            lat = 40.0,
            datetime = "",
            z = "   "
        )
        assertNull(emptyAndBlankUrl.queryParameter("datetime"))
        assertNull(emptyAndBlankUrl.queryParameter("z"))
    }

    @Test
    fun coverageJsonToSummaryHandlesMissingParameterAndBlankUnit() {
        val coverage = CoverageJson(
            domainType = "PointSeries",
            axes = emptyMap(),
            parameters = mapOf(
                "blankSymbol" to CoverageParameter("blankSymbol", null, "   ", null),
                "blankLabel" to CoverageParameter("blankLabel", null, null, "   ")
            ),
            ranges = linkedMapOf(
                "orphan" to CoverageRange("orphan", emptyList(), emptyList(), listOf(CoverageValue.NumberValue(10.0))),
                "blankSymbol" to CoverageRange("blankSymbol", emptyList(), emptyList(), listOf(CoverageValue.TextValue("ok"))),
                "blankLabel" to CoverageRange("blankLabel", emptyList(), emptyList(), listOf(CoverageValue.BooleanValue(true)))
            )
        )

        assertEquals(
            "orphan: 10.0 | blankSymbol: ok | blankLabel: true",
            coverage.toSummary()
        )
    }
}
