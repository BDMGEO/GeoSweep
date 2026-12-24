package com.geoauto.app.networking

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.geoauto.app.BuildConfig
import com.geoauto.app.diagnostics.DriveTrackLoggingState
import com.geoauto.app.ui.components.HudMetricTile
import com.geoauto.app.ui.components.HudStatusPill
import com.geoauto.app.ui.theme.GeoSweepIcons
import com.geoauto.app.ui.theme.GeoSweepShapes
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.TelemetryNumericStyle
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
    val context = LocalContext.current
    var clearFeedback by remember { mutableStateOf<CacheClearResult?>(null) }
    var trackDeleteFeedback by remember { mutableStateOf<String?>(null) }
    var reportFeedback by remember { mutableStateOf<String?>(null) }

    val extendedColors = GeoSweepTheme.extendedColors
    val transportColor = when (networkStats.transport) {
        NetworkTransport.WIFI, NetworkTransport.CELLULAR -> extendedColors.liveGreen
        NetworkTransport.VPN -> extendedColors.staleAmber
        NetworkTransport.OFFLINE -> extendedColors.errorRed
        NetworkTransport.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
        shape = GeoSweepShapes.large,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = GeoSweepIcons.NetworkPulse,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Network & Cache",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                HudStatusPill(
                    text = transportLabel(networkStats),
                    color = transportColor
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                ) {
                    Icon(
                        imageVector = GeoSweepIcons.Close,
                        contentDescription = "Close",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, extendedColors.hudBorder)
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
                        HudMetricTile(
                            label = "HTTP latency",
                            value = "${networkStats.lastLatencyMs} ms",
                            modifier = Modifier.weight(1f)
                        )
                        HudMetricTile(
                            label = "Requests / failures",
                            value = "${networkStats.sessionRequests} / ${networkStats.recentFailureCount}",
                            valueColor = if (networkStats.recentFailureCount > 0) {
                                extendedColors.staleAmber
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HudMetricTile(
                            label = "Session down",
                            value = formatMegabytes(networkStats.sessionBytesDownloaded),
                            modifier = Modifier.weight(1f)
                        )
                        HudMetricTile(
                            label = "Session up",
                            value = formatMegabytes(networkStats.sessionBytesUploaded),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    HudMetricTile(
                        label = "Link (${transportLabel(networkStats)})",
                        value = formatBandwidth(networkStats.downstreamKbps, networkStats.upstreamKbps),
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (networkStats.isMetered) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = extendedColors.staleAmber.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, extendedColors.staleAmber),
                            shape = GeoSweepShapes.small
                        ) {
                            Text(
                                text = "Metered connection — tile and EDR traffic may use data allowances.",
                                modifier = Modifier.padding(10.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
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
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                            shape = GeoSweepShapes.small
                        ) {
                            Text("Reset network", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = onResetSessionCounters,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                            shape = GeoSweepShapes.small
                        ) {
                            Text("Reset counters", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            val body = buildRedactedDiagnosticsEmailBody(networkStats)
                            val intent = Intent(Intent.ACTION_SENDTO).apply {
                                data = Uri.parse("mailto:support@geosweep.app")
                                putExtra(Intent.EXTRA_SUBJECT, "GeoSweep Diagnostics Report (v${BuildConfig.VERSION_NAME})")
                                putExtra(Intent.EXTRA_TEXT, body)
                            }
                            try {
                                context.startActivity(intent)
                                reportFeedback = null
                            } catch (_: ActivityNotFoundException) {
                                reportFeedback = "No email app available to send diagnostics."
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        shape = GeoSweepShapes.small
                    ) {
                        Text("Report Bug / Broken Feed")
                    }

                    reportFeedback?.let { message ->
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            if (driveTrackState != null && onToggleDriveTrackLogging != null && onDeleteDriveTracks != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, extendedColors.hudBorder)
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
                            style = TelemetryNumericStyle.copy(fontSize = 12.sp, lineHeight = 16.sp),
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
                            modifier = Modifier.fillMaxWidth(),
                            shape = GeoSweepShapes.small
                        ) {
                            Icon(
                                imageVector = GeoSweepIcons.Delete,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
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
                    shape = GeoSweepShapes.small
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
                    val isOfflineCacheable = layer.cachePolicy == CachePolicy.OFFLINE_CACHEABLE
                    val policyText = if (isOfflineCacheable) {
                        "Offline cacheable"
                    } else {
                        "Realtime network only"
                    }
                    val policyColor = if (isOfflineCacheable) {
                        extendedColors.liveGreen
                    } else {
                        extendedColors.sweepCyan
                    }
                    val hitRateFraction = (layer.hitRatePercent / 100f).coerceIn(0f, 1f)

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, extendedColors.hudBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = layer.layerName.takeIf { it.isNotBlank() && it != layer.layerId }
                                        ?: formatLayerDisplayName(layer.layerId),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                HudStatusPill(
                                    text = policyText,
                                    color = policyColor
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                HudMetricTile(
                                    label = "Disk",
                                    value = formatMegabytesDecimal(layer.diskSizeMb),
                                    modifier = Modifier.weight(1f)
                                )
                                HudMetricTile(
                                    label = "Tiles",
                                    value = layer.cachedTileCount.toString(),
                                    modifier = Modifier.weight(1f)
                                )
                                HudMetricTile(
                                    label = "Hit rate",
                                    value = "${layer.hitRatePercent}%",
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            LinearProgressIndicator(
                                progress = { hitRateFraction },
                                modifier = Modifier.fillMaxWidth(),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant
                            )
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

internal fun buildRedactedDiagnosticsEmailBody(networkStats: NetworkStats): String {
    val sanitizedFailure = networkStats.lastFailure
        ?.let { com.geoauto.app.diagnostics.DiagnosticsLogger.sanitizeSensitiveText(it) }
        ?.replace(Regex("https?://[^\\s?]+\\?[^\\s]+"), "[redacted-url]")
        ?.take(200)
        ?: "None"
    return buildString {
        appendLine("GeoSweep Redacted Diagnostics (no credentials or GPS coordinates included)")
        appendLine("App Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("Android SDK: ${Build.VERSION.SDK_INT}")
        appendLine("Transport: ${transportLabel(networkStats)} (${if (networkStats.isMetered) "metered" else "unmetered"})")
        appendLine("Last HTTP Latency: ${networkStats.lastLatencyMs} ms")
        appendLine("Session Requests / Failures: ${networkStats.sessionRequests} / ${networkStats.recentFailureCount}")
        appendLine("Recent Failure: $sanitizedFailure")
    }
}
