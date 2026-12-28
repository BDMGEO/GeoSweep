package com.geoauto.app.ui.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsAlertStateTest {

    @Test
    fun sanitizeHost_stripsSchemeCredentialsPathAndQuery() {
        val raw = "https://user:secret@MESONET.agron.iastate.edu/cache/tile.py?token=abc123#frag"
        assertEquals("mesonet.agron.iastate.edu", DiagnosticsAlertSanitizer.sanitizeHost(raw))
    }

    @Test
    fun sanitizeHost_preservesNonDefaultPortAndHandlesBareHost() {
        assertEquals(
            "pygeoapi.local:5000",
            DiagnosticsAlertSanitizer.sanitizeHost("http://pygeoapi.local:5000/collections"),
        )
        assertEquals(
            "mesonet.agron.iastate.edu",
            DiagnosticsAlertSanitizer.sanitizeHost("mesonet.agron.iastate.edu"),
        )
        assertEquals("unknown-host", DiagnosticsAlertSanitizer.sanitizeHost("   "))
    }

    @Test
    fun sanitizeFailureMessage_removesDuplicatePrefixAndRedactsSecrets() {
        val cleaned = DiagnosticsAlertSanitizer.sanitizeFailureMessage(
            "Recent failure: HTTP request failed for https://mesonet.agron.iastate.edu/x?api_key=12345 token=xyz",
        )
        assertFalse(cleaned.startsWith("Recent failure:", ignoreCase = true))
        assertFalse(cleaned.contains("12345"))
        assertFalse(cleaned.contains("xyz"))
        assertTrue(cleaned.contains("HTTP request failed"))
    }

    @Test
    fun sanitizeFailureMessage_redactsBearerHeadersBareTokensAndExpandedKeys() {
        val authHeader = DiagnosticsAlertSanitizer.sanitizeFailureMessage(
            "Authorization: Bearer super_secret_token",
        )
        assertEquals("[redacted]", authHeader)
        assertFalse(authHeader.contains("super_secret_token"))

        val bareBearer = DiagnosticsAlertSanitizer.sanitizeFailureMessage(
            "Rejected Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig",
        )
        assertFalse(bareBearer.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertTrue(bareBearer.contains("[redacted]"))

        val expandedKeys = DiagnosticsAlertSanitizer.sanitizeFailureMessage(
            "client_secret=cs123 auth-token=at456 x-api-key: xak789 session_id=sid000",
        )
        assertFalse(expandedKeys.contains("cs123"))
        assertFalse(expandedKeys.contains("at456"))
        assertFalse(expandedKeys.contains("xak789"))
        assertFalse(expandedKeys.contains("sid000"))
    }

    @Test
    fun sanitizeHost_doesNotStripHostWhenAtAppearsInPathOrQuery() {
        // Contains invalid URI characters (space / brackets) so URI parsing throws and uses fallbackHostExtract
        assertEquals(
            "example.com",
            DiagnosticsAlertSanitizer.sanitizeHost("https://example.com/users/alice@domain.org/profile [bad]"),
        )
        assertEquals(
            "example.com",
            DiagnosticsAlertSanitizer.sanitizeHost("https://example.com?email=alice@domain.org [bad]"),
        )
        assertEquals(
            "example.com",
            DiagnosticsAlertSanitizer.sanitizeHost("https://user:p@ss@example.com/path [bad]"),
        )
    }

    @Test
    fun formatRelativeAge_handlesZeroNegativeSecondsMinutesHours() {
        val base = 1_766_854_000_000L
        val alert = DiagnosticsAlertSanitizer.createFailureAlert("HTTP request failed", base)

        assertEquals("Just now", alert.formatRelativeAge(base - 2_000L))
        assertEquals("Just now", alert.formatRelativeAge(base + 3_000L))
        assertEquals("24s ago", alert.formatRelativeAge(base + 24_000L))
        assertEquals("1m ago", alert.formatRelativeAge(base + 60_000L))
        assertEquals("14m ago", alert.formatRelativeAge(base + 14 * 60_000L))
        assertEquals("2h ago", alert.formatRelativeAge(base + 2 * 3_600_000L))
    }

    @Test
    fun parseLegacyCooldownText_parsesHostAndSecondsCleanly() {
        val now = 1_766_854_000_000L
        val parsed = DiagnosticsAlertSanitizer.parseLegacyCooldownText(
            rawText = "Cooldown 21s (mesonet.agron.iastate.edu)",
            nowEpochMs = now,
            stableExpiresAtEpochMs = now + 21_000L,
        )
        assertNotNull(parsed)
        assertEquals("mesonet.agron.iastate.edu", parsed!!.host)
        assertEquals(21, parsed.remainingSeconds)
        assertTrue(parsed.isActive)

        assertNull(
            DiagnosticsAlertSanitizer.parseLegacyCooldownText(
                rawText = "Clear",
                nowEpochMs = now,
            ),
        )
    }

    @Test
    fun dismissFailure_hidesCurrentFailureAndResurfacesOnNewFailure() {
        val controller = DiagnosticsAlertDismissController()
        val first = DiagnosticsAlertSanitizer.createFailureAlert(
            rawMessage = "HTTP request failed",
            occurredAtEpochMs = 1_000L,
        )
        val second = DiagnosticsAlertSanitizer.createFailureAlert(
            rawMessage = "HTTP request failed",
            occurredAtEpochMs = 5_000L,
        )

        assertTrue(controller.state.value.isFailureVisible(first))
        controller.dismissFailure(first)
        assertFalse(controller.state.value.isFailureVisible(first))

        // Newer failure timestamp produces a distinct key and automatically appears again
        assertTrue(controller.state.value.isFailureVisible(second))
    }

    @Test
    fun dismissCooldown_hidesUiOnlyAndPreservesActiveStatusAndResurfacesOnNewWindow() {
        val controller = DiagnosticsAlertDismissController()
        val initialWindow = RateLimitCooldownAlert(
            host = "mesonet.agron.iastate.edu",
            remainingSeconds = 21,
            expiresAtEpochMs = 50_000L,
        )
        val tickDownSameWindow = initialWindow.copy(remainingSeconds = 20)
        val nextWindowSameHost = initialWindow.copy(
            remainingSeconds = 30,
            expiresAtEpochMs = 90_000L,
        )
        val otherHost = RateLimitCooldownAlert(
            host = "tiles.openfreemap.org",
            remainingSeconds = 12,
            expiresAtEpochMs = 45_000L,
        )

        controller.dismissCooldown(initialWindow)

        // Cooldown remains active in model; only UI banner is hidden across countdown ticks
        assertTrue(tickDownSameWindow.isActive)
        assertFalse(controller.state.value.isCooldownVisible(tickDownSameWindow))
        assertEquals(
            listOf(tickDownSameWindow),
            controller.state.value.hiddenActiveCooldowns(listOf(tickDownSameWindow)),
        )

        // New cooldown window or another host appears immediately
        assertTrue(controller.state.value.isCooldownVisible(nextWindowSameHost))
        assertTrue(controller.state.value.isCooldownVisible(otherHost))

        // Restoring shows hidden cooldown again
        controller.restoreAllCooldowns()
        assertTrue(controller.state.value.isCooldownVisible(tickDownSameWindow))
    }

    @Test
    fun pruneExpiredCooldownsAndClearAllDismissals_resetStateCleanly() {
        val controller = DiagnosticsAlertDismissController()
        val failure = DiagnosticsAlertSanitizer.createFailureAlert("HTTP request failed", 1_000L)
        val activeCooldown = RateLimitCooldownAlert("mesonet.agron.iastate.edu", 15, 30_000L)
        val expiredCooldown = RateLimitCooldownAlert("satcorps.larc.nasa.gov", 0, 10_000L)

        controller.dismissFailure(failure)
        controller.dismissCooldown(activeCooldown)
        controller.dismissCooldown(expiredCooldown)

        controller.pruneExpiredCooldowns(listOf(activeCooldown, expiredCooldown))
        assertEquals(setOf(activeCooldown.dismissKey), controller.state.value.dismissedCooldownKeys)

        controller.clearAllDismissals()
        assertNull(controller.state.value.dismissedFailureKey)
        assertTrue(controller.state.value.dismissedCooldownKeys.isEmpty())
    }
}
