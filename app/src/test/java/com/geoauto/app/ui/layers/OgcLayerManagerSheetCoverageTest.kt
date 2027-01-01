package com.geoauto.app.ui.layers

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composer
import androidx.compose.runtime.currentComposer
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.geoauto.app.catalog.CatalogEdrEndpoint
import com.geoauto.app.catalog.CatalogRepository
import com.geoauto.app.catalog.CatalogSignatureVerifier
import com.geoauto.app.data.DefaultEndpoints
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w480dp-h800dp")
class OgcLayerManagerSheetCoverageTest {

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

    private val sliderMatcher = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

    private fun nodeInCard(
        title: String,
        controlMatcher: SemanticsMatcher,
        label: String,
        pickNode: (titleNode: SemanticsNode, controls: List<SemanticsNode>) -> SemanticsNode?,
    ): SemanticsMatcher {
        fun findControlId(): Int? {
            val controls = composeRule.onAllNodes(controlMatcher).fetchSemanticsNodes()
            val titleNodes = composeRule.onAllNodesWithText(title, useUnmergedTree = true)
                .fetchSemanticsNodes()
                .sortedBy { it.boundsInRoot.top }
            for (titleNode in titleNodes) {
                pickNode(titleNode, controls)?.let { return it.id }
            }
            return null
        }

        val nodeId = findControlId()
            ?: run {
                if (composeRule.onAllNodesWithText(title, useUnmergedTree = true).fetchSemanticsNodes().isEmpty()) {
                    composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(title))
                    composeRule.waitForIdle()
                }
                findControlId() ?: run {
                    composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex))
                        .performSemanticsAction(SemanticsActions.ScrollToIndex) { it(0) }
                    composeRule.waitForIdle()
                    findControlId()
                }
            }
            ?: error("No $label found for '$title'")
        return controlMatcher and SemanticsMatcher("$label($title)") { it.id == nodeId }
    }

    private fun switchNearTitle(title: String): SemanticsMatcher =
        nodeInCard(title, isToggleable(), "switchNear") { titleNode, toggles ->
            toggles
                .filter {
                    abs(it.boundsInRoot.center.y - titleNode.boundsInRoot.center.y) <=
                        titleNode.boundsInRoot.height + it.boundsInRoot.height
                }
                .minByOrNull { abs(it.boundsInRoot.center.y - titleNode.boundsInRoot.center.y) }
        }

    private fun sliderInCard(title: String): SemanticsMatcher =
        nodeInCard(title, sliderMatcher, "sliderInCard") { titleNode, sliders ->
            sliders
                .filter { it.boundsInRoot.top >= titleNode.boundsInRoot.top }
                .minByOrNull { it.boundsInRoot.top - titleNode.boundsInRoot.top }
        }

    @Test
    fun launchedEffectCancellation_rethrowsWithoutSettingCatalogError() {
        val invoked = AtomicBoolean(false)
        val cacheDir = Files.createTempDirectory("ogc-layer-mgr-cancel").toFile().apply { deleteOnExit() }
        val repo = CatalogRepository(
            httpClient = OkHttpClient(),
            cacheDir = cacheDir,
            signatureVerifier = object : CatalogSignatureVerifier {
                override val isSupported: Boolean = false
                override fun verify(payloadBytes: ByteArray, signatureBase64: String): Boolean = false
            },
            readBundledAssetJson = {
                invoked.set(true)
                throw CancellationException("Catalog load cancelled")
            },
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Box(modifier = Modifier.width(360.dp)) {
                    OgcLayerManagerContent(
                        layers = emptyList(),
                        nexradEnabled = true,
                        nexradOpacity = 0.7f,
                        catalogRepository = repo,
                        onToggleNexrad = {},
                        onChangeNexradOpacity = {},
                        onToggleLayer = { _, _ -> },
                        onChangeLayerOpacity = { _, _ -> },
                        onAddLayer = {},
                        onSelectRadarPalette = {},
                        onOpenCustomOgcServer = {},
                        onDismiss = {},
                    )
                }
            }
        }
        composeRule.waitUntil(5_000L) { invoked.get() }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Map Layers").assertIsDisplayed()
        composeRule.onNodeWithText("Could not load catalog presets.").assertDoesNotExist()
        composeRule.onNodeWithText("Catalog load cancelled").assertDoesNotExist()
    }

    @Test
    fun catalogEdrFilter_coversAllUrlCollectionAndLegacyGuards() {
        val edrEdgeCasesCatalogJson = """
            {
              "schemaVersion": 2,
              "catalogVersion": "2026.12.13-v2",
              "generatedAtUtc": "2026-12-13T18:00:00Z",
              "defaultViewport": {"lat": 39.8283, "lon": -98.5795, "zoom": 4.5},
              "basemaps": [
                {
                  "id": "openfreemap-dark",
                  "title": "OpenFreeMap Dark",
                  "theme": "DARK",
                  "styleUrl": "https://tiles.openfreemap.org/styles/dark",
                  "attribution": "OpenFreeMap"
                }
              ],
              "layers": [
                {
                  "id": "iem-nexrad-n0q",
                  "title": "NEXRAD Base Reflectivity",
                  "protocol": "XYZ_TEMPORAL",
                  "tileUrlTemplate": "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913/{z}/{x}/{y}.png",
                  "tileIndexOrder": "ZXY",
                  "attribution": "NOAA / NWS"
                }
              ],
              "edrEndpoints": [
                {
                  "id": "noaa-nws",
                  "title": "NOAA / NWS Surface",
                  "baseCollectionUrl": "${DefaultEndpoints.NOAA_NWS_BASE_URL}",
                  "attribution": "NOAA / NWS"
                },
                {
                  "id": "http-only",
                  "title": "HTTP Non-TLS EDR",
                  "baseCollectionUrl": "http://weather.example/collections/forecast",
                  "attribution": "Insecure Example"
                },
                {
                  "id": "missing-collections",
                  "title": "Missing Collections EDR",
                  "baseCollectionUrl": "https://weather.example/edr",
                  "attribution": "Missing Segment"
                },
                {
                  "id": "blank-collection",
                  "title": "Blank Collection EDR",
                  "baseCollectionUrl": "https://weather.example/collections/   ",
                  "attribution": "Blank Segment"
                },
                {
                  "id": "slash-suffix",
                  "title": "Slash Suffix EDR",
                  "baseCollectionUrl": "https://weather.example/collections/forecast/extra",
                  "attribution": "Nested Path"
                },
                {
                  "id": "query-suffix",
                  "title": "Query Suffix EDR",
                  "baseCollectionUrl": "https://weather.example/collections/forecast?f=json",
                  "attribution": "Query String"
                },
                {
                  "id": "fragment-suffix",
                  "title": "Fragment Suffix EDR",
                  "baseCollectionUrl": "https://weather.example/collections/forecast#frag",
                  "attribution": "Fragment"
                },
                {
                  "id": "legacy-broken",
                  "title": "Legacy Broken Default EDR",
                  "baseCollectionUrl": "https://demo.pygeoapi.io/master/collections/icoads-sst",
                  "attribution": "Legacy Demo"
                },
                {
                  "id": "valid-custom",
                  "title": "Valid Custom EDR",
                  "baseCollectionUrl": "https://weather.example/collections/valid-station",
                  "attribution": "Custom Met"
                }
              ]
            }
        """.trimIndent()
        val resolved = AtomicBoolean(false)
        val cacheDir = Files.createTempDirectory("ogc-layer-mgr-edr-filter").toFile().apply { deleteOnExit() }
        val repo = CatalogRepository(
            httpClient = OkHttpClient(),
            cacheDir = cacheDir,
            signatureVerifier = object : CatalogSignatureVerifier {
                override val isSupported: Boolean = false
                override fun verify(payloadBytes: ByteArray, signatureBase64: String): Boolean = false
            },
            readBundledAssetJson = { edrEdgeCasesCatalogJson },
            onLayersResolved = { resolved.set(true) },
        )
        val selectedEdr = mutableListOf<CatalogEdrEndpoint>()

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Box(modifier = Modifier.width(360.dp)) {
                    OgcLayerManagerContent(
                        layers = emptyList(),
                        nexradEnabled = true,
                        nexradOpacity = 0.7f,
                        catalogRepository = repo,
                        onToggleNexrad = {},
                        onChangeNexradOpacity = {},
                        onToggleLayer = { _, _ -> },
                        onChangeLayerOpacity = { _, _ -> },
                        onAddLayer = {},
                        onSelectRadarPalette = {},
                        activeEdrBaseUrl = DefaultEndpoints.NOAA_NWS_BASE_URL,
                        onSelectEdrPreset = { selectedEdr += it },
                        onOpenCustomOgcServer = {},
                        onDismiss = {},
                    )
                }
            }
        }
        composeRule.waitUntil(5_000L) { resolved.get() }
        composeRule.waitForIdle()

        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Valid Custom EDR"))
        composeRule.onNodeWithText("NOAA / NWS Surface").assertIsDisplayed()
        composeRule.onNodeWithText("Valid Custom EDR").assertIsDisplayed()
        composeRule.onNodeWithText("HTTP Non-TLS EDR").assertDoesNotExist()
        composeRule.onNodeWithText("Missing Collections EDR").assertDoesNotExist()
        composeRule.onNodeWithText("Blank Collection EDR").assertDoesNotExist()
        composeRule.onNodeWithText("Slash Suffix EDR").assertDoesNotExist()
        composeRule.onNodeWithText("Query Suffix EDR").assertDoesNotExist()
        composeRule.onNodeWithText("Fragment Suffix EDR").assertDoesNotExist()
        composeRule.onNodeWithText("Legacy Broken Default EDR").assertDoesNotExist()

        composeRule.onNodeWithText("Active").assertIsNotEnabled()
        composeRule.onNodeWithText("Select").assertIsEnabled().performClick()
        assertEquals(listOf("valid-custom"), selectedEdr.map { it.id })
    }

    @Test
    fun layerManagerPreview_rendersDefaultLayersAndExercisesInteractiveControls() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                InvokePreview(methodName = "LayerManagerPreview")
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Map Layers").assertIsDisplayed()
        composeRule.onNodeWithText("US NEXRAD").assertIsDisplayed()
        composeRule.onNodeWithText("OpenFreeMap").assertIsDisplayed()
        composeRule.onNodeWithText("Dark Basemap").assertIsDisplayed()

        composeRule.onNode(switchNearTitle("US NEXRAD")).performClick()
        composeRule.onNode(sliderInCard("US NEXRAD"))
            .performSemanticsAction(SemanticsActions.SetProgress) { it(0.6f) }

        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("OpenFreeMap"))
        composeRule.onNode(switchNearTitle("OpenFreeMap")).performClick()
        composeRule.onNode(sliderInCard("OpenFreeMap"))
            .performSemanticsAction(SemanticsActions.SetProgress) { it(0.8f) }

        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Regional Radar"))
        composeRule.onNodeWithText("Regional Radar").assertIsDisplayed()
        composeRule.onNode(switchNearTitle("Regional Radar")).performClick()
        composeRule.onNode(sliderInCard("Regional Radar"))
            .performSemanticsAction(SemanticsActions.SetProgress) { it(0.5f) }

        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Colorblind CUD"))
        composeRule.onNodeWithText("Colorblind CUD").performClick()

        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("row_advanced_ogc"))
        composeRule.onNodeWithTag("row_advanced_ogc").performClick()

        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Map Layers"))
        composeRule.onNodeWithContentDescription("Close map layers").performClick()
        composeRule.waitForIdle()
    }

    @Composable
    private fun InvokePreview(methodName: String) {
        val composer = currentComposer
        val method = Class.forName("com.geoauto.app.ui.layers.OgcLayerManagerSheetKt")
            .getDeclaredMethod(
                methodName,
                Composer::class.java,
                Int::class.javaPrimitiveType,
            )
        method.isAccessible = true
        method.invoke(null, composer, 0)
    }
}
