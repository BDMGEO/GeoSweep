package com.geoauto.app.data.network

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class OgcCredentialAesGcmCodecCoverageTest {

    private fun generateAesKey(bits: Int = 256): SecretKey =
        KeyGenerator.getInstance("AES").apply { init(bits) }.generateKey()

    @Test
    fun encryptAndDecryptRoundTripsPlaintextWithOriginAad() {
        val key = generateAesKey()
        val origin = "https://ogc.example.test"
        val plaintext = "bearer-secret-token-value".encodeToByteArray()

        val record = OgcCredentialAesGcmCodec.encrypt(key, origin, plaintext)
        val expectedOverhead =
            OgcCredentialAesGcmCodec.IV_LENGTH + OgcCredentialAesGcmCodec.TAG_LENGTH_BITS / 8

        assertEquals(12, OgcCredentialAesGcmCodec.IV_LENGTH)
        assertEquals(128, OgcCredentialAesGcmCodec.TAG_LENGTH_BITS)
        assertEquals(plaintext.size + expectedOverhead, record.size)

        val decrypted = OgcCredentialAesGcmCodec.decrypt(key, origin, record)
        assertArrayEquals(plaintext, decrypted)
    }

    @Test
    fun encryptAndDecryptHandlesEmptyPlaintextAtExactMinimumRecordSize() {
        val key = generateAesKey()
        val origin = "https://empty.example.test"
        val empty = ByteArray(0)

        val record = OgcCredentialAesGcmCodec.encrypt(key, origin, empty)
        val minSize =
            OgcCredentialAesGcmCodec.IV_LENGTH + OgcCredentialAesGcmCodec.TAG_LENGTH_BITS / 8

        assertEquals(minSize, record.size)
        assertArrayEquals(empty, OgcCredentialAesGcmCodec.decrypt(key, origin, record))
    }

    @Test
    fun encryptUsesDistinctIvAcrossCalls() {
        val key = generateAesKey()
        val origin = "https://iv.example.test"
        val plaintext = "same-credential".encodeToByteArray()

        val first = OgcCredentialAesGcmCodec.encrypt(key, origin, plaintext)
        val second = OgcCredentialAesGcmCodec.encrypt(key, origin, plaintext)

        assertFalse(first.copyOfRange(0, OgcCredentialAesGcmCodec.IV_LENGTH)
            .contentEquals(second.copyOfRange(0, OgcCredentialAesGcmCodec.IV_LENGTH)))
        assertFalse(first.contentEquals(second))
        assertArrayEquals(plaintext, OgcCredentialAesGcmCodec.decrypt(key, origin, first))
        assertArrayEquals(plaintext, OgcCredentialAesGcmCodec.decrypt(key, origin, second))
    }

    @Test
    fun decryptRejectsRecordShorterThanIvPlusTag() {
        val key = generateAesKey()
        val origin = "https://short.example.test"
        val minSize =
            OgcCredentialAesGcmCodec.IV_LENGTH + OgcCredentialAesGcmCodec.TAG_LENGTH_BITS / 8

        assertThrows(IllegalArgumentException::class.java) {
            OgcCredentialAesGcmCodec.decrypt(key, origin, ByteArray(0))
        }
        assertThrows(IllegalArgumentException::class.java) {
            OgcCredentialAesGcmCodec.decrypt(key, origin, ByteArray(minSize - 1))
        }
    }

    @Test
    fun decryptRejectsWrongKey() {
        val key = generateAesKey()
        val wrongKey = generateAesKey()
        val origin = "https://key.example.test"
        val record = OgcCredentialAesGcmCodec.encrypt(key, origin, "top-secret".encodeToByteArray())

        assertThrows(AEADBadTagException::class.java) {
            OgcCredentialAesGcmCodec.decrypt(wrongKey, origin, record)
        }
    }

    @Test
    fun decryptRejectsMismatchedOriginAad() {
        val key = generateAesKey()
        val record = OgcCredentialAesGcmCodec.encrypt(
            key,
            "https://origin-a.example.test",
            "top-secret".encodeToByteArray()
        )

        assertThrows(AEADBadTagException::class.java) {
            OgcCredentialAesGcmCodec.decrypt(key, "https://origin-b.example.test", record)
        }
    }

    @Test
    fun decryptRejectsTamperedIvCiphertextAndTruncatedPayload() {
        val key = generateAesKey()
        val origin = "https://tamper.example.test"
        val record = OgcCredentialAesGcmCodec.encrypt(
            key,
            origin,
            "sensitive-api-key-123456".encodeToByteArray()
        )

        val tamperedIv = record.copyOf().also { it[0] = (it[0].toInt() xor 0x01).toByte() }
        assertThrows(AEADBadTagException::class.java) {
            OgcCredentialAesGcmCodec.decrypt(key, origin, tamperedIv)
        }

        val tamperedTag = record.copyOf().also {
            it[it.lastIndex] = (it[it.lastIndex].toInt() xor 0xFF).toByte()
        }
        assertThrows(AEADBadTagException::class.java) {
            OgcCredentialAesGcmCodec.decrypt(key, origin, tamperedTag)
        }

        val truncatedButAboveMinimum = record.copyOf(record.size - 1)
        assertThrows(AEADBadTagException::class.java) {
            OgcCredentialAesGcmCodec.decrypt(key, origin, truncatedButAboveMinimum)
        }
    }
}
