package com.geoauto.app.data.network

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.InvalidKeyException
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator

class OgcCredentialAesGcmTest {
    private fun key() = KeyGenerator.getInstance("AES").apply {
        init(256)
    }.generateKey()

    @Test
    fun aesGcmRoundTripsAndUsesRandomIv() {
        val key = key()
        val origin = "https://ogc.example:8443"
        val plaintext = "Bearer secure-token".toByteArray(Charsets.UTF_8)

        val first = OgcCredentialAesGcmCodec.encrypt(key, origin, plaintext)
        val second = OgcCredentialAesGcmCodec.encrypt(key, origin, plaintext)

        assertArrayEquals(
            plaintext,
            OgcCredentialAesGcmCodec.decrypt(key, origin, first)
        )
        assertNotEquals(first.toHex(), second.toHex())
    }

    @Test
    fun aesGcmRejectsCiphertextAndOriginTampering() {
        val key = key()
        val origin = "https://ogc.example"
        val ciphertext = OgcCredentialAesGcmCodec.encrypt(
            key,
            origin,
            "X-API-Key".toByteArray(Charsets.UTF_8)
        )
        val tampered = ciphertext.copyOf()
        val index = tampered.lastIndex
        tampered[index] = (tampered[index] + 1).toByte()

        assertThrows(AEADBadTagException::class.java) {
            OgcCredentialAesGcmCodec.decrypt(key, origin, tampered)
        }
        assertThrows(AEADBadTagException::class.java) {
            OgcCredentialAesGcmCodec.decrypt(
                key,
                "https://other.example",
                ciphertext
            )
        }
    }

    @Test
    fun aesGcmRoundTripsEmptyPlaintextRecord() {
        val key = key()
        val origin = "https://ogc.example"
        val empty = ByteArray(0)

        val record = OgcCredentialAesGcmCodec.encrypt(key, origin, empty)
        assertTrue(
            record.size == OgcCredentialAesGcmCodec.IV_LENGTH + OgcCredentialAesGcmCodec.TAG_LENGTH_BITS / 8
        )
        assertArrayEquals(empty, OgcCredentialAesGcmCodec.decrypt(key, origin, record))
    }

    @Test
    fun unrecoverableKeystoreErrorsAreRecognizedForCleanEntryPurge() {
        assertTrue(isUnrecoverableKeystoreError(AEADBadTagException("tag mismatch")))
        assertTrue(isUnrecoverableKeystoreError(InvalidKeyException("invalid key")))
        assertTrue(isUnrecoverableKeystoreError(UnrecoverableKeyException("missing key")))
        assertTrue(
            isUnrecoverableKeystoreError(
                RuntimeException("wrapped", AEADBadTagException("restored backup"))
            )
        )
        assertFalse(isUnrecoverableKeystoreError(IllegalArgumentException("other failure")))
    }

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02x".format(it) }
}
