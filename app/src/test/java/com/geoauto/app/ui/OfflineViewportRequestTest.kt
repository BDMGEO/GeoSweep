package com.geoauto.app.ui

import com.geoauto.app.AppServicesContainer
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType
import com.geoauto.app.offline.OfflineBounds
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineViewportRequestTest {

    private var savedHttpClient: Any? = null
    private var httpClientReplaced = false

    @After
    fun tearDown() {
        if (httpClientReplaced) {
            setAppServicesHttpClient(savedHttpClient)
            savedHttpClient = null
            httpClientReplaced = false
        }
    }

    @Test
    fun captureCurrentMapOfflineBoundsBuildsSymmetricFallbackBoxWhenMapIsNull() {
        val bounds = captureCurrentMapOfflineBounds(
            map = null,
            fallbackLat = 39.0707,
            fallbackLon = -75.5602,
        )

        assertEquals(39.0707 - 0.12, bounds.south, 1e-6)
        assertEquals(39.0707 + 0.12, bounds.north, 1e-6)
        assertEquals(-75.5602 - 0.15, bounds.west, 1e-6)
        assertEquals(-75.5602 + 0.15, bounds.east, 1e-6)
    }

    @Test
    fun captureCurrentMapOfflineBoundsClampsPolesAntimeridianAndNonFiniteCoords() {
        val nonFinite = captureCurrentMapOfflineBounds(
            map = null,
            fallbackLat = Double.NaN,
            fallbackLon = Double.POSITIVE_INFINITY,
        )
        assertEquals(39.0707 - 0.12, nonFinite.south, 1e-6)
        assertEquals(39.0707 + 0.12, nonFinite.north, 1e-6)
        assertEquals(-75.5602 - 0.15, nonFinite.west, 1e-6)
        assertEquals(-75.5602 + 0.15, nonFinite.east, 1e-6)

        val northPoleEastEdge = captureCurrentMapOfflineBounds(
            map = null,
            fallbackLat = 89.5,
            fallbackLon = 185.0,
        )
        assertEquals(80.0 - 0.12, northPoleEastEdge.south, 1e-6)
        assertEquals(80.0 + 0.12, northPoleEastEdge.north, 1e-6)
        assertEquals(179.5 - 0.15, northPoleEastEdge.west, 1e-6)
        assertEquals(179.5 + 0.15, northPoleEastEdge.east, 1e-6)

        val southPoleWestEdge = captureCurrentMapOfflineBounds(
            map = null,
            fallbackLat = -89.5,
            fallbackLon = -185.0,
        )
        assertEquals(-80.0 - 0.12, southPoleWestEdge.south, 1e-6)
        assertEquals(-80.0 + 0.12, southPoleWestEdge.north, 1e-6)
        assertEquals(-179.5 - 0.15, southPoleWestEdge.west, 1e-6)
        assertEquals(-179.5 + 0.15, southPoleWestEdge.east, 1e-6)
    }

    @Test
    fun createCurrentViewportOfflineRequestReturnsNullWhenBoundsAndMapAreBothNull() = runTest {
        val result = createCurrentViewportOfflineRequest(
            name = "Unavailable",
            explicitBounds = null,
            map = null,
            styleUrl = "https://maps.example/style.json",
            minZoom = 4.0,
            maxZoom = 12.0,
            cacheableLayers = emptyList(),
        )
        assertNull(result)
    }

    @Test
    fun createCurrentViewportOfflineRequestFetchesStyleAndFiltersEnabledCacheableLayers() = runTest {
        val styleJson = """{"version":8,"sources":{},"layers":[]}"""
        var receivedAcceptHeader: String? = null
        installMockHttpClient { request ->
            receivedAcceptHeader = request.header("Accept")
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(styleJson.toResponseBody("application/json".toMediaType()))
                .build()
        }

        val enabledOffline = MapLayerConfig(
            id = "static-topo",
            name = "Topo",
            urlTemplate = "https://tiles.example/topo/{z}/{y}/{x}.png",
            type = MapLayerType.RASTER,
            cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
            enabled = true,
        )
        val disabledOffline = MapLayerConfig(
            id = "static-disabled",
            name = "Disabled",
            urlTemplate = "https://tiles.example/dis/{z}/{y}/{x}.png",
            type = MapLayerType.RASTER,
            cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
            enabled = false,
        )
        val realtimeEnabled = MapLayerConfig(
            id = "live-nexrad",
            name = "NEXRAD",
            urlTemplate = "https://tiles.example/nexrad/{z}/{y}/{x}.png",
            type = MapLayerType.RASTER,
            cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
            enabled = true,
        )

        val bounds = OfflineBounds(south = 38.5, west = -76.0, north = 39.5, east = -75.0)
        val request = createCurrentViewportOfflineRequest(
            name = "Chesapeake",
            explicitBounds = bounds,
            map = null,
            styleUrl = "https://maps.example/styles/dark.json",
            minZoom = 4.0,
            maxZoom = 12.0,
            cacheableLayers = listOf(enabledOffline, disabledOffline, realtimeEnabled),
        )

        assertNotNull(request)
        assertEquals("application/json", receivedAcceptHeader)
        assertEquals("Chesapeake", request!!.name)
        assertEquals(bounds, request.bounds)
        assertEquals(styleJson, request.baseStyleJson)
        assertEquals("https://maps.example/styles/dark.json", request.baseStyleUrl)
        assertEquals(4.0, request.minZoom, 0.0)
        assertEquals(12.0, request.maxZoom, 0.0)
        assertEquals(listOf("static-topo"), request.cacheableLayers.map { it.id })
    }

    @Test
    fun createCurrentViewportOfflineRequestThrowsOnHttpErrorAndOversizedStyleResponse() {
        val bounds = OfflineBounds(south = 38.5, west = -76.0, north = 39.5, east = -75.0)

        installMockHttpClient { request ->
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(503)
                .message("Service Unavailable")
                .body("unavailable".toResponseBody("text/plain".toMediaType()))
                .build()
        }

        val httpError = assertThrows(IllegalStateException::class.java) {
            kotlinx.coroutines.runBlocking {
                createCurrentViewportOfflineRequest(
                    name = "Failed HTTP",
                    explicitBounds = bounds,
                    map = null,
                    styleUrl = "https://maps.example/style.json",
                    minZoom = 4.0,
                    maxZoom = 12.0,
                    cacheableLayers = emptyList(),
                )
            }
        }
        assertTrue(httpError.message.orEmpty().contains("HTTP 503"))

        installMockHttpClient { request ->
            val oversizedBody = ByteArray(2 * 1024 * 1024 + 1) { 'x'.code.toByte() }
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(oversizedBody.toResponseBody("application/json".toMediaType()))
                .build()
        }

        val sizeError = assertThrows(IllegalStateException::class.java) {
            kotlinx.coroutines.runBlocking {
                createCurrentViewportOfflineRequest(
                    name = "Oversized Style",
                    explicitBounds = bounds,
                    map = null,
                    styleUrl = "https://maps.example/style.json",
                    minZoom = 4.0,
                    maxZoom = 12.0,
                    cacheableLayers = emptyList(),
                )
            }
        }
        assertTrue(sizeError.message.orEmpty().contains("2 MiB"))
    }

    private fun installMockHttpClient(handler: (okhttp3.Request) -> Response) {
        if (!httpClientReplaced) {
            savedHttpClient = getAppServicesHttpClient()
            httpClientReplaced = true
        }
        val client = OkHttpClient.Builder()
            .addInterceptor { chain -> handler(chain.request()) }
            .build()
        setAppServicesHttpClient(client)
    }

    private fun getAppServicesHttpClient(): Any? {
        val field = AppServicesContainer::class.java.getDeclaredField("httpClient")
        field.isAccessible = true
        return field.get(AppServicesContainer)
    }

    private fun setAppServicesHttpClient(value: Any?) {
        val field = AppServicesContainer::class.java.getDeclaredField("httpClient")
        field.isAccessible = true
        field.set(AppServicesContainer, value)
    }
}
