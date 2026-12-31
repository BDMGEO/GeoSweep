package com.geoauto.app.networking

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkInfo
import com.geoauto.app.data.network.NoOgcCredentialProvider
import com.geoauto.app.diagnostics.DiagnosticsLogger
import com.geoauto.app.ogc.FairUseBackoffInterceptor
import com.geoauto.app.offline.OfflineCacheManager
import com.geoauto.app.temporal.TimeSliceHealthTracker
import com.geoauto.app.temporal.TimeSliceTelemetryInterceptor
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.ConnectionPool
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.shadows.ShadowNetworkInfo
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class NetworkingAndFactoryBehaviorTest {

    private val app get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        SharedOkHttpFactory.resetForTests(app)
        app.getSharedPreferences("network_cache_policy", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @After
    fun tearDown() {
        SharedOkHttpFactory.resetForTests(app)
    }

    @Test
    fun sharedOkHttpFactory_createsConfiguredClientEnforcesSingleDependenciesAndRunsCachePurge() {
        val telemetry = NetworkTelemetryStore()
        val cacheTracker = CacheStatsTracker(app)
        val diagnostics = DiagnosticsLogger()
        val sliceTracker = TimeSliceHealthTracker()

        // Plant legacy temporal frame cache file to verify v1 purge removes it
        val legacyCacheFile = File(
            OfflineCacheManager.ephemeralTileCacheDir(app),
            "temporal_frame_cache_v1.json",
        )
        legacyCacheFile.parentFile?.mkdirs()
        legacyCacheFile.writeText("{}")
        assertTrue(legacyCacheFile.exists())

        val client = SharedOkHttpFactory.create(
            context = app,
            telemetry = telemetry,
            cacheTracker = cacheTracker,
            credentialProvider = NoOgcCredentialProvider,
            diagnosticsLogger = diagnostics,
            timeSliceHealthTracker = sliceTracker,
        )

        // Migration flag set and legacy temporal index purged
        val migrationPrefs = app.getSharedPreferences("network_cache_policy", Context.MODE_PRIVATE)
        assertTrue(migrationPrefs.getBoolean("private_response_purge_v1", false))
        assertFalse(legacyCacheFile.exists())

        // Client configuration & timeouts
        assertEquals(10_000, client.connectTimeoutMillis)
        assertEquals(20_000, client.readTimeoutMillis)
        assertEquals(20_000, client.writeTimeoutMillis)
        assertEquals(30_000, client.callTimeoutMillis)
        assertFalse(client.followSslRedirects)
        assertEquals(64, client.dispatcher.maxRequests)
        assertEquals(6, client.dispatcher.maxRequestsPerHost)
        assertTrue(client.dns is OriginDns)
        assertNotNull(client.cache)
        assertEquals(
            SharedOkHttpFactory.serverClockInterceptor.serverClockOffsetMs,
            SharedOkHttpFactory.serverClockOffsetMs(),
        )

        // Verify interceptor ordering
        val appInterceptors = client.interceptors
        val idxImageryReq = appInterceptors.indexOfFirst { it is SixHourImageryRequestInterceptor }
        val idxAuthBypass = appInterceptors.indexOfFirst { it is AuthenticatedRequestCacheBypassInterceptor }
        val idxLanGuard = appInterceptors.indexOfFirst { it is LocalNetworkGuard.GuardInterceptor }
        val idxDiagnostics = appInterceptors.indexOfFirst { it is SharedOkHttpFactory.DiagnosticsHttpInterceptor }
        val idxTimeSlice = appInterceptors.indexOfFirst { it is TimeSliceTelemetryInterceptor }
        val idxTileReuse = appInterceptors.indexOfFirst { it is TileReuseInterceptor }
        val idxBackoff = appInterceptors.indexOfFirst { it === SharedOkHttpFactory.fairUseBackoffInterceptor }
        val idxClock = appInterceptors.indexOfFirst { it === SharedOkHttpFactory.serverClockInterceptor }
        val idxTelemetry = appInterceptors.indexOfFirst { it is TelemetryInterceptor }
        val idxSafeRedirect = appInterceptors.indexOfFirst { it is SafeRedirectAndSizeInterceptor }
        val idxCacheTrack = appInterceptors.indexOfFirst { it is CacheTrackingInterceptor }

        assertTrue(idxImageryReq >= 0)
        assertTrue(idxAuthBypass > idxImageryReq)
        assertTrue(idxLanGuard > idxAuthBypass)
        assertTrue(idxDiagnostics > idxLanGuard)
        assertTrue(idxTimeSlice > idxDiagnostics)
        assertTrue(idxTileReuse > idxTimeSlice)
        assertTrue(idxBackoff > idxTileReuse)
        assertTrue(idxClock > idxBackoff)
        assertTrue(idxTelemetry > idxClock)
        assertTrue(idxSafeRedirect > idxTelemetry)
        assertTrue(idxCacheTrack > idxSafeRedirect)

        val netInterceptors = client.networkInterceptors
        assertTrue(netInterceptors[0] is SafeRedirectAndSizeInterceptor)
        assertTrue(netInterceptors[1] is OgcCredentialInterceptor)
        assertTrue(netInterceptors[2] is SixHourImageryResponseInterceptor)

        // Same dependencies -> returns same singleton client
        val sameClient = SharedOkHttpFactory.create(
            context = app,
            telemetry = telemetry,
            cacheTracker = cacheTracker,
            credentialProvider = NoOgcCredentialProvider,
            diagnosticsLogger = diagnostics,
            timeSliceHealthTracker = sliceTracker,
        )
        assertSame(client, sameClient)

        // Different dependencies -> throws IllegalStateException
        assertThrows(IllegalStateException::class.java) {
            SharedOkHttpFactory.create(
                context = app,
                telemetry = NetworkTelemetryStore(),
            )
        }
    }

    @Test
    fun sharedOkHttpFactory_userAgentAndDiagnosticsInterceptorRecordSuccessCacheCooldownAndErrors() {
        val telemetry = NetworkTelemetryStore()
        val diagnostics = DiagnosticsLogger()
        val client = SharedOkHttpFactory.create(
            context = app,
            telemetry = telemetry,
            diagnosticsLogger = diagnostics,
        )

        // Local loopback server verifies UserAgentInterceptor injects default UA and preserves explicit UA
        val receivedUserAgents = mutableListOf<String>()
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).apply { soTimeout = 10_000 }
        val serve = FutureTask {
            repeat(2) {
                server.accept().use { socket ->
                    socket.soTimeout = 5_000
                    val reader = socket.getInputStream().bufferedReader()
                    var ua = ""
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        if (line.startsWith("User-Agent:", ignoreCase = true)) {
                            ua = line.substringAfter(':').trim()
                        }
                    }
                    receivedUserAgents += ua
                    val out = socket.getOutputStream()
                    out.write("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok".toByteArray())
                    out.flush()
                }
            }
        }
        Thread(serve).apply { isDaemon = true; start() }
        try {
            val baseUrl = "http://127.0.0.1:${server.localPort}/ping"
            client.newCall(Request.Builder().url(baseUrl).build()).execute().use { resp ->
                assertEquals(200, resp.code)
            }
            client.newCall(Request.Builder().url(baseUrl).header("User-Agent", "CustomAgent/1.0").build())
                .execute().use { resp ->
                    assertEquals(200, resp.code)
                }
            serve.get()
        } finally {
            client.connectionPool.evictAll()
            server.close()
        }

        assertEquals(listOf(SharedOkHttpFactory.defaultUserAgent(), "CustomAgent/1.0"), receivedUserAgents)
        assertEquals(2, diagnostics.recentEvents().size)
        assertEquals(200, diagnostics.recentEvents().first().statusCode)

        // Direct DiagnosticsHttpInterceptor tests for pure cache hit, local cooldown, and IOException
        val directLogger = DiagnosticsLogger()
        val directInterceptor = SharedOkHttpFactory.DiagnosticsHttpInterceptor(directLogger)

        val cacheHitClient = OkHttpClient.Builder()
            .addInterceptor(directInterceptor)
            .addInterceptor(Interceptor { chain ->
                val rawCached = Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .build()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .cacheResponse(rawCached)
                    .body("cached".toResponseBody())
                    .build()
            })
            .build()
        cacheHitClient.newCall(Request.Builder().url("https://tiles.example.test/1/2/3.png").build())
            .execute().close()
        assertTrue(directLogger.recentEvents().last().fromCache)
        assertFalse(directLogger.recentEvents().last().isLocalCooldown)

        val cooldownClient = OkHttpClient.Builder()
            .addInterceptor(directInterceptor)
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(429)
                    .message("Cooldown")
                    .header(FairUseBackoffInterceptor.HEADER_LOCAL_COOLDOWN, "1")
                    .body("".toResponseBody())
                    .build()
            })
            .build()
        cooldownClient.newCall(Request.Builder().url("https://tiles.example.test/1/2/3.png").build())
            .execute().close()
        assertTrue(directLogger.recentEvents().last().isLocalCooldown)
        assertEquals(429, directLogger.recentEvents().last().statusCode)

        val errorClient = OkHttpClient.Builder()
            .addInterceptor(directInterceptor)
            .addInterceptor(Interceptor { throw IOException("boom") })
            .build()
        assertThrows(IOException::class.java) {
            errorClient.newCall(Request.Builder().url("https://tiles.example.test/fail").build()).execute()
        }
        val errEvent = directLogger.recentEvents().last()
        assertNull(errEvent.statusCode)
        assertEquals("IOException", errEvent.errorClass)
    }

    @Test
    fun networkMonitor_tracksWifiCellularVpnUnknownOfflineAndPoolEviction() {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = Shadows.shadowOf(cm)
        shadowCm.clearAllNetworks()

        val telemetry = NetworkTelemetryStore()
        val client = OkHttpClient()
        val monitor = NetworkMonitor(app, telemetry, client)
        monitor.registerHttpClient(client)

        val callbacksBefore = shadowCm.networkCallbacks.toSet()
        monitor.start()
        // No active network -> OFFLINE
        assertEquals(NetworkTransport.OFFLINE, monitor.state.value.transport)
        val callback = (shadowCm.networkCallbacks - callbacksBefore).single()

        // Wi-Fi unmetered
        val wifiNet = ShadowNetwork.newInstance(100)
        val wifiCaps = ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(wifiCaps).apply {
            addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            setLinkDownstreamBandwidthKbps(50_000)
            setLinkUpstreamBandwidthKbps(20_000)
        }
        shadowCm.setNetworkCapabilities(wifiNet, wifiCaps)
        callback.onAvailable(wifiNet)
        assertEquals(NetworkTransport.WIFI, monitor.state.value.transport)
        assertFalse(monitor.state.value.isMetered)
        assertEquals(50_000, monitor.state.value.downstreamKbps)
        assertEquals(20_000, monitor.state.value.upstreamKbps)

        // Cellular metered
        val cellNet = ShadowNetwork.newInstance(101)
        val cellCaps = ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(cellCaps).apply {
            addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            setLinkDownstreamBandwidthKbps(12_000)
            setLinkUpstreamBandwidthKbps(3_000)
        }
        callback.onCapabilitiesChanged(cellNet, cellCaps)
        assertEquals(NetworkTransport.CELLULAR, monitor.state.value.transport)
        assertTrue(monitor.state.value.isMetered)

        // VPN takes precedence over Wi-Fi
        val vpnNet = ShadowNetwork.newInstance(102)
        val vpnCaps = ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(vpnCaps).apply {
            addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            addTransportType(NetworkCapabilities.TRANSPORT_VPN)
            addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        }
        callback.onCapabilitiesChanged(vpnNet, vpnCaps)
        assertEquals(NetworkTransport.VPN, monitor.state.value.transport)

        // Ethernet -> UNKNOWN transport
        val ethNet = ShadowNetwork.newInstance(103)
        val ethCaps = ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(ethCaps).apply {
            addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
        callback.onCapabilitiesChanged(ethNet, ethCaps)
        assertEquals(NetworkTransport.UNKNOWN, monitor.state.value.transport)

        // Network without NET_CAPABILITY_INTERNET -> OFFLINE
        val noInternetCaps = ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(noInternetCaps).addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        callback.onCapabilitiesChanged(wifiNet, noInternetCaps)
        assertEquals(NetworkTransport.OFFLINE, monitor.state.value.transport)

        // onLost and onUnavailable -> OFFLINE
        callback.onAvailable(wifiNet)
        assertEquals(NetworkTransport.WIFI, monitor.state.value.transport)
        callback.onLost(wifiNet)
        assertEquals(NetworkTransport.OFFLINE, monitor.state.value.transport)
        callback.onUnavailable()
        assertEquals(NetworkTransport.OFFLINE, monitor.state.value.transport)

        // resetSessionStats delegates to telemetry
        telemetry.recordRequest(latencyMs = 40L, bytesDownloaded = 100L, bytesUploaded = 20L, success = true)
        assertEquals(1, monitor.state.value.sessionRequests)
        monitor.resetSessionStats()
        assertEquals(0, monitor.state.value.sessionRequests)

        // stop() unregisters callback and ignores subsequent callbacks
        monitor.stop()
        assertFalse(callback in shadowCm.networkCallbacks)
        callback.onAvailable(wifiNet)
        assertEquals(NetworkTransport.OFFLINE, monitor.state.value.transport)
    }

    @Test
    fun cacheStatsTracker_andInterceptorTrackPerLayerBytesStreamingResetClearAndErrors() {
        val cacheDir = Files.createTempDirectory("geosweep_cache_stats").toFile()
        val cache = Cache(cacheDir, 4L * 1024L * 1024L)
        var clearedCallbacks = 0
        try {
            val tracker = CacheStatsTracker(
                cacheProvider = { cache },
                publicationScope = null,
                onCacheCleared = { clearedCallbacks++ },
            )
            tracker.registerLayer("layer-a", "Layer A", CachePolicy.OFFLINE_CACHEABLE)
            tracker.registerLayer("layer-b", "Layer B", CachePolicy.REALTIME_NETWORK_ONLY)
            assertEquals(0, tracker.state.value.getValue("layer-a").hitRatePercent)

            // CacheTrackingInterceptor with known Content-Length, streaming unknown length, inferred IDs, 504 skip, cooldown skip
            val client = OkHttpClient.Builder()
                .addInterceptor(CacheTrackingInterceptor(tracker))
                .addInterceptor(Interceptor { chain ->
                    val req = chain.request()
                    when {
                        req.url.encodedPath.endsWith("/cooldown") -> Response.Builder()
                            .request(req).protocol(Protocol.HTTP_1_1).code(429).message("Cooldown")
                            .header(FairUseBackoffInterceptor.HEADER_LOCAL_COOLDOWN, "1")
                            .body("".toResponseBody()).build()
                        req.cacheControl.onlyIfCached -> Response.Builder()
                            .request(req).protocol(Protocol.HTTP_1_1).code(504).message("Unsatisfiable")
                            .body("".toResponseBody()).build()
                        req.url.encodedPath.endsWith("/stream") -> {
                            val bytes = ByteArray(2048) { 7 }
                            val streamingBody = object : ResponseBody() {
                                override fun contentType() = "image/png".toMediaType()
                                override fun contentLength() = -1L
                                override fun source(): BufferedSource = Buffer().write(bytes)
                            }
                            Response.Builder()
                                .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                                .header("Content-Type", "image/png")
                                .body(streamingBody).build()
                        }
                        req.url.encodedPath.endsWith("/cachehit") -> {
                            val rawCache = Response.Builder()
                                .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                                .header("Content-Length", "1024").build()
                            Response.Builder()
                                .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                                .cacheResponse(rawCache)
                                .body(ByteArray(1024).toResponseBody("image/png".toMediaType())).build()
                        }
                        req.url.encodedPath.endsWith("/err500") -> Response.Builder()
                            .request(req).protocol(Protocol.HTTP_1_1).code(500).message("Err")
                            .body("err".toResponseBody("text/plain".toMediaType())).build()
                        else -> Response.Builder()
                            .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                            .header("Content-Type", "image/png")
                            .body(ByteArray(512).toResponseBody("image/png".toMediaType())).build()
                    }
                })
                .build()

            // Explicit header + streaming unknown Content-Length
            client.newCall(
                Request.Builder().url("https://tiles.example.test/stream")
                    .header("X-GeoAuto-Layer-Id", "layer-a").build(),
            ).execute().use { resp ->
                assertEquals(2048, resp.body.bytes().size)
            }
            // Explicit header + pure cache hit
            client.newCall(
                Request.Builder().url("https://tiles.example.test/cachehit")
                    .header("X-GeoAuto-Layer-Id", "layer-a").build(),
            ).execute().close()
            // Explicit header + 500 error (counts network fetch, does NOT count tile/bytes)
            client.newCall(
                Request.Builder().url("https://tiles.example.test/err500")
                    .header("X-GeoAuto-Layer-Id", "layer-b").build(),
            ).execute().close()

            // Skipped: 504 only-if-cached and local cooldown
            client.newCall(
                Request.Builder().url("https://tiles.example.test/miss")
                    .cacheControl(CacheControl.FORCE_CACHE)
                    .header("X-GeoAuto-Layer-Id", "layer-b").build(),
            ).execute().close()
            client.newCall(
                Request.Builder().url("https://tiles.example.test/cooldown")
                    .header("X-GeoAuto-Layer-Id", "layer-b").build(),
            ).execute().close()

            // Inferred NEXRAD and active imagery tile layer IDs
            client.newCall(
                Request.Builder().url("https://mesonet.agron.iastate.edu/cgi-bin/wms/nexrad/n0q-t.cgi?TIME=2026-12-07T00:00Z").build(),
            ).execute().close()
            client.newCall(
                Request.Builder().url("https://cdn.example.test/tiles/5/10/12.png").build(),
            ).execute().close()

            val layerA = tracker.state.value.getValue("layer-a")
            assertEquals(1, layerA.sessionHits)
            assertEquals(1, layerA.sessionNetworkFetches)
            assertEquals(50, layerA.hitRatePercent)
            assertEquals(2L, layerA.cachedTileCount)
            assertEquals((2048L + 1024L) / (1024.0 * 1024.0), layerA.diskSizeMb, 1e-9)

            val layerB = tracker.state.value.getValue("layer-b")
            assertEquals(0, layerB.sessionHits)
            assertEquals(1, layerB.sessionNetworkFetches)
            assertEquals(0L, layerB.cachedTileCount)

            assertEquals("NEXRAD Base Reflectivity", tracker.state.value.getValue("temporal-iem-nexrad-n0q").layerName)
            assertEquals("Active Map Imagery", tracker.state.value.getValue("active-imagery-tiles").layerName)

            // Reset single layer session counters vs all
            tracker.resetSessionCounters("layer-a")
            assertEquals(0, tracker.state.value.getValue("layer-a").sessionHits)
            assertEquals(1, tracker.state.value.getValue("layer-b").sessionNetworkFetches)
            tracker.resetSessionCounters()
            assertEquals(0, tracker.state.value.getValue("layer-b").sessionNetworkFetches)

            // clearLayerCache resets target session counters and all disk counters; increments generation
            val genBefore = tracker.currentClearGeneration()
            val singleClear = tracker.clearLayerCache("layer-a")
            assertTrue(singleClear.success)
            assertEquals(1, clearedCallbacks)
            assertEquals(genBefore + 1, tracker.currentClearGeneration())
            assertEquals(0L, tracker.state.value.getValue("layer-a").cachedTileCount)
            // Stale generation writes are ignored
            tracker.addLayerBytes("layer-a", 4096L, expectedGeneration = genBefore)
            assertEquals(0.0, tracker.state.value.getValue("layer-a").diskSizeMb, 0.0)

            val allClear = tracker.clearAllLayerCaches()
            assertTrue(allClear.success)
            assertEquals(2, clearedCallbacks)
            assertTrue(tracker.actualCacheSizeMb(cache) >= 0.0)

            // Failing cache provider reports failure cleanly
            val failingTracker = CacheStatsTracker(cacheProvider = { throw IOException("disk full") })
            assertFalse(failingTracker.clearLayerCache("x").success)
            assertFalse(failingTracker.clearAllLayerCaches().success)

            // Display name formatting
            assertEquals("GOES-East IR Satellite", formatLayerDisplayName("temporal-iem-goes-east-ir"))
            assertEquals("Surface Weather Identify", formatLayerDisplayName("edr-identify"))
            assertEquals("Radar Timeline Metadata", formatLayerDisplayName("temporal-metadata"))
            assertEquals("Widget Basemap", formatLayerDisplayName("widget-basemap"))
            assertEquals("Widget OGC Overlay", formatLayerDisplayName("widget-ogc-overlay"))
            assertEquals("Custom Radar Feed", formatLayerDisplayName("temporal-custom_radar-feed"))
            assertEquals("plain-id", formatLayerDisplayName("plain-id"))
        } finally {
            cache.close()
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun localNetworkGuard_edgeCasesAndGuardInterceptorWrapping() {
        assertFalse(LocalNetworkGuard.isLiteralLocalOrLanHost(""))
        assertFalse(LocalNetworkGuard.isLiteralLocalOrLanHost("   "))
        assertTrue(LocalNetworkGuard.isLiteralLocalOrLanHost("localhost"))
        assertTrue(LocalNetworkGuard.isLiteralLocalOrLanHost("::1"))
        assertTrue(LocalNetworkGuard.isLiteralLocalOrLanHost("0:0:0:0:0:0:0:1"))
        assertTrue(LocalNetworkGuard.isLiteralLocalOrLanHost("::"))
        assertTrue(LocalNetworkGuard.isLiteralLocalOrLanHost("0:0:0:0:0:0:0:0"))
        assertTrue(LocalNetworkGuard.isLiteralLocalOrLanHost("febf::1"))
        assertFalse(LocalNetworkGuard.isLiteralLocalOrLanHost("fec0::1"))
        assertFalse(LocalNetworkGuard.isLiteralLocalOrLanHost("1:0:0:0:0:ffff:10.0.0.1"))
        assertFalse(LocalNetworkGuard.isLiteralLocalOrLanHost("::ffff:999.0.0.1"))
        assertTrue(LocalNetworkGuard.isLoopbackHost("127.0.0.1"))
        assertTrue(LocalNetworkGuard.isLoopbackHost("::1"))

        // Loopback never produces LAN guidance even on SecurityException
        assertNull(LocalNetworkGuard.mapErrorIfLanBlocked("127.0.0.1", SecurityException("denied"), sdkInt = 36))
        assertNull(LocalNetworkGuard.mapErrorIfLanBlocked("localhost", IOException("EPERM"), sdkInt = 36))
        // Non-policy error on LAN returns null
        assertNull(LocalNetworkGuard.mapErrorIfLanBlocked("192.168.1.10", IOException("read timed out"), sdkInt = 36))
        // API 36 "network blocked" matches only on SDK >= 36
        assertNull(LocalNetworkGuard.mapErrorIfLanBlocked("192.168.1.10", IOException("network blocked"), sdkInt = 35))
        assertNotNull(LocalNetworkGuard.mapErrorIfLanBlocked("192.168.1.10", IOException("network blocked"), sdkInt = 36))
        // EACCES / permission denied
        assertNotNull(LocalNetworkGuard.mapErrorIfLanBlocked("10.0.0.5", IOException("EACCES"), sdkInt = 36))

        // GuardInterceptor: wraps LAN IOException, passes through non-LAN IOException, wraps SecurityException
        val lanIoClient = OkHttpClient.Builder()
            .addInterceptor(LocalNetworkGuard.GuardInterceptor(sdkIntProvider = { 36 }))
            .addInterceptor(Interceptor { throw IOException("Operation not permitted (EPERM)") })
            .build()
        val lanIoEx = assertThrows(IOException::class.java) {
            lanIoClient.newCall(Request.Builder().url("https://192.168.1.25/tiles").build()).execute()
        }
        assertTrue(lanIoEx.message.orEmpty().contains("Local Network Protection"))
        assertTrue(lanIoEx.cause is IOException)

        val publicIoEx = assertThrows(IOException::class.java) {
            lanIoClient.newCall(Request.Builder().url("https://example.org/tiles").build()).execute()
        }
        assertEquals("Operation not permitted (EPERM)", publicIoEx.message)

        val secClient = OkHttpClient.Builder()
            .addInterceptor(LocalNetworkGuard.GuardInterceptor(sdkIntProvider = { 36 }))
            .addInterceptor(Interceptor { throw SecurityException("blocked") })
            .build()
        val lanSecEx = assertThrows(IOException::class.java) {
            secClient.newCall(Request.Builder().url("https://10.0.0.2/tiles").build()).execute()
        }
        assertTrue(lanSecEx.message.orEmpty().contains("Local Network Protection"))

        val publicSecEx = assertThrows(IOException::class.java) {
            secClient.newCall(Request.Builder().url("https://example.org/tiles").build()).execute()
        }
        assertTrue(publicSecEx.message.orEmpty().contains("was denied"))
    }

    @Test
    fun sharedOkHttpFactory_skipsPurgeAfterMigrationAndOmitsOptionalInterceptors() {
        val telemetry = NetworkTelemetryStore()
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).apply { soTimeout = 10_000 }
        val serve = FutureTask {
            server.accept().use { socket ->
                socket.soTimeout = 5_000
                val reader = socket.getInputStream().bufferedReader()
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                }
                val out = socket.getOutputStream()
                out.write(
                    "HTTP/1.1 200 OK\r\nCache-Control: public, max-age=3600\r\nContent-Type: text/plain\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok"
                        .toByteArray(),
                )
                out.flush()
            }
        }
        Thread(serve).apply { isDaemon = true; start() }

        val sentinelFile = File(
            OfflineCacheManager.ephemeralTileCacheDir(app),
            "temporal_frame_cache_v1.json",
        )
        var initialClient: OkHttpClient? = null
        var initialCacheClosed = false
        var migratedClient: OkHttpClient? = null
        try {
            initialClient = SharedOkHttpFactory.create(context = app, telemetry = telemetry)
            initialClient.newCall(
                Request.Builder().url("http://127.0.0.1:${server.localPort}/cacheable").build(),
            ).execute().use { resp ->
                assertEquals(200, resp.code)
                assertEquals("ok", resp.body.string())
            }
            serve.get()
            assertTrue(initialClient.cache!!.urls().hasNext())
            initialClient.connectionPool.evictAll()
            initialClient.cache?.close()
            initialCacheClosed = true
            SharedOkHttpFactory.resetForTests(app)

            // Migration flag is already true: recreated cache must NOT evict existing entries or delete file
            sentinelFile.parentFile?.mkdirs()
            sentinelFile.writeText("{\"keep\":true}")

            migratedClient = SharedOkHttpFactory.create(
                context = app,
                telemetry = telemetry,
            )
            assertSame(migratedClient.cache, SharedOkHttpFactory.sharedCache(app))
            assertTrue(sentinelFile.exists())
            assertTrue(migratedClient.cache!!.urls().hasNext())

            val interceptors = migratedClient.interceptors
            assertFalse(interceptors.any { it is SharedOkHttpFactory.DiagnosticsHttpInterceptor })
            assertFalse(interceptors.any { it is TimeSliceTelemetryInterceptor })
            assertFalse(interceptors.any { it is CacheTrackingInterceptor })
        } finally {
            sentinelFile.delete()
            if (!initialCacheClosed) {
                initialClient?.connectionPool?.evictAll()
                initialClient?.cache?.evictAll()
                initialClient?.cache?.close()
            }
            migratedClient?.connectionPool?.evictAll()
            migratedClient?.cache?.evictAll()
            migratedClient?.cache?.close()
            server.close()
        }
    }

    @Suppress("DEPRECATION")
    @Test
    fun networkMonitor_startPublishesActiveNetworkIdempotentStartStopAndOnLostFallbackEvictsPool() {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = Shadows.shadowOf(cm)
        shadowCm.clearAllNetworks()
        shadowCm.setDefaultNetworkActive(true)

        val wifiInfo = ShadowNetworkInfo.newInstance(
            NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_WIFI,
            0,
            true,
            NetworkInfo.State.CONNECTED,
        )
        shadowCm.setActiveNetworkInfo(wifiInfo)
        val activeWifiNet = cm.activeNetwork!!
        val wifiCaps = ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(wifiCaps).apply {
            addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            setLinkDownstreamBandwidthKbps(40_000)
            setLinkUpstreamBandwidthKbps(10_000)
        }
        shadowCm.setNetworkCapabilities(activeWifiNet, wifiCaps)

        val telemetry = NetworkTelemetryStore()
        val pooledClient = OkHttpClient.Builder()
            .connectionPool(ConnectionPool(4, 5, TimeUnit.MINUTES))
            .build()
        val monitor = NetworkMonitor(app, telemetry, pooledClient)

        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).apply { soTimeout = 10_000 }
        val serveKeepAlive = FutureTask {
            repeat(2) {
                server.accept().use { socket ->
                    socket.soTimeout = 10_000
                    val reader = socket.getInputStream().bufferedReader()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    val out = socket.getOutputStream()
                    out.write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok".toByteArray())
                    out.flush()
                    // Keep socket open until client evicts the connection pool
                    reader.readLine()
                }
            }
        }
        Thread(serveKeepAlive).apply { isDaemon = true; start() }

        try {
            val callbacksBefore = shadowCm.networkCallbacks.toSet()
            monitor.start()
            // start() immediately publishes current activeNetwork (Wi-Fi)
            assertEquals(NetworkTransport.WIFI, monitor.state.value.transport)
            val addedCallbacks = shadowCm.networkCallbacks - callbacksBefore
            assertEquals(1, addedCallbacks.size)
            val callback = addedCallbacks.single()

            // Idempotent start() does not register a second callback
            monitor.start()
            assertEquals(callbacksBefore.size + 1, shadowCm.networkCallbacks.size)

            // Establish an idle keep-alive connection in the pool
            val url = "http://127.0.0.1:${server.localPort}/keepalive"
            pooledClient.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                assertEquals("ok", resp.body.string())
            }
            assertEquals(1, pooledClient.connectionPool.connectionCount())
            assertEquals(1, pooledClient.connectionPool.idleConnectionCount())

            // Transition to cellular network evicts idle connection pool
            val cellNet = ShadowNetwork.newInstance(ConnectivityManager.TYPE_MOBILE)
            val cellCaps = ShadowNetworkCapabilities.newInstance()
            Shadows.shadowOf(cellCaps).apply {
                addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
            shadowCm.setNetworkCapabilities(cellNet, cellCaps)
            callback.onAvailable(cellNet)
            assertEquals(NetworkTransport.CELLULAR, monitor.state.value.transport)
            assertEquals(0, pooledClient.connectionPool.connectionCount())

            // Re-establish keep-alive connection, then lose cellNet while activeWifiNet is active
            pooledClient.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                assertEquals("ok", resp.body.string())
            }
            assertEquals(1, pooledClient.connectionPool.connectionCount())

            // activeNetwork is still activeWifiNet (!= cellNet) -> onLost falls back to activeNetwork & evicts pool
            callback.onLost(cellNet)
            assertEquals(NetworkTransport.WIFI, monitor.state.value.transport)
            assertEquals(0, pooledClient.connectionPool.connectionCount())
            serveKeepAlive.get()

            // Losing the active network itself publishes OFFLINE
            callback.onLost(activeWifiNet)
            assertEquals(NetworkTransport.OFFLINE, monitor.state.value.transport)

            // Network with null capabilities publishes OFFLINE
            val unknownCapsNet = ShadowNetwork.newInstance(999)
            callback.onAvailable(unknownCapsNet)
            assertEquals(NetworkTransport.OFFLINE, monitor.state.value.transport)

            // registerHttpClient(null) handles transitions safely without throwing
            monitor.registerHttpClient(null)
            callback.onAvailable(activeWifiNet)
            assertEquals(NetworkTransport.WIFI, monitor.state.value.transport)

            // Idempotent stop()
            monitor.stop()
            monitor.stop()
            assertFalse(callback in shadowCm.networkCallbacks)
            callback.onLost(activeWifiNet)
            assertEquals(NetworkTransport.WIFI, monitor.state.value.transport)
        } finally {
            pooledClient.connectionPool.evictAll()
            server.close()
        }
    }

    @Test
    fun cacheStatsTracker_handlesEdgeInputsPartialStreamCloseReregisterAndFailureThrows() {
        val cacheDir = Files.createTempDirectory("geosweep_cache_edge").toFile()
        val cache = Cache(cacheDir, 1024L * 1024L)
        try {
            val tracker = CacheStatsTracker(cacheProvider = { cache })

            // Blank layer IDs, non-positive bytes, and missing layers are safely ignored
            val dummyReq = Request.Builder().url("https://tiles.example.test/x").build()
            val dummyResp = Response.Builder()
                .request(dummyReq).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("".toResponseBody()).build()
            tracker.recordResponse("", dummyResp, success = true, bytesOverride = 100L)
            tracker.recordResponse("   ", dummyResp, success = true, bytesOverride = 100L)
            tracker.addLayerBytes("", 100L)
            tracker.addLayerBytes("unknown-layer", 100L)
            tracker.addLayerBytes("layer-x", 0L)
            tracker.addLayerBytes("layer-x", -50L)
            tracker.resetSessionCounters("missing-layer")
            assertTrue(tracker.state.value.isEmpty())

            // Re-registering an existing layer preserves accumulated stats while updating metadata
            tracker.registerLayer("layer-x", "Initial Name", CachePolicy.OFFLINE_CACHEABLE)
            tracker.recordResponse("layer-x", dummyResp, success = true, bytesOverride = 1024L)
            tracker.registerLayer("layer-x", "Updated Name", CachePolicy.REALTIME_NETWORK_ONLY)
            val reregistered = tracker.state.value.getValue("layer-x")
            assertEquals("Updated Name", reregistered.layerName)
            assertEquals(CachePolicy.REALTIME_NETWORK_ONLY, reregistered.cachePolicy)
            assertEquals(1L, reregistered.cachedTileCount)
            assertEquals(1, reregistered.sessionNetworkFetches)

            val client = OkHttpClient.Builder()
                .addInterceptor(CacheTrackingInterceptor(tracker))
                .addInterceptor(Interceptor { chain ->
                    val req = chain.request()
                    when {
                        req.url.encodedPath.endsWith("/boom") -> throw IOException("upstream reset")
                        req.url.encodedPath.endsWith("/err502-stream") -> {
                            val body = object : ResponseBody() {
                                override fun contentType() = "text/plain".toMediaType()
                                override fun contentLength() = -1L
                                override fun source(): BufferedSource = Buffer().writeUtf8("bad gateway")
                            }
                            Response.Builder()
                                .request(req).protocol(Protocol.HTTP_1_1).code(502).message("Bad Gateway")
                                .body(body).build()
                        }
                        req.url.encodedPath.endsWith("/network-header-len") -> {
                            val rawNet = Response.Builder()
                                .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                                .header("Content-Length", "768").build()
                            val body = object : ResponseBody() {
                                override fun contentType() = "image/png".toMediaType()
                                override fun contentLength() = -1L
                                override fun source(): BufferedSource = Buffer().write(ByteArray(768))
                            }
                            Response.Builder()
                                .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                                .networkResponse(rawNet)
                                .body(body).build()
                        }
                        req.url.encodedPath.endsWith("/partial-stream") -> {
                            val body = object : ResponseBody() {
                                override fun contentType() = "image/png".toMediaType()
                                override fun contentLength() = -1L
                                override fun source(): BufferedSource = Buffer().write(ByteArray(16_384))
                            }
                            Response.Builder()
                                .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                                .header("Content-Type", "image/png")
                                .body(body).build()
                        }
                        req.url.encodedPath.endsWith("/zero-read-stream") -> {
                            val body = object : ResponseBody() {
                                override fun contentType() = "image/png".toMediaType()
                                override fun contentLength() = -1L
                                override fun source(): BufferedSource = Buffer().write(ByteArray(512))
                            }
                            Response.Builder()
                                .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                                .header("Content-Type", "image/png")
                                .body(body).build()
                        }
                        else -> Response.Builder()
                            .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                            .header("Content-Type", "image/png")
                            .body(ByteArray(256).toResponseBody("image/png".toMediaType())).build()
                    }
                })
                .build()

            // Partial stream read + close() before EOF reports read bytes and does not double-count on second close()
            client.newCall(
                Request.Builder().url("https://tiles.example.test/partial-stream")
                    .header("X-GeoAuto-Layer-Id", "stream-partial").build(),
            ).execute().use { resp ->
                assertEquals(-1L, resp.body.contentLength())
                assertEquals("image/png".toMediaType(), resp.body.contentType())
                resp.body.source().readByteString(256)
                resp.body.close()
                resp.body.close()
            }
            val partialMb = tracker.state.value.getValue("stream-partial").diskSizeMb
            assertTrue(partialMb > 0.0)
            assertTrue(partialMb < 16_384.0 / (1024.0 * 1024.0))

            // Closing stream without reading any bytes records 0 bytes (but still counts tile/fetch)
            client.newCall(
                Request.Builder().url("https://tiles.example.test/zero-read-stream")
                    .header("X-GeoAuto-Layer-Id", "stream-zero").build(),
            ).execute().close()
            assertEquals(1L, tracker.state.value.getValue("stream-zero").cachedTileCount)
            assertEquals(0.0, tracker.state.value.getValue("stream-zero").diskSizeMb, 0.0)

            // Non-successful streaming response (!shouldCountBytes) skips byte counting
            client.newCall(
                Request.Builder().url("https://tiles.example.test/err502-stream")
                    .header("X-GeoAuto-Layer-Id", "err502-layer").build(),
            ).execute().use { resp ->
                assertEquals("bad gateway", resp.body.string())
            }
            assertEquals(0L, tracker.state.value.getValue("err502-layer").cachedTileCount)
            assertEquals(1, tracker.state.value.getValue("err502-layer").sessionNetworkFetches)

            // networkResponse Content-Length header fallback
            client.newCall(
                Request.Builder().url("https://tiles.example.test/network-header-len")
                    .header("X-GeoAuto-Layer-Id", "net-header").build(),
            ).execute().close()
            assertEquals(768.0 / (1024.0 * 1024.0), tracker.state.value.getValue("net-header").diskSizeMb, 1e-9)

            // Inferred nexrad-n0q URL without n0q-t.cgi, and non-tile image URL ignored
            client.newCall(
                Request.Builder().url("https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913/5/10/12.png").build(),
            ).execute().close()
            assertEquals(1L, tracker.state.value.getValue("temporal-iem-nexrad-n0q").cachedTileCount)

            val keysBeforeNonTile = tracker.state.value.keys.toSet()
            client.newCall(
                Request.Builder().url("https://example.test/logo.png").build(),
            ).execute().close()
            assertEquals(keysBeforeNonTile, tracker.state.value.keys.toSet())

            // Interceptor rethrows IOException without recording stats
            assertThrows(IOException::class.java) {
                client.newCall(
                    Request.Builder().url("https://tiles.example.test/boom")
                        .header("X-GeoAuto-Layer-Id", "boom-layer").build(),
                ).execute()
            }
            assertFalse("boom-layer" in tracker.state.value)

            // Remaining formatLayerDisplayName branches
            assertEquals("NEXRAD Base Reflectivity", formatLayerDisplayName("iem-nexrad-n0q"))
            assertEquals("GOES-East IR Satellite", formatLayerDisplayName("iem-goes-east-ir"))
            assertEquals("temporal-", formatLayerDisplayName("temporal-"))
            assertEquals("GFS 2026", formatLayerDisplayName("temporal-GFS--2026"))
        } finally {
            cache.close()
            cacheDir.deleteRecursively()
        }
    }
}
