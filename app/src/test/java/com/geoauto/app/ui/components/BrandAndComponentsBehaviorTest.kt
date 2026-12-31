package com.geoauto.app.ui.components

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import com.geoauto.app.R
import com.geoauto.app.config.NexradHistoryWindow
import com.geoauto.app.ui.theme.DarkGeoSweepExtendedColors
import com.geoauto.app.ui.theme.GeoSweepDarkColorScheme
import com.geoauto.app.ui.theme.GeoSweepExtendedColors
import com.geoauto.app.ui.theme.GeoSweepIcons
import com.geoauto.app.ui.theme.GeoSweepLightColorScheme
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.LightGeoSweepExtendedColors
import com.geoauto.app.ui.theme.StatusLiveGreen
import com.geoauto.app.ui.theme.StatusStaleAmber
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class BrandAndComponentsBehaviorTest {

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

    // --- GeoSweepBrandComponents ---

    @Test
    fun brandComponents_emblemGlassCardStatusPillAndSectionHeader_renderBothThemes() {
        var mode by mutableStateOf(ThemeMode.NIGHT_HUD)

        composeRule.setContent {
            GeoSweepTheme(mode) {
                Column(modifier = Modifier.width(360.dp)) {
                    GeoSweepEmblem(size = 48.dp)
                    HudGlassCard(
                        shape = RoundedCornerShape(16.dp),
                        contentPadding = PaddingValues(12.dp),
                    ) {
                        HudSectionHeader(
                            title = "Radar Layers",
                            icon = GeoSweepIcons.RadarSweep,
                            subtitle = "Real-time OGC tiles",
                            trailing = { Text("Edit") },
                        )
                        HudSectionHeader(
                            title = "Minimal Header",
                            subtitle = "   ",
                        )
                        Row {
                            HudStatusPill(text = "LIVE", color = StatusLiveGreen, showDot = true)
                            HudStatusPill(text = "CACHED", color = StatusStaleAmber, showDot = false)
                        }
                    }
                }
            }
        }

        for (theme in listOf(ThemeMode.NIGHT_HUD, ThemeMode.DAYLIGHT)) {
            mode = theme
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Radar Layers").assertIsDisplayed()
            composeRule.onNodeWithText("Real-time OGC tiles").assertIsDisplayed()
            composeRule.onNodeWithText("Edit").assertIsDisplayed()
            composeRule.onNodeWithText("Minimal Header").assertIsDisplayed()
            composeRule.onNodeWithText("LIVE").assertIsDisplayed()
            composeRule.onNodeWithText("CACHED").assertIsDisplayed()
        }
    }

    @Test
    fun geoSweepAnimatedLogo_honorsReducedMotionAndHandlesDecodeFallbackAndRawRes() {
        val context = RuntimeEnvironment.getApplication()
        val resolver = context.contentResolver
        val originalScale = runCatching {
            Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)

        try {
            // Reduced motion (scale = 0f) falls back to static GeoSweepEmblem with semantics
            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
            var rawRes by mutableStateOf(R.raw.geosweep_logo_animated)
            var compositionPass by mutableIntStateOf(0)

            composeRule.setContent {
                GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                    key(compositionPass) {
                        Column {
                            GeoSweepAnimatedLogo(
                                rawResId = rawRes,
                                contentDescription = "GeoSweep Reduced Motion Logo",
                                size = 64.dp,
                            )
                        }
                    }
                }
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("GeoSweep Reduced Motion Logo").assertIsDisplayed()

            // Re-enable animations and force fresh composition so remember(context) re-reads setting:
            // invalid resource (rawResId = 0) exercises decode failure fallback, then real raw WebP
            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            rawRes = 0
            compositionPass = 1
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("GeoSweep Reduced Motion Logo").assertIsDisplayed()

            rawRes = R.raw.geosweep_logo_animated
            compositionPass = 2
            composeRule.waitForIdle()
        } finally {
            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, originalScale)
        }
    }

    // --- LiveStatusPill ---

    @Test
    fun liveStatusPill_rendersLiveStaleOfflineAndHandlesClickAndSemantics() {
        var status by mutableStateOf(RadarFreshnessStatus.LIVE)
        var timestamp by mutableStateOf("19:55 UTC")
        var clickable by mutableStateOf(true)
        var clicks = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                LiveStatusPill(
                    status = status,
                    timestampText = timestamp,
                    onClick = if (clickable) ({ clicks++ }) else null,
                )
            }
        }
        composeRule.waitForIdle()

        // LIVE + clickable
        composeRule.onNodeWithText("LIVE")
            .assertIsDisplayed()
            .assertHasClickAction()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "LIVE 19:55 UTC"))
            .performClick()
        assertEquals(1, clicks)

        // STALE
        status = RadarFreshnessStatus.STALE
        timestamp = "-35m"
        composeRule.waitForIdle()
        composeRule.onNodeWithText("STALE")
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "STALE -35m"))

        // OFFLINE + non-clickable
        status = RadarFreshnessStatus.OFFLINE
        timestamp = "No signal"
        clickable = false
        composeRule.waitForIdle()
        composeRule.onNodeWithText("OFFLINE")
            .assertIsDisplayed()
            .assertHasNoClickAction()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "OFFLINE No signal"))
    }

    // --- NexradHistorySelector ---

    @Test
    fun nexradHistorySelector_rendersCompactAndFullModesAndSelectsWindows() {
        var selected by mutableStateOf(NexradHistoryWindow.THIRTY_MINUTES)
        var compact by mutableStateOf(false)
        val selections = mutableListOf<NexradHistoryWindow>()

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Box(modifier = Modifier.width(340.dp)) {
                    NexradHistorySelector(
                        selectedWindow = selected,
                        onSelect = {
                            selected = it
                            selections.add(it)
                        },
                        compact = compact,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Full mode shows title, subtitle, and badge
        composeRule.onNodeWithText("Default History").assertIsDisplayed()
        composeRule.onNodeWithText("Default live radar loop window (5-minute UTC scans)").assertIsDisplayed()
        composeRule.onNodeWithText("-30 min").assertIsDisplayed()

        // Swipe left toward -6hr
        composeRule.onNodeWithContentDescription("Default History 30 minutes")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "30 minutes"))
            .performTouchInput {
                swipeLeft(startX = width * 0.95f, endX = width * 0.02f)
            }
        composeRule.waitForIdle()
        assertEquals(NexradHistoryWindow.SIX_HOURS, selected)
        assertTrue(selections.contains(NexradHistoryWindow.SIX_HOURS))
        composeRule.onNodeWithText("-6hr").assertIsDisplayed()

        // Click near center selects -3hr, then swipe right back to -30 min
        composeRule.onNodeWithContentDescription("Default History 6 hours")
            .performTouchInput { click(Offset(width * 0.5f, centerY)) }
        composeRule.waitForIdle()
        assertEquals(NexradHistoryWindow.THREE_HOURS, selected)
        composeRule.onNodeWithText("-3hr").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Default History 3 hours")
            .performTouchInput { swipeRight(startX = width * 0.5f, endX = width * 0.98f) }
        composeRule.waitForIdle()
        assertEquals(NexradHistoryWindow.THIRTY_MINUTES, selected)

        // External state change updates slider via LaunchedEffect + compact mode hides subtitle
        compact = true
        selected = NexradHistoryWindow.TWO_HOURS
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Default live radar loop window (5-minute UTC scans)").assertDoesNotExist()
        composeRule.onNodeWithText("-2hr").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Default History 2 hours").assertIsDisplayed()
    }

    // --- GeoSweepIcons ---

    @Test
    fun geoSweepIcons_all22VectorsHaveValidDimensionsPathsAndRenderInCompose() {
        val allIcons = listOf(
            "RadarSweep" to GeoSweepIcons.RadarSweep,
            "Layers" to GeoSweepIcons.Layers,
            "OfflineCloud" to GeoSweepIcons.OfflineCloud,
            "NetworkPulse" to GeoSweepIcons.NetworkPulse,
            "Crosshair" to GeoSweepIcons.Crosshair,
            "CompassNorth" to GeoSweepIcons.CompassNorth,
            "NavigationArrow" to GeoSweepIcons.NavigationArrow,
            "RangeRings" to GeoSweepIcons.RangeRings,
            "Play" to GeoSweepIcons.Play,
            "Pause" to GeoSweepIcons.Pause,
            "Recenter" to GeoSweepIcons.Recenter,
            "InfoShield" to GeoSweepIcons.InfoShield,
            "Refresh" to GeoSweepIcons.Refresh,
            "CheckCircle" to GeoSweepIcons.CheckCircle,
            "WarningAmber" to GeoSweepIcons.WarningAmber,
            "ChevronUp" to GeoSweepIcons.ChevronUp,
            "ChevronDown" to GeoSweepIcons.ChevronDown,
            "Delete" to GeoSweepIcons.Delete,
            "Close" to GeoSweepIcons.Close,
            "LockKey" to GeoSweepIcons.LockKey,
            "ContentCopy" to GeoSweepIcons.ContentCopy,
            "Speed" to GeoSweepIcons.Speed,
        )

        assertEquals(22, allIcons.size)
        for ((expectedName, icon) in allIcons) {
            assertEquals(expectedName, icon.name)
            assertEquals(24.dp, icon.defaultWidth)
            assertEquals(24.dp, icon.defaultHeight)
            assertEquals(24f, icon.viewportWidth, 0.001f)
            assertEquals(24f, icon.viewportHeight, 0.001f)
            assertTrue("Icon $expectedName should contain vector nodes", icon.root.size > 0)
        }

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Row {
                    allIcons.forEach { (name, vector) ->
                        Icon(imageVector = vector, contentDescription = name)
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("RadarSweep").assertExists()
        composeRule.onNodeWithContentDescription("Speed").assertExists()
    }

    // --- Theme.kt ---

    @Test
    fun geoSweepTheme_nightHudAndDaylightModesApplyExpectedSchemesAndTokens() {
        var mode by mutableStateOf(ThemeMode.NIGHT_HUD)
        var capturedScheme: ColorScheme? = null
        var capturedExtended: GeoSweepExtendedColors? = null
        var capturedTokens: GeoSweepExtendedColors? = null

        composeRule.setContent {
            GeoSweepTheme(themeMode = mode) {
                capturedScheme = MaterialTheme.colorScheme
                capturedExtended = GeoSweepTheme.extendedColors
                capturedTokens = GeoSweepThemeTokens.colors
                Text("Theme probe")
            }
        }
        composeRule.waitForIdle()
        assertEquals(GeoSweepDarkColorScheme, capturedScheme)
        assertEquals(DarkGeoSweepExtendedColors, capturedExtended)
        assertEquals(DarkGeoSweepExtendedColors, capturedTokens)

        mode = ThemeMode.DAYLIGHT
        composeRule.waitForIdle()
        assertEquals(GeoSweepLightColorScheme, capturedScheme)
        assertEquals(LightGeoSweepExtendedColors, capturedExtended)
        assertEquals(LightGeoSweepExtendedColors, capturedTokens)
    }

    @Test
    @Config(qualifiers = "notnight")
    fun geoSweepTheme_autoModeInSystemLight_appliesDaylightScheme() {
        var capturedScheme: ColorScheme? = null
        var capturedExtended: GeoSweepExtendedColors? = null

        composeRule.setContent {
            GeoSweepTheme(themeMode = ThemeMode.AUTO) {
                capturedScheme = MaterialTheme.colorScheme
                capturedExtended = GeoSweepTheme.extendedColors
                Text("Auto light probe")
            }
        }
        composeRule.waitForIdle()
        assertEquals(GeoSweepLightColorScheme, capturedScheme)
        assertEquals(LightGeoSweepExtendedColors, capturedExtended)
    }

    @Test
    @Config(qualifiers = "night")
    fun geoSweepTheme_autoModeInSystemDark_appliesNightHudScheme() {
        var capturedScheme: ColorScheme? = null
        var capturedExtended: GeoSweepExtendedColors? = null

        composeRule.setContent {
            GeoSweepTheme(themeMode = ThemeMode.AUTO) {
                capturedScheme = MaterialTheme.colorScheme
                capturedExtended = GeoSweepTheme.extendedColors
                Text("Auto dark probe")
            }
        }
        composeRule.waitForIdle()
        assertEquals(GeoSweepDarkColorScheme, capturedScheme)
        assertEquals(DarkGeoSweepExtendedColors, capturedExtended)
    }

    // --- GeoSweepBrandComponents (additional branch coverage) ---

    @Test
    @Config(sdk = [27], application = android.app.Application::class)
    fun geoSweepAnimatedLogo_preApi28WithAnimationsEnabled_fallsBackToStaticEmblem() {
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        val originalScale = runCatching {
            Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)

        try {
            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

            composeRule.setContent {
                GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                    GeoSweepAnimatedLogo(
                        rawResId = R.raw.geosweep_logo_animated,
                        contentDescription = "Pre-P Fallback Logo",
                    )
                }
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("Pre-P Fallback Logo").assertIsDisplayed()
        } finally {
            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, originalScale)
        }
    }

    @Test
    fun geoSweepAnimatedLogo_updatesDescriptionSwitchesFallbackAndDisposesCleanly() {
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        val originalScale = runCatching {
            Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)

        try {
            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            var showLogo by mutableStateOf(true)
            var rawRes by mutableStateOf(R.raw.geosweep_logo_animated)
            var description by mutableStateOf("Initial Animated Logo")

            composeRule.setContent {
                GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                    Column {
                        if (showLogo) {
                            GeoSweepAnimatedLogo(
                                rawResId = rawRes,
                                contentDescription = description,
                            )
                        }
                        Text("Host Footer")
                    }
                }
            }
            composeRule.waitForIdle()

            // Recompose same AndroidView / node with updated contentDescription
            description = "Updated Animated Logo"
            composeRule.waitForIdle()

            // Invalid resource fails ImageDecoder and switches to static GeoSweepEmblem fallback
            rawRes = 0
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("Updated Animated Logo").assertIsDisplayed()

            // Re-select animated raw asset, then remove from composition to trigger onDispose/onRelease
            rawRes = R.raw.geosweep_logo_animated
            composeRule.waitForIdle()
            showLogo = false
            composeRule.waitForIdle()

            composeRule.onNodeWithContentDescription("Updated Animated Logo").assertDoesNotExist()
            composeRule.onNodeWithText("Host Footer").assertIsDisplayed()
        } finally {
            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, originalScale)
        }
    }

    @Test
    fun brandComponents_emblemClampDefaultsAndSectionHeaderNullEmptyBranches() {
        var dynamicSubtitle by mutableStateOf<String?>("Active feed")
        var showTrailing by mutableStateOf(true)

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                Column(modifier = Modifier.width(320.dp)) {
                    GeoSweepEmblem()
                    GeoSweepEmblem(size = 12.dp)
                    HudGlassCard {
                        HudStatusPill(text = "CONNECTED", color = StatusLiveGreen)
                        HudSectionHeader(
                            title = "Icon Only Header",
                            icon = GeoSweepIcons.Layers,
                            subtitle = null,
                        )
                        HudSectionHeader(
                            title = "Empty Subtitle Action",
                            subtitle = "",
                            trailing = { Text("Run") },
                        )
                        HudSectionHeader(
                            title = "Dynamic Header",
                            subtitle = dynamicSubtitle,
                            trailing = if (showTrailing) ({ Text("Clear") }) else null,
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("CONNECTED").assertIsDisplayed()
        composeRule.onNodeWithText("Icon Only Header").assertIsDisplayed()
        composeRule.onNodeWithText("Empty Subtitle Action").assertIsDisplayed()
        composeRule.onNodeWithText("Run").assertIsDisplayed()
        composeRule.onNodeWithText("Dynamic Header").assertIsDisplayed()
        composeRule.onNodeWithText("Active feed").assertIsDisplayed()
        composeRule.onNodeWithText("Clear").assertIsDisplayed()

        dynamicSubtitle = null
        showTrailing = false
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Active feed").assertDoesNotExist()
        composeRule.onNodeWithText("Clear").assertDoesNotExist()
        composeRule.onNodeWithText("Dynamic Header").assertIsDisplayed()
    }
}
