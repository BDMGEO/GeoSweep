package com.geoauto.app.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.security.InvalidKeyException
import java.security.Key
import java.security.KeyStoreException
import java.security.KeyStoreSpi
import java.security.Provider
import java.security.SecureRandom
import java.security.Security
import java.security.UnrecoverableKeyException
import java.security.cert.Certificate
import java.security.spec.AlgorithmParameterSpec
import java.util.Collections
import java.util.Date
import java.util.Enumeration
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator
import javax.crypto.KeyGeneratorSpi
import javax.crypto.SecretKey

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class KeystoreAesGcmBoxCoverageTest {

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
    }

    @Test
    fun encryptAndDecrypt_generatesKeyOnFirstUseAndRoundTripsPlaintext() {
        val plaintext = "geosweep-secret-payload".toByteArray(StandardCharsets.UTF_8)

        val record1 = KeystoreAesGcmBox.encrypt(ALIAS_PRIMARY, plaintext)
        val record2 = KeystoreAesGcmBox.encrypt(ALIAS_PRIMARY, plaintext)

        assertTrue(FakeKeyStoreState.keys.containsKey(ALIAS_PRIMARY))
        assertEquals(12 + plaintext.size + 16, record1.size)
        assertFalse(record1.contentEquals(record2))
        assertArrayEquals(plaintext, KeystoreAesGcmBox.decrypt(ALIAS_PRIMARY, record1))
        assertArrayEquals(plaintext, KeystoreAesGcmBox.decrypt(ALIAS_PRIMARY, record2))
    }

    @Test
    fun getOrCreateKey_reusesExistingKeyAndCreates256BitAesKeyWhenAbsent() {
        assertFalse(FakeKeyStoreState.keys.containsKey(ALIAS_PRIMARY))

        val created = KeystoreAesGcmBox.getOrCreateKey(ALIAS_PRIMARY)
        val reused = KeystoreAesGcmBox.getOrCreateKey(ALIAS_PRIMARY)

        assertSame(created, reused)
        assertEquals("AES", created.algorithm)
        assertEquals(32, created.encoded.size)
    }

    @Test
    fun decrypt_rejectsShortRecordsAndTamperedCiphertext() {
        assertThrows(IllegalArgumentException::class.java) {
            KeystoreAesGcmBox.decrypt(ALIAS_PRIMARY, ByteArray(28))
        }

        val plaintext = "tamper-check".toByteArray(StandardCharsets.UTF_8)
        val record = KeystoreAesGcmBox.encrypt(ALIAS_PRIMARY, plaintext)
        record[record.lastIndex] = (record.last().toInt() xor 0xFF).toByte()

        assertThrows(AEADBadTagException::class.java) {
            KeystoreAesGcmBox.decrypt(ALIAS_PRIMARY, record)
        }
    }

    @Test
    fun deleteKeyAlias_removesExistingAliasAndIgnoresMissingOrUnavailableStore() {
        val firstKey = KeystoreAesGcmBox.getOrCreateKey(ALIAS_DELETE)
        assertTrue(FakeKeyStoreState.keys.containsKey(ALIAS_DELETE))

        KeystoreAesGcmBox.deleteKeyAlias(ALIAS_DELETE)
        assertFalse(FakeKeyStoreState.keys.containsKey(ALIAS_DELETE))

        // Deleting a non-existent alias is a no-op
        KeystoreAesGcmBox.deleteKeyAlias(ALIAS_DELETE)

        val regeneratedKey = KeystoreAesGcmBox.getOrCreateKey(ALIAS_DELETE)
        assertNotSame(firstKey, regeneratedKey)
        assertNotEquals(firstKey.encoded.toList(), regeneratedKey.encoded.toList())

        // Missing provider is swallowed by runCatching
        Security.removeProvider(ANDROID_KEYSTORE_PROVIDER)
        KeystoreAesGcmBox.deleteKeyAlias(ALIAS_DELETE)
    }

    @Test
    fun isUnrecoverableError_matchesSupportedTypesRespectsFlagsAndDepthLimit() {
        assertTrue(KeystoreAesGcmBox.isUnrecoverableError(IllegalArgumentException("bad")))
        assertFalse(
            KeystoreAesGcmBox.isUnrecoverableError(
                IllegalArgumentException("bad"),
                includeIllegalArgument = false,
            ),
        )
        assertTrue(KeystoreAesGcmBox.isUnrecoverableError(AEADBadTagException("tag")))
        assertTrue(KeystoreAesGcmBox.isUnrecoverableError(InvalidKeyException("key")))
        assertTrue(KeystoreAesGcmBox.isUnrecoverableError(KeyStoreException("store")))
        assertTrue(KeystoreAesGcmBox.isUnrecoverableError(UnrecoverableKeyException("unrecoverable")))
        assertTrue(KeystoreAesGcmBox.isUnrecoverableError(KeyPermanentlyInvalidatedException()))

        val shallowWrapped = RuntimeException(IllegalStateException(UnrecoverableKeyException("nested")))
        assertTrue(KeystoreAesGcmBox.isUnrecoverableError(shallowWrapped))

        var deepWrapped: Throwable = UnrecoverableKeyException("too-deep")
        repeat(8) {
            deepWrapped = RuntimeException("layer-$it", deepWrapped)
        }
        assertFalse(KeystoreAesGcmBox.isUnrecoverableError(deepWrapped))
        assertFalse(KeystoreAesGcmBox.isUnrecoverableError(IllegalStateException("transient")))
    }

    private object FakeKeyStoreState {
        val keys = HashMap<String, SecretKey>()

        fun reset() {
            keys.clear()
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
                ),
            )
            putService(
                Service(
                    this,
                    "KeyGenerator",
                    "AES",
                    FakeKeyGeneratorSpi::class.java.name,
                    null,
                    null,
                ),
            )
        }
    }

    class FakeKeyStoreSpi : KeyStoreSpi() {
        override fun engineGetKey(alias: String, password: CharArray?): Key? =
            FakeKeyStoreState.keys[alias]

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
        private const val ALIAS_PRIMARY = "box_cov_primary"
        private const val ALIAS_DELETE = "box_cov_delete"
    }
}
