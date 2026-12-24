package com.geoauto.app.data.network

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.security.KeyStore

@RunWith(AndroidJUnit4::class)
class AndroidKeystoreOgcCredentialRecoveryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val alias = "geosweep_test_credential_${System.nanoTime()}"
    private val preferencesName = "geosweep_test_credentials_${System.nanoTime()}"
    private val origin = "https://credential-recovery.example.test"

    @After
    fun cleanup() {
        context.getSharedPreferences(preferencesName, 0).edit().clear().commit()
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (store.containsAlias(alias)) store.deleteEntry(alias)
    }

    @Test
    fun missingKeystoreKeyPurgesUnreadableCredentialAndAllowsFreshCredential() {
        val provider = AndroidKeystoreOgcCredentialProvider(context, preferencesName, alias)
        provider.storeBearerToken(origin, "old-secret")
        assertTrue(provider.hasCredentials(origin))

        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias)
        val requestUrl = "$origin/collections/weather".toHttpUrl()
        val request = Request.Builder().url(requestUrl).also {
            provider.apply(it, requestUrl)
        }.build()

        assertNull(request.header("Authorization"))
        assertFalse(provider.hasCredentials(origin))

        provider.storeBearerToken(origin, "replacement-secret")
        val recovered = Request.Builder().url(requestUrl).also {
            provider.apply(it, requestUrl)
        }.build()
        assertTrue(recovered.header("Authorization") == "Bearer replacement-secret")
    }
}
