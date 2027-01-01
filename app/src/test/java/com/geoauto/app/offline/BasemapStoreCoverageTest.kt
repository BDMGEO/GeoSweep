package com.geoauto.app.offline

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.core.content.edit
import com.geoauto.app.data.DefaultEndpoints
import com.geoauto.app.networking.NetworkTransport
import com.geoauto.app.networking.SharedOkHttpFactory
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class BasemapStoreCoverageTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var baseApp: Application
    private lateinit var noBackupDir: File

    @Before
    fun setUp() {
        baseApp = RuntimeEnvironment.getApplication()
        noBackupDir = tempFolder.newFolder("noBackupFiles")
        clearSelectionPrefs()
    }

    @After
    fun tearDown() {
        clearSelectionPrefs()
    }

    private fun clearSelectionPrefs() {
        baseApp.getSharedPreferences("basemap_selection", Context.MODE_PRIVATE)
            .edit(commit = true) { clear() }
    }

    private fun createTestContext(
        dir: File = noBackupDir,
        includeStorageManager: Boolean = false,
    ): Context = object : ContextWrapper(baseApp) {
        override fun getApplicationContext(): Context = this

        override fun getNoBackupFilesDir(): File = dir

        override fun getSystemService(name: String): Any? =
            if (name == STORAGE_SERVICE && !includeStorageManager) null else super.getSystemService(name)
    }

    private fun bundledArchiveBytes(): ByteArray {
        val file = File("src/main/assets/boundaries.pmtiles").takeIf { it.exists() }
            ?: File("app/src/main/assets/boundaries.pmtiles")
        return file.readBytes()
    }

    private fun rangeClient(bytes: ByteArray): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val request = chain.request()
            val range = request.header("Range")!!.removePrefix("bytes=").split("-")
            val first = range[0].toInt()
            val last = range[1].toInt()
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(206)
                .message("Partial Content")
                .header("Content-Range", "bytes $first-$last/${bytes.size}")
                .body(bytes.copyOfRange(first, last + 1).toResponseBody())
                .build()
        }
        .build()

    private fun styleClient(code: Int, body: String, onRequest: ((Request) -> Unit)? = null): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                onRequest?.invoke(request)
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code in 200..299) "OK" else "Error")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

    @Test
    fun basemapChoiceBuilderHandlesUriJsonAndMissingSources() {
        val uriChoice = BasemapChoice(title = "Remote", step = 2, uri = "https://example.test/style.json")
        assertEquals("Remote", uriChoice.title)
        assertEquals(2, uriChoice.step)
        assertNotNull(uriChoice.builder())

        val jsonChoice = BasemapChoice(
            title = "Local",
            json = """{"version":8,"sources":{},"layers":[]}""",
        )
        assertEquals(0, jsonChoice.step)
        assertNull(jsonChoice.uri)
        assertNotNull(jsonChoice.builder())

        val invalidChoice = BasemapChoice(title = "Empty")
        assertThrows(IllegalArgumentException::class.java) {
            invalidChoice.builder()
        }
    }

    @Test
    fun restoreReadsLocalFileRemoteUrlAndFallsBackOnCorruptPrefs() {
        val prefs = baseApp.getSharedPreferences("basemap_selection", Context.MODE_PRIVATE)
        val localName = "a1b2c3d4-0000-1111-2222-333344445555.pmtiles"
        prefs.edit(commit = true) {
            putString("archive", localName)
            putBoolean("raster", false)
            putString("layers", """["water","roads"]""")
            putString("credit", "OSM")
            putString("fallback", "https://fallback.example.test/day.json")
        }

        val localStore = BasemapStore(createTestContext(), OkHttpClient())
        val expectedLocalUri = Uri.fromFile(File(File(noBackupDir, "pmtiles"), localName)).toString()
        assertEquals("https://fallback.example.test/day.json", localStore.options.value.fallback)
        assertEquals(expectedLocalUri, localStore.options.value.archive)
        assertEquals(PmTiles(false, listOf("water", "roads"), "OSM"), localStore.options.value.metadata)

        prefs.edit(commit = true) {
            clear()
            putString("archive", "https://cdn.example.test/world.pmtiles")
            putBoolean("raster", true)
            putString("fallback", "")
        }
        val remoteStore = BasemapStore(createTestContext(), OkHttpClient())
        assertEquals("https://cdn.example.test/world.pmtiles", remoteStore.options.value.archive)
        assertEquals(PmTiles(true, emptyList(), ""), remoteStore.options.value.metadata)

        prefs.edit(commit = true) {
            clear()
            putString("archive", "http://insecure.example.test/bad.pmtiles")
            putString("fallback", "https://fallback.example.test/day.json")
        }
        val corruptStore = BasemapStore(createTestContext(), OkHttpClient())
        assertEquals(BasemapOptions("https://fallback.example.test/day.json"), corruptStore.options.value)
    }

    @Test
    fun configureSavesRemoteKeepsOrClearsLocalFilesAndDeletesStaleArchives() {
        runBlocking {
            val archiveBytes = bundledArchiveBytes()
            val pmtilesDir = File(noBackupDir, "pmtiles").apply { mkdirs() }
            val activeLocalName = "11111111-2222-3333-4444-555555555555.pmtiles"
            val activeLocalFile = File(pmtilesDir, activeLocalName).apply { writeBytes(archiveBytes) }
            val staleLocalFile = File(pmtilesDir, "stale.pmtiles").apply { writeText("stale") }
            val nonArchiveFile = File(pmtilesDir, "notes.txt").apply { writeText("keep-me") }

            baseApp.getSharedPreferences("basemap_selection", Context.MODE_PRIVATE).edit(commit = true) {
                putString("archive", activeLocalName)
                putBoolean("raster", false)
                putString("layers", """["boundaries"]""")
                putString("credit", "Natural Earth")
                putString("fallback", "")
            }

            val store = BasemapStore(createTestContext(), rangeClient(archiveBytes))

            // keepFile = true with an existing file: archive preserves the active file and deletes stale .pmtiles.
            store.configure(fallback = "  https://backup.example.test/style.json  ", remote = "", keepFile = true)
            assertEquals("https://backup.example.test/style.json", store.options.value.fallback)
            assertEquals(Uri.fromFile(activeLocalFile).toString(), store.options.value.archive)
            assertEquals(File.separatorChar == '/', activeLocalFile.exists())
            assertFalse(staleLocalFile.exists())
            assertTrue(nonArchiveFile.exists())

            // remote URL inspects the archive and replaces the local selection (deleting activeLocalFile).
            store.configure(
                fallback = "https://backup.example.test/night.json",
                remote = "  https://cdn.example.test/boundaries.pmtiles  ",
                keepFile = true,
            )
            assertEquals("https://backup.example.test/night.json", store.options.value.fallback)
            assertEquals("https://cdn.example.test/boundaries.pmtiles", store.options.value.archive)
            assertEquals(PmTiles.bundled, store.options.value.metadata)
            assertFalse(activeLocalFile.exists())
            assertTrue(nonArchiveFile.exists())

            // keepFile = true on a non-file archive with blank remote clears to BasemapOptions(backup).
            store.configure(fallback = "   ", remote = "   ", keepFile = true)
            assertEquals(BasemapOptions(), store.options.value)

            // Invalid fallback or remote URL rejects before mutating state.
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { store.configure(fallback = "http://insecure.example.test/s.json", remote = "", keepFile = false) }
            }
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { store.configure(fallback = "", remote = "https://u:p@cdn.example.test/m.pmtiles", keepFile = false) }
            }
        }
    }

    @Test
    fun importArchiveCopiesValidArchiveDeletesOldOnesAndCleansUpFailures() {
        runBlocking {
            val archiveBytes = bundledArchiveBytes()
            val pmtilesDir = File(noBackupDir, "pmtiles")
            val contentUri = Uri.parse("content://com.geoauto.app.test/maps/boundaries.pmtiles")
            val invalidUri = Uri.parse("content://com.geoauto.app.test/maps/corrupt.pmtiles")
            val throwingUri = Uri.parse("content://com.geoauto.app.test/maps/throwing.pmtiles")
            val missingUri = Uri.parse("content://com.geoauto.app.test/maps/missing.pmtiles")

            val shadowResolver = Shadows.shadowOf(baseApp.contentResolver)
            shadowResolver.registerInputStreamSupplier(contentUri) { ByteArrayInputStream(archiveBytes) }
            shadowResolver.registerInputStreamSupplier(invalidUri) { ByteArrayInputStream("not-pmtiles".toByteArray()) }
            shadowResolver.registerInputStreamSupplier(throwingUri) {
                object : InputStream() {
                    override fun read(): Int = throw FileNotFoundException("missing")
                }
            }

            val store = BasemapStore(createTestContext(includeStorageManager = false), OkHttpClient())
            store.importArchive(contentUri)

            val firstArchiveUri = store.options.value.archive
            assertTrue(firstArchiveUri.startsWith("file:"))
            assertEquals(PmTiles.bundled, store.options.value.metadata)
            val firstFile = File(Uri.parse(firstArchiveUri).path!!)
            assertEquals(File.separatorChar == '/', firstFile.exists())

            // Second import with StorageManager enabled exercises StorageManager lookup + replaces first file.
            val storeWithStorage = BasemapStore(createTestContext(includeStorageManager = true), OkHttpClient())
            storeWithStorage.importArchive(contentUri)
            val secondFile = File(Uri.parse(storeWithStorage.options.value.archive).path!!)
            assertEquals(File.separatorChar == '/', secondFile.exists())
            assertFalse(firstFile.exists())

            // Corrupt payload fails PmTiles.inspect and removes its temporary file in finally.
            val beforeNames = pmtilesDir.listFiles()?.map { it.name }.orEmpty()
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { storeWithStorage.importArchive(invalidUri) }
            }
            assertEquals(beforeNames, pmtilesDir.listFiles()?.map { it.name }.orEmpty())

            // Stream read failure propagates and cleans up temporary file in finally.
            assertThrows(FileNotFoundException::class.java) {
                runBlocking { storeWithStorage.importArchive(throwingUri) }
            }
            assertEquals(beforeNames, pmtilesDir.listFiles()?.map { it.name }.orEmpty())

            // Robolectric throws UnsupportedOperationException on unregistered content URIs.
            assertThrows(UnsupportedOperationException::class.java) {
                runBlocking { storeWithStorage.importArchive(missingUri) }
            }
            assertEquals(beforeNames, pmtilesDir.listFiles()?.map { it.name }.orEmpty())

            // Non-content URI scheme is rejected immediately.
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { storeWithStorage.importArchive(Uri.fromFile(secondFile)) }
            }

            // Unwritable/blocked pmtiles directory triggers check failure.
            val blockedDir = tempFolder.newFolder("blockedNoBackup")
            File(blockedDir, "pmtiles").writeText("not-a-directory")
            val blockedStore = BasemapStore(createTestContext(dir = blockedDir), OkHttpClient())
            assertThrows(IllegalStateException::class.java) {
                runBlocking { blockedStore.importArchive(contentUri) }
            }
        }
    }

    @Test
    fun customStyleValidatesOriginAndRejectsHttpErrors() {
        runBlocking {
            val rawStyle = """{"version":8,"sources":{"m":{"type":"raster","tiles":["../tiles/{z}/{x}/{y}.png"]}},"layers":[]}"""
            var seenAcceptHeader: String? = null
            val store = BasemapStore(
                createTestContext(),
                styleClient(200, rawStyle) { request -> seenAcceptHeader = request.header("Accept") },
            )

            val validated = JSONObject(store.customStyle("https://custom.example.test/styles/day.json"))
            assertEquals("application/json", seenAcceptHeader)
            assertEquals(
                "https://custom.example.test/tiles/{z}/{x}/{y}.png",
                validated.getJSONObject("sources").getJSONObject("m").getJSONArray("tiles").getString(0),
            )

            val errorStore = BasemapStore(createTestContext(), styleClient(502, "bad gateway"))
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { errorStore.customStyle("https://custom.example.test/styles/day.json") }
            }
        }
    }

    @Test
    fun recoverySelectWalksAllFallbackStepsAndHandlesErrorsAndCancellation() {
        runBlocking {
            val validFallbackStyle = """{"version":8,"sources":{"m":{"type":"raster","tiles":["https://custom.example.test/{z}/{x}/{y}.png"]}},"layers":[]}"""
            val store = BasemapStore(createTestContext(), styleClient(200, validFallbackStyle))
            val region = OfflineRegionSummary(
                id = 7L,
                name = "Front Range",
                styleUrl = "http://127.0.0.1:8142/styles/7.json",
                bounds = OfflineBounds(39.0, -106.0, 41.0, -104.0),
                phase = OfflineRegionPhase.Complete,
                minZoom = 5.0,
                maxZoom = 11.0,
            )

            // Step 0a: Pinned local PMTiles works offline.
            val localPinned = BasemapOptions(archive = "file:///local.pmtiles", metadata = PmTiles.bundled)
            val localChoice = BasemapRecovery.select(store, localPinned, dark = false, NetworkTransport.OFFLINE, region, attempt = 0)
            assertEquals("PMTiles", localChoice.title)
            assertEquals(0, localChoice.step)
            assertNotNull(localChoice.json)

            // Step 0b: Pinned remote PMTiles works online, but skips when offline.
            val remotePinned = BasemapOptions(archive = "https://cdn.example.test/map.pmtiles", metadata = PmTiles.bundled)
            val remoteChoice = BasemapRecovery.select(store, remotePinned, dark = true, NetworkTransport.WIFI, region, attempt = 0)
            assertEquals("PMTiles", remoteChoice.title)
            val offlineRemoteFallback = BasemapRecovery.select(store, remotePinned, dark = false, NetworkTransport.OFFLINE, region, attempt = 0)
            assertEquals("Front Range", offlineRemoteFallback.title)
            assertEquals(2, offlineRemoteFallback.step)

            // Step 0c: Primary OpenFreeMap in light and dark mode when unpinned, online, and not cooling down.
            val backoff = SharedOkHttpFactory.fairUseBackoffInterceptor
            val lightPrimary = BasemapRecovery.select(store, BasemapOptions(), dark = false, NetworkTransport.WIFI, region, attempt = 0)
            if (backoff.isCoolingDown(DefaultEndpoints.LIGHT_STYLE_URL.toHttpUrl())) {
                assertEquals("Front Range", lightPrimary.title)
            } else {
                assertEquals("OpenFreeMap", lightPrimary.title)
                assertEquals(DefaultEndpoints.LIGHT_STYLE_URL, lightPrimary.uri)
            }
            val darkPrimary = BasemapRecovery.select(store, BasemapOptions(), dark = true, NetworkTransport.CELLULAR, region, attempt = 0)
            if (backoff.isCoolingDown(DefaultEndpoints.DARK_STYLE_URL.toHttpUrl())) {
                assertEquals("Front Range", darkPrimary.title)
            } else {
                assertEquals(DefaultEndpoints.DARK_STYLE_URL, darkPrimary.uri)
            }

            // Step 1: Valid custom fallback at attempt 1.
            val fallbackOptions = BasemapOptions(fallback = "https://custom.example.test/style.json")
            val customChoice = BasemapRecovery.select(store, fallbackOptions, dark = false, NetworkTransport.WIFI, region, attempt = 1)
            assertEquals("Custom · custom.example.test", customChoice.title)
            assertEquals(1, customChoice.step)
            assertNotNull(customChoice.json)

            // Step 1 error path: failing custom style falls through to offline region.
            val failingStore = BasemapStore(createTestContext(), styleClient(500, "boom"))
            val afterHttpFailure = BasemapRecovery.select(failingStore, fallbackOptions, dark = false, NetworkTransport.WIFI, region, attempt = 1)
            assertEquals("Front Range", afterHttpFailure.title)
            assertEquals(2, afterHttpFailure.step)

            // Step 1 invalid URL error path falls through safely.
            val invalidFallback = BasemapOptions(fallback = "http://insecure.example.test/style.json")
            val afterInvalidFallback = BasemapRecovery.select(store, invalidFallback, dark = false, NetworkTransport.WIFI, region, attempt = 1)
            assertEquals("Front Range", afterInvalidFallback.title)

            // Step 1 cooldown path: host under active backoff skips customStyle and falls through.
            val cooldownUrl = "https://cooldown-basemap.example.test/style.json"
            val backoffClient = OkHttpClient.Builder()
                .addInterceptor(backoff)
                .addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(429)
                        .message("Too Many Requests")
                        .header("Retry-After", "5")
                        .body("rate limited".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
                .build()
            backoffClient.newCall(Request.Builder().url(cooldownUrl).build()).execute().close()
            assertTrue(backoff.isCoolingDown(cooldownUrl.toHttpUrl()))
            val afterCooldown = BasemapRecovery.select(
                store,
                BasemapOptions(fallback = cooldownUrl),
                dark = false,
                NetworkTransport.WIFI,
                region,
                attempt = 1,
            )
            assertEquals("Front Range", afterCooldown.title)

            // Step 1 cancellation must propagate instead of being swallowed.
            val cancellingStore = BasemapStore(
                createTestContext(),
                OkHttpClient.Builder().addInterceptor { throw CancellationException("cancelled") }.build(),
            )
            assertThrows(CancellationException::class.java) {
                runBlocking {
                    BasemapRecovery.select(cancellingStore, fallbackOptions, dark = false, NetworkTransport.WIFI, region, attempt = 1)
                }
            }

            // Step 2: Offline region requires non-null styleUrl; otherwise falls through to Natural Earth.
            val regionChoice = BasemapRecovery.select(store, BasemapOptions(), dark = false, NetworkTransport.OFFLINE, region, attempt = 2)
            assertEquals("Front Range", regionChoice.title)
            assertEquals("http://127.0.0.1:8142/styles/7.json", regionChoice.uri)
            val noStyleRegion = region.copy(styleUrl = null)
            val skippedRegionChoice = BasemapRecovery.select(store, BasemapOptions(), dark = false, NetworkTransport.OFFLINE, noStyleRegion, attempt = 2)
            assertEquals("Natural Earth", skippedRegionChoice.title)
            assertEquals(3, skippedRegionChoice.step)

            // Step 3: Natural Earth at attempt 3.
            val naturalEarth = BasemapRecovery.select(store, BasemapOptions(), dark = true, NetworkTransport.OFFLINE, region, attempt = 3)
            assertEquals("Natural Earth", naturalEarth.title)
            assertEquals(3, naturalEarth.step)
            assertEquals(
                "pmtiles://asset://boundaries.pmtiles",
                JSONObject(naturalEarth.json!!).getJSONObject("sources").getJSONObject("archive").getString("url"),
            )

            // Step 4: Plain offline canvas at attempt 4+.
            val offlineCanvas = BasemapRecovery.select(store, BasemapOptions(), dark = true, NetworkTransport.OFFLINE, region, attempt = 4)
            assertEquals("Offline", offlineCanvas.title)
            assertEquals(4, offlineCanvas.step)
            assertEquals(PmTiles.background(true).toString(), offlineCanvas.json)
        }
    }
}
