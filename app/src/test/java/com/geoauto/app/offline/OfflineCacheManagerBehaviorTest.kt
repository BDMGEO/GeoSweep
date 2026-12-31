package com.geoauto.app.offline

import android.content.Context
import kotlinx.coroutines.runBlocking
import org.json.JSONException
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowStatFs
import java.io.File
import java.net.URI
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class OfflineCacheManagerBehaviorTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        OfflineStyleFileServer.stop()
        ShadowStatFs.reset()
        OfflineCacheManager.persistentBasemapsDir(context).deleteRecursively()
        OfflineCacheManager.ephemeralTileCacheDir(context).deleteRecursively()
        File(context.filesDir, "offline_styles").deleteRecursively()
    }

    @After
    fun tearDown() {
        OfflineStyleFileServer.stop()
        ShadowStatFs.reset()
        OfflineCacheManager.persistentBasemapsDir(context).deleteRecursively()
        OfflineCacheManager.ephemeralTileCacheDir(context).deleteRecursively()
        File(context.filesDir, "offline_styles").deleteRecursively()
    }

    @Test
    fun partitionPathsSeparatePersistentBasemapsFromEphemeralOgcTileCache() {
        val basemapsDir = OfflineCacheManager.persistentBasemapsDir(context)
        val stylesDir = OfflineCacheManager.offlineStylesDir(context)
        val ephemeralDir = OfflineCacheManager.ephemeralTileCacheDir(context)

        assertEquals(File(context.filesDir, OfflineCacheManager.BASEMAPS_DIRECTORY), basemapsDir)
        assertEquals(File(basemapsDir, "offline_styles"), stylesDir)
        assertEquals(File(context.cacheDir, OfflineCacheManager.EPHEMERAL_TILES_DIRECTORY), ephemeralDir)
    }

    @Test
    fun clearEphemeralTileCacheDeletesOgcTilesWithoutTouchingPersistentBasemaps() {
        // Missing cache directory returns true cleanly.
        assertTrue(OfflineCacheManager.clearEphemeralTileCache(context))

        val ephemeralDir = OfflineCacheManager.ephemeralTileCacheDir(context).apply { mkdirs() }
        val ephemeralTile = File(File(ephemeralDir, "nexrad").apply { mkdirs() }, "6_12_24.png")
            .apply { writeText("tile-bytes") }

        val basemapsDir = OfflineCacheManager.persistentBasemapsDir(context).apply { mkdirs() }
        val stylesDir = OfflineCacheManager.offlineStylesDir(context).apply { mkdirs() }
        val basemapDb = File(basemapsDir, "mbgl-offline.db").apply { writeText("persistent-db") }
        val styleFile = File(stylesDir, "123e4567-e89b-12d3-a456-426614174000.json")
            .apply { writeText("""{"version":8}""") }

        assertTrue(OfflineCacheManager.clearEphemeralTileCache(context))

        assertFalse(ephemeralTile.exists())
        assertFalse(ephemeralDir.exists())
        assertTrue(basemapDb.exists())
        assertEquals("persistent-db", basemapDb.readText())
        assertTrue(styleFile.exists())
        assertEquals("""{"version":8}""", styleFile.readText())
    }

    @Test
    fun statFsDiskSpacePreFlightEnforcesRequiredPlus150MiBHeadroom() {
        val dir = OfflineCacheManager.persistentBasemapsDir(context).apply { mkdirs() }
        // ShadowStatFs uses 4096-byte blocks: 51,200 blocks = 200 MiB available.
        val availableBlocks = (200L * 1024L * 1024L / ShadowStatFs.BLOCK_SIZE).toInt()
        ShadowStatFs.registerStats(dir.path, availableBlocks, availableBlocks, availableBlocks)

        val fiftyMb = 50L * 1024L * 1024L
        assertTrue(OfflineCacheManager.hasSufficientDiskSpace(context, requiredBytes = fiftyMb))
        assertFalse(OfflineCacheManager.hasSufficientDiskSpace(context, requiredBytes = fiftyMb + 1L))
        assertTrue(
            OfflineCacheManager.hasSufficientDiskSpace(
                context = context,
                requiredBytes = 190L * 1024L * 1024L,
                headroomBytes = 10L * 1024L * 1024L,
            ),
        )

        // Negative values coerce safely to 0 without underflow.
        assertTrue(OfflineCacheManager.hasSufficientDiskSpace(availableBytes = 0L, requiredBytes = -100L, headroomBytes = -50L))
        assertFalse(
            OfflineCacheManager.hasSufficientDiskSpace(
                availableBytes = Long.MAX_VALUE,
                requiredBytes = Long.MAX_VALUE - 10L,
                headroomBytes = 100L,
            ),
        )
    }

    @Test
    fun initialStateExposesConfiguredLimitsAndModelsValidateBoundaries() {
        val limits = OfflineCacheLimits(
            maxRegions = 4,
            maxStoredBytes = 64L * 1024L * 1024L,
            maxEstimatedTiles = 5_000L,
            maxMapLibreTileCount = 12_000L,
            estimatedBytesPerTile = 16L * 1024L,
        )
        val manager = OfflineCacheManager(context, limits = limits)

        assertTrue(manager.regions.value.isEmpty())
        assertNull(manager.lastError.value)
        assertEquals(0L, manager.storageUsedBytes.value)
        assertEquals(64L * 1024L * 1024L, manager.storageLimitBytes)
        assertEquals(4, manager.regionLimit)

        // OfflineCacheLimits remaining boundary validations.
        assertThrows(IllegalArgumentException::class.java) {
            OfflineCacheLimits(maxMapLibreTileCount = 0L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            OfflineCacheLimits(estimatedBytesPerTile = 0L)
        }

        // OfflineRegionRequest boundary validations.
        val bounds = OfflineBounds(south = 38.5, west = -76.2, north = 39.4, east = -75.1)
        val validBoundary = OfflineRegionRequest(
            name = "Max Zoom Edge",
            bounds = bounds,
            baseStyleJson = MINIMAL_STYLE_JSON,
            baseStyleUrl = STYLE_URL,
            minZoom = 0.0,
            maxZoom = 18.0,
            pixelRatio = 2f,
            includeIdeographs = true,
            wifiUnmeteredOnly = false,
        )
        assertEquals(0.0, validBoundary.minZoom, 0.0)
        assertEquals(18.0, validBoundary.maxZoom, 0.0)
        assertEquals(2f, validBoundary.pixelRatio, 0f)
        assertTrue(validBoundary.includeIdeographs)
        assertFalse(validBoundary.wifiUnmeteredOnly)

        assertThrows(IllegalArgumentException::class.java) {
            validBoundary.copy(minZoom = -0.1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            validBoundary.copy(minZoom = 10.0, maxZoom = 8.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            validBoundary.copy(pixelRatio = 0f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            validBoundary.copy(pixelRatio = -1f)
        }

        // OfflineBounds -> MapLibre LatLngBounds conversion.
        val mapLibreBounds = bounds.toMapLibreBounds()
        assertEquals(38.5, mapLibreBounds.latitudeSouth, 1e-6)
        assertEquals(39.4, mapLibreBounds.latitudeNorth, 1e-6)
        assertEquals(-76.2, mapLibreBounds.longitudeWest, 1e-6)
        assertEquals(-75.1, mapLibreBounds.longitudeEast, 1e-6)
    }

    @Test
    fun createRegionCountsEnabledOfflineSourcesAndRejectsExceedingTileLimit() {
        // Two sources in base style + 1 enabled OFFLINE_CACHEABLE layer = 3 tile sources.
        // Disabled and REALTIME_NETWORK_ONLY layers must not inflate source count.
        val multiSourceStyle = """
            {
              "version": 8,
              "sources": {
                "basemap": { "type": "vector", "url": "https://tiles.example/v3.json" },
                "hillshade": { "type": "raster", "tiles": ["https://tiles.example/hill/{z}/{y}/{x}.png"] },
                "geojson_only": { "type": "geojson", "data": { "type": "FeatureCollection", "features": [] } }
              },
              "layers": []
            }
        """.trimIndent()
        val worldBounds = OfflineBounds(-85.0, -180.0, 85.0, 180.0)
        // At zoom 1, world is 4 tiles per source -> 4 * 3 = 12 estimated tiles.
        val manager = OfflineCacheManager(
            context = context,
            limits = OfflineCacheLimits(maxEstimatedTiles = 10L),
            diskSpaceChecker = { true },
        )
        val request = OfflineRegionRequest(
            name = "Multi-source Oversized",
            bounds = worldBounds,
            baseStyleJson = multiSourceStyle,
            baseStyleUrl = STYLE_URL,
            cacheableLayers = listOf(
                cacheableLayer("offline-on", CachePolicy.OFFLINE_CACHEABLE, enabled = true),
                cacheableLayer("offline-off", CachePolicy.OFFLINE_CACHEABLE, enabled = false),
                cacheableLayer("realtime-on", CachePolicy.REALTIME_NETWORK_ONLY, enabled = true),
            ),
            minZoom = 1.0,
            maxZoom = 1.0,
        )

        val error = assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { manager.createRegion(request) }
        }
        assertTrue(error.message.orEmpty().contains("estimated 12 tiles"))
        assertTrue(error.message.orEmpty().contains("10 tile limit"))
    }

    @Test
    fun createRegionRejectsExceedingStorageBudgetAndInsufficientDiskSpace() {
        val smallBounds = OfflineBounds(38.9, -75.7, 39.1, -75.4)
        val budgetManager = OfflineCacheManager(
            context = context,
            limits = OfflineCacheLimits(
                maxStoredBytes = 1024L,
                estimatedBytesPerTile = 24L * 1024L,
            ),
            diskSpaceChecker = { true },
        )
        val request = OfflineRegionRequest(
            name = "Budget Test",
            bounds = smallBounds,
            baseStyleJson = MINIMAL_STYLE_JSON,
            baseStyleUrl = STYLE_URL,
            minZoom = 4.0,
            maxZoom = 6.0,
        )

        val budgetError = assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { budgetManager.createRegion(request) }
        }
        assertTrue(budgetError.message.orEmpty().contains("configured offline storage budget"))

        var checkedRequiredBytes = -1L
        val lowSpaceManager = OfflineCacheManager(
            context = context,
            diskSpaceChecker = { required ->
                checkedRequiredBytes = required
                false
            },
        )
        val diskError = assertThrows(IllegalStateException::class.java) {
            kotlinx.coroutines.runBlocking { lowSpaceManager.createRegion(request) }
        }
        assertTrue(checkedRequiredBytes > 0L)
        assertTrue(diskError.message.orEmpty().contains("Insufficient disk space"))
        assertTrue(diskError.message.orEmpty().contains("150 MB headroom"))
        assertEquals(diskError.message, lowSpaceManager.lastError.value)
    }

    @Test
    fun createRegionRejectsMalformedOrUnsupportedStyleAndCleansUpOnNonJniFailure() {
        val smallBounds = OfflineBounds(38.9, -75.7, 39.1, -75.4)
        val manager = OfflineCacheManager(context = context, diskSpaceChecker = { true })

        val badJsonRequest = OfflineRegionRequest(
            name = "Bad JSON",
            bounds = smallBounds,
            baseStyleJson = "not-json",
            baseStyleUrl = STYLE_URL,
            minZoom = 4.0,
            maxZoom = 5.0,
        )
        assertThrows(JSONException::class.java) {
            kotlinx.coroutines.runBlocking { manager.createRegion(badJsonRequest) }
        }

        val badVersionRequest = OfflineRegionRequest(
            name = "Unsupported Style",
            bounds = smallBounds,
            baseStyleJson = """{"version":7,"sources":{},"layers":[]}""",
            baseStyleUrl = STYLE_URL,
            minZoom = 4.0,
            maxZoom = 5.0,
        )
        val versionError = assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { manager.createRegion(badVersionRequest) }
        }
        assertTrue(versionError.message.orEmpty().contains("v8"))
        assertNotNull(manager.lastError.value)
        assertTrue(OfflineCacheManager.offlineStylesDir(context).listFiles().orEmpty().isEmpty())

        // Valid pre-flight request reaches native MapLibre OfflineManager.getInstance() which
        // fails in JVM unit tests without libmaplibre.so; catch block must delete the style file
        // and publish a sanitized lastError instead of leaking orphan files.
        val validRequest = OfflineRegionRequest(
            name = "Non-JNI Cleanup",
            bounds = smallBounds,
            baseStyleJson = MINIMAL_STYLE_JSON,
            baseStyleUrl = STYLE_URL,
            minZoom = 4.0,
            maxZoom = 5.0,
        )
        val failure = runCatching {
            kotlinx.coroutines.runBlocking { manager.createRegion(validRequest) }
        }.exceptionOrNull()
        assertNotNull("Expected failure when MapLibre native JNI is absent", failure)
        assertNotNull(manager.lastError.value)
        assertTrue(
            "Style file created before native failure must be deleted in catch block",
            OfflineCacheManager.offlineStylesDir(context).listFiles().orEmpty().isEmpty(),
        )
    }

    @Test
    fun nonJniRegionControlAndRefreshFailurePathsBehaveSafely() {
        val manager = OfflineCacheManager(context = context, diskSpaceChecker = { true })

        // pauseFromDownloadJob and failDownloadFromJob tolerate unknown regions without JNI.
        manager.pauseFromDownloadJob(999L)
        kotlinx.coroutines.runBlocking { manager.failDownloadFromJob(999L, "Transfer stalled") }

        // Missing region IDs fail cleanly before touching native OfflineManager.
        for (action in listOf<suspend () -> Unit>(
            { manager.pause(404L) },
            { manager.deleteRegion(404L) },
            { manager.cancel(404L) },
            { manager.resume(404L) },
        )) {
            val err = assertThrows(IllegalStateException::class.java) {
                kotlinx.coroutines.runBlocking { action() }
            }
            assertTrue(err.message.orEmpty().contains("Offline region 404 was not found"))
        }

        // refresh() wraps native MapLibre absence into IllegalStateException and sets lastError.
        val refreshError = assertThrows(IllegalStateException::class.java) {
            kotlinx.coroutines.runBlocking { manager.refresh() }
        }
        assertNotNull(refreshError.cause)
        assertEquals(refreshError.message, manager.lastError.value)
    }

    @Test
    fun sweepOrphanedStyleFilesRemovesUnreferencedJsonInPrimaryAndLegacyDirs() {
        val manager = OfflineCacheManager(context)
        // Tolerates missing directories cleanly.
        manager.sweepOrphanedStyleFiles(emptySet())

        val primaryDir = OfflineCacheManager.offlineStylesDir(context).apply { mkdirs() }
        val legacyDir = File(context.filesDir, "offline_styles").apply { mkdirs() }

        val keptPrimary = File(primaryDir, "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa.json").apply { writeText("{}") }
        val orphanPrimary = File(primaryDir, "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb.json").apply { writeText("{}") }
        val nonJsonPrimary = File(primaryDir, "notes.txt").apply { writeText("keep") }

        val keptLegacy = File(legacyDir, "cccccccc-cccc-cccc-cccc-cccccccccccc.json").apply { writeText("{}") }
        val orphanLegacy = File(legacyDir, "dddddddd-dddd-dddd-dddd-dddddddddddd.json").apply { writeText("{}") }

        manager.sweepOrphanedStyleFiles(setOf(keptPrimary.path, keptLegacy.path))

        assertTrue(keptPrimary.exists())
        assertFalse(orphanPrimary.exists())
        assertTrue(nonJsonPrimary.exists())
        assertTrue(keptLegacy.exists())
        assertFalse(orphanLegacy.exists())
    }

    @Test
    fun loopbackStyleUrlNormalizationAdaptsToRunningEphemeralServerPort() {
        val stylesDir = Files.createTempDirectory("norm_style_server").toFile()
        try {
            assertTrue(OfflineStyleFileServer.start(stylesDir, port = 0))
            val activePort = OfflineStyleFileServer.activePort
            assertTrue(activePort > 0)

            assertEquals(
                "http://127.0.0.1:$activePort/offline_styles/abc.json",
                OfflineCacheManager.normalizeLoopbackStyleUrl("http://localhost:8765/offline_styles/abc.json"),
            )
            assertEquals(
                "http://127.0.0.1:$activePort/offline_styles/abc.json",
                OfflineCacheManager.normalizeLoopbackStyleUrl("http://127.0.0.1:9999/offline_styles/abc.json"),
            )
            assertEquals(
                "http://127.0.0.1:$activePort/offline_styles/abc.json",
                OfflineCacheManager.normalizeLoopbackStyleUrl("http://localhost/offline_styles/abc.json"),
            )
            // Unrelated paths and remote HTTPS URLs are untouched.
            assertEquals(
                "http://127.0.0.1:8765/other/abc.json",
                OfflineCacheManager.normalizeLoopbackStyleUrl("http://127.0.0.1:8765/other/abc.json"),
            )
            assertEquals(
                "https://tiles.example/offline_styles/abc.json",
                OfflineCacheManager.normalizeLoopbackStyleUrl("https://tiles.example/offline_styles/abc.json"),
            )

            val built = URI(OfflineCacheManager.localOfflineStyleUrl("ABCDEF01-2345.json"))
            assertEquals("127.0.0.1", built.host)
            assertEquals(activePort, built.port)
        } finally {
            OfflineStyleFileServer.stop()
            stylesDir.deleteRecursively()
        }

        // Invalid style filenames are rejected.
        for (badName in listOf("", "style.txt", "g123.json", "my style.json", "../a.json")) {
            assertThrows(IllegalArgumentException::class.java) {
                OfflineCacheManager.localOfflineStyleUrl(badName)
            }
        }
    }

    @Test
    fun estimateTileCountAccumulatesMultiZoomWebMercatorPyramids() {
        val world = OfflineBounds(-85.051129, -180.0, 85.051129, 180.0)
        // z0=1, z1=4, z2=16 -> total 21 tiles
        assertEquals(21L, OfflineCacheManager.estimateTileCount(world, 0, 2))

        val corridor = OfflineBounds(38.5, -76.0, 39.5, -75.0)
        val z4ToZ6 = OfflineCacheManager.estimateTileCount(corridor, 4, 6)
        val z4Only = OfflineCacheManager.estimateTileCount(corridor, 4, 4)
        assertTrue(z4Only >= 1L)
        assertTrue(z4ToZ6 > z4Only)
    }

    @Test
    fun regionMetadataAndLedgerEnforcePersistenceAndStorageBudget() {
        val encoded = OfflineRegionMetadata.encode(
            name = "Chesapeake",
            styleFile = "/data/basemaps/offline_styles/abc.json",
            styleUrl = "http://localhost:8765/offline_styles/abc.json",
            estimatedTiles = 420L,
            estimatedBytes = 10_000_000L,
            wifiOnly = false,
        )
        val decoded = OfflineRegionMetadata.decode(7L, encoded)
        assertEquals("Chesapeake", decoded.name)
        assertEquals("/data/basemaps/offline_styles/abc.json", decoded.styleFile)
        assertEquals("http://localhost:8765/offline_styles/abc.json", decoded.styleUrl)
        assertEquals(420L, decoded.estimatedTiles)
        assertEquals(10_000_000L, decoded.estimatedBytes)
        assertFalse(decoded.wifiOnly)

        val migrated = OfflineRegionMetadata.decode(
            7L,
            decoded.withStyleUrl("http://127.0.0.1:8765/offline_styles/abc.json"),
        )
        assertEquals("http://127.0.0.1:8765/offline_styles/abc.json", migrated.styleUrl)
        assertEquals("Chesapeake", migrated.name)
        assertFalse(migrated.wifiOnly)

        val corrupt = OfflineRegionMetadata.decode(99L, "not-json".encodeToByteArray())
        assertEquals("Offline region 99", corrupt.name)
        assertNull(corrupt.styleFile)
        assertNull(corrupt.styleUrl)
        assertEquals(0L, corrupt.estimatedBytes)
        assertEquals(0L, corrupt.estimatedTiles)
        assertTrue(corrupt.wifiOnly)

        val completed = OfflineRegionSummary(
            id = 1L,
            name = "Bravo",
            completedBytes = 600L,
            phase = OfflineRegionPhase.Complete,
        )
        val active = OfflineRegionSummary(
            id = 2L,
            name = "Alpha",
            completedBytes = 500L,
            phase = OfflineRegionPhase.Downloading(),
        )
        val ledger = OfflineRegionLedger.from(listOf(completed, active))
        assertEquals(listOf("Alpha", "Bravo"), ledger.rows.map { it.name })
        assertEquals(1_100L, ledger.bytes)

        val updated = ledger.update(active.copy(name = "Zulu", completedBytes = 700L))
        assertEquals(listOf("Bravo", "Zulu"), updated.rows.map { it.name })
        assertEquals(1_300L, updated.bytes)

        val enforced = updated.enforceBudget(limit = 1_000L, message = "Budget paused")
        assertEquals(listOf(2L), enforced.pause)
        val pausedRow = enforced.ledger.rows.first { it.id == 2L }
        assertFalse(pausedRow.isActive)
        assertEquals("Budget paused", pausedRow.error)
        assertTrue(enforced.ledger.rows.first { it.id == 1L }.isComplete)
    }

    @Test
    fun writeTextAtomicallyCreatesNestedParentsOverwritesUtf8AndRejectsMissingParent() {
        val root = Files.createTempDirectory("atomic_write_behavior").toFile()
        try {
            val nestedTarget = File(root, "nested/sub/style.json")
            val utf8Content = """{"version":8,"name":"Zürich — 39.00°N"}"""
            OfflineCacheManager.writeTextAtomically(nestedTarget, utf8Content)
            assertTrue(nestedTarget.isFile)
            assertEquals(utf8Content, nestedTarget.readText(Charsets.UTF_8))
            assertTrue(nestedTarget.parentFile!!.listFiles().orEmpty().none { it.name.endsWith(".tmp") })

            val updatedContent = """{"version":8,"name":"Updated"}"""
            OfflineCacheManager.writeTextAtomically(nestedTarget, updatedContent)
            assertEquals(updatedContent, nestedTarget.readText(Charsets.UTF_8))
            assertEquals(1, nestedTarget.parentFile!!.listFiles().orEmpty().size)

            assertThrows(IllegalStateException::class.java) {
                OfflineCacheManager.writeTextAtomically(File("no_parent_style.json"), "{}")
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun deleteOfflineStyleFileIfContainedHandlesBlankMissingDirectoriesAndTraversal() {
        val root = Files.createTempDirectory("contained_delete_behavior").toFile()
        try {
            val primaryDir = File(root, "primary").apply { mkdirs() }
            val legacyDir = File(root, "legacy").apply { mkdirs() }
            val outsideFile = File(root, "outside.json").apply { writeText("keep") }
            val dirInsidePrimary = File(primaryDir, "subdir.json").apply { mkdirs() }
            val primaryFile = File(primaryDir, "a.json").apply { writeText("{}") }
            val legacyFile = File(legacyDir, "b.json").apply { writeText("{}") }

            val allowed = listOf(primaryDir, legacyDir)
            assertFalse(OfflineCacheManager.deleteOfflineStyleFileIfContained("   ", allowed))
            assertFalse(
                OfflineCacheManager.deleteOfflineStyleFileIfContained(
                    File(primaryDir, "missing.json").absolutePath,
                    allowed,
                ),
            )
            assertFalse(OfflineCacheManager.deleteOfflineStyleFileIfContained(dirInsidePrimary.absolutePath, allowed))
            assertTrue(dirInsidePrimary.isDirectory)

            assertFalse(
                OfflineCacheManager.deleteOfflineStyleFileIfContained(
                    File(primaryDir, "../outside.json").path,
                    allowed,
                ),
            )
            assertTrue(outsideFile.exists())

            assertTrue(OfflineCacheManager.deleteOfflineStyleFileIfContained(primaryFile.absolutePath, allowed))
            assertFalse(primaryFile.exists())
            assertTrue(OfflineCacheManager.deleteOfflineStyleFileIfContained(legacyFile.absolutePath, allowed))
            assertFalse(legacyFile.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun loopbackUrlNormalizationPreservesOriginalPortWhenServerIsStopped() {
        OfflineStyleFileServer.stop()
        assertFalse(OfflineStyleFileServer.isRunning)

        assertEquals(
            "http://127.0.0.1:8765/offline_styles/abc.json",
            OfflineCacheManager.normalizeLoopbackStyleUrl("http://localhost:8765/offline_styles/abc.json"),
        )
        assertEquals(
            "http://127.0.0.1/offline_styles/abc.json",
            OfflineCacheManager.normalizeLoopbackStyleUrl("http://localhost/offline_styles/abc.json"),
        )
        assertEquals(
            "http://127.0.0.1:9123/offline_styles/abc.json",
            OfflineCacheManager.normalizeLoopbackStyleUrl("HTTP://LOCALHOST:9123/offline_styles/abc.json"),
        )
        assertEquals(
            "http://127.0.0.1:8765",
            OfflineCacheManager.normalizeLoopbackStyleUrl("http://localhost:8765"),
        )
        assertEquals(
            "http://127.0.0.1:${OfflineStyleFileServer.PORT}/offline_styles/0123abcd-ef.json",
            OfflineCacheManager.localOfflineStyleUrl("0123abcd-ef.json"),
        )
    }

    @Test
    fun cleanupAndOrphanSweepPreservePersistentBasemapFilesAndSubdirectories() {
        val manager = OfflineCacheManager(context)
        val basemapsDir = OfflineCacheManager.persistentBasemapsDir(context).apply { mkdirs() }
        val stylesDir = OfflineCacheManager.offlineStylesDir(context).apply { mkdirs() }
        val ephemeralDir = OfflineCacheManager.ephemeralTileCacheDir(context)

        val nestedEphemeral = File(ephemeralDir, "radar/6/12").apply { mkdirs() }
        val ephemeralTile = File(nestedEphemeral, "24.png").apply { writeText("tile") }
        val db = File(basemapsDir, "mbgl-offline.db").apply { writeText("db") }
        val dbWal = File(basemapsDir, "mbgl-offline.db-wal").apply { writeText("wal") }
        val keptStyle = File(stylesDir, "11111111-1111-1111-1111-111111111111.json").apply { writeText("{}") }
        val orphanStyle = File(stylesDir, "22222222-2222-2222-2222-222222222222.json").apply { writeText("{}") }
        val jsonNamedSubdir = File(stylesDir, "33333333-3333-3333-3333-333333333333.json").apply { mkdirs() }

        assertTrue(OfflineCacheManager.clearEphemeralTileCache(context))
        assertFalse(ephemeralTile.exists())
        assertFalse(ephemeralDir.exists())
        assertTrue(db.exists())
        assertTrue(dbWal.exists())

        // Non-canonical path with "./" must still match keptStyle; directories ending in .json are untouched.
        manager.sweepOrphanedStyleFiles(setOf(File(stylesDir, "./${keptStyle.name}").path))
        assertTrue(keptStyle.exists())
        assertFalse(orphanStyle.exists())
        assertTrue(jsonNamedSubdir.isDirectory)
        assertTrue(db.exists())
        assertTrue(dbWal.exists())
    }

    @Test
    fun createRegionRejectsBlankBaseUrlDuplicateLayerIdsAndCountsMinimumOneSource() {
        val smallBounds = OfflineBounds(38.9, -75.7, 39.1, -75.4)
        val manager = OfflineCacheManager(
            context = context,
            limits = OfflineCacheLimits(maxEstimatedTiles = 3L),
            diskSpaceChecker = { true },
        )

        val blankUrlErr = assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                manager.createRegion(
                    OfflineRegionRequest(
                        name = "Blank URL",
                        bounds = smallBounds,
                        baseStyleJson = """{"version":8,"layers":[]}""",
                        baseStyleUrl = "   ",
                        minZoom = 4.0,
                        maxZoom = 4.0,
                    ),
                )
            }
        }
        assertTrue(blankUrlErr.message.orEmpty().contains("Base style URL"))
        assertNotNull(manager.lastError.value)
        assertTrue(OfflineCacheManager.offlineStylesDir(context).listFiles().orEmpty().isEmpty())

        val duplicateSourceErr = assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                manager.createRegion(
                    OfflineRegionRequest(
                        name = "Dup Source",
                        bounds = smallBounds,
                        baseStyleJson = """{"version":8,"sources":{"radar-source":{"type":"raster"}},"layers":[]}""",
                        baseStyleUrl = STYLE_URL,
                        cacheableLayers = listOf(cacheableLayer("radar", CachePolicy.OFFLINE_CACHEABLE, enabled = true)),
                        minZoom = 4.0,
                        maxZoom = 4.0,
                    ),
                )
            }
        }
        assertTrue(duplicateSourceErr.message.orEmpty().contains("radar-source"))
        assertTrue(OfflineCacheManager.offlineStylesDir(context).listFiles().orEmpty().isEmpty())

        val duplicateLayerErr = assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                manager.createRegion(
                    OfflineRegionRequest(
                        name = "Dup Layer",
                        bounds = smallBounds,
                        baseStyleJson = """{"version":8,"sources":{},"layers":[{"id":"radar","type":"raster"}]}""",
                        baseStyleUrl = STYLE_URL,
                        cacheableLayers = listOf(cacheableLayer("radar", CachePolicy.OFFLINE_CACHEABLE, enabled = true)),
                        minZoom = 4.0,
                        maxZoom = 4.0,
                    ),
                )
            }
        }
        assertTrue(duplicateLayerErr.message.orEmpty().contains("radar"))
        assertTrue(OfflineCacheManager.offlineStylesDir(context).listFiles().orEmpty().isEmpty())

        // Style without "sources" key still counts minimum 1 source -> world at z1 = 4 tiles > 3 limit.
        val noSourcesTileErr = assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                manager.createRegion(
                    OfflineRegionRequest(
                        name = "No Sources",
                        bounds = OfflineBounds(-85.0, -180.0, 85.0, 180.0),
                        baseStyleJson = """{"version":8,"layers":[]}""",
                        baseStyleUrl = STYLE_URL,
                        minZoom = 1.0,
                        maxZoom = 1.0,
                    ),
                )
            }
        }
        assertTrue(noSourcesTileErr.message.orEmpty().contains("estimated 4 tiles exceeds the 3 tile limit"))
    }

    @Test
    fun statFsCreatesMissingBasemapsDirAndChecksExact150MiBBoundary() {
        val basemapsDir = OfflineCacheManager.persistentBasemapsDir(context)
        basemapsDir.deleteRecursively()
        assertFalse(basemapsDir.exists())

        val availableBytes = 160L * 1024L * 1024L
        val blocks = (availableBytes / ShadowStatFs.BLOCK_SIZE).toInt()
        ShadowStatFs.registerStats(basemapsDir.path, blocks, blocks, blocks)

        val tenMiB = 10L * 1024L * 1024L
        assertTrue(OfflineCacheManager.hasSufficientDiskSpace(context, requiredBytes = tenMiB))
        assertTrue(basemapsDir.exists())
        assertFalse(OfflineCacheManager.hasSufficientDiskSpace(context, requiredBytes = tenMiB + 1L))
    }

    @Test
    fun epochGuardAndLedgerEdgeCasesBehaveDeterministically() {
        val guard = RegionControlEpochGuard()
        assertEquals(0L, guard.currentEpoch(10L))
        assertTrue(guard.shouldActivate(10L, 0L))
        assertEquals(1L, guard.advance(10L))
        assertFalse(guard.shouldActivate(10L, 0L))
        assertTrue(guard.shouldActivate(10L, 1L))
        guard.clear()
        assertEquals(0L, guard.currentEpoch(10L))

        val unknownPreservingBytes = """{"name":"null","styleFile":"","styleUrl":"null","customKey":"keep-me"}""".encodeToByteArray()
        val decodedNulls = OfflineRegionMetadata.decode(55L, unknownPreservingBytes)
        assertEquals("Offline region 55", decodedNulls.name)
        assertNull(decodedNulls.styleFile)
        assertNull(decodedNulls.styleUrl)
        assertTrue(decodedNulls.wifiOnly)
        val migratedJson = JSONObject(decodedNulls.withStyleUrl("http://127.0.0.1:8765/offline_styles/a.json").decodeToString())
        assertEquals("keep-me", migratedJson.getString("customKey"))

        val rowA = OfflineRegionSummary(id = 1L, name = "Alpha", completedBytes = 400L, phase = OfflineRegionPhase.Complete)
        val ledger = OfflineRegionLedger.from(listOf(rowA))
        // Updating with identical row returns exact same ledger instance.
        assertSame(ledger, ledger.update(rowA))

        // Under budget -> no pauses.
        val underBudget = ledger.enforceBudget(limit = 500L, message = "Paused")
        assertTrue(underBudget.pause.isEmpty())
        assertSame(ledger, underBudget.ledger)

        // At/over budget with no active rows -> no pauses.
        val atBudgetNoActive = ledger.enforceBudget(limit = 400L, message = "Paused")
        assertTrue(atBudgetNoActive.pause.isEmpty())
        assertSame(ledger, atBudgetNoActive.ledger)

        // Inserting a brand-new row sorts and accumulates bytes.
        val rowB = OfflineRegionSummary(id = 2L, name = "aardvark", completedBytes = 250L, phase = OfflineRegionPhase.Idle)
        val inserted = ledger.update(rowB)
        assertEquals(listOf("aardvark", "Alpha"), inserted.rows.map { it.name })
        assertEquals(650L, inserted.bytes)
    }

    @Test
    fun createRegionEnforcesMaxBaseStyleJsonLengthAndFractionalZoomRounding() {
        var diskCheckerCalled = false
        val manager = OfflineCacheManager(
            context = context,
            limits = OfflineCacheLimits(maxEstimatedTiles = 20L),
            diskSpaceChecker = {
                diskCheckerCalled = true
                true
            },
        )
        val worldBounds = OfflineBounds(-85.051129, -180.0, 85.051129, 180.0)
        val oversizedStyleJson = buildString {
            append("""{"version":8,"sources":{},"layers":[],"padding":"""")
            repeat(OfflineStyleComposer.MAX_BASE_STYLE_JSON_CHARS) { append('a') }
            append(""""}""")
        }
        assertTrue(oversizedStyleJson.length > OfflineStyleComposer.MAX_BASE_STYLE_JSON_CHARS)

        val sizeError = assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                manager.createRegion(
                    OfflineRegionRequest(
                        name = "Oversized Style",
                        bounds = worldBounds,
                        baseStyleJson = oversizedStyleJson,
                        baseStyleUrl = STYLE_URL,
                        minZoom = 0.0,
                        maxZoom = 1.0,
                    ),
                )
            }
        }
        assertTrue(sizeError.message.orEmpty().contains("maximum allowed size"))
        assertFalse(diskCheckerCalled)
        assertNull(manager.lastError.value)
        assertTrue(OfflineCacheManager.offlineStylesDir(context).listFiles().orEmpty().isEmpty())

        // Fractional zooms floor(1.9)=1 and ceil(2.1)=3 expand to z1+z2+z3 = 4+16+64 = 84 tiles.
        val zoomError = assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                manager.createRegion(
                    OfflineRegionRequest(
                        name = "Fractional Zooms",
                        bounds = worldBounds,
                        baseStyleJson = MINIMAL_STYLE_JSON,
                        baseStyleUrl = STYLE_URL,
                        minZoom = 1.9,
                        maxZoom = 2.1,
                    ),
                )
            }
        }
        assertTrue(zoomError.message.orEmpty().contains("estimated 84 tiles exceeds the 20 tile limit"))
        assertFalse(diskCheckerCalled)
    }

    @Test
    fun createRegionFailsCleanlyWhenBasemapsOrStylesPathIsBlockedByFile() {
        val smallBounds = OfflineBounds(38.9, -75.7, 39.1, -75.4)
        val manager = OfflineCacheManager(context = context, diskSpaceChecker = { true })
        val request = OfflineRegionRequest(
            name = "Blocked Dir",
            bounds = smallBounds,
            baseStyleJson = MINIMAL_STYLE_JSON,
            baseStyleUrl = STYLE_URL,
            minZoom = 4.0,
            maxZoom = 4.0,
        )

        val basemapsPath = OfflineCacheManager.persistentBasemapsDir(context)
        basemapsPath.parentFile?.mkdirs()
        basemapsPath.writeText("blocker")

        val basemapsErr = assertThrows(IllegalStateException::class.java) {
            runBlocking { manager.createRegion(request) }
        }
        assertEquals("Unable to create persistent basemaps directory.", basemapsErr.message)
        assertEquals(basemapsErr.message, manager.lastError.value)

        assertTrue(basemapsPath.delete())
        assertTrue(basemapsPath.mkdirs())
        val stylesPath = OfflineCacheManager.offlineStylesDir(context)
        stylesPath.writeText("blocker")

        val stylesErr = assertThrows(IllegalStateException::class.java) {
            runBlocking { manager.createRegion(request) }
        }
        assertEquals("Unable to create offline style directory.", stylesErr.message)
        assertEquals(stylesErr.message, manager.lastError.value)
    }

    @Test
    fun writeTextAtomicallyCleansTempFilesOnMoveFailureAndDeleteContainedRejectsSubdirectories() {
        val root = Files.createTempDirectory("atomic_and_contained_edge").toFile()
        try {
            val fileAsParent = File(root, "file_parent").apply { writeText("not-a-dir") }
            val blockedParentErr = assertThrows(IllegalStateException::class.java) {
                OfflineCacheManager.writeTextAtomically(File(fileAsParent, "style.json"), "{}")
            }
            assertEquals("Unable to create offline style directory.", blockedParentErr.message)

            // Moving over a non-empty directory fails; catch block must remove the temp file.
            val moveParent = File(root, "move_parent").apply { mkdirs() }
            val nonEmptyTargetDir = File(moveParent, "target.json").apply { mkdirs() }
            val preservedChild = File(nonEmptyTargetDir, "keep.txt").apply { writeText("keep") }
            assertThrows(Exception::class.java) {
                OfflineCacheManager.writeTextAtomically(nonEmptyTargetDir, """{"version":8}""")
            }
            assertTrue(nonEmptyTargetDir.isDirectory)
            assertEquals("keep", preservedChild.readText())
            assertTrue(moveParent.listFiles().orEmpty().none { it.name.endsWith(".tmp") })

            // Containment checks direct parent directory equality, rejecting nested subdirectories.
            val primaryDir = File(root, "primary").apply { mkdirs() }
            val nestedDir = File(primaryDir, "nested").apply { mkdirs() }
            val nestedStyle = File(nestedDir, "child.json").apply { writeText("{}") }
            assertFalse(
                OfflineCacheManager.deleteOfflineStyleFileIfContained(
                    stylePath = nestedStyle.absolutePath,
                    allowedDirs = listOf(primaryDir),
                ),
            )
            assertTrue(nestedStyle.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    private fun cacheableLayer(
        id: String,
        policy: CachePolicy,
        enabled: Boolean,
    ) = MapLayerConfig(
        id = id,
        name = id,
        urlTemplate = "https://tiles.example/$id/{z}/{y}/{x}.png",
        type = MapLayerType.RASTER,
        cachePolicy = policy,
        enabled = enabled,
    )

    private companion object {
        const val STYLE_URL = "https://maps.example/styles/base/style.json"
        const val MINIMAL_STYLE_JSON = """{"version":8,"sources":{},"layers":[]}"""
    }
}
