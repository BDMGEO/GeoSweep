package com.geoauto.app.networking

import com.geoauto.app.diagnostics.DiagnosticsLogger
import com.geoauto.app.ui.DeepLinkParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalNetworkGuardAndSanitizerTest {

    @Test
    fun publicHostnamesStartingWithFcOrFdAreNotClassifiedAsLan() {
        assertFalse(LocalNetworkGuard.isLiteralLocalOrLanHost("fcm.example.com"))
        assertFalse(LocalNetworkGuard.isLiteralLocalOrLanHost("fdn.weather.gov"))
        assertFalse(LocalNetworkGuard.isLiteralLocalOrLanHost("172.15.255.255"))
        assertFalse(LocalNetworkGuard.isLiteralLocalOrLanHost("172.32.0.0"))
        assertFalse(LocalNetworkGuard.isLiteralLocalOrLanHost("100.63.255.255"))
        assertFalse(LocalNetworkGuard.isLiteralLocalOrLanHost("100.128.0.0"))
    }

    @Test
    fun ipv6UlaLinkLocalAndCgnatLiteralsAreClassifiedAsLan() {
        assertTrue(LocalNetworkGuard.isLiteralLocalOrLanHost("fe80::1"))
        assertTrue(LocalNetworkGuard.isLiteralLocalOrLanHost("[fc00::1]"))
        assertTrue(LocalNetworkGuard.isLiteralLocalOrLanHost("fd12:3456::1"))
        assertTrue(LocalNetworkGuard.isLiteralLocalOrLanHost("100.64.0.1"))
        assertTrue(LocalNetworkGuard.isLiteralLocalOrLanHost("100.127.255.254"))
        assertTrue(LocalNetworkGuard.isLiteralLocalOrLanHost("0.0.0.0"))
        assertTrue(LocalNetworkGuard.isLiteralLocalOrLanHost("172.16.0.1"))
        assertTrue(LocalNetworkGuard.isLiteralLocalOrLanHost("172.31.255.254"))
    }

    @Test
    fun sanitizerRedactsAuthSchemesCustomHeadersUserinfoQueriesAndCoordinates() {
        val raw = buildString {
            append("Authorization: Digest abc123 ")
            append("X-Auth-Token: supersecret ")
            append("https://alice:hunter2@api.example.test/tiles?access_token=tok1&sig=s2 ")
            append("encoded%3Fapi_key%3Dk9 ")
            append("POINT(-75.5602 39.0707)")
        }
        val clean = DiagnosticsLogger.sanitizeSensitiveText(raw)
        assertFalse(clean.contains("abc123"))
        assertFalse(clean.contains("supersecret"))
        assertFalse(clean.contains("alice:hunter2"))
        assertFalse(clean.contains("tok1"))
        assertFalse(clean.contains("s2"))
        assertFalse(clean.contains("k9"))
        assertFalse(clean.contains("-75.5602"))
        assertFalse(clean.contains("39.0707"))
        assertTrue(clean.contains("[REDACTED]"))
    }

    @Test
    fun sanitizerRedactsUrlPathsAndLocalUserFilesystemPaths() {
        val raw = "Request https://api.example.test/users/alice/private-token?view=map at C:\\Users\\alice\\Documents\\secrets.txt and /home/alice/private/config.json"
        val clean = DiagnosticsLogger.sanitizeSensitiveText(raw)

        assertTrue(clean.contains("https://api.example.test/[REDACTED_PATH]"))
        assertTrue(clean.contains("[REDACTED_PATH]"))
        assertFalse(clean.contains("/users/alice/private-token"))
        assertFalse(clean.contains("C:\\Users\\alice"))
        assertFalse(clean.contains("/home/alice"))
    }

    @Test
    fun deepLinkParserNormalizesPathAndRejectsLiteralPrivateEndpoints() {
        assertNull(DeepLinkParser.parse("https://geosweep.app/open/../privacy?preset=radar"))
        assertNull(DeepLinkParser.parse("geosweep://open?endpoint=https://100.64.0.5/collections"))
        assertNull(DeepLinkParser.parse("geosweep://open?endpoint=https://192.168.1.10/collections"))
        val valid = DeepLinkParser.parse("geosweep://open?endpoint=https://fdn.example.org/collections")
        assertNotNull(valid)
        assertEquals("https://fdn.example.org/collections", valid?.ogcEndpoint)
    }

    @Test
    fun ipv4MappedIpv6AddressesAreClassifiedAccordingToEmbeddedIpv4() {
        assertTrue(LocalNetworkGuard.isLiteralLocalOrLanHost("::ffff:10.0.0.1"))
        assertTrue(LocalNetworkGuard.isLiteralLocalOrLanHost("[::ffff:169.254.169.254]"))
        assertTrue(LocalNetworkGuard.isLiteralLocalOrLanHost("::ffff:a9fe:a9fe"))
        assertTrue(LocalNetworkGuard.isLiteralLocalOrLanHost("0:0:0:0:0:ffff:127.0.0.1"))
        assertTrue(LocalNetworkGuard.isLiteralLocalOrLanHost("0:0:0:0:0:ffff:7f00:1"))
        assertTrue(LocalNetworkGuard.isLiteralLocalOrLanHost("0000:0000:0000:0000:0000:ffff:c0a8:0101"))
        assertFalse(LocalNetworkGuard.isLiteralLocalOrLanHost("::ffff:8.8.8.8"))
        assertFalse(LocalNetworkGuard.isLiteralLocalOrLanHost("::ffff:0808:0808"))
    }
}
