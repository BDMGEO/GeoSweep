package com.geoauto.app.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.security.InvalidKeyException
import java.security.KeyStore
import java.security.KeyStoreException
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Shared Android Keystore AES-256-GCM encryption/decryption and key-lifecycle helper.
 * Preserves the raw `IV (12B) || ciphertext+tag (16B tag)` record format.
 */
internal object KeystoreAesGcmBox {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_LENGTH_BYTES = 12
    private const val TAG_LENGTH_BYTES = 16
    private const val KEY_SIZE_BITS = 256
    private const val MAX_CAUSE_DEPTH = 8

    fun encrypt(keyAlias: String, plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey(keyAlias))
        return cipher.iv + cipher.doFinal(plaintext)
    }

    fun decrypt(keyAlias: String, record: ByteArray): ByteArray {
        require(record.size > IV_LENGTH_BYTES + TAG_LENGTH_BYTES)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            getOrCreateKey(keyAlias),
            GCMParameterSpec(TAG_LENGTH_BYTES * 8, record.copyOfRange(0, IV_LENGTH_BYTES)),
        )
        return cipher.doFinal(record, IV_LENGTH_BYTES, record.size - IV_LENGTH_BYTES)
    }

    fun deleteKeyAlias(keyAlias: String) {
        runCatching {
            val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (store.containsAlias(keyAlias)) {
                store.deleteEntry(keyAlias)
            }
        }
    }

    fun getOrCreateKey(keyAlias: String): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (store.getKey(keyAlias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).run {
            init(
                KeyGenParameterSpec.Builder(
                    keyAlias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(KEY_SIZE_BITS)
                    .build(),
            )
            generateKey()
        }
    }

    fun isUnrecoverableError(error: Throwable, includeIllegalArgument: Boolean = true): Boolean {
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < MAX_CAUSE_DEPTH) {
            if ((includeIllegalArgument && current is IllegalArgumentException) ||
                current is AEADBadTagException ||
                current is InvalidKeyException ||
                current is KeyStoreException ||
                current is UnrecoverableKeyException ||
                current is KeyPermanentlyInvalidatedException
            ) {
                return true
            }
            current = current.cause
            depth++
        }
        return false
    }
}
