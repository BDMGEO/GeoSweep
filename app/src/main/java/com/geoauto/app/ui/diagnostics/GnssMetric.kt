@file:Suppress("MagicNumber") // Signal thresholds and score bands displayed in the dashboard.

package com.geoauto.app.ui.diagnostics

import com.geoauto.app.data.LocationState
import com.geoauto.app.location.GnssDiagnosticsMath
import com.geoauto.app.location.GnssMonitorState
import java.util.Locale

internal data class GnssMetric(val label: String, val value: String, val detail: String?)

internal fun Number.fixed(digits: Int = 1) = String.format(Locale.ROOT, "%.${digits}f", toDouble())

internal fun gnssEnvironment(
    mock: Boolean, hasLock: Boolean, live: LocationState.Live?, hdop: Double?, signal: Float?,
) = when {
    mock -> "Mock / External"
    !hasLock -> if (live?.provider == "network") "Network Fallback" else "Acquiring"
    hdop != null && hdop >= 3 -> "Weak Geometry"
    signal == null -> "Signal Unknown"
    signal >= 35 -> "Strong Signal"
    signal >= 25 -> "Possible Obstruction"
    else -> "Weak Signal"
}

internal fun lockTitle(
    hasLock: Boolean, radius: Float?, mock: Boolean, score: Int,
) = when {
    hasLock && radius == null && !mock -> "Waiting for Accuracy"
    mock -> "Mock Fix"
    !hasLock -> "No GNSS Lock"
    score >= 85 -> "Precision Lock"
    score >= 70 -> "Good Lock"
    score >= 50 -> "Fair Lock"
    else -> "Degraded Lock"
}

internal fun positionGuidance(
    mock: Boolean, hasLock: Boolean, live: LocationState.Live?, radius: Float?,
) = when {
    mock -> "Android reports a simulated or external location source."
    !hasLock && live?.provider == "network" -> "Showing an approximate network position."
    !hasLock -> "Waiting for enough satellites. A platform fix can still be available."
    radius == null -> "Waiting for a position with an accuracy estimate."
    radius <= 3 -> "Within a few metres. Actual error can be larger."
    radius <= 12 -> "Street-level estimate. Glass or cover can weaken reception."
    radius <= 30 -> "Block-level estimate. Try a clearer view of the sky."
    else -> "Approximate position. Check again under open sky."
}

private fun geometryLabel(hdop: Double?, radius: Float?) = hdop?.let {
    val uere = if (radius != null && it > 0) " · UERE ≈ ${(radius / it).fixed()} m" else ""
    "HDOP ${it.fixed(2)}$uere"
}

private fun signalLabel(signal: Float) = when {
    signal >= 35 -> "Strong (≥35)"
    signal >= 25 -> "Intermediate (25–35)"
    else -> "Weak (<25)"
}

internal fun gnssMetricValues(
    active: GnssMonitorState.Active,
    radius: Float?,
    signal: Float?,
    hdop: Double?,
    summary: com.geoauto.app.location.GnssSignalSummary,
): List<GnssMetric> {
    val hasLock = summary.uniqueUsedSvs >= 4
    val ttff = active.ttffMillis?.let { "${(it / 1000f).fixed()} s" } ?: if (hasLock) "Warm Lock" else "Acquiring"
    val acquisition = when {
        active.ttffMillis == null -> active.sessionStartedAtMs?.let {
            "Session ${(active.updatedAtRealtimeMs - it).coerceAtLeast(0L) / 1000}s"
        }
        active.ttffMillis < 5000 -> "Hot"
        active.ttffMillis <= 25000 -> "Warm"
        else -> "Cold"
    }
    val geometry = geometryLabel(hdop, radius)
    return listOf(
        GnssMetric("Accuracy (68%)", radius?.let { "±${it.fixed()} m" } ?: "—",
            GnssDiagnosticsMath.accuracy95Meters(radius)?.let { "95% radius ≈ ${it.fixed()} m" }),
        GnssMetric("Mean C/N₀", signal?.let { "${it.fixed()} dB-Hz" } ?: "—",
            signal?.let(::signalLabel)),
        GnssMetric("Active Channels", "${active.usedInFixTotal} / ${active.visibleTotal}",
            "${summary.uniqueUsedSvs} / ${summary.uniqueVisibleSvs} unique SVs"),
        GnssMetric("Time to First Fix", ttff,
            listOfNotNull(acquisition, geometry).joinToString(" · ").ifEmpty { "Waiting for geometry" }),
    )
}
