package com.geoauto.app.ui.ftue

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import com.geoauto.app.ui.FtuePreferencesStorage
import com.geoauto.app.ui.FtueStep
import com.geoauto.app.ui.FtueUiState
import com.geoauto.app.ui.GeoSweepFtueGate
import com.geoauto.app.ui.LocationResolution
import com.geoauto.app.ui.NotificationPrompt
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class GeoSweepFtueOverlayBehaviorTest {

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

    private class FakePermissionResultRegistry(
        private val onMultiplePermissions: (Array<String>) -> Map<String, Boolean> = { emptyMap() },
        private val onSinglePermission: (String) -> Boolean = { false },
    ) : ActivityResultRegistry() {
        val requestedMultiple = mutableListOf<List<String>>()
        val requestedSingle = mutableListOf<String>()

        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) {
            when (input) {
                is Array<*> -> {
                    val perms = input.filterIsInstance<String>().toTypedArray()
                    requestedMultiple += perms.toList()
                    @Suppress("UNCHECKED_CAST")
                    dispatchResult(requestCode, onMultiplePermissions(perms) as O)
                }
                is String -> {
                    requestedSingle += input
                    @Suppress("UNCHECKED_CAST")
                    dispatchResult(requestCode, onSinglePermission(input) as O)
                }
            }
        }
    }

    private fun registryOwner(registry: ActivityResultRegistry): ActivityResultRegistryOwner =
        object : ActivityResultRegistryOwner {
            override val activityResultRegistry: ActivityResultRegistry = registry
        }

    @Test
    fun safetyNoticeModal_scrollAndAcceptTransitionsToLocationRationale() {
        val storage = InMemoryFtueStorage()
        val gate = GeoSweepFtueGate(storage)

        composeRule.setContent {
            val state by gate.state.collectAsState()
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                GeoSweepFtueOverlay(
                    gate = gate,
                    state = state,
                    hasLocationPermission = false,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Safety & Live Data Notice").assertIsDisplayed()
        composeRule.onNodeWithText("Drive Safely", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("I Understand").performClick()
        composeRule.waitForIdle()

        assertTrue(gate.hasAcceptedSafetyNotice())
        assertEquals(FtueStep.LocationRationale(LocationResolution.CAN_RETRY), gate.state.value.step)
        composeRule.onNodeWithText("Safety & Live Data Notice").assertDoesNotExist()
        composeRule.onNodeWithText("Enable Live GPS & Range Rings?").assertIsDisplayed()
    }

    @Test
    fun safetyNoticeModal_acceptWithLocationAlreadyGrantedTransitionsToLocationGranted() {
        val gate = GeoSweepFtueGate(InMemoryFtueStorage())

        composeRule.setContent {
            val state by gate.state.collectAsState()
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                GeoSweepFtueOverlay(
                    gate = gate,
                    state = state,
                    hasLocationPermission = true,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("I Understand").performClick()
        composeRule.waitForIdle()

        assertEquals(FtueStep.LocationGranted, gate.state.value.step)
        composeRule.onNodeWithText("Enable Live GPS & Range Rings?").assertDoesNotExist()
        composeRule.onNodeWithText("GPS off — viewing map and radar").assertDoesNotExist()
    }

    @Test
    fun locationRationale_confirmingRequestsPermissionsAndGrantsLocation() {
        val gate = GeoSweepFtueGate(InMemoryFtueStorage())
        gate.onSafetyAccepted(hasLocationPermission = false)
        var grantedCallbackCount = 0
        val registry = FakePermissionResultRegistry(
            onMultiplePermissions = {
                mapOf(
                    Manifest.permission.ACCESS_FINE_LOCATION to true,
                    Manifest.permission.ACCESS_COARSE_LOCATION to true,
                )
            },
        )

        composeRule.setContent {
            val state by gate.state.collectAsState()
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner(registry)) {
                GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                    GeoSweepFtueOverlay(
                        gate = gate,
                        state = state,
                        hasLocationPermission = false,
                        onLocationPermissionGranted = { grantedCallbackCount++ },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Enable Live GPS & Range Rings?").assertIsDisplayed()
        composeRule.onNodeWithText("Continue").performClick()
        composeRule.waitForIdle()

        assertEquals(1, registry.requestedMultiple.size)
        assertTrue(Manifest.permission.ACCESS_FINE_LOCATION in registry.requestedMultiple.single())
        assertTrue(Manifest.permission.ACCESS_COARSE_LOCATION in registry.requestedMultiple.single())
        assertEquals(FtueStep.LocationGranted, gate.state.value.step)
        assertEquals(1, grantedCallbackCount)
    }

    @Test
    fun locationRationale_deniedPermissionShowsSettingsBannerWithoutCallback() {
        val gate = GeoSweepFtueGate(InMemoryFtueStorage())
        gate.onSafetyAccepted(hasLocationPermission = false)
        var grantedCallbackCount = 0
        val registry = FakePermissionResultRegistry(
            onMultiplePermissions = {
                mapOf(
                    Manifest.permission.ACCESS_FINE_LOCATION to false,
                    Manifest.permission.ACCESS_COARSE_LOCATION to false,
                )
            },
        )

        composeRule.setContent {
            val state by gate.state.collectAsState()
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner(registry)) {
                GeoSweepTheme(ThemeMode.DAYLIGHT) {
                    GeoSweepFtueOverlay(
                        gate = gate,
                        state = state,
                        hasLocationPermission = false,
                        onLocationPermissionGranted = { grantedCallbackCount++ },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Continue").performClick()
        composeRule.waitForIdle()

        assertEquals(0, grantedCallbackCount)
        assertEquals(FtueStep.GpsOff(LocationResolution.OPEN_SETTINGS), gate.state.value.step)
        composeRule.onNodeWithText("GPS off — viewing map and radar").assertIsDisplayed()
        composeRule.onNodeWithText("Settings").assertIsDisplayed()
    }

    @Test
    fun locationRationale_notNowShowsNonBlockingBannerAndEnableGpsReopensRationale() {
        val gate = GeoSweepFtueGate(InMemoryFtueStorage())
        gate.onSafetyAccepted(hasLocationPermission = false)

        composeRule.setContent {
            val state by gate.state.collectAsState()
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Box(modifier = Modifier.width(360.dp)) {
                    GeoSweepFtueOverlay(
                        gate = gate,
                        state = state,
                        hasLocationPermission = false,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Not Now").performClick()
        composeRule.waitForIdle()

        assertEquals(FtueStep.GpsOff(LocationResolution.CAN_RETRY), gate.state.value.step)
        composeRule.onNodeWithText("GPS off — viewing map and radar").assertIsDisplayed()
        composeRule.onNodeWithText("Enable GPS").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Enable GPS for Range Rings").performClick()
        composeRule.waitForIdle()

        assertEquals(FtueStep.LocationRationale(LocationResolution.CAN_RETRY), gate.state.value.step)
        composeRule.onNodeWithText("Enable Live GPS & Range Rings?").assertIsDisplayed()
    }

    @Test
    fun gpsOffBanner_permanentlyDeniedLaunchesAppPermissionSettings() {
        val app = RuntimeEnvironment.getApplication()
        val shadowApp = Shadows.shadowOf(app)
        // Drain any prior started activities.
        while (shadowApp.nextStartedActivity != null) { /* drain */ }

        val gate = GeoSweepFtueGate(InMemoryFtueStorage())
        gate.onSafetyAccepted(hasLocationPermission = false)
        gate.onLocationRationaleConfirmed()
        gate.onLocationPermissionResult(granted = false, shouldShowRequestRationale = false)

        composeRule.setContent {
            val state by gate.state.collectAsState()
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                Box(modifier = Modifier.width(360.dp)) {
                    GeoSweepFtueOverlay(
                        gate = gate,
                        state = state,
                        hasLocationPermission = false,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Settings").performClick()
        composeRule.waitForIdle()

        val startedIntent = shadowApp.nextStartedActivity
        assertNotNull(startedIntent)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, startedIntent!!.action)
        assertEquals("package:${app.packageName}", startedIntent.dataString)
    }

    @Test
    fun notificationRationale_allowRequestsPostNotificationsAndNotifiesReady() {
        val gate = GeoSweepFtueGate(InMemoryFtueStorage())
        gate.onSafetyAccepted(hasLocationPermission = true)
        assertFalse(gate.onStartForegroundTrackingRequested(needsNotificationPermission = true))
        var foregroundReadyCount = 0
        val registry = FakePermissionResultRegistry(onSinglePermission = { true })

        composeRule.setContent {
            val state by gate.state.collectAsState()
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner(registry)) {
                GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                    GeoSweepFtueOverlay(
                        gate = gate,
                        state = state,
                        hasLocationPermission = true,
                        onForegroundTrackingReady = { foregroundReadyCount++ },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Active GPS & Auto Indicator").assertIsDisplayed()
        composeRule.onNodeWithText("Allow").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(Manifest.permission.POST_NOTIFICATIONS), registry.requestedSingle)
        assertEquals(NotificationPrompt.IDLE, gate.state.value.notificationPrompt)
        assertEquals(1, foregroundReadyCount)
    }

    @Test
    fun notificationRationale_skipDismissesWithoutRequestAndNotifiesReady() {
        val gate = GeoSweepFtueGate(InMemoryFtueStorage())
        gate.onSafetyAccepted(hasLocationPermission = true)
        gate.onStartForegroundTrackingRequested(needsNotificationPermission = true)
        var foregroundReadyCount = 0
        val registry = FakePermissionResultRegistry()

        composeRule.setContent {
            val state by gate.state.collectAsState()
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner(registry)) {
                GeoSweepTheme(ThemeMode.DAYLIGHT) {
                    GeoSweepFtueOverlay(
                        gate = gate,
                        state = state,
                        hasLocationPermission = true,
                        onForegroundTrackingReady = { foregroundReadyCount++ },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Active GPS & Auto Indicator").assertIsDisplayed()
        composeRule.onNodeWithText("Skip").performClick()
        composeRule.waitForIdle()

        assertTrue(registry.requestedSingle.isEmpty())
        assertEquals(NotificationPrompt.IDLE, gate.state.value.notificationPrompt)
        assertEquals(1, foregroundReadyCount)
    }

    @Test
    fun noOpStepsAndStandaloneComposables_renderCleanlyAcrossThemes() {
        val gate = GeoSweepFtueGate(InMemoryFtueStorage())
        var bannerClicks = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                GeoSweepFtueOverlay(
                    gate = gate,
                    state = FtueUiState(step = FtueStep.SafetyAcceptedPendingSync),
                    hasLocationPermission = false,
                )
                GeoSweepFtueOverlay(
                    gate = gate,
                    state = FtueUiState(step = FtueStep.RequestingLocationPermission(LocationResolution.CAN_RETRY)),
                    hasLocationPermission = false,
                )
                GeoSweepFtueOverlay(
                    gate = gate,
                    state = FtueUiState(step = FtueStep.LocationGranted),
                    hasLocationPermission = true,
                )
            }
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                Box(modifier = Modifier.width(360.dp).padding(8.dp)) {
                    GpsOffBanner(
                        permanentlyDenied = false,
                        onActionClick = { bannerClicks++ },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Enable GPS").performClick()
        assertEquals(1, bannerClicks)
    }

    @Test
    fun locationRationale_coarseOnlyPermissionGrantsLocationAndUsesDefaultPermissionCheck() {
        val gate = GeoSweepFtueGate(InMemoryFtueStorage())
        gate.onSafetyAccepted(hasLocationPermission = false)
        var grantedCallbackCount = 0
        val registry = FakePermissionResultRegistry(
            onMultiplePermissions = {
                mapOf(
                    Manifest.permission.ACCESS_FINE_LOCATION to false,
                    Manifest.permission.ACCESS_COARSE_LOCATION to true,
                )
            },
        )

        composeRule.setContent {
            val state by gate.state.collectAsState()
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner(registry)) {
                GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                    GeoSweepFtueOverlay(
                        gate = gate,
                        state = state,
                        onLocationPermissionGranted = { grantedCallbackCount++ },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Enable Live GPS & Range Rings?").assertIsDisplayed()
        composeRule.onNodeWithText("Continue").performClick()
        composeRule.waitForIdle()

        assertEquals(1, registry.requestedMultiple.size)
        assertEquals(FtueStep.LocationGranted, gate.state.value.step)
        assertEquals(1, grantedCallbackCount)
    }

    @Test
    fun rationaleDialogs_onDismissRequestDismissesLocationAndNotificationPrompts() {
        val gate = GeoSweepFtueGate(InMemoryFtueStorage())
        gate.onSafetyAccepted(hasLocationPermission = false)
        var foregroundReadyCount = 0
        val registry = FakePermissionResultRegistry()

        composeRule.setContent {
            val state by gate.state.collectAsState()
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner(registry)) {
                GeoSweepTheme(ThemeMode.DAYLIGHT) {
                    Box(modifier = Modifier.width(360.dp)) {
                        GeoSweepFtueOverlay(
                            gate = gate,
                            state = state,
                            hasLocationPermission = false,
                            onForegroundTrackingReady = { foregroundReadyCount++ },
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Enable Live GPS & Range Rings?").assertIsDisplayed()
        composeRule.runOnUiThread {
            val dialog = ShadowDialog.getLatestDialog()
            assertTrue(dialog is ComponentDialog)
            (dialog as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()

        assertEquals(FtueStep.GpsOff(LocationResolution.CAN_RETRY), gate.state.value.step)
        composeRule.onNodeWithText("Enable Live GPS & Range Rings?").assertDoesNotExist()
        composeRule.onNodeWithText("GPS off — viewing map and radar").assertIsDisplayed()

        composeRule.runOnIdle {
            gate.onLocationPermissionResult(granted = true, shouldShowRequestRationale = false)
            assertFalse(gate.onStartForegroundTrackingRequested(needsNotificationPermission = true))
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Active GPS & Auto Indicator").assertIsDisplayed()
        composeRule.runOnUiThread {
            val dialog = ShadowDialog.getLatestDialog()
            assertTrue(dialog is ComponentDialog)
            (dialog as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()

        assertEquals(NotificationPrompt.IDLE, gate.state.value.notificationPrompt)
        composeRule.onNodeWithText("Active GPS & Auto Indicator").assertDoesNotExist()
        assertTrue(registry.requestedSingle.isEmpty())
        assertEquals(1, foregroundReadyCount)
    }

    @Test
    @Config(sdk = [32], application = android.app.Application::class)
    fun preTiramisu_notificationRationaleIsHiddenAndConfirmCompletesWithoutLauncher() {
        val gate = GeoSweepFtueGate(InMemoryFtueStorage())
        gate.onSafetyAccepted(hasLocationPermission = true)
        assertFalse(gate.onStartForegroundTrackingRequested(needsNotificationPermission = true))
        var foregroundReadyCount = 0
        val registry = FakePermissionResultRegistry()

        composeRule.setContent {
            val state by gate.state.collectAsState()
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner(registry)) {
                GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                    GeoSweepFtueOverlay(
                        gate = gate,
                        state = state,
                        hasLocationPermission = true,
                        onForegroundTrackingReady = { foregroundReadyCount++ },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Active GPS & Auto Indicator").assertDoesNotExist()
        assertEquals(NotificationPrompt.SHOWING_RATIONALE, gate.state.value.notificationPrompt)

        composeRule.runOnIdle {
            gate.onNotificationRationaleConfirmed()
        }
        composeRule.waitForIdle()

        assertTrue(registry.requestedSingle.isEmpty())
        assertEquals(NotificationPrompt.IDLE, gate.state.value.notificationPrompt)
        assertEquals(1, foregroundReadyCount)
    }
}
