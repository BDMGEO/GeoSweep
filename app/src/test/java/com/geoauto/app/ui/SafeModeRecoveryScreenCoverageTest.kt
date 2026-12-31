package com.geoauto.app.ui

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composer
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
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
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w480dp-h800dp")
class SafeModeRecoveryScreenCoverageTest {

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
        val method = Class.forName("com.geoauto.app.ui.SafeModeRecoveryScreenKt")
            .getDeclaredMethod(
                methodName,
                Composer::class.java,
                Int::class.javaPrimitiveType,
            )
        method.isAccessible = true
        method.invoke(null, composer, 0)
    }

    private fun invokeRecoveryActionCard(
        title: String,
        subtitle: String,
        isDone: Boolean,
        onClick: () -> Unit,
        painter: Painter?,
        imageVector: ImageVector?,
        composer: Composer,
    ) {
        val method = Class.forName("com.geoauto.app.ui.SafeModeRecoveryScreenKt")
            .getDeclaredMethod(
                "RecoveryActionCard",
                String::class.java,
                String::class.java,
                Boolean::class.javaPrimitiveType,
                Function0::class.java,
                Painter::class.java,
                ImageVector::class.java,
                Composer::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            )
        method.isAccessible = true
        method.invoke(null, title, subtitle, isDone, onClick, painter, imageVector, composer, 0, 0)
    }

    @Test
    fun safeModeRecoveryNightPreview_rendersAndExercisesNoOpCallbacks() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                invokePreview("SafeModeRecoveryNightPreview", currentComposer)
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Safe-Mode Recovery").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Reset Catalog to Defaults").performScrollTo().performClick()
        composeRule.onNodeWithText("Catalog Restored").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Clear Ephemeral Tile Cache").performScrollTo().performClick()
        composeRule.onNodeWithText("Ephemeral Cache Cleared").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Export Crash Diagnostics").performScrollTo().performClick()
        composeRule.onNodeWithText("Crash Diagnostics Exported").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Restart GeoSweep").performScrollTo().performClick()
    }

    @Test
    fun safeModeRecoveryDaylightPreview_rendersAndExercisesNoOpCallbacks() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                invokePreview("SafeModeRecoveryDaylightPreview", currentComposer)
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Safe-Mode Recovery").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Reset Catalog to Defaults").performScrollTo().performClick()
        composeRule.onNodeWithText("Catalog Restored").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Clear Ephemeral Tile Cache").performScrollTo().performClick()
        composeRule.onNodeWithText("Ephemeral Cache Cleared").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Export Crash Diagnostics").performScrollTo().performClick()
        composeRule.onNodeWithText("Crash Diagnostics Exported").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Restart GeoSweep").performScrollTo().performClick()
    }

    @Test
    fun recoveryActionCard_withoutIcon_rendersAndHandlesClick() {
        var isDone by mutableStateOf(false)
        var clicked = false

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                invokeRecoveryActionCard(
                    title = if (isDone) "Action Complete" else "Action Ready",
                    subtitle = if (isDone) "Completed without icon" else "Pending without icon",
                    isDone = isDone,
                    onClick = {
                        clicked = true
                        isDone = true
                    },
                    painter = null,
                    imageVector = null,
                    composer = currentComposer,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Action Ready").assertIsDisplayed()
        composeRule.onNodeWithText("Pending without icon").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertTrue(clicked)
        composeRule.onNodeWithText("Action Complete").assertIsDisplayed()
        composeRule.onNodeWithText("Completed without icon").assertIsDisplayed()
    }
}
