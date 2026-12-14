package com.geoauto.app.ui

import com.geoauto.app.data.network.OgcCollection
import com.geoauto.app.data.network.OgcCollectionLink
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class OgcLayerManagerSheetTest {
    @Test
    fun endpointRejectsInlineCredentialsAndQuerySecrets() {
        assertNull(validateEndpoint("https://user:token@example.test/ogc"))
        assertNull(validateEndpoint("https://example.test/ogc?token=secret"))
        assertEquals("https://example.test/ogc", validateEndpoint("https://example.test/ogc/"))
    }

    @Test
    fun secureCredentialOriginUsesHttpsOriginOnly() {
        assertEquals(
            "https://example.test",
            credentialOriginForEndpoint("https://example.test/ogc/v1")
        )
        assertNull(credentialOriginForEndpoint("http://example.test/ogc"))
    }

    @Test
    fun collectionTileLinkNormalizesOgcPathToRowBeforeColumn() {
        val collection = OgcCollection(
            id = "weather",
            title = "Weather",
            description = null,
            links = listOf(
                OgcCollectionLink(
                    href = "/collections/weather/tiles/{tileMatrixSetId}/{tileMatrix}/{tileRow}/{tileCol}",
                    rel = "tiles",
                    type = "image/png"
                )
            )
        )

        assertEquals(
            "https://example.test/collections/weather/tiles/WebMercatorQuad/{z}/{y}/{x}",
            inferTileTemplate(collection, "https://example.test/ogc")
        )
    }

    @Test
    fun genericCollectionTilesLinkGetsWebMercatorTemplate() {
        val collection = OgcCollection(
            id = "weather",
            title = null,
            description = null,
            links = listOf(
                OgcCollectionLink(
                    href = "/ogc/collections/weather/tiles",
                    rel = "tiles",
                    type = null
                )
            )
        )

        assertEquals(
            "https://example.test/ogc/collections/weather/tiles/WebMercatorQuad/{z}/{y}/{x}",
            inferTileTemplate(collection, "https://example.test/ogc")
        )
    }

    @Test
    fun satcorpsCloudParticleLayerUsesEncodedQueryAndOgcTileOrder() {
        val layer = createSatcorpsCloudParticleSizeLayer(
            emptyList(),
            "2026-12-05T19:00"
        )

        assertEquals(MapLayerType.RASTER, layer.type)
        assertEquals(CachePolicy.REALTIME_NETWORK_ONLY, layer.cachePolicy)
        assertEquals(
            "https://satcorps.larc.nasa.gov/api/zarr/datasets/" +
                "gcc_geo_leo_spatial/tiles/WebMercatorQuad/{z}/{y}/{x}" +
                "?variables=cloud_eff_particle_size&width=256&height=256" +
                "&time=2026-12-05T19%3A00&colorscalerange=2%2C60" +
                "&belowmincolor=%2300000000&abovemaxcolor=%23fde725" +
                "&style=raster%2Fcustom" +
                "&colormap=%7B%220%22%3A%22%2300000000%22%2C%2240%22%3A%22%23440154%22%2C%22110%22%3A%22%2331688e%22%2C%22185%22%3A%22%2335b779%22%2C%22255%22%3A%22%23fde725%22%7D",
            layer.urlTemplate
        )
    }

    @Test
    fun satcorpsCloudParticleLayerRejectsInvalidTimeAndAvoidsDuplicateIds() {
        assertThrows(IllegalArgumentException::class.java) {
            createSatcorpsCloudParticleSizeLayer(emptyList(), "not-a-time")
        }

        val first = createSatcorpsCloudParticleSizeLayer(emptyList(), "2026-12-05T19:00")
        val duplicate = createSatcorpsCloudParticleSizeLayer(
            listOf(first),
            "2026-12-05T19:00"
        )
        assertEquals("${first.id}-2", duplicate.id)
    }
}
