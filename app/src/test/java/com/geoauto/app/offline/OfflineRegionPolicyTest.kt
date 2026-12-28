package com.geoauto.app.offline

import android.app.job.JobInfo
import androidx.work.BackoffPolicy
import androidx.work.NetworkType
import com.geoauto.app.temporal.TemporalCachePruneWorker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.nio.file.Files

class OfflineRegionPolicyTest {
    @Test
    fun offlineStyleUrlUsesMapLibreHttpCompatibleLoopbackAddress() {
        val uri = OfflineCacheManager.localOfflineStyleUrl("123e4567-e89b-12d3-a456-426614174000.json")
        val parsed = URI(uri)

        assertEquals("http", parsed.scheme)
        assertEquals("127.0.0.1", parsed.host)
        assertEquals(8765, parsed.port)
        assertTrue(parsed.path.endsWith("/offline_styles/123e4567-e89b-12d3-a456-426614174000.json"))
        assertThrows(IllegalArgumentException::class.java) {
            OfflineCacheManager.localOfflineStyleUrl("../secrets.json")
        }
    }

    @Test
    fun validatesRegionBoundsAndDownloadRequest() {
        OfflineBounds(-85.0, -180.0, 85.0, 180.0)
        OfflineRegionRequest(
            name = "Region",
            bounds = OfflineBounds(40.0, -80.0, 41.0, -79.0),
            baseStyleJson = """{"version":8,"sources":{},"layers":[]}""",
            baseStyleUrl = "https://maps.example/style.json"
        )

        assertThrows(IllegalArgumentException::class.java) {
            OfflineBounds(-86.0, -80.0, 41.0, -79.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            OfflineBounds(41.0, -80.0, 40.0, -79.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            OfflineRegionRequest(
                name = " ",
                bounds = OfflineBounds(40.0, -80.0, 41.0, -79.0),
                baseStyleJson = "{}",
                baseStyleUrl = "https://maps.example/style.json"
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            OfflineRegionRequest(
                name = "Region",
                bounds = OfflineBounds(40.0, -80.0, 41.0, -79.0),
                baseStyleJson = "{}",
                baseStyleUrl = "https://maps.example/style.json",
                maxZoom = 19.0
            )
        }
    }

    @Test
    fun offlineDownloadRequestDefaultsToUnmeteredAndCanOptIntoAnyNetwork() {
        val base = OfflineRegionRequest(
            name = "Region",
            bounds = OfflineBounds(40.0, -80.0, 41.0, -79.0),
            baseStyleJson = """{"version":8,"sources":{},"layers":[]}""",
            baseStyleUrl = "https://maps.example/style.json"
        )

        assertTrue(base.wifiUnmeteredOnly)
        assertFalse(base.copy(wifiUnmeteredOnly = false).wifiUnmeteredOnly)
    }

    @Test
    fun summaryProgressIsClampedAndCompleteStateIsIndependent() {
        val noResources = OfflineRegionSummary(id = 1, name = "Empty")
        val partial = OfflineRegionSummary(
            id = 2,
            name = "Partial",
            completedResources = 3,
            requiredResources = 4,
            completedTiles = 3,
            completedBytes = 12,
            isComplete = false,
            isActive = true
        )
        val overReported = partial.copy(
            completedResources = 100,
            requiredResources = 4
        )

        assertEquals(0f, noResources.progress)
        assertEquals(0.75f, partial.progress, 0.0001f)
        assertEquals(1f, overReported.progress)
        assertFalse(partial.isComplete)
        assertTrue(partial.isActive)
    }

    @Test
    fun estimateIsTilePyramidBasedAndHonorsZoomEndpoints() {
        val world = OfflineBounds(-85.051129, -180.0, 85.051129, 180.0)
        assertEquals(1L, OfflineCacheManager.estimateTileCount(world, 0, 0))
        assertEquals(4L, OfflineCacheManager.estimateTileCount(world, 1, 1))

        val point = OfflineBounds(40.0, -79.0001, 40.0001, -79.0)
        assertEquals(1L, OfflineCacheManager.estimateTileCount(point, 0, 0))
    }

    @Test
    fun validatesOfflineCacheLimits() {
        OfflineCacheLimits()
        assertThrows(IllegalArgumentException::class.java) {
            OfflineCacheLimits(maxRegions = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            OfflineCacheLimits(maxStoredBytes = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            OfflineCacheLimits(maxEstimatedTiles = 0)
        }
    }

    @Test
    fun normalizesLegacyLocalhostStyleUrlToNumericLoopback() {
        assertEquals(
            "http://127.0.0.1:8765/offline_styles/abc.json",
            OfflineCacheManager.normalizeLoopbackStyleUrl("http://localhost:8765/offline_styles/abc.json")
        )
        assertEquals(
            "http://127.0.0.1:8765/offline_styles/abc.json",
            OfflineCacheManager.normalizeLoopbackStyleUrl("HTTP://LOCALHOST:8765/offline_styles/abc.json")
        )
        assertEquals(
            "http://127.0.0.1/offline_styles/abc.json",
            OfflineCacheManager.normalizeLoopbackStyleUrl("http://localhost/offline_styles/abc.json")
        )
        assertEquals(
            "https://tiles.example/style.json",
            OfflineCacheManager.normalizeLoopbackStyleUrl("https://tiles.example/style.json")
        )
    }

    @Test
    fun diskSpaceGuardEnforces150MbHeadroom() {
        val headroom = OfflineCacheManager.DEFAULT_DISK_HEADROOM_BYTES
        assertEquals(150L * 1024L * 1024L, headroom)

        val required = 25L * 1024L * 1024L
        assertTrue(OfflineCacheManager.hasSufficientDiskSpace(required + headroom, required))
        assertFalse(OfflineCacheManager.hasSufficientDiskSpace(required + headroom - 1L, required))
        assertFalse(OfflineCacheManager.hasSufficientDiskSpace(Long.MAX_VALUE, Long.MAX_VALUE))
    }

    @Test
    fun downloadSchedulerComputesDeterministicJobIds() {
        assertEquals(
            OfflineDownloadScheduler.JOB_ID_BASE + 42,
            OfflineDownloadScheduler.jobIdForRegion(42L)
        )
        assertEquals(
            OfflineDownloadScheduler.JOB_ID_BASE + 0x12345,
            OfflineDownloadScheduler.jobIdForRegion(0x12345L)
        )
        val jobId = OfflineDownloadScheduler.jobIdForRegion(77L)
        OfflineDownloadScheduler.markCancelled(jobId)
        assertTrue(OfflineDownloadScheduler.consumeCancelled(jobId))
        assertFalse(OfflineDownloadScheduler.consumeCancelled(jobId))
    }

    @Test
    fun offlineSchedulerMapsUnmeteredPreferenceToRequiredNetworkType() {
        assertEquals(
            JobInfo.NETWORK_TYPE_UNMETERED,
            OfflineDownloadScheduler.requiredNetworkType(wifiUnmeteredOnly = true)
        )
        assertEquals(
            JobInfo.NETWORK_TYPE_ANY,
            OfflineDownloadScheduler.requiredNetworkType(wifiUnmeteredOnly = false)
        )
    }

    @Test
    fun offlineDownloadStallGuardBoundsStartupAndResetsOnProgress() {
        val startupGuard = OfflineDownloadStallGuard(startedAtMs = 1_000L)
        assertFalse(startupGuard.isStalled(30_999L, isActive = false, completedResources = 0L))
        assertTrue(startupGuard.isStalled(31_000L, isActive = false, completedResources = 0L))

        val progressGuard = OfflineDownloadStallGuard(
            startedAtMs = 1_000L,
            startupTimeoutMs = 10_000L,
            noProgressTimeoutMs = 20_000L
        )
        assertFalse(progressGuard.isStalled(1_000L, isActive = true, completedResources = 0L))
        assertFalse(progressGuard.isStalled(15_000L, isActive = true, completedResources = 1L))
        assertFalse(progressGuard.isStalled(34_999L, isActive = true, completedResources = 1L))
        assertTrue(progressGuard.isStalled(35_000L, isActive = true, completedResources = 1L))
    }

    @Test
    fun deleteOfflineStyleFileIfContainedBlocksTraversalAndDeletesAllowedFiles() {
        val root = Files.createTempDirectory("offline_style_delete_test").toFile()
        try {
            val allowedDir = File(root, "offline_styles").apply { mkdirs() }
            val outsideFile = File(root, "secret.json").apply { writeText("keep") }
            val insideFile = File(allowedDir, "123e4567-e89b-12d3-a456-426614174000.json").apply {
                writeText("{}")
            }

            assertFalse(
                OfflineCacheManager.deleteOfflineStyleFileIfContained(
                    File(allowedDir, "../secret.json").path,
                    listOf(allowedDir)
                )
            )
            assertTrue(outsideFile.exists())

            assertTrue(
                OfflineCacheManager.deleteOfflineStyleFileIfContained(
                    insideFile.absolutePath,
                    listOf(allowedDir)
                )
            )
            assertFalse(insideFile.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun writeTextAtomicallyPersistsContentWithoutLeavingTempFile() {
        val root = Files.createTempDirectory("offline_style_atomic_test").toFile()
        try {
            val target = File(root, "style.json")
            OfflineCacheManager.writeTextAtomically(target, """{"version":8}""")
            assertEquals("""{"version":8}""", target.readText(Charsets.UTF_8))
            assertFalse(File(root, "style.json.tmp").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun offlineStyleFileServerBoundsRequestLineAndHeaderCount() {
        val valid = "GET /offline_styles/abc.json HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n"
        assertEquals(
            "GET" to "/offline_styles/abc.json",
            OfflineStyleFileServer.readBoundedHttpRequest(ByteArrayInputStream(valid.toByteArray(Charsets.US_ASCII)))
        )

        val oversizedLine = "GET /" + "a".repeat(OfflineStyleFileServer.MAX_REQUEST_LINE_BYTES + 10) + " HTTP/1.1\r\n\r\n"
        assertNull(
            OfflineStyleFileServer.readBoundedHttpRequest(ByteArrayInputStream(oversizedLine.toByteArray(Charsets.US_ASCII)))
        )

        val tooManyHeaders = buildString {
            append("GET /offline_styles/abc.json HTTP/1.1\r\n")
            repeat(OfflineStyleFileServer.MAX_HEADER_LINES + 1) { idx ->
                append("X-Header-$idx: value\r\n")
            }
            append("\r\n")
        }
        assertNull(
            OfflineStyleFileServer.readBoundedHttpRequest(ByteArrayInputStream(tooManyHeaders.toByteArray(Charsets.US_ASCII)))
        )
    }

    @Test
    fun offlineStyleServerKeepsPersistedPortWhenBindIsOccupied() {
        OfflineStyleFileServer.stop()
        val directory = Files.createTempDirectory("offline_style_port_conflict").toFile()
        val persistedStyle = File(directory, "123e4567-e89b-12d3-a456-426614174000.json")
            .apply { writeText("{}") }
        val blocker = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), 0), 1)
        }
        try {
            assertFalse(OfflineStyleFileServer.start(directory, port = blocker.localPort))
            assertFalse(OfflineStyleFileServer.isRunning)
            assertTrue(OfflineStyleFileServer.lastStartError.orEmpty().contains("saved regions remain available"))
            assertEquals(
                8765,
                URI(OfflineCacheManager.localOfflineStyleUrl(persistedStyle.name)).port
            )
            assertTrue(persistedStyle.isFile)
        } finally {
            blocker.close()
            OfflineStyleFileServer.stop()
            directory.deleteRecursively()
        }
    }

    @Test
    fun offlineStyleServerBoundsConcurrentClientsAndStopsCleanly() {
        OfflineStyleFileServer.stop()
        val directory = Files.createTempDirectory("offline_style_clients").toFile()
        val clients = mutableListOf<Socket>()
        val style = File(directory, "123e4567-e89b-12d3-a456-426614174000.json").apply { writeText("{}") }
        val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        fun requestStyle(port: Int) {
            Socket(loopback, port).use { client ->
                client.soTimeout = 5000
                client.getOutputStream().write(
                    "GET /offline_styles/${style.name} HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n".toByteArray(Charsets.US_ASCII)
                )
                val response = client.getInputStream().bufferedReader().readText()
                assertTrue(response.startsWith("HTTP/1.1 200 OK\r\n"))
                assertTrue(response.endsWith("\r\n\r\n{}"))
            }
        }
        try {
            val started = OfflineStyleFileServer.start(directory, port = 0)
            assertTrue(OfflineStyleFileServer.lastStartError, started)
            val boundPort = OfflineStyleFileServer.localPort
            assertTrue(boundPort > 0)
            // A completed HTTP exchange leaves a server-side TCP connection in TIME_WAIT.
            requestStyle(boundPort)
            // Wait for the completed request's worker task to release its pool slot before saturating.
            var drainWaitCount = 0
            while (OfflineStyleFileServer.activeClientCount > 0 && drainWaitCount < 120) {
                Thread.sleep(25L)
                drainWaitCount++
            }
            assertEquals(0, OfflineStyleFileServer.activeClientCount)
            repeat(OfflineStyleFileServer.MAX_CONCURRENT_CLIENTS + OfflineStyleFileServer.MAX_QUEUED_CLIENTS + 4) {
                clients += Socket(loopback, boundPort)
            }
            var waitCount = 0
            val expectedCapacity = OfflineStyleFileServer.MAX_CONCURRENT_CLIENTS +
                OfflineStyleFileServer.MAX_QUEUED_CLIENTS
            while (OfflineStyleFileServer.activeClientCount < expectedCapacity && waitCount < 120) {
                Thread.sleep(25L)
                waitCount++
            }
            assertEquals(expectedCapacity, OfflineStyleFileServer.activeClientCount)
            OfflineStyleFileServer.stop()
            assertFalse(OfflineStyleFileServer.isRunning)
            assertEquals(0, OfflineStyleFileServer.activeClientCount)
            val restarted = OfflineStyleFileServer.start(directory, port = 0)
            assertTrue(OfflineStyleFileServer.lastStartError, restarted)
            assertTrue(OfflineStyleFileServer.isRunning)
            val restartedPort = OfflineStyleFileServer.localPort
            assertTrue(restartedPort > 0)
            requestStyle(restartedPort)
        } finally {
            clients.forEach { runCatching { it.close() } }
            OfflineStyleFileServer.stop()
            assertEquals(0, OfflineStyleFileServer.activeClientCount)
            directory.deleteRecursively()
        }
    }

    @Test
    fun regionControlEpochGuardPreventsStaleResumeAfterPause() {
        val guard = RegionControlEpochGuard()
        val regionA = 1L
        val regionB = 2L

        val initialA = guard.currentEpoch(regionA)
        val initialB = guard.currentEpoch(regionB)
        assertTrue(guard.shouldActivate(regionA, initialA))
        assertTrue(guard.shouldActivate(regionB, initialB))

        // Simulated pauseFromDownloadJob racing with an in-flight resume for regionA.
        val afterPauseA = guard.advance(regionA)
        assertFalse(guard.shouldActivate(regionA, initialA))
        assertTrue(guard.shouldActivate(regionA, afterPauseA))
        // Other regions remain unaffected.
        assertTrue(guard.shouldActivate(regionB, initialB))

        // Resetting clears tracked epochs.
        guard.clear()
        assertEquals(0L, guard.currentEpoch(regionA))
        assertTrue(guard.shouldActivate(regionA, 0L))
    }

    @Test
    fun downloadSchedulerTracksCancelledStateAndEvictsOldestWhenBounded() {
        val baseId = 90_000
        try {
            assertFalse(OfflineDownloadScheduler.isCancelled(baseId))
            OfflineDownloadScheduler.markCancelled(baseId)
            assertTrue(OfflineDownloadScheduler.isCancelled(baseId))
            assertTrue(OfflineDownloadScheduler.consumeCancelled(baseId))
            assertFalse(OfflineDownloadScheduler.isCancelled(baseId))

            // Fill past the 256-entry bound and confirm FIFO eviction keeps newer entries.
            for (i in 0 until 260) {
                OfflineDownloadScheduler.markCancelled(baseId + i)
            }
            assertFalse(OfflineDownloadScheduler.isCancelled(baseId))
            assertFalse(OfflineDownloadScheduler.isCancelled(baseId + 3))
            assertTrue(OfflineDownloadScheduler.isCancelled(baseId + 4))
            assertTrue(OfflineDownloadScheduler.isCancelled(baseId + 259))
        } finally {
            for (i in 0 until 260) {
                OfflineDownloadScheduler.consumeCancelled(baseId + i)
            }
        }
    }

    @Test
    fun downloadSchedulerGenerationPreventsStaleStopFromAffectingReplacementJob() {
        val jobId = 95_001
        val otherJobId = 95_002
        try {
            val gen1 = OfflineDownloadScheduler.recordScheduled(jobId)
            val otherGen = OfflineDownloadScheduler.recordScheduled(otherJobId)
            assertEquals(gen1, OfflineDownloadScheduler.currentGeneration(jobId))
            assertFalse(OfflineDownloadScheduler.isGenerationSuperseded(jobId, gen1))
            assertFalse(OfflineDownloadScheduler.isGenerationSuperseded(jobId, null))

            // Cancel followed quickly by re-schedule before the old job's onStopJob runs.
            OfflineDownloadScheduler.markCancelled(jobId)
            assertTrue(OfflineDownloadScheduler.isCancelled(jobId))
            val gen2 = OfflineDownloadScheduler.recordScheduled(jobId)
            assertFalse(OfflineDownloadScheduler.isCancelled(jobId))
            assertEquals(gen1 + 1L, gen2)

            // Old job (gen1) is now superseded; replacement (gen2) and other jobs are not.
            assertTrue(OfflineDownloadScheduler.isGenerationSuperseded(jobId, gen1))
            assertFalse(OfflineDownloadScheduler.isGenerationSuperseded(jobId, gen2))
            assertFalse(OfflineDownloadScheduler.isGenerationSuperseded(otherJobId, otherGen))
        } finally {
            OfflineDownloadScheduler.consumeCancelled(jobId)
            OfflineDownloadScheduler.consumeCancelled(otherJobId)
        }
    }

    @Test
    fun offlineDownloadWorkRequestUsesUnmeteredBatteryNotLowAndExponentialBackoff() {
        val unmetered = OfflineDownloadScheduler.buildWorkRequest(
            regionId = 42L,
            regionName = "Test Region",
            estimatedBytes = 1024L,
            wifiUnmeteredOnly = true
        )
        assertEquals(NetworkType.UNMETERED, unmetered.workSpec.constraints.requiredNetworkType)
        assertTrue(unmetered.workSpec.constraints.requiresBatteryNotLow())
        assertEquals(BackoffPolicy.EXPONENTIAL, unmetered.workSpec.backoffPolicy)
        assertEquals(
            OfflineDownloadScheduler.DEFAULT_BACKOFF_DELAY_SECONDS * 1_000L,
            unmetered.workSpec.backoffDelayDuration
        )
        assertEquals("geosweep_offline_download_42", OfflineDownloadScheduler.uniqueWorkNameForRegion(42L))

        val connected = OfflineDownloadScheduler.buildConstraints(wifiUnmeteredOnly = false)
        assertEquals(NetworkType.CONNECTED, connected.requiredNetworkType)
        assertTrue(connected.requiresBatteryNotLow())

        val pruneRequest = TemporalCachePruneWorker.buildWorkRequest()
        assertTrue(pruneRequest.workSpec.constraints.requiresBatteryNotLow())
        assertEquals(BackoffPolicy.EXPONENTIAL, pruneRequest.workSpec.backoffPolicy)
    }
}
