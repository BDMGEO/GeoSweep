package com.geoauto.app.ui.layers

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import com.geoauto.app.catalog.CatalogLayer
import com.geoauto.app.catalog.CatalogRepository
import com.geoauto.app.catalog.CatalogSignatureVerifier
import com.geoauto.app.data.DefaultEndpoints
import com.geoauto.app.map.RadarColorMode
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean

import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class OgcLayerManagerBehaviorTest {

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
            val controls = composeRule.onAllNodes(controlMatcher)
                .fetchSemanticsNodes()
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

    private val sampleCatalogJson = """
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
            },
            {
              "id": "ogc-precip",
              "title": "OGC Precip Rate",
              "protocol": "OGC_API_TILES",
              "tileUrlTemplate": "https://tiles.example.org/collections/precip/tiles/WebMercatorQuad/{z}/{y}/{x}",
              "tileIndexOrder": "ZYX",
              "defaultOpacity": 0.65,
              "attribution": "Example Met"
            },
            {
              "id": "ogc-existing",
              "title": "Already Active OGC",
              "protocol": "OGC_API_TILES",
              "tileUrlTemplate": "https://tiles.example.org/collections/active/tiles/WebMercatorQuad/{z}/{y}/{x}",
              "tileIndexOrder": "ZYX",
              "attribution": "Example Met"
            },
            {
              "id": "iem-goes-east-ir",
              "title": "GOES-East Clean IR",
              "protocol": "XYZ_TEMPORAL",
              "tileUrlTemplate": "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/goes_east_conus_ch13/{z}/{x}/{y}.png",
              "tileIndexOrder": "ZXY",
              "attribution": "NOAA GOES-East"
            },
            {
              "id": "legend-rain",
              "title": "Rain Accumulation",
              "protocol": "XYZ_TEMPORAL",
              "tileUrlTemplate": "https://tiles.example.org/rain/{z}/{x}/{y}.png",
              "tileIndexOrder": "ZXY",
              "attribution": "Rain Feed",
              "legend": {
                "unit": "mm/h",
                "stops": [
                  {"value": 0, "color": "invalid-hex"},
                  {"value": 5, "color": "#00FF00"},
                  {"value": 25, "color": "#FF0000"}
                ]
              }
            },
            {
              "id": "generic-cloud",
              "title": "Visible Cloud Cover",
              "protocol": "XYZ_TEMPORAL",
              "tileUrlTemplate": "https://tiles.example.org/cloud/{z}/{x}/{y}.png",
              "tileIndexOrder": "ZXY",
              "attribution": "Cloud Feed"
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
              "id": "regional-obs",
              "title": "Regional observations Global",
              "baseCollectionUrl": "https://weather.example/collections/forecast",
              "attribution": "Regional observations"
            },
            {
              "id": "ignored-edr",
              "title": "Filtered Out EDR",
              "baseCollectionUrl": "https://unlisted.example.org/edr",
              "attribution": "Unlisted"
            }
          ]
        }
    """.trimIndent()

    private fun fakeCatalogRepository(
        verifiedRemote: Boolean,
        catalogJson: String = sampleCatalogJson,
        throwOnBundled: Boolean = false,
        onResolved: () -> Unit = {},
    ): CatalogRepository {
        val cacheDir = Files.createTempDirectory("ogc-layer-mgr-test").toFile().apply {
            deleteOnExit()
        }
        val httpClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val isSig = req.url.encodedPath.endsWith(".sig")
                val body = if (isSig) "c2lnbmF0dXJl" else catalogJson
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()
        val verifier = object : CatalogSignatureVerifier {
            override val isSupported: Boolean = verifiedRemote
            override fun verify(payloadBytes: ByteArray, signatureBase64: String): Boolean = verifiedRemote
        }
        return CatalogRepository(
            httpClient = httpClient,
            cacheDir = cacheDir,
            signatureVerifier = verifier,
            readBundledAssetJson = {
                if (throwOnBundled) throw IllegalStateException("Corrupt bundled catalog")
                catalogJson
            },
            remoteCatalogUrl = "https://catalog.example.test/v1.json",
            remoteSignatureUrl = "https://catalog.example.test/v1.json.sig",
            onLayersResolved = { onResolved() },
        )
    }

    @Test
    fun nexradBasemapAndPaletteControls_updateStateAndFireCallbacks() {
        var nexradEnabled by mutableStateOf(true)
        var nexradOpacity by mutableFloatStateOf(0.5f)
        var basemapEnabled by mutableStateOf(true)
        var basemapOpacity by mutableFloatStateOf(0.4f)
        var palette by mutableStateOf(RadarColorMode.STANDARD_NEXRAD)
        var dismissCount = 0
        var openCustomCount = 0
        var openOfflineCount = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Box(modifier = Modifier.width(360.dp)) {
                    OgcLayerManagerContent(
                        layers = emptyList(),
                        nexradEnabled = nexradEnabled,
                        nexradOpacity = nexradOpacity,
                        basemapTitle = "OpenFreeMap",
                        basemapSubtitle = "Dark Basemap",
                        basemapEnabled = basemapEnabled,
                        basemapOpacity = basemapOpacity,
                        radarColorMode = palette,
                        viewportLat = 39.8,
                        viewportLon = -98.5,
                        onToggleNexrad = { nexradEnabled = it },
                        onChangeNexradOpacity = { nexradOpacity = it },
                        onToggleBasemap = { basemapEnabled = it },
                        onChangeBasemapOpacity = { basemapOpacity = it },
                        onToggleLayer = { _, _ -> },
                        onChangeLayerOpacity = { _, _ -> },
                        onAddLayer = {},
                        onSelectRadarPalette = { palette = it },
                        onOpenCustomOgcServer = { openCustomCount++ },
                        onOpenOfflineBasemaps = { openOfflineCount++ },
                        onDismiss = { dismissCount++ },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Inside CONUS -> no coverage warning banner.
        composeRule.onNodeWithText("Outside CONUS", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Map Layers").assertIsDisplayed()
        composeRule.onNodeWithText("US NEXRAD").assertIsDisplayed()
        composeRule.onNodeWithText("50%").assertIsDisplayed()
        composeRule.onNodeWithText("dBZ").assertIsDisplayed()

        // External opacity update syncs LaunchedEffect(clampedOpacity).
        composeRule.runOnIdle { nexradOpacity = 0.25f }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("25%").assertIsDisplayed()

        // Adjust NEXRAD and Basemap opacity sliders.
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("US NEXRAD"))
        composeRule.onNode(sliderInCard("US NEXRAD"))
            .performSemanticsAction(SemanticsActions.SetProgress) { it(0.8f) }
        composeRule.waitForIdle()
        assertTrue("Expected NEXRAD opacity > 0.25, was $nexradOpacity", nexradOpacity > 0.25f)

        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("OpenFreeMap"))
        composeRule.onNode(sliderInCard("OpenFreeMap"))
            .performSemanticsAction(SemanticsActions.SetProgress) { it(0.8f) }
        composeRule.waitForIdle()
        assertTrue("Expected basemap opacity > 0.4, was $basemapOpacity", basemapOpacity > 0.4f)

        // Toggle Colorblind CUD palette and back to Classic NEXRAD.
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Colorblind CUD"))
        composeRule.onNodeWithText("Colorblind CUD").performClick()
        composeRule.waitForIdle()
        assertEquals(RadarColorMode.CUD_COLORBLIND_SAFE, palette)

        composeRule.onNodeWithText("Classic NEXRAD").performClick()
        composeRule.waitForIdle()
        assertEquals(RadarColorMode.STANDARD_NEXRAD, palette)

        // Action rows.
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("row_offline_basemaps"))
        composeRule.onNodeWithTag("row_offline_basemaps").performClick()
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("row_advanced_ogc"))
        composeRule.onNodeWithTag("row_advanced_ogc").performClick()
        assertEquals(1, openOfflineCount)
        assertEquals(1, openCustomCount)

        // Scroll back to top, toggle NEXRAD & Basemap off, verify palette hides and sliders disable.
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("US NEXRAD"))
        composeRule.onNode(switchNearTitle("US NEXRAD")).performClick()
        composeRule.waitForIdle()
        assertFalse(nexradEnabled)
        composeRule.onNodeWithText("Radar Palette").assertDoesNotExist()
        composeRule.onNode(sliderInCard("US NEXRAD")).assertIsNotEnabled()

        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("OpenFreeMap"))
        composeRule.onNode(switchNearTitle("OpenFreeMap")).performClick()
        composeRule.waitForIdle()
        assertFalse(basemapEnabled)
        composeRule.onNode(sliderInCard("OpenFreeMap")).assertIsNotEnabled()

        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Map Layers"))
        composeRule.onNodeWithContentDescription("Close map layers").performClick()
        assertEquals(1, dismissCount)
    }

    @Test
    fun customLayersAndConusWarning_toggleOpacityRemoveAndSubtitlesInDaylight() {
        val rasterLayer = MapLayerConfig(
            id = "raster-blank",
            name = "Custom Raster",
            urlTemplate = "https://example.org/r/{z}/{y}/{x}.png",
            type = MapLayerType.RASTER,
            cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
            opacity = 0.3f,
            enabled = true,
            attributionText = "",
        )
        val attributedLayer = MapLayerConfig(
            id = "attributed-layer",
            name = "Attributed Vector",
            urlTemplate = "https://example.org/a/{z}/{y}/{x}.pbf",
            type = MapLayerType.VECTOR,
            sourceLayer = "boundaries",
            cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
            opacity = 0.6f,
            enabled = true,
            attributionText = "NOAA Boundaries",
        )
        var layers by mutableStateOf(listOf(rasterLayer))
        val toggledEvents = mutableListOf<Pair<String, Boolean>>()
        val opacityEvents = mutableListOf<Pair<String, Float>>()
        val removedIds = mutableListOf<String>()

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                Box(modifier = Modifier.width(360.dp)) {
                    OgcLayerManagerContent(
                        layers = layers,
                        nexradEnabled = false,
                        nexradOpacity = 0.7f,
                        viewportLat = 51.5074,
                        viewportLon = -0.1278,
                        onToggleNexrad = {},
                        onChangeNexradOpacity = {},
                        onToggleLayer = { id, enabled ->
                            toggledEvents += id to enabled
                            layers = layers.map { if (it.id == id) it.copy(enabled = enabled) else it }
                        },
                        onChangeLayerOpacity = { id, opacity ->
                            opacityEvents += id to opacity
                            layers = layers.map { if (it.id == id) it.copy(opacity = opacity) else it }
                        },
                        onAddLayer = {},
                        onRemoveLayer = { id ->
                            removedIds += id
                            layers = layers.filterNot { it.id == id }
                        },
                        onSelectRadarPalette = {},
                        onOpenCustomOgcServer = {},
                        onDismiss = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val vectorLayer = MapLayerConfig(
            id = "vector-blank",
            name = "Road Vector",
            urlTemplate = "https://example.org/v/{z}/{y}/{x}.pbf",
            type = MapLayerType.VECTOR,
            sourceLayer = "roads",
            cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
            opacity = 0.8f,
            enabled = false,
            attributionText = "",
        )
        // Outside CONUS warning banner is shown and disabled NEXRAD hides percentage.
        composeRule.onNodeWithText("Outside CONUS radar coverage", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("70%").assertDoesNotExist()

        // Scroll custom raster layer into view and toggle off/on via its Switch.
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Custom Raster"))
        composeRule.onNodeWithText("Custom Raster").assertIsDisplayed()
        composeRule.onNodeWithText("OGC Raster Tiles").assertIsDisplayed()
        composeRule.onNode(switchNearTitle("Custom Raster")).performClick()
        composeRule.waitForIdle()
        assertTrue(toggledEvents.any { it == ("raster-blank" to false) })

        composeRule.onNode(switchNearTitle("Custom Raster")).performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Remove"))
        composeRule.onNode(sliderInCard("Custom Raster"))
            .performSemanticsAction(SemanticsActions.SetProgress) { it(0.8f) }
        composeRule.waitForIdle()
        assertTrue(opacityEvents.any { it.first == "raster-blank" && it.second > 0.3f })

        // Remove custom raster layer.
        composeRule.onNodeWithText("Remove").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("raster-blank"), removedIds)
        composeRule.onNodeWithText("Custom Raster").assertDoesNotExist()

        // Verify vector layer fallback subtitle ("OGC Vector Tiles") and non-blank attribution subtitle.
        composeRule.runOnIdle { layers = listOf(vectorLayer, attributedLayer) }
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Road Vector"))
        composeRule.onNodeWithText("OGC Vector Tiles").assertIsDisplayed()
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Attributed Vector"))
        composeRule.onNodeWithText("NOAA Boundaries").assertIsDisplayed()
    }

    @Test
    fun catalogPresets_signedVerifiedSupportsAddActivateAndEdrSelection() {
        val compactCatalogJson = """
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
                  "id": "ogc-precip",
                  "title": "OGC Precip Rate",
                  "protocol": "OGC_API_TILES",
                  "tileUrlTemplate": "https://tiles.example.org/collections/precip/tiles/WebMercatorQuad/{z}/{y}/{x}",
                  "tileIndexOrder": "ZYX",
                  "defaultOpacity": 0.65,
                  "attribution": "Example Met"
                },
                {
                  "id": "ogc-existing",
                  "title": "Already Active OGC",
                  "protocol": "OGC_API_TILES",
                  "tileUrlTemplate": "https://tiles.example.org/collections/active/tiles/WebMercatorQuad/{z}/{y}/{x}",
                  "tileIndexOrder": "ZYX",
                  "attribution": "Example Met"
                },
                {
                  "id": "iem-goes-east-ir",
                  "title": "GOES-East Clean IR",
                  "protocol": "XYZ_TEMPORAL",
                  "tileUrlTemplate": "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/goes_east_conus_ch13/{z}/{x}/{y}.png",
                  "tileIndexOrder": "ZXY",
                  "attribution": "NOAA GOES-East"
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
                  "id": "regional-obs",
                  "title": "Regional observations Global",
                  "baseCollectionUrl": "https://weather.example/collections/forecast",
                  "attribution": "Regional observations"
                },
                {
                  "id": "ignored-edr",
                  "title": "Filtered Out EDR",
                  "baseCollectionUrl": "https://unlisted.example.org/edr",
                  "attribution": "Unlisted"
                }
              ]
            }
        """.trimIndent()
        val resolved = AtomicBoolean(false)
        val repo = fakeCatalogRepository(
            verifiedRemote = true,
            catalogJson = compactCatalogJson,
        ) { resolved.set(true) }
        val existingLayer = MapLayerConfig(
            id = "existing-ogc",
            name = "Already Active OGC",
            urlTemplate = "https://tiles.example.org/collections/active/tiles/WebMercatorQuad/{z}/{y}/{x}",
            type = MapLayerType.RASTER,
            cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
            attributionText = "Example Met",
        )
        val addedLayers = mutableListOf<MapLayerConfig>()
        val activatedTemporal = mutableListOf<CatalogLayer>()
        val selectedEdr = mutableListOf<CatalogEdrEndpoint>()

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Box(modifier = Modifier.width(360.dp)) {
                    OgcLayerManagerContent(
                        layers = listOf(existingLayer),
                        nexradEnabled = true,
                        nexradOpacity = 0.7f,
                        catalogRepository = repo,
                        onToggleNexrad = {},
                        onChangeNexradOpacity = {},
                        onToggleLayer = { _, _ -> },
                        onChangeLayerOpacity = { _, _ -> },
                        onAddLayer = { addedLayers += it },
                        onSelectRadarPalette = {},
                        activeTemporalPresetIds = emptySet(),
                        onActivateTemporalPreset = { activatedTemporal += it },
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

        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Signed Catalog Verified"))
        composeRule.onNodeWithText("Signed Catalog Verified").assertIsDisplayed()

        // Add unadded OGC preset; verify already-active preset shows disabled "Added".
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Add"))
        composeRule.onNodeWithText("Add").assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(1, addedLayers.size)
        assertEquals("ogc-precip", addedLayers.single().id)
        composeRule.onNodeWithText("Added").assertIsNotEnabled()

        // Scroll to and activate a temporal preset.
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Activate"))
        composeRule.onNodeWithText("Activate").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("iem-goes-east-ir"), activatedTemporal.map { it.id })

        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Point telemetry source (this session)"))
        composeRule.onNodeWithText("Point telemetry source (this session)").assertIsDisplayed()
        composeRule.onNodeWithText("Filtered Out EDR").assertDoesNotExist()
        composeRule.onNodeWithText("Active").assertIsNotEnabled()
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Select"))
        composeRule.onNodeWithText("Select").assertIsEnabled().performClick()
        assertEquals(1, selectedEdr.size)
        assertEquals("regional-obs", selectedEdr.single().id)
    }

    @Test
    fun catalogPresets_bundledBadgeAndActiveNonNexradOverlaysCoverColorBars() {
        val resolved = AtomicBoolean(false)
        val repo = fakeCatalogRepository(verifiedRemote = false) { resolved.set(true) }
        var activeTemporalIds by mutableStateOf(setOf("legend-rain"))
        var overlayOpacity by mutableFloatStateOf(0.4f)
        val deactivated = mutableListOf<String>()

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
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
                        activeTemporalPresetIds = activeTemporalIds,
                        activeCatalogOverlayOpacity = overlayOpacity,
                        onChangeCatalogOverlayOpacity = { overlayOpacity = it },
                        onActivateTemporalPreset = { layer -> deactivated += layer.id },
                        onOpenCustomOgcServer = {},
                        onDismiss = {},
                    )
                }
            }
        }
        composeRule.waitUntil(5_000L) { resolved.get() }
        composeRule.waitForIdle()

        // Active overlay with legend stops renders custom color bar unit & hides Radar Palette.
        composeRule.onAllNodesWithText("Rain Accumulation")[0].assertIsDisplayed()
        composeRule.onNodeWithText("mm/h").assertIsDisplayed()
        composeRule.onNodeWithText("US NEXRAD").assertDoesNotExist()
        composeRule.onNodeWithText("Radar Palette").assertDoesNotExist()

        // Adjust active overlay opacity and toggle it off.
        composeRule.onNode(sliderInCard("Rain Accumulation"))
            .performSemanticsAction(SemanticsActions.SetProgress) { it(0.8f) }
        composeRule.waitForIdle()
        assertTrue(overlayOpacity > 0.4f)

        // Verify Active badge button in CatalogPresetsCard before toggling overlay off.
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Active"))
        composeRule.onNodeWithText("Active").assertIsDisplayed()

        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Rain Accumulation"))
        composeRule.onNode(switchNearTitle("Rain Accumulation")).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("legend-rain"), deactivated)

        // Switch active overlay to GOES IR (IR fallback color bar).
        composeRule.runOnIdle { activeTemporalIds = setOf("iem-goes-east-ir") }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("GOES-East Clean IR")[0].assertIsDisplayed()
        composeRule.onNodeWithText("IR").assertIsDisplayed()

        // Switch active overlay to generic non-IR layer (grayscale fallback color bar).
        composeRule.runOnIdle { activeTemporalIds = setOf("generic-cloud") }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Visible Cloud Cover")[0].assertIsDisplayed()

        // Bundled catalog badge shown in CatalogPresetsCard.
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Bundled catalog"))
        composeRule.onNodeWithText("Bundled catalog").assertIsDisplayed()
    }

    @Test
    fun catalogPresets_displaysErrorWhenRepositoryThrows() {
        val repo = fakeCatalogRepository(verifiedRemote = false, throwOnBundled = true)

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
        composeRule.waitUntil(5_000L) {
            runCatching {
                composeRule.onNode(hasScrollToNodeAction())
                    .performScrollToNode(hasText("Corrupt bundled catalog"))
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithText("Corrupt bundled catalog").assertIsDisplayed()
    }

    @Test
    fun catalogPresets_displaysErrorFallbackWhenExceptionHasNullMessage() {
        val cacheDir = Files.createTempDirectory("ogc-layer-mgr-null-err").toFile().apply { deleteOnExit() }
        val repo = CatalogRepository(
            httpClient = OkHttpClient(),
            cacheDir = cacheDir,
            signatureVerifier = object : CatalogSignatureVerifier {
                override val isSupported: Boolean = false
                override fun verify(payloadBytes: ByteArray, signatureBase64: String): Boolean = false
            },
            readBundledAssetJson = { throw IllegalStateException() },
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
        composeRule.waitUntil(5_000L) {
            runCatching {
                composeRule.onNode(hasScrollToNodeAction())
                    .performScrollToNode(hasText("Could not load catalog presets."))
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithText("Could not load catalog presets.").assertIsDisplayed()
    }

    @Test
    fun catalogPresets_localCacheNotModifiedNullCallbacksAndSingleStopLegendFallback() {
        val singleStopCatalogJson = """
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
                  "id": "single-stop-ir",
                  "title": "Single Stop Layer",
                  "protocol": "XYZ_TEMPORAL",
                  "tileUrlTemplate": "https://tiles.example.org/ir/{z}/{x}/{y}.png",
                  "tileIndexOrder": "ZXY",
                  "attribution": "IR Feed",
                  "legend": {
                    "unit": "K",
                    "stops": [
                      {"value": 200, "color": "#FFFFFF"}
                    ]
                  }
                },
                {
                  "id": "unsupported-wms",
                  "title": "Unsupported WMS Layer",
                  "protocol": "WMS",
                  "tileIndexOrder": "ZXY",
                  "attribution": "WMS Feed"
                }
              ],
              "edrEndpoints": [
                {
                  "id": "noaa-nws",
                  "title": "NOAA / NWS Surface",
                  "baseCollectionUrl": "${DefaultEndpoints.NOAA_NWS_BASE_URL}",
                  "attribution": "NOAA / NWS"
                }
              ]
            }
        """.trimIndent()
        val cacheDir = Files.createTempDirectory("ogc-layer-mgr-304").toFile().apply { deleteOnExit() }
        var return304 = false
        val httpClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val isSig = req.url.encodedPath.endsWith(".sig")
                if (return304 && !isSig) {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(304)
                        .message("Not Modified")
                        .body("".toResponseBody(null))
                        .build()
                } else {
                    val body = if (isSig) "c2lnbmF0dXJl" else singleStopCatalogJson
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("ETag", "\"v2-etag\"")
                        .body(body.toResponseBody("application/json".toMediaType()))
                        .build()
                }
            })
            .build()
        val resolved = AtomicBoolean(false)
        val repo = CatalogRepository(
            httpClient = httpClient,
            cacheDir = cacheDir,
            signatureVerifier = object : CatalogSignatureVerifier {
                override val isSupported: Boolean = true
                override fun verify(payloadBytes: ByteArray, signatureBase64: String): Boolean = true
            },
            readBundledAssetJson = { singleStopCatalogJson },
            remoteCatalogUrl = "https://catalog.example.test/v1.json",
            remoteSignatureUrl = "https://catalog.example.test/v1.json.sig",
            onLayersResolved = { resolved.set(true) },
        )
        // Seed cache + ETag on first call, then force HTTP 304 -> LOCAL_CACHE_NOT_MODIFIED.
        repo.resolveCatalog()
        resolved.set(false)
        return304 = true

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
                        activeTemporalPresetIds = setOf("single-stop-ir"),
                        onActivateTemporalPreset = null,
                        onSelectEdrPreset = null,
                        onOpenCustomOgcServer = {},
                        onOpenOfflineBasemaps = null,
                        onDismiss = {},
                    )
                }
            }
        }
        composeRule.waitUntil(5_000L) { resolved.get() }
        composeRule.waitForIdle()

        // Single valid legend stop falls back to IR color bar ("IR", not "K").
        composeRule.onNodeWithText("Single Stop Layer").assertIsDisplayed()
        composeRule.onNodeWithText("IR").assertIsDisplayed()
        composeRule.onNodeWithText("K").assertDoesNotExist()

        // LOCAL_CACHE_NOT_MODIFIED renders Signed Catalog Verified; null callbacks omit sections/rows.
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Signed Catalog Verified"))
        composeRule.onNodeWithText("Signed Catalog Verified").assertIsDisplayed()
        composeRule.onNodeWithText("Unsupported WMS Layer").assertDoesNotExist()
        composeRule.onNodeWithText("Activate").assertDoesNotExist()
        composeRule.onNodeWithText("Point telemetry source (this session)").assertDoesNotExist()
        composeRule.onNodeWithTag("row_offline_basemaps").assertDoesNotExist()
    }

    @Test
    fun modalOgcLayerManagerSheet_dismissesAndOpensOfflineAndCustomServer() {
        var dismissCount = 0
        var openOfflineCount = 0
        var openCustomCount = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                OgcLayerManagerSheet(
                    layers = emptyList(),
                    nexradEnabled = true,
                    nexradOpacity = 0.75f,
                    onToggleNexrad = {},
                    onChangeNexradOpacity = {},
                    onToggleLayer = { _, _ -> },
                    onChangeLayerOpacity = { _, _ -> },
                    onAddLayer = {},
                    onSelectRadarPalette = {},
                    onOpenCustomOgcServer = { openCustomCount++ },
                    onOpenOfflineBasemaps = { openOfflineCount++ },
                    onDismiss = { dismissCount++ },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Map Layers").assertIsDisplayed()
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("row_offline_basemaps"))
        composeRule.onNodeWithTag("row_offline_basemaps").performClick()
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("row_advanced_ogc"))
        composeRule.onNodeWithTag("row_advanced_ogc").performClick()

        assertEquals(1, openOfflineCount)
        assertEquals(1, openCustomCount)
        assertEquals(2, dismissCount)
    }

    @Test
    fun modalOgcLayerManagerSheet_withoutOfflineBasemapsHidesOfflineRow() {
        var dismissCount = 0
        var openCustomCount = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                OgcLayerManagerSheet(
                    layers = emptyList(),
                    nexradEnabled = false,
                    nexradOpacity = 0.5f,
                    onToggleNexrad = {},
                    onChangeNexradOpacity = {},
                    onToggleLayer = { _, _ -> },
                    onChangeLayerOpacity = { _, _ -> },
                    onAddLayer = {},
                    onSelectRadarPalette = {},
                    onOpenCustomOgcServer = { openCustomCount++ },
                    onOpenOfflineBasemaps = null,
                    onDismiss = { dismissCount++ },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("row_offline_basemaps").assertDoesNotExist()
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("row_advanced_ogc"))
        composeRule.onNodeWithTag("row_advanced_ogc").performClick()

        assertEquals(1, openCustomCount)
        assertEquals(1, dismissCount)
    }
}
