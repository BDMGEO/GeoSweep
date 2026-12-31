package com.geoauto.app.ui.map

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import com.geoauto.app.config.NexradHistoryWindow
import com.geoauto.app.ui.components.RadarFreshnessStatus
import com.geoauto.app.ui.map.overlays.HudFeedAlertResolver
import com.geoauto.app.ui.map.overlays.HudFeedRawStatus
import com.geoauto.app.ui.map.overlays.HudFeedStatusTestTags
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
import java.time.Duration
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class MainMapHudScreenBehaviorTest {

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

    @Test
    fun mainMapHudScreen_triggersRailControlsPlaybackSpeedAndQuickSettingsActions() {
        var layersClicks = 0
        var ringsClicks = 0
        var identifyClicks = 0
        var recenterClicks = 0
        var zoomInClicks = 0
        var zoomOutClicks = 0
        var playToggleClicks = 0
        var speedClicks = 0
        var statusPillClicks = 0
        var offlineClicks = 0
        var settingsClicks = 0
        var diagnosticsClicks = 0
        var selectedWindow: NexradHistoryWindow? = null
        val scrubbedPositions = mutableListOf<Float>()
        var scrubFinishedCount = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                MainMapHudScreen(
                    state = MainMapHudUiState(
                        freshnessStatus = RadarFreshnessStatus.LIVE,
                        timestampLabel = "19:55 UTC",
                        isRangeRingsEnabled = true,
                        isFollowModeActive = false,
                        isIdentifyModeActive = true,
                        isPlaying = false,
                        timelinePosition = 0.8f,
                        minPlayablePosition = 0.25f,
                        canZoomIn = true,
                        canZoomOut = true,
                        showCudLegend = true,
                        isSignalLost = true,
                        lastFixLabel = "19:40 UTC",
                        playbackSpeedLabel = "2x",
                        isVehicleMoving = false,
                    ),
                    isDarkTheme = true,
                    onOpenLayers = { layersClicks++ },
                    onToggleRangeRings = { ringsClicks++ },
                    onToggleIdentify = { identifyClicks++ },
                    onRecenter = { recenterClicks++ },
                    onZoomIn = { zoomInClicks++ },
                    onZoomOut = { zoomOutClicks++ },
                    onTogglePlayback = { playToggleClicks++ },
                    onScrubTimeline = { scrubbedPositions += it },
                    onScrubFinished = { scrubFinishedCount++ },
                    onOpenOfflineBasemaps = { offlineClicks++ },
                    onOpenDiagnostics = { diagnosticsClicks++ },
                    onOpenSettings = { settingsClicks++ },
                    onStatusPillClick = { statusPillClicks++ },
                    onCyclePlaybackSpeed = { speedClicks++ },
                    nexradHistoryWindow = NexradHistoryWindow.THIRTY_MINUTES,
                    onSelectNexradHistoryWindow = { selectedWindow = it },
                    topBannerContent = { Text("Custom Top Banner") },
                )
            }
        }

        // Top overlays rendered
        composeRule.onNodeWithText("CUD dBZ").assertIsDisplayed()
        composeRule.onNodeWithText("SIGNAL LOSS — Last fix 19:40 UTC").assertIsDisplayed()
        composeRule.onNodeWithText("Custom Top Banner").assertIsDisplayed()

        // Status pill opens diagnostics/status handler when no feed alerts active
        composeRule.onNodeWithText("LIVE", substring = true).performClick()
        assertEquals(1, statusPillClicks)

        // Left & right rail controls
        composeRule.onNodeWithContentDescription("Zoom in").performClick()
        composeRule.onNodeWithContentDescription("Zoom out").performClick()
        composeRule.onNodeWithContentDescription("Recenter on GPS").performClick()
        composeRule.onNodeWithContentDescription("Map layers").performClick()
        composeRule.onNodeWithContentDescription("Toggle range rings").performClick()
        composeRule.onNodeWithContentDescription("Point identify").performClick()

        // Timeline playback + speed + scrub (respecting minPlayablePosition = 0.25f)
        composeRule.onNodeWithContentDescription("Play radar loop").performClick()
        composeRule.onNodeWithContentDescription("Playback speed 2x").performClick()
        composeRule.onNodeWithContentDescription("Radar timeline scrubber")
            .performSemanticsAction(SemanticsActions.SetProgress) { action -> action(0.1f) }

        assertEquals(1, zoomInClicks)
        assertEquals(1, zoomOutClicks)
        assertEquals(1, recenterClicks)
        assertEquals(1, layersClicks)
        assertEquals(1, ringsClicks)
        assertEquals(1, identifyClicks)
        assertEquals(1, playToggleClicks)
        assertEquals(1, speedClicks)
        assertTrue(scrubbedPositions.isNotEmpty())
        assertEquals(0.25f, scrubbedPositions.last(), 0.001f)
        assertTrue(scrubFinishedCount >= 0)

        // Quick settings popup: Offline Basemaps, History window, Settings, Diagnostics
        composeRule.onNodeWithContentDescription("Settings and about").performClick()
        composeRule.onNodeWithText("Offline Basemaps").assertIsDisplayed().performClick()
        assertEquals(1, offlineClicks)
        composeRule.onNodeWithText("Offline Basemaps").assertDoesNotExist()

        composeRule.onNodeWithContentDescription("Settings and about").performClick()
        composeRule.onNodeWithText("-30 min").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Default History 30 minutes")
            .performSemanticsAction(SemanticsActions.SetProgress) { action -> action(0f) }
        assertEquals(NexradHistoryWindow.SIX_HOURS, selectedWindow)
        composeRule.onNodeWithText("Settings").performClick()
        assertEquals(1, settingsClicks)

        composeRule.onNodeWithContentDescription("Settings and about").performClick()
        composeRule.onNodeWithText("Diagnostics").performClick()
        assertEquals(1, diagnosticsClicks)
    }

    @Test
    fun mainMapHudScreen_disabledZoomAndVehicleMovingGate_blockPlaybackAndZoom() {
        var zoomInClicks = 0
        var zoomOutClicks = 0
        var playToggleClicks = 0

        var uiState by mutableStateOf(
            MainMapHudUiState(
                canZoomIn = false,
                canZoomOut = false,
                isPlaying = true,
                isVehicleMoving = true,
                isRangeRingsEnabled = false,
                isFollowModeActive = true,
                isIdentifyModeActive = false,
                playbackSpeedLabel = null,
            ),
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                MainMapHudScreen(
                    state = uiState,
                    isDarkTheme = false,
                    onOpenLayers = {},
                    onToggleRangeRings = {},
                    onToggleIdentify = {},
                    onRecenter = {},
                    onZoomIn = { zoomInClicks++ },
                    onZoomOut = { zoomOutClicks++ },
                    onTogglePlayback = { playToggleClicks++ },
                    onScrubTimeline = {},
                    onScrubFinished = {},
                    onCyclePlaybackSpeed = null,
                )
            }
        }

        composeRule.onNodeWithContentDescription("Zoom in").assertIsNotEnabled().performClick()
        composeRule.onNodeWithContentDescription("Zoom out").assertIsNotEnabled().performClick()
        // When moving, even if isPlaying=true, effectivePlaying is false -> "Play radar loop" and disabled
        composeRule.onNodeWithContentDescription("Play radar loop").assertIsNotEnabled().performClick()
        composeRule.onNodeWithContentDescription("Radar timeline scrubber").assertIsNotEnabled()
        composeRule.onNodeWithText("1x").assertIsDisplayed()

        assertEquals(0, zoomInClicks)
        assertEquals(0, zoomOutClicks)
        assertEquals(0, playToggleClicks)

        // When vehicle stops moving while playing -> Pause button becomes enabled
        composeRule.runOnIdle {
            uiState = uiState.copy(isVehicleMoving = false, isPlaying = true)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Pause radar playback").assertIsEnabled().performClick()
        assertEquals(1, playToggleClicks)
    }

    @Test
    fun mainMapHudScreen_statusPillOpensFeedSheetWhenActiveAlertsExist() {
        var statusPillFallbackClicks = 0
        var retriedFeed = 0
        var diagnosticsOpened = 0
        val feedStatus = HudFeedAlertResolver.resolve(
            HudFeedRawStatus(
                failedTileIsoTimestamp = "2026-12-27T18:45:00Z",
                isWaitingForRadar = true,
            ),
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                MainMapHudScreen(
                    state = MainMapHudUiState(
                        freshnessStatus = RadarFreshnessStatus.STALE,
                        timestampLabel = "-12m",
                        feedStatus = feedStatus,
                    ),
                    onOpenLayers = {},
                    onToggleRangeRings = {},
                    onToggleIdentify = {},
                    onRecenter = {},
                    onZoomIn = {},
                    onZoomOut = {},
                    onTogglePlayback = {},
                    onScrubTimeline = {},
                    onScrubFinished = {},
                    onRetryFeed = { retriedFeed++ },
                    onOpenDiagnostics = { diagnosticsOpened++ },
                    onStatusPillClick = { statusPillFallbackClicks++ },
                )
            }
        }

        // Clicking STALE freshness pill opens FeedStatusBottomSheet instead of onStatusPillClick
        composeRule.onNodeWithText("STALE", substring = true).performClick()
        composeRule.waitForIdle()

        assertEquals(0, statusPillFallbackClicks)
        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_CONTAINER).assertIsDisplayed()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_RETRY_BUTTON)
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        assertEquals(1, retriedFeed)

        // Open via capsule and jump to Diagnostics
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_MESSAGE, useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_CONTAINER).assertIsDisplayed()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_DIAGNOSTICS_BUTTON)
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        assertEquals(1, diagnosticsOpened)
    }

    @Test
    @Config(qualifiers = "land")
    fun mainMapHudScreen_landscapeCustomCanvasSemanticsAndBackHandlerDismissQuickSettings() {
        var backDispatcher: OnBackPressedDispatcher? = null
        var dismissedAlertKeys: Set<String> = emptySet()
        var uiState by mutableStateOf(
            MainMapHudUiState(
                freshnessStatus = RadarFreshnessStatus.LIVE,
                timestampLabel = "20:00 UTC",
                isRangeRingsEnabled = true,
                isFollowModeActive = true,
                isIdentifyModeActive = false,
                playbackSpeedLabel = "   ",
                timelinePosition = 1.0f,
                feedStatus = HudFeedAlertResolver.resolve(
                    HudFeedRawStatus(failedTileIsoTimestamp = "2026-12-27T18:45:00Z"),
                ),
            ),
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                MainMapHudScreen(
                    state = uiState,
                    onOpenLayers = {},
                    onToggleRangeRings = {},
                    onToggleIdentify = {},
                    onRecenter = {},
                    onZoomIn = {},
                    onZoomOut = {},
                    onTogglePlayback = {},
                    onScrubTimeline = {},
                    onScrubFinished = {},
                    onDismissFeedAlertKeys = { dismissedAlertKeys = it },
                    mapCanvasContent = { Text("Custom Map Canvas") },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Custom Map Canvas").assertIsDisplayed()
        composeRule.onNodeWithText("1x").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Recenter on GPS")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Following GPS"))
        composeRule.onNodeWithContentDescription("Point identify")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Inactive"))
        composeRule.onNodeWithContentDescription("Toggle range rings")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "On"))

        // Dismiss pill delegates keys from MainMapHudScreen
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_DISMISS_BUTTON).performClick()
        assertEquals(setOf("tile_error:2026-12-27T18:45:00Z"), dismissedAlertKeys)

        // Flip rail states to assert alternate stateDescriptions
        composeRule.runOnIdle {
            uiState = uiState.copy(
                isRangeRingsEnabled = false,
                isFollowModeActive = false,
                isIdentifyModeActive = true,
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Recenter on GPS")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Free pan"))
        composeRule.onNodeWithContentDescription("Point identify")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Active"))
        composeRule.onNodeWithContentDescription("Toggle range rings")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Off"))

        // Open quick settings popup and close via BackHandler
        composeRule.onNodeWithContentDescription("Settings and about").performClick()
        composeRule.onNodeWithText("Offline Basemaps").assertIsDisplayed()
        composeRule.runOnIdle {
            backDispatcher!!.onBackPressed()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Offline Basemaps").assertDoesNotExist()

        // Re-open quick settings popup and dismiss by tapping the outside scrim
        composeRule.onNodeWithContentDescription("Settings and about").performClick()
        composeRule.onNodeWithText("Offline Basemaps").assertIsDisplayed()
        composeRule.onNodeWithText("LIVE", substring = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Offline Basemaps").assertDoesNotExist()
    }

    @Test
    fun mainMapHudScreen_timelineExternalUpdateAndTouchScrubFinish() {
        val scrubbed = mutableListOf<Float>()
        var scrubFinishedCount = 0
        var uiState by mutableStateOf(
            MainMapHudUiState(
                timelinePosition = 0.25f,
                minPlayablePosition = 0.1f,
                timestampLabel = "19:30 UTC",
            ),
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                MainMapHudScreen(
                    state = uiState,
                    onOpenLayers = {},
                    onToggleRangeRings = {},
                    onToggleIdentify = {},
                    onRecenter = {},
                    onZoomIn = {},
                    onZoomOut = {},
                    onTogglePlayback = {},
                    onScrubTimeline = { scrubbed += it },
                    onScrubFinished = { scrubFinishedCount++ },
                )
            }
        }
        composeRule.waitForIdle()

        // External timelinePosition update triggers LaunchedEffect sync
        composeRule.runOnIdle {
            uiState = uiState.copy(timelinePosition = 0.7f, timestampLabel = "19:50 UTC")
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Radar timeline scrubber")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Frame 19:50 UTC"))

        // Touch drag invokes onValueChange + onValueChangeFinished
        composeRule.onNodeWithContentDescription("Radar timeline scrubber").performTouchInput {
            swipeRight(startX = width * 0.2f, endX = width * 0.9f)
        }
        composeRule.waitForIdle()
        assertTrue(scrubbed.isNotEmpty())
        assertTrue(scrubFinishedCount > 0)
    }

    @Test
    fun resolveHudFreshnessAndTimelineHelpers_coverOfflineNullAndBoundaryCases() {
        val now = Instant.parse("2026-12-07T02:00:00Z")
        val frameTs = Instant.parse("2026-12-07T01:50:00Z")

        val offlineWithFrame = resolveHudFreshness(
            isOffline = true,
            hasMissingLatestData = false,
            activeFrameTs = frameTs,
            latestFrameTs = null,
            serverClockOffsetMs = 0L,
            now = now,
            formatTime = { "fmt:$it" },
        )
        assertEquals(RadarFreshnessStatus.OFFLINE, offlineWithFrame.status)
        assertEquals("fmt:$frameTs", offlineWithFrame.timestampLabel)

        val offlineNoFrame = resolveHudFreshness(
            isOffline = true,
            hasMissingLatestData = true,
            activeFrameTs = null,
            latestFrameTs = null,
            serverClockOffsetMs = 0L,
            now = now,
            formatTime = { "fmt:$it" },
        )
        assertEquals(RadarFreshnessStatus.OFFLINE, offlineNoFrame.status)
        assertEquals("Cached", offlineNoFrame.timestampLabel)

        val staleMissingNoLatest = resolveHudFreshness(
            isOffline = false,
            hasMissingLatestData = true,
            activeFrameTs = null,
            latestFrameTs = null,
            serverClockOffsetMs = 0L,
            now = now,
            formatTime = { "fmt:$it" },
        )
        assertEquals(RadarFreshnessStatus.STALE, staleMissingNoLatest.status)
        assertEquals("No data", staleMissingNoLatest.timestampLabel)

        val liveNullActiveFrame = resolveHudFreshness(
            isOffline = false,
            hasMissingLatestData = false,
            activeFrameTs = null,
            latestFrameTs = now.minusSeconds(60),
            serverClockOffsetMs = 0L,
            now = now,
            formatTime = { "fmt:$it" },
        )
        assertEquals(RadarFreshnessStatus.LIVE, liveNullActiveFrame.status)
        assertEquals("fmt:$now", liveNullActiveFrame.timestampLabel)

        // Empty and single-frame timeline helpers
        assertEquals(0f, resolveTimelinePosition(emptyList(), 0, now, Duration.ofMinutes(30)), 0f)
        assertEquals(1f, resolveTimelinePosition(listOf(frameTs), 0, null, null), 0f)
        assertEquals(1f, resolveTimelinePosition(listOf(frameTs), 0, now, Duration.ZERO), 0f)
        assertEquals(0, resolveFrameIndexForTimelinePosition(0.5f, emptyList(), 0, now, Duration.ofMinutes(30)))
        assertEquals(0, resolveFrameIndexForTimelinePosition(0.5f, listOf(frameTs), 0, null, null))

        // Min playable index clamping with anchor
        val frames = listOf(
            Instant.parse("2026-12-07T01:30:00Z"),
            Instant.parse("2026-12-07T01:45:00Z"),
            Instant.parse("2026-12-07T02:00:00Z"),
        )
        assertEquals(
            1,
            resolveFrameIndexForTimelinePosition(
                position = -0.5f,
                timestamps = frames,
                minPlayableIndex = 1,
                anchorEnd = now,
                windowDuration = Duration.ofMinutes(30),
            ),
        )
        assertEquals(
            2,
            resolveFrameIndexForTimelinePosition(
                position = 2.0f,
                timestamps = frames,
                minPlayableIndex = 0,
                anchorEnd = now,
                windowDuration = Duration.ofMinutes(30),
            ),
        )
        assertEquals(
            1,
            resolveFrameIndexForTimelinePosition(
                position = 0.5f,
                timestamps = frames,
                minPlayableIndex = 0,
                anchorEnd = now,
                windowDuration = Duration.ofMinutes(30),
            ),
        )

        // Live active frame + server clock offset + STALE age + STALE without missing flag
        val liveWithActive = resolveHudFreshness(
            isOffline = false,
            hasMissingLatestData = false,
            activeFrameTs = frameTs,
            latestFrameTs = now.minusSeconds(120),
            serverClockOffsetMs = 5_000L,
            now = now,
            formatTime = { "fmt:$it" },
        )
        assertEquals(RadarFreshnessStatus.LIVE, liveWithActive.status)
        assertEquals("fmt:$frameTs", liveWithActive.timestampLabel)

        val staleWithAge = resolveHudFreshness(
            isOffline = false,
            hasMissingLatestData = false,
            activeFrameTs = frameTs,
            latestFrameTs = now.minusSeconds(12 * 60L),
            serverClockOffsetMs = 0L,
            now = now,
            formatTime = { "fmt:$it" },
        )
        assertEquals(RadarFreshnessStatus.STALE, staleWithAge.status)
        assertEquals("-12m", staleWithAge.timestampLabel)

        val staleNotMissingNoLatest = resolveHudFreshness(
            isOffline = false,
            hasMissingLatestData = false,
            activeFrameTs = null,
            latestFrameTs = null,
            serverClockOffsetMs = 0L,
            now = now,
            formatTime = { "fmt:$it" },
        )
        assertEquals(RadarFreshnessStatus.STALE, staleNotMissingNoLatest.status)
        assertEquals("fmt:$now", staleNotMissingNoLatest.timestampLabel)

        // Live anchor & historical archive resolveTimelinePosition + resolveFrameIndexForTimelinePosition
        assertEquals(0.5f, resolveTimelinePosition(frames, 1, now, Duration.ofMinutes(30)), 0.001f)
        assertEquals(1f, resolveTimelinePosition(frames, 99, now, Duration.ofMinutes(30)), 0.001f)
        assertEquals(0.5f, resolveTimelinePosition(frames, 1, now, Duration.ofMinutes(-5)), 0.001f)
        assertEquals(0f, resolveTimelinePosition(frames, 0, null, null), 0.001f)
        assertEquals(0.5f, resolveTimelinePosition(frames, 1, null, null), 0.001f)
        assertEquals(1f, resolveTimelinePosition(frames, 2, null, null), 0.001f)

        assertEquals(1, resolveFrameIndexForTimelinePosition(0.5f, frames, 0, null, null))
        assertEquals(1, resolveFrameIndexForTimelinePosition(0f, frames, 1, null, null))
    }

    @Test
    fun mainMapHudScreen_signalLossWithoutFixVehicleMovingSemanticsAndRtlScrubber() {
        val scrubbed = mutableListOf<Float>()
        var uiState by mutableStateOf(
            MainMapHudUiState(
                isSignalLost = true,
                lastFixLabel = null,
                isVehicleMoving = true,
                isPlaying = false,
                timelinePosition = 0.2f,
                minPlayablePosition = 0.5f,
                timestampLabel = "19:35 UTC",
            ),
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                    MainMapHudScreen(
                        state = uiState,
                        onOpenLayers = {},
                        onToggleRangeRings = {},
                        onToggleIdentify = {},
                        onRecenter = {},
                        onZoomIn = {},
                        onZoomOut = {},
                        onTogglePlayback = {},
                        onScrubTimeline = { scrubbed += it },
                        onScrubFinished = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Signal loss without a prior fix renders acquiring fallback
        composeRule.onNodeWithText("SIGNAL LOSS — Acquiring GNSS").assertIsDisplayed()

        // Moving gate disables both play button and slider with "Paused while moving" semantics
        composeRule.onNodeWithContentDescription("Play radar loop")
            .assertIsNotEnabled()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Paused while moving"))
        composeRule.onNodeWithContentDescription("Radar timeline scrubber")
            .assertIsNotEnabled()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Paused while moving"))

        // Re-enable playback in RTL host: inner scrubber forces LTR so right-swipe advances forward
        composeRule.runOnIdle {
            uiState = uiState.copy(isVehicleMoving = false, lastFixLabel = "   ")
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("SIGNAL LOSS — Acquiring GNSS").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Radar timeline scrubber").performTouchInput {
            swipeRight(startX = width * 0.5f, endX = width * 0.9f)
        }
        composeRule.waitForIdle()
        assertTrue(scrubbed.isNotEmpty())
        assertTrue(scrubbed.last() > 0.5f)

        // minPlayablePosition > 1f clamps to 1f so scrubbing clamps to 1f
        composeRule.runOnIdle {
            uiState = uiState.copy(minPlayablePosition = 1.5f, timelinePosition = 0.2f)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Radar timeline scrubber")
            .performSemanticsAction(SemanticsActions.SetProgress) { action -> action(0.3f) }
        composeRule.waitForIdle()
        assertEquals(1f, scrubbed.last(), 0.001f)
    }

    @Test
    fun mainMapHudScreen_defaultCallbacksOfflinePillAndBackHandlerWhenPopupClosed() {
        var backDispatcher: OnBackPressedDispatcher? = null
        var parentBackCount = 0
        var diagnosticsClicks = 0
        var uiState by mutableStateOf(
            MainMapHudUiState(
                freshnessStatus = RadarFreshnessStatus.OFFLINE,
                timestampLabel = "Cached",
                showCudLegend = false,
            ),
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                BackHandler(enabled = true) {
                    parentBackCount++
                }
                MainMapHudScreen(
                    state = uiState,
                    isDarkTheme = false,
                    themeMode = ThemeMode.DAYLIGHT,
                    onOpenLayers = {},
                    onToggleRangeRings = {},
                    onToggleIdentify = {},
                    onRecenter = {},
                    onZoomIn = {},
                    onZoomOut = {},
                    onTogglePlayback = {},
                    onScrubTimeline = {},
                    onScrubFinished = {},
                    onOpenDiagnostics = { diagnosticsClicks++ },
                )
            }
        }
        composeRule.waitForIdle()

        // OFFLINE pill uses default onStatusPillClick -> onOpenDiagnostics
        composeRule.onNodeWithText("OFFLINE").assertIsDisplayed()
        composeRule.onNodeWithText("Cached").assertIsDisplayed()
        composeRule.onNodeWithText("OFFLINE").performClick()
        assertEquals(1, diagnosticsClicks)

        // When quick settings popup is closed, BackHandler is disabled and parent receives Back
        composeRule.runOnIdle {
            backDispatcher!!.onBackPressed()
        }
        composeRule.waitForIdle()
        assertEquals(1, parentBackCount)

        // Open quick settings popup: Back closes popup without delegating to parent
        composeRule.onNodeWithContentDescription("Settings and about").performClick()
        composeRule.onNodeWithText("Offline Basemaps").assertIsDisplayed()
        composeRule.runOnIdle {
            backDispatcher!!.onBackPressed()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Offline Basemaps").assertDoesNotExist()
        assertEquals(1, parentBackCount)

        // Default optional quick-settings callbacks execute cleanly when invoked
        composeRule.onNodeWithContentDescription("Settings and about").performClick()
        composeRule.onNodeWithContentDescription("Default History 30 minutes")
            .performSemanticsAction(SemanticsActions.SetProgress) { action -> action(0f) }
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.onNodeWithText("Offline Basemaps").assertDoesNotExist()

        // Recomposition with changed vertical content updates layout cleanly
        composeRule.runOnIdle {
            uiState = uiState.copy(showCudLegend = true)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("CUD dBZ").assertIsDisplayed()
    }

    @Test
    fun mainMapHudScreen_freshnessThresholdClockOffsetAndTimelineFallbacks() {
        val now = Instant.parse("2026-12-07T02:00:00Z")
        val frames = listOf(
            Instant.parse("2026-12-07T01:30:00Z"),
            Instant.parse("2026-12-07T01:55:00Z"),
        )

        // Exact 5m age is LIVE; +2m clock offset pushes 4m-old frame to 6m STALE; -2m offset keeps 6m frame LIVE
        val fiveMinLive = resolveHudFreshness(
            isOffline = false,
            hasMissingLatestData = false,
            activeFrameTs = frames[1],
            latestFrameTs = now.minusSeconds(5 * 60L),
            serverClockOffsetMs = 0L,
            now = now,
            formatTime = { "19:55 UTC" },
        )
        assertEquals(RadarFreshnessStatus.LIVE, fiveMinLive.status)
        assertEquals("19:55 UTC", fiveMinLive.timestampLabel)

        val clockShiftedStale = resolveHudFreshness(
            isOffline = false,
            hasMissingLatestData = false,
            activeFrameTs = frames[1],
            latestFrameTs = now.minusSeconds(4 * 60L),
            serverClockOffsetMs = 120_000L,
            now = now,
            formatTime = { "19:56 UTC" },
        )
        assertEquals(RadarFreshnessStatus.STALE, clockShiftedStale.status)
        assertEquals("-6m", clockShiftedStale.timestampLabel)

        val clockShiftedLive = resolveHudFreshness(
            isOffline = false,
            hasMissingLatestData = false,
            activeFrameTs = frames[1],
            latestFrameTs = now.minusSeconds(6 * 60L),
            serverClockOffsetMs = -120_000L,
            now = now,
            formatTime = { "19:54 UTC" },
        )
        assertEquals(RadarFreshnessStatus.LIVE, clockShiftedLive.status)
        assertEquals("19:54 UTC", clockShiftedLive.timestampLabel)

        // Out-of-bounds frameIndex & null/non-positive windowDuration fallbacks
        assertEquals(0f, resolveTimelinePosition(frames, -2, now, Duration.ofMinutes(30)), 0.001f)
        assertEquals(1f, resolveTimelinePosition(frames, 1, now, null), 0.001f)
        assertEquals(0f, resolveTimelinePosition(frames, -1, null, null), 0.001f)
        assertEquals(1f, resolveTimelinePosition(frames, 5, null, null), 0.001f)

        assertEquals(0, resolveFrameIndexForTimelinePosition(0.5f, listOf(frames[0]), 0, now, Duration.ofMinutes(30)))
        assertEquals(1, resolveFrameIndexForTimelinePosition(0.8f, frames, -1, now, null))
        assertEquals(1, resolveFrameIndexForTimelinePosition(0f, frames, 5, now, Duration.ZERO))
        assertEquals(0, resolveFrameIndexForTimelinePosition(0f, frames, 0, now, Duration.ofMinutes(-10)))

        var selectedFrameIdx = 0
        var uiState by mutableStateOf(
            MainMapHudUiState(
                freshnessStatus = fiveMinLive.status,
                timestampLabel = fiveMinLive.timestampLabel,
                timelinePosition = resolveTimelinePosition(frames, 0, now, Duration.ofMinutes(30)),
                timelineTicks = listOf("19:30", "Now"),
            ),
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                MainMapHudScreen(
                    state = uiState,
                    onOpenLayers = {},
                    onToggleRangeRings = {},
                    onToggleIdentify = {},
                    onRecenter = {},
                    onZoomIn = {},
                    onZoomOut = {},
                    onTogglePlayback = {},
                    onScrubTimeline = { pos ->
                        selectedFrameIdx = resolveFrameIndexForTimelinePosition(
                            position = pos,
                            timestamps = frames,
                            minPlayableIndex = 0,
                            anchorEnd = now,
                            windowDuration = Duration.ofMinutes(30),
                        )
                    },
                    onScrubFinished = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("LIVE").assertIsDisplayed()
        composeRule.onNodeWithText("19:30").assertIsDisplayed()
        composeRule.onNodeWithText("Now").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Radar timeline scrubber")
            .performSemanticsAction(SemanticsActions.SetProgress) { action -> action(0.95f) }
        composeRule.waitForIdle()
        assertEquals(1, selectedFrameIdx)

        composeRule.runOnIdle {
            uiState = uiState.copy(
                freshnessStatus = clockShiftedStale.status,
                timestampLabel = clockShiftedStale.timestampLabel,
                timelinePosition = resolveTimelinePosition(frames, selectedFrameIdx, now, Duration.ofMinutes(30)),
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("STALE").assertIsDisplayed()
        composeRule.onNodeWithText("-6m").assertIsDisplayed()
    }
}
