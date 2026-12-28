package com.geoauto.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.geoauto.app.BuildConfig
import com.geoauto.app.R
import com.geoauto.app.config.PortableConfig
import com.geoauto.app.config.PortableConfigCodec
import com.geoauto.app.config.PortableLayerPreset
import com.geoauto.app.config.PortableOgcEndpoint
import com.geoauto.app.config.UnitPreference
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.ui.components.GeoSweepAnimatedLogo
import com.geoauto.app.ui.components.HudGlassCard
import com.geoauto.app.ui.components.HudSectionHeader
import com.geoauto.app.ui.components.HudStatusPill
import com.geoauto.app.ui.theme.GeoSweepIcons
import com.geoauto.app.ui.theme.GeoSweepShapes
import com.geoauto.app.ui.theme.GeoSweepTheme
import java.net.URI

/**
 * In-app About, Safety, Attribution, Privacy, Portable Config, and Open-Source License sheet.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AboutGeoSweepSheet(
    activeEndpoint: String,
    activeLayers: List<MapLayerConfig>,
    playbackSourceLabel: String,
    onImportPortableConfig: ((PortableConfig) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val extendedColors = GeoSweepTheme.extendedColors

    var exportStatus by remember { mutableStateOf<String?>(null) }
    var exportIsError by remember { mutableStateOf(false) }
    var importExpanded by remember { mutableStateOf(false) }
    var importJson by remember { mutableStateOf("") }
    var importStatus by remember { mutableStateOf<String?>(null) }
    var importIsError by remember { mutableStateOf(false) }
    var pendingOpaquePathConfig by remember { mutableStateOf<PortableConfig?>(null) }
    val displayEndpoint = remember(activeEndpoint) {
        sanitizeEndpointForDisplay(activeEndpoint)
    }
    val layerHosts = remember(activeLayers) {
        activeLayers.map { layer -> extractHost(layer.urlTemplate) ?: "Configured host" }
    }

    fun exportPortableConfig(config: PortableConfig, reviewedUrls: Set<String> = emptySet()) {
        runCatching {
            val json = PortableConfigCodec.encode(config, confirmedOpaquePathUrls = reviewedUrls)
            val clipboard = context.getSystemService(ClipboardManager::class.java)
                ?: error("Unable to access clipboard.")
            val clip = ClipData.newPlainText("GeoSweep Portable Config", json).apply {
                description.extras = PersistableBundle().apply {
                    putBoolean("android.content.extra.IS_SENSITIVE", true)
                }
            }
            clipboard.setPrimaryClip(clip)
        }.onSuccess {
            exportIsError = false
            exportStatus = "Copied reviewed configuration to clipboard."
        }.onFailure { error ->
            exportIsError = true
            exportStatus = error.message ?: "Unable to export portable configuration."
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = GeoSweepShapes.large,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Brand header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                GeoSweepAnimatedLogo(
                    rawResId = R.raw.geosweep_logo_animated,
                    contentDescription = stringResource(R.string.app_name),
                    size = 72.dp
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.about_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        HudStatusPill(
                            text = "v${BuildConfig.VERSION_NAME}",
                            color = MaterialTheme.colorScheme.primary,
                            showDot = false
                        )
                    }
                    Text(
                        text = stringResource(R.string.app_tagline),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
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

            // 2. Safety & Live Data Notice
            HudGlassCard(modifier = Modifier.fillMaxWidth()) {
                HudSectionHeader(
                    title = stringResource(R.string.safety_modal_title),
                    icon = GeoSweepIcons.WarningAmber
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.safety_modal_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // 3. Active Map & Data Attributions
            HudGlassCard(modifier = Modifier.fillMaxWidth()) {
                HudSectionHeader(
                    title = "Active Map & Data Attributions",
                    icon = GeoSweepIcons.Layers
                )
                Spacer(modifier = Modifier.height(8.dp))
                AttributionRow(
                    label = "Basemap",
                    value = "© OpenFreeMap · © OpenStreetMap contributors"
                )
                AttributionRow(
                    label = "6h Playback Source",
                    value = playbackSourceLabel.ifBlank { "Configured temporal feed" }
                )
                AttributionRow(
                    label = "OGC Endpoint",
                    value = displayEndpoint
                )
                if (activeLayers.isNotEmpty()) {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        color = extendedColors.hudBorder
                    )
                    Text(
                        text = "Configured Layers",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    activeLayers.forEachIndexed { index, layer ->
                        val host = layerHosts[index]
                        val stateLabel = if (layer.enabled) "Active" else "Hidden"
                        Text(
                            text = "• ${layer.name} ($stateLabel) — $host",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 4. Privacy & On-Device Security
            HudGlassCard(modifier = Modifier.fillMaxWidth()) {
                HudSectionHeader(
                    title = "Privacy & On-Device Security",
                    icon = GeoSweepIcons.InfoShield
                )
                Spacer(modifier = Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    BulletLine("Zero third-party advertising, analytics, or tracking SDKs.")
                    BulletLine("GPS position and heading stay on-device except direct HTTP requests to your configured OGC/tile servers.")
                    BulletLine("Optional private OGC credentials are encrypted locally via Android Keystore (AES-GCM).")
                    BulletLine("Opt-in local drive track logging is off by default and excluded from cloud/device backups.")
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { uriHandler.openUri(PRIVACY_POLICY_URL) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Privacy Policy")
                    }
                    OutlinedButton(
                        onClick = { uriHandler.openUri(TERMS_OF_SERVICE_URL) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Terms")
                    }
                }
            }

            // 5. Portable Configuration
            HudGlassCard(modifier = Modifier.fillMaxWidth()) {
                HudSectionHeader(
                    title = "Portable Configuration",
                    subtitle = "Sanitized JSON without credentials or URL query parameters",
                    icon = GeoSweepIcons.LockKey
                )
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        runCatching {
                            buildSanitizedPortableConfig(activeEndpoint, activeLayers)
                        }.onSuccess { config ->
                            val opaqueUrls = config.endpoints.map { it.url }
                                .filter(PortableConfigCodec::requiresPathConfirmation)
                            if (opaqueUrls.isNotEmpty()) {
                                pendingOpaquePathConfig = config
                            } else {
                                exportPortableConfig(config)
                            }
                        }.onFailure { error ->
                            exportIsError = true
                            exportStatus = error.message ?: "Unable to export portable configuration."
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = GeoSweepIcons.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Copy Sanitized Config JSON")
                }

                if (!exportStatus.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = exportStatus.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (exportIsError) extendedColors.errorRed else extendedColors.liveGreen
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))
                TextButton(
                    onClick = { importExpanded = !importExpanded },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (importExpanded) "Hide Import Config JSON" else "Import Config JSON",
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = if (importExpanded) GeoSweepIcons.ChevronUp else GeoSweepIcons.ChevronDown,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }

                AnimatedVisibility(visible = importExpanded) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = importJson,
                            onValueChange = {
                                importJson = it
                                importStatus = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Sanitized PortableConfig JSON") },
                            placeholder = { Text("{\"schemaVersion\":1,\"endpoints\":[],...}") },
                            minLines = 3,
                            maxLines = 6
                        )
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    PortableConfigCodec.decode(importJson.trim())
                                }.onSuccess { decoded ->
                                    onImportPortableConfig?.invoke(decoded)
                                    importIsError = false
                                    importStatus = "Imported ${decoded.endpoints.size} endpoint(s) and ${decoded.layerPresets.size} layer preset(s)."
                                    importJson = ""
                                }.onFailure { error ->
                                    importIsError = true
                                    importStatus = friendlyImportError(error.message)
                                }
                            },
                            enabled = onImportPortableConfig != null && importJson.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Import")
                        }
                        if (!importStatus.isNullOrBlank()) {
                            Text(
                                text = importStatus.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (importIsError) extendedColors.errorRed else extendedColors.liveGreen
                            )
                        }
                    }
                }
            }

            // 6. Open-Source Software Licenses
            HudGlassCard(modifier = Modifier.fillMaxWidth()) {
                HudSectionHeader(
                    title = "Open-Source Software Licenses",
                    icon = GeoSweepIcons.CheckCircle
                )
                Spacer(modifier = Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    BulletLine("MapLibre Native — BSD-2-Clause")
                    BulletLine("AndroidX / Jetpack Compose / Material 3 / Glance / Car App Library — Apache 2.0")
                    BulletLine("OkHttp — Apache 2.0")
                    BulletLine("Kotlinx Coroutines — Apache 2.0")
                    BulletLine("OGC API - Tiles & EDR — Open Geospatial Consortium")
                }
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 8.dp),
                    color = extendedColors.hudBorder
                )
                Text(
                    text = stringResource(R.string.about_attribution_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    pendingOpaquePathConfig?.let { config ->
        val reviewedUrls = remember(config) {
            config.endpoints.map { it.url }
                .filter(PortableConfigCodec::requiresPathConfirmation)
                .toSet()
        }
        AlertDialog(
            onDismissRequest = { pendingOpaquePathConfig = null },
            title = { Text(stringResource(R.string.privacy_opaque_path_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.privacy_opaque_path_body))
                    reviewedUrls.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingOpaquePathConfig = null
                    exportPortableConfig(config, reviewedUrls)
                }) { Text(stringResource(R.string.privacy_opaque_path_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingOpaquePathConfig = null }) {
                    Text(stringResource(R.string.privacy_opaque_path_cancel))
                }
            }
        )
    }
}

@Composable
private fun AttributionRow(label: String, value: String) {
    Column(modifier = Modifier.padding(vertical = 3.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun BulletLine(text: String) {
    Text(
        text = "• $text",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

private fun sanitizeEndpointForDisplay(endpoint: String): String {
    val sanitized = stripUriCredentialsAndQuery(endpoint)
    return sanitized ?: "Not configured"
}

private fun extractHost(urlTemplate: String): String? = runCatching {
    val sanitized = urlTemplate.replace("{z}", "0").replace("{y}", "0").replace("{x}", "0")
    URI(sanitized).host?.takeIf { it.isNotBlank() }
}.getOrNull()

private fun stripUriCredentialsAndQuery(rawUrl: String): String? {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return null
    val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase() ?: return null
    if (scheme != "http" && scheme != "https") return null
    val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
    val portSuffix = if (uri.port != -1) ":${uri.port}" else ""
    val path = uri.rawPath.orEmpty()
    return "$scheme://$host$portSuffix$path"
}

private fun buildSanitizedPortableConfig(
    activeEndpoint: String,
    activeLayers: List<MapLayerConfig>
): PortableConfig {
    val sanitizedUrl = stripUriCredentialsAndQuery(activeEndpoint)
    val endpoints = if (sanitizedUrl != null) {
        val hostName = runCatching { URI(sanitizedUrl).host }.getOrNull().orEmpty().ifBlank { "Primary OGC" }
        listOf(
            PortableOgcEndpoint(
                name = hostName,
                url = sanitizedUrl
            )
        )
    } else {
        emptyList()
    }
    val layerPresets = activeLayers
        .filter { it.name.isNotBlank() }
        .map { layer ->
            PortableLayerPreset(
                name = layer.name,
                enabled = layer.enabled,
                opacity = layer.opacity.coerceIn(0f, 1f)
            )
        }
    return PortableConfig(
        endpoints = endpoints,
        layerPresets = layerPresets,
        unitPreference = UnitPreference.IMPERIAL
    )
}

private const val PRIVACY_POLICY_URL = "https://geosweep.app/privacy.html"
private const val TERMS_OF_SERVICE_URL = "https://geosweep.app/terms.html"

private fun friendlyImportError(rawMessage: String?): String = when {
    rawMessage.isNullOrBlank() -> "Invalid configuration JSON."
    rawMessage.contains("credentials", ignoreCase = true) ||
        rawMessage.contains("query", ignoreCase = true) ->
        "Rejected: URLs must not contain credentials, query parameters, or fragments."
    else -> "Could not import config: $rawMessage"
}
