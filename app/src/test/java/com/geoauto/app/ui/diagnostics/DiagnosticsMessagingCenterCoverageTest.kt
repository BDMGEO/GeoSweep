package com.geoauto.app.ui.diagnostics

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composer
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Method

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DiagnosticsMessagingCenterCoverageTest {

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

    private fun previewMethod(name: String): Method =
        Class.forName("com.geoauto.app.ui.diagnostics.DiagnosticsMessagingCenterKt")
            .getDeclaredMethod(name, Composer::class.java, java.lang.Integer.TYPE)
            .apply { isAccessible = true }

    @Test
    fun mapDiagnosticsMessage_usesDefaultTimestampWhenOmitted() {
        val defaultUtc = formatDiagnosticsShortUtc()
        assertTrue(defaultUtc.matches(Regex("""^\d{2}:\d{2}Z$""")))

        val mapped = mapDiagnosticsMessage("Endpoint OK")
        assertEquals(DiagMessageSeverity.SUCCESS, mapped.severity)
        assertEquals("Endpoint reachable", mapped.title)
        assertEquals("Endpoint OK", mapped.detail)
        assertTrue(mapped.timestampUtc.matches(Regex("""^\d{2}:\d{2}Z$""")))
    }

    @Test
    fun diagnosticsMessagingCenterNightPreview_rendersAndHandlesActions() {
        val nightPreview = previewMethod("DiagnosticsMessagingCenterNightPreview")

        composeRule.setContent {
            nightPreview.invoke(null, currentComposer, 0)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("DNS lookup failed").assertIsDisplayed()
        composeRule.onNodeWithText("edr.geosweep.app: No address associated with hostname").assertIsDisplayed()
        composeRule.onNodeWithText("18:33Z").assertIsDisplayed()

        composeRule.onNodeWithTag("diagnostics_message_center").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Copy diagnostic message").performClick()
        composeRule.onNodeWithTag("diagnostics_footer_share_btn").assertIsEnabled().performClick()
        composeRule.onNodeWithTag("diagnostics_footer_check_btn").assertIsEnabled().performClick()
    }

    @Test
    fun diagnosticsMessagingCenterDaylightPreview_rendersAndHandlesActions() {
        val daylightPreview = previewMethod("DiagnosticsMessagingCenterDaylightPreview")

        composeRule.setContent {
            daylightPreview.invoke(null, currentComposer, 0)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Rate-limit cooldown").assertIsDisplayed()
        composeRule.onNodeWithText("Retry paused during HTTP 429 fair-use backoff cooldown.").assertIsDisplayed()
        composeRule.onNodeWithText("18:33Z").assertIsDisplayed()

        composeRule.onNodeWithTag("diagnostics_message_center").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Copy diagnostic message").performClick()
        composeRule.onNodeWithTag("diagnostics_footer_share_btn").assertIsEnabled().performClick()
        composeRule.onNodeWithTag("diagnostics_footer_check_btn").assertIsEnabled().performClick()
    }

    @Test
    fun diagnosticsMessageCenter_rendersAllSeveritiesAndRecomposesWithoutChangingSeverity() {
        var currentMessage by mutableStateOf(
            DiagnosticsMessage(
                severity = DiagMessageSeverity.ERROR,
                title = "Initial error",
                detail = "First error detail",
                timestampUtc = "18:00Z",
            ),
        )
        val copied = mutableListOf<String>()

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                DiagnosticsMessageCenter(
                    message = currentMessage,
                    onCopyDetail = { copied += it },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(DiagMessageSeverity.ERROR.name).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Copy diagnostic message").performClick()

        currentMessage = currentMessage.copy(detail = "Second error detail", timestampUtc = "18:01Z")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Second error detail").assertIsDisplayed()

        for (severity in listOf(DiagMessageSeverity.WARNING, DiagMessageSeverity.INFO, DiagMessageSeverity.SUCCESS)) {
            currentMessage = DiagnosticsMessage(
                severity = severity,
                title = "Title ${severity.name}",
                detail = "Detail ${severity.name}",
                timestampUtc = "18:02Z",
            )
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription(severity.name).assertIsDisplayed()
        }

        assertEquals(listOf("Initial error: First error detail"), copied)
    }
}
