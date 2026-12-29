package com.geoauto.app.data.network

import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object OgcCredentialAesGcmCodec {
    const val IV_LENGTH = 12
    const val TAG_LENGTH_BITS = 128

    fun encrypt(key: SecretKey, origin: String, plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(origin.encodeToByteArray())
        val ciphertext = cipher.doFinal(plaintext)
        return cipher.iv + ciphertext
    }

    fun decrypt(key: SecretKey, origin: String, record: ByteArray): ByteArray {
        require(record.size >= IV_LENGTH + TAG_LENGTH_BITS / 8)
        val iv = record.copyOfRange(0, IV_LENGTH)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            key,
            GCMParameterSpec(TAG_LENGTH_BITS, iv)
        )
        cipher.updateAAD(origin.encodeToByteArray())
        return cipher.doFinal(record, IV_LENGTH, record.size - IV_LENGTH)
    }
}
