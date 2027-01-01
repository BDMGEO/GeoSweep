package com.geoauto.app.ui.map.overlays

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test

class SingleLineFeedStatusPillTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun pillNeverWrapsToTwoLines_onNarrowPhoneAt2xFontScale() {
        val alerts = listOf(
            HudFeedAlert.RateLimited(retrySeconds = 54, windowId = 1L),
            HudFeedAlert.TileUnavailable(
                rawIsoTimestamp = "2026-12-27T18:45:00Z",
                shortUtcLabel = "18:45Z",
            ),
            HudFeedAlert.WaitingForRadar,
        )

        var currentIndex by mutableIntStateOf(0)
        var lastLayout: TextLayoutResult? = null
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density = baseDensity.density,
                    fontScale = 2.0f,
                ),
            ) {
                // Simulate a tight 320 dp phone screen with 68 dp side rails.
                Box(modifier = Modifier.width(320.dp)) {
                    key(currentIndex) {
                        SingleLineFeedStatusPill(
                            alert = alerts[currentIndex],
                            suppressedCount = if (currentIndex < 2) 2 - currentIndex else 0,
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

        alerts.forEachIndexed { index, alert ->
            if (index > 0) {
                composeRule.runOnIdle {
                    lastLayout = null
                    currentIndex = index
                }
            }
            composeRule.waitUntil(timeoutMillis = 5_000) { lastLayout != null }
            assertNotNull("Expected TextLayoutResult for ${alert.type}", lastLayout)
            assertEquals(
                "Alert ${alert.type} wrapped onto multiple lines at 320dp / 2.0x font scale",
                1,
                lastLayout!!.lineCount,
            )
        }
    }

    @Test
    fun rateLimitPill_hidesRetryIcon_andOpensFeedStatusSheetWithFullDetails() {
        val resolved = HudFeedAlertResolver.resolve(
            HudFeedRawStatus(
                rateLimitRemainingSeconds = 54,
                rateLimitWindowId = 1L,
                failedTileIsoTimestamp = "2026-12-27T18:45:00Z",
                isWaitingForRadar = true,
            ),
        )

        composeRule.setContent {
            HudFeedStatusHost(
                resolvedStatus = resolved,
                isDarkTheme = true,
                onRetryNow = {},
                onDismissKeys = {},
                onOpenDiagnostics = {},
            )
        }

        // Only the top-priority pill renders; retry button is suppressed during 429 cooldown.
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_CONTAINER).assertIsDisplayed()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_BADGE, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_RETRY_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_DISMISS_BUTTON).assertIsDisplayed()

        // Tap pill -> Feed Status bottom sheet opens with full untruncated timestamp & disabled retry.
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_CONTAINER).performClick()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_CONTAINER).assertIsDisplayed()
        composeRule.onNodeWithText("Rate Limited (HTTP 429)").assertIsDisplayed()
        composeRule.onNodeWithText("2026-12-27T18:45:00Z").assertIsDisplayed()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_RETRY_BUTTON).assertIsNotEnabled()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_DIAGNOSTICS_BUTTON).assertIsDisplayed()
    }

    @Test
    fun tileUnavailablePill_showsRetryIconAndTriggersCallback() {
        var retried = false
        val resolved = HudFeedAlertResolver.resolve(
            HudFeedRawStatus(
                failedTileIsoTimestamp = "2026-12-27T18:45:00Z",
                isWaitingForRadar = true,
            ),
        )

        composeRule.setContent {
            HudFeedStatusHost(
                resolvedStatus = resolved,
                isDarkTheme = false,
                onRetryNow = { retried = true },
                onDismissKeys = {},
                onOpenDiagnostics = {},
            )
        }

        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_RETRY_BUTTON)
            .assertIsDisplayed()
            .performClick()

        assertEquals(true, retried)
    }
}
