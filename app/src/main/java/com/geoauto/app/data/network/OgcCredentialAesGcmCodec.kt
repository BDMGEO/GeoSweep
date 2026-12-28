package com.geoauto.app.data.network

import java.nio.charset.StandardCharsets
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal object OgcCredentialAesGcmCodec {
    const val IV_LENGTH = 12
    const val TAG_LENGTH_BITS = 128

    fun encrypt(key: SecretKey, origin: String, plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(origin.toByteArray(StandardCharsets.UTF_8))
        val ciphertext = cipher.doFinal(plaintext)
        val record = ByteArray(cipher.iv.size + ciphertext.size)
        System.arraycopy(cipher.iv, 0, record, 0, cipher.iv.size)
        System.arraycopy(ciphertext, 0, record, cipher.iv.size, ciphertext.size)
        return record
    }

    fun decrypt(key: SecretKey, origin: String, record: ByteArray): ByteArray {
        require(record.size >= IV_LENGTH + TAG_LENGTH_BITS / 8)
        val iv = record.copyOfRange(0, IV_LENGTH)
        val ciphertext = record.copyOfRange(IV_LENGTH, record.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            key,
            GCMParameterSpec(TAG_LENGTH_BITS, iv)
        )
        cipher.updateAAD(origin.toByteArray(StandardCharsets.UTF_8))
        return cipher.doFinal(ciphertext)
    }
}
