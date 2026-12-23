package com.geoauto.app

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.geoauto.app.ui.GeoSweepFtueGate
import com.geoauto.app.ui.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GeoSweepSmokeTest {

    private val composeTestRule = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val launch = RuleChain.outerRule(object : ExternalResource() {
        private val prefs by lazy {
            InstrumentationRegistry.getInstrumentation().targetContext
                .getSharedPreferences(GeoSweepFtueGate.PREFS_NAME, Context.MODE_PRIVATE)
        }
        private val key = GeoSweepFtueGate.KEY_HAS_ACCEPTED_SAFETY_NOTICE
        private var accepted: Boolean? = null

        override fun before() {
            accepted = if (prefs.contains(key)) prefs.getBoolean(key, false) else null
            check(prefs.edit().remove(key).commit())
        }

        override fun after() {
            val editor = prefs.edit()
            accepted?.let { editor.putBoolean(key, it) } ?: editor.remove(key)
            check(editor.commit())
        }
    }).around(composeTestRule)

    @Test
    fun dismissingFtueSafetyNoticeLeavesMapAndHudFunctionalWithoutGps() {
        composeTestRule.onNodeWithText("Safety & Live Data Notice").assertIsDisplayed()
        composeTestRule.onNodeWithText("I Understand").performClick()

        composeTestRule.waitForIdle()
        val notNowNodes = composeTestRule.onAllNodesWithText("Not Now").fetchSemanticsNodes()
        if (notNowNodes.isNotEmpty()) {
            composeTestRule.onNodeWithText("Not Now").performClick()
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Map layers").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Point identify").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Zoom in").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Radar timeline scrubber").assertIsDisplayed()
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
    }
}
