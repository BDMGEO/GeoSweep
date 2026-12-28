package com.geoauto.app.data.network

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.charset.StandardCharsets
import java.security.InvalidKeyException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Stores one credential per HTTPS origin, encrypted with an Android Keystore AES key.
 *
 * Credential data is kept only as AES-GCM ciphertext in private preferences. Origins must be
 * supplied as bare origins (for example, `https://ogc.example:8443`), without paths or user info.
 * The stored credential is applied only to requests with the same HTTPS scheme, host, and port.
 */
class AndroidKeystoreOgcCredentialProvider internal constructor(
    context: Context,
    private val preferencesName: String,
    private val keyAlias: String
) : OgcCredentialProvider {
    constructor(context: Context) : this(context, PREFERENCES_NAME, KEY_ALIAS)

    private val preferences = context.applicationContext.getSharedPreferences(
        preferencesName,
        Context.MODE_PRIVATE
    )
    private val preferenceKeyCache = HashMap<String, String>()
    private var cachedSecretKey: SecretKey? = null
    private var hasAnyCredentials: Boolean? = null

    /**
     * Replaces the credential for [origin] with a bearer token.
     */
    fun storeBearerToken(origin: String, token: String) {
        require(token.isNotBlank()) { "Bearer token must not be blank" }
        require(token.length <= MAX_CREDENTIAL_LENGTH) { "Bearer token is too long" }
        store(origin, AUTHORIZATION_HEADER, "Bearer $token")
    }

    /**
     * Replaces the credential for [origin] with an API key in [headerName].
     * The default header is `X-API-Key`.
     */
    fun storeApiKey(
        origin: String,
        apiKey: String,
        headerName: String = DEFAULT_API_KEY_HEADER
    ) {
        require(apiKey.isNotBlank()) { "API key must not be blank" }
        require(apiKey.length <= MAX_CREDENTIAL_LENGTH) { "API key is too long" }
        validateHeaderName(headerName)
        store(origin, headerName, apiKey)
    }

    /**
     * Removes the credential for [origin]. Returns true if an entry existed.
     */
    fun removeCredentials(origin: String): Boolean {
        val canonicalOrigin = canonicalizeOrigin(origin)
        synchronized(STORAGE_LOCK) {
            val key = preferenceKey(canonicalOrigin)
            if (!preferences.contains(key)) return false
            check(preferences.edit().remove(key).commit()) {
                "Could not remove OGC credentials"
            }
            hasAnyCredentials = null
            return true
        }
    }

    fun hasCredentials(origin: String): Boolean {
        val canonicalOrigin = canonicalizeOrigin(origin)
        return synchronized(STORAGE_LOCK) {
            preferences.contains(preferenceKey(canonicalOrigin))
        }
    }

    override fun apply(request: Request.Builder, url: HttpUrl) {
        if (url.scheme != HTTPS_SCHEME) return

        synchronized(STORAGE_LOCK) {
            if (hasAnyCredentials == false) return
            val requestOrigin = originOf(url)
            if (!hasExactHttpsOrigin(requestOrigin, url)) return
            val key = preferenceKey(requestOrigin)
            val encrypted = preferences.getString(key, null)
            if (encrypted == null) {
                if (hasAnyCredentials == null) {
                    hasAnyCredentials = preferences.all.keys.any { it.startsWith(PREFERENCE_KEY_PREFIX) }
                }
                return
            }
            hasAnyCredentials = true
            val credential = try {
                decrypt(requestOrigin, encrypted)
            } catch (error: Exception) {
                if (isUnrecoverableKeystoreError(error) || error is IllegalArgumentException) {
                    cachedSecretKey = null
                    hasAnyCredentials = null
                    runCatching { preferences.edit().remove(key).commit() }
                    return
                }
                throw IllegalStateException("Could not read OGC credentials")
            }
            if (!hasExactHttpsOrigin(credential.origin, url)) return
            request.header(credential.headerName, credential.headerValue)
                .tag(com.geoauto.app.networking.CredentialRequestTag::class.java, com.geoauto.app.networking.CredentialRequestTag())
        }
    }

    private fun store(origin: String, headerName: String, headerValue: String) {
        validateHeaderName(headerName)
        require(headerValue.isNotBlank()) { "Credential value must not be blank" }
        require(headerValue.length <= MAX_CREDENTIAL_LENGTH + BEARER_PREFIX_LENGTH) {
            "Credential value is too long"
        }
        validateHeaderValue(headerName, headerValue)
        val canonicalOrigin = canonicalizeOrigin(origin)
        synchronized(STORAGE_LOCK) {
            val encrypted = try {
                try {
                    encrypt(canonicalOrigin, Credential(canonicalOrigin, headerName, headerValue))
                } catch (error: Exception) {
                    if (!isUnrecoverableKeystoreError(error)) throw error
                    deleteKeyAlias()
                    encrypt(canonicalOrigin, Credential(canonicalOrigin, headerName, headerValue))
                }
            } catch (_: Exception) {
                throw IllegalStateException("Could not store OGC credentials")
            }
            check(
                preferences.edit()
                    .putString(preferenceKey(canonicalOrigin), encrypted)
                    .commit()
            ) {
                "Could not store OGC credentials"
            }
            hasAnyCredentials = true
        }
    }

    private fun encrypt(origin: String, credential: Credential): String {
        val plaintext = encode(credential)
        try {
            val record = OgcCredentialAesGcmCodec.encrypt(
                keystoreKey(),
                origin,
                plaintext
            )
            return Base64.encodeToString(record, Base64.NO_WRAP)
        } finally {
            plaintext.fill(0)
        }
    }

    private fun decrypt(origin: String, stored: String): Credential {
        val record = Base64.decode(stored, Base64.NO_WRAP)
        val plaintext = OgcCredentialAesGcmCodec.decrypt(
            keystoreKey(),
            origin,
            record
        )
        return try {
            decode(plaintext)
        } finally {
            plaintext.fill(0)
        }
    }

    private fun keystoreKey(): SecretKey {
        cachedSecretKey?.let { return it }
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
        keyStore.load(null)
        (keyStore.getKey(keyAlias, null) as? SecretKey)?.let {
            cachedSecretKey = it
            return it
        }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(AES_KEY_SIZE_BITS)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey().also { cachedSecretKey = it }
    }

    private fun encode(credential: Credential): ByteArray {
        val output = ByteArrayOutputStream()
        DataOutputStream(output).use { data ->
            data.writeInt(RECORD_VERSION)
            data.writeUTF(credential.origin)
            data.writeUTF(credential.headerName)
            data.writeUTF(credential.headerValue)
        }
        return output.toByteArray()
    }

    private fun decode(plaintext: ByteArray): Credential =
        DataInputStream(ByteArrayInputStream(plaintext)).use { data ->
            require(data.readInt() == RECORD_VERSION)
            val origin = data.readUTF()
            require(canonicalizeOrigin(origin) == origin)
            val headerName = data.readUTF()
            val headerValue = data.readUTF()
            require(data.available() == 0)
            validateHeaderName(headerName)
            require(headerValue.isNotBlank() && headerValue.length <= MAX_STORED_VALUE_LENGTH)
            validateHeaderValue(headerName, headerValue)
            Credential(origin, headerName, headerValue)
        }

    private fun validateHeaderValue(headerName: String, headerValue: String) {
        try {
            Headers.Builder().add(headerName, headerValue)
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("Invalid credential value")
        }
    }

    private fun validateHeaderName(headerName: String) {
        require(headerName.isNotBlank()) { "Credential header name must not be blank" }
        require(headerName.length <= MAX_HEADER_NAME_LENGTH) {
            "Credential header name is too long"
        }
        require(headerName.all { it.code in 33..126 && it !in HEADER_NAME_SEPARATORS }) {
            "Invalid credential header name"
        }
        require(headerName.lowercase() !in FORBIDDEN_HEADERS) {
            "Credential header cannot be used for authentication"
        }
        try {
            Headers.Builder().add(headerName, "credential")
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("Invalid credential header name")
        }
    }

    private fun canonicalizeOrigin(origin: String): String {
        val parsed = origin.toHttpUrl()
        require(
            parsed.scheme == HTTPS_SCHEME &&
                parsed.username.isEmpty() &&
                parsed.password.isEmpty() &&
                parsed.encodedPath == "/" &&
                parsed.query == null &&
                parsed.fragment == null
        ) {
            "Credential origin must be a bare HTTPS origin"
        }
        return originOf(parsed)
    }

    private fun deleteKeyAlias() {
        cachedSecretKey = null
        runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
            keyStore.load(null)
            if (keyStore.containsAlias(keyAlias)) {
                keyStore.deleteEntry(keyAlias)
            }
        }
    }

    private fun preferenceKey(origin: String): String {
        preferenceKeyCache[origin]?.let { return it }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(origin.toByteArray(StandardCharsets.UTF_8))
        val out = CharArray(digest.size * 2)
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            out[i * 2] = HEX_CHARS[v ushr 4]
            out[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        val key = PREFERENCE_KEY_PREFIX + String(out)
        if (preferenceKeyCache.size >= MAX_PREFERENCE_KEY_CACHE) {
            preferenceKeyCache.clear()
        }
        preferenceKeyCache[origin] = key
        return key
    }

    private data class Credential(
        val origin: String,
        val headerName: String,
        val headerValue: String
    )

    companion object {
        private const val PREFERENCES_NAME = "ogc_credentials"
        private const val PREFERENCE_KEY_PREFIX = "credential_"
        private const val KEY_ALIAS = "geoauto_ogc_credentials_aes_gcm"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val HTTPS_SCHEME = "https"
        private const val AES_KEY_SIZE_BITS = 256
        private const val RECORD_VERSION = 1
        private const val MAX_CREDENTIAL_LENGTH = 8_192
        private const val BEARER_PREFIX_LENGTH = 7
        private const val MAX_STORED_VALUE_LENGTH = MAX_CREDENTIAL_LENGTH + BEARER_PREFIX_LENGTH
        private const val MAX_HEADER_NAME_LENGTH = 256
        private const val MAX_PREFERENCE_KEY_CACHE = 64
        private val HEX_CHARS = "0123456789abcdef".toCharArray()
        private const val AUTHORIZATION_HEADER = "Authorization"
        private const val DEFAULT_API_KEY_HEADER = "X-API-Key"
        private const val HEADER_NAME_SEPARATORS = "()<>@,;:\\\"/[]?={} \t"
        private val STORAGE_LOCK = Any()
        private val FORBIDDEN_HEADERS = setOf(
            "connection",
            "content-length",
            "host",
            "keep-alive",
            "proxy-authenticate",
            "proxy-authorization",
            "te",
            "trailer",
            "transfer-encoding",
            "upgrade"
        )
    }
}

/**
 * Returns whether [url] has precisely [origin]'s HTTPS scheme, host, and effective port.
 * Paths and query parameters on the request URL do not affect its origin.
 */
internal fun hasExactHttpsOrigin(origin: String, url: HttpUrl): Boolean {
    val parsedOrigin = origin.toHttpUrlOrNull() ?: return false
    return parsedOrigin.scheme == "https" &&
        parsedOrigin.username.isEmpty() &&
        parsedOrigin.password.isEmpty() &&
        parsedOrigin.encodedPath == "/" &&
        parsedOrigin.query == null &&
        parsedOrigin.fragment == null &&
        url.scheme == "https" &&
        parsedOrigin.host == url.host &&
        parsedOrigin.port == url.port
}

private fun originOf(url: HttpUrl): String =
    url.newBuilder()
        .encodedPath("/")
        .query(null)
        .fragment(null)
        .build()
        .toString()
        .removeSuffix("/")

internal fun isUnrecoverableKeystoreError(error: Throwable): Boolean {
    var current: Throwable? = error
    var depth = 0
    while (current != null && depth < 8) {
        if (current is AEADBadTagException ||
            current is InvalidKeyException ||
            current is KeyPermanentlyInvalidatedException ||
            current is UnrecoverableKeyException
        ) {
            return true
        }
        current = current.cause
        depth++
    }
    return false
}
