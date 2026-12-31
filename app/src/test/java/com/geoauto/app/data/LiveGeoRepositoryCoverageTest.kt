package com.geoauto.app.data

import com.geoauto.app.catalog.CatalogEdrEndpoint
import com.geoauto.app.geo.GeoPoint
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class LiveGeoRepositoryCoverageTest {

    @Before
    fun setUp() {
        LiveGeoRepository.resetForTests()
    }

    @After
    fun tearDown() {
        LiveGeoRepository.resetForTests()
    }

    @Test
    fun testUncaughtExceptionHandlerAndGetters() {
        runBlocking {
            assertNotNull(LiveGeoRepository.locationSession)
            assertNotNull(LiveGeoRepository.configStore)
            assertNull(LiveGeoRepository.identifyService)
        }
    }

    @Test
    fun testInitializePersistenceContextAndStartStopLocationUpdates() {
        runBlocking {
            val context = RuntimeEnvironment.getApplication()
            LiveGeoRepository.initializePersistence(context)
            LiveGeoRepository.startLocationUpdates(context)
            LiveGeoRepository.stopLocationUpdates()
        }
    }

    @Test
    fun testIdentifyAndEdrConfigurationMethods() {
        runBlocking {
            val endpoint = CatalogEdrEndpoint(
                id = "collection-1",
                title = "Title",
                baseCollectionUrl = "https://example.com/edr",
                attribution = "Test Attribution"
            )
            LiveGeoRepository.configureEdrEndpoint(
                baseUrl = "https://example.com/edr",
                collectionId = "collection-1",
                catalogEndpoint = endpoint
            )

            val selected = LiveGeoRepository.selectedEdrPreset("https://example.com/edr", "collection-1")
            assertNotNull(selected)

            val point = GeoPoint(40.0, -105.0)
            val requestId1 = LiveGeoRepository.identifyAt(point)
            assertEquals(1L, requestId1)

            LiveGeoRepository.identifyExplicitlyAt(-105.0, 40.0)
            assertEquals(3L, LiveGeoRepository.identifyAt(point))

            val layerConfig = MapLayerConfig(
                id = "layer1",
                name = "Layer One",
                urlTemplate = "https://example.com/tiles/{z}/{y}/{x}.png",
                type = MapLayerType.RASTER,
                cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY
            )
            LiveGeoRepository.configureOgcLayers(
                endpoint = "https://example.com/ogc",
                layers = listOf(layerConfig)
            )
        }
    }
}
