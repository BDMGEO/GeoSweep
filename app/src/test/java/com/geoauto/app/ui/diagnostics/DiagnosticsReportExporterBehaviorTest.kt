package com.geoauto.app.ui.diagnostics

import android.content.ActivityNotFoundException
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.activity.ComponentActivity
import com.geoauto.app.catalog.CatalogSource
import com.geoauto.app.diagnostics.DiagnosticsLogger
import com.geoauto.app.diagnostics.HttpDiagnosticEvent
import com.geoauto.app.map.PerfSectionStats
import com.geoauto.app.networking.CachePolicy
import com.geoauto.app.networking.CacheStatsTracker
import com.geoauto.app.networking.LayerCacheStats
import com.geoauto.app.networking.NetworkStats
import com.geoauto.app.networking.NetworkTransport
import com.geoauto.app.networking.TileTrafficSnapshot
import com.geoauto.app.offline.OfflineCacheManager
import com.geoauto.app.temporal.SliceErrorCategory
import com.geoauto.app.temporal.TimeSliceDiagnostic
import com.geoauto.app.temporal.TimeSliceHealthUiState
import com.geoauto.app.temporal.TimeSliceStatus
import okhttp3.Cache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class DiagnosticsReportExporterBehaviorTest {

    private fun sampleLoggerWithSecrets(): DiagnosticsLogger = DiagnosticsLogger().apply {
        record(
            timestampMillis = 1_766_854_000_000L,
            method = "GET",
            url = "https://user:secretpass@mesonet.agron.iastate.edu/cache/tile.py?api_key=leak123&token=tok456",
            statusCode = 200,
            durationMillis = 45L,
            fromCache = true,
        )
        record(
            timestampMillis = 1_766_854_001_000L,
            method = "GET",
            url = "https://edr.geosweep.app/collections/metar/position?coords=POINT(-105.27 40.01)",
            statusCode = 429,
            durationMillis = 12L,
            isLocalCooldown = true,
        )
        record(
            timestampMillis = 1_766_854_002_000L,
            method = "GET",
            url = "https://api.weather.gov/gridpoints",
            statusCode = null,
            durationMillis = 10_000L,
            errorClass = "SocketTimeoutException",
        )
    }

    private fun populatedDiagnosticsState(): DiagnosticsUiState = DiagnosticsUiState(
        networkStatus = DiagnosticsNetworkStatus.Connected(
            transportLabel = "5G",
            isUnmetered = false,
            latencyMs = 74,
        ),
        sessionRequests = 55,
        recentFailureCount = 2,
        sessionBytesDownloaded = 2_097_152L,
        sessionBytesUploaded = 65_536L,
        downstreamKbps = 8_400,
        upstreamKbps = 920,
        lastFailure = "SocketTimeoutException Authorization: Bearer mega_secret_token POINT(-105.2705 40.0150)",
        recentFailures = listOf(
            "UnknownHostException for https://admin:pw@private.host/secret?token=abc",
            "SocketTimeoutException read timed out",
        ),
        catalogStatus = DiagnosticsCatalogStatus.RemoteVerified(version = "2026.12.13-v2"),
        activeBasemapLabel = "OpenFreeMap Dark",
        backoffStatus = DiagnosticsBackoffStatus.Active(
            statusLabel = "Cooldown 20s (mesonet.agron.iastate.edu)",
            host = "mesonet.agron.iastate.edu",
            activeHosts = listOf("mesonet.agron.iastate.edu (20s)", "tiles.openfreemap.org (12s)"),
        ),
        serverClockOffsetMs = -180L,
        ephemeralCacheMb = 18,
        tileTraffic = TileTrafficSnapshot(requests = 30, hits = 18, downloads = 10, errors = 2),
        cacheWrites = "HTTP cache writes since launch 12 · Aborted 0",
        persistentBasemapsMb = 64,
        layerCacheStats = listOf(
            LayerCacheStats(
                layerId = "nexrad",
                layerName = "NEXRAD Base Reflectivity",
                cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
                diskSizeMb = 4.25,
                cachedTileCount = 90L,
                sessionHits = 30,
                sessionNetworkFetches = 60,
            ),
        ),
        renderPerfStats = listOf(
            PerfSectionStats("geosweep.ogcLayers.apply", 4L, 5.2, 4.8, 7.1),
        ),
        timeSliceHealth = TimeSliceHealthUiState(
            layerTitle = "NEXRAD Base Reflectivity",
            cadenceMinutes = 5,
            statusPillLabel = "LIVE",
            activeWindowSlices = listOf(
                TimeSliceDiagnostic(
                    epochMillis = 1_766_853_700_000L,
                    relativeLabel = "-5m",
                    utcWindowLabel = "19:50–19:55 UTC",
                    status = TimeSliceStatus.GAP_FAILED,
                    loadedTiles = 0,
                    totalTiles = 12,
                    failedTiles = 12,
                    errorCategory = SliceErrorCategory.RATE_LIMITED_429,
                ),
                TimeSliceDiagnostic(
                    epochMillis = 1_766_854_000_000L,
                    relativeLabel = "Now",
                    utcWindowLabel = "19:55–20:00 UTC",
                    status = TimeSliceStatus.READY,
                    loadedTiles = 12,
                    totalTiles = 12,
                    loadDurationMs = 310L,
                ),
            ),
            averageLoadSeconds = 0.31f,
        ),
    )

    // --- Formatter unit tests ---

    @Test
    fun buildDiagnosticsUiState_mapsAllTransportsCatalogBackoffAndFailures() {
        val now = 1_766_854_000_000L

        val offline = buildDiagnosticsUiState(
            networkStats = NetworkStats(transport = NetworkTransport.OFFLINE),
            catalogSource = null,
            catalogVersion = "",
            activeBasemapLabel = "   ",
            ephemeralCacheBytes = -500L,
            persistentBasemapsBytes = 10 * 1024L * 1024L,
            nowEpochMs = now,
        )
        assertTrue(offline.isOffline)
        assertEquals("Offline", offline.transportLabel)
        assertNull(offline.latencyMs)
        assertEquals("bundled", offline.catalogVersion)
        assertFalse(offline.catalogVerified)
        assertEquals("OpenFreeMap Dark", offline.activeBasemapLabel)
        assertEquals(0, offline.ephemeralCacheMb)
        assertEquals(10, offline.persistentBasemapsMb)
        assertEquals(DiagnosticsBackoffStatus.Clear, offline.backoffStatus)

        val wifi = buildDiagnosticsUiState(
            networkStats = NetworkStats(
                transport = NetworkTransport.WIFI,
                isMetered = false,
                lastLatencyMs = 33L,
                lastFailure = "HTTP 500 upstream",
                lastFailureEpochMs = 0L,
                lastFailureHost = "api.weather.gov",
                lastFailureStatusCode = 500,
            ),
            catalogSource = CatalogSource.REMOTE_VERIFIED,
            catalogVersion = "2026.12.13",
            activeBasemapLabel = "VersaTiles",
            backoffCooldownSeconds = 18L,
            backoffHost = "mesonet.agron.iastate.edu",
            layerCacheStats = mapOf(
                "z_layer" to LayerCacheStats("z_layer", "Z", CachePolicy.REALTIME_NETWORK_ONLY),
                "a_layer" to LayerCacheStats("a_layer", "A", CachePolicy.OFFLINE_CACHEABLE),
            ),
            nowEpochMs = now,
        )
        assertEquals("Wi-Fi", wifi.transportLabel)
        assertTrue(wifi.isUnmetered)
        assertEquals(33, wifi.latencyMs)
        assertTrue(wifi.catalogVerified)
        assertEquals("2026.12.13", wifi.catalogVersion)
        assertTrue(wifi.isBackoffActive)
        assertEquals("Cooldown 18s (mesonet.agron.iastate.edu)", wifi.backoffStatusLabel)
        assertEquals(1, wifi.activeCooldownAlerts.size)
        assertEquals(now, wifi.recentFailureAlert?.occurredAtEpochMs)
        assertEquals(listOf("a_layer", "z_layer"), wifi.layerCacheStats.map { it.layerId })

        // Remaining transport labels + hostless backoff + explicit cooldown alerts
        val cellular = buildDiagnosticsUiState(
            networkStats = NetworkStats(transport = NetworkTransport.CELLULAR, isMetered = true),
            catalogSource = CatalogSource.BUNDLED_ASSET_FALLBACK,
            activeBasemapLabel = "Liberty",
            backoffCooldownSeconds = 12L,
            backoffHost = null,
            nowEpochMs = now,
        )
        assertEquals("5G", cellular.transportLabel)
        assertFalse(cellular.isUnmetered)
        assertEquals("Cooldown 12s", cellular.backoffStatusLabel)

        val vpn = buildDiagnosticsUiState(
            networkStats = NetworkStats(transport = NetworkTransport.VPN),
            catalogSource = CatalogSource.LOCAL_CACHE_FALLBACK,
            activeBasemapLabel = "Dark",
            activeCooldownAlerts = listOf(RateLimitCooldownAlert("example.test", 9, now + 9_000L)),
            nowEpochMs = now,
        )
        assertEquals("VPN", vpn.transportLabel)
        assertTrue(vpn.isBackoffActive)

        val unknown = buildDiagnosticsUiState(
            networkStats = NetworkStats(transport = NetworkTransport.UNKNOWN),
            catalogSource = CatalogSource.LOCAL_CACHE_NOT_MODIFIED,
            activeBasemapLabel = "Dark",
            nowEpochMs = now,
        )
        assertEquals("Unknown", unknown.transportLabel)
    }

    @Test
    fun formattingHelpers_coverBandwidthPerfNamesErrorHintsAndHttpEventLines() {
        assertEquals("—", formatBandwidth(0, 0))
        assertEquals("↓1.5 Mbps / ↑750 kbps", formatBandwidth(1500, 750))
        assertEquals("999 kbps", formatKbps(999))
        assertEquals("1.0 Mbps", formatKbps(1000))

        assertEquals("Apply OGC Layers", formatPerfSectionDisplayName("geosweep.ogcLayers.apply"))
        assertEquals("Add OGC Layer", formatPerfSectionDisplayName("ogcLayers.add"))
        assertEquals("Update Layer Opacity", formatPerfSectionDisplayName("geosweep.ogcLayers.opacity"))
        assertEquals("Mount Radar Frame", formatPerfSectionDisplayName("framePool.mount"))
        assertEquals("Sync Radar Frame Window", formatPerfSectionDisplayName("geosweep.framePool.syncWindow"))
        assertEquals("Evict Radar Frame", formatPerfSectionDisplayName("framePool.evict"))
        assertEquals("Activate Playback Frame", formatPerfSectionDisplayName("geosweep.playback.activateFrame"))
        assertEquals("custom.section", formatPerfSectionDisplayName("geosweep.custom.section"))

        assertNull(networkErrorHint(null))
        assertNull(networkErrorHint("   "))
        assertEquals("dns-or-offline", networkErrorHint("UnknownHostException"))
        assertEquals("tls-or-clock-skew", networkErrorHint("SSLHandshakeException"))
        assertEquals("tls-or-clock-skew", networkErrorHint("CertPathValidatorException"))
        assertEquals("timeout", networkErrorHint("SocketTimeoutException"))
        assertEquals("refused-or-unreachable", networkErrorHint("ConnectException"))
        assertEquals("network-reset-or-restricted", networkErrorHint("SocketException"))
        assertNull(networkErrorHint("IllegalStateException"))

        val cacheEvent = formatHttpEventLine(
            HttpDiagnosticEvent(0L, "GET", "https://example.test", statusCode = 200, durationMillis = 15L, fromCache = true),
        )
        assertTrue(cacheEvent.contains("status=200 [cache] 15ms"))

        val errEvent = formatHttpEventLine(
            HttpDiagnosticEvent(
                0L, "GET", "https://example.test",
                statusCode = null, durationMillis = 5000L,
                errorClass = "SocketTimeoutException", isLocalCooldown = true,
            ),
        )
        assertTrue(errEvent.contains("error=SocketTimeoutException [local-cooldown,hint=timeout] 5000ms"))

        val bareEvent = formatHttpEventLine(
            HttpDiagnosticEvent(0L, "HEAD", "https://example.test", statusCode = null, durationMillis = 3L),
        )
        assertTrue(bareEvent.contains("status=- 3ms"))

        assertTrue(androidRuntimeLabel().startsWith("API "))
        assertTrue(kernelPageSizeLabel().isNotBlank())
    }

    @Test
    fun formatRedactedDiagnosticsLog_includesTimeSliceAndStatsAndStripsSecrets() {
        val log = formatRedactedDiagnosticsLog(sampleLoggerWithSecrets(), populatedDiagnosticsState())

        assertTrue(log.contains("GeoSweep Redacted Diagnostics (metadata only)"))
        assertTrue(log.contains("Signed Catalog Verified (Ed25519)"))
        assertTrue(log.contains("Active Backoff Hosts (2):"))
        assertTrue(log.contains("TimeSliceHealth:"))
        assertTrue(log.contains("activeWindowCoverage=50%"))
        assertTrue(log.contains("Last Failure:"))
        assertTrue(log.contains("[hint=timeout]"))
        assertTrue(log.contains("Recent Failures (2):"))
        assertTrue(log.contains("Layer Cache (1):"))
        assertTrue(log.contains("Render Perf (1):"))
        assertTrue(log.contains("HTTP Event Summary: total=3 errors=2 timeouts=1 cooldowns=1 cacheHits=1"))
        assertTrue(log.contains("Recent HTTP Events (3):"))

        // Sensitive tokens, credentials, paths, query secrets, and WKT coords MUST be redacted
        assertFalse(log.contains("mega_secret_token"))
        assertFalse(log.contains("secretpass"))
        assertFalse(log.contains("leak123"))
        assertFalse(log.contains("tok456"))
        assertFalse(log.contains("admin:pw"))
        assertFalse(log.contains("-105.2705"))
        assertFalse(log.contains("40.0150"))
    }

    @Test
    fun formatRedactedDiagnosticsLog_emptyState_omitsOptionalSections() {
        val log = formatRedactedDiagnosticsLog(DiagnosticsLogger(), DiagnosticsUiState())

        assertTrue(log.contains("Bundled Catalog Active"))
        assertTrue(log.contains("Recent HTTP Events (0):"))
        assertFalse(log.contains("Active Backoff Hosts"))
        assertFalse(log.contains("TimeSliceHealth:"))
        assertFalse(log.contains("Last Failure:"))
        assertFalse(log.contains("Recent Failures"))
        assertFalse(log.contains("Layer Cache"))
        assertFalse(log.contains("Render Perf"))
        assertFalse(log.contains("HTTP Event Summary:"))
    }

    // --- Exporter tests ---

    @Test
    fun exportRedactedDiagnosticsLog_setsSensitiveClipboardAndHandlesMissingService() {
        val app = RuntimeEnvironment.getApplication()
        val exported = exportRedactedDiagnosticsLog(app, sampleLoggerWithSecrets(), populatedDiagnosticsState())
        assertTrue(exported)

        val clipboard = app.getSystemService(ClipboardManager::class.java)
        val clip = clipboard?.primaryClip
        assertNotNull(clip)
        assertEquals("GeoSweep Redacted Diagnostics", clip!!.description.label.toString())
        assertTrue(clip.description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) == true)
        val text = clip.getItemAt(0).text.toString()
        assertTrue(text.contains("TimeSliceHealth:"))
        assertFalse(text.contains("mega_secret_token"))

        // Context without ClipboardManager returns false cleanly
        val noClipboardContext = object : ContextWrapper(app) {
            override fun getSystemService(name: String): Any? =
                if (name == Context.CLIPBOARD_SERVICE) null else super.getSystemService(name)
        }
        assertFalse(copySensitiveTextToClipboard(noClipboardContext, "Test", "Body"))
    }

    @Test
    fun shareRedactedDiagnosticsLog_buildsChooserIntentAndHandlesActivityVsAppContextAndFailure() {
        val app = RuntimeEnvironment.getApplication()
        val shared = shareRedactedDiagnosticsLog(app, sampleLoggerWithSecrets(), populatedDiagnosticsState())
        assertTrue(shared)

        val chooserIntent = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull(chooserIntent)
        assertEquals(Intent.ACTION_CHOOSER, chooserIntent.action)
        assertEquals("Share Redacted Diagnostics", chooserIntent.getStringExtra(Intent.EXTRA_TITLE))
        assertTrue((chooserIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)

        @Suppress("DEPRECATION")
        val targetIntent = chooserIntent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertNotNull(targetIntent)
        assertEquals(Intent.ACTION_SEND, targetIntent!!.action)
        assertEquals("text/plain", targetIntent.type)
        assertEquals("GeoSweep Redacted Diagnostics", targetIntent.getStringExtra(Intent.EXTRA_SUBJECT))
        val body = targetIntent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        assertTrue(body.contains("GeoSweep Redacted Diagnostics (metadata only)"))
        assertFalse(body.contains("mega_secret_token"))
        assertFalse(body.contains("admin:pw"))

        // Activity context does NOT add FLAG_ACTIVITY_NEW_TASK
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).create().get()
        assertTrue(shareRedactedDiagnosticsLog(activity, DiagnosticsLogger(), DiagnosticsUiState()))
        val activityChooser = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull(activityChooser)
        assertEquals(0, activityChooser.flags and Intent.FLAG_ACTIVITY_NEW_TASK)

        // Throwing startActivity returns false cleanly
        val failingContext = object : ContextWrapper(app) {
            override fun startActivity(intent: Intent?) {
                throw ActivityNotFoundException("No share target")
            }
        }
        assertFalse(shareRedactedDiagnosticsLog(failingContext, DiagnosticsLogger(), DiagnosticsUiState()))
    }

    @Test
    fun clearEphemeralCaches_deletesEphemeralDirPreservesBasemapsAndHandlesErrors() {
        val app = RuntimeEnvironment.getApplication()
        val ephemeralDir = OfflineCacheManager.ephemeralTileCacheDir(app).apply { mkdirs() }
        val ephemeralFile = File(ephemeralDir, "tile_0_0.png").apply { writeText("radar") }
        val basemapDir = OfflineCacheManager.persistentBasemapsDir(app).apply { mkdirs() }
        val basemapFile = File(basemapDir, "saved_region.mbtiles").apply { writeText("basemap") }

        val tempHttpCacheDir = Files.createTempDirectory("geosweep-http-cache-test").toFile()
        val httpCache = Cache(tempHttpCacheDir, 1024L * 1024L)
        try {
            val tracker = CacheStatsTracker(cacheProvider = { httpCache })
            val result = clearEphemeralCaches(app, tracker)
            assertEquals("Ephemeral radar cache cleared; saved offline basemaps preserved.", result)
            assertFalse(ephemeralFile.exists())
            assertTrue(basemapFile.exists())
        } finally {
            runCatching { httpCache.close() }
            tempHttpCacheDir.deleteRecursively()
            basemapFile.delete()
        }

        // Failure path when both HTTP cache clear and ephemeral dir clear fail
        val failingTracker = CacheStatsTracker(cacheProvider = { throw IllegalStateException("cache unavailable") })
        val brokenContext = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context {
                throw SecurityException("cacheDir inaccessible")
            }
        }
        assertEquals("Unable to clear ephemeral cache.", clearEphemeralCaches(brokenContext, failingTracker))
    }

    @Test
    @Config(sdk = [28])
    fun copyDiagnosticMessageToClipboard_sanitizesSecretsAndSetsPreTiramisuSensitiveFlag() {
        val app = RuntimeEnvironment.getApplication()
        val copied = copyDiagnosticMessageToClipboard(
            context = app,
            text = "Authorization: Bearer tok_999 failed for https://u:pw@host.test/secret?api_key=abc at POINT(-105.27 40.01)",
        )
        assertTrue(copied)

        val clipboard = app.getSystemService(ClipboardManager::class.java)
        val clip = clipboard?.primaryClip
        assertNotNull(clip)
        assertEquals("GeoSweep Diagnostic Message", clip!!.description.label.toString())
        assertTrue(clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE", false) == true)
        val copiedText = clip.getItemAt(0).text.toString()
        assertTrue(copiedText.contains("[REDACTED]"))
        assertFalse(copiedText.contains("tok_999"))
        assertFalse(copiedText.contains("u:pw"))
        assertFalse(copiedText.contains("abc"))
        assertFalse(copiedText.contains("-105.27"))
        assertFalse(copiedText.contains("40.01"))

        val noClipboardContext = object : ContextWrapper(app) {
            override fun getSystemService(name: String): Any? =
                if (name == Context.CLIPBOARD_SERVICE) null else super.getSystemService(name)
        }
        assertFalse(copyDiagnosticMessageToClipboard(noClipboardContext, "Plain failure"))
    }

    @Test
    fun clearEphemeralCaches_succeedsWhenOnlyTileDirOrOnlyHttpCacheClears() {
        val app = RuntimeEnvironment.getApplication()
        val ephemeralDir = OfflineCacheManager.ephemeralTileCacheDir(app).apply { mkdirs() }
        val ephemeralFile = File(ephemeralDir, "tile_partial.png").apply { writeText("radar") }
        val basemapDir = OfflineCacheManager.persistentBasemapsDir(app).apply { mkdirs() }
        val basemapFile = File(basemapDir, "saved_partial.mbtiles").apply { writeText("basemap") }

        val tempHttpCacheDir = Files.createTempDirectory("geosweep-http-partial-test").toFile()
        val httpCache = Cache(tempHttpCacheDir, 1024L * 1024L)
        try {
            // HTTP cache throws, tile dir succeeds
            val failingTracker = CacheStatsTracker(cacheProvider = { throw IllegalStateException("http cache unavailable") })
            val tileOnlyResult = clearEphemeralCaches(app, failingTracker)
            assertEquals("Ephemeral radar cache cleared; saved offline basemaps preserved.", tileOnlyResult)
            assertFalse(ephemeralFile.exists())
            assertTrue(basemapFile.exists())

            // HTTP cache succeeds, tile dir throws
            val workingTracker = CacheStatsTracker(cacheProvider = { httpCache })
            val brokenContext = object : ContextWrapper(app) {
                override fun getApplicationContext(): Context {
                    throw SecurityException("cacheDir inaccessible")
                }
            }
            val httpOnlyResult = clearEphemeralCaches(brokenContext, workingTracker)
            assertEquals("Ephemeral radar cache cleared; saved offline basemaps preserved.", httpOnlyResult)
        } finally {
            runCatching { httpCache.close() }
            tempHttpCacheDir.deleteRecursively()
            basemapFile.delete()
        }
    }

    @Test
    fun buildAndFormatDiagnostics_coversBlankFailureHostExplicitTimestampAndSingleEntries() {
        val now = 1_766_854_000_000L
        val explicitFailureEpochMs = 1_766_853_900_000L

        val blankInputsState = buildDiagnosticsUiState(
            networkStats = NetworkStats(
                transport = NetworkTransport.WIFI,
                downstreamKbps = 500,
                upstreamKbps = 0,
                lastFailure = "   ",
            ),
            catalogSource = CatalogSource.LOCAL_CACHE_FALLBACK,
            activeBasemapLabel = "OpenFreeMap Liberty",
            backoffCooldownSeconds = 15L,
            backoffHost = "   ",
            activeBackoffHosts = listOf("single.host"),
            serverClockOffsetMs = -250L,
            isCheckingEndpoints = true,
            feedbackMessage = "Checking endpoints",
            nowEpochMs = now,
        )
        assertNull(blankInputsState.recentFailureAlert)
        assertEquals("Cooldown 15s", blankInputsState.backoffStatusLabel)
        assertNull(blankInputsState.backoffHost)
        assertEquals(listOf("single.host"), blankInputsState.activeBackoffHosts)
        assertEquals(-250L, blankInputsState.serverClockOffsetMs)
        assertTrue(blankInputsState.isCheckingEndpoints)
        assertEquals("Checking endpoints", blankInputsState.feedbackMessage)

        val explicitFailureState = buildDiagnosticsUiState(
            networkStats = NetworkStats(
                transport = NetworkTransport.CELLULAR,
                lastFailure = "ConnectException upstream refused",
                lastFailureEpochMs = explicitFailureEpochMs,
            ),
            catalogSource = CatalogSource.BUNDLED_ASSET_FALLBACK,
            activeBasemapLabel = "Dark",
            nowEpochMs = now,
        )
        assertEquals(explicitFailureEpochMs, explicitFailureState.recentFailureAlert?.occurredAtEpochMs)

        assertEquals("↓500 kbps / ↑0 kbps", formatBandwidth(500, 0))
        assertEquals("↓0 kbps / ↑250 kbps", formatBandwidth(0, 250))

        val singleEntriesState = DiagnosticsUiState(
            downstreamKbps = 0,
            upstreamKbps = 250,
            lastFailure = "IllegalStateException unexpected",
            recentFailures = listOf("Single failure entry"),
            backoffStatus = DiagnosticsBackoffStatus.Active(
                statusLabel = "Cooldown 15s",
                activeHosts = listOf("single.host"),
            ),
        )
        val logger = DiagnosticsLogger().apply {
            record(
                timestampMillis = now,
                method = "GET",
                url = "https://tiles.openfreemap.org/planet",
                statusCode = 304,
                durationMillis = 19L,
            )
        }
        val log = formatRedactedDiagnosticsLog(logger, singleEntriesState)
        assertTrue(log.contains("Bandwidth (est): ↓0 kbps / ↑250 kbps"))
        assertTrue(log.contains("Last Failure: IllegalStateException unexpected"))
        assertTrue(log.contains("HTTP Event Summary: total=1 errors=0 timeouts=0 cooldowns=0 cacheHits=0"))
        assertFalse(log.contains("[hint="))
        assertFalse(log.contains("Active Backoff Hosts"))
        assertFalse(log.contains("Recent Failures"))
    }
}
