package com.geoauto.app.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class DiagnosticsLoggerCoverageTest {

    @Test
    fun httpDiagnosticEventDefaultsAndDefaultCapacityLogger() {
        val event = HttpDiagnosticEvent(
            timestampMillis = 1_234L,
            method = "GET",
            url = "https://geosweep.app",
            statusCode = 200,
            durationMillis = 42L
        )
        assertEquals(1_234L, event.timestampMillis)
        assertEquals("GET", event.method)
        assertEquals("https://geosweep.app", event.url)
        assertEquals(200, event.statusCode)
        assertEquals(42L, event.durationMillis)
        assertNull(event.errorClass)
        assertFalse(event.fromCache)
        assertFalse(event.isLocalCooldown)

        val defaultLogger = DiagnosticsLogger()
        for (i in 0..DiagnosticsLogger.DEFAULT_CAPACITY) {
            defaultLogger.record(
                timestampMillis = i.toLong(),
                method = "GET",
                url = "https://geosweep.app/item",
                statusCode = 200,
                durationMillis = 1L
            )
        }
        val retained = defaultLogger.recentEvents()
        assertEquals(DiagnosticsLogger.DEFAULT_CAPACITY, retained.size)
        assertEquals(1L, retained.first().timestampMillis)
        assertEquals(DiagnosticsLogger.DEFAULT_CAPACITY.toLong(), retained.last().timestampMillis)
    }

    @Test
    fun recordRetainsDollarSignInErrorClass() {
        val logger = DiagnosticsLogger(capacity = 4)
        logger.record(
            timestampMillis = 10L,
            method = "GET",
            url = "https://geosweep.app",
            statusCode = 500,
            durationMillis = 12L,
            errorClass = "com.geoauto.app.Outer\$Inner_1!"
        )

        val event = logger.recentEvents().single()
        assertEquals("com.geoauto.app.Outer\$Inner_1", event.errorClass)
    }

    @Test
    fun redactUrlCoversNullSchemeNullHostAndEmptyRawQuery() {
        val logger = DiagnosticsLogger(capacity = 5)
        logger.record(
            timestampMillis = 1L,
            method = "GET",
            url = "/relative/path",
            statusCode = 400,
            durationMillis = 1L
        )
        logger.record(
            timestampMillis = 2L,
            method = "GET",
            url = "file:///tmp/tiles.mvt",
            statusCode = 400,
            durationMillis = 1L
        )
        logger.record(
            timestampMillis = 3L,
            method = "GET",
            url = "https://geosweep.app/tiles?",
            statusCode = 200,
            durationMillis = 2L
        )

        val events = logger.recentEvents()
        assertEquals(3, events.size)
        assertEquals("[REDACTED URL]", events[0].url)
        assertEquals("[REDACTED URL]", events[1].url)
        assertEquals("https://geosweep.app", events[2].url)
    }
}
