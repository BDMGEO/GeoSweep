package com.geoauto.app.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GnssIntegrityTest {
    @Test
    fun ordinaryAgcAdjustmentWithoutCn0DropDoesNotLookLikeRfIntegrityEvent() {
        val samples = listOf(
            GnssRfSample(1_000, 35f, -10.0),
            GnssRfSample(2_000, 35f, -10.0),
            GnssRfSample(3_000, 34f, -5.0),
        )

        assertNull(GnssIntegrity.rfTransient(samples))
    }

    @Test
    fun concurrentAgcShiftAndCn0DropIsReportedAsTransient() {
        val samples = listOf(
            GnssRfSample(1_000, 36f, -10.0),
            GnssRfSample(2_000, 36f, -10.0),
            GnssRfSample(3_000, 28f, -5.0),
        )

        val transient = GnssIntegrity.rfTransient(samples)

        assertNotNull(transient)
        assertEquals(5.0, transient!!.first, 0.001)
        assertEquals(-8.0, transient.second.toDouble(), 0.001)
    }

    @Test
    fun clockOffsetResidualSubtractsExpectedDrift() {
        val residual = GnssIntegrity.clockOffsetResidualNs(
            GnssClockSample(10_000, 1_000.0, 20.0),
            GnssClockSample(12_000, 1_045.0, 20.0),
        )

        assertEquals(5.0, residual!!, 0.001)
        assertNull(GnssIntegrity.clockOffsetResidualNs(null, GnssClockSample(12_000, 1.0, null)))
    }

    @Test
    fun navigationUtcOffsetRequiresFullBiasAndLeapSecondsAndDetectsJumps() {
        val offset = GnssIntegrity.navigationUtcOffsetMillis(
            timeNanos = 20_000_000_000L,
            fullBiasNanos = 0L,
            biasNanos = 0.0,
            leapSeconds = 18,
            androidWallClockMillis = 315_964_803_000L,
        )

        assertEquals(-1_000.0, offset!!, 0.001)
        assertNull(GnssIntegrity.navigationUtcOffsetMillis(20L, null, 0.0, 18, 0L))
        assertNull(GnssIntegrity.navigationUtcOffsetMillis(20L, 0L, null, null, 0L))
        assertNull(GnssIntegrity.navigationUtcOffsetJumpMillis(-10.0, 100.0))
        assertEquals(300.0, GnssIntegrity.navigationUtcOffsetJumpMillis(-10.0, 290.0)!!, 0.001)
    }

    @Test
    fun reportsOnlyFreshIndependentGpsAndNetworkDiscrepancies() {
        val gps = IntegrityPositionFix("gps", 40.0, -105.0, 5f, 90_000, false)
        val network = IntegrityPositionFix("network", 40.01, -105.0, 8f, 95_000, false)
        val distance = GnssIntegrity.independentNetworkGpsDistanceMeters(gps, network, 100_000)

        assertNotNull(distance)
        assertTrue(distance!! > 1_000.0)
        assertNull(GnssIntegrity.independentNetworkGpsDistanceMeters(gps, network.copy(elapsedRealtimeMs = 1_000), 100_000))
        assertNull(GnssIntegrity.independentNetworkGpsDistanceMeters(gps, network.copy(provider = "fused"), 100_000))
    }

    @Test
    fun mockLocationSuppressesIntegrityAlerts() {
        val result = GnssIntegrity.evaluate(
            rfHistory = listOf(
                GnssRfSample(1_000, 36f, -10.0),
                GnssRfSample(2_000, 36f, -10.0),
                GnssRfSample(3_000, 28f, -5.0),
            ),
            previousClock = GnssClockSample(10_000, 1_000.0, 0.0),
            currentClock = GnssClockSample(12_000, 10_000.0, 0.0),
            gpsFix = IntegrityPositionFix("gps", 40.0, -105.0, 5f, 98_000, false),
            networkFix = IntegrityPositionFix("network", 40.01, -105.0, 8f, 98_000, false),
            signalSamples = listOf(GnssSignalIntegritySample(false, false, true)),
            nowElapsedRealtimeMs = 100_000,
            isMockLocation = true,
        )

        assertTrue(result.alerts.isEmpty())
        assertTrue(result.alertsSuppressedForMock)
        assertEquals(1, result.multipathCount)
    }

    @Test
    fun evaluationSurfacesIndependentFixAndClockAlertsTogether() {
        val result = GnssIntegrity.evaluate(
            previousClock = GnssClockSample(10_000, 1_000.0, 0.0),
            currentClock = GnssClockSample(12_000, 3_000.0, 0.0),
            previousNavigationUtcOffsetMs = -20.0,
            currentNavigationUtcOffsetMs = 400.0,
            gpsFix = IntegrityPositionFix("gps", 40.0, -105.0, 4f, 98_000, false),
            networkFix = IntegrityPositionFix("network", 40.01, -105.0, 5f, 98_500, false),
            nowElapsedRealtimeMs = 100_000,
        )

        assertEquals(420.0, result.navigationTimeOffsetDeltaMs!!, 0.001)
        assertTrue(result.alerts.any { it.kind == GnssIntegrityAlertKind.CLOCK_OFFSET_JUMP })
        assertTrue(result.alerts.any { it.kind == GnssIntegrityAlertKind.NAVIGATION_TIME_OFFSET_JUMP })
        assertTrue(result.alerts.any { it.kind == GnssIntegrityAlertKind.NETWORK_GPS_DISAGREEMENT })
    }

    @Test
    fun aggregatesAdrPhaseAndMultipathTelemetry() {
        val result = GnssIntegrity.aggregateSignals(
            listOf(
                GnssSignalIntegritySample(adrValid = true, carrierPhaseValid = true, multipathDetected = false),
                GnssSignalIntegritySample(adrValid = false, carrierPhaseValid = false, multipathDetected = true),
                GnssSignalIntegritySample(adrValid = true, carrierPhaseValid = false, multipathDetected = true),
            ),
        )

        assertEquals(2, result.adrValidCount)
        assertEquals(1, result.phaseValidCount)
        assertEquals(2, result.multipathCount)
        assertEquals(3, result.measurementCount)
        assertTrue(result.alerts.any { it.kind == GnssIntegrityAlertKind.MULTIPATH })
        assertTrue(result.alerts.any { it.kind == GnssIntegrityAlertKind.CARRIER_PHASE_DEGRADED })
    }
}
