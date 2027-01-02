package com.geoauto.app.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarMapRendererStableAreaTest {
    @Test
    fun noStableAreaProducesNoInsets() {
        assertEquals(
            StableInsets(0, 0, 0, 0),
            calculateStableInsets(1920, 1080, null, null, null, null)
        )
    }

    @Test
    fun stableAreaConvertsBoundsToMapInsets() {
        assertEquals(
            StableInsets(120, 80, 180, 60),
            calculateStableInsets(
                width = 1920,
                height = 1080,
                stableLeft = 120,
                stableTop = 80,
                stableRight = 180,
                stableBottom = 60
            )
        )
    }

    @Test
    fun coolwalkSplitStableAreaKeepsProjectedMapInsideHostContentBounds() {
        val insets = calculateStableInsets(
            width = 1280,
            height = 720,
            stableLeft = 48,
            stableTop = 60,
            stableRight = 640,
            stableBottom = 52,
        )

        assertEquals(StableInsets(48, 60, 640, 52), insets)
        assertTrue(insets.left + insets.right < 1280)
        assertTrue(insets.top + insets.bottom < 720)
    }

    @Test
    fun conflictingInsetsRemainWithinSurface() {
        assertEquals(
            StableInsets(500, 300, 500, 400),
            calculateStableInsets(
                width = 1000,
                height = 700,
                stableLeft = 700,
                stableTop = 400,
                stableRight = 500,
                stableBottom = 400
            )
        )
    }

    @Test
    fun invalidSurfaceSizeProducesNoInsets() {
        assertEquals(
            StableInsets(0, 0, 0, 0),
            calculateStableInsets(0, 1080, 100, 50, 100, 50)
        )
    }

    @Test
    fun styleRetryExecutesOnlyWhenGenerationAndThemeStillMatch() {
        assertTrue(
            shouldExecuteStyleRetry(
                closed = false,
                retryMapGeneration = 1,
                currentMapGeneration = 1,
                hasActiveStyle = false,
                retryRequestGeneration = 2L,
                currentRequestGeneration = 2L,
                retryIsDarkMode = true,
                appliedStyleIsDark = true,
                currentIsDarkMode = true
            )
        )
        assertFalse(
            shouldExecuteStyleRetry(
                closed = false,
                retryMapGeneration = 1,
                currentMapGeneration = 1,
                hasActiveStyle = false,
                retryRequestGeneration = 2L,
                currentRequestGeneration = 3L,
                retryIsDarkMode = true,
                appliedStyleIsDark = true,
                currentIsDarkMode = true
            )
        )
        assertFalse(
            shouldExecuteStyleRetry(
                closed = false,
                retryMapGeneration = 1,
                currentMapGeneration = 1,
                hasActiveStyle = false,
                retryRequestGeneration = 2L,
                currentRequestGeneration = 2L,
                retryIsDarkMode = true,
                appliedStyleIsDark = false,
                currentIsDarkMode = false
            )
        )
        assertFalse(
            shouldExecuteStyleRetry(
                closed = false,
                retryMapGeneration = 1,
                currentMapGeneration = 2,
                hasActiveStyle = false,
                retryRequestGeneration = 2L,
                currentRequestGeneration = 2L,
                retryIsDarkMode = true,
                appliedStyleIsDark = true,
                currentIsDarkMode = true
            )
        )
        assertFalse(
            shouldExecuteStyleRetry(
                closed = false,
                retryMapGeneration = 1,
                currentMapGeneration = 1,
                hasActiveStyle = true,
                retryRequestGeneration = 2L,
                currentRequestGeneration = 2L,
                retryIsDarkMode = true,
                appliedStyleIsDark = true,
                currentIsDarkMode = true
            )
        )
        assertFalse(
            shouldExecuteStyleRetry(
                closed = true,
                retryMapGeneration = 1,
                currentMapGeneration = 1,
                hasActiveStyle = false,
                retryRequestGeneration = 2L,
                currentRequestGeneration = 2L,
                retryIsDarkMode = true,
                appliedStyleIsDark = true,
                currentIsDarkMode = true
            )
        )
    }
}
