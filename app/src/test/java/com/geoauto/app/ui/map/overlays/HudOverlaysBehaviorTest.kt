package com.geoauto.app.ui.map.overlays

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class HudOverlaysBehaviorTest {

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
    fun alertModels_coverAllTiersKeysSubtitlesAndResolvedEdgeCases() {
        assertFalse(HudFeedRawStatus().isRateLimited)
        assertFalse(HudFeedRawStatus(rateLimitRemainingSeconds = 0).isRateLimited)
        assertFalse(HudFeedRawStatus(rateLimitRemainingSeconds = -5).isRateLimited)
        assertTrue(HudFeedRawStatus(rateLimitRemainingSeconds = 12).isRateLimited)

        val rateLimitNoWindow = HudFeedAlert.RateLimited(retrySeconds = 30, windowId = null)
        assertEquals("rate_limit:active", rateLimitNoWindow.dismissKey)
        assertEquals(HudAlertType.RATE_LIMITED, rateLimitNoWindow.type)
        assertEquals(HudAlertSeverity.ERROR, rateLimitNoWindow.severity)
        assertEquals("Rate limited · 30s", rateLimitNoWindow.textForTier(SingleLineTextTier.FULL))
        assertEquals("429 · 30s", rateLimitNoWindow.textForTier(SingleLineTextTier.COMPACT))
        assertEquals("429 · 30s", rateLimitNoWindow.textForTier(SingleLineTextTier.ULTRA_COMPACT))
        assertEquals("Rate Limited (HTTP 429)", rateLimitNoWindow.sheetTitle)
        assertEquals("Retrying automatically in 30s", rateLimitNoWindow.sheetSubtitle)

        val rateLimitWithWindow = HudFeedAlert.RateLimited(retrySeconds = 15, windowId = 77L)
        assertEquals("rate_limit:77", rateLimitWithWindow.dismissKey)

        val tileWithReason = HudFeedAlert.TileUnavailable(
            rawIsoTimestamp = "2026-12-27T18:45:00Z",
            shortUtcLabel = "18:45Z",
            reason = "HTTP 503",
        )
        assertEquals("tile_error:2026-12-27T18:45:00Z", tileWithReason.dismissKey)
        assertEquals("Frame 18:45Z failed", tileWithReason.textForTier(SingleLineTextTier.FULL))
        assertEquals("Tile failed", tileWithReason.textForTier(SingleLineTextTier.COMPACT))
        assertEquals("Tile err", tileWithReason.textForTier(SingleLineTextTier.ULTRA_COMPACT))
        assertEquals("2026-12-27T18:45:00Z · HTTP 503", tileWithReason.sheetSubtitle)

        val tileNoLabelNoIso = HudFeedAlert.TileUnavailable(
            rawIsoTimestamp = "",
            shortUtcLabel = null,
            reason = null,
        )
        assertEquals("Tile frame failed", tileNoLabelNoIso.fullText)
        assertEquals("Radar tile frame could not be loaded", tileNoLabelNoIso.sheetSubtitle)

        val waiting = HudFeedAlert.WaitingForRadar
        assertEquals(HudAlertType.WAITING_FOR_RADAR, waiting.type)
        assertEquals(HudAlertSeverity.WARNING, waiting.severity)
        assertEquals("waiting_for_radar", waiting.dismissKey)
        assertEquals("Waiting for radar…", waiting.textForTier(SingleLineTextTier.FULL))
        assertEquals("Loading radar…", waiting.textForTier(SingleLineTextTier.COMPACT))
        assertEquals("Loading…", waiting.textForTier(SingleLineTextTier.ULTRA_COMPACT))
        assertEquals("Waiting for Radar", waiting.sheetTitle)
        assertEquals("No active radar frames loaded", waiting.sheetSubtitle)

        val emptyResolved = ResolvedHudFeedStatus(
            topPillAlert = null,
            suppressedCount = 0,
            allActiveAlerts = emptyList(),
            activeRateLimitSeconds = null,
        )
        assertFalse(emptyResolved.hasAnyActiveAlert)
        assertTrue(emptyResolved.canRetryInSheet)
        assertEquals(emptySet<String>(), emptyResolved.keysToDismissOnPillClose())

        val zeroCooldown = emptyResolved.copy(activeRateLimitSeconds = 0)
        assertTrue(zeroCooldown.canRetryInSheet)
        assertFalse(emptyResolved.copy(activeRateLimitSeconds = 5).canRetryInSheet)

        assertEquals(HudFeedPillPalette.nightHud(), HudFeedPillPalette.forTheme(true))
        assertEquals(HudFeedPillPalette.daylight(), HudFeedPillPalette.forTheme(false))
    }

    @Test
    @Config(qualifiers = "w480dp-h800dp")
    fun singleLineFeedStatusPill_rateLimitedNight_rendersBadgeDismissAndOpenDetails() {
        var opened = 0
        var retried = 0
        var dismissed = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Box(modifier = Modifier.width(420.dp)) {
                    SingleLineFeedStatusPill(
                        alert = HudFeedAlert.RateLimited(retrySeconds = 54, windowId = 9L),
                        suppressedCount = 2,
                        isDarkTheme = true,
                        onOpenDetails = { opened++ },
                        onRetry = { retried++ },
                        onDismiss = { dismissed++ },
                    )
                }
            }
        }

        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_CONTAINER).assertIsDisplayed()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_MESSAGE, useUnmergedTree = true)
            .assertTextEquals("Rate limited · 54s")
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_BADGE, useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("+2", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_RETRY_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_DISMISS_BUTTON).assertIsDisplayed()

        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_MESSAGE, useUnmergedTree = true).performClick()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_DISMISS_BUTTON).performClick()

        assertEquals(1, opened)
        assertEquals(0, retried)
        assertEquals(1, dismissed)
    }

    @Test
    fun singleLineFeedStatusPill_tileUnavailableDaylight_triggersRetryDismissAndDetails() {
        var opened = 0
        var retried = 0
        var dismissed = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                Box(modifier = Modifier.width(420.dp)) {
                    SingleLineFeedStatusPill(
                        alert = HudFeedAlert.TileUnavailable(
                            rawIsoTimestamp = "2026-12-27T18:45:00Z",
                            shortUtcLabel = "18:45Z",
                        ),
                        suppressedCount = 1,
                        isDarkTheme = false,
                        onOpenDetails = { opened++ },
                        onRetry = { retried++ },
                        onDismiss = { dismissed++ },
                    )
                }
            }
        }

        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_RETRY_BUTTON).assertIsDisplayed().performClick()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_DISMISS_BUTTON).assertIsDisplayed().performClick()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_MESSAGE, useUnmergedTree = true).performClick()

        assertEquals(1, opened)
        assertEquals(1, retried)
        assertEquals(1, dismissed)
    }

    @Test
    fun singleLineFeedStatusPill_waitingAndDynamicTransition_keepsSingleLineAt320dpAnd2xFont() {
        var currentAlert by mutableStateOf<HudFeedAlert>(HudFeedAlert.WaitingForRadar)
        var lastLayout: TextLayoutResult? = null

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 2.0f)) {
                    Box(modifier = Modifier.width(320.dp)) {
                        SingleLineFeedStatusPill(
                            alert = currentAlert,
                            suppressedCount = if (currentAlert is HudFeedAlert.WaitingForRadar) 0 else 1,
                            isDarkTheme = true,
                            onOpenDetails = {},
                            onRetry = {},
                            onDismiss = {},
                            onMessageTextLayout = { lastLayout = it },
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        // WaitingForRadar has no badge, retry, or dismiss buttons
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_BADGE, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_RETRY_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_DISMISS_BUTTON).assertDoesNotExist()
        assertNotNull(lastLayout)
        assertEquals(1, lastLayout!!.lineCount)

        // Transition to TileUnavailable at 320dp with 2.0x font scale -> ULTRA_COMPACT copy ("Tile err")
        composeRule.runOnIdle {
            currentAlert = HudFeedAlert.TileUnavailable(
                rawIsoTimestamp = "2026-12-27T18:45:00Z",
                shortUtcLabel = "18:45Z",
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_MESSAGE, useUnmergedTree = true)
            .assertTextEquals("Tile err")
        assertEquals(1, lastLayout!!.lineCount)
    }

    @Test
    fun mapHudEdgeStateOverlays_renderSignalLossAndCudDbzLegend() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                SignalLossChip(lastFixLabel = "19:20 UTC")
            }
        }
        composeRule.onNodeWithText("SIGNAL LOSS — Last fix 19:20 UTC").assertIsDisplayed()
    }

    @Test
    fun mapHudEdgeStateOverlays_signalLossBlankLabelAndCudLegendDaylight() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                androidx.compose.foundation.layout.Column {
                    SignalLossChip(lastFixLabel = "   ")
                    CudDbzLegendCard()
                }
            }
        }

        composeRule.onNodeWithText("SIGNAL LOSS — Acquiring GNSS").assertIsDisplayed()
        composeRule.onNodeWithText("CUD dBZ").assertIsDisplayed()
        for (tick in listOf("5", "20", "35", "50", "65", "75 dBZ")) {
            composeRule.onNodeWithText(tick).assertIsDisplayed()
        }
    }

    @Test
    fun feedStatusBottomSheetContent_healthyState_enablesRetryDiagnosticsAndClose() {
        var retried = 0
        var diagnostics = 0
        var dismissed = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                FeedStatusBottomSheetContent(
                    status = ResolvedHudFeedStatus(
                        topPillAlert = null,
                        suppressedCount = 0,
                        allActiveAlerts = emptyList(),
                        activeRateLimitSeconds = null,
                    ),
                    palette = HudFeedPillPalette.nightHud(),
                    onRetryNow = { retried++ },
                    onOpenDiagnostics = { diagnostics++ },
                    onDismiss = { dismissed++ },
                )
            }
        }

        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_CONTAINER).assertIsDisplayed()
        composeRule.onNodeWithText("Feed Status").assertIsDisplayed()
        composeRule.onNodeWithText("All Feeds Healthy").assertIsDisplayed()
        composeRule.onNodeWithText("Retry Now").assertIsDisplayed()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_RETRY_BUTTON)
            .assertIsEnabled()
            .performClick()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_DIAGNOSTICS_BUTTON)
            .assertIsEnabled()
            .performClick()
        composeRule.onNodeWithContentDescription("Close feed status").performClick()

        assertEquals(1, retried)
        assertEquals(1, diagnostics)
        assertEquals(1, dismissed)
    }

    @Test
    fun feedStatusBottomSheetContent_rateLimitedState_showsAllAlertsAndDisablesRetry() {
        var retried = 0
        var diagnostics = 0
        val resolved = HudFeedAlertResolver.resolve(
            HudFeedRawStatus(
                rateLimitRemainingSeconds = 42,
                rateLimitWindowId = 3L,
                failedTileIsoTimestamp = "2026-12-27T18:45:00Z",
                failedTileReason = "HTTP 503",
                isWaitingForRadar = true,
            ),
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                FeedStatusBottomSheetContent(
                    status = resolved,
                    palette = HudFeedPillPalette.daylight(),
                    onRetryNow = { retried++ },
                    onOpenDiagnostics = { diagnostics++ },
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithText("Rate Limited (HTTP 429)").assertIsDisplayed()
        composeRule.onNodeWithText("Retrying automatically in 42s").assertIsDisplayed()
        composeRule.onNodeWithText("Tile Frame Unavailable").assertIsDisplayed()
        composeRule.onNodeWithText("2026-12-27T18:45:00Z · HTTP 503").assertIsDisplayed()
        composeRule.onNodeWithText("Waiting for Radar").assertIsDisplayed()
        composeRule.onNodeWithText("No active radar frames loaded").assertIsDisplayed()
        composeRule.onNodeWithText("Retry (42s)").assertIsDisplayed()

        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_RETRY_BUTTON)
            .assertIsNotEnabled()
            .performClick()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_DIAGNOSTICS_BUTTON)
            .assertIsEnabled()
            .performClick()

        assertEquals(0, retried)
        assertEquals(1, diagnostics)
    }

    @Test
    fun hudFeedStatusHost_coordinatesPillDismissSheetOpenRetryAndDiagnostics() {
        val sheetState = HudFeedStatusSheetState(initialOpen = false)
        assertFalse(sheetState.isSheetOpen)

        val resolved = HudFeedAlertResolver.resolve(
            HudFeedRawStatus(
                failedTileIsoTimestamp = "2026-12-27T18:45:00Z",
                isWaitingForRadar = true,
            ),
        )
        var retried = 0
        var diagnostics = 0
        var dismissedKeys: Set<String> = emptySet()

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Box(modifier = Modifier.width(420.dp)) {
                    HudFeedStatusHost(
                        resolvedStatus = resolved,
                        isDarkTheme = true,
                        sheetState = sheetState,
                        dismissBehavior = HudDismissBehavior.DISMISS_CURRENT_INCIDENT,
                        onRetryNow = { retried++ },
                        onDismissKeys = { dismissedKeys = it },
                        onOpenDiagnostics = { diagnostics++ },
                    )
                }
            }
        }

        // Dismiss pill collects all active incident keys
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_DISMISS_BUTTON).performClick()
        assertEquals(
            setOf("tile_error:2026-12-27T18:45:00Z", "waiting_for_radar"),
            dismissedKeys,
        )

        // Retry directly from pill
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_RETRY_BUTTON).performClick()
        assertEquals(1, retried)

        // Tap pill -> opens modal bottom sheet
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_MESSAGE, useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertTrue(sheetState.isSheetOpen)
        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_CONTAINER).assertIsDisplayed()

        // Tap Retry Now in sheet -> closes sheet and invokes onRetryNow
        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_RETRY_BUTTON)
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        assertFalse(sheetState.isSheetOpen)
        assertEquals(2, retried)

        // Re-open sheet -> tap Diagnostics -> closes sheet and invokes onOpenDiagnostics
        composeRule.runOnIdle { sheetState.openSheet() }
        composeRule.waitForIdle()
        assertTrue(sheetState.isSheetOpen)
        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_CONTAINER).assertIsDisplayed()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_DIAGNOSTICS_BUTTON)
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        assertFalse(sheetState.isSheetOpen)
        assertEquals(1, diagnostics)

        // Re-open sheet -> tap Close -> closes sheet
        composeRule.runOnIdle { sheetState.openSheet() }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Close feed status")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        assertFalse(sheetState.isSheetOpen)
    }

    @Test
    fun hudFeedStatusHost_noTopPillAlert_hidesCapsuleAndSupportsDismissSingleAlert() {
        val emptyStatus = HudFeedAlertResolver.resolve(HudFeedRawStatus())
        var status by mutableStateOf(emptyStatus)
        var dismissedKeys: Set<String> = emptySet()

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Box(modifier = Modifier.width(420.dp)) {
                    HudFeedStatusHost(
                        resolvedStatus = status,
                        isDarkTheme = true,
                        dismissBehavior = HudDismissBehavior.DISMISS_SINGLE_ALERT,
                        onRetryNow = {},
                        onDismissKeys = { dismissedKeys = it },
                        onOpenDiagnostics = {},
                    )
                }
            }
        }
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_CONTAINER).assertDoesNotExist()

        composeRule.runOnIdle {
            status = HudFeedAlertResolver.resolve(
                HudFeedRawStatus(
                    rateLimitRemainingSeconds = 20,
                    rateLimitWindowId = 5L,
                    failedTileIsoTimestamp = "2026-12-27T18:45:00Z",
                ),
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_DISMISS_BUTTON).performClick()
        assertEquals(setOf("rate_limit:5"), dismissedKeys)
    }

    @Test
    fun singleLineFeedStatusPill_default320dpTiersAndFontScaling_coverCompactUltraCompactAndFull() {
        var alert by mutableStateOf<HudFeedAlert>(
            HudFeedAlert.RateLimited(retrySeconds = 54, windowId = 9L),
        )
        var suppressedCount by mutableStateOf(2)
        var fontScale by mutableStateOf(1.0f)
        var clearance by mutableStateOf(68.dp)
        var opened = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = fontScale)) {
                    SingleLineFeedStatusPill(
                        alert = alert,
                        suppressedCount = suppressedCount,
                        isDarkTheme = true,
                        sideRailClearance = clearance,
                        onOpenDetails = { opened++ },
                        onRetry = {},
                        onDismiss = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Default 320dp width with 68dp clearance -> 184dp corridor -> COMPACT ("429 · 54s")
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_MESSAGE, useUnmergedTree = true)
            .assertTextEquals("429 · 54s")
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_CONTAINER)
            .assertContentDescriptionEquals("Rate limited · 54s, plus 2 more active alerts. Tap for feed status.")

        // WaitingForRadar at 1.0f -> FULL ("Waiting for radar…") and clickable to open details
        composeRule.runOnIdle {
            alert = HudFeedAlert.WaitingForRadar
            suppressedCount = 0
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_MESSAGE, useUnmergedTree = true)
            .assertTextEquals("Waiting for radar…")
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_CONTAINER)
            .assertContentDescriptionEquals("Waiting for radar…. Tap for feed status.")
            .performClick()
        assertEquals(1, opened)

        // WaitingForRadar at 1.5f fontScale -> COMPACT ("Loading radar…")
        composeRule.runOnIdle { fontScale = 1.5f }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_MESSAGE, useUnmergedTree = true)
            .assertTextEquals("Loading radar…")

        // WaitingForRadar at 2.0f fontScale -> ULTRA_COMPACT ("Loading…")
        composeRule.runOnIdle { fontScale = 2.0f }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_MESSAGE, useUnmergedTree = true)
            .assertTextEquals("Loading…")

        // TileUnavailable with 60dp clearance & 1.0f fontScale -> 200dp corridor, no badge -> COMPACT ("Tile failed")
        composeRule.runOnIdle {
            fontScale = 1.0f
            clearance = 60.dp
            alert = HudFeedAlert.TileUnavailable(
                rawIsoTimestamp = "2026-12-27T18:45:00Z",
                shortUtcLabel = "18:45Z",
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_MESSAGE, useUnmergedTree = true)
            .assertTextEquals("Tile failed")

        // TileUnavailable with 0dp clearance & 0.85f fontScale -> FULL ("Frame 18:45Z failed")
        composeRule.runOnIdle {
            fontScale = 0.85f
            clearance = 0.dp
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_MESSAGE, useUnmergedTree = true)
            .assertTextEquals("Frame 18:45Z failed")

        // TileUnavailable without shortUtcLabel at full width -> "Tile frame failed"
        composeRule.runOnIdle {
            alert = HudFeedAlert.TileUnavailable(
                rawIsoTimestamp = "",
                shortUtcLabel = null,
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_MESSAGE, useUnmergedTree = true)
            .assertTextEquals("Tile frame failed")
    }

    @Test
    fun hudFeedStatusHost_daylightRateLimitedSheet_disablesRetryAndClosesOnDismiss() {
        val resolved = HudFeedAlertResolver.resolve(
            HudFeedRawStatus(
                rateLimitRemainingSeconds = 30,
                rateLimitWindowId = 2L,
            ),
        )
        var retried = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                val sheetState = rememberHudFeedStatusSheetState(initialOpen = true)
                HudFeedStatusHost(
                    resolvedStatus = resolved,
                    isDarkTheme = false,
                    sheetState = sheetState,
                    onRetryNow = { retried++ },
                    onDismissKeys = {},
                    onOpenDiagnostics = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_CONTAINER).assertIsDisplayed()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_RETRY_BUTTON)
            .performScrollTo()
            .assertIsNotEnabled()
            .performClick()
        assertEquals(0, retried)

        composeRule.onNodeWithContentDescription("Close feed status")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_CONTAINER).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w480dp-h800dp")
    fun singleLineFeedStatusPill_daylightWaitingUltraCompactRateLimitAndA11yActions() {
        var alert by mutableStateOf<HudFeedAlert>(HudFeedAlert.WaitingForRadar)
        var suppressedCount by mutableStateOf(0)
        var isDarkTheme by mutableStateOf(false)
        var widthDp by mutableStateOf(420.dp)
        var fontScale by mutableStateOf(1.25f)
        var lastLayout: TextLayoutResult? = null
        var retried = 0
        var dismissed = 0

        composeRule.setContent {
            GeoSweepTheme(if (isDarkTheme) ThemeMode.NIGHT_HUD else ThemeMode.DAYLIGHT) {
                CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = fontScale)) {
                    Box(modifier = Modifier.width(widthDp)) {
                        SingleLineFeedStatusPill(
                            alert = alert,
                            suppressedCount = suppressedCount,
                            isDarkTheme = isDarkTheme,
                            onOpenDetails = {},
                            onRetry = { retried++ },
                            onDismiss = { dismissed++ },
                            onMessageTextLayout = { lastLayout = it },
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        // Daylight WaitingForRadar at 1.25x fontScale uses FULL copy and hides badge/actions
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_MESSAGE, useUnmergedTree = true)
            .assertTextEquals("Waiting for radar…")
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_CONTAINER)
            .assertContentDescriptionEquals("Waiting for radar…. Tap for feed status.")
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_RETRY_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_DISMISS_BUTTON).assertDoesNotExist()
        assertNotNull(lastLayout)
        assertEquals(1, lastLayout!!.lineCount)

        // Narrow 320dp + 2.0x fontScale RateLimited with +2 badge -> ULTRA_COMPACT single line + dismiss a11y
        composeRule.runOnIdle {
            isDarkTheme = true
            widthDp = 320.dp
            fontScale = 2.0f
            suppressedCount = 2
            alert = HudFeedAlert.RateLimited(retrySeconds = 54, windowId = 9L)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_MESSAGE, useUnmergedTree = true)
            .assertTextEquals("429 · 54s")
        composeRule.onNodeWithText("+2", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(1, lastLayout!!.lineCount)
        composeRule.onNodeWithContentDescription("Dismiss alert")
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, dismissed)

        // Wide 420dp + 1.0x TileUnavailable -> FULL copy + retry & dismiss content descriptions
        composeRule.runOnIdle {
            isDarkTheme = false
            widthDp = 420.dp
            fontScale = 1.0f
            suppressedCount = 1
            alert = HudFeedAlert.TileUnavailable(
                rawIsoTimestamp = "2026-12-27T18:45:00Z",
                shortUtcLabel = "18:45Z",
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_MESSAGE, useUnmergedTree = true)
            .assertTextEquals("Frame 18:45Z failed")
        composeRule.onNodeWithContentDescription("Retry radar frame")
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithContentDescription("Dismiss alert")
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, retried)
        assertEquals(2, dismissed)
    }

    @Test
    fun feedStatusBottomSheet_blankTileFallbackToHealthyAndActions_workInModalSheet() {
        val blankTile = HudFeedAlert.TileUnavailable(
            rawIsoTimestamp = "",
            shortUtcLabel = null,
            reason = null,
        )
        var status by mutableStateOf(
            ResolvedHudFeedStatus(
                topPillAlert = blankTile,
                suppressedCount = 0,
                allActiveAlerts = listOf(blankTile),
                activeRateLimitSeconds = null,
            ),
        )
        var retried = 0
        var diagnostics = 0
        var dismissed = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                FeedStatusBottomSheet(
                    status = status,
                    isDarkTheme = true,
                    onRetryNow = { retried++ },
                    onOpenDiagnostics = { diagnostics++ },
                    onDismiss = { dismissed++ },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_CONTAINER).assertIsDisplayed()
        composeRule.onNodeWithText("Tile Frame Unavailable").assertIsDisplayed()
        composeRule.onNodeWithText("Radar tile frame could not be loaded").assertIsDisplayed()

        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_RETRY_BUTTON)
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_DIAGNOSTICS_BUTTON)
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        assertEquals(1, retried)
        assertEquals(1, diagnostics)

        // Transition to healthy state while sheet stays open
        composeRule.runOnIdle {
            status = ResolvedHudFeedStatus(
                topPillAlert = null,
                suppressedCount = 0,
                allActiveAlerts = emptyList(),
                activeRateLimitSeconds = null,
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("All Feeds Healthy").assertIsDisplayed()
        composeRule.onNodeWithText("Live radar and tile requests are operating normally.")
            .assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Close feed status")
            .performScrollTo()
            .performClick()
        assertEquals(1, dismissed)
    }

    @Test
    fun mapHudEdgeStateOverlays_nullDefaultLabelAndCudLegendNight() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                androidx.compose.foundation.layout.Column {
                    SignalLossChip()
                    CudDbzLegendCard()
                }
            }
        }

        composeRule.onNodeWithText("SIGNAL LOSS — Acquiring GNSS").assertIsDisplayed()
        composeRule.onNodeWithText("CUD dBZ").assertIsDisplayed()
        for (tick in listOf("5", "20", "35", "50", "65", "75 dBZ")) {
            composeRule.onNodeWithText(tick).assertIsDisplayed()
        }
    }
}
