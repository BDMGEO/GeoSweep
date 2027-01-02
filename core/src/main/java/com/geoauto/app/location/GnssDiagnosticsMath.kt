package com.geoauto.app.location

import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.ln
import kotlin.math.sqrt

/** One Android GNSS signal channel. `constellation` is the platform enum name. */
data class GnssSignal(
    val constellation: String,
    val svid: Int,
    val cn0DbHz: Float,
    val elevationDeg: Float,
    val azimuthDeg: Float,
    val used: Boolean,
    val carrierHz: Float?,
    val basebandDbHz: Float? = null,
    val hasEphemeris: Boolean = false,
    val hasAlmanac: Boolean = false,
    val codeType: String? = null,
)

data class GnssSignalSummary(
    val signalChannels: Int,
    val usedSignalChannels: Int,
    val uniqueVisibleSvs: Int,
    val uniqueUsedSvs: Int,
    val visibleSvsByConstellation: Map<String, Int>,
    val usedSvsByConstellation: Map<String, Int>,
)

/** Dimensionless dilution of precision values from the ENU plus receiver-clock solution. */
data class DopMetrics(
    val east: Double,
    val north: Double,
    val up: Double,
    val hdop: Double,
    val vdop: Double,
    val pdop: Double,
    val tdop: Double,
    val gdop: Double,
)

enum class SbasSystem(val label: String) {
    WAAS("WAAS"),
    EGNOS("EGNOS"),
    GAGAN("GAGAN"),
    SOUTHPAN("SouthPAN"),
    UNKNOWN("SBAS"),
}

/** Pure JVM calculations used by the GNSS diagnostics UI. */
object GnssDiagnosticsMath {
    /** Counts RF channels separately from physical satellites (constellation + SVID). */
    fun summarizeSignals(signals: List<GnssSignal>): GnssSignalSummary {
        val valid = signals.filter { it.constellation.isNotBlank() && it.svid > 0 }
        val unique = valid.distinctBy { it.constellation to it.svid }
        val used = valid.filter { it.used }.distinctBy { it.constellation to it.svid }
        return GnssSignalSummary(
            signalChannels = valid.size,
            usedSignalChannels = valid.count { it.used },
            uniqueVisibleSvs = unique.size,
            uniqueUsedSvs = used.size,
            visibleSvsByConstellation = unique.groupingBy { it.constellation }.eachCount(),
            usedSvsByConstellation = used.groupingBy { it.constellation }.eachCount(),
        )
    }

    /**
     * Computes ENU, position, clock, and geometric DOP from satellites used in the fix.
     * Returns null for fewer than four distinct satellites or singular/invalid geometry.
     */
    @Suppress("MagicNumber", "ReturnCount", "CyclomaticComplexMethod")
    fun computeDop(signals: List<GnssSignal>): DopMetrics? {
        val used = signals.asSequence()
            .filter { it.used && it.constellation.isNotBlank() && it.svid > 0 }
            .filter {
                it.elevationDeg.isFinite() && it.azimuthDeg.isFinite() &&
                    it.elevationDeg in 0f..90f && it.azimuthDeg in 0f..360f &&
                    !(it.constellation == "SBAS" && it.elevationDeg == 0f && it.azimuthDeg == 0f)
            }
            .distinctBy { it.constellation to it.svid }
            .toList()
        if (used.size < 4) return null

        // Each row is [east, north, up, clock] for a unit line-of-sight vector.
        val normal = Array(4) { DoubleArray(4) }
        for (satellite in used) {
            val elevation = Math.toRadians(satellite.elevationDeg.toDouble())
            val azimuth = Math.toRadians(satellite.azimuthDeg.toDouble())
            val row = doubleArrayOf(
                -cos(elevation) * kotlin.math.sin(azimuth),
                -cos(elevation) * cos(azimuth),
                -kotlin.math.sin(elevation),
                1.0,
            )
            for (r in 0..3) for (c in 0..3) normal[r][c] += row[r] * row[c]
        }
        val covariance = invert(normal) ?: return null
        val e = covariance[0][0]
        val n = covariance[1][1]
        val u = covariance[2][2]
        val t = covariance[3][3]
        if (listOf(e, n, u, t).any { !it.isFinite() || it < -1e-9 }) return null
        val east = sqrt(e.coerceAtLeast(0.0))
        val north = sqrt(n.coerceAtLeast(0.0))
        val up = sqrt(u.coerceAtLeast(0.0))
        val tdop = sqrt(t.coerceAtLeast(0.0))
        val hdop = sqrt((e + n).coerceAtLeast(0.0))
        val pdop = sqrt((e + n + u).coerceAtLeast(0.0))
        return DopMetrics(east, north, up, hdop, up, pdop, tdop, sqrt((e + n + u + t).coerceAtLeast(0.0)))
    }

    private const val TAIL_95 = 0.05
    private const val CONFIDENCE_68 = 0.68

    /** Rayleigh radial 95th-percentile radius from Android's 68th-percentile accuracy radius. */
    fun accuracy95Meters(accuracy68Meters: Float?): Float? {
        val radius = accuracy68Meters?.takeIf { it.isFinite() && it >= 0f } ?: return null
        val factor = sqrt(ln(TAIL_95) / ln(1.0 - CONFIDENCE_68))
        return (radius * factor).toFloat()
    }

    /** Transparent 0..100 scorer: precision 35%, RF 30%, geometry 20%, diversity 15%. */
    @Suppress("MagicNumber", "LongParameterList", "ComplexCondition", "MaxLineLength")
    fun computeLockQualityScore(
        accuracy68Meters: Float?,
        meanCn0DbHz: Float,
        usedUniqueSvs: Int,
        hdop: Double?,
        activeConstellations: Int,
        dualBandUsedRatio: Float,
        isMock: Boolean,
    ): Int {
        if (usedUniqueSvs < 4 || accuracy68Meters == null || !accuracy68Meters.isFinite() || accuracy68Meters <= 0f) return 0
        val clampedAccuracy = accuracy68Meters.toDouble().coerceAtLeast(1.5)
        val precisionScore = (
            100.0 * (1.0 - (log10(clampedAccuracy) - log10(1.5)) / (log10(60.0) - log10(1.5)))
            ).coerceIn(0.0, 100.0)
        val rfScore = if (meanCn0DbHz.isFinite()) {
            ((meanCn0DbHz - 15.0) / (42.0 - 15.0) * 100.0).coerceIn(0.0, 100.0)
        } else 0.0
        val geometryScore = if (hdop == null || !hdop.isFinite() || hdop >= 8.0) 0.0 else {
            ((6.0 - hdop) / (6.0 - 0.8) * 100.0).coerceIn(0.0, 100.0)
        }
        val diversityScore = (activeConstellations / 3.0).coerceAtMost(1.0) * 65.0 +
            (usedUniqueSvs / 18.0).coerceAtMost(1.0) * 20.0 +
            (dualBandUsedRatio / 0.5).coerceAtMost(1.0) * 15.0
        val raw = 0.35 * precisionScore + 0.30 * rfScore + 0.20 * geometryScore + 0.15 * diversityScore
        return (if (isMock) raw.coerceAtMost(50.0) else raw).toInt().coerceIn(0, 100)
    }

    /** Convenience adapter for callers holding raw signal records. */
    fun lockQualityScore(
        signals: List<GnssSignal>,
        hdop: Double? = null,
        accuracy68Meters: Float? = null,
        isMockLocation: Boolean = false,
    ): Int {
        val used = signals.filter { it.used }
        val summary = summarizeSignals(signals)
        val bandsBySv = used.groupBy { it.constellation to it.svid }
        val dualBandSvCount = bandsBySv.values.count { records ->
            records.mapNotNull { it.carrierHz?.takeIf(Float::isFinite) }.distinct().size >= 2
        }
        val dualBandRatio = if (summary.uniqueUsedSvs == 0) 0f else dualBandSvCount.toFloat() / summary.uniqueUsedSvs
        return computeLockQualityScore(
            accuracy68Meters = accuracy68Meters,
            meanCn0DbHz = used.map { it.cn0DbHz }.filter { it.isFinite() && it > 0f }.average().toFloat(),
            usedUniqueSvs = summary.uniqueUsedSvs,
            hdop = hdop,
            activeConstellations = summary.usedSvsByConstellation.size,
            dualBandUsedRatio = dualBandRatio,
            isMock = isMockLocation,
        )
    }

    /** Maps commonly assigned SBAS PRNs to their regional service. */
    @Suppress("MagicNumber")
    fun classifySbasPrn(svid: Int): SbasSystem = when (svid) {
        131, 133, 135, 138 -> SbasSystem.WAAS
        120, 123, 126, 136 -> SbasSystem.EGNOS
        127, 128, 139 -> SbasSystem.GAGAN
        122 -> SbasSystem.SOUTHPAN
        else -> SbasSystem.UNKNOWN
    }

    @Suppress("MagicNumber", "ReturnCount")
    private fun invert(matrix: Array<DoubleArray>): Array<DoubleArray>? {
        val size = matrix.size
        val work = Array(size) { row -> DoubleArray(size * 2) { col ->
            when {
                col < size -> matrix[row][col]
                col - size == row -> 1.0
                else -> 0.0
            }
        } }
        for (column in 0 until size) {
            val pivotRow = (column until size).maxByOrNull { kotlin.math.abs(work[it][column]) } ?: return null
            val pivot = work[pivotRow][column]
            if (!pivot.isFinite() || kotlin.math.abs(pivot) < 1e-10) return null
            if (pivotRow != column) {
                val swap = work[pivotRow]
                work[pivotRow] = work[column]
                work[column] = swap
            }
            val divisor = work[column][column]
            for (j in 0 until size * 2) work[column][j] /= divisor
            for (row in 0 until size) if (row != column) {
                val factor = work[row][column]
                for (j in 0 until size * 2) work[row][j] -= factor * work[column][j]
            }
        }
        return Array(size) { row -> DoubleArray(size) { col -> work[row][col + size] } }
    }
}
