package com.geoauto.app.diagnostics

import org.junit.Assert.assertEquals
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
}
