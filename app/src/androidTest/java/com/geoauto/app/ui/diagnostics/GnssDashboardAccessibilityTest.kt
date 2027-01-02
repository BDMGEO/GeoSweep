package com.geoauto.app.ui.diagnostics

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import com.geoauto.app.location.ConstellationStats
import com.geoauto.app.location.GnssConstellation
import com.geoauto.app.location.GnssMonitorState
import com.geoauto.app.location.GnssSignal
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Exercises accessibility semantics with fixture data. No receiver or location permission required. */
class GnssDashboardAccessibilityTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun compactDashboardSupportsLargeTypeAndSkyplotActions() {
        var scale by mutableFloatStateOf(1.5f)
        val fixture = GnssMonitorState.Active(
            4, 4, null, 32.5f, listOf(ConstellationStats(GnssConstellation.GPS, 4, 4)), 0L,
            (1..4).map { GnssSignal("GPS", it, 30f + it, 15f * it, 80f * it, true, 1575.42e6f) },
        )
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                    GnssDiagnosticsCard(fixture, "gps", 10f, Modifier.verticalScroll(rememberScrollState()))
                }
            }
        }
        for (factor in listOf(1.5f, 2f)) {
            compose.runOnIdle { scale = factor }
            compose.onNodeWithText("32.5 dB-Hz").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Warm Lock").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Skyplot").performScrollTo().performClick()
            val chart = compose.onNodeWithContentDescription("Polar skyplot.", substring = true)
            chart.performScrollTo().assertIsDisplayed()
            val actions = chart.fetchSemanticsNode().config[SemanticsActions.CustomActions]
            compose.runOnIdle {
                assertTrue(actions.single { it.label == "Inspect strongest satellite" }.action())
                assertTrue(actions.single { it.label == "Read DOP geometry" }.action())
            }
            compose.onNodeWithText("GPS 4", substring = true).performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Overview").performScrollTo().performClick()
        }
    }
}
