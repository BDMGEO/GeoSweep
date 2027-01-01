package com.geoauto.app.ui.settings

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composer
import androidx.compose.runtime.currentComposer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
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
class SettingsAboutScreenCoverageTest {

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

    private val isSwitch = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)

    private fun invokePreview(methodName: String, composer: Composer) {
        val method = Class.forName(
            "com.geoauto.app.ui.settings.SettingsAboutScreenKt",
        ).getDeclaredMethod(
            methodName,
            Composer::class.java,
            Int::class.javaPrimitiveType,
        )
        method.isAccessible = true
        method.invoke(null, composer, 0)
    }

    private fun invokeSettingsLinkRow(
        title: String,
        onClick: () -> Unit,
        painter: Painter?,
        imageVector: ImageVector?,
        composer: Composer,
    ) {
        val method = Class.forName(
            "com.geoauto.app.ui.settings.SettingsAboutScreenKt",
        ).getDeclaredMethod(
            "SettingsLinkRow",
            String::class.java,
            Function0::class.java,
            Painter::class.java,
            ImageVector::class.java,
            Composer::class.java,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
        )
        method.isAccessible = true
        method.invoke(null, title, onClick, painter, imageVector, composer, 0, 0)
    }

    private fun scrollListToText(text: String) {
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText(text))
    }

    @Test
    fun settingsLinkRow_withoutIcons_rendersAndHandlesClick() {
        var clicks = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                invokeSettingsLinkRow(
                    title = "Custom Link",
                    onClick = { clicks++ },
                    painter = null,
                    imageVector = null,
                    composer = currentComposer,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Custom Link").assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals(1, clicks) }
    }

    @Test
    fun settingsAboutNightPreview_rendersAndExercisesControls() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                invokePreview("SettingsAboutNightPreview", currentComposer)
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Settings & About").assertIsDisplayed()
        composeRule.onNodeWithText("Night HUD").assertIsSelected()
        composeRule.onNodeWithText("Daylight").assertIsNotSelected().performClick()
        composeRule.onNodeWithContentDescription("Back").performClick()

        scrollListToText("Metric (km)")
        composeRule.onNodeWithText("Imperial (mi)").assertIsSelected()
        composeRule.onNodeWithText("Metric (km)").assertIsNotSelected().performClick()

        composeRule.onNode(hasScrollAction())
            .performScrollToNode(hasContentDescription("Default History 30 minutes"))
        composeRule.onNodeWithText("-30 min").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Default History 30 minutes").performTouchInput {
            swipe(
                start = Offset(width * 0.95f, centerY),
                end = Offset(width * 0.02f, centerY),
                durationMillis = 150L,
            )
        }

        scrollListToText("Record RFC 8142 .geojsonl Tracks")
        composeRule.onNode(isSwitch).assertIsOn().performClick()

        scrollListToText("Export Tracks")
        composeRule.onNodeWithText("2 file(s) • 1.4 MB").assertIsDisplayed()
        composeRule.onNodeWithText("Export Tracks").performClick()

        scrollListToText("Delete All Tracks (2)")
        composeRule.onNodeWithText("Delete All Tracks (2)").assertIsEnabled().performClick()
        composeRule.onNodeWithText("Delete All Drive Tracks?").assertIsDisplayed()
        composeRule.onNodeWithText("Delete All").performClick()
        composeRule.onNodeWithText("Delete All Drive Tracks?").assertDoesNotExist()

        scrollListToText("GeoSweep v1.0.0")
        composeRule.onNodeWithText("GeoSweep v1.0.0").assertIsDisplayed()

        scrollListToText("Privacy Policy")
        composeRule.onNodeWithText("Privacy Policy").performClick()
        scrollListToText("Safety Disclaimer")
        composeRule.onNodeWithText("Safety Disclaimer").performClick()
        scrollListToText("Open-Source Licenses")
        composeRule.onNodeWithText("Open-Source Licenses").performClick()
    }

    @Test
    fun settingsAboutDaylightPreview_rendersAndExercisesControls() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                invokePreview("SettingsAboutDaylightPreview", currentComposer)
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Settings & About").assertIsDisplayed()
        composeRule.onNodeWithText("Daylight").assertIsSelected()
        composeRule.onNodeWithText("Night HUD").assertIsNotSelected().performClick()
        composeRule.onNodeWithContentDescription("Back").performClick()

        scrollListToText("Imperial (mi)")
        composeRule.onNodeWithText("Metric (km)").assertIsSelected()
        composeRule.onNodeWithText("Imperial (mi)").assertIsNotSelected().performClick()

        composeRule.onNode(hasScrollAction())
            .performScrollToNode(hasContentDescription("Default History 3 hours"))
        composeRule.onNodeWithText("-3hr").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Default History 3 hours").performTouchInput {
            swipe(
                start = Offset(width * 0.50f, centerY),
                end = Offset(width * 0.98f, centerY),
                durationMillis = 150L,
            )
        }

        scrollListToText("Record RFC 8142 .geojsonl Tracks")
        composeRule.onNode(isSwitch).assertIsOff().performClick()

        scrollListToText("Delete All Tracks")
        composeRule.onNodeWithText("0 file(s) • 0.0 MB").assertIsDisplayed()
        composeRule.onNodeWithText("Export Tracks").performClick()
        composeRule.onNodeWithText("Delete All Tracks").assertIsNotEnabled()

        scrollListToText("GeoSweep v1.0.0")
        composeRule.onNodeWithText("GeoSweep v1.0.0").assertIsDisplayed()

        scrollListToText("Privacy Policy")
        composeRule.onNodeWithText("Privacy Policy").performClick()
        scrollListToText("Safety Disclaimer")
        composeRule.onNodeWithText("Safety Disclaimer").performClick()
        scrollListToText("Open-Source Licenses")
        composeRule.onNodeWithText("Open-Source Licenses").performClick()
    }
}
