package com.geoauto.app.networking

import android.app.Application
import okhttp3.Request
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.net.InetAddress

/** Contract edge states served only from numeric loopback; these tests never use live feeds. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class HermeticHttpFixtureTest {
    @Test
    fun sharedClientReadsLoopbackLiveAndRateLimitedFixturesDeterministically() {
        val server = MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
                "/live" -> MockResponse.Builder()
                    .addHeader("Date", "Mon, 28 Dec 2026 18:00:00 GMT")
                    .body("{\"status\":\"LIVE\",\"frame\":72}").build()
                "/rate-limit" -> MockResponse.Builder().code(429)
                    .addHeader("Retry-After", "30")
                    .body("{\"error\":\"rate limited\"}").build()
                else -> MockResponse.Builder().code(404).build()
            }
        }

        try {
            val context = RuntimeEnvironment.getApplication()
            SharedOkHttpFactory.resetForTests(context)
            val client = SharedOkHttpFactory.create(context, NetworkTelemetryStore())
            client.newCall(Request.Builder().url(server.url("/live")).build()).execute().use { response ->
                assertEquals(200, response.code)
                assertEquals("Mon, 28 Dec 2026 18:00:00 GMT", response.header("Date"))
                assertTrue(response.body.string().contains("\"frame\":72"))
            }
            client.newCall(Request.Builder().url(server.url("/rate-limit")).build()).execute().use { response ->
                assertEquals(429, response.code)
                assertEquals("30", response.header("Retry-After"))
            }

            assertEquals("/live", server.takeRequest().url.encodedPath)
            assertEquals("/rate-limit", server.takeRequest().url.encodedPath)
        } finally {
            SharedOkHttpFactory.resetForTests(RuntimeEnvironment.getApplication())
            server.close()
        }
    }
}
