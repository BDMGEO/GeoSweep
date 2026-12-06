package com.geoauto.app.networking

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.geoauto.app.diagnostics.DriveTrackLoggingState
import kotlin.math.roundToInt

/**
 * Phone-only network and cache diagnostics bottom sheet.
 *
 * [onClearLayerCache] returns a [CacheClearResult] so the sheet can show failures
 * returned by the cache implementation (and exceptions are also surfaced).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetworkCacheDiagnosticsSheet(
    networkStats: NetworkStats,
    layerCacheStats: Map<String, LayerCacheStats>,
    onClearLayerCache: (String) -> CacheClearResult,
    onResetSessionCounters: () -> Unit = {},
    onResetNetworkStats: () -> Unit = {},
    onDismiss: () -> Unit = {},
    modifier: Modifier = Modifier,
    driveTrackState: DriveTrackLoggingState? = null,
    onToggleDriveTrackLogging: ((Boolean) -> Unit)? = null,
    onDeleteDriveTracks: (() -> Int)? = null
) {
    var clearFeedback by remember { mutableStateOf<CacheClearResult?>(null) }
    var trackDeleteFeedback by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Network & Cache",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge
                )
                TextButton(onClick = onDismiss) {
                    Text("Close")
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Live network",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetricCell(
                            label = "Transport",
                            value = transportLabel(networkStats),
                            modifier = Modifier.weight(1f)
                        )
                        MetricCell(
                            label = "HTTP latency",
                            value = "${networkStats.lastLatencyMs} ms",
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetricCell(
                            label = "Session down",
                            value = formatMegabytes(networkStats.sessionBytesDownloaded),
                            modifier = Modifier.weight(1f)
                        )
                        MetricCell(
                            label = "Session up",
                            value = formatMegabytes(networkStats.sessionBytesUploaded),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetricCell(
                            label = "Link",
                            value = formatBandwidth(networkStats.downstreamKbps, networkStats.upstreamKbps),
                            modifier = Modifier.weight(1f)
                        )
                        MetricCell(
                            label = "Requests / failures",
                            value = "${networkStats.sessionRequests} / ${networkStats.recentFailureCount}",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (networkStats.isMetered) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = MaterialTheme.shapes.small
                        ) {
                            Text(
                                text = "Metered connection — tile and EDR traffic may use data allowances.",
                                modifier = Modifier.padding(10.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    } else {
                        Text(
                            text = "Connection: unmetered",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    networkStats.lastFailure?.let { failure ->
                        Text(
                            text = "Recent failure: $failure",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onResetNetworkStats,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Reset network")
                        }
                        OutlinedButton(
                            onClick = onResetSessionCounters,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Reset cache counters")
                        }
                    }
                }
            }

            if (driveTrackState != null && onToggleDriveTrackLogging != null && onDeleteDriveTracks != null) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Local drive track logging",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Off by default. When enabled, GPS coordinates, speed, and heading " +
                                "are saved locally as rotating .geojsonl files in app-private storage " +
                                "and excluded from Android backups. Nothing is uploaded.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Record local drive tracks",
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Switch(
                                checked = driveTrackState.enabled,
                                onCheckedChange = { enabled ->
                                    trackDeleteFeedback = null
                                    onToggleDriveTrackLogging(enabled)
                                }
                            )
                        }
                        Text(
                            text = "Stored locally: ${driveTrackState.fileCount} files · ${formatMegabytes(driveTrackState.totalBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        trackDeleteFeedback?.let { message ->
                            Text(
                                text = message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                val deleted = onDeleteDriveTracks()
                                trackDeleteFeedback = if (deleted > 0) {
                                    "Deleted $deleted drive track file(s)."
                                } else {
                                    "No stored drive track files to delete."
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Delete all drive tracks")
                        }
                    }
                }
            }

            clearFeedback?.let { result ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = if (result.success) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    },
                    shape = MaterialTheme.shapes.small
                ) {
                    Text(
                        text = result.message,
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (result.success) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onErrorContainer
                        }
                    )
                }
            }

            Text(
                text = "Per-layer cache",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )

            if (layerCacheStats.isEmpty()) {
                Text(
                    text = "No cacheable layers registered.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                layerCacheStats.toSortedMap().values.forEach { layer ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = layer.layerName.ifBlank { layer.layerId },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (layer.cachePolicy == CachePolicy.OFFLINE_CACHEABLE) {
                                    "Offline cacheable"
                                } else {
                                    "Realtime network only"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MetricCell(
                                    label = "Disk",
                                    value = formatMegabytesDecimal(layer.diskSizeMb),
                                    modifier = Modifier.weight(1f)
                                )
                                MetricCell(
                                    label = "Tiles",
                                    value = layer.cachedTileCount.toString(),
                                    modifier = Modifier.weight(1f)
                                )
                                MetricCell(
                                    label = "Hit rate",
                                    value = "${layer.hitRatePercent}%",
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    clearFeedback = try {
                                        onClearLayerCache(layer.layerId)
                                    } catch (error: Exception) {
                                        CacheClearResult(
                                            success = false,
                                            message = "Unable to clear ${layer.layerName.ifBlank { layer.layerId }}: " +
                                                error::class.java.simpleName
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Clear Layer Cache")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
fun NetworkAndCacheDiagnosticsSheet(
    networkStats: NetworkStats,
    layerCacheStats: Map<String, LayerCacheStats>,
    onClearLayerCache: (String) -> CacheClearResult,
    onResetSessionCounters: () -> Unit = {},
    onResetNetworkStats: () -> Unit = {},
    onDismiss: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    NetworkCacheDiagnosticsSheet(
        networkStats = networkStats,
        layerCacheStats = layerCacheStats,
        onClearLayerCache = onClearLayerCache,
        onResetSessionCounters = onResetSessionCounters,
        onResetNetworkStats = onResetNetworkStats,
        onDismiss = onDismiss,
        modifier = modifier
    )
}

internal fun transportLabel(stats: NetworkStats): String = when (stats.transport) {
    NetworkTransport.WIFI -> "Wi-Fi"
    NetworkTransport.CELLULAR -> "5G"
    NetworkTransport.VPN -> "VPN"
    NetworkTransport.OFFLINE -> "Offline"
    NetworkTransport.UNKNOWN -> "Unknown"
}

internal fun formatMegabytes(bytes: Long): String =
    formatMegabytesDecimal(bytes / (1024.0 * 1024.0))

internal fun formatMegabytesDecimal(megabytes: Double): String {
    val rounded = (megabytes * 10.0).roundToInt() / 10.0
    return "$rounded MB"
}

internal fun formatBandwidth(downstreamKbps: Int, upstreamKbps: Int): String {
    fun mbps(kbps: Int): String =
        if (kbps <= 0) "--" else "${((kbps / 1000.0) * 10.0).roundToInt() / 10.0} Mbps"

    return "${mbps(downstreamKbps)} down / ${mbps(upstreamKbps)} up"
}
