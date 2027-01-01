package com.geoauto.app.ui.diagnostics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.geoauto.app.R
import com.geoauto.app.location.GnssMonitorState

private const val MILLIS_PER_SECOND = 1000f

@Composable
@OptIn(ExperimentalLayoutApi::class)
@Suppress("FunctionNaming", "LongMethod", "CyclomaticComplexMethod")
fun GnssDiagnosticsCard(
    state: GnssMonitorState,
    activeProvider: String?,
    accuracyMeters: Float?,
    modifier: Modifier = Modifier,
) {
    ElevatedCard(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.gnss_title), style = MaterialTheme.typography.titleMedium)
            Text(
                activeProvider?.uppercase() ?: stringResource(R.string.gnss_provider_none),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            when (state) {
                GnssMonitorState.FinePermissionRequired -> Text(
                    stringResource(R.string.gnss_fine_required),
                    style = MaterialTheme.typography.bodySmall,
                )
                GnssMonitorState.HardwareUnavailable -> Text(
                    stringResource(R.string.gnss_hardware_missing),
                    style = MaterialTheme.typography.bodySmall,
                )
                GnssMonitorState.LocationDisabled -> Text(
                    stringResource(R.string.gnss_location_disabled),
                    style = MaterialTheme.typography.bodySmall,
                )
                GnssMonitorState.Standby -> Text(
                    stringResource(R.string.gnss_standby),
                    style = MaterialTheme.typography.bodySmall,
                )
                GnssMonitorState.CallbackFailed -> Text(
                    stringResource(R.string.gnss_callback_failed),
                    style = MaterialTheme.typography.bodySmall,
                )
                is GnssMonitorState.Active -> {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Metric(
                            stringResource(R.string.gnss_satellites_used_visible),
                            "${state.usedInFixTotal} / ${state.visibleTotal}",
                        )
                        Metric(
                            stringResource(R.string.gnss_accuracy),
                            accuracyMeters?.takeIf { it.isFinite() && it >= 0f }
                                ?.let { "±${it.toInt()} m" }
                                ?: stringResource(R.string.gnss_na),
                        )
                        Metric(
                            stringResource(R.string.gnss_signal),
                            state.meanUsedCn0DbHz?.let {
                                String.format(java.util.Locale.ROOT, "%.1f dB-Hz", it)
                            } ?: stringResource(R.string.gnss_na),
                        )
                        Metric(
                            stringResource(R.string.gnss_ttff),
                            state.ttffMillis?.let {
                                String.format(java.util.Locale.ROOT, "%.1f s", it / MILLIS_PER_SECOND)
                            } ?: stringResource(R.string.gnss_na),
                        )
                    }
                    if (state.constellations.isNotEmpty()) {
                        HorizontalDivider()
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.semantics(mergeDescendants = true) {},
                        ) {
                            state.constellations.forEach { entry ->
                                Text(
                                    stringResource(
                                        R.string.gnss_satellite_counts,
                                        entry.constellation.label,
                                        entry.usedInFixCount,
                                        entry.visibleCount,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
@Suppress("FunctionNaming")
private fun Metric(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"))
    }
}
