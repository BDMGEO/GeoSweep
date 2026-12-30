package com.geoauto.app.ui

import com.geoauto.app.data.OgcConfig
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsServiceTest {
    @Test
    fun freshInstallAndInvalidAddressesRequireSetup() {
        val default = OgcConfig().ogcBaseUrl
        for (url in listOf(default, "$default/", "", "invalid", "http://example.org")) {
            assertFalse(hasConfiguredOgcService(url))
        }
    }

    @Test
    fun configuredCollectionCanBeCheckedWithoutTileLayers() {
        val config = OgcConfig(ogcBaseUrl = "https://example.org/ogc/")
        assertTrue(hasConfiguredOgcService(config.ogcBaseUrl))
    }
}
