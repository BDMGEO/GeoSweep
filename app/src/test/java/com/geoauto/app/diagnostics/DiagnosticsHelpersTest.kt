package com.geoauto.app.diagnostics

import com.geoauto.app.catalog.CatalogSource
import com.geoauto.app.map.PerfSectionStats
import com.geoauto.app.networking.CachePolicy
import com.geoauto.app.networking.LayerCacheStats
import com.geoauto.app.networking.NetworkStats
import com.geoauto.app.networking.NetworkTransport
import com.geoauto.app.networking.SharedOkHttpFactory
import com.geoauto.app.networking.formatLayerDisplayName
import com.geoauto.app.ogc.FairUseBackoffInterceptor
import com.geoauto.app.ui.diagnostics.DiagnosticsUiState
import com.geoauto.app.ui.diagnostics.buildDiagnosticsUiState
import com.geoauto.app.ui.diagnostics.formatPerfSectionDisplayName
import com.geoauto.app.ui.diagnostics.formatRedactedDiagnosticsLog
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException

class DiagnosticsHelpersTest {
    @Test
    fun httpDiagnosticsAreBoundedAndRedactQueryValues() {
        val logger = DiagnosticsLogger(capacity = 2)
        logger.record(1, "GET", "https://user:secret@example.test/a?token=secret", 200, 8)
        logger.record(2, "GET", "https://example.test/b?key=private", 500, 9)
        logger.record(3, "POST", "https://example.test/c", 204, 10)

        val events = logger.recentEvents()
        assertEquals(2, events.size)
        assertEquals(2L, events.first().timestampMillis)
        assertTrue(events.joinToString { it.url }.contains("[REDACTED]"))
        assertTrue(events.all { !it.url.contains("private") && !it.url.contains("secret") })
    }

    @Test
    fun redactedDiagnosticsLogIncludesFlavorPageSizeCatalogVersionAndStripsTokens() {
        val logger = DiagnosticsLogger()
        logger.record(100L, "GET", "https://ogc.example.org/collections?api_key=mySecretKey", 401, 25)
        val state = DiagnosticsUiState(
            catalogStatus = com.geoauto.app.ui.diagnostics.DiagnosticsCatalogStatus.Bundled(
                version = "2026.12.13-v2",
            ),
            lastFailure = "HTTP 401 Authorization: Bearer super-secret-jwt-token X-API-Key: topsecret99"
        )
        val exported = formatRedactedDiagnosticsLog(logger, state)
        assertTrue(exported.contains("Flavor:"))
        assertTrue(exported.contains("Kernel Page Size:"))
        assertTrue(exported.contains("version=2026.12.13-v2"))
        assertFalse(exported.contains("super-secret-jwt-token"))
        assertFalse(exported.contains("topsecret99"))
        assertFalse(exported.contains("mySecretKey"))
        assertTrue(exported.contains("Bearer [REDACTED]"))
    }

    @Test
    fun formatLayerDisplayNameMapsKnownIdsAndHumanizesTemporalFallback() {
        assertEquals(
            "NEXRAD Base Reflectivity",
            formatLayerDisplayName("temporal-iem-nexrad-n0q")
        )
        assertEquals(
            "GOES-East IR Satellite",
            formatLayerDisplayName("temporal-iem-goes-east-ir")
        )
        assertEquals(
            "Surface Weather Identify",
            formatLayerDisplayName("edr-identify")
        )
        assertEquals(
            "Radar Timeline Metadata",
            formatLayerDisplayName("temporal-metadata")
        )
        assertEquals(
            "Active Map Imagery",
            formatLayerDisplayName("active-imagery-tiles")
        )
        assertEquals(
            "Widget Basemap",
            formatLayerDisplayName("widget-basemap")
        )
        assertEquals(
            "Widget OGC Overlay",
            formatLayerDisplayName("widget-ogc-overlay")
        )
        assertEquals(
            "Custom Radar Layer",
            formatLayerDisplayName("temporal-custom-radar_layer")
        )
    }

    @Test
    fun formatPerfSectionDisplayNameMapsKnownSectionsAndKeepsUnknownFallback() {
        assertEquals("Apply OGC Layers", formatPerfSectionDisplayName("geosweep.ogcLayers.apply"))
        assertEquals("Add OGC Layer", formatPerfSectionDisplayName("geosweep.ogcLayers.add"))
        assertEquals("Update Layer Opacity", formatPerfSectionDisplayName("geosweep.ogcLayers.opacity"))
        assertEquals("Mount Radar Frame", formatPerfSectionDisplayName("geosweep.framePool.mount"))
        assertEquals("Sync Radar Frame Window", formatPerfSectionDisplayName("geosweep.framePool.syncWindow"))
        assertEquals("Evict Radar Frame", formatPerfSectionDisplayName("geosweep.framePool.evict"))
        assertEquals("Activate Playback Frame", formatPerfSectionDisplayName("geosweep.playback.activateFrame"))
        assertEquals("other.metric", formatPerfSectionDisplayName("geosweep.other.metric"))
    }

    @Test
    fun diagnosticsExportIncludesBackoffHostClockOffsetCachesPerfAndEventSummary() {
        val logger = DiagnosticsLogger()
        logger.record(10L, "GET", "https://tiles.example.org/1/2/3?token=abc", 200, 12, fromCache = true)
        logger.record(20L, "GET", "https://api.example.org/edr/position", 429, 1, isLocalCooldown = true)
        logger.record(30L, "GET", "https://radar.example.org/tile", null, 5000, errorClass = "SocketTimeoutException")

        val state = buildDiagnosticsUiState(
            networkStats = NetworkStats(
                transport = NetworkTransport.WIFI,
                isMetered = false,
                downstreamKbps = 12_000,
                upstreamKbps = 3_000,
                lastLatencyMs = 85L,
                sessionBytesDownloaded = 2L * 1024L * 1024L,
                sessionBytesUploaded = 128L * 1024L,
                sessionRequests = 14,
                recentFailureCount = 3,
                lastFailure = "SocketTimeoutException",
                recentFailures = listOf("UnknownHostException", "SocketTimeoutException")
            ),
            catalogSource = CatalogSource.BUNDLED_ASSET_FALLBACK,
            catalogVersion = "2026.12.13-v2",
            activeBasemapLabel = "OpenFreeMap Dark",
            backoffCooldownSeconds = 56L,
            backoffHost = "radar.example.org",
            activeBackoffHosts = listOf("radar.example.org (56s)", "api.example.org (12s)"),
            serverClockOffsetMs = -420L,
            layerCacheStats = mapOf(
                "temporal-iem-nexrad-n0q" to LayerCacheStats(
                    layerId = "temporal-iem-nexrad-n0q",
                    layerName = "NEXRAD Base Reflectivity",
                    cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
                    diskSizeMb = 13.5,
                    cachedTileCount = 42,
                    sessionHits = 9,
                    sessionNetworkFetches = 3
                )
            )
        ).copy(
            renderPerfStats = listOf(
                PerfSectionStats(
                    name = "geosweep.framePool.mount",
                    count = 5,
                    lastMs = 11.2,
                    avgMs = 12.4,
                    maxMs = 20.1
                )
            )
        )

        val exported = formatRedactedDiagnosticsLog(logger, state)
        assertTrue(exported.contains("Android:"))
        assertTrue(exported.contains("Server Clock Offset: -420 ms"))
        assertTrue(exported.contains("Session Requests: 14 (3 failed)"))
        assertTrue(exported.contains("Fair-Use Backoff: Cooldown 56s (radar.example.org)"))
        assertTrue(exported.contains("Active Backoff Hosts (2): radar.example.org (56s), api.example.org (12s)"))
        assertTrue(exported.contains("Last Failure: SocketTimeoutException [hint=timeout]"))
        assertTrue(exported.contains("Recent Failures (2): UnknownHostException | SocketTimeoutException"))
        assertTrue(exported.contains("Layer Cache (1):"))
        assertTrue(exported.contains("temporal-iem-nexrad-n0q"))
        assertTrue(exported.contains("hitRate=75%"))
        assertTrue(exported.contains("Render Perf (1):"))
        assertTrue(exported.contains("geosweep.framePool.mount count=5"))
        assertTrue(exported.contains("HTTP Event Summary: total=3 errors=2 timeouts=1 cooldowns=1 cacheHits=1"))
        assertTrue(exported.contains("1970-01-01T00:00:00.030Z GET"))
        assertTrue(exported.contains("error=SocketTimeoutException [hint=timeout]"))
        assertTrue(exported.contains("[local-cooldown]"))
        assertTrue(exported.contains("[cache]"))
        assertFalse(exported.contains("token=abc"))
    }

    @Test
    fun diagnosticsHttpInterceptorCapturesTimeoutAndLocalCooldownEvents() {
        val logger = DiagnosticsLogger()
        val client = OkHttpClient.Builder()
            .addInterceptor(SharedOkHttpFactory.DiagnosticsHttpInterceptor(logger))
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.url.host == "timeout.example.org") {
                    throw SocketTimeoutException("read timed out")
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(429)
                    .message("cooldown")
                    .header(FairUseBackoffInterceptor.HEADER_LOCAL_COOLDOWN, "local")
                    .body("rate limited".toResponseBody("text/plain".toMediaType()))
                    .build()
            }
            .build()

        runCatching {
            client.newCall(Request.Builder().url("https://timeout.example.org/secret/path?api_key=xyz").build()).execute().close()
        }
        client.newCall(Request.Builder().url("https://cooldown.example.org/tiles").build()).execute().close()

        val events = logger.recentEvents()
        assertEquals(2, events.size)
        assertEquals("https://timeout.example.org?[REDACTED]", events[0].url)
        assertEquals(null, events[0].statusCode)
        assertEquals("SocketTimeoutException", events[0].errorClass)
        assertEquals(429, events[1].statusCode)
        assertTrue(events[1].isLocalCooldown)
    }

    @Test
    fun sanitizeSensitiveTextRedactsExtendedQuerySecretParameters() {
        val raw = "https://api.example.test/oauth?client_secret=mysecret&x-api-key=key123&x_api_key=key456" +
            "&auth_token=tok1&auth-token=tok2&bearer=tok3&jwt=tok4&session_id=sid1&ocp-apim-subscription-key=sub1 " +
            "encoded%3Fclient_secret%3Dencsecret%26x-api-key%3Denckey"
        val clean = DiagnosticsLogger.sanitizeSensitiveText(raw)
        listOf("mysecret", "key123", "key456", "tok1", "tok2", "tok3", "tok4", "sid1", "sub1", "encsecret", "enckey")
            .forEach { secret ->
                assertFalse("Expected secret '$secret' to be redacted in: $clean", clean.contains(secret))
            }
    }
}
