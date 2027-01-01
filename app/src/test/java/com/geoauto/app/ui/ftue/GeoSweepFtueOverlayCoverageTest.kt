package com.geoauto.app.ui.ftue

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composer
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.geoauto.app.ui.FtuePreferencesStorage
import com.geoauto.app.ui.FtueStep
import com.geoauto.app.ui.FtueUiState
import com.geoauto.app.ui.GeoSweepFtueGate
import com.geoauto.app.ui.LocationResolution
import com.geoauto.app.ui.NotificationPrompt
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
class GeoSweepFtueOverlayCoverageTest {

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

    private class InMemoryFtueStorage : FtuePreferencesStorage {
        private val values = mutableMapOf<String, Boolean>()
        override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
            values[key] ?: defaultValue

        override fun putBoolean(key: String, value: Boolean) {
            values[key] = value
        }
    }

    @Composable
    private fun InvokePreview(methodName: String) {
        val composer = currentComposer
        val method = Class.forName("com.geoauto.app.ui.ftue.GeoSweepFtueOverlayKt")
            .getDeclaredMethod(
                methodName,
                Composer::class.java,
                Int::class.javaPrimitiveType,
            )
        method.isAccessible = true
        method.invoke(null, composer, 0)
    }

    @Test
    fun safetyNoticeNightPreview_rendersModalAndAcceptButton() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                InvokePreview(methodName = "SafetyNoticeNightPreview")
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Safety & Live Data Notice").assertIsDisplayed()
        composeRule.onNodeWithText("I Understand")
            .assertIsDisplayed()
            .performClick()
    }

    @Test
    fun gpsOffBannerNightPreview_rendersEnableGpsBannerAndHandlesClick() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Box(modifier = Modifier.width(360.dp)) {
                    InvokePreview(methodName = "GpsOffBannerNightPreview")
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("GPS off — viewing map and radar").assertIsDisplayed()
        composeRule.onNodeWithText("Enable GPS").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Enable GPS for Range Rings")
            .assertIsDisplayed()
            .performClick()
    }

    @Test
    fun gpsOffBannerSettingsDaylightPreview_rendersSettingsBannerAndHandlesClick() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                Box(modifier = Modifier.width(360.dp)) {
                    InvokePreview(methodName = "GpsOffBannerSettingsDaylightPreview")
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("GPS off — viewing map and radar").assertIsDisplayed()
        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Enable GPS for Range Rings")
            .assertIsDisplayed()
            .performClick()
    }

    @Test
    fun overlayStepTransitions_completeWhenBlockAndRecomposeAcrossStates() {
        val gate = GeoSweepFtueGate(InMemoryFtueStorage())
        var uiState by mutableStateOf(FtueUiState(step = FtueStep.SafetyAcceptedPendingSync))
        var hasPermission by mutableStateOf(false)

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Box(modifier = Modifier.width(360.dp)) {
                    GeoSweepFtueOverlay(
                        gate = gate,
                        state = uiState,
                        hasLocationPermission = hasPermission,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val steps = listOf(
            FtueUiState(step = FtueStep.RequestingLocationPermission(LocationResolution.CAN_RETRY)),
            FtueUiState(step = FtueStep.LocationGranted),
            FtueUiState(step = FtueStep.GpsOff(LocationResolution.CAN_RETRY)),
            FtueUiState(step = FtueStep.LocationRationale(LocationResolution.CAN_RETRY)),
            FtueUiState(
                step = FtueStep.LocationGranted,
                notificationPrompt = NotificationPrompt.SHOWING_RATIONALE,
            ),
            FtueUiState(
                step = FtueStep.LocationGranted,
                notificationPrompt = NotificationPrompt.IDLE,
            ),
        )

        for (nextState in steps) {
            composeRule.runOnUiThread {
                hasPermission = nextState.step == FtueStep.LocationGranted
                uiState = nextState
            }
            composeRule.waitForIdle()
        }

        composeRule.onNodeWithText("Safety & Live Data Notice").assertDoesNotExist()
        composeRule.onNodeWithText("Enable Live GPS & Range Rings?").assertDoesNotExist()
        composeRule.onNodeWithText("GPS off — viewing map and radar").assertDoesNotExist()
    }
}
