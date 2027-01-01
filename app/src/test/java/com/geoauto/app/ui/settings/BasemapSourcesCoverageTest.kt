package com.geoauto.app.ui.settings

import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.core.app.ActivityOptionsCompat
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.R
import com.geoauto.app.offline.BasemapStore
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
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
class BasemapSourcesCoverageTest {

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

    private val app get() = RuntimeEnvironment.getApplication()
    private var wasInitialized = false
    private var previousBasemapStore: BasemapStore? = null

    private class OpenDocumentRegistry(
        private val deferDispatch: Boolean = false,
        private val resultProvider: () -> Uri? = { null },
    ) : ActivityResultRegistry() {
        private var pendingRequestCode: Int? = null

        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) {
            if (deferDispatch) {
                pendingRequestCode = requestCode
            } else {
                @Suppress("UNCHECKED_CAST")
                dispatchResult(requestCode, resultProvider() as O)
            }
        }

        fun dispatchPending(uri: Uri?) {
            val requestCode = checkNotNull(pendingRequestCode)
            pendingRequestCode = null
            dispatchResult(requestCode, uri)
        }
    }

    private fun registryOwner(registry: ActivityResultRegistry): ActivityResultRegistryOwner =
        object : ActivityResultRegistryOwner {
            override val activityResultRegistry: ActivityResultRegistry = registry
        }

    private fun str(resId: Int): String = app.getString(resId)

    private fun clearBasemapStorage() {
        app.getSharedPreferences("basemap_selection", Context.MODE_PRIVATE).edit().clear().commit()
        File(app.noBackupFilesDir, "pmtiles").deleteRecursively()
    }

    private fun setContainerState(initialized: Boolean, store: BasemapStore? = null) {
        if (store != null) {
            AppServicesContainer::class.java.getDeclaredField("basemapStore").apply {
                isAccessible = true
                set(AppServicesContainer, store)
            }
        }
        AppServicesContainer::class.java.getDeclaredField("initialized").apply {
            isAccessible = true
            setBoolean(AppServicesContainer, initialized)
        }
    }

    private fun installTestBasemapStore(client: OkHttpClient = OkHttpClient()): BasemapStore {
        val testContext = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this

            override fun getSystemService(name: String): Any? =
                if (name == STORAGE_SERVICE) null else super.getSystemService(name)
        }
        return BasemapStore(testContext, client).also { store ->
            setContainerState(initialized = true, store = store)
        }
    }

    private fun fakeClient(handler: (Interceptor.Chain) -> Response): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain -> handler(chain) })
            .build()

    private fun pmTilesRangeClient(bytes: ByteArray): OkHttpClient = fakeClient { chain ->
        val request = chain.request()
        val (first, last) = request.header("Range")!!
            .removePrefix("bytes=")
            .split("-")
            .map { it.toInt() }
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(206)
            .message("Partial Content")
            .header("Content-Range", "bytes $first-$last/${bytes.size}")
            .body(bytes.copyOfRange(first, last + 1).toResponseBody())
            .build()
    }

    private fun bundledPmTilesBytes(): ByteArray =
        app.assets.open("boundaries.pmtiles").use { it.readBytes() }

    private fun minimalRasterPmTilesBytes(): ByteArray {
        val bytes = ByteArray(128)
        "PMTiles\u0003".toByteArray().copyInto(bytes, 0)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putLong(8, 127L)
        buffer.putLong(16, 1L)
        buffer.putLong(56, 127L)
        buffer.putLong(64, 1L)
        bytes[97] = 1
        bytes[98] = 1
        bytes[99] = 2
        bytes[100] = 0
        bytes[101] = 1
        return bytes
    }

    @Before
    fun setUp() {
        clearBasemapStorage()
        wasInitialized = AppServicesContainer.isInitialized
        previousBasemapStore = if (wasInitialized) AppServicesContainer.basemapStore else null
    }

    @After
    fun tearDown() {
        setContainerState(initialized = wasInitialized, store = previousBasemapStore)
        clearBasemapStorage()
    }

    @Test
    fun uninitializedContainer_rendersNothing() {
        setContainerState(initialized = false)

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                BasemapSources()
            }
        }
        composeRule.waitForIdle()

        assertTrue(
            composeRule.onAllNodesWithText(str(R.string.basemap_sources)).fetchSemanticsNodes().isEmpty(),
        )
    }

    @Test
    fun dialogLifecycle_configureRemoteAttributionResetCancelAndBackDismiss() {
        val store = installTestBasemapStore(pmTilesRangeClient(bundledPmTilesBytes()))

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                BasemapSources()
            }
        }
        composeRule.waitForIdle()

        // Closed initially
        composeRule.onNodeWithText(str(R.string.basemap_sources)).assertIsDisplayed()
        composeRule.onNodeWithText(str(R.string.basemap_help)).assertDoesNotExist()

        // Open dialog and verify initial empty-selection state
        composeRule.onNodeWithText(str(R.string.basemap_sources)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.basemap_help)).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(str(R.string.basemap_file_help)).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(str(R.string.basemap_imported)).assertDoesNotExist()
        composeRule.onNodeWithText(str(R.string.basemap_reset)).assertDoesNotExist()

        // Typing remote URL exposes reset; clicking reset clears it
        composeRule.onNodeWithText(str(R.string.basemap_backup))
            .performScrollTo()
            .performTextReplacement("https://fallback.example.test/style.json")
        composeRule.onNodeWithText(str(R.string.basemap_archive))
            .performScrollTo()
            .performTextReplacement("https://tiles.example.test/map.pmtiles")
        composeRule.onNodeWithText(str(R.string.basemap_reset)).performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithText(str(R.string.basemap_reset)).assertDoesNotExist()

        // Re-enter remote URL and apply -> saves options and closes dialog
        composeRule.onNodeWithText(str(R.string.basemap_archive))
            .performScrollTo()
            .performTextReplacement("https://tiles.example.test/map.pmtiles")
        composeRule.onNodeWithText(str(R.string.basemap_apply)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText(str(R.string.basemap_backup)).fetchSemanticsNodes().isEmpty()
        }
        assertEquals("https://fallback.example.test/style.json", store.options.value.fallback)
        assertEquals("https://tiles.example.test/map.pmtiles", store.options.value.archive)
        assertEquals("Natural Earth", store.options.value.metadata?.attribution)

        // Re-open dialog: remote URL, attribution, and reset button appear
        composeRule.onNodeWithText(str(R.string.basemap_sources)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Natural Earth").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(str(R.string.basemap_reset)).performScrollTo().assertIsDisplayed()

        // Dismiss via Cancel button
        composeRule.onNodeWithText(str(android.R.string.cancel)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.basemap_backup)).assertDoesNotExist()

        // Re-open and dismiss via dialog onDismissRequest
        composeRule.onNodeWithText(str(R.string.basemap_sources)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.basemap_backup)).assertIsDisplayed()
        composeRule.runOnUiThread {
            val dialog = ShadowDialog.getLatestDialog()
            assertTrue(dialog is ComponentDialog)
            (dialog as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.basemap_backup)).assertDoesNotExist()
    }

    @Test
    fun blankAttributionMetadata_omitsAttributionText() {
        val store = installTestBasemapStore(pmTilesRangeClient(minimalRasterPmTilesBytes()))

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                BasemapSources()
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(str(R.string.basemap_sources)).performClick()
        composeRule.onNodeWithText(str(R.string.basemap_archive))
            .performScrollTo()
            .performTextReplacement("https://raster.example.test/map.pmtiles")
        composeRule.onNodeWithText(str(R.string.basemap_apply)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText(str(R.string.basemap_backup)).fetchSemanticsNodes().isEmpty()
        }
        assertNotNull(store.options.value.metadata)
        assertEquals("", store.options.value.metadata?.attribution)

        composeRule.onNodeWithText(str(R.string.basemap_sources)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.basemap_reset)).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Natural Earth").assertDoesNotExist()
    }

    @Test
    fun documentPicker_handlesNullCancelInvalidArchiveValidImportAndReset() {
        val store = installTestBasemapStore()
        val invalidUri = Uri.parse("content://com.geoauto.test/invalid.pmtiles")
        val validUri = Uri.parse("content://com.geoauto.test/valid.pmtiles")
        val shadowResolver = Shadows.shadowOf(app.contentResolver)
        shadowResolver.registerInputStream(invalidUri, ByteArrayInputStream("invalid".toByteArray()))
        shadowResolver.registerInputStream(validUri, ByteArrayInputStream(bundledPmTilesBytes()))

        var nextUri: Uri? = null
        val registry = OpenDocumentRegistry { nextUri }

        composeRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner(registry)) {
                GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                    BasemapSources()
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(str(R.string.basemap_sources)).performClick()
        composeRule.waitForIdle()

        // Null result from picker does nothing
        composeRule.onNodeWithText(str(R.string.basemap_import)).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.basemap_failed)).assertDoesNotExist()

        // Invalid archive surfaces failure banner and keeps dialog open
        nextUri = invalidUri
        composeRule.onNodeWithText(str(R.string.basemap_import)).performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText(str(R.string.basemap_failed)).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(str(R.string.basemap_failed)).performScrollTo().assertIsDisplayed()

        // Valid archive imports, updates selection, and closes dialog
        nextUri = validUri
        composeRule.onNodeWithText(str(R.string.basemap_import)).performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText(str(R.string.basemap_backup)).fetchSemanticsNodes().isEmpty()
        }
        assertTrue(store.options.value.archive.startsWith("file:"))

        // Re-open shows imported indicator and allows resetting back to OpenFreeMap
        composeRule.onNodeWithText(str(R.string.basemap_sources)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.basemap_imported)).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(str(R.string.basemap_reset)).performScrollTo().performClick()
        composeRule.onNodeWithText(str(R.string.basemap_imported)).assertDoesNotExist()

        composeRule.onNodeWithText(str(R.string.basemap_apply)).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText(str(R.string.basemap_backup)).fetchSemanticsNodes().isEmpty()
        }
        assertEquals("", store.options.value.archive)
    }

    @Test
    fun inFlightPerform_showsBusyDisablesControlsBlocksDismissAndIgnoresReentryBeforeFailure() {
        val requestStarted = CountDownLatch(1)
        val releaseResponse = CountDownLatch(1)
        val slowErrorClient = fakeClient { chain ->
            requestStarted.countDown()
            releaseResponse.await(5, TimeUnit.SECONDS)
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(500)
                .message("Server Error")
                .body(ByteArray(0).toResponseBody())
                .build()
        }
        val store = installTestBasemapStore(slowErrorClient)
        val unusedUri = Uri.parse("content://com.geoauto.test/unused.pmtiles")
        val registry = OpenDocumentRegistry(deferDispatch = true)

        composeRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner(registry)) {
                GeoSweepTheme(ThemeMode.DAYLIGHT) {
                    BasemapSources()
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(str(R.string.basemap_sources)).performClick()
        composeRule.waitForIdle()

        // Launch picker so we can deliver a callback while Apply is in-flight
        composeRule.onNodeWithText(str(R.string.basemap_import)).performScrollTo().performClick()
        composeRule.onNodeWithText(str(R.string.basemap_archive))
            .performScrollTo()
            .performTextReplacement("https://slow.example.test/map.pmtiles")
        composeRule.onNodeWithText(str(R.string.basemap_apply)).performClick()

        assertTrue(requestStarted.await(5, TimeUnit.SECONDS))
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText(str(R.string.basemap_busy)).fetchSemanticsNodes().isNotEmpty()
        }

        // Busy state shows progress message and disables fields and buttons
        composeRule.onNodeWithText(str(R.string.basemap_busy)).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(str(R.string.basemap_apply)).assertIsNotEnabled()
        composeRule.onNodeWithText(str(android.R.string.cancel)).assertIsNotEnabled()
        composeRule.onNodeWithText(str(R.string.basemap_import)).performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithText(str(R.string.basemap_reset)).performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithText(str(R.string.basemap_backup)).performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithText(str(R.string.basemap_archive)).performScrollTo().assertIsNotEnabled()

        // Back press is ignored while busy, and deferred picker result hits early busy guard
        composeRule.runOnUiThread {
            val dialog = ShadowDialog.getLatestDialog()
            assertTrue(dialog is ComponentDialog)
            (dialog as ComponentDialog).onBackPressedDispatcher.onBackPressed()
            registry.dispatchPending(unusedUri)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.basemap_busy)).performScrollTo().assertIsDisplayed()

        // Release HTTP 500 -> busy clears and failure text displays
        releaseResponse.countDown()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText(str(R.string.basemap_failed)).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(str(R.string.basemap_busy)).assertDoesNotExist()
        composeRule.onNodeWithText(str(R.string.basemap_apply)).assertIsEnabled()
        assertEquals("", store.options.value.archive)
    }

    @Test
    fun disposingWhileInFlight_rethrowsCancellationExceptionCleanly() {
        val requestStarted = CountDownLatch(1)
        val releaseResponse = CountDownLatch(1)
        val slowClient = fakeClient { chain ->
            requestStarted.countDown()
            releaseResponse.await(5, TimeUnit.SECONDS)
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(500)
                .message("Server Error")
                .body(ByteArray(0).toResponseBody())
                .build()
        }
        installTestBasemapStore(slowClient)
        var showBasemapSources by mutableStateOf(true)

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                if (showBasemapSources) {
                    BasemapSources()
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(str(R.string.basemap_sources)).performClick()
        composeRule.onNodeWithText(str(R.string.basemap_archive))
            .performScrollTo()
            .performTextReplacement("https://cancel.example.test/map.pmtiles")
        composeRule.onNodeWithText(str(R.string.basemap_apply)).performClick()

        assertTrue(requestStarted.await(5, TimeUnit.SECONDS))
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText(str(R.string.basemap_busy)).fetchSemanticsNodes().isNotEmpty()
        }

        // Remove composable from composition to cancel rememberCoroutineScope(), then unblock IO
        composeRule.runOnIdle { showBasemapSources = false }
        composeRule.waitForIdle()
        releaseResponse.countDown()
        composeRule.waitForIdle()

        assertFalse(
            composeRule.onAllNodesWithText(str(R.string.basemap_sources)).fetchSemanticsNodes().isNotEmpty(),
        )
    }
}
