package app.geosweep.database.security

import app.geosweep.ogc.catalog.CatalogSignatureVerifier
import com.google.crypto.tink.subtle.Ed25519Verify
import java.util.Base64

/**
 * ADR-004 (S-11):
 * Cross-API (Android 8.0 / API 26 through API 36) Ed25519 signature verifier backed by Google Tink.
 * Unlike JDK's `Signature.getInstance("Ed25519")` (Android API 33+ only), Tink's `Ed25519Verify`
 * runs identically across all supported GeoSweep devices (minSdk = 26).
 *
 * Accepts either:
 *  - A raw 32-byte Ed25519 public key (64 hex chars or Base64), OR
 *  - A standard 44-byte X.509 SPKI DER-encoded Ed25519 public key (Base64) — extracting the
 *    trailing 32 raw key bytes automatically.
 */
class TinkEd25519SignatureVerifier private constructor(
    private val verifier: Ed25519Verify,
) : CatalogSignatureVerifier {

    override fun verify(payloadBytes: ByteArray, signatureBase64: String): Boolean {
        return runCatching {
            val sigBytes = Base64.getDecoder().decode(signatureBase64.trim())
            if (sigBytes.size != ED25519_SIGNATURE_BYTES) return false
            verifier.verify(sigBytes, payloadBytes)
            true
        }.getOrDefault(false)
    }

    companion object {
        private const val ED25519_PUBLIC_KEY_BYTES = 32
        private const val ED25519_SPKI_DER_BYTES = 44
        private const val ED25519_SIGNATURE_BYTES = 64

        fun fromRawPublicKeyBytes(raw32Bytes: ByteArray): TinkEd25519SignatureVerifier {
            require(raw32Bytes.size == ED25519_PUBLIC_KEY_BYTES) {
                "Ed25519 raw public key must be 32 bytes, got ${raw32Bytes.size}"
            }
            return TinkEd25519SignatureVerifier(Ed25519Verify(raw32Bytes))
        }

        fun fromHexPublicKey(hex64Chars: String): TinkEd25519SignatureVerifier {
            val clean = hex64Chars.trim()
            require(clean.length == 64) { "Expected 64-char hex Ed25519 public key, got ${clean.length}" }
            val bytes = ByteArray(32) { i ->
                clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
            return fromRawPublicKeyBytes(bytes)
        }

        fun fromBase64PublicKey(base64Key: String): TinkEd25519SignatureVerifier {
            val decoded = Base64.getDecoder().decode(base64Key.trim())
            val raw32 = when (decoded.size) {
                ED25519_PUBLIC_KEY_BYTES -> decoded
                ED25519_SPKI_DER_BYTES -> decoded.copyOfRange(decoded.size - 32, decoded.size)
                else -> throw IllegalArgumentException(
                    "Unsupported Ed25519 public key byte length: ${decoded.size} (expected 32 raw or 44 X.509 SPKI)"
                )
            }
            return fromRawPublicKeyBytes(raw32)
        }
    }
}
