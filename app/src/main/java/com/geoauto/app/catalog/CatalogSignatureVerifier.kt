package com.geoauto.app.catalog

/**
 * Verifies a detached signature (Base64) over the raw catalog bytes.
 *
 * Interface only. No production implementation is shipped: JDK Ed25519 is available on
 * Android API 33+ but this app's minSdk is 26, and Tink is deliberately not integrated
 * (see docs/components/catalog-and-ci.md). A concrete verifier must be chosen before wiring.
 */
interface CatalogSignatureVerifier {
    fun verify(payloadBytes: ByteArray, signatureBase64: String): Boolean
}
