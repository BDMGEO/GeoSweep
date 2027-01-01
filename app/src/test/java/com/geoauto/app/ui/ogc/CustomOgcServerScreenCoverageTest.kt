package com.geoauto.app.ui.ogc

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.app.ActivityOptionsCompat
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.R
import com.geoauto.app.data.network.AndroidKeystoreOgcCredentialProvider
import com.geoauto.app.data.network.OgcEndpointDiscoveryClient
import com.geoauto.app.ui.DeepLinkTarget
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class CustomOgcServerScreenCoverageTest {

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

    private fun fakeOkHttpClient(
        eventListenerFactory: EventListener.Factory? = null,
        handler: (okhttp3.Request) -> Response,
    ): OkHttpClient = OkHttpClient.Builder().apply {
        if (eventListenerFactory != null) {
            eventListenerFactory(eventListenerFactory)
        }
        addInterceptor(Interceptor { chain -> handler(chain.request()) })
    }.build()

    private fun jsonResponse(request: okhttp3.Request, code: Int, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "ERR")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    @Test
    fun defaultDiscoveryClientFactory_usesAppServicesContainerHttpClient() {
        val httpClientField = AppServicesContainer::class.java.getDeclaredField("httpClient").apply {
            isAccessible = true
        }
        val previousHttpClient = httpClientField.get(AppServicesContainer)
        val mockClient = fakeOkHttpClient { req ->
            jsonResponse(
                req,
                200,
                """{"collections":[{"id":"radar_default","title":"Default Radar"}]}""",
            )
        }
        httpClientField.set(AppServicesContainer, mockClient)

        try {
            composeRule.setContent {
                GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                    CustomOgcServerScreen(
                        initialUrl = "https://gis.example.org/ogc",
                        onBack = {},
                        onSaveAndConnect = {},
                    )
                }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("Discover Collections").performClick()
            composeRule.waitUntil(5_000L) {
                composeRule.onAllNodesWithText("Discovered Collections (1)")
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }
            composeRule.onNodeWithText("Default Radar").assertIsDisplayed()
        } finally {
            httpClientField.set(AppServicesContainer, previousHttpClient)
        }
    }

    @Test
    fun discoverCollections_handlesFactoryExceptionAndScopeCancellation() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                CustomOgcServerScreen(
                    initialUrl = "https://gis.example.org/ogc",
                    discoveryClientFactory = {
                        throw IllegalStateException("Client construction failed")
                    },
                    onBack = {},
                    onSaveAndConnect = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Discover Collections").performClick()
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodesWithText("Collection discovery failed.")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
    }

    @Test
    fun discoverCollections_rethrowsCancellationWhenLeavingComposition() {
        val requestStarted = CountDownLatch(1)
        val allowResponse = CountDownLatch(1)
        val callCancelled = CountDownLatch(1)
        val client = fakeOkHttpClient(
            eventListenerFactory = EventListener.Factory {
                object : EventListener() {
                    override fun canceled(call: Call) {
                        callCancelled.countDown()
                    }
                }
            },
        ) { req ->
            requestStarted.countDown()
            allowResponse.await(5, TimeUnit.SECONDS)
            jsonResponse(req, 200, """{"collections":[]}""")
        }
        var showScreen by mutableStateOf(true)

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                if (showScreen) {
                    CustomOgcServerScreen(
                        initialUrl = "https://gis.example.org/ogc",
                        discoveryClientFactory = { endpoint -> OgcEndpointDiscoveryClient(client, endpoint) },
                        onBack = {},
                        onSaveAndConnect = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        try {
            composeRule.onNodeWithText("Discover Collections").performClick()
            assertTrue(requestStarted.await(5, TimeUnit.SECONDS))
            composeRule.waitUntil(5_000L) {
                composeRule.onAllNodesWithText("Discovering…").fetchSemanticsNodes().isNotEmpty()
            }

            showScreen = false
            composeRule.waitForIdle()
            assertTrue(callCancelled.await(5, TimeUnit.SECONDS))
        } finally {
            allowResponse.countDown()
        }
        Thread.sleep(50L)
        composeRule.waitForIdle()
    }

    @Test
    fun exportPortableConfig_whenClipboardUnavailable_reportsExportFailure() {
        composeRule.setContent {
            val baseContext = LocalContext.current
            val noClipboardContext = remember(baseContext) {
                object : ContextWrapper(baseContext) {
                    override fun getSystemService(name: String): Any? =
                        if (name == Context.CLIPBOARD_SERVICE) null else super.getSystemService(name)
                }
            }
            CompositionLocalProvider(LocalContext provides noClipboardContext) {
                GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                    CustomOgcServerScreen(
                        initialUrl = "https://gis.example.org/ogc",
                        discoveryClientFactory = { OgcEndpointDiscoveryClient(OkHttpClient(), it) },
                        onBack = {},
                        onSaveAndConnect = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Export Config").performScrollTo().performClick()
        composeRule.waitForIdle()

        val expectedError = RuntimeEnvironment.getApplication()
            .getString(R.string.custom_ogc_export_failed)
        composeRule.onNodeWithText(expectedError).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun removeStoredCredential_whenCommitFails_showsRemoveFailedError() {
        val app = RuntimeEnvironment.getApplication()
        val origin = "https://gis.example.org"
        val digestHex = MessageDigest.getInstance("SHA-256")
            .digest(origin.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val basePrefs = app.getSharedPreferences("ogc_credentials_remove_fail", Context.MODE_PRIVATE)
        basePrefs.edit().putString("credential_$digestHex", "fake-encrypted-payload").commit()

        val failingPrefs = object : SharedPreferences by basePrefs {
            override fun edit(): SharedPreferences.Editor {
                val baseEditor = basePrefs.edit()
                return object : SharedPreferences.Editor by baseEditor {
                    override fun remove(key: String?): SharedPreferences.Editor {
                        baseEditor.remove(key)
                        return this
                    }

                    override fun commit(): Boolean = false
                }
            }
        }
        val failingContext = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this

            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = failingPrefs
        }
        val credentialProvider = AndroidKeystoreOgcCredentialProvider(failingContext)

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                CustomOgcServerScreen(
                    initialUrl = "https://gis.example.org/collections/radar/tiles/{z}/{y}/{x}",
                    initialUseBearer = false,
                    credentialProvider = credentialProvider,
                    discoveryClientFactory = { OgcEndpointDiscoveryClient(OkHttpClient(), it) },
                    onBack = {},
                    onSaveAndConnect = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Remove stored token").performScrollTo().performClick()
        composeRule.waitForIdle()

        val expectedError = app.getString(R.string.custom_ogc_credential_remove_failed)
        composeRule.onNodeWithText(expectedError).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun pendingDeepLinkConfirmation_onDismissRequest_dismissesDialogWithoutApplying() {
        registerExternalScannerActivity()
        val appliedDeepLinks = mutableListOf<DeepLinkTarget>()
        val registry = FakeIntentResultRegistry {
            val data = Intent().apply {
                putExtra("SCAN_RESULT", "geosweep://open?endpoint=https%3A%2F%2Fscanned.example.org%2Fogc")
            }
            ActivityResult(Activity.RESULT_OK, data)
        }

        composeRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner(registry)) {
                GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                    CustomOgcServerScreen(
                        initialUrl = "",
                        discoveryClientFactory = { OgcEndpointDiscoveryClient(OkHttpClient(), it) },
                        onApplyDeepLinkTarget = { appliedDeepLinks += it },
                        onBack = {},
                        onSaveAndConnect = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Scan QR configuration").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Confirm Scanned OGC Endpoint").assertIsDisplayed()

        composeRule.runOnUiThread {
            val dialog = ShadowDialog.getLatestDialog()
            assertTrue(dialog is ComponentDialog)
            (dialog as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Confirm Scanned OGC Endpoint").assertDoesNotExist()
        assertTrue(appliedDeepLinks.isEmpty())
    }

    @Test
    fun customOgcServerPreview_rendersAndExercisesPreviewCallbacks() {
        val previewMethod = Class.forName("com.geoauto.app.ui.ogc.CustomOgcServerScreenKt")
            .getDeclaredMethod("CustomOgcServerPreview", Composer::class.java, Int::class.javaPrimitiveType)
            .apply { isAccessible = true }

        composeRule.setContent {
            previewMethod.invoke(null, currentComposer, 0)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Valid WebMercatorQuad").assertIsDisplayed()
        composeRule.onNodeWithText("Save and Connect").performClick()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitForIdle()
    }
}
