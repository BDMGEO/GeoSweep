package com.geoauto.app.config

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.KeyStoreException
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.ogcMapConfigDataStore by preferencesDataStore(name = "ogc_map_configuration")

/** Stores applied map settings as AES-GCM ciphertext in app-private DataStore. */
class OgcMapConfigurationStore internal constructor(
    private val dataStore: DataStore<Preferences>,
    private val keyAlias: String
) {
    constructor(context: Context) : this(context.applicationContext.ogcMapConfigDataStore, KEY_ALIAS)

    private val key = stringPreferencesKey("encrypted_configuration")

    suspend fun load(): OgcMapConfiguration? {
        val encoded = dataStore.data.first()[key] ?: return null
        return try {
            val plaintext = synchronized(STORAGE_LOCK) {
                decrypt(Base64.decode(encoded, Base64.NO_WRAP))
            }
            try {
                OgcMapConfigurationCodec.decode(String(plaintext, StandardCharsets.UTF_8))
            } finally {
                plaintext.fill(0)
            }
        } catch (error: Exception) {
            if (isUnrecoverableError(error)) {
                runCatching {
                    synchronized(STORAGE_LOCK) {
                        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
                        if (store.containsAlias(keyAlias)) {
                            store.deleteEntry(keyAlias)
                        }
                    }
                }
                clear()
            }
            null
        }
    }

    /** Removes the applied configuration so the app falls back to its defaults. */
    suspend fun clear() {
        dataStore.edit { it.remove(key) }
    }

    suspend fun save(configuration: OgcMapConfiguration) {
        val plaintext = OgcMapConfigurationCodec.encode(configuration).toByteArray(StandardCharsets.UTF_8)
        val encrypted = try {
            synchronized(STORAGE_LOCK) {
                try {
                    Base64.encodeToString(encrypt(plaintext), Base64.NO_WRAP)
                } catch (error: Exception) {
                    if (!isUnrecoverableError(error)) throw error
                    deleteKeyAlias()
                    Base64.encodeToString(encrypt(plaintext), Base64.NO_WRAP)
                }
            }
        } finally {
            plaintext.fill(0)
        }
        dataStore.edit { it[key] = encrypted }
    }

    private fun deleteKeyAlias() {
        runCatching {
            val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (store.containsAlias(keyAlias)) {
                store.deleteEntry(keyAlias)
            }
        }
    }

    private fun isUnrecoverableError(error: Throwable): Boolean {
        if (error is IllegalArgumentException ||
            error is AEADBadTagException ||
            error is KeyStoreException ||
            error is UnrecoverableKeyException
        ) {
            return true
        }
        val name = error::class.java.name
        return name == "android.security.keystore.KeyPermanentlyInvalidatedException" ||
            error.cause?.let(::isUnrecoverableError) == true
    }

    private fun encrypt(plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext)
        return ByteArray(iv.size + ciphertext.size).also { output ->
            System.arraycopy(iv, 0, output, 0, iv.size)
            System.arraycopy(ciphertext, 0, output, iv.size, ciphertext.size)
        }
    }

    private fun decrypt(record: ByteArray): ByteArray {
        require(record.size > IV_LENGTH + TAG_LENGTH_BYTES)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            getOrCreateKey(),
            GCMParameterSpec(TAG_LENGTH_BYTES * 8, record.copyOfRange(0, IV_LENGTH))
        )
        return cipher.doFinal(record.copyOfRange(IV_LENGTH, record.size))
    }

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (store.getKey(keyAlias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).run {
            init(
                KeyGenParameterSpec.Builder(
                    keyAlias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            generateKey()
        }
    }

    private companion object {
        val STORAGE_LOCK = Any()
        const val KEY_ALIAS = "geoauto_ogc_map_config_aes_gcm"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
        const val TAG_LENGTH_BYTES = 16
    }
}
