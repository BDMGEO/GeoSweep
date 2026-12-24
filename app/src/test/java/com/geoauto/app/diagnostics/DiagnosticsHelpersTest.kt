package com.geoauto.app.diagnostics

import com.geoauto.app.networking.formatLayerDisplayName
import com.geoauto.app.ui.diagnostics.DiagnosticsUiState
import com.geoauto.app.ui.diagnostics.formatPerfSectionDisplayName
import com.geoauto.app.ui.diagnostics.formatRedactedDiagnosticsLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsHelpersTest {
    @Test
    fun httpDiagnosticsAreBoundedAndRedactQueryValues() {
        val logger = DiagnosticsLogger(capacity = 2)
        logger.record(1, "GET", "https://user:secret@example.test/a?token=secret", 200, 8)
        logger.record(2, "GET", "https://example.test/b?key=private", 500, 9)
        logger.record(3, "POST", "https://example.test/c", 204, 10)

        val events = logger.recentEvents()
        assertEquals(2, events.size)
        assertEquals(2L, events.first().timestampMillis)
        assertTrue(events.joinToString { it.url }.contains("[REDACTED]"))
        assertTrue(events.all { !it.url.contains("private") && !it.url.contains("secret") })
    }

    @Test
    fun redactedDiagnosticsLogIncludesFlavorPageSizeCatalogVersionAndStripsTokens() {
        val logger = DiagnosticsLogger()
        logger.record(100L, "GET", "https://ogc.example.org/collections?api_key=mySecretKey", 401, 25)
        val state = DiagnosticsUiState(
            catalogVerified = false,
            catalogVersion = "2026.12.13-v2",
            lastFailure = "HTTP 401 Authorization: Bearer super-secret-jwt-token X-API-Key: topsecret99"
        )
        val exported = formatRedactedDiagnosticsLog(logger, state)
        assertTrue(exported.contains("Flavor:"))
        assertTrue(exported.contains("Kernel Page Size:"))
        assertTrue(exported.contains("version=2026.12.13-v2"))
        assertFalse(exported.contains("super-secret-jwt-token"))
        assertFalse(exported.contains("topsecret99"))
        assertFalse(exported.contains("mySecretKey"))
        assertTrue(exported.contains("Bearer [REDACTED]"))
    }

    @Test
    fun formatLayerDisplayNameMapsKnownIdsAndHumanizesTemporalFallback() {
        assertEquals(
            "NEXRAD Base Reflectivity",
            formatLayerDisplayName("temporal-iem-nexrad-n0q")
        )
        assertEquals(
            "GOES-East Band 13 Clean IR",
            formatLayerDisplayName("temporal-iem-goes-east-ir")
        )
        assertEquals(
            "Surface Weather Identify (EDR)",
            formatLayerDisplayName("edr-identify")
        )
        assertEquals(
            "Timeline Extent Metadata",
            formatLayerDisplayName("temporal-metadata")
        )
        assertEquals(
            "Active Imagery Tiles",
            formatLayerDisplayName("active-imagery-tiles")
        )
        assertEquals(
            "Widget Basemap",
            formatLayerDisplayName("widget-basemap")
        )
        assertEquals(
            "Widget OGC Overlay",
            formatLayerDisplayName("widget-ogc-overlay")
        )
        assertEquals(
            "Custom Radar Layer",
            formatLayerDisplayName("temporal-custom-radar_layer")
        )
    }

    @Test
    fun formatPerfSectionDisplayNameMapsKnownSectionsAndKeepsUnknownFallback() {
        assertEquals("Apply OGC Layers", formatPerfSectionDisplayName("geosweep.ogcLayers.apply"))
        assertEquals("Add OGC Layer", formatPerfSectionDisplayName("geosweep.ogcLayers.add"))
        assertEquals("Update Layer Opacity", formatPerfSectionDisplayName("geosweep.ogcLayers.opacity"))
        assertEquals("Mount Radar Frame", formatPerfSectionDisplayName("geosweep.framePool.mount"))
        assertEquals("Sync Radar Frame Window", formatPerfSectionDisplayName("geosweep.framePool.syncWindow"))
        assertEquals("Evict Radar Frame", formatPerfSectionDisplayName("geosweep.framePool.evict"))
        assertEquals("Activate Playback Frame", formatPerfSectionDisplayName("geosweep.playback.activateFrame"))
        assertEquals("other.metric", formatPerfSectionDisplayName("geosweep.other.metric"))
    }
}
