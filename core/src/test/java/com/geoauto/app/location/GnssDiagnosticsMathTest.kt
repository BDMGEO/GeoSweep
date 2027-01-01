package com.geoauto.app.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GnssDiagnosticsMathTest {
    private fun signal(
        id: Int,
        elevation: Float,
        azimuth: Float,
        used: Boolean = true,
        cn0: Float = 40f,
        constellation: String = "GPS",
        carrier: Float? = 1_575_420_000f,
    ) = GnssSignal(constellation, id, cn0, elevation, azimuth, used, carrier)

    @Test
    fun countsSignalChannelsSeparatelyFromUniqueSatellites() {
        val signals = listOf(
            signal(1, 30f, 20f),
            signal(1, 30f, 20f, cn0 = 35f, carrier = 1_176_450_000f),
            signal(2, 45f, 120f, used = false),
            signal(1, 30f, 20f, constellation = "GALILEO"),
        )

        val result = GnssDiagnosticsMath.summarizeSignals(signals)

        assertEquals(4, result.signalChannels)
        assertEquals(3, result.usedSignalChannels)
        assertEquals(3, result.uniqueVisibleSvs)
        assertEquals(2, result.uniqueUsedSvs)
        assertEquals(2, result.visibleSvsByConstellation["GPS"])
        assertEquals(1, result.usedSvsByConstellation["GALILEO"])
    }

    @Test
    fun openSkyGeometryProducesFiniteDopAndStrongLockScore() {
        val signals = listOf(
            signal(1, 25f, 0f), signal(2, 35f, 90f), signal(3, 50f, 180f),
            signal(4, 65f, 270f), signal(5, 75f, 45f), signal(6, 40f, 225f),
        )

        val dop = GnssDiagnosticsMath.computeDop(signals)
        val score = GnssDiagnosticsMath.computeLockQualityScore(4f, 40f, 6, dop?.hdop, 1, 0f, false)

        assertNotNull(dop)
        assertTrue(dop!!.hdop.isFinite() && dop.hdop > 0.0)
        assertTrue(dop.pdop >= dop.hdop)
        assertTrue(score >= 50)
    }

    @Test
    fun obstructedWindowSignalsScoreBelowOpenSky() {
        val openScore = GnssDiagnosticsMath.computeLockQualityScore(4f, 40f, 6, 1.5, 1, 0f, false)
        val windowScore = GnssDiagnosticsMath.computeLockQualityScore(16f, 26.75f, 4, 4.5, 1, 0f, false)

        assertTrue(windowScore < openScore)
        assertTrue(windowScore in 0..100)
    }

    @Test
    fun fewerThanFourOrSingularSatellitesHaveNoDop() {
        val three = listOf(signal(1, 20f, 0f), signal(2, 30f, 120f), signal(3, 40f, 240f))
        val singular = listOf(
            signal(1, 30f, 90f), signal(2, 30f, 90f), signal(3, 30f, 90f), signal(4, 30f, 90f),
        )

        assertNull(GnssDiagnosticsMath.computeDop(three))
        assertNull(GnssDiagnosticsMath.computeDop(singular))
    }

    @Test
    fun urbanCanyonHasLowerLockScoreThanClearOpenSky() {
        assertTrue(
            GnssDiagnosticsMath.computeLockQualityScore(35f, 19.5f, 4, 5.5, 1, 0f, false) <
                GnssDiagnosticsMath.computeLockQualityScore(4f, 40f, 6, 1.2, 1, 0f, false),
        )
    }

    @Test
    fun lockQualityScoreMatchesDocumentedWeightsAndBounds() {
        assertEquals(100, GnssDiagnosticsMath.computeLockQualityScore(1.5f, 42f, 18, 0.8, 3, 0.5f, false))
        assertEquals(0, GnssDiagnosticsMath.computeLockQualityScore(60f, 15f, 3, 6.0, 1, 0f, false))
        // At the floor for precision/RF/geometry, diversity contributes 15% * 26.111... = 3.916..., truncated.
        assertEquals(3, GnssDiagnosticsMath.computeLockQualityScore(60f, 15f, 4, 6.0, 1, 0f, false))
        assertEquals(50, GnssDiagnosticsMath.computeLockQualityScore(1.5f, 42f, 18, 0.8, 3, 0.5f, true))
    }

    @Test
    fun dopFiltersInvalidAndUnavailableSbasGeometryBeforeSatelliteDeduplication() {
        val signals = listOf(
            signal(1, 35f, 400f), // Invalid duplicate must not shadow the valid record below.
            signal(1, 35f, 10f),
            signal(2, 45f, 100f),
            signal(3, 55f, 190f),
            signal(4, 65f, 280f),
            signal(99, 0f, 0f, constellation = "SBAS"), // Platform's unavailable GEO geometry.
        )

        assertNotNull(GnssDiagnosticsMath.computeDop(signals))
    }

    @Test
    fun accuracy95UsesRayleighPercentileRatioAndRejectsInvalidValues() {
        val accuracy95 = GnssDiagnosticsMath.accuracy95Meters(10f)

        assertNotNull(accuracy95)
        assertEquals(16.2f, accuracy95!!, 0.2f)
        assertNull(GnssDiagnosticsMath.accuracy95Meters(Float.NaN))
        assertNull(GnssDiagnosticsMath.accuracy95Meters(-1f))
    }

    @Test
    fun classifiesCommonRegionalSbasPrns() {
        assertEquals(SbasSystem.WAAS, GnssDiagnosticsMath.classifySbasPrn(131))
        assertEquals(SbasSystem.EGNOS, GnssDiagnosticsMath.classifySbasPrn(123))
        assertEquals(SbasSystem.GAGAN, GnssDiagnosticsMath.classifySbasPrn(139))
        assertEquals(SbasSystem.SOUTHPAN, GnssDiagnosticsMath.classifySbasPrn(122))
        assertEquals(SbasSystem.UNKNOWN, GnssDiagnosticsMath.classifySbasPrn(150))
    }
}
