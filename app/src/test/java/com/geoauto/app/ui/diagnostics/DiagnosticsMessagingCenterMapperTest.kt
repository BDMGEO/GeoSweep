package com.geoauto.app.ui.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsMessagingCenterMapperTest {

    @Test
    fun dnsFailures_mapToErrorWithConciseTitleAndPreserveRawDetail() {
        val cases = listOf(
            "Unable to resolve host \"edr.geosweep.app\": No address associated with hostname",
            "UnknownHostException: edr.geosweep.app",
            "edr.geosweep.app: No address associated with hostname",
            "DNS lookup failed for api.weather.gov",
        )

        for (raw in cases) {
            val mapped = mapDiagnosticsMessage(raw, timestampUtc = "18:33Z")
            assertEquals(DiagMessageSeverity.ERROR, mapped.severity)
            assertEquals("DNS lookup failed", mapped.title)
            assertEquals(raw, mapped.detail)
            assertEquals("18:33Z", mapped.timestampUtc)
        }
    }

    @Test
    fun timeoutAndTlsFailures_mapToErrorSeverity() {
        val timeout = mapDiagnosticsMessage("SocketTimeoutException: read timed out", "18:34Z")
        assertEquals(DiagMessageSeverity.ERROR, timeout.severity)
        assertEquals("Request timed out", timeout.title)

        val tls = mapDiagnosticsMessage("SSLHandshakeException: chain validation failed", "18:35Z")
        assertEquals(DiagMessageSeverity.ERROR, tls.severity)
        assertEquals("TLS handshake failed", tls.title)
    }

    @Test
    fun cooldownAndSuccessMessages_mapToExpectedSeverities() {
        val cooldown = mapDiagnosticsMessage("Retry paused during HTTP 429 fair-use backoff cooldown.", "18:36Z")
        assertEquals(DiagMessageSeverity.WARNING, cooldown.severity)
        assertEquals("Rate-limit cooldown", cooldown.title)

        val ok = mapDiagnosticsMessage("Endpoint OK (4 collections discovered).", "18:37Z")
        assertEquals(DiagMessageSeverity.SUCCESS, ok.severity)
        assertEquals("Endpoint reachable", ok.title)

        val cleared = mapDiagnosticsMessage("Ephemeral radar cache cleared; saved offline basemaps preserved.", "18:38Z")
        assertEquals(DiagMessageSeverity.SUCCESS, cleared.severity)
        assertEquals("Cache cleared", cleared.title)
    }

    @Test
    fun cooldownRegex_doesNotFalsePositiveOnSubstrings() {
        val latency = mapDiagnosticsMessage("Endpoint OK in 1429ms.", "18:40Z")
        assertEquals(DiagMessageSeverity.SUCCESS, latency.severity)
        assertEquals("Endpoint reachable", latency.title)

        val rateLimit = mapDiagnosticsMessage("HTTP 429 received", "18:41Z")
        assertEquals(DiagMessageSeverity.WARNING, rateLimit.severity)
        assertEquals("Rate-limit cooldown", rateLimit.title)
    }

    @Test
    fun sensitiveTokensInDetail_areRedacted() {
        val mapped = mapDiagnosticsMessage(
            "HTTP 401 Authorization: Bearer super-secret-token for edr.geosweep.app",
            "18:39Z",
        )
        assertEquals(DiagMessageSeverity.ERROR, mapped.severity)
        assertFalse(mapped.detail.contains("super-secret-token"))
        assertTrue(mapped.detail.contains("Bearer [REDACTED]"))
        assertTrue(mapped.detail.contains("edr.geosweep.app"))
    }
}

