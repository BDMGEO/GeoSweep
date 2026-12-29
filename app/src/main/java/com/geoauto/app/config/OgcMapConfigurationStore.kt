package com.geoauto.app.config

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.geoauto.app.security.KeystoreAesGcmBox
import kotlinx.coroutines.flow.first
import java.util.Base64

private val Context.ogcMapConfigDataStore by preferencesDataStore(name = "ogc_map_configuration")

/**
 * Persistence seam for applied OGC map settings.
 */
interface OgcMapConfigurationPersistence {
    suspend fun load(): OgcMapConfiguration?
    suspend fun save(configuration: OgcMapConfiguration)
    suspend fun clear()
}

/** Stores applied map settings as AES-GCM ciphertext in app-private DataStore. */
class OgcMapConfigurationStore internal constructor(
    private val dataStore: DataStore<Preferences>,
    private val keyAlias: String,
) : OgcMapConfigurationPersistence {
    constructor(context: Context) : this(context.applicationContext.ogcMapConfigDataStore, KEY_ALIAS)

    private val key = stringPreferencesKey("encrypted_configuration")

    override suspend fun load(): OgcMapConfiguration? {
        val encoded = dataStore.data.first()[key] ?: return null
        return try {
            val plaintext = synchronized(STORAGE_LOCK) {
                KeystoreAesGcmBox.decrypt(keyAlias, Base64.getDecoder().decode(encoded))
            }
            try {
                OgcMapConfigurationCodec.decode(plaintext.decodeToString())
            } finally {
                plaintext.fill(0)
            }
        } catch (error: Exception) {
            if (KeystoreAesGcmBox.isUnrecoverableError(error)) {
                runCatching {
                    android.util.Log.w(
                        "OgcMapConfigurationStore",
                        "Cleared unreadable OGC map configuration (${error::class.java.simpleName})",
                    )
                }
                synchronized(STORAGE_LOCK) {
                    KeystoreAesGcmBox.deleteKeyAlias(keyAlias)
                }
                clear()
            }
            null
        }
    }

    /** Removes the applied configuration so the app falls back to its defaults. */
    override suspend fun clear() {
        dataStore.edit { it.remove(key) }
    }

    override suspend fun save(configuration: OgcMapConfiguration) {
        val plaintext = OgcMapConfigurationCodec.encode(configuration).encodeToByteArray()
        val encrypted = try {
            synchronized(STORAGE_LOCK) {
                try {
                    Base64.getEncoder().encodeToString(KeystoreAesGcmBox.encrypt(keyAlias, plaintext))
                } catch (error: Exception) {
                    if (!KeystoreAesGcmBox.isUnrecoverableError(error)) throw error
                    KeystoreAesGcmBox.deleteKeyAlias(keyAlias)
                    Base64.getEncoder().encodeToString(KeystoreAesGcmBox.encrypt(keyAlias, plaintext))
                }
            }
        } finally {
            plaintext.fill(0)
        }
        dataStore.edit { it[key] = encrypted }
    }

    private companion object {
        val STORAGE_LOCK = Any()
        const val KEY_ALIAS = "geoauto_ogc_map_config_aes_gcm"
    }
}
