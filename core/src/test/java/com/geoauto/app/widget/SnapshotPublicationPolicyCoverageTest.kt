package com.geoauto.app.widget

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotPublicationPolicyCoverageTest {
    @Test
    fun shouldKeepPreviousUsesDefaultOverlayRequestCountAndBasemapThreshold() {
        assertTrue(
            SnapshotPublicationPolicy.shouldKeepPrevious(
                tileRequestCount = 10,
                basemapSuccessCount = 4,
                overlaySuccessCount = 0,
                missingTiles = true,
                hasExistingFrame = true,
            ),
        )
        assertFalse(
            SnapshotPublicationPolicy.shouldKeepPrevious(
                tileRequestCount = 10,
                basemapSuccessCount = 5,
                overlaySuccessCount = 0,
                missingTiles = true,
                hasExistingFrame = true,
            ),
        )
    }

    @Test
    fun shouldKeepPreviousCoversAllLoadedZeroAndOverlayOnlyBranches() {
        assertTrue(
            SnapshotPublicationPolicy.shouldKeepPrevious(
                tileRequestCount = 4,
                basemapSuccessCount = 0,
                overlaySuccessCount = 0,
                missingTiles = true,
                hasExistingFrame = false,
                overlayRequestCount = 4,
            ),
        )
        assertFalse(
            SnapshotPublicationPolicy.shouldKeepPrevious(
                tileRequestCount = 4,
                basemapSuccessCount = 0,
                overlaySuccessCount = 3,
                missingTiles = true,
                hasExistingFrame = true,
                overlayRequestCount = 4,
            ),
        )
        assertTrue(
            SnapshotPublicationPolicy.shouldKeepPrevious(
                tileRequestCount = 4,
                basemapSuccessCount = 0,
                overlaySuccessCount = 1,
                missingTiles = true,
                hasExistingFrame = true,
                overlayRequestCount = 4,
            ),
        )
    }

    @Test
    fun shouldKeepPreviousPublishesWhenNoTilesAreMissingOrTileCountNonPositive() {
        assertFalse(
            SnapshotPublicationPolicy.shouldKeepPrevious(
                tileRequestCount = 10,
                basemapSuccessCount = 10,
                overlaySuccessCount = 0,
                missingTiles = false,
                hasExistingFrame = true,
                overlayRequestCount = 0,
            ),
        )
        assertFalse(
            SnapshotPublicationPolicy.shouldKeepPrevious(
                tileRequestCount = -1,
                basemapSuccessCount = 0,
                overlaySuccessCount = 0,
                missingTiles = true,
                hasExistingFrame = true,
                overlayRequestCount = 0,
            ),
        )
    }
}
