package com.geoauto.app.ui.diagnostics

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.geoauto.app.map.PerfSectionStats
import com.geoauto.app.networking.CachePolicy
import com.geoauto.app.networking.LayerCacheStats
import com.geoauto.app.networking.TileTrafficSnapshot
import com.geoauto.app.temporal.SliceErrorCategory
import com.geoauto.app.temporal.TimeSliceDiagnostic
import com.geoauto.app.temporal.TimeSliceHealthUiState
import com.geoauto.app.temporal.TimeSliceStatus
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class DiagnosticsSheetBehaviorTest {

    private val registerTestActivityRule = object : ExternalResource() {
        override fun before() {
            val app = RuntimeEnvironment.getApplication()
            val component = ComponentName(app, ComponentActivity::class.java)
            val shadowPm = Shadows.shadowOf(app.packageManager)
            shadowPm.addActivityIfNotPresent(component)
            shadowPm.addIntentFilterForActivity(
                component,
                IntentFilter(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                },
            )
        }
    }

    val composeRule = createComposeRule()

    @get:Rule
    val ruleChain: RuleChain = RuleChain.outerRule(registerTestActivityRule).around(composeRule)

    private val fixedNowMs = 1_766_854_000_000L

    private fun sampleTimeSliceHealth(): TimeSliceHealthUiState {
        val baseEpoch = 1_766_850_400_000L
        val slices = listOf(
            TimeSliceDiagnostic(
                epochMillis = baseEpoch,
                relativeLabel = "-20m",
                utcWindowLabel = "19:40–19:45 UTC",
                status = TimeSliceStatus.READY,
                loadedTiles = 12,
                totalTiles = 12,
                cachedTiles = 12,
                loadDurationMs = 240L,
            ),
            TimeSliceDiagnostic(
                epochMillis = baseEpoch + 300_000L,
                relativeLabel = "-15m",
                utcWindowLabel = "19:45–19:50 UTC",
                status = TimeSliceStatus.GAP_FAILED,
                loadedTiles = 0,
                totalTiles = 12,
                failedTiles = 12,
                loadDurationMs = 1200L,
                errorCategory = SliceErrorCategory.RATE_LIMITED_429,
            ),
            TimeSliceDiagnostic(
                epochMillis = baseEpoch + 600_000L,
                relativeLabel = "-10m",
                utcWindowLabel = "19:50–19:55 UTC",
                status = TimeSliceStatus.PARTIAL,
                loadedTiles = 6,
                totalTiles = 12,
                failedTiles = 6,
                loadDurationMs = 800L,
                errorCategory = SliceErrorCategory.TIMEOUT,
            ),
            TimeSliceDiagnostic(
                epochMillis = baseEpoch + 900_000L,
                relativeLabel = "Now",
                utcWindowLabel = "19:55–20:00 UTC",
                status = TimeSliceStatus.READY,
                loadedTiles = 12,
                totalTiles = 12,
                loadDurationMs = 310L,
            ),
        )
        return TimeSliceHealthUiState(
            layerTitle = "NEXRAD Base Reflectivity",
            cadenceMinutes = 5,
            statusPillLabel = "LIVE",
            activeWindowStartLabel = "-20m",
            activeWindowSlices = slices,
            history6hSlices = slices,
            activePlaybackEpochMillis = baseEpoch + 900_000L,
            averageLoadSeconds = 0.45f,
        )
    }

    private fun populatedState(
        serviceConfigured: Boolean = true,
        isCheckingEndpoints: Boolean = false,
        feedbackMessage: String? = "Unable to resolve host \"edr.geosweep.app\": No address associated with hostname",
    ): DiagnosticsUiState = DiagnosticsUiState(
        networkStatus = DiagnosticsNetworkStatus.Connected(
            transportLabel = "5G + VPN",
            isUnmetered = false,
            latencyMs = 88,
        ),
        sessionRequests = 128,
        recentFailureCount = 3,
        sessionBytesDownloaded = 5_242_880L,
        sessionBytesUploaded = 524_288L,
        downstreamKbps = 12_500,
        upstreamKbps = 850,
        lastFailure = "HTTP 429 rate limited",
        recentFailureAlert = RecentFailureAlert(
            message = "HTTP 429 rate limited",
            occurredAtEpochMs = fixedNowMs - 24_000L,
            host = "mesonet.agron.iastate.edu",
            httpStatusCode = 429,
        ),
        catalogStatus = DiagnosticsCatalogStatus.RemoteVerified(version = "2026.12.13-v2"),
        activeBasemapLabel = "OpenFreeMap Dark",
        backoffStatus = DiagnosticsBackoffStatus.Active(
            statusLabel = "Cooldown 24s (mesonet.agron.iastate.edu)",
            host = "mesonet.agron.iastate.edu",
            alerts = listOf(
                RateLimitCooldownAlert(
                    host = "mesonet.agron.iastate.edu",
                    remainingSeconds = 24,
                    expiresAtEpochMs = fixedNowMs + 24_000L,
                ),
            ),
        ),
        ephemeralCacheMb = 28,
        tileTraffic = TileTrafficSnapshot(
            requests = 90,
            repeatRequests = 18,
            hits = 45,
            downloads = 32,
            repeats = 4,
            revalidated = 6,
            waitedHits = 3,
            cooldownHits = 2,
            cacheOnlyMisses = 1,
            rateLimited = 2,
            blocked = 5,
            errors = 3,
            canceled = 1,
        ),
        cacheWrites = "HTTP cache writes since launch 42 · Aborted 1",
        persistentBasemapsMb = 142,
        layerCacheStats = listOf(
            LayerCacheStats(
                layerId = "nexrad",
                layerName = "NEXRAD Base Reflectivity",
                cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
                diskSizeMb = 12.34,
                cachedTileCount = 240L,
                sessionHits = 60,
                sessionNetworkFetches = 40,
            ),
            LayerCacheStats(
                layerId = "basemap_liberty",
                layerName = "basemap_liberty",
                cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
                diskSizeMb = 48.5,
                cachedTileCount = 810L,
                sessionHits = 90,
                sessionNetworkFetches = 10,
            ),
        ),
        renderPerfStats = listOf(
            PerfSectionStats("geosweep.ogcLayers.apply", 1L, 6.25, 6.25, 6.25),
            PerfSectionStats("geosweep.framePool.mount", 5L, 14.2, 11.8, 22.4),
        ),
        timeSliceHealth = sampleTimeSliceHealth(),
        isCheckingEndpoints = isCheckingEndpoints,
        serviceConfigured = serviceConfigured,
        feedbackMessage = feedbackMessage,
    )

    @Test
    fun populatedState_displaysTelemetryAndDispatchesAllActionCallbacks() {
        var dismissed = 0
        var resetNetwork = 0
        var resetCounters = 0
        var clearEphemeral = 0
        var clearAllLayers = 0
        val clearedLayerIds = mutableListOf<String>()
        var resetPerf = 0
        var shareLog = 0
        var runCheck = 0
        var retryAllGaps = 0
        val retriedSlices = mutableListOf<TimeSliceDiagnostic>()
        val copiedDetails = mutableListOf<String>()

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                DiagnosticsSheetContent(
                    state = populatedState(),
                    isDarkTheme = true,
                    clockEpochMs = fixedNowMs,
                    onClearEphemeralCache = { clearEphemeral++ },
                    onExportRedactedLog = {},
                    onShareRedactedLog = { shareLog++ },
                    onCopyFeedbackDetail = { copiedDetails.add(it) },
                    onRunEndpointCheck = { runCheck++ },
                    onDismiss = { dismissed++ },
                    onClearLayerCache = { clearedLayerIds.add(it) },
                    onClearAllLayerCaches = { clearAllLayers++ },
                    onResetNetworkStats = { resetNetwork++ },
                    onResetCacheCounters = { resetCounters++ },
                    onResetRenderPerf = { resetPerf++ },
                    onRetryTimeSlice = { retriedSlices.add(it) },
                    onRetryAllTimeSliceGaps = { retryAllGaps++ },
                )
            }
        }
        composeRule.waitForIdle()

        // Header + dismiss
        composeRule.onNodeWithText("Diagnostics").assertIsDisplayed()
        composeRule.onNodeWithText("GEOSWEEP NETWORK & OGC").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Close diagnostics").performClick()
        assertEquals(1, dismissed)

        // TimeSliceHealthCard retry all gaps + single slice retry
        composeRule.onNodeWithText("Retry Gaps (2)").performScrollTo().performClick()
        assertEquals(1, retryAllGaps)
        composeRule.onNodeWithContentDescription("Retry failed tiles for -10m").performScrollTo().performClick()
        assertEquals(1, retriedSlices.size)
        assertEquals("-10m", retriedSlices.single().relativeLabel)

        // Network & Transport card values + Reset buttons
        composeRule.onNodeWithText("5G + VPN").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Metered").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("88 ms").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("128 / 3").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("↓12.5 Mbps / ↑850 kbps").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithText("Reset Network").performScrollTo().performClick()
        assertEquals(1, resetNetwork)
        composeRule.onNodeWithText("Reset Cache Stats").performScrollTo().performClick()
        assertEquals(1, resetCounters)

        // Failure banner Retry triggers endpoint check
        composeRule.onNodeWithContentDescription("Retry failed network request").performScrollTo().performClick()
        assertEquals(1, runCheck)

        // Catalog & Backoff card
        composeRule.onNodeWithText("Signed Catalog Verified (Ed25519)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("OpenFreeMap Dark").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Rate-Limit Cooldown: 24s").performScrollTo().assertIsDisplayed()

        // Cache & Storage card: clear + expand/collapse details
        composeRule.onNodeWithText("28 / 250 MiB").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("142 MB").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText("Clear Cache")[0].performScrollTo().performClick()
        assertEquals(1, clearEphemeral)

        composeRule.onNodeWithText("Repeat requests").assertDoesNotExist()
        composeRule.onNodeWithText("Show Details").performScrollTo().performClick()
        composeRule.onNodeWithText("Hide Details").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Repeat requests").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Disk hits").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("HTTP cache writes since launch 42 · Aborted 1").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Hide Details").performScrollTo().performClick()
        composeRule.onNodeWithText("Repeat requests").assertDoesNotExist()

        // Per-Layer Tile Cache card
        composeRule.onNodeWithText("NEXRAD Base Reflectivity").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Realtime only").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Offline cacheable").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("cache_disk_nexrad", useUnmergedTree = true).assertTextContains("12.34 MB", substring = true)
        composeRule.onNodeWithTag("cache_tiles_nexrad", useUnmergedTree = true).assertTextContains("240", substring = true)
        composeRule.onNodeWithTag("cache_hit_nexrad", useUnmergedTree = true).assertTextContains("60%", substring = true)
        composeRule.onNodeWithTag("cache_clear_btn_nexrad").performScrollTo().performClick()
        assertEquals(listOf("nexrad"), clearedLayerIds)
        composeRule.onAllNodesWithText("Clear Cache")[1].performScrollTo().performClick()
        assertEquals(1, clearAllLayers)

        // Rendering Performance card
        composeRule.onNodeWithText("Apply OGC Layers").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("1 sample").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Mount Radar Frame").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("5 samples").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Max: 22.40 ms").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Reset").performScrollTo().performClick()
        assertEquals(1, resetPerf)

        // Feedback message center + copy
        composeRule.onNodeWithTag("diagnostics_message_center").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("DNS lookup failed").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Copy diagnostic message").performScrollTo().performClick()
        assertEquals(1, copiedDetails.size)
        assertTrue(copiedDetails.single().startsWith("DNS lookup failed:"))

        // Footer actions
        composeRule.onNodeWithTag("diagnostics_footer_share_btn").performScrollTo().assertIsEnabled().performClick()
        assertEquals(1, shareLog)
        composeRule.onNodeWithTag("diagnostics_footer_check_btn").performScrollTo().assertIsEnabled().performClick()
        assertEquals(2, runCheck)
    }

    @Test
    fun offlineEmptyState_hidesMeteringBadgeAndDisablesEmptyResetButtons() {
        val emptyOfflineState = DiagnosticsUiState(
            networkStatus = DiagnosticsNetworkStatus.Offline,
            catalogStatus = DiagnosticsCatalogStatus.Bundled(),
            activeBasemapLabel = "OpenFreeMap Liberty",
            backoffStatus = DiagnosticsBackoffStatus.Clear,
            layerCacheStats = emptyList(),
            renderPerfStats = emptyList(),
            timeSliceHealth = TimeSliceHealthUiState(),
            serviceConfigured = false,
            feedbackMessage = null,
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                DiagnosticsSheetContent(
                    state = emptyOfflineState,
                    isDarkTheme = false,
                    onClearEphemeralCache = {},
                    onExportRedactedLog = {},
                    onRunEndpointCheck = {},
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("No active temporal radar layer").assertIsDisplayed()
        composeRule.onNodeWithText("Offline").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Unmetered").assertDoesNotExist()
        composeRule.onNodeWithText("Metered").assertDoesNotExist()
        composeRule.onNodeWithText("0 / 0").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Bundled Catalog Active").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Clear").performScrollTo().assertIsDisplayed()

        // Empty per-layer cache and perf stats disable their reset/clear buttons
        composeRule.onNodeWithText("No cacheable tile layers registered yet.").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText("Clear Cache")[1].performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithText("No render timing samples recorded yet.").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Reset").performScrollTo().assertIsNotEnabled()

        // Unconfigured OGC service displays Set Up Service
        composeRule.onNodeWithTag("diagnostics_footer_check_btn")
            .performScrollTo()
            .assertIsEnabled()
            .assertTextContains("Set Up Service")
        composeRule.onNodeWithTag("diagnostics_message_center").assertDoesNotExist()
    }

    @Test
    fun checkingEndpointsState_disablesRunCheckAndFailureRetryButtons() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                DiagnosticsSheetContent(
                    state = populatedState(isCheckingEndpoints = true),
                    isDarkTheme = true,
                    clockEpochMs = fixedNowMs,
                    onClearEphemeralCache = {},
                    onExportRedactedLog = {},
                    onRunEndpointCheck = {},
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Retry failed network request")
            .performScrollTo()
            .assertIsNotEnabled()
        composeRule.onNodeWithTag("diagnostics_footer_check_btn")
            .performScrollTo()
            .assertIsNotEnabled()
            .assertTextContains("Checking…")
    }

    @Test
    fun alertBannerDismissAndRestoreFlow_togglesCooldownSummaryAndFailureBanner() {
        var dismissState by mutableStateOf(DiagnosticsAlertDismissState())
        val state = populatedState()

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                DiagnosticsSheetContent(
                    state = state,
                    isDarkTheme = true,
                    clockEpochMs = fixedNowMs,
                    alertDismissState = dismissState,
                    onDismissFailureAlert = { alert ->
                        dismissState = dismissState.copy(dismissedFailureKey = alert.dismissKey)
                    },
                    onDismissCooldownAlert = { alert ->
                        dismissState = dismissState.copy(
                            dismissedCooldownKeys = dismissState.dismissedCooldownKeys + alert.dismissKey,
                        )
                    },
                    onRestoreHiddenCooldowns = {
                        dismissState = dismissState.copy(dismissedCooldownKeys = emptySet())
                    },
                    onClearEphemeralCache = {},
                    onExportRedactedLog = {},
                    onRunEndpointCheck = {},
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        // Dismiss recent failure banner
        composeRule.onNodeWithContentDescription("Dismiss recent failure alert").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("FAILURE").assertDoesNotExist()

        // Dismiss rate-limit cooldown banner -> compact "Active (24s)" + "Show" appears
        composeRule.onNodeWithContentDescription("Dismiss rate-limit cooldown notice for mesonet.agron.iastate.edu")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Rate-Limit Cooldown: 24s").assertDoesNotExist()
        composeRule.onNodeWithText("Active (24s)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Show").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Restoring brings cooldown banner back
        composeRule.onNodeWithText("Rate-Limit Cooldown: 24s").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun narrowWidths320dpAnd360dp_andWide450dp_renderBothThemesCleanly() {
        val widths = listOf(320.dp, 360.dp, 450.dp)
        val themes = listOf(ThemeMode.NIGHT_HUD, ThemeMode.DAYLIGHT)
        var currentWidth by mutableStateOf(widths.first())
        var currentTheme by mutableStateOf(themes.first())

        composeRule.setContent {
            GeoSweepTheme(currentTheme) {
                Box(modifier = Modifier.width(currentWidth)) {
                    DiagnosticsSheetContent(
                        state = populatedState(),
                        isDarkTheme = currentTheme == ThemeMode.NIGHT_HUD,
                        clockEpochMs = fixedNowMs,
                        onClearEphemeralCache = {},
                        onExportRedactedLog = {},
                        onRunEndpointCheck = {},
                        onDismiss = {},
                    )
                }
            }
        }

        for (theme in themes) {
            for (width in widths) {
                currentTheme = theme
                currentWidth = width
                composeRule.waitForIdle()
                composeRule.onNodeWithText("Diagnostics").assertExists()
                composeRule.onNodeWithTag("cache_action_row_nexrad").performScrollTo().assertExists()
                composeRule.onNodeWithTag("diagnostics_footer_share_btn").performScrollTo().assertExists()
            }
        }
    }

    @Test
    fun statelessDiagnosticsSheet_composesModalBottomSheetWrapperCleanly() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                DiagnosticsSheet(
                    state = DiagnosticsUiState(
                        networkStatus = DiagnosticsNetworkStatus.Connected(
                            transportLabel = "Wi-Fi",
                            isUnmetered = true,
                            latencyMs = 22,
                        ),
                    ),
                    onClearEphemeralCache = {},
                    onExportRedactedLog = {},
                    onRunEndpointCheck = {},
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun tileTrafficAndCacheDetails_displaysAllCountersHandlesBlankWritesAndClampsOverCapacity() {
        val state = DiagnosticsUiState(
            networkStatus = DiagnosticsNetworkStatus.Offline,
            ephemeralCacheMb = 300, // > 250 MiB capacity exercises progress clamp
            persistentBasemapsMb = 0,
            cacheWrites = "",
            tileTraffic = TileTrafficSnapshot(
                requests = 141,
                repeatRequests = 19,
                hits = 62,
                downloads = 47,
                repeats = 5,
                revalidated = 8,
                waitedHits = 11,
                cooldownHits = 4,
                cacheOnlyMisses = 3,
                rateLimited = 7,
                blocked = 9,
                errors = 6,
                canceled = 2,
            ),
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                DiagnosticsSheetContent(
                    state = state,
                    isDarkTheme = true,
                    onClearEphemeralCache = {},
                    onExportRedactedLog = {},
                    onRunEndpointCheck = {},
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("300 / 250 MiB").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("0 MB").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("141").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("47").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("6").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithText("Show Details").performScrollTo().performClick()
        composeRule.waitForIdle()

        val expectedDetailRows = listOf(
            "Repeat requests" to "19",
            "Disk hits" to "62",
            "Hits after waiting" to "11",
            "Hits during cooldown" to "4",
            "Cache-only misses" to "3",
            "Repeat downloads" to "5",
            "Revalidated (304)" to "8",
            "Rate limited (429)" to "7",
            "Blocked by cooldown" to "9",
            "Canceled" to "2",
        )
        for ((label, count) in expectedDetailRows) {
            composeRule.onNodeWithText(label).performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText(count).performScrollTo().assertIsDisplayed()
        }
        composeRule.onNodeWithText("Repeats use the last 4,096 distinct URLs per counter.")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("HTTP cache writes", substring = true).assertDoesNotExist()

        composeRule.onNodeWithText("Hide Details").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Repeat requests").assertDoesNotExist()
    }

    @Test
    fun perLayerCacheAndUnmeteredNetwork_coversBlankNameZeroAndFullHitRatesAndMidWidthTypography() {
        val state = DiagnosticsUiState(
            networkStatus = DiagnosticsNetworkStatus.Connected(
                transportLabel = "Wi-Fi",
                isUnmetered = true,
                latencyMs = null,
            ),
            sessionRequests = 0,
            recentFailureCount = 0,
            sessionBytesDownloaded = 512L,
            sessionBytesUploaded = 0L,
            downstreamKbps = 2_400,
            upstreamKbps = 1_200,
            layerCacheStats = listOf(
                LayerCacheStats(
                    layerId = "iem-nexrad-n0q",
                    layerName = "",
                    cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
                    diskSizeMb = 0.0,
                    cachedTileCount = 0L,
                    sessionHits = 0,
                    sessionNetworkFetches = 0,
                ),
                LayerCacheStats(
                    layerId = "offline_conus",
                    layerName = "CONUS Basemap",
                    cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
                    diskSizeMb = 102.75,
                    cachedTileCount = 450L,
                    sessionHits = 25,
                    sessionNetworkFetches = 0,
                ),
            ),
            renderPerfStats = listOf(
                PerfSectionStats("geosweep.custom.pipeline", 0L, 16.70, 10.0, 16.70),
            ),
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                // 390.dp places PerLayerTileCacheCard estimatedMetricsWidth in [210.dp, 250.dp) -> 11.sp branch
                Box(modifier = Modifier.width(390.dp)) {
                    DiagnosticsSheetContent(
                        state = state,
                        isDarkTheme = false,
                        onClearEphemeralCache = {},
                        onExportRedactedLog = {},
                        onRunEndpointCheck = {},
                        onDismiss = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Wi-Fi").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Unmetered").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("—").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("0 / 0").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("0.00 MB / 0.00 MB").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("↓2.4 Mbps / ↑1.2 Mbps").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithText("NEXRAD Base Reflectivity").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("cache_disk_iem-nexrad-n0q", useUnmergedTree = true).assertTextContains("0.00 MB", substring = true)
        composeRule.onNodeWithTag("cache_tiles_iem-nexrad-n0q", useUnmergedTree = true).assertTextContains("0", substring = true)
        composeRule.onNodeWithTag("cache_hit_iem-nexrad-n0q", useUnmergedTree = true).assertTextContains("0%", substring = true)

        composeRule.onNodeWithText("CONUS Basemap").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("cache_disk_offline_conus", useUnmergedTree = true).assertTextContains("102.75 MB", substring = true)
        composeRule.onNodeWithTag("cache_tiles_offline_conus", useUnmergedTree = true).assertTextContains("450", substring = true)
        composeRule.onNodeWithTag("cache_hit_offline_conus", useUnmergedTree = true).assertTextContains("100%", substring = true)

        composeRule.onNodeWithText("custom.pipeline").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("0 samples").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Max: 16.70 ms").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun backoffCooldownCountdownAndErrorStates_ticksRemainingSecondsAndSurfacesAlertSeverities() {
        var clockMs by mutableLongStateOf(fixedNowMs)
        val failureNoRetry = RecentFailureAlert(
            message = "SocketTimeoutException read timed out",
            occurredAtEpochMs = fixedNowMs - 10_000L,
            host = "edr.geosweep.app",
            canRetry = false,
        )
        var currentBackoff by mutableStateOf<DiagnosticsBackoffStatus>(
            DiagnosticsBackoffStatus.Active(
                statusLabel = "Cooldown 24s (mesonet.agron.iastate.edu)",
                host = "mesonet.agron.iastate.edu",
                alerts = listOf(
                    RateLimitCooldownAlert("mesonet.agron.iastate.edu", 24, fixedNowMs + 24_000L),
                    RateLimitCooldownAlert("tiles.openfreemap.org", 12, fixedNowMs + 12_000L),
                ),
            ),
        )
        var feedback by mutableStateOf<String?>("   ")

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                DiagnosticsSheetContent(
                    state = DiagnosticsUiState(
                        networkStatus = DiagnosticsNetworkStatus.Connected("5G", isUnmetered = false, latencyMs = 64),
                        recentFailureCount = 1,
                        recentFailureAlert = failureNoRetry,
                        backoffStatus = currentBackoff,
                        feedbackMessage = feedback,
                        serviceConfigured = true,
                    ),
                    isDarkTheme = true,
                    clockEpochMs = clockMs,
                    onClearEphemeralCache = {},
                    onExportRedactedLog = {},
                    onRunEndpointCheck = {},
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        // Blank feedback hides message center; canRetry = false hides retry icon button
        composeRule.onNodeWithTag("diagnostics_message_center").assertDoesNotExist()
        composeRule.onNodeWithText("Recent failure · 10s ago · edr.geosweep.app").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Retry failed network request").assertDoesNotExist()
        composeRule.onNodeWithText("Rate-Limit Cooldown: 24s").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Rate-Limit Cooldown: 12s").performScrollTo().assertIsDisplayed()

        // Simulate countdown tick (+35s elapsed) + WARNING feedback message
        clockMs = fixedNowMs + 35_000L
        currentBackoff = DiagnosticsBackoffStatus.Active(
            statusLabel = "Cooldown 9s (mesonet.agron.iastate.edu)",
            host = "mesonet.agron.iastate.edu",
            alerts = listOf(RateLimitCooldownAlert("mesonet.agron.iastate.edu", 9, fixedNowMs + 44_000L)),
        )
        feedback = "Retry paused during HTTP 429 fair-use backoff cooldown."
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Recent failure · 45s ago · edr.geosweep.app").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Rate-Limit Cooldown: 9s").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Rate-Limit Cooldown: 12s").assertDoesNotExist()
        composeRule.onNodeWithTag("diagnostics_message_center").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Rate-limit cooldown").assertIsDisplayed()

        // Cooldown expires (+100s total -> 110s ago = 1m ago) + SUCCESS feedback message
        clockMs = fixedNowMs + 100_000L
        currentBackoff = DiagnosticsBackoffStatus.Clear
        feedback = "Endpoint OK (4 collections discovered)."
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Recent failure · 1m ago · edr.geosweep.app").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Clear").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Endpoint reachable").performScrollTo().assertIsDisplayed()

        // INFO feedback message
        feedback = "Visible gaps retry now."
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Diagnostics status").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun daylightPopulatedErrorAndStaleSliceState_coversDefaultLightThemeInferenceAndMessageExpansion() {
        val clearedLayerIds = mutableListOf<String>()
        var runCheckCount = 0
        val staleHistoryOnly = TimeSliceHealthUiState(
            layerTitle = "GOES-East IR",
            cadenceMinutes = 10,
            statusPillLabel = "STALE",
            isStale = true,
            activeWindowSlices = emptyList(),
            history6hSlices = listOf(
                TimeSliceDiagnostic(
                    epochMillis = 1_766_850_400_000L,
                    relativeLabel = "Now",
                    utcWindowLabel = "19:55–20:00 UTC",
                    status = TimeSliceStatus.READY,
                    loadedTiles = 12,
                    totalTiles = 12,
                ),
            ),
            averageLoadSeconds = null,
        )
        val state = DiagnosticsUiState(
            networkStatus = DiagnosticsNetworkStatus.Connected(
                transportLabel = "VPN",
                isUnmetered = true,
                latencyMs = 15,
            ),
            sessionRequests = 12,
            recentFailureCount = 1,
            downstreamKbps = 850,
            upstreamKbps = 0,
            recentFailureAlert = RecentFailureAlert(
                message = "TLS handshake error",
                occurredAtEpochMs = fixedNowMs - 120_000L,
                host = "tiles.openfreemap.org",
                canRetry = true,
            ),
            catalogStatus = DiagnosticsCatalogStatus.Bundled(),
            activeBasemapLabel = "OpenFreeMap Liberty",
            layerCacheStats = listOf(
                LayerCacheStats(
                    layerId = "temporal-custom_radar",
                    layerName = "temporal-custom_radar",
                    cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
                    diskSizeMb = 4.2,
                    cachedTileCount = 15L,
                    sessionHits = 1,
                    sessionNetworkFetches = 3,
                ),
            ),
            renderPerfStats = listOf(
                PerfSectionStats("geosweep.playback.activateFrame", 2L, 3.10, 4.00, 5.50),
            ),
            timeSliceHealth = staleHistoryOnly,
            serviceConfigured = false,
            feedbackMessage = "SSLHandshakeException: Chain validation failed",
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                DiagnosticsSheetContent(
                    state = state,
                    clockEpochMs = fixedNowMs,
                    onClearEphemeralCache = {},
                    onExportRedactedLog = {},
                    onRunEndpointCheck = { runCheckCount++ },
                    onDismiss = {},
                    onClearLayerCache = { clearedLayerIds.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        // Stale TimeSliceHealthCard with no activeWindowSlices and null averageLoadSeconds
        composeRule.onNodeWithText("STALE").assertIsDisplayed()
        composeRule.onNodeWithText("—").assertIsDisplayed()
        composeRule.onNodeWithText("Active Window", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Retry Gaps", substring = true).assertDoesNotExist()

        // Network & Transport Daylight + sub-1000 kbps bandwidth + 2m ago failure alert
        composeRule.onNodeWithText("VPN").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("15 ms").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("↓850 kbps / ↑0 kbps").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("FAILURE").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("TLS handshake error").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Recent failure · 2m ago · tiles.openfreemap.org").performScrollTo().assertIsDisplayed()

        // Single-item PerLayerTileCacheCard with layerName == layerId fallback
        composeRule.onNodeWithText("Custom Radar").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Offline cacheable").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("cache_disk_temporal-custom_radar", useUnmergedTree = true).assertTextContains("4.20 MB", substring = true)
        composeRule.onNodeWithTag("cache_tiles_temporal-custom_radar", useUnmergedTree = true).assertTextContains("15", substring = true)
        composeRule.onNodeWithTag("cache_hit_temporal-custom_radar", useUnmergedTree = true).assertTextContains("25%", substring = true)
        composeRule.onNodeWithTag("cache_clear_btn_temporal-custom_radar").performScrollTo().performClick()
        assertEquals(listOf("temporal-custom_radar"), clearedLayerIds)

        // Single-item Render Perf card
        composeRule.onNodeWithText("Activate Playback Frame").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("2 samples").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Max: 5.50 ms").performScrollTo().assertIsDisplayed()

        // Message Center TLS error + expand/collapse click
        val messageCenter = composeRule.onNodeWithTag("diagnostics_message_center")
        messageCenter.performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("TLS handshake failed").assertIsDisplayed()
        val hasExpandLabel = SemanticsMatcher("OnClick label == 'Expand diagnostic details'") { node ->
            node.config.getOrNull(SemanticsActions.OnClick)?.label == "Expand diagnostic details"
        }
        val hasCollapseLabel = SemanticsMatcher("OnClick label == 'Collapse diagnostic details'") { node ->
            node.config.getOrNull(SemanticsActions.OnClick)?.label == "Collapse diagnostic details"
        }
        messageCenter.assert(hasExpandLabel).performClick()
        composeRule.waitForIdle()
        messageCenter.assert(hasCollapseLabel).performClick()
        composeRule.waitForIdle()
        messageCenter.assert(hasExpandLabel)

        // Set Up Service footer click
        composeRule.onNodeWithTag("diagnostics_footer_check_btn")
            .performScrollTo()
            .assertTextContains("Set Up Service")
            .performClick()
        assertEquals(1, runCheckCount)
    }

    @Test
    fun multiCooldownPartialAndFullDismiss_andExpiredCooldown_coversRemainingBackoffBranches() {
        var dismissState by mutableStateOf(DiagnosticsAlertDismissState())
        var backoffStatus by mutableStateOf<DiagnosticsBackoffStatus>(
            DiagnosticsBackoffStatus.Active(
                statusLabel = "Cooldown 24s (mesonet.agron.iastate.edu)",
                host = "mesonet.agron.iastate.edu",
                alerts = listOf(
                    RateLimitCooldownAlert("mesonet.agron.iastate.edu", 24, fixedNowMs + 24_000L),
                    RateLimitCooldownAlert("tiles.openfreemap.org", 12, fixedNowMs + 12_000L),
                ),
            ),
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                DiagnosticsSheetContent(
                    state = DiagnosticsUiState(
                        networkStatus = DiagnosticsNetworkStatus.Connected("Wi-Fi", isUnmetered = true, latencyMs = 20),
                        backoffStatus = backoffStatus,
                    ),
                    isDarkTheme = true,
                    clockEpochMs = fixedNowMs,
                    alertDismissState = dismissState,
                    onDismissCooldownAlert = { alert ->
                        dismissState = dismissState.copy(
                            dismissedCooldownKeys = dismissState.dismissedCooldownKeys + alert.dismissKey,
                        )
                    },
                    onRestoreHiddenCooldowns = {
                        dismissState = dismissState.copy(dismissedCooldownKeys = emptySet())
                    },
                    onClearEphemeralCache = {},
                    onExportRedactedLog = {},
                    onRunEndpointCheck = {},
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        // Partial dismiss: 1 cooldown visible + 1 hidden summary strip simultaneously
        composeRule.onNodeWithContentDescription("Dismiss rate-limit cooldown notice for tiles.openfreemap.org")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Rate-Limit Cooldown: 24s").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Active (12s)").performScrollTo().assertIsDisplayed()

        // Full dismiss of both active cooldowns: exercises multi-hidden summary ("%1$d active (%2$ds)")
        composeRule.onNodeWithContentDescription("Dismiss rate-limit cooldown notice for mesonet.agron.iastate.edu")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Rate-Limit Cooldown: 24s").assertDoesNotExist()
        composeRule.onNodeWithText("2 active (24s)").performScrollTo().assertIsDisplayed()

        // Restore brings both cooldown banners back
        composeRule.onNodeWithText("Show").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Rate-Limit Cooldown: 24s").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Rate-Limit Cooldown: 12s").performScrollTo().assertIsDisplayed()

        // Expired cooldown (remainingSeconds = 0) renders "Clear"
        backoffStatus = DiagnosticsBackoffStatus.Active(
            statusLabel = "Clear",
            alerts = listOf(RateLimitCooldownAlert("old.host.test", 0, fixedNowMs - 1_000L)),
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Clear").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Rate-Limit Cooldown: 24s").assertDoesNotExist()
    }

    @Test
    fun largeFontScaleOfflineNegativeCache_andDaylightStatelessSheet_coversBoundaryEdgeCases() {
        var runCheckCount = 0
        var showStatelessModal by mutableStateOf(false)
        val offlineEdgeState = DiagnosticsUiState(
            networkStatus = DiagnosticsNetworkStatus.Offline,
            sessionRequests = 0,
            recentFailureCount = 1,
            sessionBytesDownloaded = 0L,
            sessionBytesUploaded = 0L,
            downstreamKbps = 0,
            upstreamKbps = 0,
            recentFailureAlert = RecentFailureAlert(
                message = "ConnectException failed to connect",
                occurredAtEpochMs = fixedNowMs - 2_000L,
                host = "api.weather.gov",
                canRetry = true,
            ),
            ephemeralCacheMb = -5,
            persistentBasemapsMb = 0,
            layerCacheStats = emptyList(),
            renderPerfStats = emptyList(),
        )

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                CompositionLocalProvider(
                    LocalDensity provides Density(density = baseDensity.density, fontScale = 1.5f),
                ) {
                    if (showStatelessModal) {
                        DiagnosticsSheet(
                            state = offlineEdgeState.copy(
                                catalogStatus = DiagnosticsCatalogStatus.RemoteVerified("2026.12.30"),
                            ),
                            clockEpochMs = fixedNowMs,
                            onClearEphemeralCache = {},
                            onExportRedactedLog = {},
                            onRunEndpointCheck = {},
                            onDismiss = {},
                        )
                    } else {
                        DiagnosticsSheetContent(
                            state = offlineEdgeState,
                            clockEpochMs = fixedNowMs,
                            onClearEphemeralCache = {},
                            onExportRedactedLog = {},
                            onRunEndpointCheck = { runCheckCount++ },
                            onDismiss = {},
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        // Offline zero metrics + large fontScale (>= 1.4f) stacked Retry button in Daylight
        composeRule.onNodeWithText("Offline").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("0.00 MB / 0.00 MB").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Recent failure · Just now · api.weather.gov").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Retry failed network request")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        assertEquals(1, runCheckCount)

        // Disabled clear/reset buttons for empty sections remain disabled
        composeRule.onAllNodesWithText("Clear Cache")[1].performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithText("Reset").performScrollTo().assertIsNotEnabled()

        // Compose stateless DiagnosticsSheet ModalBottomSheet wrapper in Daylight with default isDarkTheme
        showStatelessModal = true
        composeRule.waitForIdle()
    }
}
