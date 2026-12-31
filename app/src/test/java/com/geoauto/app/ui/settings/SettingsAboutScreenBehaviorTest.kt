package com.geoauto.app.ui.settings

import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import com.geoauto.app.BuildConfig
import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.config.NexradHistoryWindow
import com.geoauto.app.diagnostics.DriveTrackLoggingController
import com.geoauto.app.diagnostics.DriveTrackLoggingState
import com.geoauto.app.diagnostics.DriveTrackPreferenceStore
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
import org.robolectric.shadows.ShadowDialog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class SettingsAboutScreenBehaviorTest {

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

    private val isSwitch = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)

    private fun scrollListToText(text: String, substring: Boolean = false) {
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText(text, substring = substring))
    }

    @Test
    fun themeAndUnitsAndBackButton_updateStateAndFireCallbacks() {
        var themeMode by mutableStateOf(ThemeMode.AUTO)
        var unitSystem by mutableStateOf(MeasurementSystem.IMPERIAL)
        var backClicks = 0

        composeRule.setContent {
            GeoSweepTheme(themeMode) {
                SettingsAboutScreen(
                    themeMode = themeMode,
                    unitSystem = unitSystem,
                    driveTrackState = DriveTrackLoggingState(),
                    versionName = "1.0.1-test",
                    onBack = { backClicks++ },
                    onSelectTheme = { themeMode = it },
                    onSelectUnits = { unitSystem = it },
                    onToggleDriveTracks = {},
                    onExportTracks = {},
                    onDeleteAllTracks = {},
                    onOpenPrivacyPolicy = {},
                    onOpenSafetyDisclaimer = {},
                    onOpenOssLicenses = {},
                )
            }
        }

        composeRule.onNodeWithText("Settings & About").assertIsDisplayed()
        composeRule.onNodeWithText("Auto").assertIsSelected()
        composeRule.onNodeWithText("Night HUD").assertIsNotSelected().performClick()
        composeRule.runOnIdle { assertEquals(ThemeMode.NIGHT_HUD, themeMode) }
        composeRule.onNodeWithText("Night HUD").assertIsSelected()

        composeRule.onNodeWithText("Daylight").assertIsNotSelected().performClick()
        composeRule.runOnIdle { assertEquals(ThemeMode.DAYLIGHT, themeMode) }
        composeRule.onNodeWithText("Daylight").assertIsSelected()

        composeRule.onNodeWithText("Auto").performClick()
        composeRule.runOnIdle { assertEquals(ThemeMode.AUTO, themeMode) }

        scrollListToText("Metric (km)")
        composeRule.onNodeWithText("Imperial (mi)").assertIsSelected()
        composeRule.onNodeWithText("Metric (km)").assertIsNotSelected().performClick()
        composeRule.runOnIdle { assertEquals(MeasurementSystem.METRIC, unitSystem) }
        composeRule.onNodeWithText("Metric (km)").assertIsSelected()

        composeRule.onNodeWithText("Imperial (mi)").performClick()
        composeRule.runOnIdle { assertEquals(MeasurementSystem.IMPERIAL, unitSystem) }

        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.runOnIdle { assertEquals(1, backClicks) }
    }

    @Test
    fun nexradHistoryWindowSelector_updatesSelectionAcrossRange() {
        var selectedWindow by mutableStateOf(NexradHistoryWindow.THIRTY_MINUTES)
        val observedSelections = mutableListOf<NexradHistoryWindow>()

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                SettingsAboutScreen(
                    themeMode = ThemeMode.NIGHT_HUD,
                    unitSystem = MeasurementSystem.IMPERIAL,
                    driveTrackState = DriveTrackLoggingState(),
                    versionName = "1.0.1-test",
                    onBack = {},
                    onSelectTheme = {},
                    onSelectUnits = {},
                    onToggleDriveTracks = {},
                    onExportTracks = {},
                    onDeleteAllTracks = {},
                    onOpenPrivacyPolicy = {},
                    onOpenSafetyDisclaimer = {},
                    onOpenOssLicenses = {},
                    nexradHistoryWindow = selectedWindow,
                    onSelectNexradHistoryWindow = {
                        selectedWindow = it
                        observedSelections += it
                    },
                )
            }
        }

        composeRule.onNode(hasScrollAction())
            .performScrollToNode(hasContentDescription("Default History 30 minutes"))
        composeRule.onNodeWithText("Default History").assertIsDisplayed()
        composeRule.onNodeWithText("-30 min").assertIsDisplayed()

        // Drag slider from right (-30 min) to far left (-6hr)
        composeRule.onNodeWithContentDescription("Default History 30 minutes").performTouchInput {
            swipe(
                start = Offset(width * 0.95f, centerY),
                end = Offset(width * 0.02f, centerY),
                durationMillis = 150L,
            )
        }
        composeRule.runOnIdle {
            assertEquals(NexradHistoryWindow.SIX_HOURS, selectedWindow)
            assertTrue(observedSelections.contains(NexradHistoryWindow.SIX_HOURS))
        }
        composeRule.onNodeWithText("-6hr").assertIsDisplayed()

        // Drag slider back to far right (-30 min)
        composeRule.onNodeWithContentDescription("Default History 6 hours").performTouchInput {
            swipe(
                start = Offset(width * 0.05f, centerY),
                end = Offset(width * 0.98f, centerY),
                durationMillis = 150L,
            )
        }
        composeRule.runOnIdle {
            assertEquals(NexradHistoryWindow.THIRTY_MINUTES, selectedWindow)
        }
        composeRule.onNodeWithText("-30 min").assertIsDisplayed()
    }

    @Test
    fun driveTracksCard_toggleExportAndDeleteConfirmationDialogFlow() {
        var trackState by mutableStateOf(
            DriveTrackLoggingState(enabled = false, fileCount = 0, totalBytes = 0L),
        )
        var feedback by mutableStateOf<String?>(null)
        var exportClicks = 0
        var deleteClicks = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                SettingsAboutScreen(
                    themeMode = ThemeMode.NIGHT_HUD,
                    unitSystem = MeasurementSystem.IMPERIAL,
                    driveTrackState = trackState,
                    versionName = "1.0.1-test",
                    trackFeedbackMessage = feedback,
                    onBack = {},
                    onSelectTheme = {},
                    onSelectUnits = {},
                    onToggleDriveTracks = { enabled -> trackState = trackState.copy(enabled = enabled) },
                    onExportTracks = { exportClicks++ },
                    onDeleteAllTracks = {
                        deleteClicks++
                        trackState = trackState.copy(fileCount = 0, totalBytes = 0L)
                    },
                    onOpenPrivacyPolicy = {},
                    onOpenSafetyDisclaimer = {},
                    onOpenOssLicenses = {},
                )
            }
        }

        scrollListToText("Record RFC 8142 .geojsonl Tracks")
        composeRule.onNodeWithText("Record RFC 8142 .geojsonl Tracks").assertIsDisplayed()
        composeRule.onNodeWithText("Stored on-device only — excluded from cloud backups").assertIsDisplayed()

        // Toggle recording on
        composeRule.onNode(isSwitch).assertIsOff().performClick()
        composeRule.runOnIdle { assertTrue(trackState.enabled) }
        composeRule.onNode(isSwitch).assertIsOn()

        scrollListToText("Delete All Tracks")
        composeRule.onNodeWithText("0 file(s) • 0.0 MB").assertIsDisplayed()
        composeRule.onNodeWithText("Delete All Tracks").assertIsNotEnabled()

        // Export button callback
        composeRule.onNodeWithText("Export Tracks").performClick()
        composeRule.runOnIdle { assertEquals(1, exportClicks) }

        // Populate files + feedback message
        composeRule.runOnIdle {
            trackState = DriveTrackLoggingState(enabled = true, fileCount = 3, totalBytes = 15_360L)
            feedback = "Copied 3 track file(s) (15.0 KB) to clipboard."
        }
        scrollListToText("3 file(s) • 15.0 KB")
        composeRule.onNodeWithText("3 file(s) • 15.0 KB").assertIsDisplayed()
        composeRule.onNodeWithText("Copied 3 track file(s) (15.0 KB) to clipboard.").assertIsDisplayed()

        // Open delete confirmation dialog and cancel
        scrollListToText("Delete All Tracks (3)")
        composeRule.onNodeWithText("Delete All Tracks (3)").assertIsEnabled().performClick()
        composeRule.onNodeWithText("Delete All Drive Tracks?").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Permanently delete 3 local .geojsonl track file(s) (15.0 KB) from on-device storage? This cannot be undone.",
        ).assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.onNodeWithText("Delete All Drive Tracks?").assertDoesNotExist()
        composeRule.runOnIdle { assertEquals(0, deleteClicks) }

        // Re-open dialog and confirm deletion
        composeRule.onNodeWithText("Delete All Tracks (3)").performClick()
        composeRule.onNodeWithText("Delete All").performClick()
        composeRule.onNodeWithText("Delete All Drive Tracks?").assertDoesNotExist()
        composeRule.runOnIdle {
            assertEquals(1, deleteClicks)
            assertEquals(0, trackState.fileCount)
        }
        composeRule.onNodeWithText("Delete All Tracks").assertIsNotEnabled()
    }

    @Test
    fun controllerBackedOverload_togglesExportsToClipboardAndDeletesRealTrackFiles() {
        val app = RuntimeEnvironment.getApplication()
        val logDir = File(app.filesDir, "drive_tracks").apply {
            deleteRecursively()
            mkdirs()
        }
        val prefStore = object : DriveTrackPreferenceStore {
            private var enabled = false
            override fun isEnabled(): Boolean = enabled
            override fun setEnabled(enabled: Boolean) {
                this.enabled = enabled
            }
        }
        val controller = DriveTrackLoggingController(logDir = logDir, preferenceStore = prefStore)

        try {
            composeRule.setContent {
                GeoSweepTheme(ThemeMode.DAYLIGHT) {
                    SettingsAboutScreen(
                        themeMode = ThemeMode.DAYLIGHT,
                        unitSystem = MeasurementSystem.METRIC,
                        driveTrackLoggingController = controller,
                        onBack = {},
                        onSelectTheme = {},
                        onSelectUnits = {},
                        onOpenPrivacyPolicy = {},
                        onOpenSafetyDisclaimer = {},
                        onOpenOssLicenses = {},
                        versionName = "1.0.1-ctrl",
                    )
                }
            }

            // Export when no tracks exist
            scrollListToText("Export Tracks")
            composeRule.onNodeWithText("Export Tracks").performClick()
            scrollListToText("No local drive-track files recorded yet.")
            composeRule.onNodeWithText("No local drive-track files recorded yet.").assertIsDisplayed()

            // Toggle logging on -> clears previous feedback and enables controller
            scrollListToText("Record RFC 8142 .geojsonl Tracks")
            composeRule.onNode(isSwitch).performClick()
            composeRule.runOnIdle {
                assertTrue(controller.state.value.enabled)
                assertTrue(controller.recordLocationIfOptedIn(40.0150, -105.2705, 90f, 12.5f, 1_700_000_000_000L))
            }
            composeRule.onNodeWithText("No local drive-track files recorded yet.").assertDoesNotExist()

            // Export recorded track to clipboard
            scrollListToText("Export Tracks")
            composeRule.onNodeWithText("Export Tracks").performClick()
            scrollListToText("Copied 1 track file(s)", substring = true)
            composeRule.onNodeWithText("Copied 1 track file(s)", substring = true).assertIsDisplayed()

            val clipboard = app.getSystemService(ClipboardManager::class.java)
            assertTrue(
                clipboard?.primaryClip?.getItemAt(0)?.text?.toString().orEmpty().contains("Feature"),
            )

            // Confirm delete removes file and shows deletion feedback
            scrollListToText("Delete All Tracks (1)")
            composeRule.onNodeWithText("Delete All Tracks (1)").performClick()
            composeRule.onNodeWithText("Delete All").performClick()
            composeRule.runOnIdle { assertEquals(0, controller.state.value.fileCount) }
            scrollListToText("Deleted 1 local drive-track file(s).")
            composeRule.onNodeWithText("Deleted 1 local drive-track file(s).").assertIsDisplayed()
        } finally {
            logDir.deleteRecursively()
        }
    }

    @Test
    fun bottomPrivacyAttributionAndToolsLinks_fireCallbacksWhenScrolledIntoView() {
        var privacyClicks = 0
        var safetyClicks = 0
        var ossClicks = 0
        var offlineClicks = 0
        var diagnosticsClicks = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                SettingsAboutScreen(
                    themeMode = ThemeMode.NIGHT_HUD,
                    unitSystem = MeasurementSystem.IMPERIAL,
                    driveTrackState = DriveTrackLoggingState(),
                    versionName = "1.0.1-links",
                    onBack = {},
                    onSelectTheme = {},
                    onSelectUnits = {},
                    onToggleDriveTracks = {},
                    onExportTracks = {},
                    onDeleteAllTracks = {},
                    onOpenPrivacyPolicy = { privacyClicks++ },
                    onOpenSafetyDisclaimer = { safetyClicks++ },
                    onOpenOssLicenses = { ossClicks++ },
                    onOpenOfflineBasemaps = { offlineClicks++ },
                    onOpenDiagnostics = { diagnosticsClicks++ },
                )
            }
        }

        scrollListToText("Zero Ad SDKs • Zero Analytics • On-Device GPS")
        composeRule.onNodeWithText("Zero Ad SDKs • Zero Analytics • On-Device GPS").assertIsDisplayed()
        scrollListToText("GeoSweep v1.0.1-links")
        composeRule.onNodeWithText("GeoSweep v1.0.1-links").assertIsDisplayed()

        scrollListToText("Privacy Policy")
        composeRule.onNodeWithText("Privacy Policy").performClick()

        scrollListToText("Safety Disclaimer")
        composeRule.onNodeWithText("Safety Disclaimer").performClick()

        scrollListToText("Open-Source Licenses")
        composeRule.onNodeWithText("Open-Source Licenses").performClick()

        scrollListToText("Offline Basemaps")
        composeRule.onNodeWithText("TOOLS & DIAGNOSTICS").assertIsDisplayed()
        composeRule.onNodeWithText("Offline Basemaps").performClick()
        scrollListToText("Network & Cache Diagnostics")
        composeRule.onNodeWithText("Network & Cache Diagnostics").performClick()

        composeRule.runOnIdle {
            assertEquals(1, privacyClicks)
            assertEquals(1, safetyClicks)
            assertEquals(1, ossClicks)
            assertEquals(1, offlineClicks)
            assertEquals(1, diagnosticsClicks)
        }
    }

    @Test
    fun toolsSection_omittedWhenBothCallbacksNullAndRendersSingleRowWhenOneProvided() {
        var showOffline by mutableStateOf(false)
        var showDiagnostics by mutableStateOf(false)
        var offlineClicks = 0
        var diagnosticsClicks = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                SettingsAboutScreen(
                    themeMode = ThemeMode.DAYLIGHT,
                    unitSystem = MeasurementSystem.IMPERIAL,
                    driveTrackState = DriveTrackLoggingState(),
                    versionName = "1.0.1",
                    onBack = {},
                    onSelectTheme = {},
                    onSelectUnits = {},
                    onToggleDriveTracks = {},
                    onExportTracks = {},
                    onDeleteAllTracks = {},
                    onOpenPrivacyPolicy = {},
                    onOpenSafetyDisclaimer = {},
                    onOpenOssLicenses = {},
                    onOpenOfflineBasemaps = if (showOffline) ({ offlineClicks++ }) else null,
                    onOpenDiagnostics = if (showDiagnostics) ({ diagnosticsClicks++ }) else null,
                )
            }
        }

        scrollListToText("Open-Source Licenses")
        composeRule.onNodeWithText("TOOLS & DIAGNOSTICS").assertDoesNotExist()

        // Enable only Offline Basemaps
        composeRule.runOnIdle { showOffline = true }
        scrollListToText("Offline Basemaps")
        composeRule.onNodeWithText("TOOLS & DIAGNOSTICS").assertIsDisplayed()
        composeRule.onNodeWithText("Offline Basemaps").performClick()
        composeRule.onNodeWithText("Network & Cache Diagnostics").assertDoesNotExist()

        // Switch to only Diagnostics
        composeRule.runOnIdle {
            showOffline = false
            showDiagnostics = true
        }
        scrollListToText("Network & Cache Diagnostics")
        composeRule.onNodeWithText("Network & Cache Diagnostics").performClick()
        composeRule.onNodeWithText("Offline Basemaps").assertDoesNotExist()

        composeRule.runOnIdle {
            assertEquals(1, offlineClicks)
            assertEquals(1, diagnosticsClicks)
        }
    }

    @Test
    fun controllerBackedOverload_reportsEmptyDeleteWhenFilesVanishAndClearsFeedbackOnDisable() {
        val app = RuntimeEnvironment.getApplication()
        val logDir = File(app.filesDir, "drive_tracks").apply {
            deleteRecursively()
            mkdirs()
        }
        val prefStore = object : DriveTrackPreferenceStore {
            private var enabled = true
            override fun isEnabled(): Boolean = enabled
            override fun setEnabled(enabled: Boolean) {
                this.enabled = enabled
            }
        }
        val controller = DriveTrackLoggingController(logDir = logDir, preferenceStore = prefStore)
        assertTrue(controller.recordLocationIfOptedIn(40.0150, -105.2705, 90f, 12.5f, 1_700_000_000_000L))

        var offlineClicks = 0
        var diagnosticsClicks = 0
        var selectedWindow by mutableStateOf(NexradHistoryWindow.THREE_HOURS)

        try {
            composeRule.setContent {
                GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                    SettingsAboutScreen(
                        themeMode = ThemeMode.NIGHT_HUD,
                        unitSystem = MeasurementSystem.IMPERIAL,
                        driveTrackLoggingController = controller,
                        onBack = {},
                        onSelectTheme = {},
                        onSelectUnits = {},
                        onOpenPrivacyPolicy = {},
                        onOpenSafetyDisclaimer = {},
                        onOpenOssLicenses = {},
                        onOpenOfflineBasemaps = { offlineClicks++ },
                        onOpenDiagnostics = { diagnosticsClicks++ },
                        nexradHistoryWindow = selectedWindow,
                        onSelectNexradHistoryWindow = { selectedWindow = it },
                    )
                }
            }

            // Default versionName and non-default nexradHistoryWindow pass through controller overload
            scrollListToText("-3hr")
            composeRule.onNodeWithText("-3hr").assertIsDisplayed()
            scrollListToText("GeoSweep v${BuildConfig.VERSION_NAME}")
            composeRule.onNodeWithText("GeoSweep v${BuildConfig.VERSION_NAME}").assertIsDisplayed()

            scrollListToText("Offline Basemaps")
            composeRule.onNodeWithText("Offline Basemaps").performClick()
            scrollListToText("Network & Cache Diagnostics")
            composeRule.onNodeWithText("Network & Cache Diagnostics").performClick()
            composeRule.runOnIdle {
                assertEquals(1, offlineClicks)
                assertEquals(1, diagnosticsClicks)
            }

            // Open delete confirmation while 1 file is in state, then remove files externally before confirming
            scrollListToText("Delete All Tracks (1)")
            composeRule.onNodeWithText("Delete All Tracks (1)").performClick()
            composeRule.onNodeWithText("Delete All Drive Tracks?").assertIsDisplayed()
            logDir.listFiles()?.forEach { it.delete() }

            composeRule.onNodeWithText("Delete All").performClick()
            composeRule.runOnIdle { assertEquals(0, controller.state.value.fileCount) }
            scrollListToText("No local drive-track files to delete.")
            composeRule.onNodeWithText("No local drive-track files to delete.").assertIsDisplayed()

            // Toggling logging off clears prior feedback and updates controller state
            scrollListToText("Record RFC 8142 .geojsonl Tracks")
            composeRule.onNode(isSwitch).assertIsOn().performClick()
            composeRule.runOnIdle { assertFalse(controller.state.value.enabled) }
            composeRule.onNode(isSwitch).assertIsOff()
            composeRule.onNodeWithText("No local drive-track files to delete.").assertDoesNotExist()
        } finally {
            logDir.deleteRecursively()
        }
    }

    @Test
    fun deleteConfirmationDialog_onDismissRequestClosesDialogWithoutDeleting() {
        var deleteClicks = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                SettingsAboutScreen(
                    themeMode = ThemeMode.NIGHT_HUD,
                    unitSystem = MeasurementSystem.IMPERIAL,
                    driveTrackState = DriveTrackLoggingState(enabled = true, fileCount = 2, totalBytes = 2048L),
                    versionName = "1.0.1-dismiss",
                    onBack = {},
                    onSelectTheme = {},
                    onSelectUnits = {},
                    onToggleDriveTracks = {},
                    onExportTracks = {},
                    onDeleteAllTracks = { deleteClicks++ },
                    onOpenPrivacyPolicy = {},
                    onOpenSafetyDisclaimer = {},
                    onOpenOssLicenses = {},
                )
            }
        }

        scrollListToText("Delete All Tracks (2)")
        composeRule.onNodeWithText("Delete All Tracks (2)").performClick()
        composeRule.onNodeWithText("Delete All Drive Tracks?").assertIsDisplayed()

        composeRule.runOnUiThread {
            val dialog = ShadowDialog.getLatestDialog()
            assertTrue(dialog is ComponentDialog)
            (dialog as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Delete All Drive Tracks?").assertDoesNotExist()
        composeRule.onNodeWithText("Delete All Tracks (2)").assertIsEnabled()
        composeRule.runOnIdle { assertEquals(0, deleteClicks) }
    }

    @Test
    fun trackFeedbackMessage_hidesBlankWhitespaceAndShowsNonBlankText() {
        var feedback by mutableStateOf<String?>("Export ready")

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                SettingsAboutScreen(
                    themeMode = ThemeMode.DAYLIGHT,
                    unitSystem = MeasurementSystem.METRIC,
                    driveTrackState = DriveTrackLoggingState(),
                    versionName = "1.0.1-feedback",
                    trackFeedbackMessage = feedback,
                    onBack = {},
                    onSelectTheme = {},
                    onSelectUnits = {},
                    onToggleDriveTracks = {},
                    onExportTracks = {},
                    onDeleteAllTracks = {},
                    onOpenPrivacyPolicy = {},
                    onOpenSafetyDisclaimer = {},
                    onOpenOssLicenses = {},
                )
            }
        }

        scrollListToText("Export ready")
        composeRule.onNodeWithText("Export ready").assertIsDisplayed()

        composeRule.runOnIdle { feedback = "   " }
        composeRule.onNodeWithText("Export ready").assertDoesNotExist()
        composeRule.onNodeWithText("   ").assertDoesNotExist()

        composeRule.runOnIdle { feedback = "" }
        composeRule.onNodeWithText("0 file(s) • 0.0 MB").assertIsDisplayed()
        composeRule.onNodeWithText("Export ready").assertDoesNotExist()
    }
}
