package com.geoauto.app.data.network

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import com.geoauto.app.networking.CredentialRequestTag
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.nio.charset.StandardCharsets
import java.security.Key
import java.security.KeyStoreSpi
import java.security.MessageDigest
import java.security.Provider
import java.security.SecureRandom
import java.security.Security
import java.security.UnrecoverableKeyException
import java.security.cert.Certificate
import java.security.spec.AlgorithmParameterSpec
import java.util.Base64
import java.util.Collections
import java.util.Date
import java.util.Enumeration
import javax.crypto.KeyGenerator
import javax.crypto.KeyGeneratorSpi
import javax.crypto.SecretKey

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class AndroidKeystoreOgcCredentialProviderCoverageTest {

    private val app get() = RuntimeEnvironment.getApplication()

    @Before
    fun installFakeAndroidKeyStore() {
        Security.removeProvider(ANDROID_KEYSTORE_PROVIDER)
        FakeKeyStoreState.reset()
        Security.addProvider(FakeAndroidKeyStoreProvider())
    }

    @After
    fun removeFakeAndroidKeyStore() {
        Security.removeProvider(ANDROID_KEYSTORE_PROVIDER)
        FakeKeyStoreState.reset()
        app.getSharedPreferences(PREFS_MAIN, Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences(PREFS_RECOVERY, Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences(PREFS_DECODE, Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences(PREFS_COMMIT_FAIL, Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("ogc_credentials", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun storeBearerTokenAndApiKey_roundTripApplyHeaderTagAndReuseCachedAndPersistedKey() {
        app.getSharedPreferences(PREFS_MAIN, Context.MODE_PRIVATE).edit().clear().commit()
        val provider1 = AndroidKeystoreOgcCredentialProvider(app, PREFS_MAIN, ALIAS_MAIN)

        // Generates a new key in AndroidKeyStore and caches it
        provider1.storeBearerToken("https://ogc.example", "token-123")
        assertTrue(provider1.hasCredentials("https://ogc.example:443"))

        // Subsequent store & apply reuse cachedSecretKey
        provider1.storeApiKey("https://api.example:8443", "api-key-456")
        provider1.storeApiKey("https://custom.example", "custom-789", "X-Custom-Auth")

        val bearerReq = Request.Builder().url("https://ogc.example/collections/radar?f=json")
        provider1.apply(bearerReq, "https://ogc.example/collections/radar?f=json".toHttpUrl())
        val builtBearer = bearerReq.build()
        assertEquals("Bearer token-123", builtBearer.header("Authorization"))
        assertNotNull(builtBearer.tag(CredentialRequestTag::class.java))

        // New provider instance loads the existing key from KeyStore instead of regenerating
        val provider2 = AndroidKeystoreOgcCredentialProvider(app, PREFS_MAIN, ALIAS_MAIN)

        val apiKeyReq = Request.Builder().url("https://api.example:8443/tiles/0/0/0.png")
        provider2.apply(apiKeyReq, "https://api.example:8443/tiles/0/0/0.png".toHttpUrl())
        val builtApiKey = apiKeyReq.build()
        assertEquals("api-key-456", builtApiKey.header("X-API-Key"))
        assertNotNull(builtApiKey.tag(CredentialRequestTag::class.java))

        val customReq = Request.Builder().url("https://custom.example/edr")
        provider2.apply(customReq, "https://custom.example/edr".toHttpUrl())
        val builtCustom = customReq.build()
        assertEquals("custom-789", builtCustom.header("X-Custom-Auth"))
        assertNotNull(builtCustom.tag(CredentialRequestTag::class.java))

        assertTrue(provider2.removeCredentials("https://ogc.example"))
        assertFalse(provider2.hasCredentials("https://ogc.example"))

        // Exercise default public constructor as well
        val defaultProvider = AndroidKeystoreOgcCredentialProvider(app)
        defaultProvider.storeBearerToken("https://default.example", "default-token")
        assertTrue(defaultProvider.hasCredentials("https://default.example"))
        assertTrue(defaultProvider.removeCredentials("https://default.example"))
    }

    @Test
    fun store_recoversFromUnrecoverableKeystoreErrorByDeletingAliasAndRetrying() {
        app.getSharedPreferences(PREFS_RECOVERY, Context.MODE_PRIVATE).edit().clear().commit()
        val initialProvider = AndroidKeystoreOgcCredentialProvider(app, PREFS_RECOVERY, ALIAS_RECOVERY)
        initialProvider.storeBearerToken("https://seed.example", "seed-token")
        assertTrue(FakeKeyStoreState.keys.containsKey(ALIAS_RECOVERY))

        val recoveringProvider = AndroidKeystoreOgcCredentialProvider(app, PREFS_RECOVERY, ALIAS_RECOVERY)
        FakeKeyStoreState.getKeyThrowables.addLast(UnrecoverableKeyException("key wiped"))

        recoveringProvider.storeBearerToken("https://recover.example", "recovered-token")

        val req = Request.Builder().url("https://recover.example/items")
        recoveringProvider.apply(req, "https://recover.example/items".toHttpUrl())
        val built = req.build()
        assertEquals("Bearer recovered-token", built.header("Authorization"))
        assertNotNull(built.tag(CredentialRequestTag::class.java))
    }

    @Test
    fun apply_throwsOnTransientKeystoreErrorAndPurgesTamperedOrMismatchedDecodedPayloads() {
        val prefs = app.getSharedPreferences(PREFS_DECODE, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val origin = "https://alpha.example"
        val originUrl = "https://alpha.example/collections/radar".toHttpUrl()
        val prefKey = prefKeyForOrigin(origin)

        val writerProvider = AndroidKeystoreOgcCredentialProvider(app, PREFS_DECODE, ALIAS_DECODE)
        writerProvider.storeBearerToken(origin, "valid-token")
        val key = FakeKeyStoreState.keys.getValue(ALIAS_DECODE)

        // Non-unrecoverable, non-IllegalArgumentException failure during decrypt throws IllegalStateException
        val transientReader = AndroidKeystoreOgcCredentialProvider(app, PREFS_DECODE, ALIAS_DECODE)
        FakeKeyStoreState.getKeyThrowables.addLast(IllegalStateException("transient keystore lock"))
        val readError = assertThrows(IllegalStateException::class.java) {
            transientReader.apply(Request.Builder().url(originUrl), originUrl)
        }
        assertEquals("Could not read OGC credentials", readError.message)
        assertTrue(transientReader.hasCredentials(origin))

        // Payload whose decoded origin differs from the request URL is ignored without attaching credentials
        prefs.edit().putString(
            prefKey,
            encryptPayload(key, origin) { out ->
                out.writeInt(1)
                out.writeUTF("https://other.example")
                out.writeUTF("Authorization")
                out.writeUTF("Bearer leaked-token")
            }
        ).commit()
        val mismatchReq = Request.Builder().url(originUrl)
        writerProvider.apply(mismatchReq, originUrl)
        val builtMismatch = mismatchReq.build()
        assertNull(builtMismatch.header("Authorization"))
        assertNull(builtMismatch.tag(CredentialRequestTag::class.java))

        // Invalid decoded payloads trigger IllegalArgumentException in decode() and are purged cleanly
        val invalidPayloads = listOf<(DataOutputStream) -> Unit>(
            // Unsupported record version
            { out ->
                out.writeInt(2)
                out.writeUTF(origin)
                out.writeUTF("Authorization")
                out.writeUTF("Bearer token")
            },
            // Non-canonical origin inside payload (explicit :443)
            { out ->
                out.writeInt(1)
                out.writeUTF("https://alpha.example:443")
                out.writeUTF("Authorization")
                out.writeUTF("Bearer token")
            },
            // Trailing unread bytes
            { out ->
                out.writeInt(1)
                out.writeUTF(origin)
                out.writeUTF("Authorization")
                out.writeUTF("Bearer token")
                out.writeByte(0x7f)
            },
            // Invalid header name
            { out ->
                out.writeInt(1)
                out.writeUTF(origin)
                out.writeUTF("Bad Header")
                out.writeUTF("token")
            },
            // Blank header value
            { out ->
                out.writeInt(1)
                out.writeUTF(origin)
                out.writeUTF("X-API-Key")
                out.writeUTF("   ")
            },
            // Overlong header value (> 8192 + 7)
            { out ->
                out.writeInt(1)
                out.writeUTF(origin)
                out.writeUTF("X-API-Key")
                out.writeUTF("a".repeat(8_200))
            },
            // Invalid header value characters
            { out ->
                out.writeInt(1)
                out.writeUTF(origin)
                out.writeUTF("X-API-Key")
                out.writeUTF("bad\nvalue")
            },
        )

        for (writer in invalidPayloads) {
            prefs.edit().putString(prefKey, encryptPayload(key, origin, writer)).commit()
            val req = Request.Builder().url(originUrl)
            writerProvider.apply(req, originUrl)
            assertNull(req.build().header("Authorization"))
            assertNull(req.build().header("X-API-Key"))
            assertFalse(writerProvider.hasCredentials(origin))
        }
    }

    @Test
    fun storeAndRemove_throwIllegalStateExceptionWhenSharedPreferencesCommitReturnsFalse() {
        val basePrefs = app.getSharedPreferences(PREFS_COMMIT_FAIL, Context.MODE_PRIVATE)
        basePrefs.edit().clear().commit()
        val failingContext = contextWithCommitReturningFalse(app)
        val provider = AndroidKeystoreOgcCredentialProvider(
            failingContext,
            PREFS_COMMIT_FAIL,
            ALIAS_COMMIT_FAIL,
        )

        val storeEx = assertThrows(IllegalStateException::class.java) {
            provider.storeBearerToken("https://ogc.example", "token-123")
        }
        assertEquals("Could not store OGC credentials", storeEx.message)

        basePrefs.edit().putString(prefKeyForOrigin("https://ogc.example"), "placeholder").commit()
        val removeEx = assertThrows(IllegalStateException::class.java) {
            provider.removeCredentials("https://ogc.example")
        }
        assertEquals("Could not remove OGC credentials", removeEx.message)
    }

    @Test
    fun privateStore_rejectsBlankAndOverlongHeaderValueDirectly() {
        val provider = AndroidKeystoreOgcCredentialProvider(app, PREFS_MAIN, ALIAS_MAIN)
        val storeMethod = AndroidKeystoreOgcCredentialProvider::class.java.getDeclaredMethod(
            "store",
            String::class.java,
            String::class.java,
            String::class.java,
        ).apply { isAccessible = true }

        val blankTarget = assertThrows(InvocationTargetException::class.java) {
            storeMethod.invoke(provider, "https://ogc.example", "X-API-Key", "   ")
        }
        assertTrue(blankTarget.cause is IllegalArgumentException)
        assertEquals("Credential value must not be blank", blankTarget.cause?.message)

        val overlongTarget = assertThrows(InvocationTargetException::class.java) {
            storeMethod.invoke(provider, "https://ogc.example", "X-API-Key", "a".repeat(8_200))
        }
        assertTrue(overlongTarget.cause is IllegalArgumentException)
        assertEquals("Credential value is too long", overlongTarget.cause?.message)
    }

    private fun encryptPayload(
        key: SecretKey,
        aadOrigin: String,
        writeBody: (DataOutputStream) -> Unit,
    ): String {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use(writeBody)
        val record = OgcCredentialAesGcmCodec.encrypt(key, aadOrigin, out.toByteArray())
        return Base64.getEncoder().encodeToString(record)
    }

    private fun prefKeyForOrigin(origin: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(origin.toByteArray(StandardCharsets.UTF_8))
        return "credential_" + digest.joinToString("") { "%02x".format(it) }
    }

    private fun contextWithCommitReturningFalse(base: Context): Context {
        return object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this

            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
                val delegate = base.getSharedPreferences(name, mode)
                return Proxy.newProxyInstance(
                    SharedPreferences::class.java.classLoader,
                    arrayOf(SharedPreferences::class.java),
                ) { _, method, args ->
                    if (method.name == "edit") {
                        wrapEditorCommitFalse(delegate.edit())
                    } else if (args == null) {
                        method.invoke(delegate)
                    } else {
                        method.invoke(delegate, *args)
                    }
                } as SharedPreferences
            }
        }
    }

    private fun wrapEditorCommitFalse(realEditor: SharedPreferences.Editor): SharedPreferences.Editor {
        lateinit var proxy: SharedPreferences.Editor
        proxy = Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java),
        ) { _, method, args ->
            if (method.name == "commit") {
                false
            } else {
                val result = if (args == null) {
                    method.invoke(realEditor)
                } else {
                    method.invoke(realEditor, *args)
                }
                if (result === realEditor) proxy else result
            }
        } as SharedPreferences.Editor
        return proxy
    }

    private object FakeKeyStoreState {
        val keys = HashMap<String, SecretKey>()
        val getKeyThrowables = ArrayDeque<Throwable>()

        fun reset() {
            keys.clear()
            getKeyThrowables.clear()
        }
    }

    private class FakeAndroidKeyStoreProvider : Provider(
        ANDROID_KEYSTORE_PROVIDER,
        1.0,
        "Test AndroidKeyStore provider",
    ) {
        init {
            putService(
                Service(
                    this,
                    "KeyStore",
                    ANDROID_KEYSTORE_PROVIDER,
                    FakeKeyStoreSpi::class.java.name,
                    null,
                    null,
                )
            )
            putService(
                Service(
                    this,
                    "KeyGenerator",
                    "AES",
                    FakeKeyGeneratorSpi::class.java.name,
                    null,
                    null,
                )
            )
        }
    }

    class FakeKeyStoreSpi : KeyStoreSpi() {
        override fun engineGetKey(alias: String, password: CharArray?): Key? {
            if (FakeKeyStoreState.getKeyThrowables.isNotEmpty()) {
                throw FakeKeyStoreState.getKeyThrowables.removeFirst()
            }
            return FakeKeyStoreState.keys[alias]
        }

        override fun engineGetCertificateChain(alias: String?): Array<Certificate>? = null

        override fun engineGetCertificate(alias: String?): Certificate? = null

        override fun engineGetCreationDate(alias: String?): Date? = null

        override fun engineSetKeyEntry(
            alias: String,
            key: Key,
            password: CharArray?,
            chain: Array<out Certificate>?,
        ) {
            FakeKeyStoreState.keys[alias] = key as SecretKey
        }

        override fun engineSetKeyEntry(
            alias: String,
            key: ByteArray,
            chain: Array<out Certificate>?,
        ) = Unit

        override fun engineSetCertificateEntry(alias: String, cert: Certificate) = Unit

        override fun engineDeleteEntry(alias: String) {
            FakeKeyStoreState.keys.remove(alias)
        }

        override fun engineAliases(): Enumeration<String> =
            Collections.enumeration(FakeKeyStoreState.keys.keys.toList())

        override fun engineContainsAlias(alias: String): Boolean =
            FakeKeyStoreState.keys.containsKey(alias)

        override fun engineSize(): Int = FakeKeyStoreState.keys.size

        override fun engineIsKeyEntry(alias: String): Boolean =
            FakeKeyStoreState.keys.containsKey(alias)

        override fun engineIsCertificateEntry(alias: String): Boolean = false

        override fun engineGetCertificateAlias(cert: Certificate?): String? = null

        override fun engineStore(stream: OutputStream?, password: CharArray?) = Unit

        override fun engineLoad(stream: InputStream?, password: CharArray?) = Unit
    }

    class FakeKeyGeneratorSpi : KeyGeneratorSpi() {
        private var alias: String = "default_alias"
        private var keySize: Int = 256

        override fun engineInit(random: SecureRandom?) = Unit

        override fun engineInit(params: AlgorithmParameterSpec?, random: SecureRandom?) {
            val spec = params as? KeyGenParameterSpec
            if (spec != null) {
                alias = spec.keystoreAlias
                keySize = spec.keySize
            }
        }

        override fun engineInit(keysize: Int, random: SecureRandom?) {
            this.keySize = keysize
        }

        override fun engineGenerateKey(): SecretKey {
            val backingProvider = Security.getProviders()
                .first { it.name != ANDROID_KEYSTORE_PROVIDER && it.getService("KeyGenerator", "AES") != null }
            val generator = KeyGenerator.getInstance("AES", backingProvider)
            generator.init(keySize)
            return generator.generateKey().also { FakeKeyStoreState.keys[alias] = it }
        }
    }

    private companion object {
        private const val ANDROID_KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val PREFS_MAIN = "ogc_cred_cov_main"
        private const val PREFS_RECOVERY = "ogc_cred_cov_recovery"
        private const val PREFS_DECODE = "ogc_cred_cov_decode"
        private const val PREFS_COMMIT_FAIL = "ogc_cred_cov_commit_fail"
        private const val ALIAS_MAIN = "cov_alias_main"
        private const val ALIAS_RECOVERY = "cov_alias_recovery"
        private const val ALIAS_DECODE = "cov_alias_decode"
        private const val ALIAS_COMMIT_FAIL = "cov_alias_commit_fail"
    }
}
