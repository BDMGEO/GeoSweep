package com.geoauto.app.ogc

import com.geoauto.app.map.ConusCoverageGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConusCoverageGuardTest {
    @Test
    fun acceptsPointsInsideAndOnConusBounds() {
        assertTrue(ConusCoverageGuard.isInsideConus(39.0707, -75.5602))
        assertTrue(ConusCoverageGuard.isInsideConus(24.0, -126.0))
        assertTrue(ConusCoverageGuard.isInsideConus(50.0, -66.0))
        assertNull(ConusCoverageGuard.coverageWarning(39.0707, -75.5602))
    }

    @Test
    fun rejectsPointsOutsideConusOrNonFinite() {
        assertFalse(ConusCoverageGuard.isInsideConus(23.99, -80.0))
        assertFalse(ConusCoverageGuard.isInsideConus(50.01, -80.0))
        assertFalse(ConusCoverageGuard.isInsideConus(40.0, -126.01))
        assertFalse(ConusCoverageGuard.isInsideConus(40.0, -65.99))
        assertFalse(ConusCoverageGuard.isInsideConus(51.5074, -0.1278))
        assertFalse(ConusCoverageGuard.isInsideConus(Double.NaN, -80.0))
        assertFalse(ConusCoverageGuard.isInsideConus(40.0, Double.POSITIVE_INFINITY))
        assertNotNull(ConusCoverageGuard.coverageWarning(51.5074, -0.1278))
    }
}
