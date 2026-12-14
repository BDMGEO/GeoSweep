package com.geoauto.app.diagnostics

import com.geoauto.app.ui.diagnostics.DiagnosticsUiState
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
}
