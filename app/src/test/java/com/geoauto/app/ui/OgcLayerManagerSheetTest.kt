package com.geoauto.app.ui

import com.geoauto.app.data.network.OgcCollection
import com.geoauto.app.data.network.OgcCollectionLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OgcLayerManagerSheetTest {
    @Test
    fun endpointRejectsInlineCredentialsAndQuerySecrets() {
        assertNull(validateEndpoint("https://user:token@example.test/ogc"))
        assertNull(validateEndpoint("https://example.test/ogc?token=secret"))
        assertEquals("https://example.test/ogc", validateEndpoint("https://example.test/ogc/"))
    }

    @Test
    fun endpointRestrictsCleartextHttpToNetworkSecurityConfigHosts() {
        assertNull(validateEndpoint("http://example.test/ogc"))
        assertNull(validateEndpoint("http://localhost:8080/ogc"))
        assertNull(validateEndpoint("http://[::1]:8080/ogc"))
        assertEquals("http://127.0.0.1:8080/ogc", validateEndpoint("http://127.0.0.1:8080/ogc/", isDebugBuild = false))
        assertNull(validateEndpoint("http://10.0.2.2:8080/ogc", isDebugBuild = false))
        assertEquals("http://10.0.2.2:8080/ogc", validateEndpoint("http://10.0.2.2:8080/ogc/", isDebugBuild = true))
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
    fun collectionTileLinkRejectsNonSlashDelimitersAndDuplicatePlaceholders() {
        val badTemplates = listOf(
            "https://example.com/tiles/{z}-{y}-{x}.png",
            "https://example.com/tiles/{z}/{y}/{x}/../{x}/{y}.png",
            "https://example.com/tiles/{z}/{z}/{y}/{x}.png"
        )
        badTemplates.forEach { href ->
            val collection = OgcCollection(
                id = "weather",
                title = "Weather",
                description = null,
                links = listOf(OgcCollectionLink(href = href, rel = "tiles", type = "image/png"))
            )
            assertNull(inferTileTemplate(collection, "https://example.com/ogc"))
        }
    }
}
