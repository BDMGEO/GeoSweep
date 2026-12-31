package com.geoauto.app.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.ui.navigation.GeoSweepNavHost
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class MainActivityComposeAndStateTest {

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

    private fun invokeRingsFitZoomForMetrics(
        widthPixels: Int,
        heightPixels: Int,
        density: Float,
        latitude: Double,
        unitSystem: MeasurementSystem,
    ): Double {
        val method = Class.forName("com.geoauto.app.ui.MainActivityKt").getDeclaredMethod(
            "ringsFitZoomForMetrics",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
            Double::class.javaPrimitiveType,
            MeasurementSystem::class.java,
        )
        method.isAccessible = true
        return method.invoke(null, widthPixels, heightPixels, density, latitude, unitSystem) as Double
    }

    private fun invokeFormatLocalHourMinute(context: Context, instant: Instant): String {
        val method = Class.forName("com.geoauto.app.ui.MainActivityKt").getDeclaredMethod(
            "formatLocalHourMinute",
            Context::class.java,
            Instant::class.java,
        )
        method.isAccessible = true
        return method.invoke(null, context, instant) as String
    }

    @Test
    fun formatTimelineOffset_formatsMinutesAndExactHourMultiples() {
        assertEquals("-0m", formatTimelineOffset(0L))
        assertEquals("-1m", formatTimelineOffset(-1L))
        assertEquals("-15m", formatTimelineOffset(-15L))
        assertEquals("-30m", formatTimelineOffset(-30L))
        assertEquals("-59m", formatTimelineOffset(-59L))
        assertEquals("-1h", formatTimelineOffset(-60L))
        assertEquals("-90m", formatTimelineOffset(-90L))
        assertEquals("-2h", formatTimelineOffset(-120L))
        assertEquals("-6h", formatTimelineOffset(-360L))
        // Absolute value is used for positive offsets as well.
        assertEquals("-1h", formatTimelineOffset(60L))
        assertEquals("-45m", formatTimelineOffset(45L))
    }

    @Test
    fun isEdrRetryableError_matchesPrefixAndTimeoutCaseInsensitively() {
        assertTrue(isEdrRetryableError("EDR Error: HTTP 503"))
        assertTrue(isEdrRetryableError("edr error: upstream unavailable"))
        assertTrue(isEdrRetryableError("EDR timeout — tap to retry"))
        assertTrue(isEdrRetryableError("Request failed due to edr TIMEOUT"))

        assertFalse(isEdrRetryableError(""))
        assertFalse(isEdrRetryableError("Temperature: 21.4 °C"))
        assertFalse(isEdrRetryableError("Upstream EDR Error: 500"))
        assertFalse(isEdrRetryableError("No telemetry available"))
    }

    @Test
    fun recommendedHudTimeoutMillis_returnsAtLeastBaseTimeoutOnApi35() {
        val context = RuntimeEnvironment.getApplication()
        assertTrue(recommendedHudTimeoutMillis(context) >= 5_000L)
        assertTrue(recommendedHudTimeoutMillis(context, 8_000L) >= 8_000L)
        assertTrue(recommendedHudTimeoutMillis(context, 1_500L) >= 1_500L)
    }

    @Test
    fun ringsFitZoomForMetrics_scalesAcrossViewportsDensitiesLatitudesAndUnits() {
        val phoneImperial = invokeRingsFitZoomForMetrics(
            widthPixels = 1080,
            heightPixels = 2400,
            density = 3f,
            latitude = 40.0,
            unitSystem = MeasurementSystem.IMPERIAL,
        )
        val phoneMetric = invokeRingsFitZoomForMetrics(
            widthPixels = 1080,
            heightPixels = 2400,
            density = 3f,
            latitude = 40.0,
            unitSystem = MeasurementSystem.METRIC,
        )
        assertTrue(phoneImperial.isFinite() && phoneImperial in 3.0..16.0)
        assertTrue(phoneMetric.isFinite() && phoneMetric in 3.0..16.0)

        val tabletZoom = invokeRingsFitZoomForMetrics(
            widthPixels = 2400,
            heightPixels = 1600,
            density = 2f,
            latitude = 40.0,
            unitSystem = MeasurementSystem.IMPERIAL,
        )
        assertTrue("Larger viewport should fit rings at a higher zoom level", tabletZoom > phoneImperial)

        val equatorZoom = invokeRingsFitZoomForMetrics(
            widthPixels = 1080,
            heightPixels = 2400,
            density = 3f,
            latitude = 0.0,
            unitSystem = MeasurementSystem.METRIC,
        )
        val highLatZoom = invokeRingsFitZoomForMetrics(
            widthPixels = 1080,
            heightPixels = 2400,
            density = 3f,
            latitude = 75.0,
            unitSystem = MeasurementSystem.METRIC,
        )
        assertTrue("High latitude Web Mercator scale requires lower zoom than equator", highLatZoom < equatorZoom)

        // Zero or negative density falls back safely to 1f without NaN.
        val zeroDensityZoom = invokeRingsFitZoomForMetrics(
            widthPixels = 720,
            heightPixels = 1280,
            density = 0f,
            latitude = 40.0,
            unitSystem = MeasurementSystem.IMPERIAL,
        )
        val negativeDensityZoom = invokeRingsFitZoomForMetrics(
            widthPixels = 720,
            heightPixels = 1280,
            density = -2f,
            latitude = 40.0,
            unitSystem = MeasurementSystem.IMPERIAL,
        )
        assertTrue(zeroDensityZoom.isFinite() && zeroDensityZoom in 3.0..16.0)
        assertEquals(zeroDensityZoom, negativeDensityZoom, 0.0001)
    }

    @Test
    fun formatLocalHourMinute_respects12HourAnd24HourSystemSetting() {
        val context = RuntimeEnvironment.getApplication()
        val instant = Instant.parse("2026-06-15T18:30:00Z")
        val previous = Settings.System.getString(context.contentResolver, Settings.System.TIME_12_24)
        try {
            Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "24")
            val expected24 = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
                .withZone(ZoneId.systemDefault())
                .format(instant)
            assertEquals(expected24, invokeFormatLocalHourMinute(context, instant))

            Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "12")
            val expected12 = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())
                .withZone(ZoneId.systemDefault())
                .format(instant)
            assertEquals(expected12, invokeFormatLocalHourMinute(context, instant))
        } finally {
            Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, previous)
        }
    }

    @Test
    fun safeModeRecoveryScreen_invokesAllRecoveryActionsAndMarksCompletedStates() {
        var clearCacheClicks = 0
        var resetCatalogClicks = 0
        var exportDiagnosticsClicks = 0
        var restartClicks = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                SafeModeRecoveryScreen(
                    onClearVolatileCache = { clearCacheClicks += 1 },
                    onResetToDefaultCatalog = { resetCatalogClicks += 1 },
                    onCopySanitizedDiagnostics = { exportDiagnosticsClicks += 1 },
                    onRestartNormally = { restartClicks += 1 },
                )
            }
        }

        composeRule.onNodeWithText("Reset Catalog to Defaults").performScrollTo().performClick()
        composeRule.onNodeWithText("Catalog Restored").performScrollTo().assertIsDisplayed()
        assertEquals(1, resetCatalogClicks)

        composeRule.onNodeWithText("Clear Ephemeral Tile Cache").performScrollTo().performClick()
        composeRule.onNodeWithText("Ephemeral Cache Cleared").performScrollTo().assertIsDisplayed()
        assertEquals(1, clearCacheClicks)

        composeRule.onNodeWithText("Export Crash Diagnostics").performScrollTo().performClick()
        composeRule.onNodeWithText("Crash Diagnostics Exported").performScrollTo().assertIsDisplayed()
        assertEquals(1, exportDiagnosticsClicks)

        composeRule.onNodeWithText("Restart GeoSweep").performScrollTo().performClick()
        assertEquals(1, restartClicks)
    }

    @Test
    fun geoSweepNavHost_navigatesAcrossPhoneRoutesAndBackToMainMap() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                GeoSweepNavHost(
                    isSafeMode = false,
                    mainMapContent = { onOpenCustomOgc, onOpenOfflineBasemaps, onOpenSettings ->
                        Column {
                            Text("MainMapStub")
                            Button(onClick = onOpenCustomOgc) { Text("OpenCustomOgc") }
                            Button(onClick = onOpenOfflineBasemaps) { Text("OpenOffline") }
                            Button(onClick = onOpenSettings) { Text("OpenSettings") }
                        }
                    },
                    customOgcContent = { onBack ->
                        Column {
                            Text("CustomOgcStub")
                            Button(onClick = onBack) { Text("BackFromOgc") }
                        }
                    },
                    offlineBasemapsContent = { onBack ->
                        Column {
                            Text("OfflineStub")
                            Button(onClick = onBack) { Text("BackFromOffline") }
                        }
                    },
                    settingsAboutContent = { onBack, onOpenOffline ->
                        Column {
                            Text("SettingsStub")
                            Button(onClick = onOpenOffline) { Text("SettingsToOffline") }
                            Button(onClick = onBack) { Text("BackFromSettings") }
                        }
                    },
                    safeModeRecoveryContent = { Text("SafeModeStub") },
                )
            }
        }

        composeRule.onNodeWithText("MainMapStub").assertIsDisplayed()

        composeRule.onNodeWithText("OpenCustomOgc").performClick()
        composeRule.onNodeWithText("CustomOgcStub").assertIsDisplayed()
        composeRule.onNodeWithText("BackFromOgc").performClick()
        composeRule.onNodeWithText("MainMapStub").assertIsDisplayed()

        composeRule.onNodeWithText("OpenOffline").performClick()
        composeRule.onNodeWithText("OfflineStub").assertIsDisplayed()
        composeRule.onNodeWithText("BackFromOffline").performClick()
        composeRule.onNodeWithText("MainMapStub").assertIsDisplayed()

        composeRule.onNodeWithText("OpenSettings").performClick()
        composeRule.onNodeWithText("SettingsStub").assertIsDisplayed()
        composeRule.onNodeWithText("SettingsToOffline").performClick()
        composeRule.onNodeWithText("OfflineStub").assertIsDisplayed()
        composeRule.onNodeWithText("BackFromOffline").performClick()
        composeRule.onNodeWithText("MainMapStub").assertIsDisplayed()
    }

    @Test
    fun geoSweepNavHost_inSafeModeRendersOnlyRecoverySlot() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                GeoSweepNavHost(
                    isSafeMode = true,
                    mainMapContent = { _, _, _ -> Text("MainMapStub") },
                    customOgcContent = { Text("CustomOgcStub") },
                    offlineBasemapsContent = { Text("OfflineStub") },
                    settingsAboutContent = { _, _ -> Text("SettingsStub") },
                    safeModeRecoveryContent = { Text("SafeModeStub") },
                )
            }
        }

        composeRule.onNodeWithText("SafeModeStub").assertIsDisplayed()
        composeRule.onNodeWithText("MainMapStub").assertDoesNotExist()
    }
}
