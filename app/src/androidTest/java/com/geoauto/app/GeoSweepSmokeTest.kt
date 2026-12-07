package com.geoauto.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.geoauto.app.ui.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GeoSweepSmokeTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun dismissingFtueSafetyNoticeLeavesMapAndHudFunctionalWithoutGps() {
        val acceptNodes = composeTestRule.onAllNodesWithText("I Understand").fetchSemanticsNodes()
        if (acceptNodes.isNotEmpty()) {
            composeTestRule.onNodeWithText("Safety & Live Data Notice").assertIsDisplayed()
            composeTestRule.onNodeWithText("I Understand").performClick()
        }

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
    }
}
