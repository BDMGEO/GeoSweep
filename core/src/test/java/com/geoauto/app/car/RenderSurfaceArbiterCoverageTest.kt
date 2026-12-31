package com.geoauto.app.car

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderSurfaceArbiterCoverageTest {
    @Test
    fun initialStateIsInactive() {
        val arbiter = RenderSurfaceArbiter()

        assertFalse(arbiter.isCarSurfaceActive.value)
    }

    @Test
    fun onCarSurfaceAvailableAndDestroyedToggleState() {
        val arbiter = RenderSurfaceArbiter()

        arbiter.onCarSurfaceAvailable()
        assertTrue(arbiter.isCarSurfaceActive.value)

        arbiter.onCarSurfaceAvailable()
        assertTrue(arbiter.isCarSurfaceActive.value)

        arbiter.onCarSurfaceDestroyed()
        assertFalse(arbiter.isCarSurfaceActive.value)

        arbiter.onCarSurfaceDestroyed()
        assertFalse(arbiter.isCarSurfaceActive.value)
    }

    @Test
    fun separateInstancesMaintainIndependentState() {
        val first = RenderSurfaceArbiter()
        val second = RenderSurfaceArbiter()

        first.onCarSurfaceAvailable()

        assertTrue(first.isCarSurfaceActive.value)
        assertFalse(second.isCarSurfaceActive.value)
    }

    @Test
    fun defaultSingletonTracksCarSurfaceLifecycle() {
        val defaultArbiter = RenderSurfaceArbiter.Default
        assertSame(defaultArbiter, RenderSurfaceArbiter.Default)
        assertNotSame(defaultArbiter, RenderSurfaceArbiter())

        defaultArbiter.onCarSurfaceDestroyed()
        assertFalse(defaultArbiter.isCarSurfaceActive.value)

        try {
            defaultArbiter.onCarSurfaceAvailable()
            assertTrue(defaultArbiter.isCarSurfaceActive.value)
        } finally {
            defaultArbiter.onCarSurfaceDestroyed()
            assertFalse(defaultArbiter.isCarSurfaceActive.value)
        }
    }
}
