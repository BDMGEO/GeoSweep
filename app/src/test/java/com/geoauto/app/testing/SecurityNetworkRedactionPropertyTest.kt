package com.geoauto.app.testing

import com.geoauto.app.data.network.OgcCredentialAesGcmCodec
import com.geoauto.app.diagnostics.DiagnosticsLogger
import com.geoauto.app.networking.LocalNetworkGuard
import com.geoauto.app.testing.PropertyCheck.nextAlphaNum
import com.geoauto.app.testing.PropertyCheck.nextSecretToken
import com.geoauto.app.ui.DeepLinkParser
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.spec.SecretKeySpec

class SecurityNetworkRedactionPropertyTest {

    @Test
    fun localNetworkGuardFlagsAllRfc1918LoopbackUlaAndIpv4MappedIpv6Hosts() {
        val explicitEdgeHosts = listOf(
            "localhost",
            "nas.local",
            "0.0.0.0",
            "0.1.2.3",
            "127.0.0.1",
            "10.0.0.1",
            "172.16.0.1",
            "172.31.255.255",
            "192.168.1.10",
            "100.64.0.1",
            "100.127.255.254",
            "169.254.1.1",
            "::1",
            "::",
            "0:0:0:0:0:0:0:1",
            "0:0:0:0:0:0:0:0",
            "fe80::1",
            "fc00::1",
            "fd12:3456::1",
            "::ffff:127.0.0.1",
            "::ffff:192.168.1.1",
            "::ffff:10.0.0.5",
            "::ffff:172.16.5.4",
            "::ffff:100.64.0.9",
            "::ffff:7f00:0001",
            "::ffff:c0a8:0101",
            "0:0:0:0:0:ffff:127.0.0.1",
            "[::ffff:0a00:0001]",
        )
        for (host in explicitEdgeHosts) {
            assertTrue("Expected LAN/local host to be flagged: $host", LocalNetworkGuard.isLiteralLocalOrLanHost(host))
        }

        // Random RFC 1918 + IPv4-mapped hex/dotted-quad addresses
        PropertyCheck.forAll(
            name = "LocalNetworkGuard RFC1918 & IPv4-mapped IPv6 detection",
            generator = { rng ->
                val (a, b) = when (rng.nextInt(5)) {
                    0 -> 10 to rng.nextInt(0, 256)
                    1 -> 172 to rng.nextInt(16, 32)
                    2 -> 192 to 168
                    3 -> 127 to rng.nextInt(0, 256)
                    else -> 100 to rng.nextInt(64, 128)
                }
                val c = rng.nextInt(0, 256)
                val d = rng.nextInt(0, 256)
                when (rng.nextInt(3)) {
                    0 -> "$a.$b.$c.$d"
                    1 -> "::ffff:$a.$b.$c.$d"
                    else -> {
                        val hi = (a shl 8) or b
                        val lo = (c shl 8) or d
                        "::ffff:${hi.toString(16)}:${lo.toString(16)}"
                    }
                }
            },
        ) { host ->
            assertTrue("Must detect private/mapped host: $host", LocalNetworkGuard.isLiteralLocalOrLanHost(host))
        }

        // Public IPv4 examples must not be flagged
        for (publicHost in listOf("1.1.1.1", "8.8.8.8", "172.15.255.255", "172.32.0.1", "100.63.255.255", "100.128.0.1", "::ffff:8.8.8.8")) {
            assertFalse("Public host must not be flagged: $publicHost", LocalNetworkGuard.isLiteralLocalOrLanHost(publicHost))
        }
    }

    @Test
    fun deepLinkParserRejectsUnsafeEndpointsAndPreservesValidCoordinates() {
        val rejectedEndpoints = listOf(
            "http://example.com/ogc",
            "https://user:pass@example.com/ogc",
            "https://127.0.0.1/ogc",
            "https://192.168.1.5/ogc",
            "https://10.0.0.1/ogc",
            "https://0.0.0.0/ogc",
            "https://[::1]/ogc",
            "https://[::ffff:127.0.0.1]/ogc",
            "https://[::ffff:c0a8:0101]/ogc",
            "https://example.com/ogc?token=secret",
            "https://example.com/ogc%23frag",
        )
        for (ep in rejectedEndpoints) {
            val parsed = DeepLinkParser.parse("geosweep://open?endpoint=$ep")
            assertNull("Unsafe endpoint must be rejected: $ep", parsed?.ogcEndpoint)
        }

        PropertyCheck.forAll(
            name = "DeepLinkParser valid coordinate & zoom round-trip",
            generator = { rng ->
                Triple(
                    rng.nextDouble(-90.0, 90.0),
                    rng.nextDouble(-180.0, 180.0),
                    rng.nextDouble(1.0, 20.0),
                )
            },
        ) { (lat, lon, zoom) ->
            val target = DeepLinkParser.parse("https://geosweep.app/open?lat=$lat&lon=$lon&zoom=$zoom")
            assertNotNull("Valid deep link must parse", target)
            assertEquals(lat, target!!.latitude!!, 1e-9)
            assertEquals(lon, target.longitude!!, 1e-9)
            assertEquals(zoom, target.zoom!!, 1e-9)
        }
    }

    @Test
    fun aesGcmCodecRoundTripsIncludingEmptyPlaintextAndRejectsTampering() {
        val keyBytes = ByteArray(32) { (it * 13 + 7).toByte() }
        val key = SecretKeySpec(keyBytes, "AES")

        val edgeSizes = listOf(0, 1, 15, 16, 17, 128)
        PropertyCheck.forAllEdgeAndRandom(
            name = "OgcCredentialAesGcmCodec round-trip & tamper rejection",
            edgeCases = edgeSizes.map { size -> ByteArray(size) { it.toByte() } to "https://ogc.example.com" },
            trials = 100,
            generator = { rng ->
                val len = rng.nextInt(0, 512)
                val payload = ByteArray(len).also { rng.nextBytes(it) }
                payload to "https://${rng.nextAlphaNum(3, 12).lowercase()}.example.com"
            },
        ) { (plaintext, origin) ->
            val record = OgcCredentialAesGcmCodec.encrypt(key, origin, plaintext)
            assertTrue(
                "Record must be >= 28 bytes (12B IV + 16B tag)",
                record.size >= OgcCredentialAesGcmCodec.IV_LENGTH + OgcCredentialAesGcmCodec.TAG_LENGTH_BITS / 8
            )
            val decrypted = OgcCredentialAesGcmCodec.decrypt(key, origin, record)
            assertArrayEquals("Decrypted bytes must match plaintext", plaintext, decrypted)

            // Wrong AAD origin must fail
            val wrongOrigin = runCatching {
                OgcCredentialAesGcmCodec.decrypt(key, "$origin:8443", record)
            }
            assertTrue("Wrong origin AAD must fail decryption", wrongOrigin.isFailure)

            // 1-bit flip anywhere in IV/ciphertext/tag must fail
            val tampered = record.copyOf()
            tampered[tampered.lastIndex] = (tampered[tampered.lastIndex].toInt() xor 0x01).toByte()
            val tamperedResult = runCatching {
                OgcCredentialAesGcmCodec.decrypt(key, origin, tampered)
            }
            assertTrue("Tampered record must fail decryption", tamperedResult.isFailure)
        }
    }

    @Test
    fun diagnosticsLoggerNeverRetainsSecretTokensInSanitizedText() {
        val secretParamNames = listOf(
            "token", "access_token", "id_token", "api_key", "api-key", "apikey",
            "auth", "auth_token", "client_secret", "session_id", "x-api-key", "secret", "password"
        )
        val authSchemes = listOf("Bearer", "Basic", "Digest", "Token")
        val headerNames = listOf("X-API-Key", "X-Auth-Token", "Api-Key", "Ocp-Apim-Subscription-Key", "X-Access-Token")

        PropertyCheck.forAll(
            name = "DiagnosticsLogger.sanitizeSensitiveText secret redaction",
            generator = { rng ->
                val secret = "SECRET_${rng.nextSecretToken()}"
                val sample = when (rng.nextInt(5)) {
                    0 -> {
                        val scheme = authSchemes[rng.nextInt(authSchemes.size)]
                        "request failed with $scheme $secret"
                    }
                    1 -> {
                        val hdr = headerNames[rng.nextInt(headerNames.size)]
                        "$hdr: $secret"
                    }
                    2 -> {
                        val param = secretParamNames[rng.nextInt(secretParamNames.size)]
                        "https://ogc.example.com/tiles?$param=$secret&ok=1"
                    }
                    3 -> {
                        val param = secretParamNames[rng.nextInt(secretParamNames.size)]
                        "redirect=https%3A%2F%2Fogc.example.com%3F$param%3D$secret"
                    }
                    else -> "https://user:$secret@ogc.example.com/private/path"
                }
                secret to sample
            },
        ) { (secret, text) ->
            val sanitized = DiagnosticsLogger.sanitizeSensitiveText(text)
            assertFalse(
                "Secret leaked in sanitized text!\n  raw=$text\n  out=$sanitized",
                sanitized.contains(secret)
            )
        }
    }

    @Test
    fun diagnosticsLoggerEnforcesCapacityAndRedactsUrls() {
        val logger = DiagnosticsLogger(capacity = 5)
        PropertyCheck.forAll(
            name = "DiagnosticsLogger capacity & redaction",
            trials = 100,
            generator = { rng ->
                val dur = rng.nextLong(-500L, 5_000L)
                val token = rng.nextSecretToken()
                dur to "https://ogc.example.com/secret/path?api_key=$token"
            },
        ) { (dur, url) ->
            logger.record(1_000L, "GET", url, 200, dur)
            val events = logger.recentEvents()
            assertTrue("Capacity exceeded: ${events.size}", events.size <= 5)
            val last = events.last()
            assertTrue("Duration must be non-negative: ${last.durationMillis}", last.durationMillis >= 0L)
            assertFalse("URL path must not leak", last.url.contains("/secret/path"))
            assertFalse("Query key must not leak", last.url.contains("api_key"))
        }
    }
}
