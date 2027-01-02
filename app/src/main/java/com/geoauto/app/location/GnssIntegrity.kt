package com.geoauto.app.location

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class GnssIntegrityAlertKind {
    RF_TRANSIENT,
    CLOCK_OFFSET_JUMP,
    NETWORK_GPS_DISAGREEMENT,
    NAVIGATION_TIME_OFFSET_JUMP,
    MULTIPATH,
    CARRIER_PHASE_DEGRADED,
}

enum class GnssIntegritySeverity { INFO, CAUTION, WARNING }

data class GnssIntegrityAlert(
    val kind: GnssIntegrityAlertKind,
    val severity: GnssIntegritySeverity,
    val title: String,
    val detail: String,
)

data class GnssRfSample(
    val elapsedRealtimeMs: Long,
    val meanCn0DbHz: Float?,
    val meanAgcDb: Double?,
)

data class GnssClockSample(
    val elapsedRealtimeMs: Long,
    val biasNs: Double?,
    val driftNsPerSecond: Double?,
)

data class IntegrityPositionFix(
    val provider: String?,
    val latitudeDeg: Double,
    val longitudeDeg: Double,
    val accuracyMeters: Float?,
    val elapsedRealtimeMs: Long,
    val isMock: Boolean,
)

/** Android measurement flags normalized by the callback into integrity-relevant booleans. */
data class GnssSignalIntegritySample(
    val adrValid: Boolean,
    val carrierPhaseValid: Boolean,
    val multipathDetected: Boolean,
)

data class GnssIntegrityTelemetry(
    val alerts: List<GnssIntegrityAlert> = emptyList(),
    val agcDeltaDb: Double? = null,
    val cn0DeltaDbHz: Float? = null,
    val clockResidualNs: Double? = null,
    val navigationTimeOffsetMs: Double? = null,
    val navigationTimeOffsetDeltaMs: Double? = null,
    val networkGpsDistanceMeters: Double? = null,
    val adrValidCount: Int = 0,
    val phaseValidCount: Int = 0,
    val multipathCount: Int = 0,
    val measurementCount: Int = 0,
    val alertsSuppressedForMock: Boolean = false,
)

/** Small deterministic integrity calculations; no coordinates are retained or exported here. */
@Suppress("TooManyFunctions")
object GnssIntegrity {
    private const val RF_MIN_SAMPLES = 3
    private const val RF_AGC_TRANSIENT_DB = 3.0
    private const val RF_CN0_DROP_DB_HZ = 5f
    private const val MAX_FIX_AGE_MS = 30_000L
    private const val CLOCK_JUMP_THRESHOLD_NS = 1_000.0
    private const val NAVIGATION_OFFSET_JUMP_THRESHOLD_MS = 250.0
    private const val GPS_EPOCH_UNIX_MILLIS = 315_964_800_000.0

    /**
     * Compares the newest RF sample with the median of the preceding window. AGC movement
     * alone is normal receiver gain control; it is surfaced only alongside a material C/N0 drop.
     */
    private const val MILLIS_PER_SECOND = 1_000.0

    fun rfTransient(samples: List<GnssRfSample>): Pair<Double, Float>? {
        val usable = samples.filter { it.meanAgcDb?.isFinite() == true && it.meanCn0DbHz?.isFinite() == true }
            .sortedBy { it.elapsedRealtimeMs }
        if (usable.size < RF_MIN_SAMPLES) return null
        val current = usable.last()
        val baseline = usable.dropLast(1)
        val agcBaseline = median(baseline.mapNotNull { it.meanAgcDb })
        val cn0Baseline = median(baseline.mapNotNull { it.meanCn0DbHz?.toDouble() })
        val agcDelta = current.meanAgcDb!! - agcBaseline
        val cn0Delta = current.meanCn0DbHz!! - cn0Baseline.toFloat()
        return if (abs(agcDelta) >= RF_AGC_TRANSIENT_DB && cn0Delta <= -RF_CN0_DROP_DB_HZ) {
            agcDelta to cn0Delta
        } else {
            null
        }
    }

    /** Bias change after subtracting the prior reported drift over the elapsed interval. */
    @Suppress("ReturnCount")
    fun clockOffsetResidualNs(previous: GnssClockSample?, current: GnssClockSample): Double? {
        val oldBias = previous?.biasNs?.takeIf { it.isFinite() } ?: return null
        val newBias = current.biasNs?.takeIf { it.isFinite() } ?: return null
        val elapsedSeconds = (current.elapsedRealtimeMs - previous.elapsedRealtimeMs) / MILLIS_PER_SECOND
        if (elapsedSeconds <= 0.0) return null
        val drift = previous.driftNsPerSecond?.takeIf { it.isFinite() } ?: 0.0
        return (newBias - oldBias) - drift * elapsedSeconds
    }

    /**
     * Calculates GNSS-derived UTC offset from Android wall time. Full bias and leap seconds
     * are required because without either the GNSS epoch cannot be placed on the UTC timeline.
     */
    @Suppress("ReturnCount", "MagicNumber")
    fun navigationUtcOffsetMillis(
        timeNanos: Long,
        fullBiasNanos: Long?,
        biasNanos: Double?,
        leapSeconds: Int?,
        androidWallClockMillis: Long,
    ): Double? {
        val fullBias = fullBiasNanos ?: return null
        val leap = leapSeconds ?: return null
        val bias = biasNanos?.takeIf { it.isFinite() } ?: 0.0
        val gpsNanosSinceEpoch = timeNanos.toDouble() - fullBias.toDouble() - bias
        val gnssUtcMillis = GPS_EPOCH_UNIX_MILLIS + gpsNanosSinceEpoch / 1_000_000.0 - leap * 1_000.0
        return (gnssUtcMillis - androidWallClockMillis).takeIf(Double::isFinite)
    }

    /** Returns the change in GNSS-to-wall offset only when it exceeds the jump threshold. */
    @Suppress("ReturnCount")
    fun navigationUtcOffsetJumpMillis(previousOffsetMs: Double?, currentOffsetMs: Double?): Double? {
        val previous = previousOffsetMs?.takeIf { it.isFinite() } ?: return null
        val current = currentOffsetMs?.takeIf { it.isFinite() } ?: return null
        val delta = current - previous
        return delta.takeIf { abs(it) >= NAVIGATION_OFFSET_JUMP_THRESHOLD_MS }
    }

    /** Returns a distance only for distinct, fresh, real GPS and network fixes. */
    @Suppress("ReturnCount", "CyclomaticComplexMethod")
    fun independentNetworkGpsDistanceMeters(
        gps: IntegrityPositionFix?,
        network: IntegrityPositionFix?,
        nowElapsedRealtimeMs: Long,
    ): Double? {
        gps ?: return null
        network ?: return null
        if (gps.isMock || network.isMock) return null
        if (!gps.provider.equals("gps", ignoreCase = true)) return null
        val networkProvider = network.provider?.lowercase() ?: return null
        if (networkProvider != "network") return null
        if (!gps.isFresh(nowElapsedRealtimeMs) || !network.isFresh(nowElapsedRealtimeMs)) return null
        if (!gps.coordinatesValid() || !network.coordinatesValid()) return null
        val sameFix = gps.elapsedRealtimeMs == network.elapsedRealtimeMs &&
            gps.latitudeDeg == network.latitudeDeg && gps.longitudeDeg == network.longitudeDeg
        if (sameFix) return null
        return haversineMeters(gps.latitudeDeg, gps.longitudeDeg, network.latitudeDeg, network.longitudeDeg)
    }

    fun aggregateSignals(samples: List<GnssSignalIntegritySample>): GnssIntegrityTelemetry {
        return GnssIntegrityTelemetry(
            adrValidCount = samples.count { it.adrValid },
            phaseValidCount = samples.count { it.carrierPhaseValid },
            multipathCount = samples.count { it.multipathDetected },
            measurementCount = samples.size,
            alerts = buildList {
                val multipath = samples.count { it.multipathDetected }
                if (multipath > 0) add(
                    GnssIntegrityAlert(
                        GnssIntegrityAlertKind.MULTIPATH,
                        GnssIntegritySeverity.CAUTION,
                        "Multipath indicators",
                        "$multipath of ${samples.size} raw signal measurements report multipath.",
                    ),
                )
                val phaseInvalid = samples.count { !it.carrierPhaseValid }
                if (samples.isNotEmpty() && phaseInvalid > samples.size / 2) add(
                    GnssIntegrityAlert(
                        GnssIntegrityAlertKind.CARRIER_PHASE_DEGRADED,
                        GnssIntegritySeverity.INFO,
                        "Carrier phase limited",
                        "${samples.size - phaseInvalid} of ${samples.size} measurements have valid carrier phase.",
                    ),
                )
            },
        )
    }

    /** Combines independent measurements. Mock fixes suppress discrepancy/integrity alerts. */
    @Suppress("LongParameterList", "MaxLineLength")
    fun evaluate(
        rfHistory: List<GnssRfSample> = emptyList(),
        previousClock: GnssClockSample? = null,
        currentClock: GnssClockSample? = null,
        previousNavigationUtcOffsetMs: Double? = null,
        currentNavigationUtcOffsetMs: Double? = null,
        gpsFix: IntegrityPositionFix? = null,
        networkFix: IntegrityPositionFix? = null,
        signalSamples: List<GnssSignalIntegritySample> = emptyList(),
        nowElapsedRealtimeMs: Long,
        isMockLocation: Boolean = false,
    ): GnssIntegrityTelemetry {
        val signalSummary = aggregateSignals(signalSamples)
        if (isMockLocation || gpsFix?.isMock == true || networkFix?.isMock == true) {
            return signalSummary.copy(alerts = emptyList(), alertsSuppressedForMock = true)
        }
        val alerts = signalSummary.alerts.toMutableList()
        val rf = rfTransient(rfHistory)
        val clockResidual = if (currentClock == null) null else clockOffsetResidualNs(previousClock, currentClock)
        val navigationOffsetDelta = navigationUtcOffsetJumpMillis(
            previousNavigationUtcOffsetMs,
            currentNavigationUtcOffsetMs,
        )
        val positionDistance = independentNetworkGpsDistanceMeters(gpsFix, networkFix, nowElapsedRealtimeMs)
        if (rf != null) alerts += GnssIntegrityAlert(
            GnssIntegrityAlertKind.RF_TRANSIENT,
            GnssIntegritySeverity.CAUTION,
            "Transient RF change",
            "AGC shifted ${"%.1f".format(java.util.Locale.ROOT, rf.first)} dB while C/N₀ fell ${"%.1f".format(java.util.Locale.ROOT, -rf.second)} dB-Hz.",
        )
        if (clockResidual != null && abs(clockResidual) >= CLOCK_JUMP_THRESHOLD_NS) alerts += GnssIntegrityAlert(
            GnssIntegrityAlertKind.CLOCK_OFFSET_JUMP,
            GnssIntegritySeverity.CAUTION,
            "Receiver clock offset changed",
            "Clock-bias residual is ${"%.0f".format(java.util.Locale.ROOT, clockResidual)} ns after drift compensation.",
        )
        if (navigationOffsetDelta != null) alerts += GnssIntegrityAlert(
            GnssIntegrityAlertKind.NAVIGATION_TIME_OFFSET_JUMP,
            GnssIntegritySeverity.WARNING,
            "GNSS and device time diverged",
            "GNSS-to-UTC offset changed by ${"%.0f".format(java.util.Locale.ROOT, navigationOffsetDelta)} ms.",
        )
        if (positionDistance != null && positionDistance > networkGpsDisagreementThresholdMeters(gpsFix, networkFix)) alerts += GnssIntegrityAlert(
            GnssIntegrityAlertKind.NETWORK_GPS_DISAGREEMENT,
            GnssIntegritySeverity.WARNING,
            "Independent fixes disagree",
            "Fresh network and GPS fixes differ by ${"%.0f".format(java.util.Locale.ROOT, positionDistance)} m.",
        )
        return signalSummary.copy(
            alerts = alerts,
            agcDeltaDb = rf?.first,
            cn0DeltaDbHz = rf?.second,
            clockResidualNs = clockResidual,
            navigationTimeOffsetMs = currentNavigationUtcOffsetMs,
            navigationTimeOffsetDeltaMs = navigationOffsetDelta,
            networkGpsDistanceMeters = positionDistance,
        )
    }

    @Suppress("MagicNumber", "MaxLineLength")
    private fun IntegrityPositionFix.isFresh(now: Long) = elapsedRealtimeMs <= now && now - elapsedRealtimeMs <= MAX_FIX_AGE_MS
    @Suppress("MagicNumber") // Latitude and longitude limits in degrees.
    private fun IntegrityPositionFix.coordinatesValid() = latitudeDeg.isFinite() && longitudeDeg.isFinite() &&
        latitudeDeg in -90.0..90.0 && longitudeDeg in -180.0..180.0

    @Suppress("MagicNumber", "MaxLineLength")
    private fun networkGpsDisagreementThresholdMeters(gps: IntegrityPositionFix?, network: IntegrityPositionFix?): Double {
        val uncertainty = listOfNotNull(gps?.accuracyMeters, network?.accuracyMeters)
            .filter { it.isFinite() && it >= 0f }
            .sumOf { it.toDouble() * it.toDouble() }
        return maxOf(100.0, 3.0 * sqrt(uncertainty))
    }

    private fun median(values: List<Double>): Double {
        if (values.isEmpty()) return Double.NaN
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[middle - 1] + sorted[middle]) / 2.0 else sorted[middle]
    }

    @Suppress("MagicNumber")
    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val latDelta = Math.toRadians(lat2 - lat1)
        val lonDelta = Math.toRadians(lon2 - lon1)
        val a = sin(latDelta / 2) * sin(latDelta / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(lonDelta / 2) * sin(lonDelta / 2)
        return 2.0 * 6_371_000.0 * atan2(sqrt(a), sqrt(1.0 - a))
    }
}
