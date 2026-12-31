package com.geoauto.app.ui

import com.geoauto.app.config.OgcMapConfiguration
import com.geoauto.app.config.OgcMapConfigurationPersistence
import com.geoauto.app.config.PortableConfig
import com.geoauto.app.config.PortableLayerPreset
import com.geoauto.app.config.PortableOgcEndpoint
import com.geoauto.app.config.UnitPreference
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType
import com.geoauto.app.offline.VectorStyleLayerType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections

class MainActivityConfigActionsTest {

    private class FakeOgcMapConfigurationPersistence(
        private val saveError: Throwable? = null,
    ) : OgcMapConfigurationPersistence {
        val saved: MutableList<OgcMapConfiguration> = Collections.synchronizedList(mutableListOf())
        var clearCount: Int = 0
            private set

        override suspend fun load(): OgcMapConfiguration? = saved.lastOrNull()

        override suspend fun save(configuration: OgcMapConfiguration) {
            saveError?.let { throw it }
            saved.add(configuration)
        }

        override suspend fun clear() {
            clearCount += 1
            saved.clear()
        }
    }

    private val radarLayer = MapLayerConfig(
        id = "nexrad",
        name = "NEXRAD Radar",
        urlTemplate = "https://tiles.example.org/nexrad/{z}/{y}/{x}.png",
        type = MapLayerType.RASTER,
        cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
        opacity = 0.72f,
        enabled = true,
    )

    private val satelliteLayer = MapLayerConfig(
        id = "goes_ir",
        name = "Satellite IR",
        urlTemplate = "https://tiles.example.org/goes/{z}/{y}/{x}.png",
        type = MapLayerType.RASTER,
        cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
        opacity = 0.55f,
        enabled = false,
    )

    private val vectorLayer = MapLayerConfig(
        id = "roads_vec",
        name = "Highway Vector",
        urlTemplate = "https://tiles.example.org/roads/{z}/{y}/{x}.pbf",
        type = MapLayerType.VECTOR,
        sourceLayer = "roads",
        cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
        opacity = 0.6f,
        enabled = true,
        vectorStyleLayerType = VectorStyleLayerType.LINE,
    )

    @Before
    fun setUp() {
        LiveGeoRepository.resetForTests()
    }

    @After
    fun tearDown() {
        LiveGeoRepository.resetForTests()
    }

    @Test
    fun persistAndApplyLayers_updatesRepositorySynchronouslyAndPersistsConfiguration() = runBlocking {
        val store = FakeOgcMapConfigurationPersistence()
        val layers = listOf(radarLayer, satelliteLayer)
        val endpoint = "https://ogc.example.org/api"

        coroutineScope {
            persistAndApplyLayers(
                endpoint = endpoint,
                layers = layers,
                scope = this,
                store = store,
            )
            // Repository state must be applied synchronously before async persistence finishes.
            assertEquals(endpoint, LiveGeoRepository.state.value.ogcBaseUrl)
            assertEquals(layers, LiveGeoRepository.state.value.ogcLayers)
        }

        assertEquals(1, store.saved.size)
        assertEquals(OgcMapConfiguration(endpoint, layers), store.saved.single())
    }

    @Test
    fun persistAndApplyLayers_handlesEmptyLayerList() = runBlocking {
        val store = FakeOgcMapConfigurationPersistence()
        val endpoint = "https://ogc.example.org/empty"

        coroutineScope {
            persistAndApplyLayers(
                endpoint = endpoint,
                layers = emptyList(),
                scope = this,
                store = store,
            )
        }

        assertEquals(endpoint, LiveGeoRepository.state.value.ogcBaseUrl)
        assertTrue(LiveGeoRepository.state.value.ogcLayers.isEmpty())
        assertEquals(listOf(OgcMapConfiguration(endpoint, emptyList())), store.saved)
    }

    @Test
    fun persistAndApplyLayers_appliesRepositoryStateEvenWhenPersistenceThrows() = runBlocking {
        val expectedError = IllegalStateException("disk full")
        val store = FakeOgcMapConfigurationPersistence(saveError = expectedError)
        val caught = CompletableDeferred<Throwable>()
        val handler = CoroutineExceptionHandler { _, throwable ->
            caught.complete(throwable)
        }
        val scope = CoroutineScope(SupervisorJob() + handler)
        try {
            persistAndApplyLayers(
                endpoint = "https://ogc.example.org/failing",
                layers = listOf(radarLayer),
                scope = scope,
                store = store,
            )

            assertEquals("https://ogc.example.org/failing", LiveGeoRepository.state.value.ogcBaseUrl)
            assertEquals(listOf(radarLayer), LiveGeoRepository.state.value.ogcLayers)
            val thrown = caught.await()
            assertEquals(expectedError::class.java, thrown::class.java)
            assertEquals(expectedError.message, thrown.message)
            assertTrue(store.saved.isEmpty())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun applyImportedPortableConfig_matchesPresetsCaseInsensitivelyClampsOpacityAndPreservesUnmatched() = runBlocking {
        val store = FakeOgcMapConfigurationPersistence()
        val currentLayers = listOf(radarLayer, satelliteLayer, vectorLayer)
        val imported = PortableConfig(
            endpoints = listOf(
                PortableOgcEndpoint(name = "Primary", url = "https://ogc.example.org/v1/"),
                PortableOgcEndpoint(name = "Secondary", url = "https://secondary.example.org/v1"),
            ),
            layerPresets = listOf(
                PortableLayerPreset(name = "  nexrad radar  ", enabled = false, opacity = 1.6f),
                PortableLayerPreset(name = "SATELLITE IR", enabled = true, opacity = -0.25f),
                PortableLayerPreset(name = "Unknown Layer", enabled = true, opacity = 0.9f),
            ),
            unitPreference = UnitPreference.METRIC,
        )

        coroutineScope {
            applyImportedPortableConfig(
                imported = imported,
                currentLayers = currentLayers,
                scope = this,
                store = store,
            )
        }

        val expectedLayers = listOf(
            radarLayer.copy(enabled = false, opacity = 1f),
            satelliteLayer.copy(enabled = true, opacity = 0f),
            vectorLayer,
        )
        assertEquals("https://ogc.example.org/v1", LiveGeoRepository.state.value.ogcBaseUrl)
        assertEquals(expectedLayers, LiveGeoRepository.state.value.ogcLayers)
        assertEquals(
            listOf(OgcMapConfiguration("https://ogc.example.org/v1", expectedLayers)),
            store.saved,
        )
    }

    @Test
    fun applyImportedPortableConfig_duplicatePresetNamesUseLastNormalizedEntry() = runBlocking {
        val store = FakeOgcMapConfigurationPersistence()
        val imported = PortableConfig(
            endpoints = listOf(PortableOgcEndpoint(name = "Primary", url = "https://ogc.example.org")),
            layerPresets = listOf(
                PortableLayerPreset(name = "NEXRAD Radar", enabled = false, opacity = 0.2f),
                PortableLayerPreset(name = "  nexrad radar ", enabled = true, opacity = 0.85f),
            ),
            unitPreference = UnitPreference.IMPERIAL,
        )

        coroutineScope {
            applyImportedPortableConfig(
                imported = imported,
                currentLayers = listOf(radarLayer),
                scope = this,
                store = store,
            )
        }

        val updated = LiveGeoRepository.state.value.ogcLayers.single()
        assertTrue(updated.enabled)
        assertEquals(0.85f, updated.opacity, 0.0001f)
        assertEquals(1, store.saved.size)
    }

    @Test
    fun applyImportedPortableConfig_noOpsWhenEndpointsListIsEmpty() = runBlocking {
        val store = FakeOgcMapConfigurationPersistence()
        val initialBaseUrl = LiveGeoRepository.state.value.ogcBaseUrl
        val imported = PortableConfig(
            endpoints = emptyList(),
            layerPresets = listOf(PortableLayerPreset(name = "NEXRAD Radar", enabled = false, opacity = 0.1f)),
            unitPreference = UnitPreference.IMPERIAL,
        )

        coroutineScope {
            applyImportedPortableConfig(
                imported = imported,
                currentLayers = listOf(radarLayer),
                scope = this,
                store = store,
            )
        }

        assertEquals(initialBaseUrl, LiveGeoRepository.state.value.ogcBaseUrl)
        assertTrue(LiveGeoRepository.state.value.ogcLayers.isEmpty())
        assertTrue(store.saved.isEmpty())
    }

    @Test
    fun applyImportedPortableConfig_rejectsInvalidOrUnsafePrimaryEndpointUrls() = runBlocking {
        val store = FakeOgcMapConfigurationPersistence()
        val initialBaseUrl = LiveGeoRepository.state.value.ogcBaseUrl
        val rejectedUrls = listOf(
            "http://insecure.example.org/ogc",
            "https://user:secret@ogc.example.org/api",
            "https://ogc.example.org/api?token=abc",
            "https://ogc.example.org/api#frag",
            "ftp://ogc.example.org/api",
            "not-a-valid-url",
            "   ",
        )

        for (badUrl in rejectedUrls) {
            val imported = PortableConfig(
                endpoints = listOf(PortableOgcEndpoint(name = "Bad", url = badUrl)),
                layerPresets = listOf(PortableLayerPreset(name = "NEXRAD Radar", enabled = false, opacity = 0.3f)),
                unitPreference = UnitPreference.IMPERIAL,
            )
            coroutineScope {
                applyImportedPortableConfig(
                    imported = imported,
                    currentLayers = listOf(radarLayer),
                    scope = this,
                    store = store,
                )
            }
        }

        assertEquals(initialBaseUrl, LiveGeoRepository.state.value.ogcBaseUrl)
        assertTrue(LiveGeoRepository.state.value.ogcLayers.isEmpty())
        assertTrue(store.saved.isEmpty())
    }

    @Test
    fun applyImportedPortableConfig_allowsLoopbackHttpAndHandlesEmptyPresetsOrCurrentLayers() = runBlocking {
        val store = FakeOgcMapConfigurationPersistence()
        val imported = PortableConfig(
            endpoints = listOf(PortableOgcEndpoint(name = "Local", url = "http://127.0.0.1:8080/ogc/")),
            layerPresets = emptyList(),
            unitPreference = UnitPreference.IMPERIAL,
        )

        coroutineScope {
            applyImportedPortableConfig(
                imported = imported,
                currentLayers = listOf(radarLayer, satelliteLayer),
                scope = this,
                store = store,
            )
        }

        assertEquals("http://127.0.0.1:8080/ogc", LiveGeoRepository.state.value.ogcBaseUrl)
        assertEquals(listOf(radarLayer, satelliteLayer), LiveGeoRepository.state.value.ogcLayers)
        assertFalse(LiveGeoRepository.state.value.ogcLayers[1].enabled)

        coroutineScope {
            applyImportedPortableConfig(
                imported = imported,
                currentLayers = emptyList(),
                scope = this,
                store = store,
            )
        }

        assertEquals("http://127.0.0.1:8080/ogc", LiveGeoRepository.state.value.ogcBaseUrl)
        assertTrue(LiveGeoRepository.state.value.ogcLayers.isEmpty())
        assertEquals(2, store.saved.size)
        assertTrue(store.saved.last().layers.isEmpty())
    }
}
