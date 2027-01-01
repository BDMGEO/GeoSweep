package com.geoauto.app.ui.map.overlays

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composer
import androidx.compose.runtime.currentComposer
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
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w480dp-h800dp")
class MapHudEdgeStateOverlaysCoverageTest {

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
            "com.geoauto.app.ui.map.overlays.MapHudEdgeStateOverlaysKt",
        ).getDeclaredMethod(
            methodName,
            Composer::class.java,
            Int::class.javaPrimitiveType,
        )
        method.isAccessible = true
        method.invoke(null, composer, 0)
    }

    @Test
    fun edgeOverlaysPreview_rendersSignalLossChipAndDbzLegend() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                invokePreview("EdgeOverlaysPreview", currentComposer)
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("SIGNAL LOSS — Last fix 19:20 UTC").assertIsDisplayed()
        composeRule.onNodeWithText("CUD dBZ").assertIsDisplayed()
        listOf("5", "20", "35", "50", "65", "75 dBZ").forEach { tick ->
            composeRule.onNodeWithText(tick).assertIsDisplayed()
        }
    }

    @Test
    fun signalLossChip_acquiringGnssFallback_rendersInDaylightTheme() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                SignalLossChip(lastFixLabel = "   ")
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("SIGNAL LOSS — Acquiring GNSS").assertIsDisplayed()
    }
}
