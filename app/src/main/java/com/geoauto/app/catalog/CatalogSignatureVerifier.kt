package com.geoauto.app.catalog

import android.os.Build
import java.security.KeyFactory
import java.security.NoSuchAlgorithmException
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * Verifies a detached signature (Base64) over the raw catalog bytes.
 */
interface CatalogSignatureVerifier {
    val isSupported: Boolean get() = true
    val unavailableReason: String? get() = null

    fun verify(payloadBytes: ByteArray, signatureBase64: String): Boolean
}

/**
 * Production Ed25519 verifier gated behind Android 13+ (API 33), where platform Conscrypt/JCA
 * provides Ed25519 without adding external crypto dependencies while keeping minSdk = 26.
 *
 * Accepts a 64-character hex raw Ed25519 public key (32 bytes), matching
 * `library/03-android-engineering/tools/sign_ogc_catalog.py keygen`.
 */
class Ed25519CatalogSignatureVerifier(
    publicKeyHex: String,
    private val apiLevelProvider: () -> Int = { Build.VERSION.SDK_INT }
) : CatalogSignatureVerifier {

    private val rawPublicKey: ByteArray? = decodeRawEd25519Hex(publicKeyHex)

    override val isSupported: Boolean
        get() = apiLevelProvider() >= MIN_SUPPORTED_API && rawPublicKey != null

    override val unavailableReason: String?
        get() = when {
            apiLevelProvider() < MIN_SUPPORTED_API ->
                "Signed remote catalog requires Android 13+ (API 33); using bundled fallback"
            rawPublicKey == null ->
                "No catalog signing public key configured; using bundled fallback"
            else -> null
        }

    override fun verify(payloadBytes: ByteArray, signatureBase64: String): Boolean {
        val rawKey = rawPublicKey ?: return false
        if (apiLevelProvider() < MIN_SUPPORTED_API) return false
        val trimmedSig = signatureBase64.trim()
        if (trimmedSig.isEmpty()) return false

        return try {
            val sigBytes = Base64.getDecoder().decode(trimmedSig)
            if (sigBytes.size != ED25519_SIGNATURE_BYTES) return false

            val spkiBytes = ED25519_SPKI_PREFIX + rawKey
            val keySpec = X509EncodedKeySpec(spkiBytes)
            val keyFactory = try {
                KeyFactory.getInstance("Ed25519")
            } catch (_: NoSuchAlgorithmException) {
                KeyFactory.getInstance("EdDSA")
            }
            val publicKey = keyFactory.generatePublic(keySpec)

            val verifier = try {
                Signature.getInstance("Ed25519")
            } catch (_: NoSuchAlgorithmException) {
                Signature.getInstance("EdDSA")
            }
            verifier.initVerify(publicKey)
            verifier.update(payloadBytes)
            verifier.verify(sigBytes)
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        const val MIN_SUPPORTED_API = 33
        private const val ED25519_RAW_PUBLIC_KEY_BYTES = 32
        private const val ED25519_SIGNATURE_BYTES = 64

        // RFC 8410 SubjectPublicKeyInfo prefix for 32-byte raw Ed25519 public key.
        private val ED25519_SPKI_PREFIX = byteArrayOf(
            0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00
        )

        internal fun decodeRawEd25519Hex(hex: String): ByteArray? {
            val clean = hex.trim()
            if (clean.length != ED25519_RAW_PUBLIC_KEY_BYTES * 2) return null
            val out = ByteArray(ED25519_RAW_PUBLIC_KEY_BYTES)
            for (i in out.indices) {
                val hi = Character.digit(clean[i * 2], 16)
                val lo = Character.digit(clean[i * 2 + 1], 16)
                if (hi < 0 || lo < 0) return null
                out[i] = ((hi shl 4) or lo).toByte()
            }
            return out
        }
    }
}
