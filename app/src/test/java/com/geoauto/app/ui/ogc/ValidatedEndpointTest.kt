package com.geoauto.app.ui.ogc

import org.junit.Assert.*
import org.junit.Test

class ValidatedEndpointTest {
    @Test fun successfulSaveAlreadyContainsConstructedLayer() {
        val endpoint = validateConnection(
            "https://example.org/collections/test/{tileMatrix}/{tileRow}/{tileCol}.png", "test"
        ) as ValidatedEndpoint.Tiles
        assertEquals("https://example.org/collections/test/{z}/{y}/{x}.png", endpoint.layer.urlTemplate)
        assertEquals("https://example.org", endpoint.baseUrl)
        assertTrue(validateConnection("https://example.org", "test") is ValidatedEndpoint.Collection)
    }

    @Test fun invalidTemplatesCannotFallThroughToSelectedCollection() {
        for (url in listOf(
            "https://example.org/{z}/rows/{y}/columns/{x}",
            "https://example.org/{z}/{y}/{x}/{x}",
            "https://example.org/{z}/{x}/{y}",
            "http://example.org/{z}/{y}/{x}",
            "https://name:password@example.org/{z}/{y}/{x}",
        )) assertNull(url, validateConnection(url, "test"))
    }
}
