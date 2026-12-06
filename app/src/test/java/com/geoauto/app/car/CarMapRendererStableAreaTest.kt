package com.geoauto.app.car

import org.junit.Assert.assertEquals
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
}
