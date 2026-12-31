package com.geoauto.app.ui.map.overlays

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.currentComposer
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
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
@Config(sdk = [35], application = android.app.Application::class)
class SingleLineFeedStatusPillCoverageTest {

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

    private fun invokePreview(methodName: String, composer: Composer) {
        val method = Class.forName(
            "com.geoauto.app.ui.map.overlays.SingleLineFeedStatusPillKt",
        ).getDeclaredMethod(
            methodName,
            Composer::class.java,
            Int::class.javaPrimitiveType,
        )
        method.isAccessible = true
        method.invoke(null, composer, 0)
    }

    @Test
    @Config(qualifiers = "w480dp-h800dp")
    fun previewRateLimitedNight_rendersAndHandlesClicks() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Box(modifier = Modifier.width(390.dp)) {
                    invokePreview("PreviewRateLimitedNight", currentComposer)
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_CONTAINER).assertIsDisplayed()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_MESSAGE, useUnmergedTree = true)
            .assertTextEquals("Rate limited · 54s")
            .performClick()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_BADGE, useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("+2", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_RETRY_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_DISMISS_BUTTON)
            .assertIsDisplayed()
            .performClick()
    }

    @Test
    @Config(qualifiers = "w480dp-h800dp")
    fun previewFrameFailedNight_rendersAndHandlesClicks() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Box(modifier = Modifier.width(390.dp)) {
                    invokePreview("PreviewFrameFailedNight", currentComposer)
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_CONTAINER).assertIsDisplayed()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_MESSAGE, useUnmergedTree = true)
            .assertTextEquals("Tile failed")
            .performClick()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_BADGE, useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("+1", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_RETRY_BUTTON)
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_DISMISS_BUTTON)
            .assertIsDisplayed()
            .performClick()
    }

    @Test
    @Config(qualifiers = "w480dp-h800dp")
    fun previewWaitingNight_rendersAndHandlesClick() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Box(modifier = Modifier.width(390.dp)) {
                    invokePreview("PreviewWaitingNight", currentComposer)
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_CONTAINER).assertIsDisplayed()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_MESSAGE, useUnmergedTree = true)
            .assertTextEquals("Waiting for radar…")
            .performClick()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_BADGE, useUnmergedTree = true)
            .assertDoesNotExist()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_RETRY_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_DISMISS_BUTTON).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w480dp-h800dp")
    fun previewFrameFailedDaylight_rendersAndHandlesClicks() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                Box(modifier = Modifier.width(390.dp)) {
                    invokePreview("PreviewFrameFailedDaylight", currentComposer)
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_CONTAINER).assertIsDisplayed()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_MESSAGE, useUnmergedTree = true)
            .assertTextEquals("Tile failed")
            .performClick()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_BADGE, useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("+1", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_RETRY_BUTTON)
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_DISMISS_BUTTON)
            .assertIsDisplayed()
            .performClick()
    }

    @Test
    fun previewNarrowLargeFont_rendersUltraCompactAndHandlesClicks() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 2.0f)) {
                    Box(modifier = Modifier.width(320.dp)) {
                        invokePreview("PreviewNarrowLargeFont", currentComposer)
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_CONTAINER).assertIsDisplayed()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_MESSAGE, useUnmergedTree = true)
            .assertTextEquals("Tile err")
            .performClick()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_BADGE, useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("+1", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_RETRY_BUTTON)
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithTag(HudFeedStatusTestTags.PILL_DISMISS_BUTTON)
            .assertIsDisplayed()
            .performClick()
    }
}
