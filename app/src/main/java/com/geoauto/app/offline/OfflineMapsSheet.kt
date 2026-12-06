package com.geoauto.app.offline

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.geoauto.app.ui.components.HudSectionHeader
import com.geoauto.app.ui.components.HudStatusPill
import com.geoauto.app.ui.theme.GeoSweepIcons
import com.geoauto.app.ui.theme.GeoSweepShapes
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.TelemetryNumericStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Phone-only management sheet for MapLibre offline regions.
 *
 * [requestForRegion] supplies the current viewport/style configuration for the name entered here.
 * Returning null lets the host report that a request cannot currently be built (for example, while
 * the map style or camera bounds are unavailable).
 */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun OfflineMapsSheet(
    manager: OfflineCacheManager,
    onDismissRequest: () -> Unit,
    requestForRegion: suspend (name: String) -> OfflineRegionRequest?
) {
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val regions by manager.regions.collectAsState()
    val storageUsedBytes by manager.storageUsedBytes.collectAsState()
    val managerError by manager.lastError.collectAsState()
    var regionName by remember { mutableStateOf("") }
    var actionError by remember { mutableStateOf<String?>(null) }
    var dismissedManagerError by remember { mutableStateOf<String?>(null) }
    var isBusy by remember { mutableStateOf(false) }

    val extendedColors = GeoSweepTheme.extendedColors
    val progressFraction = (storageUsedBytes.toFloat() / manager.storageLimitBytes.coerceAtLeast(1L))
        .coerceIn(0f, 1f)
    val quotaColor = when {
        progressFraction > 0.95f -> extendedColors.errorRed
        progressFraction >= 0.80f -> extendedColors.staleAmber
        else -> MaterialTheme.colorScheme.primary
    }

    fun performAction(action: suspend () -> Unit) {
        scope.launch {
            isBusy = true
            actionError = null
            dismissedManagerError = managerError
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                actionError = error.message ?: "Offline map operation failed."
            } finally {
                isBusy = false
            }
        }
    }

    LaunchedEffect(manager) {
        isBusy = true
        try {
            manager.refresh()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            actionError = error.message ?: "Saved offline regions could not be loaded."
        } finally {
            isBusy = false
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        shape = GeoSweepShapes.large,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 720.dp)
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = GeoSweepIcons.OfflineCloud,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Offline Maps",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismissRequest) {
                    Icon(
                        imageVector = GeoSweepIcons.Close,
                        contentDescription = "Close"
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Storage quota",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "${formatOfflineBytes(storageUsedBytes)} / ${formatOfflineBytes(manager.storageLimitBytes)}",
                            style = TelemetryNumericStyle.copy(fontSize = 13.sp, lineHeight = 18.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    LinearProgressIndicator(
                        progress = { progressFraction },
                        modifier = Modifier.fillMaxWidth(),
                        color = quotaColor,
                        trackColor = quotaColor.copy(alpha = 0.22f)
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
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = regionName,
                        onValueChange = { regionName = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Region name") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        enabled = !isBusy
                    )
                    Button(
                        onClick = {
                            focusManager.clearFocus()
                            performAction {
                                val name = regionName.trim()
                                val request = requestForRegion(name)
                                    ?: throw IllegalStateException("The current map region is unavailable.")
                                require(request.name.trim() == name) {
                                    "The offline request name must match the name entered above."
                                }
                                manager.createRegion(request)
                                regionName = ""
                            }
                        },
                        enabled = !isBusy && regionName.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Download current map area")
                    }
                }
            }

            if (isBusy) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator()
                }
            }

            val visibleError = actionError ?: managerError?.takeUnless { it == dismissedManagerError }
            if (!visibleError.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = GeoSweepShapes.small
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = visibleError,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall
                        )
                        TextButton(onClick = {
                            actionError = null
                            dismissedManagerError = managerError
                        }) {
                            Text("Dismiss")
                        }
                    }
                }
            }

            HorizontalDivider(color = extendedColors.hudBorder)
            HudSectionHeader(
                title = "Saved regions",
                icon = GeoSweepIcons.Layers
            )
            if (regions.isEmpty()) {
                Text(
                    text = if (isBusy) "Loading saved regions…" else "No saved regions yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                regions.forEach { region ->
                    OfflineRegionCard(
                        region = region,
                        enabled = !isBusy,
                        onPauseOrResume = {
                            performAction {
                                if (region.isActive) manager.pause(region.id)
                                else manager.resume(region.id)
                            }
                        },
                        onDelete = {
                            performAction { manager.deleteRegion(region.id) }
                        }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun OfflineRegionCard(
    region: OfflineRegionSummary,
    enabled: Boolean,
    onPauseOrResume: () -> Unit,
    onDelete: () -> Unit
) {
    val extendedColors = GeoSweepTheme.extendedColors
    val (statusLabel, statusColor) = when {
        region.isComplete -> "Downloaded" to extendedColors.liveGreen
        region.isActive -> "Downloading" to extendedColors.sweepCyan
        else -> "Paused" to extendedColors.staleAmber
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = region.name,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                HudStatusPill(
                    text = statusLabel,
                    color = statusColor
                )
            }
            Text(
                text = "${region.completedResources} / ${region.requiredResources} resources · " +
                    formatOfflineBytes(region.completedBytes),
                style = TelemetryNumericStyle.copy(fontSize = 12.sp, lineHeight = 16.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LinearProgressIndicator(
                progress = { region.progress },
                modifier = Modifier.fillMaxWidth(),
                color = statusColor,
                trackColor = statusColor.copy(alpha = 0.22f)
            )
            region.error?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!region.isComplete) {
                    OutlinedButton(
                        onClick = onPauseOrResume,
                        enabled = enabled
                    ) {
                        Text(if (region.isActive) "Pause" else "Resume")
                    }
                }
                TextButton(onClick = onDelete, enabled = enabled) {
                    Text("Delete")
                }
            }
        }
    }
}

private fun formatOfflineBytes(bytes: Long): String =
    String.format(Locale.getDefault(), "%.1f MB", bytes.coerceAtLeast(0L) / (1024.0 * 1024.0))
