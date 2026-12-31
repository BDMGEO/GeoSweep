package com.geoauto.app.ui.offline

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkInfo
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.geoauto.app.offline.OfflineBounds
import com.geoauto.app.offline.OfflineCacheLimits
import com.geoauto.app.offline.OfflineCacheManager
import com.geoauto.app.offline.OfflineRegionPhase
import com.geoauto.app.offline.OfflineRegionRequest
import com.geoauto.app.offline.OfflineRegionSummary
import com.geoauto.app.offline.OfflineStyleFileServer
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import org.robolectric.shadows.ShadowNetworkInfo
import org.robolectric.shadows.ShadowStatFs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class OfflineBasemapsScreenBehaviorTest {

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

    @After
    fun tearDown() {
        OfflineStyleFileServer.stop()
        ShadowStatFs.reset()
    }

    @Test
    fun helpersFormatHemispheresRegionNamesAndStorageSizesAccurately() {
        assertEquals(
            "15.00°N, 35.00°E",
            formatViewportBoundsLabel(OfflineBounds(10.0, 30.0, 20.0, 40.0)),
        )
        assertEquals(
            "39.00°N, 75.00°W",
            formatViewportBoundsLabel(OfflineBounds(38.0, -76.0, 40.0, -74.0)),
        )
        assertEquals(
            "35.00°S, 145.00°E",
            formatViewportBoundsLabel(OfflineBounds(-40.0, 140.0, -30.0, 150.0)),
        )
        assertEquals(
            "20.00°S, 65.00°W",
            formatViewportBoundsLabel(OfflineBounds(-25.0, -70.0, -15.0, -60.0)),
        )
        assertEquals(
            "0.00°N, 0.00°E",
            formatViewportBoundsLabel(OfflineBounds(-1.0, -1.0, 1.0, 1.0)),
        )

        assertEquals(
            "Viewport 39.00°N, 75.00°W",
            suggestRegionName(OfflineBounds(38.0, -76.0, 40.0, -74.0), index = 2),
        )
        assertEquals("Offline Region 3", suggestRegionName(null, index = 3))

        assertEquals("0.0 MB", formatStorageMegabytes(-100L))
        assertEquals("0.0 MB", formatStorageMegabytes(0L))
        assertEquals("4.5 MB", formatStorageMegabytes((4.5 * 1024 * 1024).toLong()))
        assertEquals("10 MB", formatStorageMegabytes(10L * 1024L * 1024L))
        assertEquals("142 MB", formatStorageMegabytes(142L * 1024L * 1024L))

        assertEquals("0.0 MB", formatStorageSize(-5L))
        assertEquals("5.5 MB", formatStorageSize((5.5 * 1024 * 1024).toLong()))
        assertEquals("512 MB", formatStorageSize(512L * 1024L * 1024L))
        assertEquals("1.0 GB", formatStorageSize(1024L * 1024L * 1024L))
        assertEquals("4.3 GB", formatStorageSize((4.25 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun helpersReadAvailableBasemapBytesAndDetectMeteredOrOfflineNetworks() {
        val context = RuntimeEnvironment.getApplication()
        val basemapsDir = OfflineCacheManager.persistentBasemapsDir(context).apply { mkdirs() }
        val blocks = 4_096
        ShadowStatFs.registerStats(basemapsDir.path, blocks, blocks, blocks)
        assertEquals(blocks.toLong() * ShadowStatFs.BLOCK_SIZE, readAvailableBasemapBytes(context))

        setNetworkState(NetworkState.OFFLINE)
        assertTrue(isNetworkMeteredOrOffline(context))

        setNetworkState(NetworkState.METERED_CELLULAR)
        assertTrue(isNetworkMeteredOrOffline(context))

        setNetworkState(NetworkState.UNMETERED_WIFI)
        assertFalse(isNetworkMeteredOrOffline(context))
    }

    @Test
    fun offlineBasemapsModelsComputeProgressAndExposeZoomPresets() {
        assertEquals("Z4–Z12", OfflineZoomPreset.REGIONAL_Z4_Z12.label)
        assertEquals(4.0, OfflineZoomPreset.REGIONAL_Z4_Z12.minZoom, 0.0)
        assertEquals(12.0, OfflineZoomPreset.REGIONAL_Z4_Z12.maxZoom, 0.0)
        assertEquals("Z6–Z14", OfflineZoomPreset.DETAILED_Z6_Z14.label)
        assertEquals(6.0, OfflineZoomPreset.DETAILED_Z6_Z14.minZoom, 0.0)
        assertEquals(14.0, OfflineZoomPreset.DETAILED_Z6_Z14.maxZoom, 0.0)

        val zeroRequired = ActiveOfflineDownload(
            id = 1L,
            regionName = "Zero",
            zoomRangeLabel = "Z4–Z12",
            completedResources = 10L,
            requiredResources = 0L,
            completedTiles = 0L,
            isPaused = true,
        )
        assertEquals(0f, zeroRequired.progress, 0f)

        val half = zeroRequired.copy(completedResources = 50L, requiredResources = 200L)
        assertEquals(0.25f, half.progress, 1e-4f)

        val over = zeroRequired.copy(completedResources = 300L, requiredResources = 100L)
        assertEquals(1f, over.progress, 0f)

        val negative = zeroRequired.copy(completedResources = -5L, requiredResources = 100L)
        assertEquals(0f, negative.progress, 0f)

        val bounds = OfflineBounds(38.0, -76.0, 39.0, -75.0)
        val saved = SavedOfflineRegion(id = 7L, name = "Bay", sizeLabel = "32 MB", bounds = bounds)
        assertEquals(bounds, saved.bounds)
    }

    @Test
    fun contentShowsEmptyAndBusyStatesAndInvokesTopAndBottomBarCallbacks() {
        var backClicks = 0
        var optionsClicks = 0
        var downloadClicks = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                OfflineBasemapsScreenContent(
                    usedStorageLabel = "0.0 MB used",
                    freeStorageLabel = "8.0 GB free",
                    storageFraction = 0f,
                    activeDownloads = emptyList(),
                    savedRegions = emptyList(),
                    zoomPresetLabel = OfflineZoomPreset.DETAILED_Z6_Z14.label,
                    wifiUnmeteredOnly = false,
                    isBusy = false,
                    onBack = { backClicks++ },
                    onOpenOptions = { optionsClicks++ },
                    onTogglePauseDownload = {},
                    onDeleteRegion = {},
                    onDownloadCurrentViewport = { downloadClicks++ },
                )
            }
        }

        composeRule.onNode(hasScrollAction())
            .performScrollToNode(hasText("No saved offline basemap regions yet."))
        composeRule.onNodeWithText("No saved offline basemap regions yet.").assertIsDisplayed()
        composeRule.onNodeWithText("Z6–Z14 • Any network").assertIsDisplayed()
        composeRule.onNodeWithText("Download Current Viewport").assertIsEnabled().performClick()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNodeWithContentDescription("Download options").performClick()

        assertEquals(1, downloadClicks)
        assertEquals(1, backClicks)
        assertEquals(1, optionsClicks)
    }

    @Test
    fun contentDisablesActionsWhileBusyAndShowsLoadingPlaceholder() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                OfflineBasemapsScreenContent(
                    usedStorageLabel = "0.0 MB used",
                    freeStorageLabel = "4.0 GB free",
                    storageFraction = 0f,
                    activeDownloads = emptyList(),
                    savedRegions = emptyList(),
                    isBusy = true,
                    onBack = {},
                    onOpenOptions = {},
                    onTogglePauseDownload = {},
                    onDeleteRegion = {},
                    onDownloadCurrentViewport = {},
                )
            }
        }

        composeRule.onNode(hasScrollAction())
            .performScrollToNode(hasText("Loading saved basemap regions…"))
        composeRule.onNodeWithText("Loading saved basemap regions…").assertIsDisplayed()
        composeRule.onNodeWithText("Download Current Viewport").assertIsNotEnabled()
    }

    @Test
    fun contentDrivesErrorBannerActiveDownloadCardsSavedRegionsAndSelectionInBothThemes() {
        var dismissed = 0
        val toggledIds = mutableListOf<Long>()
        val deletedIds = mutableListOf<Long>()
        val selectedIds = mutableListOf<Long>()

        val activeDownloading = ActiveOfflineDownload(
            id = 10L,
            regionName = "Delaware Coast",
            zoomRangeLabel = "Z4–Z12",
            completedResources = 124L,
            requiredResources = 182L,
            completedTiles = 124L,
            isPaused = false,
        )
        val pausedWithError = ActiveOfflineDownload(
            id = 11L,
            regionName = "Colorado Corridor",
            zoomRangeLabel = "Z6–Z14",
            completedResources = 10L,
            requiredResources = 40L,
            completedTiles = 0L,
            isPaused = true,
            error = "Network interrupted",
        )
        val saved = SavedOfflineRegion(
            id = 20L,
            name = "Chesapeake Corridor",
            sizeLabel = "96 MB",
            bounds = OfflineBounds(38.0, -76.5, 39.2, -75.5),
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                OfflineBasemapsScreenContent(
                    viewportLabel = "39.00°N, 75.50°W",
                    usedStorageLabel = "142 MB used",
                    freeStorageLabel = "4.2 GB free",
                    storageFraction = 0.55f,
                    activeDownloads = listOf(activeDownloading, pausedWithError),
                    savedRegions = listOf(saved),
                    errorMessage = "Storage nearly full",
                    selectedRegionId = 20L,
                    selectedRegionName = "Chesapeake Corridor",
                    onSelectRegion = { selectedIds += it },
                    onDismissError = { dismissed++ },
                    onBack = {},
                    onOpenOptions = {},
                    onTogglePauseDownload = { toggledIds += it },
                    onDeleteRegion = { deletedIds += it },
                    onDownloadCurrentViewport = {},
                    previewMapSlot = { Text("Mock Preview Map") },
                )
            }
        }

        // Error banner & preview boundary header
        composeRule.onNodeWithText("Storage nearly full").assertIsDisplayed()
        composeRule.onNodeWithText("Dismiss").performClick()
        assertEquals(1, dismissed)
        composeRule.onNodeWithText("Showing boundary · Tap row to clear").assertIsDisplayed()
        composeRule.onNodeWithText("Mock Preview Map").assertIsDisplayed()

        // Active downloading card (tile count + Pause)
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Delaware Coast"))
        composeRule.onNodeWithText("124 / 182 tiles").assertIsDisplayed()
        composeRule.onNodeWithText("68%").assertIsDisplayed()
        composeRule.onNodeWithText("Pause").performClick()
        composeRule.onNodeWithText("Delaware Coast").performClick()

        // Paused + error card (resource count + Resume + Remove)
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Colorado Corridor"))
        composeRule.onNodeWithText("10 / 40 resources").assertIsDisplayed()
        composeRule.onNodeWithText("25%").assertIsDisplayed()
        composeRule.onNodeWithText("Network interrupted").assertIsDisplayed()
        composeRule.onNodeWithText("Resume").performClick()
        composeRule.onNodeWithText("Remove").performClick()

        // Saved region row (Offline Ready + select + delete)
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Offline Ready"))
        composeRule.onNodeWithText("96 MB").assertIsDisplayed()
        composeRule.onNodeWithText("Offline Ready").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Delete Chesapeake Corridor").performClick()
        composeRule.onNodeWithText("96 MB").performClick()

        assertEquals(listOf(10L, 11L), toggledIds)
        assertEquals(listOf(11L, 20L), deletedIds)
        assertEquals(listOf(10L, 20L), selectedIds)
    }

    @Test
    fun contentShowsPanOrZoomHintWhenPreviewSlotPresentAndNoRegionSelectedInDaylight() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                OfflineBasemapsScreenContent(
                    viewportLabel = "39.00°N, 75.50°W",
                    usedStorageLabel = "12 MB used",
                    freeStorageLabel = "6.0 GB free",
                    storageFraction = 0.05f,
                    activeDownloads = emptyList(),
                    savedRegions = emptyList(),
                    onBack = {},
                    onOpenOptions = {},
                    onTogglePauseDownload = {},
                    onDeleteRegion = {},
                    onDownloadCurrentViewport = {},
                    previewMapSlot = { Text("Daylight Map Slot") },
                )
            }
        }

        composeRule.onNodeWithText("Pan or zoom to frame download").assertIsDisplayed()
        composeRule.onNodeWithText("39.00°N, 75.50°W").assertIsDisplayed()
        composeRule.onNodeWithText("Daylight Map Slot").assertIsDisplayed()
    }

    @Test
    fun statefulScreenDrivesDownloadOptionsDialogPresetAndWifiToggle() {
        val context = RuntimeEnvironment.getApplication()
        setNetworkState(NetworkState.UNMETERED_WIFI)
        val manager = OfflineCacheManager(context, diskSpaceChecker = { false })

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                OfflineBasemapsScreen(
                    manager = manager,
                    onBack = {},
                    requestForRegion = { _, _, _ -> null },
                )
            }
        }

        // Wait for initial refresh() catch banner, then dismiss it.
        waitForText("Dismiss")
        composeRule.onNodeWithText("Dismiss").performClick()
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithText("Dismiss").fetchSemanticsNodes().isEmpty())

        // Open Download Options dialog via Tune action.
        composeRule.onNodeWithContentDescription("Download options").performClick()
        composeRule.onNodeWithText("Offline Download Options").assertIsDisplayed()
        composeRule.onNodeWithText("Regional corridor coverage with smaller storage footprint.").assertIsDisplayed()

        // Switch zoom preset to Z6–Z14 and toggle Wi-Fi only switch off.
        composeRule.onNodeWithText("Z6–Z14").performClick()
        composeRule.onNodeWithText("Higher street-level detail for smaller coastal or metro areas.").assertIsDisplayed()
        composeRule.onNode(isToggleable()).performClick()
        composeRule.onNodeWithText("Done").performClick()

        composeRule.onNodeWithText("Z6–Z14 • Any network").assertIsDisplayed()
    }

    @Test
    fun statefulScreenBlocksDownloadOnMeteredOrOfflineNetworkWhenWifiOnlyEnabled() {
        val context = RuntimeEnvironment.getApplication()
        setNetworkState(NetworkState.METERED_CELLULAR)
        val manager = OfflineCacheManager(context, diskSpaceChecker = { false })

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                OfflineBasemapsScreen(
                    manager = manager,
                    onBack = {},
                    requestForRegion = { _, _, _ -> null },
                )
            }
        }

        waitForText("Dismiss")
        composeRule.onNodeWithText("Dismiss").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Download Current Viewport").performClick()
        composeRule.onNodeWithText(
            "Wi-Fi / Unmetered only is enabled. Connect to an unmetered network or disable the toggle via Tune.",
        ).assertIsDisplayed()
        // Create Region dialog did not open.
        assertTrue(composeRule.onAllNodesWithText("Start Download").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun statefulScreenCreateDialogSanitizesNameValidatesBlankAndSurfacesInsufficientDiskSpace() {
        val context = RuntimeEnvironment.getApplication()
        setNetworkState(NetworkState.UNMETERED_WIFI)
        val manager = OfflineCacheManager(context, diskSpaceChecker = { false })
        val bounds = OfflineBounds(south = 38.5, west = -76.0, north = 39.5, east = -75.0)
        var capturedName: String? = null
        var capturedBounds: OfflineBounds? = null
        var capturedZooms: Pair<Double, Double>? = null

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                OfflineBasemapsScreen(
                    manager = manager,
                    onBack = {},
                    requestForRegion = { _, _, _ -> error("Should prefer requestForBounds") },
                    viewportBounds = bounds,
                    requestForBounds = { name, regionBounds, minZoom, maxZoom ->
                        capturedName = name
                        capturedBounds = regionBounds
                        capturedZooms = minZoom to maxZoom
                        OfflineRegionRequest(
                            name = name,
                            bounds = requireNotNull(regionBounds),
                            baseStyleJson = """{"version":8,"sources":{},"layers":[]}""",
                            baseStyleUrl = "https://maps.example/style.json",
                            minZoom = 2.0, // intentionally different to exercise preset override copy
                            maxZoom = 10.0,
                        )
                    },
                )
            }
        }

        waitForText("Dismiss")
        composeRule.onNodeWithText("Dismiss").performClick()
        composeRule.waitForIdle()

        // Open Create Region dialog -> pre-filled with viewport-based name.
        composeRule.onNodeWithText("Download Current Viewport").performClick()
        composeRule.onNode(hasSetTextAction()).assertTextContains("Viewport 39.00°N, 75.50°W")

        // Clearing name disables Start Download.
        composeRule.onNode(hasSetTextAction()).performTextClearance()
        composeRule.onNodeWithText("Start Download").assertIsNotEnabled()

        // Overly long input is capped at 64 characters.
        composeRule.onNode(hasSetTextAction()).performTextInput("X".repeat(80))
        composeRule.onNode(hasSetTextAction()).assertTextContains("X".repeat(MAX_OFFLINE_REGION_NAME_LENGTH))
        composeRule.onNodeWithText("Start Download").assertIsEnabled()

        // Cancel closes dialog.
        composeRule.onNodeWithText("Cancel").performClick()
        assertTrue(composeRule.onAllNodesWithText("Start Download").fetchSemanticsNodes().isEmpty())

        // Re-open, enter padded name, confirm -> invokes requestForBounds and triggers low-space error banner.
        composeRule.onNodeWithText("Download Current Viewport").performClick()
        composeRule.onNode(hasSetTextAction()).performTextReplacement("  Delaware Bay  ")
        composeRule.onNodeWithText("Start Download").performClick()

        waitForSubstring("Insufficient disk space")
        assertEquals("Delaware Bay", capturedName)
        assertEquals(bounds, capturedBounds)
        assertEquals(4.0 to 12.0, capturedZooms)
    }

    @Test
    fun statefulScreenCreateDialogUsesFallbackRequestForRegionAndShowsUnavailableErrorWhenNull() {
        val context = RuntimeEnvironment.getApplication()
        setNetworkState(NetworkState.UNMETERED_WIFI)
        val manager = OfflineCacheManager(context, diskSpaceChecker = { true })
        var invokedName: String? = null

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                OfflineBasemapsScreen(
                    manager = manager,
                    onBack = {},
                    requestForRegion = { name, _, _ ->
                        invokedName = name
                        null
                    },
                    viewportBounds = null,
                    requestForBounds = null,
                )
            }
        }

        waitForText("Dismiss")
        composeRule.onNodeWithText("Dismiss").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Download Current Viewport").performClick()
        composeRule.onNode(hasSetTextAction()).assertTextContains("Offline Region 1")
        composeRule.onNodeWithText("Start Download").performClick()

        waitForText("Current map viewport is unavailable.")
        assertEquals("Offline Region 1", invokedName)
    }

    @Test
    fun helpersBuildGeoJsonBoundsAndSanitizeRegionNames() {
        val emptyGeoJson = JSONObject(buildOfflineBoundsGeoJson(null))
        assertEquals("FeatureCollection", emptyGeoJson.getString("type"))
        assertEquals(0, emptyGeoJson.getJSONArray("features").length())

        val bounds = OfflineBounds(south = 38.0, west = -76.0, north = 39.0, east = -75.0)
        val populatedGeoJson = JSONObject(buildOfflineBoundsGeoJson(bounds))
        val features = populatedGeoJson.getJSONArray("features")
        assertEquals(1, features.length())
        val geometry = features.getJSONObject(0).getJSONObject("geometry")
        assertEquals("Polygon", geometry.getString("type"))
        val ring = geometry.getJSONArray("coordinates").getJSONArray(0)
        assertEquals(5, ring.length())
        assertEquals(-76.0, ring.getJSONArray(0).getDouble(0), 1e-6)
        assertEquals(39.0, ring.getJSONArray(0).getDouble(1), 1e-6)
        assertEquals(-75.0, ring.getJSONArray(2).getDouble(0), 1e-6)
        assertEquals(38.0, ring.getJSONArray(2).getDouble(1), 1e-6)
        assertEquals(-76.0, ring.getJSONArray(4).getDouble(0), 1e-6)
        assertEquals(39.0, ring.getJSONArray(4).getDouble(1), 1e-6)

        assertEquals("A".repeat(MAX_OFFLINE_REGION_NAME_LENGTH), sanitizeRegionNameInput("A".repeat(80)))
        assertEquals("Chesapeake Bay", normalizeRegionNameForSave("   Chesapeake Bay   "))
        assertEquals(
            "B".repeat(MAX_OFFLINE_REGION_NAME_LENGTH),
            normalizeRegionNameForSave("   ${"B".repeat(70)}   "),
        )
    }

    @Test
    fun contentCoversZeroResourcesBusyControlsBlankErrorAndDaylightTheme() {
        val zeroDownload = ActiveOfflineDownload(
            id = 10L,
            regionName = "Queued Region",
            zoomRangeLabel = "Z4–Z12",
            completedResources = 0L,
            requiredResources = 0L,
            completedTiles = 0L,
            isPaused = false,
            error = null,
        )
        val completedTilesWithError = ActiveOfflineDownload(
            id = 11L,
            regionName = "Errored Region",
            zoomRangeLabel = "Z6–Z14",
            completedResources = 20L,
            requiredResources = 20L,
            completedTiles = 20L,
            isPaused = true,
            error = "Tile server 503",
        )
        val saved = SavedOfflineRegion(id = 30L, name = "Front Range", sizeLabel = "18 MB")

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                OfflineBasemapsScreenContent(
                    usedStorageLabel = "18 MB used",
                    freeStorageLabel = "2.5 GB free",
                    storageFraction = 1.5f,
                    activeDownloads = listOf(zeroDownload, completedTilesWithError),
                    savedRegions = listOf(saved),
                    errorMessage = "   ",
                    isBusy = true,
                    selectedRegionId = 10L,
                    selectedRegionName = "Queued Region",
                    onBack = {},
                    onOpenOptions = {},
                    onTogglePauseDownload = {},
                    onDeleteRegion = {},
                    onDownloadCurrentViewport = {},
                )
            }
        }

        // Blank errorMessage does not render error banner.
        assertTrue(composeRule.onAllNodesWithText("Dismiss").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithText("Download Current Viewport").assertIsNotEnabled()
        assertTrue(composeRule.onAllNodesWithText("Queued Region").fetchSemanticsNodes().isNotEmpty())

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("0 / 0 resources"))
        composeRule.onNodeWithText("0 / 0 resources").assertIsDisplayed()
        composeRule.onNodeWithText("0%").assertIsDisplayed()
        composeRule.onNodeWithText("Pause").assertIsNotEnabled()

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Errored Region"))
        composeRule.onNodeWithText("20 / 20 tiles").assertIsDisplayed()
        composeRule.onNodeWithText("100%").assertIsDisplayed()
        composeRule.onNodeWithText("Tile server 503").assertIsDisplayed()
        composeRule.onNodeWithText("Resume").assertIsNotEnabled()
        composeRule.onNodeWithText("Remove").assertIsNotEnabled()

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Front Range"))
        composeRule.onNodeWithContentDescription("Delete Front Range").assertIsNotEnabled()
    }

    @Test
    fun statefulScreenCreateDialogUsesMatchingZoomPresetAndShowsTileLimitAndNullErrors() {
        val context = RuntimeEnvironment.getApplication()
        setNetworkState(NetworkState.UNMETERED_WIFI)
        val manager = OfflineCacheManager(
            context = context,
            limits = OfflineCacheLimits(maxEstimatedTiles = 1L),
            diskSpaceChecker = { true },
        )
        var returnNullMessageFailure = false

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                OfflineBasemapsScreen(
                    manager = manager,
                    onBack = {},
                    requestForRegion = { name, minZoom, maxZoom ->
                        if (returnNullMessageFailure) {
                            throw IllegalStateException(null as String?)
                        }
                        OfflineRegionRequest(
                            name = name,
                            bounds = OfflineBounds(38.0, -76.0, 39.5, -74.5),
                            baseStyleJson = """{"version":8,"sources":{},"layers":[]}""",
                            baseStyleUrl = "https://maps.example/style.json",
                            minZoom = minZoom,
                            maxZoom = maxZoom,
                        )
                    },
                )
            }
        }

        waitForText("Dismiss")
        composeRule.onNodeWithText("Dismiss").performClick()
        composeRule.waitForIdle()

        // Switch to Z6–Z14 + Any network in Daylight options dialog.
        composeRule.onNodeWithContentDescription("Download options").performClick()
        composeRule.onNodeWithText("Z6–Z14").performClick()
        composeRule.onNode(isToggleable()).performClick()
        composeRule.onNodeWithText("Done").performClick()

        // Create dialog displays updated zoom & network summary, and matches request min/max zoom.
        composeRule.onNodeWithText("Download Current Viewport").performClick()
        composeRule.onNodeWithText("Zoom: Z6–Z14 • Any network").assertIsDisplayed()
        composeRule.onNodeWithText("Start Download").performClick()

        waitForSubstring("tile limit")
        composeRule.onNodeWithText("Dismiss").performClick()
        composeRule.waitForIdle()

        // Exception with null message falls back to generic operation failure message.
        returnNullMessageFailure = true
        composeRule.onNodeWithText("Download Current Viewport").performClick()
        composeRule.onNodeWithText("Start Download").performClick()

        waitForText("Offline basemap operation failed.")
    }

    @Test
    fun statefulScreenDrivesPauseResumeDeleteAndSelectionClearanceFromManagerRegions() {
        val context = RuntimeEnvironment.getApplication()
        setNetworkState(NetworkState.METERED_CELLULAR)
        val manager = OfflineCacheManager(context, diskSpaceChecker = { true })

        val activeRegion = OfflineRegionSummary(
            id = 1L,
            name = "Active Bay",
            completedResources = 5L,
            requiredResources = 10L,
            completedTiles = 5L,
            completedBytes = 1024L,
            phase = OfflineRegionPhase.Downloading(),
        )
        val pausedRegion = OfflineRegionSummary(
            id = 2L,
            name = "Paused Coast",
            completedResources = 2L,
            requiredResources = 10L,
            completedTiles = 0L,
            completedBytes = 512L,
            phase = OfflineRegionPhase.Failed("Paused earlier"),
        )
        val savedRegion = OfflineRegionSummary(
            id = 3L,
            name = "Saved Mountain",
            completedBytes = 2_097_152L,
            phase = OfflineRegionPhase.Complete,
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                OfflineBasemapsScreen(
                    manager = manager,
                    onBack = {},
                    requestForRegion = { _, _, _ -> null },
                )
            }
        }

        waitForText("Dismiss")
        composeRule.onNodeWithText("Dismiss").performClick()
        composeRule.waitForIdle()

        val regionsFlow = managerRegionsFlow(manager)
        regionsFlow.value = listOf(activeRegion, pausedRegion, savedRegion)
        composeRule.waitForIdle()

        // Selecting an active download surfaces the preview badge; removing it from regions clears selection.
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Active Bay"))
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            composeRule.onAllNodesWithText("Active Bay").fetchSemanticsNodes().size == 1
        }
        composeRule.onNodeWithText("Active Bay").performClick()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("MAP PREVIEW"))
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            composeRule.onAllNodes(hasText("Active Bay") and !hasClickAction()).fetchSemanticsNodes().size == 1
        }

        regionsFlow.value = listOf(pausedRegion, savedRegion)
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            composeRule.onAllNodesWithText("Active Bay").fetchSemanticsNodes().isEmpty()
        }

        // Resuming a paused download on metered cellular with Wi-Fi only enabled blocks with error banner.
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Paused Coast"))
        composeRule.onNodeWithText("Resume").performClick()
        composeRule.onNode(hasScrollAction()).performScrollToIndex(0)
        waitForText("Wi-Fi / Unmetered only is enabled. Connect to an unmetered network or update download options.")
        composeRule.onNodeWithText("Dismiss").performClick()
        composeRule.waitForIdle()

        // On unmetered Wi-Fi, Resume calls manager.resume(2L) -> surfaces missing region error.
        setNetworkState(NetworkState.UNMETERED_WIFI)
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Paused Coast"))
        composeRule.onNodeWithText("Resume").performClick()
        composeRule.onNode(hasScrollAction()).performScrollToIndex(0)
        waitForSubstring("Offline region 2 was not found")
        composeRule.onNodeWithText("Dismiss").performClick()
        composeRule.waitForIdle()

        // Delete calls manager.deleteRegion(3L) -> surfaces missing region error.
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Saved Mountain"))
        composeRule.onNodeWithContentDescription("Delete Saved Mountain").performClick()
        composeRule.onNode(hasScrollAction()).performScrollToIndex(0)
        waitForSubstring("Offline region 3 was not found")
        composeRule.onNodeWithText("Dismiss").performClick()
        composeRule.waitForIdle()

        // Pause calls manager.pause(1L) on active region -> surfaces missing region error.
        regionsFlow.value = listOf(activeRegion)
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Pause"))
        composeRule.onNodeWithText("Pause").performClick()
        composeRule.onNode(hasScrollAction()).performScrollToIndex(0)
        waitForSubstring("Offline region 1 was not found")
    }

    @Suppress("UNCHECKED_CAST")
    private fun managerRegionsFlow(manager: OfflineCacheManager): MutableStateFlow<List<OfflineRegionSummary>> {
        val field = OfflineCacheManager::class.java.getDeclaredField("_regions")
        field.isAccessible = true
        return field.get(manager) as MutableStateFlow<List<OfflineRegionSummary>>
    }

    private enum class NetworkState { OFFLINE, METERED_CELLULAR, UNMETERED_WIFI }

    @Suppress("DEPRECATION")
    private fun setNetworkState(state: NetworkState) {
        val context = RuntimeEnvironment.getApplication()
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val shadowCm = Shadows.shadowOf(cm)
        when (state) {
            NetworkState.OFFLINE -> {
                shadowCm.setDefaultNetworkActive(false)
                shadowCm.setActiveNetworkInfo(null)
            }
            NetworkState.METERED_CELLULAR -> {
                shadowCm.setDefaultNetworkActive(true)
                val info = ShadowNetworkInfo.newInstance(
                    NetworkInfo.DetailedState.CONNECTED,
                    ConnectivityManager.TYPE_MOBILE,
                    0,
                    true,
                    NetworkInfo.State.CONNECTED,
                )
                shadowCm.setActiveNetworkInfo(info)
            }
            NetworkState.UNMETERED_WIFI -> {
                shadowCm.setDefaultNetworkActive(true)
                val info = ShadowNetworkInfo.newInstance(
                    NetworkInfo.DetailedState.CONNECTED,
                    ConnectivityManager.TYPE_WIFI,
                    0,
                    true,
                    NetworkInfo.State.CONNECTED,
                )
                shadowCm.setActiveNetworkInfo(info)
            }
        }
    }

    private fun waitForText(text: String) {
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForSubstring(substring: String) {
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText(substring, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
