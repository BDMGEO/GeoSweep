package app.geosweep.database.security

import android.content.Context
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.geosweep.ogc.HostScopeKey
import app.geosweep.ogc.OgcUrlBuilder
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.Response
import java.security.GeneralSecurityException
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class ScopedAuthHeader(
    val headerName: String,
    val headerValue: String,
)

@Serializable
private data class SerializedCredentialMap(
    val entries: Map<String, ScopedAuthHeader> = emptyMap(),
)

/**
 * ADR-004 (S-02, S-09, S-28):
 * Stores private OGC API keys / Bearer tokens encrypted with Google Tink (AES256_GCM wrapped by
 * Android Keystore) inside Jetpack DataStore (`datastore/geosweep_secure_credentials.preferences_pb`).
 *
 * - Keyset file (`shared_prefs/geosweep_tink_keyset.xml`) and DataStore file are both explicitly
 *   excluded in `data_extraction_rules.xml` and `backup_rules.xml` (S-28).
 * - Credentials are keyed strictly by `(scheme, host, port)` so malicious presets cannot redirect
 *   secrets to an attacker-controlled host (S-09).
 */
class EncryptedCredentialStore(
    private val appContext: Context,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val memoryCache = ConcurrentHashMap<HostScopeKey, ScopedAuthHeader>()

    private val dataStore: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.create(
            produceFile = { appContext.preferencesDataStoreFile(DATASTORE_NAME) }
        )
    }

    @Volatile
    private var aeadInstance: Aead? = null

    private fun getOrInitAead(): Aead {
        aeadInstance?.let { return it }
        synchronized(this) {
            aeadInstance?.let { return it }
            AeadConfig.register()
            val keysetHandle = AndroidKeysetManager.Builder()
                .withSharedPref(appContext, TINK_KEYSET_NAME, TINK_PREF_FILE_NAME)
                .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
                .withMasterKeyUri(KEYSTORE_MASTER_KEY_URI)
                .build()
                .keysetHandle
            val aead = keysetHandle.getPrimitive(Aead::class.java)
            aeadInstance = aead
            return aead
        }
    }

    /**
     * Hydrates the in-memory lookup table on Dispatchers.IO at startup so OkHttp's
     * HostScopedAuthInterceptor never blocks on disk I/O.
     * Self-heals cleanly if Android Keystore was invalidated across a restore (S-28).
     */
    suspend fun preloadCache() = withContext(Dispatchers.IO) {
        val loaded = readAllDecrypted()
        memoryCache.clear()
        memoryCache.putAll(loaded)
    }

    /**
     * Fast non-blocking lookup used by HostScopedAuthInterceptor.
     */
    fun getCachedHeaderOrNull(scopeKey: HostScopeKey): ScopedAuthHeader? = memoryCache[scopeKey]

    suspend fun putCredential(scopeKey: HostScopeKey, header: ScopedAuthHeader) = withContext(Dispatchers.IO) {
        require(header.headerName.isNotBlank() && header.headerValue.isNotBlank()) {
            "Auth header name and value must not be blank"
        }
        val current = readAllDecrypted().toMutableMap()
        current[scopeKey] = header
        persistEncrypted(current)
        memoryCache[scopeKey] = header
    }

    suspend fun removeCredential(scopeKey: HostScopeKey) = withContext(Dispatchers.IO) {
        val current = readAllDecrypted().toMutableMap()
        current.remove(scopeKey)
        persistEncrypted(current)
        memoryCache.remove(scopeKey)
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        dataStore.edit { it.clear() }
        memoryCache.clear()
    }

    private suspend fun readAllDecrypted(): Map<HostScopeKey, ScopedAuthHeader> {
        val prefs = dataStore.data.first()
        val encodedCiphertext = prefs[KEY_ENCRYPTED_BLOB] ?: return emptyMap()
        return try {
            val cipherBytes = Base64.decode(encodedCiphertext, Base64.NO_WRAP)
            val plainBytes = getOrInitAead().decrypt(cipherBytes, ASSOCIATED_DATA)
            val container = json.decodeFromString(SerializedCredentialMap.serializer(), plainBytes.decodeToString())
            container.entries.mapNotNull { (k, v) -> parseScopeKey(k)?.let { it to v } }.toMap()
        } catch (e: GeneralSecurityException) {
            // S-28 self-heal: Keystore key mismatch or corrupt ciphertext -> wipe undecryptable blob
            dataStore.edit { it.remove(KEY_ENCRYPTED_BLOB) }
            emptyMap()
        } catch (e: Exception) {
            emptyMap()
        }
    }

    private suspend fun persistEncrypted(map: Map<HostScopeKey, ScopedAuthHeader>) {
        val serialized = json.encodeToString(
            SerializedCredentialMap(entries = map.mapKeys { formatScopeKey(it.key) })
        )
        val cipherBytes = getOrInitAead().encrypt(serialized.encodeToByteArray(), ASSOCIATED_DATA)
        val encoded = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
        dataStore.edit { prefs ->
            prefs[KEY_ENCRYPTED_BLOB] = encoded
        }
    }

    companion object {
        // Must match res/xml/data_extraction_rules.xml & backup_rules.xml (S-28)
        const val DATASTORE_NAME = "geosweep_secure_credentials"
        const val TINK_PREF_FILE_NAME = "geosweep_tink_keyset"
        private const val TINK_KEYSET_NAME = "geosweep_cred_keyset_v1"
        private const val KEYSTORE_MASTER_KEY_URI = "android-keystore://geosweep_cred_master_key"
        private val ASSOCIATED_DATA = "app.geosweep.credentials.v1".encodeToByteArray()
        private val KEY_ENCRYPTED_BLOB = stringPreferencesKey("encrypted_credentials_v1")

        fun formatScopeKey(key: HostScopeKey): String = "${key.scheme}://${key.host}:${key.port}"

        fun parseScopeKey(raw: String): HostScopeKey? {
            val schemeEnd = raw.indexOf("://")
            val portSep = raw.lastIndexOf(':')
            if (schemeEnd <= 0 || portSep <= schemeEnd + 3) return null
            val scheme = raw.substring(0, schemeEnd)
            val host = raw.substring(schemeEnd + 3, portSep)
            val port = raw.substring(portSep + 1).toIntOrNull() ?: return null
            return HostScopeKey(scheme = scheme, host = host, port = port)
        }
    }
}

/**
 * S-09: Injects stored credentials ONLY when the outgoing request's exact (scheme, host, port)
 * matches a stored HostScopeKey. Redirecting a preset URL to a different host never leaks tokens.
 */
class HostScopedAuthInterceptor(
    private val lookupHeader: (HostScopeKey) -> ScopedAuthHeader?,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val scopeKey = OgcUrlBuilder.hostScopeKey(request.url)
        val auth = lookupHeader(scopeKey) ?: return chain.proceed(request)

        val authenticated = request.newBuilder()
            .header(auth.headerName, auth.headerValue)
            .build()
        return chain.proceed(authenticated)
    }
}

/**
 * Pillar 10: Scrubs tokens, API keys, and Authorization headers from diagnostic exports.
 */
object DiagnosticRedactor {
    private val headerSecretRegex = Regex("(?i)(authorization|x-api-key|api[_-]?key|token|secret|bearer)\s*[:=]\s*[^\s,;"'&]+")
    private val querySecretRegex = Regex("(?i)([?&](?:api[_-]?key|key|token|auth|secret|access_token)=)[^&\s]+")

    fun redact(raw: String): String {
        val step1 = headerSecretRegex.replace(raw) { match ->
            "${match.groupValues[1]}: [REDACTED_BY_GEOSWEEP]"
        }
        return querySecretRegex.replace(step1) { match ->
            "${match.groupValues[1]}[REDACTED_BY_GEOSWEEP]"
        }
    }
}
