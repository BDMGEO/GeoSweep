package com.geoauto.app.ui.components

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composer
import androidx.compose.runtime.currentComposer
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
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
class LiveStatusPillCoverageTest {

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
            "com.geoauto.app.ui.components.LiveStatusPillKt",
        ).getDeclaredMethod(
            methodName,
            Composer::class.java,
            Int::class.javaPrimitiveType,
        )
        method.isAccessible = true
        method.invoke(null, composer, 0)
    }

    @Test
    fun liveStatusPillNightPreview_rendersLivePillInNightHudTheme() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                invokePreview("LiveStatusPillNightPreview", currentComposer)
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("LIVE")
            .assertIsDisplayed()
            .assertHasNoClickAction()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "LIVE 19:55 UTC"))
        composeRule.onNodeWithText("19:55 UTC").assertIsDisplayed()
    }

    @Test
    fun liveStatusPillDayPreview_rendersStalePillInDaylightTheme() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                invokePreview("LiveStatusPillDayPreview", currentComposer)
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("STALE")
            .assertIsDisplayed()
            .assertHasNoClickAction()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "STALE -35m"))
        composeRule.onNodeWithText("-35m").assertIsDisplayed()
    }
}
