package com.geoauto.app.config

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.security.KeyStore

@RunWith(AndroidJUnit4::class)
class OgcMapConfigurationStoreRecoveryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val nonce = System.nanoTime().toString()
    private val storageName = "geosweep_test_config_$nonce"
    private val alias = "geosweep_test_config_key_$nonce"

    private val job = SupervisorJob()

    @After
    fun cleanup() {
        runBlocking { job.cancelAndJoin() }
        context.preferencesDataStoreFile(storageName).delete()
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (store.containsAlias(alias)) store.deleteEntry(alias)
    }

    @Test
    fun missingKeystoreKeyClearsUnreadableConfigAndAllowsFreshSave() = runBlocking<Unit> {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(Dispatchers.IO + job),
            produceFile = { context.preferencesDataStoreFile(storageName) }
        )
        val store = OgcMapConfigurationStore(dataStore, alias)
        val oldConfig = OgcMapConfiguration("https://old.example.test/ogc", emptyList())
        store.save(oldConfig)

        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias)
        assertNull(store.load())

        val replacement = OgcMapConfiguration("https://new.example.test/ogc", emptyList())
        store.save(replacement)
        assertEquals(replacement, store.load())
    }
}
