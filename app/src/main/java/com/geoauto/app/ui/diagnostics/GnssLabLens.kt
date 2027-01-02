package com.geoauto.app.ui.diagnostics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.geoauto.app.R
import com.geoauto.app.data.LocationState
import com.geoauto.app.location.GnssDiagnosticsMath
import com.geoauto.app.location.GnssDiagnosticsState
import com.geoauto.app.location.GnssMonitorState
import com.geoauto.app.location.LocationTelemetry
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
@Suppress("FunctionNaming", "LongMethod", "CyclomaticComplexMethod", "MaxLineLength", "MagicNumber")
fun GnssLabLens(
    active: GnssMonitorState.Active,
    diagnostics: GnssDiagnosticsState,
    liveLocation: LocationState.Live?,
    modifier: Modifier = Modifier,
    locationTelemetry: LocationTelemetry? = null,
) {
    val measurement = diagnostics.measurement
    val dop = GnssDiagnosticsMath.computeDop(active.signals)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        LabSection(stringResource(R.string.gnss_lens_lab_geometry), "Computed from distinct satellites used in the current fix") {
            if (dop == null) {
                Text(stringResource(R.string.gnss_lens_lab_no_dop), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LabMetric("HDOP", fmt(dop.hdop)); LabMetric("VDOP", fmt(dop.vdop)); LabMetric("PDOP", fmt(dop.pdop))
                    LabMetric("TDOP", fmt(dop.tdop)); LabMetric("GDOP", fmt(dop.gdop))
                }
            }
        }
        LabSection(stringResource(R.string.gnss_lens_lab_rf), "Raw receiver measurements are available only while diagnostics is open") {
            val capabilities = diagnostics.capabilities
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Capability("Raw GNSS", capabilities.rawMeasurements)
                Capability("Antenna", capabilities.antennaInfo)
                Capability("Nav messages", capabilities.navigationMessages)
                Capability("Satellite list", capabilities.satelliteBlocklist)
                Capability("Correlation", capabilities.correlationVectors)
                Capability("Measurement corrections", capabilities.measurementCorrections)
                Capability("Satellite PVT", capabilities.satellitePvt)
                Capability("Low-power mode", capabilities.lowPowerMode)
            }
            if (capabilities.signalTypes.isNotEmpty()) {
                Text("Receiver signals: ${capabilities.signalTypes.joinToString()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (measurement == null) {
                Text(if (capabilities.rawMeasurements) "Waiting for measurement callback…" else stringResource(R.string.gnss_lens_lab_no_measurements), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LabMetric("Raw channels", measurement.satelliteCount.toString())
                    LabMetric("Carrier bands", measurement.carrierFrequenciesHz.distinct().size.toString())
                    measurement.meanCn0DbHz?.let { LabMetric("Raw mean C/N₀", "${fmt(it.toDouble())} dB-Hz") }
                    measurement.meanBasebandCn0DbHz?.let { LabMetric("Baseband C/N₀", "${fmt(it.toDouble())} dB-Hz") }
                    measurement.clockBiasNs?.let { LabMetric("Clock bias", "${fmt(it)} ns") }
                    measurement.clockDriftNsPerSecond?.let { LabMetric("Clock drift", "${fmt(it)} ns/s") }
                    measurement.clockBiasUncertaintyNs?.let { LabMetric("Bias uncertainty", "${fmt(it)} ns") }
                    measurement.clockDiscontinuityCount?.let { LabMetric("Clock discontinuities", "$it") }
                    measurement.interSignalBiasNs?.let { LabMetric("Mean inter-signal bias", "${fmt(it)} ns") }
                    LabMetric("Cycle slips", "${measurement.cycleSlips} / ${measurement.satelliteCount}")
                    LabMetric("ADR resets", "${measurement.resets}")
                    LabMetric("Half cycles resolved", "${measurement.halfCyclesResolved}")
                    measurement.clockFullBiasNanos?.let { LabMetric("Full clock bias", "$it ns") }
                    measurement.clockLeapSeconds?.let { LabMetric("Leap seconds", it.toString()) }
                }
                if (measurement.constellationCounts.isNotEmpty()) {
                    Text(measurement.constellationCounts.entries.sortedBy { it.key }.joinToString(" · ") { "${it.key}: ${it.value}" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (measurement.agcDb.isNotEmpty()) {
                    val agc = measurement.agcDb.filter { it.isFinite() }
                    if (agc.isNotEmpty()) {
                        val mean = agc.average()
                        val spread = (agc.maxOrNull() ?: mean) - (agc.minOrNull() ?: mean)
                        Text("AGC ${fmt(mean)} dB average · ${fmt(spread)} dB spread · ${agc.size} RF bands", style = MaterialTheme.typography.bodySmall, modifier = Modifier.semantics {
                            contentDescription = "Automatic gain control average ${fmt(mean)} decibels, spread ${fmt(spread)} decibels across ${agc.size} RF bands"
                        })
                        Text(stringResource(R.string.gnss_lens_lab_agc_caution), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (measurement != null) LabSection(stringResource(R.string.gnss_lens_lab_integrity), "Receiver indicators are observational and do not prove interference or spoofing") {
            val integrity = diagnostics.integrity
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LabMetric("Multipath flags", integrity.multipathCount.toString())
                LabMetric("ADR valid", "${integrity.adrValidCount} / ${integrity.measurementCount}")
                LabMetric("Phase valid", "${integrity.phaseValidCount} / ${integrity.measurementCount}")
                integrity.cn0DeltaDbHz?.let { LabMetric("C/N₀ change", "${fmt(it.toDouble())} dB-Hz") }
                integrity.agcDeltaDb?.let { LabMetric("AGC change", "${fmt(it)} dB") }
                integrity.clockResidualNs?.let { LabMetric("Clock residual", "${fmt(it)} ns") }
                integrity.navigationTimeOffsetMs?.let { LabMetric("GPS / UTC offset", "${fmt(it)} ms") }
                integrity.navigationTimeOffsetDeltaMs?.let { LabMetric("Offset change", "${fmt(it)} ms") }
                integrity.networkGpsDistanceMeters?.let { LabMetric("Network ↔ GPS", "${fmt(it)} m") }
            }
            if (integrity.alertsSuppressedForMock) {
                Text("Integrity alerts are suppressed while a mock or external location is active.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            integrity.alerts.forEach { alert ->
                val alertColor = if (alert.severity.name == "WARNING") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                Column(Modifier.fillMaxWidth().semantics {
                    contentDescription = "${alert.severity.name}: ${alert.title}. ${alert.detail}"
                }) {
                    Text("${alert.severity.name} · ${alert.title}", style = MaterialTheme.typography.labelLarge, color = alertColor)
                    Text(alert.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        LabSection(stringResource(R.string.gnss_lens_lab_location), "Platform fix details; exact coordinates are not repeated in this panel") {
            if (liveLocation == null) {
                Text(stringResource(R.string.gnss_lens_lab_no_live_location), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LabMetric("Provider", liveLocation.provider ?: "Unknown")
                    liveLocation.accuracyMeters?.let { LabMetric("Horizontal 68%", "±${fmt(it.toDouble())} m") }
                    locationTelemetry?.let { info ->
                        LabMetric("Fix age", "${fmt(info.ageMs / 1000.0)} s")
                        info.cadenceHz?.let { LabMetric("Fix rate", "${fmt(it)} Hz") }
                        info.bearingDeg?.let { LabMetric("Course", "${fmt(it.toDouble())}°") }
                        info.bearingAccuracyDeg?.let { LabMetric("Course 68%", "±${fmt(it.toDouble())}°") }
                        info.speedMps?.let { LabMetric("Speed", "${fmt(it.toDouble())} m/s") }
                        info.speedAccuracyMps?.let { LabMetric("Speed 68%", "±${fmt(it.toDouble())} m/s") }
                        info.mslAltitudeAccuracyM?.let { LabMetric("MSL 68%", "±${fmt(it.toDouble())} m") }
                    }
                    LabMetric("Fix time", if (liveLocation.fixTimestampMs > 0L) java.text.DateFormat.getTimeInstance().format(java.util.Date(liveLocation.fixTimestampMs)) else "Unknown")
                    locationTelemetry?.altitudeM?.let { LabMetric("WGS84 h", "${fmt(it)} m") }
                    locationTelemetry?.mslAltitudeM?.let { LabMetric("MSL H", "${fmt(it)} m") }
                    locationTelemetry?.geoidSeparationM?.let { LabMetric("Geoid N", "${fmt(it)} m") }
                    locationTelemetry?.verticalAccuracyM?.let { LabMetric("Vertical 68%", "±${fmt(it.toDouble())} m") }
                }
                if (locationTelemetry?.isMock == true) {
                    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.small) {
                        Text("MOCK / EXTERNAL LOCATION", Modifier.padding(horizontal = 9.dp, vertical = 5.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }
        }
        diagnostics.nmea?.let { nmea ->
            LabSection(stringResource(R.string.gnss_lens_lab_nmea_title), stringResource(R.string.gnss_lens_lab_nmea_privacy)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LabMetric("Sentence", nmea.sentenceType)
                    nmea.fixQuality?.let { quality ->
                        LabMetric("Fix quality", when (quality) {
                            0 -> "No fix"
                            1 -> "Autonomous"
                            2 -> "Differential"
                            4 -> "RTK fixed"
                            5 -> "RTK float"
                            else -> "Code $quality"
                        })
                    }
                    nmea.fixMode?.let { LabMetric("Fix mode", it.toString()) }
                    nmea.satellitesUsed?.let { LabMetric("SVs in sentence", it.toString()) }
                    nmea.hdop?.let { LabMetric("NMEA HDOP", fmt(it)) }
                    nmea.vdop?.let { LabMetric("NMEA VDOP", fmt(it)) }
                    nmea.pdop?.let { LabMetric("NMEA PDOP", fmt(it)) }
                    nmea.altitudeM?.let { LabMetric("NMEA MSL", "${fmt(it)} m") }
                    nmea.geoidSeparationM?.let { LabMetric("NMEA geoid N", "${fmt(it)} m") }
                }
            }
        }
    }
}

@Composable
@Suppress("FunctionNaming")
private fun LabSection(title: String, subtitle: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
    }
}

@Composable
@Suppress("FunctionNaming")
private fun LabMetric(label: String, value: String) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small) {
        Column(Modifier.padding(horizontal = 9.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace))
        }
    }
}

@Composable
@Suppress("FunctionNaming", "MaxLineLength", "MagicNumber")
private fun Capability(label: String, supported: Boolean) {
    Column(Modifier.semantics { contentDescription = "$label ${if (supported) "supported" else "not reported"}" }) {
        Text(if (supported) "●" else "○", color = if (supported) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleSmall)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Suppress("MaxLineLength")
private fun fmt(value: Double) = if (value.isFinite()) String.format(Locale.ROOT, "%.2f", value) else "—"
