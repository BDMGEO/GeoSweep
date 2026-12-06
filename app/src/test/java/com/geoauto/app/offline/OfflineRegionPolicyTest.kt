package com.geoauto.app.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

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
}
