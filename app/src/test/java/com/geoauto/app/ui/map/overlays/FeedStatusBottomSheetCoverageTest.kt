package com.geoauto.app.ui.map.overlays

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composer
import androidx.compose.runtime.currentComposer
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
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
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w480dp-h800dp")
class FeedStatusBottomSheetCoverageTest {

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
    fun previewFeedStatusSheetNight_rendersAllAlertsAndCooldownControls() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                InvokePreview(methodName = "PreviewFeedStatusSheetNight")
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_CONTAINER).assertIsDisplayed()
        composeRule.onNodeWithText("Feed Status").assertIsDisplayed()
        composeRule.onNodeWithText("Rate Limited (HTTP 429)").assertIsDisplayed()
        composeRule.onNodeWithText("Retrying automatically in 54s").assertIsDisplayed()
        composeRule.onNodeWithText("Tile Frame Unavailable").assertIsDisplayed()
        composeRule.onNodeWithText("2026-12-27T18:45:00Z").assertIsDisplayed()
        composeRule.onNodeWithText("Waiting for Radar").assertIsDisplayed()
        composeRule.onNodeWithText("No active radar frames loaded").assertIsDisplayed()
        composeRule.onNodeWithText("Retry (54s)").assertIsDisplayed()

        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_RETRY_BUTTON)
            .performScrollTo()
            .assertIsNotEnabled()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_DIAGNOSTICS_BUTTON)
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        composeRule.onNodeWithContentDescription("Close feed status")
            .performScrollTo()
            .performClick()
    }

    @Test
    fun previewFeedStatusSheetDaylight_rendersTileAndWaitingAlertsWithEnabledActions() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                InvokePreview(methodName = "PreviewFeedStatusSheetDaylight")
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_CONTAINER).assertIsDisplayed()
        composeRule.onNodeWithText("Feed Status").assertIsDisplayed()
        composeRule.onNodeWithText("Rate Limited (HTTP 429)").assertDoesNotExist()
        composeRule.onNodeWithText("Tile Frame Unavailable").assertIsDisplayed()
        composeRule.onNodeWithText("2026-12-27T18:45:00Z").assertIsDisplayed()
        composeRule.onNodeWithText("Waiting for Radar").assertIsDisplayed()
        composeRule.onNodeWithText("No active radar frames loaded").assertIsDisplayed()
        composeRule.onNodeWithText("Retry Now").assertIsDisplayed()

        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_RETRY_BUTTON)
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.SHEET_DIAGNOSTICS_BUTTON)
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        composeRule.onNodeWithContentDescription("Close feed status")
            .performScrollTo()
            .performClick()
    }

    @Composable
    private fun InvokePreview(methodName: String) {
        val composer = currentComposer
        val method = Class.forName("com.geoauto.app.ui.map.overlays.FeedStatusBottomSheetKt")
            .getDeclaredMethod(
                methodName,
                Composer::class.java,
                Int::class.javaPrimitiveType,
            )
        method.isAccessible = true
        method.invoke(null, composer, 0)
    }
}
