package com.geoauto.app.ui.ogc

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.core.app.ActivityOptionsCompat
import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.config.PortableConfig
import com.geoauto.app.config.PortableConfigCodec
import com.geoauto.app.config.PortableLayerPreset
import com.geoauto.app.config.PortableOgcEndpoint
import com.geoauto.app.config.UnitPreference
import com.geoauto.app.data.network.AndroidKeystoreOgcCredentialProvider
import com.geoauto.app.data.network.OgcEndpointDiscoveryClient
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType
import com.geoauto.app.ui.DeepLinkTarget
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class CustomOgcServerScreenBehaviorTest {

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

    private val passwordFieldMatcher = SemanticsMatcher.keyIsDefined(SemanticsProperties.Password)
    private val plainTextFieldMatcher = hasSetTextAction() and !passwordFieldMatcher

    private class FakeIntentResultRegistry(
        private val onLaunchIntent: (Intent) -> ActivityResult?,
    ) : ActivityResultRegistry() {
        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) {
            val result = onLaunchIntent(input as Intent)
            if (result != null) {
                @Suppress("UNCHECKED_CAST")
                dispatchResult(requestCode, result as O)
            }
        }
    }

    private fun registryOwner(registry: ActivityResultRegistry): ActivityResultRegistryOwner =
        object : ActivityResultRegistryOwner {
            override val activityResultRegistry: ActivityResultRegistry = registry
        }

    private fun registerExternalScannerActivity() {
        val app = RuntimeEnvironment.getApplication()
        val scannerComponent = ComponentName(
            "com.google.zxing.client.android",
            "com.google.zxing.client.android.CaptureActivity",
        )
        val shadowPm = Shadows.shadowOf(app.packageManager)
        shadowPm.addActivityIfNotPresent(scannerComponent)
        shadowPm.addIntentFilterForActivity(
            scannerComponent,
            IntentFilter("com.google.zxing.client.android.SCAN").apply {
                addCategory(Intent.CATEGORY_DEFAULT)
            },
        )
    }

    private fun fakeOkHttpClient(handler: (okhttp3.Request) -> Response): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain -> handler(chain.request()) })
            .build()

    private fun jsonResponse(request: okhttp3.Request, code: Int, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "ERR")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    @Test
    fun urlValidation_rejectsInlineCredsCleartextAndQuerySecretsAndAcceptsValidTiles() {
        var backClicks = 0
        val saved = mutableListOf<ValidatedEndpoint>()

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                CustomOgcServerScreen(
                    initialUrl = "",
                    discoveryClientFactory = { OgcEndpointDiscoveryClient(OkHttpClient(), it) },
                    onBack = { backClicks++ },
                    onSaveAndConnect = { saved += it },
                )
            }
        }
        composeRule.waitForIdle()

        // Inline credentials rejected.
        composeRule.onNode(plainTextFieldMatcher)
            .performTextReplacement("https://user:secret@gis.example.org/ogc")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Discover Collections").assertIsNotEnabled()
        composeRule.onNodeWithText("Save and Connect").assertIsNotEnabled()

        // Non-loopback cleartext HTTP rejected.
        composeRule.onNode(plainTextFieldMatcher)
            .performTextReplacement("http://gis.example.org/collections/radar/tiles/{z}/{y}/{x}")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Discover Collections").assertIsNotEnabled()
        composeRule.onNodeWithText("Save and Connect").assertIsNotEnabled()

        // Misordered tile template rejected while discovery remains available for base URL.
        composeRule.onNode(plainTextFieldMatcher)
            .performTextReplacement("https://gis.example.org/collections/radar/tiles/{z}/{x}/{y}")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Valid WebMercatorQuad").assertDoesNotExist()
        composeRule.onNodeWithText("Discover Collections").assertIsEnabled()
        composeRule.onNodeWithText("Save and Connect").assertIsNotEnabled()

        // Base URL with query params cannot save as tile template; discovery strips query string.
        composeRule.onNode(plainTextFieldMatcher)
            .performTextReplacement("https://gis.example.org/ogc?api_key=abc")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Valid WebMercatorQuad").assertDoesNotExist()
        composeRule.onNodeWithText("Discover Collections").assertIsEnabled()
        composeRule.onNodeWithText("Save and Connect").assertIsNotEnabled()

        // OGC {tileMatrixSetId}/{tileMatrix}/{tileRow}/{tileCol} template normalizes to Valid WebMercatorQuad.
        composeRule.onNode(plainTextFieldMatcher)
            .performTextReplacement("https://gis.example.org/collections/radar/tiles/{tileMatrixSetId}/{tileMatrix}/{tileRow}/{tileCol}")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Valid WebMercatorQuad").assertIsDisplayed()
        composeRule.onNodeWithText("Save and Connect").assertIsEnabled()

        // Loopback 127.0.0.1 HTTP tile template allowed.
        composeRule.onNode(plainTextFieldMatcher)
            .performTextReplacement("http://127.0.0.1:8080/collections/radar/tiles/{z}/{y}/{x}")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Valid WebMercatorQuad").assertIsDisplayed()
        composeRule.onNodeWithText("Save and Connect").assertIsEnabled()

        // Valid HTTPS tile template saves ValidatedEndpoint.Tiles.
        composeRule.onNode(plainTextFieldMatcher)
            .performTextReplacement("https://gis.example.org/collections/radar/tiles/{z}/{y}/{x}")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Valid WebMercatorQuad").assertIsDisplayed()
        composeRule.onNodeWithText("Save and Connect").performClick()

        assertEquals(1, saved.size)
        val tiles = saved.single() as ValidatedEndpoint.Tiles
        assertEquals("https://gis.example.org/collections/radar/tiles/{z}/{y}/{x}", tiles.layer.urlTemplate)
        assertEquals("https://gis.example.org", tiles.baseUrl)

        composeRule.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, backClicks)
    }

    @Test
    fun discovery_populatesCollectionsAndSupportsCollectionAndTileSelection() {
        val collectionsJson = """
            {
              "collections": [
                {
                  "id": "radar",
                  "title": "Radar Mosaic",
                  "description": "Live CONUS reflectivity tiles",
                  "links": [
                    {
                      "href": "/collections/radar/tiles/{tileMatrixSetId}/{tileMatrix}/{tileRow}/{tileCol}",
                      "rel": "tiles",
                      "type": "image/png"
                    }
                  ]
                },
                {
                  "id": "surface_obs",
                  "links": []
                }
              ]
            }
        """.trimIndent()
        val client = fakeOkHttpClient { req -> jsonResponse(req, 200, collectionsJson) }
        val saved = mutableListOf<ValidatedEndpoint>()

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                CustomOgcServerScreen(
                    initialUrl = "https://gis.example.org/ogc",
                    discoveryClientFactory = { endpoint -> OgcEndpointDiscoveryClient(client, endpoint) },
                    onBack = {},
                    onSaveAndConnect = { saved += it },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Discover Collections").performClick()
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodesWithText("Discovered Collections (2)").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("Radar Mosaic").assertIsDisplayed()
        composeRule.onNodeWithText("Live CONUS reflectivity tiles").assertIsDisplayed()
        composeRule.onNodeWithText("surface_obs").performScrollTo().assertIsDisplayed()

        // Selecting a collection without tile links connects as ValidatedEndpoint.Collection.
        composeRule.onNodeWithText("surface_obs").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Save and Connect").assertIsEnabled().performClick()
        assertEquals(
            ValidatedEndpoint.Collection("https://gis.example.org/ogc", "surface_obs"),
            saved.last(),
        )

        // Selecting a collection with tile links infers WebMercatorQuad tile template.
        composeRule.onNodeWithText("Radar Mosaic").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Valid WebMercatorQuad").assertIsDisplayed()
        composeRule.onNodeWithText("Save and Connect").performClick()
        val tiles = saved.last() as ValidatedEndpoint.Tiles
        assertEquals("custom-radar", tiles.layer.id)
        assertEquals(
            "https://gis.example.org/collections/radar/tiles/WebMercatorQuad/{z}/{y}/{x}",
            tiles.layer.urlTemplate,
        )
    }

    @Test
    fun discovery_handlesEmptyHttpErrorsAndIoException() {
        var mode = "empty"
        val client = fakeOkHttpClient { req ->
            when (mode) {
                "empty" -> jsonResponse(req, 200, """{"collections": []}""")
                "401" -> jsonResponse(req, 401, """{"detail": "Unauthorized"}""")
                "403" -> jsonResponse(req, 403, """{"detail": "Forbidden"}""")
                "404" -> jsonResponse(req, 404, """{"detail": "Not Found"}""")
                "500" -> jsonResponse(req, 500, """{"detail": "Server Error"}""")
                else -> throw IOException("Connection reset")
            }
        }

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                CustomOgcServerScreen(
                    initialUrl = "https://gis.example.org/ogc",
                    discoveryClientFactory = { endpoint -> OgcEndpointDiscoveryClient(client, endpoint) },
                    onBack = {},
                    onSaveAndConnect = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Discover Collections").performClick()
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodesWithText("No collections returned by server.").fetchSemanticsNodes().isNotEmpty()
        }

        for (errMode in listOf("401", "403", "404", "500", "io")) {
            mode = errMode
            // Editing URL clears previous error so we observe the fresh failure state.
            composeRule.onNode(plainTextFieldMatcher)
                .performTextReplacement("https://gis.example.org/$errMode")
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Discover Collections").performClick()
            composeRule.waitUntil(5_000L) {
                composeRule.onAllNodesWithText("Collection discovery failed.").fetchSemanticsNodes().isNotEmpty()
            }
        }
    }

    @Test
    fun bearerToken_enforcesHttpsOriginHandlesStoredCredentialRemoveAndStoreFailure() {
        val app = RuntimeEnvironment.getApplication()
        val origin = "https://gis.example.org"
        val digestHex = MessageDigest.getInstance("SHA-256")
            .digest(origin.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        app.getSharedPreferences("ogc_credentials", Context.MODE_PRIVATE)
            .edit()
            .putString("credential_$digestHex", "fake-encrypted-payload")
            .commit()

        val credentialProvider = AndroidKeystoreOgcCredentialProvider(app)
        val saved = mutableListOf<ValidatedEndpoint>()

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                CustomOgcServerScreen(
                    initialUrl = "https://gis.example.org/collections/radar/tiles/{z}/{y}/{x}",
                    initialUseBearer = false,
                    credentialProvider = credentialProvider,
                    discoveryClientFactory = { OgcEndpointDiscoveryClient(OkHttpClient(), it) },
                    onBack = {},
                    onSaveAndConnect = { saved += it },
                )
            }
        }
        composeRule.waitForIdle()

        // Stored credential auto-enables bearer toggle and reveals remove button.
        composeRule.onNodeWithText("Encrypted via Android Keystore (AES-GCM)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Remove stored token").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Stored Keystore credential removed.").performScrollTo().assertIsDisplayed()

        // Attempt to save new token on HTTPS origin without AndroidKeyStore -> shows encryption error.
        composeRule.onNode(passwordFieldMatcher).performScrollTo().performTextInput("secret-bearer-token")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Save and Connect").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Could not encrypt token in Keystore.").performScrollTo().assertIsDisplayed()
        assertTrue(saved.isEmpty())

        // Switch to HTTP loopback URL with bearer token -> requires HTTPS origin.
        composeRule.onNode(plainTextFieldMatcher)
            .performScrollTo()
            .performTextReplacement("http://127.0.0.1:8080/collections/radar/tiles/{z}/{y}/{x}")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Save and Connect").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("HTTPS origin required for Keystore credentials.")
            .performScrollTo()
            .assertIsDisplayed()
        assertTrue(saved.isEmpty())
    }

    @Test
    fun bearerToken_withoutCredentialProviderClearsTokenAndConnects() {
        val saved = mutableListOf<ValidatedEndpoint>()

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                CustomOgcServerScreen(
                    initialUrl = "https://gis.example.org/collections/radar/tiles/{z}/{y}/{x}",
                    initialUseBearer = false,
                    credentialProvider = null,
                    discoveryClientFactory = { OgcEndpointDiscoveryClient(OkHttpClient(), it) },
                    onBack = {},
                    onSaveAndConnect = { saved += it },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(isToggleable()).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNode(passwordFieldMatcher).performScrollTo().performTextInput("ephemeral-token")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Save and Connect").performClick()
        composeRule.waitForIdle()

        assertEquals(1, saved.size)
    }

    @Test
    fun qrScanner_fallsBackToPasteDialogWhenNoScannerAppInstalled() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                CustomOgcServerScreen(
                    initialUrl = "",
                    discoveryClientFactory = { OgcEndpointDiscoveryClient(OkHttpClient(), it) },
                    onBack = {},
                    onSaveAndConnect = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Scan QR configuration").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Import JSON or QR Deep Link").assertIsDisplayed()
        composeRule.onNodeWithText(
            "No dedicated QR scanner app detected. Paste a QR deep link or JSON config below.",
        ).assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Import JSON or QR Deep Link").assertDoesNotExist()
    }

    @Test
    fun externalQrScanner_handlesDeepLinkPortableConfigUrlErrorOversizeAndLaunchFailure() {
        registerExternalScannerActivity()
        var nextScanResult: String? = "geosweep://open?endpoint=https%3A%2F%2Fscanned.example.org%2Fogc"
        var throwOnLaunch = false
        val appliedDeepLinks = mutableListOf<DeepLinkTarget>()
        val importedConfigs = mutableListOf<PortableConfig>()

        val registry = FakeIntentResultRegistry {
            if (throwOnLaunch) throw ActivityNotFoundException("Scanner crashed")
            val data = Intent().apply { putExtra("SCAN_RESULT", nextScanResult) }
            ActivityResult(Activity.RESULT_OK, data)
        }

        composeRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner(registry)) {
                GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                    CustomOgcServerScreen(
                        initialUrl = "",
                        discoveryClientFactory = { OgcEndpointDiscoveryClient(OkHttpClient(), it) },
                        onImportPortableConfig = { importedConfigs += it },
                        onApplyDeepLinkTarget = { appliedDeepLinks += it },
                        onBack = {},
                        onSaveAndConnect = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // 1. Deep link -> confirmation dialog -> Apply.
        composeRule.onNodeWithContentDescription("Scan QR configuration").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Confirm Scanned OGC Endpoint").assertIsDisplayed()
        composeRule.onNodeWithText("Apply").performClick()
        composeRule.waitForIdle()
        assertEquals(1, appliedDeepLinks.size)
        assertEquals("https://scanned.example.org/ogc", appliedDeepLinks.single().ogcEndpoint)
        composeRule.onNodeWithText("Applied confirmed QR deep link configuration.")
            .performScrollTo()
            .assertIsDisplayed()

        // 2. PortableConfig JSON from external scanner -> Review in Form dismisses without applying.
        val portableJson = PortableConfigCodec.encode(
            PortableConfig(
                endpoints = listOf(PortableOgcEndpoint("Scanned", "https://portable.example.org/ogc")),
                layerPresets = emptyList(),
                unitPreference = UnitPreference.IMPERIAL,
            ),
        )
        nextScanResult = portableJson
        composeRule.onNodeWithContentDescription("Scan QR configuration").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Confirm Scanned OGC Endpoint").assertIsDisplayed()
        composeRule.onNodeWithText("Review in Form").performClick()
        composeRule.waitForIdle()
        assertEquals(1, appliedDeepLinks.size)
        composeRule.onNodeWithText("Loaded scanned configuration for review. Confirm to apply.")
            .performScrollTo()
            .assertIsDisplayed()

        // 2b. PortableConfig JSON from external scanner -> Apply delivers full PortableConfig (presets, extra endpoints, units).
        val fullPortable = PortableConfig(
            endpoints = listOf(
                PortableOgcEndpoint("Primary", "https://portable.example.org/ogc"),
                PortableOgcEndpoint("Backup", "https://backup.example.org/ogc"),
            ),
            layerPresets = listOf(
                PortableLayerPreset(name = "NEXRAD", enabled = true, opacity = 0.8f),
            ),
            unitPreference = UnitPreference.METRIC,
        )
        nextScanResult = PortableConfigCodec.encode(fullPortable)
        composeRule.onNodeWithContentDescription("Scan QR configuration").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Confirm Scanned OGC Endpoint").assertIsDisplayed()
        composeRule.onNodeWithText("Apply").performClick()
        composeRule.waitForIdle()
        assertEquals(1, appliedDeepLinks.size)
        assertEquals(listOf(fullPortable), importedConfigs)

        // 3. Raw HTTPS URL from external scanner -> confirmation dialog.
        nextScanResult = "https://direct-scan.example.org/ogc"
        composeRule.onNodeWithContentDescription("Scan QR configuration").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Confirm Scanned OGC Endpoint").assertIsDisplayed()
        composeRule.onNodeWithText("Review in Form").performClick()
        composeRule.waitForIdle()

        // 4. Unrecognized payload -> falls back to Import dialog with error.
        nextScanResult = "not-a-valid-payload"
        composeRule.onNodeWithContentDescription("Scan QR configuration").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Unrecognized JSON configuration or GeoSweep deep link.").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.waitForIdle()

        // 5. Oversized payload (> 64 KiB) -> falls back to Import dialog with size limit error.
        nextScanResult = "x".repeat(MAX_IMPORT_PAYLOAD_CHARS + 10)
        composeRule.onNodeWithContentDescription("Scan QR configuration").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Import payload exceeds the 64 KB size limit.").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.waitForIdle()

        // 6. Scanner launch exception -> opens Import dialog with paste hint.
        throwOnLaunch = true
        composeRule.onNodeWithContentDescription("Scan QR configuration").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Paste a QR deep link or JSON config below.").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
    }

    @Test
    fun portableConfig_importValidatesEmptyInvalidJsonDeepLinkAndDirectUrl() {
        val importedConfigs = mutableListOf<PortableConfig>()
        val appliedDeepLinks = mutableListOf<DeepLinkTarget>()

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                CustomOgcServerScreen(
                    initialUrl = "",
                    discoveryClientFactory = { OgcEndpointDiscoveryClient(OkHttpClient(), it) },
                    onImportPortableConfig = { importedConfigs += it },
                    onApplyDeepLinkTarget = { appliedDeepLinks += it },
                    onBack = {},
                    onSaveAndConnect = {},
                )
            }
        }
        composeRule.waitForIdle()

        // Open dialog -> empty submit shows empty error.
        composeRule.onNodeWithText("Import JSON / QR").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Import").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Enter portable configuration JSON or a GeoSweep QR deep link.")
            .assertIsDisplayed()

        // Unrecognized text shows error.
        composeRule.onNodeWithText("Portable Config JSON or geosweep:// URI")
            .performTextReplacement("garbage-input")
        composeRule.onNodeWithText("Import").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Unrecognized JSON configuration or GeoSweep deep link.")
            .assertIsDisplayed()

        // Valid PortableConfig JSON imports cleanly.
        val validJson = PortableConfigCodec.encode(
            PortableConfig(
                endpoints = listOf(PortableOgcEndpoint("Weather", "https://weather.example.org/ogc")),
                layerPresets = listOf(PortableLayerPreset("Radar", enabled = true, opacity = 0.7f)),
                unitPreference = UnitPreference.METRIC,
            ),
        )
        composeRule.onNodeWithText("Portable Config JSON or geosweep:// URI")
            .performTextReplacement(validJson)
        composeRule.onNodeWithText("Import").performClick()
        composeRule.waitForIdle()
        assertEquals(1, importedConfigs.size)
        composeRule.onNodeWithText("Endpoints imported: 1 · Presets imported: 1")
            .performScrollTo()
            .assertIsDisplayed()

        // Valid geosweep:// deep link imports cleanly.
        composeRule.onNodeWithText("Import JSON / QR").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Portable Config JSON or geosweep:// URI")
            .performTextReplacement("geosweep://open?endpoint=https%3A%2F%2Fdeep.example.org%2Fogc")
        composeRule.onNodeWithText("Import").performClick()
        composeRule.waitForIdle()
        assertEquals(1, appliedDeepLinks.size)
        composeRule.onNodeWithText("Imported QR deep link configuration.")
            .performScrollTo()
            .assertIsDisplayed()

        // Valid direct HTTPS URL loads cleanly.
        composeRule.onNodeWithText("Import JSON / QR").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Portable Config JSON or geosweep:// URI")
            .performTextReplacement("https://direct.example.org/ogc")
        composeRule.onNodeWithText("Import").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Loaded endpoint URL from scanned input.")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun portableConfig_exportCopiesToClipboardHandlesInvalidAndRequiresOpaquePathConfirmation() {
        val sampleLayer = MapLayerConfig(
            id = "radar",
            name = "Regional Radar",
            urlTemplate = "https://gis.example.org/tiles/{z}/{y}/{x}.png",
            type = MapLayerType.RASTER,
            cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
            opacity = 0.75f,
            enabled = true,
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                CustomOgcServerScreen(
                    initialUrl = "https://gis.example.org/ogc",
                    activeLayers = listOf(sampleLayer),
                    unitSystem = MeasurementSystem.METRIC,
                    discoveryClientFactory = { OgcEndpointDiscoveryClient(OkHttpClient(), it) },
                    onBack = {},
                    onSaveAndConnect = {},
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Standard HTTPS endpoint exports straight to clipboard.
        composeRule.onNodeWithText("Export Config").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Copied reviewed configuration to clipboard.")
            .performScrollTo()
            .assertIsDisplayed()

        val clipboard = RuntimeEnvironment.getApplication().getSystemService(ClipboardManager::class.java)
        val exportedText = clipboard?.primaryClip?.getItemAt(0)?.text?.toString()
        assertNotNull(exportedText)
        val decoded = PortableConfigCodec.decode(exportedText!!)
        assertEquals("https://gis.example.org/ogc", decoded.endpoints.single().url)
        assertEquals(UnitPreference.METRIC, decoded.unitPreference)
        assertEquals(1, decoded.layerPresets.size)

        // 2. Invalid non-loopback HTTP URL fails export cleanly.
        composeRule.onNode(plainTextFieldMatcher)
            .performScrollTo()
            .performTextReplacement("http://insecure.example.org/ogc")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Export Config").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Unable to export configuration.")
            .performScrollTo()
            .assertIsDisplayed()

        // 3. Opaque path segment triggers confirmation dialog; cancel then confirm export.
        val opaqueUrl = "https://gis.example.org/v1/abc123def456ghi789jkl012mno345/ogc"
        composeRule.onNode(plainTextFieldMatcher)
            .performScrollTo()
            .performTextReplacement(opaqueUrl)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Export Config").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Review endpoint URL path").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Review endpoint URL path").assertDoesNotExist()

        composeRule.onNodeWithText("Export Config").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Export Reviewed Path").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Copied reviewed configuration to clipboard.")
            .performScrollTo()
            .assertIsDisplayed()

        val reviewedClip = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
        assertNotNull(reviewedClip)
        assertEquals(opaqueUrl, PortableConfigCodec.decode(reviewedClip!!).endpoints.single().url)
    }

    @Test
    fun discovery_showsInFlightProgressAndInitialBearerWithoutTokenStillConnects() {
        val requestStarted = CountDownLatch(1)
        val allowResponse = CountDownLatch(1)
        val client = fakeOkHttpClient { req ->
            requestStarted.countDown()
            allowResponse.await(5, TimeUnit.SECONDS)
            jsonResponse(req, 200, """{"collections":[{"id":"obs"}]}""")
        }
        val saved = mutableListOf<ValidatedEndpoint>()

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                CustomOgcServerScreen(
                    initialUrl = "https://gis.example.org/collections/radar/tiles/{z}/{y}/{x}",
                    initialUseBearer = true,
                    credentialProvider = null,
                    discoveryClientFactory = { endpoint -> OgcEndpointDiscoveryClient(client, endpoint) },
                    onBack = {},
                    onSaveAndConnect = { saved += it },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(passwordFieldMatcher).performScrollTo().assertIsDisplayed()
        try {
            composeRule.onNodeWithText("Discover Collections").performScrollTo().performClick()
            assertTrue(requestStarted.await(5, TimeUnit.SECONDS))
            composeRule.waitUntil(5_000L) {
                composeRule.onAllNodesWithText("Discovering…").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Discovering…").assertIsNotEnabled()
        } finally {
            allowResponse.countDown()
        }
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodesWithText("Discovered Collections (1)").fetchSemanticsNodes().isNotEmpty()
        }

        // With initialUseBearer = true and blank token, Save and Connect connects directly.
        composeRule.onNodeWithText("Save and Connect").performClick()
        assertEquals(1, saved.size)
    }

    @Test
    fun externalQrScanner_handlesCanceledBlankDataStringAndNoEndpointPayloads() {
        registerExternalScannerActivity()
        var nextResultCode = Activity.RESULT_CANCELED
        var useDataStringOnly = false
        var nextScanResult: String? = null
        val appliedDeepLinks = mutableListOf<DeepLinkTarget>()
        val importedConfigs = mutableListOf<PortableConfig>()

        val registry = FakeIntentResultRegistry {
            val data = if (nextResultCode == Activity.RESULT_OK) {
                Intent().apply {
                    if (useDataStringOnly) {
                        setData(android.net.Uri.parse(nextScanResult))
                    } else if (nextScanResult != null) {
                        putExtra("SCAN_RESULT", nextScanResult)
                    }
                }
            } else {
                null
            }
            ActivityResult(nextResultCode, data)
        }

        composeRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner(registry)) {
                GeoSweepTheme(ThemeMode.DAYLIGHT) {
                    CustomOgcServerScreen(
                        initialUrl = "",
                        discoveryClientFactory = { OgcEndpointDiscoveryClient(OkHttpClient(), it) },
                        onImportPortableConfig = { importedConfigs += it },
                        onApplyDeepLinkTarget = { appliedDeepLinks += it },
                        onBack = {},
                        onSaveAndConnect = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // 1. RESULT_CANCELED -> no dialog or error.
        composeRule.onNodeWithContentDescription("Scan QR configuration").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Import JSON or QR Deep Link").assertDoesNotExist()
        composeRule.onNodeWithText("Confirm Scanned OGC Endpoint").assertDoesNotExist()

        // 2. RESULT_OK with blank payload -> ignored cleanly.
        nextResultCode = Activity.RESULT_OK
        nextScanResult = "   "
        composeRule.onNodeWithContentDescription("Scan QR configuration").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Import JSON or QR Deep Link").assertDoesNotExist()

        // 3. RESULT_OK via dataString with deep link without ogcEndpoint -> applies immediately.
        useDataStringOnly = true
        nextScanResult = "geosweep://open?lat=39.8&lon=-98.5&zoom=6"
        composeRule.onNodeWithContentDescription("Scan QR configuration").performClick()
        composeRule.waitForIdle()
        assertEquals(1, appliedDeepLinks.size)
        composeRule.onNodeWithText("Imported QR deep link configuration.")
            .performScrollTo()
            .assertIsDisplayed()

        // 4. PortableConfig without endpoints from external scanner -> imports without confirmation dialog.
        useDataStringOnly = false
        nextScanResult = PortableConfigCodec.encode(
            PortableConfig(
                endpoints = emptyList(),
                layerPresets = listOf(PortableLayerPreset("Radar", enabled = true, opacity = 0.7f)),
                unitPreference = UnitPreference.IMPERIAL,
            ),
        )
        composeRule.onNodeWithContentDescription("Scan QR configuration").performClick()
        composeRule.waitForIdle()
        assertEquals(1, importedConfigs.size)
        composeRule.onNodeWithText("Endpoints imported: 0 · Presets imported: 1")
            .performScrollTo()
            .assertIsDisplayed()

        // 5. Direct tile template URL from external scanner -> confirmation dialog.
        nextScanResult = "https://scanned-tiles.example.org/tiles/{z}/{y}/{x}"
        composeRule.onNodeWithContentDescription("Scan QR configuration").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Confirm Scanned OGC Endpoint").assertIsDisplayed()
        composeRule.onNodeWithText("Review in Form").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Loaded scanned endpoint URL for review. Confirm to apply.")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun importDialogSizeGuardMissingCredentialRemoveAndImperialExport() {
        val app = RuntimeEnvironment.getApplication()
        val origin = "https://gis.example.org"
        val digestHex = MessageDigest.getInstance("SHA-256")
            .digest(origin.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val prefs = app.getSharedPreferences("ogc_credentials", Context.MODE_PRIVATE)
        prefs.edit().putString("credential_$digestHex", "stale-ciphertext").commit()

        val credentialProvider = AndroidKeystoreOgcCredentialProvider(app)
        val sampleLayer = MapLayerConfig(
            id = "radar",
            name = "Regional Radar",
            urlTemplate = "https://gis.example.org/tiles/{z}/{y}/{x}.png",
            type = MapLayerType.RASTER,
            cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
            opacity = 0.5f,
            enabled = false,
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                CustomOgcServerScreen(
                    initialUrl = "https://gis.example.org/ogc",
                    activeLayers = listOf(sampleLayer),
                    unitSystem = MeasurementSystem.IMPERIAL,
                    credentialProvider = credentialProvider,
                    discoveryClientFactory = { OgcEndpointDiscoveryClient(OkHttpClient(), it) },
                    onBack = {},
                    onSaveAndConnect = {},
                )
            }
        }
        composeRule.waitForIdle()

        // Clear stored credential externally before clicking Remove -> "No stored credential found for origin."
        prefs.edit().clear().commit()
        composeRule.onNodeWithText("Remove stored token").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("No stored credential found for origin.")
            .performScrollTo()
            .assertIsDisplayed()

        // Export Config uses UnitPreference.IMPERIAL when unitSystem is IMPERIAL.
        composeRule.onNodeWithText("Export Config").performScrollTo().performClick()
        composeRule.waitForIdle()
        val clipboard = app.getSystemService(ClipboardManager::class.java)
        val decoded = PortableConfigCodec.decode(clipboard?.primaryClip?.getItemAt(0)?.text.toString())
        assertEquals(UnitPreference.IMPERIAL, decoded.unitPreference)

        // Import dialog rejects typing > MAX_IMPORT_PAYLOAD_CHARS.
        composeRule.onNodeWithText("Import JSON / QR").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Portable Config JSON or geosweep:// URI")
            .performTextReplacement("x".repeat(MAX_IMPORT_PAYLOAD_CHARS + 5))
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Import payload exceeds the 64 KB size limit.").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
    }

    @Test
    fun urlEdit_clearsDiscoveryErrorAndSelectedCollectionAndKeepsTileTemplateWhenCollectionHasNoTiles() {
        var callCount = 0
        val client = fakeOkHttpClient { req ->
            callCount++
            if (callCount == 1) {
                jsonResponse(req, 200, """{"collections": []}""")
            } else {
                jsonResponse(req, 200, """{"collections":[{"id":"surface_obs","links":[]}]}""")
            }
        }
        val saved = mutableListOf<ValidatedEndpoint>()

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                CustomOgcServerScreen(
                    initialUrl = "https://gis.example.org/ogc",
                    discoveryClientFactory = { endpoint -> OgcEndpointDiscoveryClient(client, endpoint) },
                    onBack = {},
                    onSaveAndConnect = { saved += it },
                )
            }
        }
        composeRule.waitForIdle()

        // Empty discovery shows error; editing URL clears discoveryError immediately.
        composeRule.onNodeWithText("Discover Collections").performClick()
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodesWithText("No collections returned by server.").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(plainTextFieldMatcher)
            .performTextReplacement("https://gis.example.org/v2")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("No collections returned by server.").assertDoesNotExist()

        // Discovering and selecting a collection enables Save; editing URL resets selectedCollection.
        composeRule.onNodeWithText("Discover Collections").performClick()
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodesWithText("Discovered Collections (1)").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("surface_obs").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Save and Connect").assertIsEnabled()

        composeRule.onNode(plainTextFieldMatcher)
            .performScrollTo()
            .performTextReplacement("https://gis.example.org/v3")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Save and Connect").assertIsNotEnabled()

        // Selecting a collection without tile links while URL is already a valid tile template preserves the template.
        composeRule.onNode(plainTextFieldMatcher)
            .performScrollTo()
            .performTextReplacement("https://gis.example.org/collections/radar/tiles/{z}/{y}/{x}")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("surface_obs").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Save and Connect").performClick()

        val tiles = saved.single() as ValidatedEndpoint.Tiles
        assertEquals("custom-surface_obs", tiles.layer.id)
        assertEquals("surface_obs", tiles.layer.name)
        assertEquals("https://gis.example.org/collections/radar/tiles/{z}/{y}/{x}", tiles.layer.urlTemplate)
    }

    @Test
    fun bearerToken_showsReplaceHintClearsStatusOnInputAndSkipsStorageWhenToggledOff() {
        val app = RuntimeEnvironment.getApplication()
        val origin = "https://gis.example.org"
        val digestHex = MessageDigest.getInstance("SHA-256")
            .digest(origin.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        app.getSharedPreferences("ogc_credentials", Context.MODE_PRIVATE)
            .edit()
            .putString("credential_$digestHex", "fake-encrypted-payload")
            .commit()

        val credentialProvider = AndroidKeystoreOgcCredentialProvider(app)
        val saved = mutableListOf<ValidatedEndpoint>()

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                CustomOgcServerScreen(
                    initialUrl = "https://gis.example.org/collections/radar/tiles/{z}/{y}/{x}",
                    initialUseBearer = true,
                    credentialProvider = credentialProvider,
                    discoveryClientFactory = { OgcEndpointDiscoveryClient(OkHttpClient(), it) },
                    onBack = {},
                    onSaveAndConnect = { saved += it },
                )
            }
        }
        composeRule.waitForIdle()

        // Stored credential shows replace hint; removing switches placeholder to "Enter token".
        composeRule.onNode(passwordFieldMatcher).performScrollTo()
        composeRule.onNodeWithText("Stored in Keystore (enter new to replace)").assertIsDisplayed()
        composeRule.onNodeWithText("Remove stored token").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Stored Keystore credential removed.").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Enter token").performScrollTo().assertIsDisplayed()

        // Typing into the bearer token field clears the previous credential status message.
        composeRule.onNode(passwordFieldMatcher).performScrollTo().performTextInput("new-secret")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Stored Keystore credential removed.").assertDoesNotExist()

        // Toggling Bearer off hides Keystore UI and skips credential storage on Save and Connect.
        composeRule.onNode(isToggleable()).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNode(passwordFieldMatcher).assertDoesNotExist()
        composeRule.onNodeWithText("Encrypted via Android Keystore (AES-GCM)").assertDoesNotExist()

        composeRule.onNodeWithText("Save and Connect").performClick()
        composeRule.waitForIdle()
        assertEquals(1, saved.size)
    }

    @Test
    fun importDialog_resetsScannerHintAndSizeErrorAndExportStripsQueryAndRejectsBlankUrl() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                CustomOgcServerScreen(
                    initialUrl = "",
                    discoveryClientFactory = { OgcEndpointDiscoveryClient(OkHttpClient(), it) },
                    onBack = {},
                    onSaveAndConnect = {},
                )
            }
        }
        composeRule.waitForIdle()

        // Exporting with a blank URL fails cleanly.
        composeRule.onNodeWithText("Export Config").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Unable to export configuration.")
            .performScrollTo()
            .assertIsDisplayed()

        // Opening via QR icon without a scanner sets unavailable hint; canceling and opening Import JSON / QR clears it.
        composeRule.onNodeWithContentDescription("Scan QR configuration").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(
            "No dedicated QR scanner app detected. Paste a QR deep link or JSON config below.",
        ).assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Import JSON / QR").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(
            "No dedicated QR scanner app detected. Paste a QR deep link or JSON config below.",
        ).assertDoesNotExist()

        // Oversized input sets error; replacing with valid URL clears error immediately and imports cleanly.
        composeRule.onNodeWithText("Portable Config JSON or geosweep:// URI")
            .performTextReplacement("x".repeat(MAX_IMPORT_PAYLOAD_CHARS + 1))
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Import payload exceeds the 64 KB size limit.").assertIsDisplayed()

        composeRule.onNodeWithText("Portable Config JSON or geosweep:// URI")
            .performTextReplacement("https://valid.example.org/ogc")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Import payload exceeds the 64 KB size limit.").assertDoesNotExist()
        composeRule.onNodeWithText("Import").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Loaded endpoint URL from scanned input.")
            .performScrollTo()
            .assertIsDisplayed()

        // Exporting an endpoint URL with query/fragment strips both before encoding.
        composeRule.onNode(plainTextFieldMatcher)
            .performScrollTo()
            .performTextReplacement("https://valid.example.org/ogc?token=secret#frag")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Export Config").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Copied reviewed configuration to clipboard.")
            .performScrollTo()
            .assertIsDisplayed()

        val clipboard = RuntimeEnvironment.getApplication().getSystemService(ClipboardManager::class.java)
        val decoded = PortableConfigCodec.decode(clipboard?.primaryClip?.getItemAt(0)?.text.toString())
        assertEquals("https://valid.example.org/ogc", decoded.endpoints.single().url)
    }
}
