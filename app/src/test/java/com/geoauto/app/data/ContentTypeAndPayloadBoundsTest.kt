package com.geoauto.app.data

import com.geoauto.app.data.network.OgcEndpointDiscoveryClient
import com.geoauto.app.data.network.parseCollections
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentTypeAndPayloadBoundsTest {

    @Test
    fun edrClientRejectsCaptivePortalHtmlPayload() = runBlocking {
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "text/html; charset=utf-8")
                    .body("<html><body>Sign in</body></html>".toResponseBody("text/html".toMediaType()))
                    .build()
            })
            .build()

        val edrClient = OgcEdrClient(
            httpClient = client,
            baseUrl = "https://edr.example.test",
        )
        val result = edrClient.queryPositionResult(collectionId = "surface-weather", lon = -105.0, lat = 40.0)
        assertTrue(result is EdrResult.UpstreamError)
        assertTrue((result as EdrResult.UpstreamError).message.contains("HTML", ignoreCase = true))
    }

    @Test
    fun discoveryClientRejectsHtmlAndCapsCollectionCount() = runBlocking {
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "text/html")
                    .body("<html>Captive portal</html>".toResponseBody("text/html".toMediaType()))
                    .build()
            })
            .build()

        val discovery = OgcEndpointDiscoveryClient(client, "https://gis.example.test")
        val res = discovery.discoverCollections()
        assertTrue(res.isFailure)
        assertTrue(res.exceptionOrNull()?.message.orEmpty().contains("HTML", ignoreCase = true))

        val hugeArray = (0 until 400).joinToString(",") { "{\"id\":\"c$it\"}" }
        val parsed = parseCollections("{\"collections\":[$hugeArray]}")
        assertEquals(OgcEndpointDiscoveryClient.MAX_COLLECTIONS, parsed.size)
    }
}
