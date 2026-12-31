package com.geoauto.app.ui.map

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composer
import androidx.compose.runtime.currentComposer
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.geoauto.app.ui.components.RadarFreshnessStatus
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
import java.time.Duration
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class MainMapHudScreenCoverageTest {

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
            "com.geoauto.app.ui.map.MainMapHudScreenKt",
        ).getDeclaredMethod(
            methodName,
            Composer::class.java,
            Int::class.javaPrimitiveType,
        )
        method.isAccessible = true
        method.invoke(null, composer, 0)
    }

    @Test
    fun resolveHudFreshness_usesDefaultNowAndTimelineLookupSelectsNearestFrame() {
        val recent = Instant.now().minusSeconds(30)
        val liveWithDefaultNow = resolveHudFreshness(
            isOffline = false,
            hasMissingLatestData = false,
            activeFrameTs = recent,
            latestFrameTs = recent,
            serverClockOffsetMs = 0L,
            formatTime = { "Now" },
        )
        assertEquals(RadarFreshnessStatus.LIVE, liveWithDefaultNow.status)
        assertEquals("Now", liveWithDefaultNow.timestampLabel)

        val missingWithDefaultNow = resolveHudFreshness(
            isOffline = false,
            hasMissingLatestData = true,
            activeFrameTs = null,
            latestFrameTs = null,
            serverClockOffsetMs = 0L,
            formatTime = { "Now" },
        )
        assertEquals(RadarFreshnessStatus.STALE, missingWithDefaultNow.status)
        assertEquals("No data", missingWithDefaultNow.timestampLabel)

        val anchorEnd = Instant.parse("2026-12-07T02:00:00Z")
        val frames = listOf(
            anchorEnd.minusSeconds(30 * 60L),
            anchorEnd.minusSeconds(15 * 60L),
            anchorEnd,
        )
        assertEquals(
            1,
            resolveFrameIndexForTimelinePosition(
                position = 0.5f,
                timestamps = frames,
                minPlayableIndex = 1,
                anchorEnd = anchorEnd,
                windowDuration = Duration.ofMinutes(30),
            ),
        )
    }

    @Test
    @Config(qualifiers = "w480dp-h800dp")
    fun mainMapHudNightPreview_rendersAndHandlesAllControlCallbacks() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                invokePreview("MainMapHudNightPreview", currentComposer)
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("LIVE").assertIsDisplayed()
        composeRule.onNodeWithText("7:55 PM").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Map layers").performClick()
        composeRule.onNodeWithContentDescription("Toggle range rings").performClick()
        composeRule.onNodeWithContentDescription("Point identify").performClick()
        composeRule.onNodeWithContentDescription("Recenter on GPS").performClick()
        composeRule.onNodeWithContentDescription("Zoom in").performClick()
        composeRule.onNodeWithContentDescription("Zoom out").performClick()
        composeRule.onNodeWithContentDescription("Play radar loop").performClick()
        composeRule.onNodeWithContentDescription("Radar timeline scrubber").performTouchInput {
            swipeLeft(startX = width * 0.8f, endX = width * 0.2f)
        }
        composeRule.waitForIdle()
    }

    @Test
    @Config(qualifiers = "w480dp-h800dp")
    fun mainMapHudDayPreview_rendersAndHandlesAllControlCallbacks() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                invokePreview("MainMapHudDayPreview", currentComposer)
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("LIVE").assertIsDisplayed()
        composeRule.onNodeWithText("7:55 PM").assertIsDisplayed()
        composeRule.onNodeWithText("2x").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Map layers").performClick()
        composeRule.onNodeWithContentDescription("Toggle range rings").performClick()
        composeRule.onNodeWithContentDescription("Point identify").performClick()
        composeRule.onNodeWithContentDescription("Recenter on GPS").performClick()
        composeRule.onNodeWithContentDescription("Zoom in").performClick()
        composeRule.onNodeWithContentDescription("Zoom out").performClick()
        composeRule.onNodeWithContentDescription("Pause radar playback").performClick()
        composeRule.onNodeWithContentDescription("Radar timeline scrubber").performTouchInput {
            swipeLeft(startX = width * 0.8f, endX = width * 0.2f)
        }
        composeRule.waitForIdle()
    }
}
