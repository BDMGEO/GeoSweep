package app.geosweep.ogc.catalog

import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * ADR-004 (S-11): Verifies Ed25519 signatures on remote catalog/v1.json payloads.
 * Uses standard JVM Ed25519 (JDK 17+ / Android API 33+ or Tink PublicKeyVerify on API 26-32).
 */
interface CatalogSignatureVerifier {
    fun verify(payloadBytes: ByteArray, signatureBase64: String): Boolean
}

class JvmEd25519SignatureVerifier(
    x509PublicKeyBase64: String,
) : CatalogSignatureVerifier {

    private val publicKey: PublicKey = KeyFactory.getInstance("Ed25519")
        .generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(x509PublicKeyBase64.trim())))

    override fun verify(payloadBytes: ByteArray, signatureBase64: String): Boolean {
        return runCatching {
            val sigBytes = Base64.getDecoder().decode(signatureBase64.trim())
            val verifier = Signature.getInstance("Ed25519")
            verifier.initVerify(publicKey)
            verifier.update(payloadBytes)
            verifier.verify(sigBytes)
        }.getOrDefault(false)
    }
}
