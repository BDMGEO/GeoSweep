package com.geoauto.app.ui.navigation

import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.geoauto.app.BuildConfig
import com.geoauto.app.config.PortableConfig
import com.geoauto.app.config.PortableConfigCodec
import com.geoauto.app.config.PortableLayerPreset
import com.geoauto.app.config.PortableOgcEndpoint
import com.geoauto.app.config.UnitPreference
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType
import com.geoauto.app.ui.AboutGeoSweepSheet
import com.geoauto.app.ui.SafeModeRecoveryScreen
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class NavAndSheetsBehaviorTest {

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

    private val sampleLayers = listOf(
        MapLayerConfig(
            id = "nexrad",
            name = "NEXRAD Base Reflectivity",
            urlTemplate = "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913/{z}/{y}/{x}.png",
            type = MapLayerType.RASTER,
            cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
            enabled = true,
            opacity = 0.75f,
        ),
        MapLayerConfig(
            id = "hidden_wms",
            name = "Secondary Satellite",
            urlTemplate = "https://tiles.example.org/sat/{z}/{y}/{x}.png",
            type = MapLayerType.RASTER,
            cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
            enabled = false,
            opacity = 0.5f,
        ),
        MapLayerConfig(
            id = "bad_url",
            name = "Fallback Host Layer",
            urlTemplate = "https://fallback.example.org/{z}/{y}/{x}.png",
            type = MapLayerType.RASTER,
            cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
            enabled = true,
            opacity = 0.4f,
        ),
    )

    // -------------------------------------------------------------------------
    // AboutGeoSweepSheet
    // -------------------------------------------------------------------------

    @Test
    fun aboutSheet_rendersLicenseWordingSanitizedEndpointAttributionsAndExternalLinks() {
        val openedUris = mutableListOf<String>()
        var dismissCount = 0
        val fakeUriHandler = object : UriHandler {
            override fun openUri(uri: String) {
                openedUris += uri
            }
        }

        composeRule.setContent {
            CompositionLocalProvider(LocalUriHandler provides fakeUriHandler) {
                GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                    AboutGeoSweepSheet(
                        activeEndpoint = "https://user:secret@ogc.example.org:8443/v1/tiles?token=abc#frag",
                        activeLayers = sampleLayers,
                        playbackSourceLabel = "",
                        onDismiss = { dismissCount++ },
                    )
                }
            }
        }

        composeRule.onNodeWithText("About GeoSweep").assertIsDisplayed()
        composeRule.onNodeWithText("v${BuildConfig.VERSION_NAME}").assertIsDisplayed()
        composeRule.onNodeWithText("Safety & Live Data Notice").performScrollTo().assertIsDisplayed()

        // Endpoint display strips credentials, query, and fragment; blank playback source uses fallback
        composeRule.onNodeWithText("https://ogc.example.org:8443/v1/tiles").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Configured temporal feed").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("• NEXRAD Base Reflectivity (Active) — mesonet.agron.iastate.edu")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("• Secondary Satellite (Hidden) — tiles.example.org")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("• Fallback Host Layer (Active) — fallback.example.org")
            .performScrollTo()
            .assertIsDisplayed()

        // Privacy policy and Terms open external URLs via LocalUriHandler
        composeRule.onNodeWithText("Privacy Policy").performScrollTo().performClick()
        composeRule.onNodeWithText("Terms").performScrollTo().performClick()

        // License wording preserves source-available & PolyForm Noncommercial 1.0.0 terms
        composeRule.onNodeWithText("Open-standards, source-available", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("PolyForm Noncommercial License 1.0.0", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("• MapLibre Native — BSD-2-Clause")
            .performScrollTo()
            .assertIsDisplayed()

        // Close button triggers onDismiss
        composeRule.onNodeWithContentDescription("Close").performScrollTo().performClick()

        composeRule.runOnIdle {
            assertEquals(
                listOf("https://geosweep.app/privacy.html", "https://geosweep.app/terms.html"),
                openedUris,
            )
            assertEquals(1, dismissCount)
        }
    }

    @Test
    fun aboutSheet_exportsSanitizedConfigAndImportsValidOrInvalidJson() {
        val importedConfigs = mutableListOf<PortableConfig>()
        val app = RuntimeEnvironment.getApplication()

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                AboutGeoSweepSheet(
                    activeEndpoint = "https://ogc.example.org/collections/radar",
                    activeLayers = sampleLayers.take(2),
                    playbackSourceLabel = "IEM NEXRAD N0Q (Live 30m)",
                    onImportPortableConfig = { importedConfigs += it },
                    onDismiss = {},
                )
            }
        }

        // Export sanitized portable config to clipboard
        composeRule.onNodeWithText("Copy Sanitized Config JSON").performScrollTo().performClick()
        composeRule.onNodeWithText("Copied reviewed configuration to clipboard.")
            .performScrollTo()
            .assertIsDisplayed()

        val clipboard = app.getSystemService(ClipboardManager::class.java)
        val clip = clipboard?.primaryClip
        assertNotNull(clip)
        assertEquals("GeoSweep Portable Config", clip!!.description.label)
        assertTrue(clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true)
        val exportedDecoded = PortableConfigCodec.decode(clip.getItemAt(0).text.toString())
        assertEquals(1, exportedDecoded.endpoints.size)
        assertEquals("https://ogc.example.org/collections/radar", exportedDecoded.endpoints[0].url)
        assertEquals(2, exportedDecoded.layerPresets.size)

        // Expand Import section
        composeRule.onNodeWithText("Import Config JSON").performScrollTo().performClick()
        composeRule.onNodeWithText("Hide Import Config JSON").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Import").performScrollTo().assertIsNotEnabled()

        // Try importing JSON with credentials/query -> friendly security rejection
        val badCredentialJson = """{"schemaVersion":1,"endpoints":[{"name":"Bad","url":"https://user:pass@ogc.example.org/v1?key=1"}],"layerPresets":[],"unitPreference":"IMPERIAL"}"""
        composeRule.onNodeWithText("Sanitized PortableConfig JSON")
            .performScrollTo()
            .performTextReplacement(badCredentialJson)
        composeRule.onNodeWithText("Import").performScrollTo().assertIsEnabled().performClick()
        composeRule.onNodeWithText(
            "Rejected: URLs must not contain credentials, query parameters, or fragments.",
        ).performScrollTo().assertIsDisplayed()

        // Try malformed JSON -> generic import error message
        composeRule.onNodeWithText("Sanitized PortableConfig JSON")
            .performScrollTo()
            .performTextReplacement("{broken json")
        composeRule.onNodeWithText("Import").performScrollTo().performClick()
        composeRule.onNodeWithText("Could not import config:", substring = true)
            .performScrollTo()
            .assertIsDisplayed()

        // Import valid PortableConfig JSON -> invokes callback and displays counts
        val validJson = PortableConfigCodec.encode(
            PortableConfig(
                endpoints = listOf(PortableOgcEndpoint("Weather OGC", "https://weather.example.org/ogc")),
                layerPresets = listOf(PortableLayerPreset("Radar", enabled = true, opacity = 0.8f)),
                unitPreference = UnitPreference.METRIC,
            ),
        )
        composeRule.onNodeWithText("Sanitized PortableConfig JSON")
            .performScrollTo()
            .performTextReplacement(validJson)
        composeRule.onNodeWithText("Import").performScrollTo().performClick()

        composeRule.onNodeWithText("Imported 1 endpoint(s) and 1 layer preset(s).")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.runOnIdle {
            assertEquals(1, importedConfigs.size)
            assertEquals("https://weather.example.org/ogc", importedConfigs[0].endpoints[0].url)
            assertEquals(UnitPreference.METRIC, importedConfigs[0].unitPreference)
        }

        // Collapse import section
        composeRule.onNodeWithText("Hide Import Config JSON").performScrollTo().performClick()
        composeRule.onNodeWithText("Import Config JSON").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aboutSheet_opaquePathEndpointPromptsReviewDialogBeforeExport() {
        val opaqueUrl = "https://ogc.example.org/tiles/abc123def456ghi789jkl012/radar"
        val app = RuntimeEnvironment.getApplication()

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                AboutGeoSweepSheet(
                    activeEndpoint = opaqueUrl,
                    activeLayers = emptyList(),
                    playbackSourceLabel = "IEM NEXRAD",
                    onImportPortableConfig = null,
                    onDismiss = {},
                )
            }
        }

        // Empty layers list omits Configured Layers header
        composeRule.onNodeWithText("Configured Layers").assertDoesNotExist()

        // Clicking export opens opaque path confirmation AlertDialog
        composeRule.onNodeWithText("Copy Sanitized Config JSON").performScrollTo().performClick()
        composeRule.onNodeWithText("Review endpoint URL path").assertIsDisplayed()

        // Cancel dismisses dialog without exporting
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.onNodeWithText("Review endpoint URL path").assertDoesNotExist()
        composeRule.onNodeWithText("Copied reviewed configuration to clipboard.").assertDoesNotExist()

        // Confirm exports reviewed path to clipboard
        composeRule.onNodeWithText("Copy Sanitized Config JSON").performScrollTo().performClick()
        composeRule.onNodeWithText("Export Reviewed Path").performClick()
        composeRule.onNodeWithText("Review endpoint URL path").assertDoesNotExist()
        composeRule.onNodeWithText("Copied reviewed configuration to clipboard.")
            .performScrollTo()
            .assertIsDisplayed()

        val clipboard = app.getSystemService(ClipboardManager::class.java)
        val exportedJson = clipboard?.primaryClip?.getItemAt(0)?.text?.toString()
        assertNotNull(exportedJson)
        val exportedDecoded = PortableConfigCodec.decode(exportedJson!!)
        assertEquals(listOf(opaqueUrl), exportedDecoded.endpoints.map { it.url })
    }

    @Test
    fun aboutSheet_nonHttpsEndpointShowsExportErrorAndNullImportDisablesButton() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                AboutGeoSweepSheet(
                    activeEndpoint = "http://insecure.example.org/ogc",
                    activeLayers = emptyList(),
                    playbackSourceLabel = "Live",
                    onImportPortableConfig = null,
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithText("Copy Sanitized Config JSON").performScrollTo().performClick()
        composeRule.onNodeWithText("Endpoint URL must use HTTPS", substring = true)
            .performScrollTo()
            .assertIsDisplayed()

        // With null onImportPortableConfig, Import button stays disabled even with non-blank input
        composeRule.onNodeWithText("Import Config JSON").performScrollTo().performClick()
        composeRule.onNodeWithText("Sanitized PortableConfig JSON")
            .performScrollTo()
            .performTextReplacement("{}")
        composeRule.onNodeWithText("Import").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun aboutSheet_blankEndpointDisplaysNotConfigured() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                AboutGeoSweepSheet(
                    activeEndpoint = "ftp://unsupported.example.org/ogc",
                    activeLayers = emptyList(),
                    playbackSourceLabel = "IEM NEXRAD",
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithText("Not configured").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aboutSheet_blankEndpointAndHostFallbackExportsFilteredClampedConfig() {
        val app = RuntimeEnvironment.getApplication()
        val edgeLayers = listOf(
            MapLayerConfig(
                id = "relative_layer",
                name = "Relative Radar",
                urlTemplate = "https://example.org/tiles/{z}/{y}/{x}.png",
                type = MapLayerType.RASTER,
                cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
                enabled = true,
                opacity = 1.0f,
            ),
            MapLayerConfig(
                id = "hidden_secondary",
                name = "Fallback Layer",
                urlTemplate = "https://invalid.example.org/tiles/{z}/{y}/{x}.png",
                type = MapLayerType.RASTER,
                cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
                enabled = false,
                opacity = 0.0f,
            ),
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                AboutGeoSweepSheet(
                    activeEndpoint = "   ",
                    activeLayers = edgeLayers,
                    playbackSourceLabel = "IEM NEXRAD",
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithText("Not configured").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("• Relative Radar (Active) — example.org")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("• Fallback Layer (Hidden) — invalid.example.org")
            .performScrollTo()
            .assertIsDisplayed()

        composeRule.onNodeWithText("Copy Sanitized Config JSON").performScrollTo().performClick()
        composeRule.onNodeWithText("Copied reviewed configuration to clipboard.")
            .performScrollTo()
            .assertIsDisplayed()

        val clipboard = app.getSystemService(ClipboardManager::class.java)
        val exportedJson = clipboard?.primaryClip?.getItemAt(0)?.text?.toString()
        assertNotNull(exportedJson)
        val decoded = PortableConfigCodec.decode(exportedJson!!)
        assertEquals(emptyList<PortableOgcEndpoint>(), decoded.endpoints)
        assertEquals(
            listOf(
                PortableLayerPreset(name = "Relative Radar", enabled = true, opacity = 1.0f),
                PortableLayerPreset(name = "Fallback Layer", enabled = false, opacity = 0.0f),
            ),
            decoded.layerPresets,
        )
    }

    @Test
    fun aboutSheet_editingImportJsonClearsErrorAndSuccessClearsFieldDisablingImport() {
        val importedConfigs = mutableListOf<PortableConfig>()

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                AboutGeoSweepSheet(
                    activeEndpoint = "https://ogc.example.org/collections/radar",
                    activeLayers = emptyList(),
                    playbackSourceLabel = "IEM NEXRAD",
                    onImportPortableConfig = { importedConfigs += it },
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithText("Import Config JSON").performScrollTo().performClick()
        composeRule.onNodeWithText("Sanitized PortableConfig JSON")
            .performScrollTo()
            .performTextReplacement("{broken json")
        composeRule.onNodeWithText("Import").performScrollTo().performClick()
        composeRule.onNodeWithText("Could not import config:", substring = true)
            .performScrollTo()
            .assertIsDisplayed()

        // Editing the JSON field clears the prior import error status
        composeRule.onNodeWithText("Sanitized PortableConfig JSON")
            .performScrollTo()
            .performTextReplacement("{")
        composeRule.onNodeWithText("Could not import config:", substring = true)
            .assertDoesNotExist()

        // Valid import succeeds, clears the input field, and re-disables the Import button
        val emptyValidJson = PortableConfigCodec.encode(
            PortableConfig(
                endpoints = emptyList(),
                layerPresets = emptyList(),
                unitPreference = UnitPreference.IMPERIAL,
            ),
        )
        composeRule.onNodeWithText("Sanitized PortableConfig JSON")
            .performScrollTo()
            .performTextReplacement(emptyValidJson)
        composeRule.onNodeWithText("Import").performScrollTo().assertIsEnabled().performClick()

        composeRule.onNodeWithText("Imported 0 endpoint(s) and 0 layer preset(s).")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("Import").performScrollTo().assertIsNotEnabled()
        composeRule.runOnIdle { assertEquals(1, importedConfigs.size) }
    }

    // -------------------------------------------------------------------------
    // SafeModeRecoveryScreen
    // -------------------------------------------------------------------------

    @Test
    fun safeModeRecoveryScreen_executesAllRecoveryActionsAndUpdatesDoneState_nightHud() {
        var resetCatalogCount = 0
        var clearCacheCount = 0
        var exportDiagnosticsCount = 0
        var restartCount = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                SafeModeRecoveryScreen(
                    onClearVolatileCache = { clearCacheCount++ },
                    onResetToDefaultCatalog = { resetCatalogCount++ },
                    onCopySanitizedDiagnostics = { exportDiagnosticsCount++ },
                    onRestartNormally = { restartCount++ },
                )
            }
        }

        composeRule.onNodeWithText("Safe-Mode Recovery").assertIsDisplayed()
        composeRule.onNodeWithText("Reset Catalog to Defaults").performScrollTo().performClick()
        composeRule.onNodeWithText("Catalog Restored").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Bundled NOAA/NWS, IEM, and Open-Meteo presets restored")
            .performScrollTo()
            .assertIsDisplayed()

        composeRule.onNodeWithText("Clear Ephemeral Tile Cache").performScrollTo().performClick()
        composeRule.onNodeWithText("Ephemeral Cache Cleared").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Live HTTP cache cleared; offline basemaps intact")
            .performScrollTo()
            .assertIsDisplayed()

        composeRule.onNodeWithText("Export Crash Diagnostics").performScrollTo().performClick()
        composeRule.onNodeWithText("Crash Diagnostics Exported").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Redacted local diagnostics copied to clipboard")
            .performScrollTo()
            .assertIsDisplayed()

        composeRule.onNodeWithText("Restart GeoSweep").performScrollTo().performClick()

        composeRule.runOnIdle {
            assertEquals(1, resetCatalogCount)
            assertEquals(1, clearCacheCount)
            assertEquals(1, exportDiagnosticsCount)
            assertEquals(1, restartCount)
        }
    }

    @Test
    fun safeModeRecoveryScreen_rendersAndRestartsInDaylight() {
        var restartCount = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                SafeModeRecoveryScreen(
                    onClearVolatileCache = {},
                    onResetToDefaultCatalog = {},
                    onCopySanitizedDiagnostics = {},
                    onRestartNormally = { restartCount++ },
                )
            }
        }

        composeRule.onNodeWithText("Safe-Mode Recovery").assertIsDisplayed()
        composeRule.onNodeWithText("Restart GeoSweep").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals(1, restartCount) }
    }

    // -------------------------------------------------------------------------
    // GeoSweepNavHost
    // -------------------------------------------------------------------------

    @Test
    fun navHost_routesAcrossAllScreensAndHandlesBackButtons() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                GeoSweepNavHost(
                    isSafeMode = false,
                    mainMapContent = { onOpenCustomOgc, onOpenOffline, onOpenSettings ->
                        Column {
                            Text("Route: MainMap")
                            Button(onClick = onOpenCustomOgc) { Text("Go Custom OGC") }
                            Button(onClick = onOpenOffline) { Text("Go Offline") }
                            Button(onClick = onOpenSettings) { Text("Go Settings") }
                        }
                    },
                    customOgcContent = { onBack ->
                        Column {
                            Text("Route: CustomOgc")
                            Button(onClick = onBack) { Text("Back From OGC") }
                        }
                    },
                    offlineBasemapsContent = { onBack ->
                        Column {
                            Text("Route: OfflineBasemaps")
                            Button(onClick = onBack) { Text("Back From Offline") }
                        }
                    },
                    settingsAboutContent = { onBack, onOpenOffline ->
                        Column {
                            Text("Route: SettingsAbout")
                            Button(onClick = onBack) { Text("Back From Settings") }
                            Button(onClick = onOpenOffline) { Text("Settings To Offline") }
                        }
                    },
                    safeModeRecoveryContent = { Text("Route: SafeMode") },
                )
            }
        }

        // Initial route: MAIN_MAP
        composeRule.onNodeWithText("Route: MainMap").assertIsDisplayed()

        // MAIN_MAP -> CUSTOM_OGC_SERVER -> MAIN_MAP
        composeRule.onNodeWithText("Go Custom OGC").performClick()
        composeRule.onNodeWithText("Route: CustomOgc").assertIsDisplayed()
        composeRule.onNodeWithText("Route: MainMap").assertDoesNotExist()
        composeRule.onNodeWithText("Back From OGC").performClick()
        composeRule.onNodeWithText("Route: MainMap").assertIsDisplayed()

        // MAIN_MAP -> OFFLINE_BASEMAPS -> MAIN_MAP
        composeRule.onNodeWithText("Go Offline").performClick()
        composeRule.onNodeWithText("Route: OfflineBasemaps").assertIsDisplayed()
        composeRule.onNodeWithText("Back From Offline").performClick()
        composeRule.onNodeWithText("Route: MainMap").assertIsDisplayed()

        // MAIN_MAP -> SETTINGS_ABOUT -> MAIN_MAP
        composeRule.onNodeWithText("Go Settings").performClick()
        composeRule.onNodeWithText("Route: SettingsAbout").assertIsDisplayed()
        composeRule.onNodeWithText("Back From Settings").performClick()
        composeRule.onNodeWithText("Route: MainMap").assertIsDisplayed()

        // MAIN_MAP -> SETTINGS_ABOUT -> OFFLINE_BASEMAPS -> MAIN_MAP
        composeRule.onNodeWithText("Go Settings").performClick()
        composeRule.onNodeWithText("Settings To Offline").performClick()
        composeRule.onNodeWithText("Route: OfflineBasemaps").assertIsDisplayed()
        composeRule.onNodeWithText("Back From Offline").performClick()
        composeRule.onNodeWithText("Route: MainMap").assertIsDisplayed()
    }

    @Test
    fun navHost_systemBackPressReturnsToMainMapFromSubRoutesAndPassesThroughOnMainMap() {
        var backDispatcher: OnBackPressedDispatcher? = null
        var parentBackHandledCount = 0

        composeRule.setContent {
            backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            BackHandler(enabled = true) { parentBackHandledCount++ }
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                GeoSweepNavHost(
                    isSafeMode = false,
                    mainMapContent = { onOpenCustomOgc, _, onOpenSettings ->
                        Column {
                            Text("Route: MainMap")
                            Button(onClick = onOpenCustomOgc) { Text("Go Custom OGC") }
                            Button(onClick = onOpenSettings) { Text("Go Settings") }
                        }
                    },
                    customOgcContent = { Text("Route: CustomOgc") },
                    offlineBasemapsContent = { Text("Route: OfflineBasemaps") },
                    settingsAboutContent = { _, _ -> Text("Route: SettingsAbout") },
                    safeModeRecoveryContent = { Text("Route: SafeMode") },
                )
            }
        }

        // Navigate to Custom OGC and press system back -> returns to MainMap
        composeRule.onNodeWithText("Go Custom OGC").performClick()
        composeRule.onNodeWithText("Route: CustomOgc").assertIsDisplayed()
        composeRule.runOnIdle { backDispatcher!!.onBackPressed() }
        composeRule.onNodeWithText("Route: MainMap").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(0, parentBackHandledCount) }

        // Navigate to Settings and press system back -> returns to MainMap
        composeRule.onNodeWithText("Go Settings").performClick()
        composeRule.onNodeWithText("Route: SettingsAbout").assertIsDisplayed()
        composeRule.runOnIdle { backDispatcher!!.onBackPressed() }
        composeRule.onNodeWithText("Route: MainMap").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(0, parentBackHandledCount) }

        // System back on MainMap is NOT consumed by GeoSweepNavHost -> parent BackHandler receives it
        composeRule.runOnIdle { backDispatcher!!.onBackPressed() }
        composeRule.runOnIdle { assertEquals(1, parentBackHandledCount) }
    }

    @Test
    fun navHost_safeModeRendersRecoveryAndSwitchesToMainMapWhenCleared() {
        var safeMode by mutableStateOf(true)

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                GeoSweepNavHost(
                    isSafeMode = safeMode,
                    mainMapContent = { _, _, _ -> Text("Route: MainMap") },
                    customOgcContent = { Text("Route: CustomOgc") },
                    offlineBasemapsContent = { Text("Route: OfflineBasemaps") },
                    settingsAboutContent = { _, _ -> Text("Route: SettingsAbout") },
                    safeModeRecoveryContent = { Text("Route: SafeMode") },
                )
            }
        }

        composeRule.onNodeWithText("Route: SafeMode").assertIsDisplayed()
        composeRule.onNodeWithText("Route: MainMap").assertDoesNotExist()

        composeRule.runOnIdle { safeMode = false }
        composeRule.onNodeWithText("Route: MainMap").assertIsDisplayed()
        composeRule.onNodeWithText("Route: SafeMode").assertDoesNotExist()
    }

    @Test
    fun navHost_systemBackFromOfflineBasemapsReturnsToMainMapAndSafeModeInterruptsSubRoute() {
        var backDispatcher: OnBackPressedDispatcher? = null
        var safeMode by mutableStateOf(false)

        composeRule.setContent {
            backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                GeoSweepNavHost(
                    isSafeMode = safeMode,
                    mainMapContent = { onOpenCustomOgc, _, onOpenSettings ->
                        Column {
                            Text("Route: MainMap")
                            Button(onClick = onOpenCustomOgc) { Text("Go Custom OGC") }
                            Button(onClick = onOpenSettings) { Text("Go Settings") }
                        }
                    },
                    customOgcContent = { Text("Route: CustomOgc") },
                    offlineBasemapsContent = { Text("Route: OfflineBasemaps") },
                    settingsAboutContent = { _, onOpenOffline ->
                        Column {
                            Text("Route: SettingsAbout")
                            Button(onClick = onOpenOffline) { Text("Settings To Offline") }
                        }
                    },
                    safeModeRecoveryContent = { Text("Route: SafeMode") },
                )
            }
        }

        // MAIN_MAP -> SETTINGS_ABOUT -> OFFLINE_BASEMAPS -> system back returns to MAIN_MAP
        composeRule.onNodeWithText("Go Settings").performClick()
        composeRule.onNodeWithText("Settings To Offline").performClick()
        composeRule.onNodeWithText("Route: OfflineBasemaps").assertIsDisplayed()
        composeRule.runOnIdle { backDispatcher!!.onBackPressed() }
        composeRule.onNodeWithText("Route: MainMap").assertIsDisplayed()

        // Navigate to a sub-route, then activating safe mode preempts with recovery screen
        composeRule.onNodeWithText("Go Custom OGC").performClick()
        composeRule.onNodeWithText("Route: CustomOgc").assertIsDisplayed()
        composeRule.runOnIdle { safeMode = true }
        composeRule.onNodeWithText("Route: SafeMode").assertIsDisplayed()
        composeRule.onNodeWithText("Route: CustomOgc").assertDoesNotExist()
    }
}
