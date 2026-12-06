package app.geosweep.database.security

import app.geosweep.ogc.HostScopeKey
import com.google.crypto.tink.subtle.Ed25519Sign
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64

class TinkSecurityUnitTest {

    @Test
    fun tinkEd25519VerifiesRawKeyAndRejectsTamperedPayload() {
        val keyPair = Ed25519Sign.KeyPair.newKeyPair()
        val signer = Ed25519Sign(keyPair.privateKey)
        val payload = "{"schemaVersion":2,"catalogVersion":"2026.12.06"}".encodeToByteArray()
        val sigBase64 = Base64.getEncoder().encodeToString(signer.sign(payload))

        val verifier = TinkEd25519SignatureVerifier.fromRawPublicKeyBytes(keyPair.publicKey)
        assertTrue(verifier.verify(payload, sigBase64))
        assertFalse(verifier.verify("{"schemaVersion":2,"catalogVersion":"TAMPERED"}".encodeToByteArray(), sigBase64))
    }

    @Test
    fun tinkEd25519AcceptsStandardX509SpkiDerPublicKey() {
        val kpg = KeyPairGenerator.getInstance("Ed25519")
        val kp = kpg.generateKeyPair()
        val payload = "geosweep-catalog-v1".encodeToByteArray()

        val jdkSigner = Signature.getInstance("Ed25519")
        jdkSigner.initSign(kp.private)
        jdkSigner.update(payload)
        val sigBase64 = Base64.getEncoder().encodeToString(jdkSigner.sign())

        val spkiBase64 = Base64.getEncoder().encodeToString(kp.public.encoded)
        val tinkVerifier = TinkEd25519SignatureVerifier.fromBase64PublicKey(spkiBase64)
        assertTrue(tinkVerifier.verify(payload, sigBase64))
    }

    @Test
    fun hostScopedAuthInterceptorRefusesDifferentHostOrPort() {
        val server = MockWebServer()
        server.start()
        try {
            val allowedScope = HostScopeKey(scheme = "http", host = server.hostName, port = server.port)
            val wrongPortScope = HostScopeKey(scheme = "http", host = server.hostName, port = server.port + 1)

            val matchingClient = OkHttpClient.Builder()
                .addInterceptor(HostScopedAuthInterceptor { key ->
                    if (key == allowedScope) ScopedAuthHeader("Authorization", "Bearer secret-123") else null
                })
                .build()

            server.enqueue(MockResponse().setResponseCode(200))
            matchingClient.newCall(Request.Builder().url(server.url("/collections")).build()).execute().close()
            assertEquals("Bearer secret-123", server.takeRequest().getHeader("Authorization"))

            val mismatchedClient = OkHttpClient.Builder()
                .addInterceptor(HostScopedAuthInterceptor { key ->
                    if (key == wrongPortScope) ScopedAuthHeader("Authorization", "Bearer secret-123") else null
                })
                .build()

            server.enqueue(MockResponse().setResponseCode(200))
            mismatchedClient.newCall(Request.Builder().url(server.url("/collections")).build()).execute().close()
            assertNull(server.takeRequest().getHeader("Authorization"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun diagnosticRedactorScrubsHeadersAndQuerySecrets() {
        val raw = "GET https://pygeoapi.example/tiles?api_key=abc123&z=8 Authorization: Bearer topsecret99"
        val redacted = DiagnosticRedactor.redact(raw)
        assertFalse(redacted.contains("abc123"))
        assertFalse(redacted.contains("topsecret99"))
        assertTrue(redacted.contains("[REDACTED_BY_GEOSWEEP]"))
    }
}
