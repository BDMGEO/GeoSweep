package com.geoauto.app.data.network

import android.content.Context
import android.security.keystore.KeyPermanentlyInvalidatedException
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.geoauto.app.config.OgcMapConfiguration
import com.geoauto.app.config.OgcMapConfigurationCodec
import com.geoauto.app.config.OgcMapConfigurationStore
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType
import com.geoauto.app.offline.VectorStyleLayerType
import com.geoauto.app.security.KeystoreAesGcmBox
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.security.InvalidKeyException
import java.security.KeyStoreException
import java.security.MessageDigest
import java.security.UnrecoverableKeyException
import java.util.Base64
import javax.crypto.AEADBadTagException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class SecurityAndConfigStoreBehaviorTest {

    private val app get() = RuntimeEnvironment.getApplication()

    private fun prefKeyForOrigin(origin: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(origin.toByteArray(StandardCharsets.UTF_8))
        return "credential_" + digest.joinToString("") { "%02x".format(it) }
    }

    @Test
    fun keystoreAesGcmBox_validatesRecordSizeCauseDepthAndUnrecoverableErrors() {
        // Short record rejected before touching AndroidKeyStore
        assertThrows(IllegalArgumentException::class.java) {
            KeystoreAesGcmBox.decrypt("test_alias", ByteArray(0))
        }
        assertThrows(IllegalArgumentException::class.java) {
            KeystoreAesGcmBox.decrypt("test_alias", ByteArray(28))
        }

        // Unrecoverable error recognition with and without IllegalArgumentException
        assertTrue(KeystoreAesGcmBox.isUnrecoverableError(IllegalArgumentException("bad base64"), includeIllegalArgument = true))
        assertFalse(KeystoreAesGcmBox.isUnrecoverableError(IllegalArgumentException("bad base64"), includeIllegalArgument = false))
        assertTrue(KeystoreAesGcmBox.isUnrecoverableError(AEADBadTagException("tampered")))
        assertTrue(KeystoreAesGcmBox.isUnrecoverableError(InvalidKeyException("invalid")))
        assertTrue(KeystoreAesGcmBox.isUnrecoverableError(KeyStoreException("missing")))
        assertTrue(KeystoreAesGcmBox.isUnrecoverableError(UnrecoverableKeyException("wiped")))
        assertTrue(KeystoreAesGcmBox.isUnrecoverableError(KeyPermanentlyInvalidatedException()))
        assertFalse(KeystoreAesGcmBox.isUnrecoverableError(IOException("transient")))

        // Depth limit (MAX_CAUSE_DEPTH = 8): depth 7 detected, depth 9 ignored
        var depth7: Throwable = KeyStoreException("root")
        repeat(7) { depth7 = RuntimeException("wrap", depth7) }
        assertTrue(KeystoreAesGcmBox.isUnrecoverableError(depth7))

        var depth9: Throwable = KeyStoreException("deep")
        repeat(9) { depth9 = RuntimeException("wrap", depth9) }
        assertFalse(KeystoreAesGcmBox.isUnrecoverableError(depth9))

        // On JVM Robolectric without AndroidKeyStore provider, encrypt/getOrCreateKey fail honestly
        // with KeyStoreException and deleteKeyAlias swallows safely.
        assertThrows(KeyStoreException::class.java) {
            KeystoreAesGcmBox.encrypt("test_alias", "hello".encodeToByteArray())
        }
        assertThrows(KeyStoreException::class.java) {
            KeystoreAesGcmBox.decrypt("test_alias", ByteArray(40))
        }
        KeystoreAesGcmBox.deleteKeyAlias("test_alias")
    }

    @Test
    fun credentialProvider_validatesInputsOriginScopingAndRejectsNonHardwareStoreWithoutLeakingSecrets() {
        val prefsName = "ogc_cred_test_validation"
        app.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
        val provider = AndroidKeystoreOgcCredentialProvider(app, prefsName, "test_key_alias")

        // Bearer token input validation
        assertThrows(IllegalArgumentException::class.java) {
            provider.storeBearerToken("https://ogc.example", "   ")
        }
        assertThrows(IllegalArgumentException::class.java) {
            provider.storeBearerToken("https://ogc.example", "a".repeat(8_193))
        }
        assertThrows(IllegalArgumentException::class.java) {
            provider.storeBearerToken("https://ogc.example", "bad\r\nX-Injected: 1")
        }

        // API key & header name validation
        assertThrows(IllegalArgumentException::class.java) {
            provider.storeApiKey("https://ogc.example", "")
        }
        assertThrows(IllegalArgumentException::class.java) {
            provider.storeApiKey("https://ogc.example", "a".repeat(8_193))
        }
        assertThrows(IllegalArgumentException::class.java) {
            provider.storeApiKey("https://ogc.example", "key", headerName = " ")
        }
        assertThrows(IllegalArgumentException::class.java) {
            provider.storeApiKey("https://ogc.example", "key", headerName = "X-" + "a".repeat(260))
        }
        assertThrows(IllegalArgumentException::class.java) {
            provider.storeApiKey("https://ogc.example", "key", headerName = "Bad Header")
        }
        for (forbidden in listOf("Host", "Connection", "Content-Length", "Proxy-Authorization", "Upgrade")) {
            assertThrows(IllegalArgumentException::class.java) {
                provider.storeApiKey("https://ogc.example", "key", headerName = forbidden)
            }
        }

        // Origin canonicalization rejects http, path, userinfo, query, fragment
        for (badOrigin in listOf(
            "http://ogc.example",
            "https://ogc.example/tiles",
            "https://user:pass@ogc.example",
            "https://ogc.example?a=1",
            "https://ogc.example#frag",
        )) {
            assertThrows(IllegalArgumentException::class.java) {
                provider.hasCredentials(badOrigin)
            }
            assertThrows(IllegalArgumentException::class.java) {
                provider.removeCredentials(badOrigin)
            }
        }

        // Valid input on JVM without AndroidKeyStore wraps keystore failure without leaking the secret
        val secretToken = "super-secret-bearer-token-xyz"
        val storeEx = assertThrows(IllegalStateException::class.java) {
            provider.storeBearerToken("https://ogc.example", secretToken)
        }
        assertEquals("Could not store OGC credentials", storeEx.message)
        assertFalse(storeEx.message.orEmpty().contains(secretToken))

        val apiKeyEx = assertThrows(IllegalStateException::class.java) {
            provider.storeApiKey("https://ogc.example", "secret-api-key-999", "X-Custom-Key")
        }
        assertEquals("Could not store OGC credentials", apiKeyEx.message)
        assertFalse(apiKeyEx.message.orEmpty().contains("secret-api-key-999"))
    }

    @Test
    fun credentialProvider_originIsolationRemovalCacheEvictionAndCorruptEntryPurge() {
        val prefsName = "ogc_cred_test_isolation"
        val prefs = app.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val provider = AndroidKeystoreOgcCredentialProvider(app, prefsName, "test_key_alias")

        // Exercise preferenceKeyCache overflow (> 64 distinct origins)
        for (i in 0..70) {
            assertFalse(provider.hasCredentials("https://origin-$i.example.org"))
        }

        // Plant encrypted-slot entries for two distinct origins (port 443 vs 8443)
        val originA = "https://alpha.example.org"
        val originB = "https://alpha.example.org:8443"
        prefs.edit()
            .putString(prefKeyForOrigin(originA), "!!!malformed-base64!!!")
            .putString(prefKeyForOrigin(originB), Base64.getEncoder().encodeToString(ByteArray(40)))
            .commit()

        assertTrue(provider.hasCredentials("https://alpha.example.org:443")) // canonicalized to originA
        assertTrue(provider.hasCredentials(originB))
        assertFalse(provider.hasCredentials("https://beta.example.org"))

        // Non-HTTPS request URL is ignored without touching stored credentials
        val httpReq = Request.Builder().url("http://alpha.example.org/tiles")
        provider.apply(httpReq, "http://alpha.example.org/tiles".toHttpUrl())
        assertNull(httpReq.build().header("Authorization"))
        assertTrue(provider.hasCredentials(originA))

        // HTTPS apply on malformed Base64 entry purges the corrupt record and does not crash
        val httpsReqA = Request.Builder().url("https://alpha.example.org/collections/radar")
        provider.apply(httpsReqA, "https://alpha.example.org/collections/radar".toHttpUrl())
        assertNull(httpsReqA.build().header("Authorization"))
        assertFalse(provider.hasCredentials(originA))

        // HTTPS apply on unreadable keystore ciphertext purges the unreadable record cleanly
        val httpsReqB = Request.Builder().url("https://alpha.example.org:8443/collections/radar")
        provider.apply(httpsReqB, "https://alpha.example.org:8443/collections/radar".toHttpUrl())
        assertFalse(provider.hasCredentials(originB))

        // removeCredentials returns true when present, false when absent
        prefs.edit().putString(prefKeyForOrigin(originA), "placeholder").commit()
        assertTrue(provider.removeCredentials(originA))
        assertFalse(provider.removeCredentials(originA))

        // hasExactHttpsOrigin rejects malformed origin strings
        assertFalse(hasExactHttpsOrigin("not a url", "https://alpha.example.org/".toHttpUrl()))
        assertTrue(isUnrecoverableKeystoreError(KeyStoreException("missing")))
        assertTrue(isUnrecoverableKeystoreError(KeyPermanentlyInvalidatedException()))
    }

    @Test
    fun ogcMapConfigurationStore_recoversFromCorruptDataAndValidatesBeforeKeystore() = runBlocking {
        val tempDir = Files.createTempDirectory("ogc_map_config_store").toFile()
        try {
            val dataStore = PreferenceDataStoreFactory.create(
                produceFile = { File(tempDir, "ogc_cfg.preferences_pb") },
            )
            val store = OgcMapConfigurationStore(dataStore, "test_cfg_alias")
            val encKey = stringPreferencesKey("encrypted_configuration")

            // Empty store returns null
            assertNull(store.load())

            // Corrupt Base64 payload is purged cleanly on load()
            dataStore.edit { it[encKey] = "%%%invalid-base64%%%" }
            assertNull(store.load())
            assertNull(dataStore.data.first()[encKey])

            // Valid Base64 of truncated ciphertext (<= 28 bytes) is purged cleanly on load()
            dataStore.edit { it[encKey] = Base64.getEncoder().encodeToString(ByteArray(12)) }
            assertNull(store.load())
            assertNull(dataStore.data.first()[encKey])

            // Valid Base64 of 40-byte ciphertext with unavailable AndroidKeyStore -> KeyStoreException -> purged cleanly
            dataStore.edit { it[encKey] = Base64.getEncoder().encodeToString(ByteArray(40)) }
            assertNull(store.load())
            assertNull(dataStore.data.first()[encKey])

            // Invalid configuration rejected before touching Keystore or DataStore
            val inlineSecretLayer = MapLayerConfig(
                id = "secret",
                name = "Secret",
                urlTemplate = "https://tiles.example.org/{z}/{y}/{x}.png?api_key=leak",
                type = MapLayerType.RASTER,
                cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
                enabled = true,
            )
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking {
                    store.save(OgcMapConfiguration("https://ogc.example.org", listOf(inlineSecretLayer)))
                }
            }

            // Valid configuration fails honestly with KeyStoreException on JVM and leaves DataStore untouched
            val validConfig = OgcMapConfiguration(
                endpoint = "https://ogc.example.org/api",
                layers = listOf(
                    MapLayerConfig(
                        id = "radar",
                        name = "Radar",
                        urlTemplate = "https://ogc.example.org/tiles/{z}/{y}/{x}.png",
                        type = MapLayerType.RASTER,
                        cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
                        minZoom = 2.0,
                        maxZoom = 14.0,
                        opacity = 0.75f,
                        enabled = true,
                    ),
                    MapLayerConfig(
                        id = "roads",
                        name = "Roads",
                        urlTemplate = "https://ogc.example.org/vec/{z}/{y}/{x}.pbf",
                        type = MapLayerType.VECTOR,
                        sourceLayer = "transportation",
                        cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
                        opacity = 1.0f,
                        enabled = false,
                        vectorStyleLayerType = VectorStyleLayerType.LINE,
                    ),
                ),
            )
            assertThrows(KeyStoreException::class.java) {
                runBlocking { store.save(validConfig) }
            }
            assertNull(dataStore.data.first()[encKey])

            // Codec round-trip & strict validation
            val encoded = OgcMapConfigurationCodec.encode(validConfig)
            assertEquals(validConfig, OgcMapConfigurationCodec.decode(encoded))
            assertThrows(IllegalArgumentException::class.java) {
                OgcMapConfigurationCodec.decode("""{"version":2,"endpoint":"https://ogc.example.org","layers":[]}""")
            }
            assertThrows(IllegalArgumentException::class.java) {
                OgcMapConfigurationCodec.encode(OgcMapConfiguration("ftp://ogc.example.org", emptyList()))
            }

            store.clear()
            assertNull(dataStore.data.first()[encKey])
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
