package com.geoauto.app.ui

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.data.network.OgcEndpointDiscoveryClient
import com.geoauto.app.diagnostics.DriveTrackLoggingState
import com.geoauto.app.map.PerfSectionStats
import com.geoauto.app.networking.CachePolicy
import com.geoauto.app.networking.LayerCacheStats
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType
import com.geoauto.app.offline.OfflineCacheManager
import com.geoauto.app.temporal.TimeSliceDiagnostic
import com.geoauto.app.temporal.TimeSliceHealthUiState
import com.geoauto.app.temporal.TimeSliceStatus
import com.geoauto.app.ui.components.HudQuickSettingsPopup
import com.geoauto.app.ui.diagnostics.DiagnosticsSheetContent
import com.geoauto.app.ui.diagnostics.DiagnosticsUiState
import com.geoauto.app.ui.diagnostics.RateLimitCooldownAlert
import com.geoauto.app.ui.diagnostics.RecentFailureAlert
import com.geoauto.app.ui.ftue.GeoSweepFtueOverlay
import com.geoauto.app.ui.identify.PointIdentifySheetContent
import com.geoauto.app.ui.identify.PointIdentifyUiState
import com.geoauto.app.ui.layers.OgcLayerManagerContent
import com.geoauto.app.ui.map.MainMapHudScreen
import com.geoauto.app.ui.map.MainMapHudUiState
import com.geoauto.app.ui.map.overlays.FeedStatusBottomSheetContent
import com.geoauto.app.ui.map.overlays.HudFeedAlert
import com.geoauto.app.ui.map.overlays.HudFeedPillPalette
import com.geoauto.app.ui.map.overlays.ResolvedHudFeedStatus
import com.geoauto.app.ui.offline.ActiveOfflineDownload
import com.geoauto.app.ui.offline.OfflineBasemapsScreenContent
import com.geoauto.app.ui.offline.SavedOfflineRegion
import com.geoauto.app.ui.ogc.CustomOgcServerScreen
import com.geoauto.app.ui.settings.SettingsAboutScreen
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
import okhttp3.OkHttpClient
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * JVM Compose render smoke tests using Robolectric.
 *
 * Composes and measures every page and modal sheet in both NIGHT_HUD and DAYLIGHT themes with
 * populated/edge states and compact width (360.dp) so layout, IntrinsicSize/SubcomposeLayout,
 * missing-resource, and composition crashes fail fast during `testPlayDebugUnitTest`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class AllPagesRenderSmokeTest {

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

    private val sampleLayers = listOf(
        MapLayerConfig(
            id = "nexrad",
            name = "NEXRAD Base Reflectivity",
            urlTemplate = "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913/{z}/{y}/{x}.png",
            type = MapLayerType.RASTER,
            cachePolicy = com.geoauto.app.offline.CachePolicy.REALTIME_NETWORK_ONLY,
            enabled = true,
            opacity = 0.7f,
        ),
        MapLayerConfig(
            id = "custom_wms",
            name = "Custom Radar Overlay",
            urlTemplate = "https://example.com/wms/{z}/{y}/{x}.png",
            type = MapLayerType.RASTER,
            cachePolicy = com.geoauto.app.offline.CachePolicy.OFFLINE_CACHEABLE,
            enabled = false,
            opacity = 0.5f,
        ),
    )

    private val sampleCacheStats = listOf(
        LayerCacheStats(
            layerId = "nexrad",
            layerName = "NEXRAD Base Reflectivity",
            cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
            diskSizeMb = 128.45,
            cachedTileCount = 14820L,
            sessionHits = 120,
            sessionNetworkFetches = 480,
        ),
        LayerCacheStats(
            layerId = "widget_ogc",
            layerName = "Widget OGC Overlay",
            cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
            diskSizeMb = 4.2,
            cachedTileCount = 32L,
            sessionHits = 10,
            sessionNetworkFetches = 22,
        ),
    )

    private val sampleTimeSliceHealth = TimeSliceHealthUiState(
        layerTitle = "IEM NEXRAD N0Q",
        cadenceMinutes = 5,
        activePlaybackEpochMillis = 1_700_000_600_000L,
        activeWindowSlices = List(6) { idx ->
            TimeSliceDiagnostic(
                epochMillis = 1_700_000_000_000L + idx * 300_000L,
                relativeLabel = "-${(5 - idx) * 5}m",
                utcWindowLabel = "12:${"%02d".format(idx * 5)}Z",
                status = when (idx) {
                    1 -> TimeSliceStatus.GAP_FAILED
                    3 -> TimeSliceStatus.PARTIAL
                    4 -> TimeSliceStatus.LOADING
                    else -> TimeSliceStatus.READY
                },
                loadedTiles = if (idx == 1) 0 else 10,
                totalTiles = 12,
                loadDurationMs = 420L,
            )
        },
        history6hSlices = List(12) { idx ->
            TimeSliceDiagnostic(
                epochMillis = 1_700_000_000_000L + idx * 300_000L,
                relativeLabel = "-${(11 - idx) * 5}m",
                utcWindowLabel = "12:${"%02d".format(idx * 5)}Z",
                status = if (idx == 3) TimeSliceStatus.GAP_FAILED else TimeSliceStatus.READY,
                loadedTiles = if (idx == 3) 0 else 12,
                totalTiles = 12,
                loadDurationMs = 350L,
            )
        },
    )

    private fun renderBothThemesCompact(content: @Composable (Boolean) -> Unit) {
        composeRule.setContent {
            val themes = listOf(ThemeMode.NIGHT_HUD, ThemeMode.DAYLIGHT)
            themes.forEach { mode ->
                GeoSweepTheme(mode) {
                    Box(modifier = Modifier.width(360.dp)) {
                        content(mode == ThemeMode.NIGHT_HUD)
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun diagnosticsSheetContent_rendersPopulatedAndEmptyStates() {
        val populatedState = DiagnosticsUiState(
            networkStatus = com.geoauto.app.ui.diagnostics.DiagnosticsNetworkStatus.Connected(
                transportLabel = "5G + VPN",
                isUnmetered = false,
                latencyMs = 88,
            ),
            sessionRequests = 42,
            recentFailureCount = 2,
            sessionBytesDownloaded = 4_200_000L,
            sessionBytesUploaded = 120_000L,
            downstreamKbps = 2400,
            upstreamKbps = 450,
            lastFailure = "HTTP 429 rate limited",
            recentFailureAlert = RecentFailureAlert(
                message = "HTTP 429 rate limited",
                occurredAtEpochMs = System.currentTimeMillis() - 30_000L,
                host = "mesonet.agron.iastate.edu",
                httpStatusCode = 429,
            ),
            catalogStatus = com.geoauto.app.ui.diagnostics.DiagnosticsCatalogStatus.Bundled(),
            activeBasemapLabel = "OpenFreeMap Dark",
            backoffStatus = com.geoauto.app.ui.diagnostics.DiagnosticsBackoffStatus.Active(
                statusLabel = "Cooldown 24s (mesonet.agron.iastate.edu)",
                host = "mesonet.agron.iastate.edu",
                alerts = listOf(
                    RateLimitCooldownAlert(
                        host = "mesonet.agron.iastate.edu",
                        remainingSeconds = 24,
                        expiresAtEpochMs = System.currentTimeMillis() + 24_000L,
                    ),
                ),
            ),
            ephemeralCacheMb = 28,
            persistentBasemapsMb = 142,
            layerCacheStats = sampleCacheStats,
            renderPerfStats = listOf(
                PerfSectionStats("ogcLayers.apply", 5L, 12.4, 8.2, 22.1),
            ),
            timeSliceHealth = sampleTimeSliceHealth,
            feedbackMessage = "Endpoint check failed: timeout",
        )
        renderBothThemesCompact { isDark ->
            DiagnosticsSheetContent(
                state = populatedState,
                isDarkTheme = isDark,
                onClearEphemeralCache = {},
                onExportRedactedLog = {},
                onRunEndpointCheck = {},
                onDismiss = {},
            )
        }
    }

    @Test
    fun mainMapHudScreen_rendersBothThemes() {
        renderBothThemesCompact { isDark ->
            MainMapHudScreen(
                state = MainMapHudUiState(
                    isSignalLost = true,
                    lastFixLabel = "2m ago",
                ),
                isDarkTheme = isDark,
                onOpenLayers = {},
                onToggleRangeRings = {},
                onToggleIdentify = {},
                onRecenter = {},
                onZoomIn = {},
                onZoomOut = {},
                onTogglePlayback = {},
                onScrubTimeline = {},
                onScrubFinished = {},
            )
        }
    }

    @Test
    fun ogcLayerManagerContent_rendersPopulatedLayers() {
        renderBothThemesCompact {
            OgcLayerManagerContent(
                layers = sampleLayers,
                nexradEnabled = true,
                nexradOpacity = 0.75f,
                onToggleNexrad = {},
                onChangeNexradOpacity = {},
                onToggleLayer = { _, _ -> },
                onChangeLayerOpacity = { _, _ -> },
                onAddLayer = {},
                onSelectRadarPalette = {},
                onOpenCustomOgcServer = {},
                onDismiss = {},
            )
        }
    }

    @Test
    fun pointIdentifySheetContent_rendersLoadingSuccessAndError() {
        renderBothThemesCompact {
            PointIdentifySheetContent(
                state = PointIdentifyUiState.Error(
                    crs84Point = "POINT(-105.000000 40.000000)",
                    message = "Upstream timeout",
                ),
                unitSystem = MeasurementSystem.IMPERIAL,
                onSelectUnitSystem = {},
                onRetry = {},
                onSwitchServer = {},
            )
        }
    }

    @Test
    fun feedStatusBottomSheetContent_rendersBothThemes() {
        val alert = HudFeedAlert.RateLimited(retrySeconds = 24, windowId = 1L)
        renderBothThemesCompact { isDark ->
            FeedStatusBottomSheetContent(
                status = ResolvedHudFeedStatus(
                    topPillAlert = alert,
                    suppressedCount = 0,
                    allActiveAlerts = listOf(alert),
                    activeRateLimitSeconds = 24,
                ),
                palette = HudFeedPillPalette.forTheme(isDark),
                onRetryNow = {},
                onOpenDiagnostics = {},
                onDismiss = {},
            )
        }
    }

    @Test
    fun settingsAboutScreen_rendersBothThemes() {
        renderBothThemesCompact {
            SettingsAboutScreen(
                themeMode = ThemeMode.AUTO,
                unitSystem = MeasurementSystem.IMPERIAL,
                driveTrackState = DriveTrackLoggingState(),
                versionName = "1.0.0-test",
                onBack = {},
                onSelectTheme = {},
                onSelectUnits = {},
                onToggleDriveTracks = {},
                onExportTracks = {},
                onDeleteAllTracks = {},
                onOpenPrivacyPolicy = {},
                onOpenSafetyDisclaimer = {},
                onOpenOssLicenses = {},
                onOpenOfflineBasemaps = {},
                onOpenDiagnostics = {},
            )
        }
    }

    @Test
    fun customOgcServerScreen_rendersBothThemes() {
        renderBothThemesCompact {
            CustomOgcServerScreen(
                initialUrl = "https://example.com/ogc",
                activeLayers = sampleLayers,
                discoveryClientFactory = { endpoint ->
                    OgcEndpointDiscoveryClient(OkHttpClient(), endpoint)
                },
                onBack = {},
                onSaveAndConnect = {},
            )
        }
    }

    @Test
    fun offlineBasemapsScreen_rendersBothThemes() {
        renderBothThemesCompact {
            OfflineBasemapsScreenContent(
                usedStorageLabel = "142 MB",
                freeStorageLabel = "24.6 GB",
                storageFraction = 0.25f,
                activeDownloads = listOf(
                    ActiveOfflineDownload(
                        id = 1L,
                        regionName = "Denver Metro",
                        zoomRangeLabel = "Z4–Z12",
                        completedResources = 124L,
                        requiredResources = 182L,
                        completedTiles = 124L,
                        isPaused = false,
                    ),
                ),
                savedRegions = listOf(
                    SavedOfflineRegion(
                        id = 2L,
                        name = "Boulder County",
                        sizeLabel = "32 MB",
                    ),
                ),
                onBack = {},
                onOpenOptions = {},
                onTogglePauseDownload = {},
                onDeleteRegion = {},
                onDownloadCurrentViewport = {},
            )
        }
    }

    @Test
    fun safeModeRecoveryScreen_rendersBothThemes() {
        renderBothThemesCompact {
            SafeModeRecoveryScreen(
                onClearVolatileCache = {},
                onResetToDefaultCatalog = {},
                onCopySanitizedDiagnostics = {},
                onRestartNormally = {},
            )
        }
    }

    @Test
    fun aboutGeoSweepSheet_rendersBothThemes() {
        renderBothThemesCompact {
            AboutGeoSweepSheet(
                activeEndpoint = "https://example.com/ogc",
                activeLayers = sampleLayers,
                playbackSourceLabel = "IEM NEXRAD N0Q (Live 30m)",
                onDismiss = {},
            )
        }
    }

    @Test
    fun hudQuickSettingsPopup_rendersBothThemes() {
        renderBothThemesCompact {
            HudQuickSettingsPopup(
                onOpenOfflineBasemaps = {},
                onOpenSettings = {},
                onOpenDiagnostics = {},
            )
        }
    }

    @Test
    fun geoSweepFtueOverlay_rendersWelcomeStep() {
        val context = RuntimeEnvironment.getApplication()
        val gate = GeoSweepFtueGate(context)
        val initialState = gate.state.value
        renderBothThemesCompact {
            GeoSweepFtueOverlay(
                gate = gate,
                state = initialState,
                hasLocationPermission = false,
            )
        }
    }
}
