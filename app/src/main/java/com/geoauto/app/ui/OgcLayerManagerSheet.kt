package com.geoauto.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.geoauto.app.catalog.CatalogLayer
import com.geoauto.app.catalog.CatalogLayerMapper
import com.geoauto.app.catalog.CatalogLoadResult
import com.geoauto.app.catalog.CatalogRepository
import com.geoauto.app.catalog.CatalogSource
import com.geoauto.app.data.OgcCoordinateFormatter
import com.geoauto.app.data.network.AndroidKeystoreOgcCredentialProvider
import com.geoauto.app.data.network.OgcCollection
import com.geoauto.app.data.network.OgcEndpointDiscoveryClient
import com.geoauto.app.data.network.SatcorpsDataFreshnessClient
import com.geoauto.app.data.network.formatSatcorpsTileTime
import com.geoauto.app.map.RadarColorMode
import com.geoauto.app.map.RadarColorPalette
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType
import com.geoauto.app.offline.VectorStyleLayerType
import com.geoauto.app.ui.components.HudSectionHeader
import com.geoauto.app.ui.components.HudStatusPill
import com.geoauto.app.ui.theme.GeoSweepIcons
import com.geoauto.app.ui.theme.GeoSweepShapes
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.TelemetryNumericStyle
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

/**
 * Standalone OGC endpoint discovery and layer configuration sheet.
 *
 * The parent owns persistence and map application: use [onApply] to receive the edited
 * endpoint and ordered layer list. Credential values are written directly to the Keystore-backed
 * provider and are cleared from the form after saving.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OgcLayerManagerSheet(
    initialEndpoint: String,
    initialLayers: List<MapLayerConfig>,
    onApply: suspend (endpoint: String, layers: List<MapLayerConfig>) -> Unit,
    onDismiss: () -> Unit,
    credentialProvider: AndroidKeystoreOgcCredentialProvider? = null,
    freshnessClient: SatcorpsDataFreshnessClient,
    discoveryClientFactory: (String) -> OgcEndpointDiscoveryClient = { endpoint ->
        OgcEndpointDiscoveryClient(baseUrl = endpoint)
    },
    catalogRepository: CatalogRepository? = null,
    radarColorMode: RadarColorMode = RadarColorMode.STANDARD_NEXRAD,
    onRadarColorModeChange: (RadarColorMode) -> Unit = {},
    onActivateTemporalPreset: ((CatalogLayer) -> Unit)? = null
) {
    var endpoint by remember(initialEndpoint) { mutableStateOf(initialEndpoint) }
    val layers = remember(initialLayers) { mutableStateListOf(*initialLayers.toTypedArray()) }
    var collections by remember { mutableStateOf<List<OgcCollection>>(emptyList()) }
    var selectedCollection by remember { mutableStateOf<OgcCollection?>(null) }
    var discoveryError by remember { mutableStateOf<String?>(null) }
    var isDiscovering by remember { mutableStateOf(false) }
    var layerName by remember { mutableStateOf("") }
    var tileTemplate by remember { mutableStateOf("") }
    var layerType by remember { mutableStateOf(MapLayerType.RASTER) }
    var sourceLayer by remember { mutableStateOf("") }
    var cachePolicy by remember { mutableStateOf(CachePolicy.OFFLINE_CACHEABLE) }
    var satcorpsTime by remember { mutableStateOf("") }
    var satcorpsTimeEdited by remember { mutableStateOf(false) }
    var satcorpsError by remember { mutableStateOf<String?>(null) }
    var satcorpsFreshnessMessage by remember { mutableStateOf("Checking latest available data time…") }
    var satcorpsFreshnessSuccess by remember { mutableStateOf<Boolean?>(null) }
    var isRefreshingSatcorpsTime by remember { mutableStateOf(false) }
    var configurationError by remember { mutableStateOf<String?>(null) }
    var applyError by remember { mutableStateOf<String?>(null) }
    var isApplyingConfiguration by remember { mutableStateOf(false) }
    var credentialValue by remember { mutableStateOf("") }
    var credentialMode by remember { mutableStateOf(CredentialMode.BEARER) }
    var credentialStatus by remember { mutableStateOf<String?>(null) }
    var credentialStatusIsError by remember { mutableStateOf(false) }
    val credentialOrigin = credentialOriginForEndpoint(endpoint)
    var hasStoredCredential by remember(credentialOrigin) { mutableStateOf(false) }
    var catalogResult by remember { mutableStateOf<CatalogLoadResult?>(null) }
    var catalogError by remember { mutableStateOf<String?>(null) }
    var isLoadingCatalog by remember { mutableStateOf(false) }
    var advancedExpanded by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val extendedColors = GeoSweepTheme.extendedColors

    suspend fun refreshCatalog() {
        val repository = catalogRepository ?: return
        isLoadingCatalog = true
        catalogError = null
        try {
            catalogResult = withContext(Dispatchers.IO) {
                repository.resolveCatalog()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            catalogError = error.message ?: "Could not load catalog presets."
        } finally {
            isLoadingCatalog = false
        }
    }

    suspend fun refreshSatcorpsLatestTime(forceUpdate: Boolean = false) {
        isRefreshingSatcorpsTime = true
        try {
            freshnessClient.fetchLatestDataTime().fold(
                onSuccess = { instant ->
                    val latestTime = formatSatcorpsTileTime(instant)
                    if (forceUpdate || !satcorpsTimeEdited) {
                        satcorpsTime = latestTime
                        satcorpsTimeEdited = false
                    }
                    satcorpsFreshnessSuccess = true
                    satcorpsFreshnessMessage = "Latest available: $latestTime UTC"
                },
                onFailure = { error ->
                    satcorpsFreshnessSuccess = false
                    satcorpsFreshnessMessage =
                        "Could not fetch latest time: ${error.message ?: "request failed"}. Enter a time manually."
                }
            )
        } finally {
            isRefreshingSatcorpsTime = false
        }
    }

    LaunchedEffect(credentialProvider, credentialOrigin) {
        hasStoredCredential = credentialOrigin?.let { origin ->
            credentialProvider?.hasCredentials(origin) == true
        } ?: false
    }

    LaunchedEffect(freshnessClient) {
        refreshSatcorpsLatestTime()
    }

    LaunchedEffect(catalogRepository) {
        refreshCatalog()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = GeoSweepShapes.large,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
        ) {
            // Sheet Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = GeoSweepIcons.Layers,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "OGC Endpoints & Layers",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Configure OGC API - Tiles, credentials & SatCORPS feeds",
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

            HorizontalDivider(color = extendedColors.hudBorder.copy(alpha = 0.6f))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 1. Radar Display & Colorblind-Safe Mode (CUD)
                OgcSectionCard {
                    HudSectionHeader(
                        title = "Radar & Overlay Palette",
                        icon = GeoSweepIcons.RadarSweep
                    )
                    val isCudEnabled = radarColorMode == RadarColorMode.CUD_COLORBLIND_SAFE
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable {
                                val nextMode = if (isCudEnabled) {
                                    RadarColorMode.STANDARD_NEXRAD
                                } else {
                                    RadarColorMode.CUD_COLORBLIND_SAFE
                                }
                                onRadarColorModeChange(nextMode)
                            }
                            .semantics(mergeDescendants = true) {},
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Colorblind-Safe Radar (CUD)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (isCudEnabled) {
                                    "Okabe-Ito high-contrast blue, amber, and magenta palette active"
                                } else {
                                    "Standard NWS/IEM NEXRAD reflectivity colors"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = isCudEnabled,
                            onCheckedChange = { checked ->
                                onRadarColorModeChange(
                                    if (checked) RadarColorMode.CUD_COLORBLIND_SAFE
                                    else RadarColorMode.STANDARD_NEXRAD
                                )
                            }
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .border(1.dp, extendedColors.hudBorder, RoundedCornerShape(5.dp))
                    ) {
                        RadarColorPalette.stopsFor(radarColorMode).forEach { stop ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(10.dp)
                                    .background(stop.toComposeColor())
                            )
                        }
                    }
                }

                // 2. Catalog Presets Section
                if (catalogRepository != null) {
                    OgcSectionCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Catalog presets",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            catalogResult?.let { resolved ->
                                HudStatusPill(
                                    text = catalogSourceLabel(resolved.source),
                                    color = catalogSourceColor(resolved.source)
                                )
                            }
                            IconButton(
                                onClick = { scope.launch { refreshCatalog() } },
                                enabled = !isLoadingCatalog,
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            ) {
                                Icon(
                                    imageVector = GeoSweepIcons.Refresh,
                                    contentDescription = "Refresh catalog",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        catalogError?.let { error ->
                            Text(
                                text = error,
                                style = MaterialTheme.typography.bodySmall,
                                color = extendedColors.errorRed
                            )
                        }

                        catalogResult?.let { resolved ->
                            val friendlyCatalogStatus = when (resolved.source) {
                                CatalogSource.REMOTE_VERIFIED,
                                CatalogSource.LOCAL_CACHE_NOT_MODIFIED ->
                                    "Using signed remote catalog"
                                CatalogSource.LOCAL_CACHE_FALLBACK,
                                CatalogSource.BUNDLED_ASSET_FALLBACK ->
                                    "Using built-in verified catalog"
                            }
                            Text(
                                text = friendlyCatalogStatus,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            resolved.catalog.layers.forEach { catalogLayer ->
                                val previewPreset = CatalogLayerMapper.toMapLayerConfig(catalogLayer, layers)
                                val isTemporalRadarPreset = previewPreset == null &&
                                    catalogLayer.protocol.equals("XYZ_TEMPORAL", ignoreCase = true)
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                                    border = BorderStroke(1.dp, extendedColors.hudBorder)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = catalogLayer.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = catalogLayer.attribution,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (previewPreset != null) {
                                            FilledTonalButton(
                                                onClick = {
                                                    CatalogLayerMapper.toMapLayerConfig(catalogLayer, layers)
                                                        ?.let(layers::add)
                                                },
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            ) {
                                                Text("Add preset")
                                            }
                                        } else if (isTemporalRadarPreset && onActivateTemporalPreset != null) {
                                            FilledTonalButton(
                                                onClick = {
                                                    onActivateTemporalPreset(catalogLayer)
                                                    onDismiss()
                                                },
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            ) {
                                                Text("Activate")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. NASA SatCORPS Cloud Product Section
                OgcSectionCard {
                    HudSectionHeader(
                        title = "NASA SatCORPS Cloud Product",
                        icon = GeoSweepIcons.RadarSweep
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(Color.White, Color(0xFFFF00FF))
                                    )
                                )
                                .border(
                                    width = 1.dp,
                                    color = extendedColors.hudBorder,
                                    shape = RoundedCornerShape(5.dp)
                                )
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "0",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "100 µm",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val freshnessPill = when {
                            isRefreshingSatcorpsTime -> "Checking" to extendedColors.staleAmber
                            satcorpsFreshnessSuccess == true -> "Live" to extendedColors.liveGreen
                            satcorpsFreshnessSuccess == false -> "Manual" to extendedColors.staleAmber
                            else -> "Pending" to MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        HudStatusPill(
                            text = freshnessPill.first,
                            color = freshnessPill.second
                        )
                        Text(
                            text = satcorpsFreshnessMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Button(
                        onClick = {
                            satcorpsError = runCatching {
                                layers.add(createSatcorpsCloudParticleSizeLayer(layers, satcorpsTime))
                                null
                            }.getOrElse { it.message ?: "Invalid SatCORPS time." }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Add cloud effective particle size")
                    }

                    satcorpsError?.let { error ->
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = extendedColors.errorRed
                        )
                    }
                }

                // 4. Advanced / Custom OGC Server (Collapsed by default)
                OgcSectionCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { advancedExpanded = !advancedExpanded }
                            .semantics(mergeDescendants = true) {},
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = GeoSweepIcons.Crosshair,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Advanced / Custom OGC Server",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = if (advancedExpanded) GeoSweepIcons.ChevronUp else GeoSweepIcons.ChevronDown,
                            contentDescription = if (advancedExpanded) "Collapse advanced settings" else "Expand advanced settings",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    AnimatedVisibility(visible = advancedExpanded) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            catalogResult?.let { resolved ->
                                Text(
                                    text = "Catalog ${resolved.catalog.catalogVersion} · " +
                                        "${catalogSourceLabel(resolved.source)} (${resolved.diagnosticCode})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            OutlinedTextField(
                                value = satcorpsTime,
                                onValueChange = {
                                    satcorpsTime = it
                                    satcorpsTimeEdited = true
                                    satcorpsError = null
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("SatCORPS Zarr UTC time (YYYY-MM-DDTHH:mm)") },
                                supportingText = {
                                    Text("Manual override for NASA SatCORPS cloud effective particle size")
                                },
                                trailingIcon = {
                                    IconButton(
                                        onClick = {
                                            scope.launch { refreshSatcorpsLatestTime(forceUpdate = true) }
                                        },
                                        enabled = !isRefreshingSatcorpsTime,
                                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                    ) {
                                        Icon(
                                            imageVector = GeoSweepIcons.Refresh,
                                            contentDescription = "Refresh latest SatCORPS time",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                },
                                singleLine = true
                            )

                            HorizontalDivider(color = extendedColors.hudBorder.copy(alpha = 0.6f))

                            OutlinedTextField(
                                value = endpoint,
                                onValueChange = {
                                    endpoint = it
                                    collections = emptyList()
                                    selectedCollection = null
                                    discoveryError = null
                                    applyError = null
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Custom OGC API base URL") },
                                singleLine = true,
                                supportingText = { Text("HTTPS recommended; credentials are supplied separately.") }
                            )

                            if (credentialProvider != null) {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                                    border = BorderStroke(1.dp, extendedColors.hudBorder)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = GeoSweepIcons.LockKey,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = "Secure credentials",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.weight(1f)
                                            )
                                            HudStatusPill(
                                                text = if (hasStoredCredential) "Encrypted" else "None",
                                                color = if (hasStoredCredential) {
                                                    extendedColors.liveGreen
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                }
                                            )
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            FilterChip(
                                                selected = credentialMode == CredentialMode.BEARER,
                                                onClick = { credentialMode = CredentialMode.BEARER },
                                                label = { Text("Bearer token") }
                                            )
                                            FilterChip(
                                                selected = credentialMode == CredentialMode.API_KEY,
                                                onClick = { credentialMode = CredentialMode.API_KEY },
                                                label = { Text("API key") }
                                            )
                                        }

                                        OutlinedTextField(
                                            value = credentialValue,
                                            onValueChange = { credentialValue = it },
                                            modifier = Modifier.fillMaxWidth(),
                                            label = {
                                                Text(
                                                    if (credentialMode == CredentialMode.BEARER) {
                                                        "Bearer token"
                                                    } else {
                                                        "API key"
                                                    }
                                                )
                                            },
                                            singleLine = true,
                                            visualTransformation = PasswordVisualTransformation(),
                                            supportingText = {
                                                Text(
                                                    credentialOrigin?.let { "Stored encrypted for $it" }
                                                        ?: "Credentials require an HTTPS endpoint."
                                                )
                                            }
                                        )

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Button(
                                                onClick = {
                                                    val origin = credentialOrigin
                                                    if (origin == null) {
                                                        credentialStatusIsError = true
                                                        credentialStatus = "Enter a valid HTTPS endpoint first."
                                                    } else {
                                                        try {
                                                            if (credentialMode == CredentialMode.BEARER) {
                                                                credentialProvider.storeBearerToken(origin, credentialValue)
                                                            } else {
                                                                credentialProvider.storeApiKey(origin, credentialValue)
                                                            }
                                                            credentialValue = ""
                                                            hasStoredCredential = true
                                                            credentialStatusIsError = false
                                                            credentialStatus = "Credential stored securely."
                                                        } catch (error: IllegalArgumentException) {
                                                            credentialStatusIsError = true
                                                            credentialStatus = error.message ?: "Credential is invalid."
                                                        } catch (_: IllegalStateException) {
                                                            credentialStatusIsError = true
                                                            credentialStatus = "Could not store the credential securely."
                                                        }
                                                    }
                                                },
                                                enabled = credentialOrigin != null && credentialValue.isNotBlank(),
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            ) {
                                                Text("Store")
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    val origin = credentialOrigin
                                                    if (origin != null) {
                                                        try {
                                                            val removed = credentialProvider.removeCredentials(origin)
                                                            hasStoredCredential = false
                                                            credentialValue = ""
                                                            credentialStatusIsError = false
                                                            credentialStatus = if (removed) {
                                                                "Stored credential removed."
                                                            } else {
                                                                "No stored credential for this origin."
                                                            }
                                                        } catch (_: IllegalArgumentException) {
                                                            credentialStatusIsError = true
                                                            credentialStatus = "Enter a valid HTTPS endpoint first."
                                                        } catch (_: IllegalStateException) {
                                                            credentialStatusIsError = true
                                                            credentialStatus = "Could not remove the stored credential."
                                                        }
                                                    }
                                                },
                                                enabled = hasStoredCredential && credentialOrigin != null,
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            ) {
                                                Text("Remove")
                                            }
                                        }

                                        credentialStatus?.let { status ->
                                            Text(
                                                text = status,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (credentialStatusIsError) {
                                                    extendedColors.errorRed
                                                } else {
                                                    extendedColors.liveGreen
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            Button(
                                onClick = {
                                    val safeEndpoint = validateEndpoint(endpoint)
                                    if (safeEndpoint == null) {
                                        discoveryError =
                                            "Enter an absolute HTTP(S) base URL without user info or query parameters."
                                    } else {
                                        isDiscovering = true
                                        discoveryError = null
                                        scope.launch {
                                            val result = try {
                                                discoveryClientFactory(safeEndpoint).discoverCollections()
                                            } catch (error: CancellationException) {
                                                throw error
                                            } catch (error: Exception) {
                                                Result.failure(error)
                                            }
                                            result.fold(
                                                onSuccess = {
                                                    collections = it
                                                    selectedCollection = null
                                                    if (it.isEmpty()) {
                                                        discoveryError = "No collections were returned."
                                                    }
                                                },
                                                onFailure = {
                                                    discoveryError = it.message ?: "Collection discovery failed."
                                                }
                                            )
                                            isDiscovering = false
                                        }
                                    }
                                },
                                enabled = !isDiscovering,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                            ) {
                                if (isDiscovering) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Text(if (isDiscovering) "Discovering…" else "Discover collections")
                            }

                            discoveryError?.let { error ->
                                Text(
                                    text = error,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extendedColors.errorRed
                                )
                            }
                        }
                    }
                }

                // 4. Discovered Collections & Layer Builder
                if (collections.isNotEmpty() || selectedCollection != null) {
                    OgcSectionCard {
                        HudSectionHeader(
                            title = "Discovered collections",
                            icon = GeoSweepIcons.Layers,
                            trailing = {
                                HudStatusPill(
                                    text = "${collections.size}",
                                    color = MaterialTheme.colorScheme.primary,
                                    showDot = false
                                )
                            }
                        )

                        collections.forEach { collection ->
                            val isSelected = selectedCollection?.id == collection.id
                            val selectCollection = {
                                selectedCollection = collection
                                layerName = collection.title ?: collection.id
                                tileTemplate = inferTileTemplate(collection, endpoint).orEmpty()
                                configurationError = null
                            }
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(onClick = selectCollection),
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                                } else {
                                    MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                                },
                                border = BorderStroke(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        extendedColors.hudBorder
                                    }
                                )
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = collection.title ?: collection.id,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (collection.title != null) {
                                        Text(
                                            text = collection.id,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    collection.description?.let { description ->
                                        Text(
                                            text = description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        if (selectedCollection != null) {
                            HorizontalDivider(color = extendedColors.hudBorder.copy(alpha = 0.6f))
                            Text(
                                text = "Configure selected collection",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            OutlinedTextField(
                                value = layerName,
                                onValueChange = { layerName = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Layer name") },
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = tileTemplate,
                                onValueChange = { tileTemplate = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Tile URL template") },
                                supportingText = { Text("OGC order: {z}/{y}/{x} (row before column).") },
                                singleLine = true
                            )
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                FilterChip(
                                    selected = layerType == MapLayerType.RASTER,
                                    onClick = { layerType = MapLayerType.RASTER },
                                    label = { Text("Raster") }
                                )
                                FilterChip(
                                    selected = layerType == MapLayerType.VECTOR,
                                    onClick = { layerType = MapLayerType.VECTOR },
                                    label = { Text("Vector") }
                                )
                            }
                            if (layerType == MapLayerType.VECTOR) {
                                OutlinedTextField(
                                    value = sourceLayer,
                                    onValueChange = { sourceLayer = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("Vector source-layer") },
                                    singleLine = true
                                )
                            }
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                FilterChip(
                                    selected = cachePolicy == CachePolicy.OFFLINE_CACHEABLE,
                                    onClick = { cachePolicy = CachePolicy.OFFLINE_CACHEABLE },
                                    label = { Text("Offline cacheable") }
                                )
                                FilterChip(
                                    selected = cachePolicy == CachePolicy.REALTIME_NETWORK_ONLY,
                                    onClick = { cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY },
                                    label = { Text("Real-time network only") }
                                )
                            }
                            configurationError?.let { error ->
                                Text(
                                    text = error,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extendedColors.errorRed
                                )
                            }
                            Button(
                                onClick = {
                                    val collection = selectedCollection ?: return@Button
                                    configurationError = runCatching {
                                        val template = normalizeTileTemplate(tileTemplate)
                                        val id = uniqueLayerId(collection.id, layers)
                                        val config = MapLayerConfig(
                                            id = id,
                                            name = layerName.trim(),
                                            urlTemplate = template,
                                            type = layerType,
                                            sourceLayer = if (layerType == MapLayerType.VECTOR) {
                                                sourceLayer.trim()
                                            } else {
                                                null
                                            },
                                            cachePolicy = cachePolicy,
                                            vectorStyleLayerType = VectorStyleLayerType.LINE
                                        )
                                        layers.add(config)
                                        selectedCollection = null
                                        null
                                    }.getOrElse { it.message ?: "Invalid layer configuration." }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Add layer")
                            }
                        }
                    }
                }

                // 5. Configured Layers Stack
                OgcSectionCard {
                    HudSectionHeader(
                        title = "Configured layers",
                        icon = GeoSweepIcons.Layers,
                        trailing = {
                            HudStatusPill(
                                text = "${layers.size}",
                                color = MaterialTheme.colorScheme.primary,
                                showDot = false
                            )
                        }
                    )

                    if (layers.isEmpty()) {
                        Text(
                            text = "No layers configured.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    layers.forEachIndexed { index, layer ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                            border = BorderStroke(1.dp, extendedColors.hudBorder)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Checkbox(
                                        checked = layer.enabled,
                                        onCheckedChange = { enabled ->
                                            layers[index] = layer.copy(enabled = enabled)
                                        }
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = layer.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            HudStatusPill(
                                                text = if (layer.type == MapLayerType.RASTER) "Raster" else "Vector",
                                                color = MaterialTheme.colorScheme.primary,
                                                showDot = false
                                            )
                                            HudStatusPill(
                                                text = if (layer.cachePolicy == CachePolicy.OFFLINE_CACHEABLE) {
                                                    "Offline cacheable"
                                                } else {
                                                    "Real-time"
                                                },
                                                color = if (layer.cachePolicy == CachePolicy.OFFLINE_CACHEABLE) {
                                                    extendedColors.liveGreen
                                                } else {
                                                    extendedColors.staleAmber
                                                },
                                                showDot = false
                                            )
                                        }
                                        Text(
                                            text = layer.urlTemplate,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Text(
                                    text = "Opacity: ${(layer.opacity * 100).toInt()}%",
                                    style = TelemetryNumericStyle.copy(fontSize = 13.sp),
                                    color = MaterialTheme.colorScheme.onSurface
                                )

                                Slider(
                                    value = layer.opacity,
                                    onValueChange = { opacity ->
                                        layers[index] = layer.copy(opacity = opacity)
                                    },
                                    valueRange = 0f..1f
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TextButton(
                                        onClick = {
                                            if (index > 0) {
                                                val item = layers.removeAt(index)
                                                layers.add(index - 1, item)
                                            }
                                        },
                                        enabled = index > 0,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Icon(
                                            imageVector = GeoSweepIcons.ChevronUp,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Up")
                                    }
                                    TextButton(
                                        onClick = {
                                            if (index < layers.lastIndex) {
                                                val item = layers.removeAt(index)
                                                layers.add(index + 1, item)
                                            }
                                        },
                                        enabled = index < layers.lastIndex,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Icon(
                                            imageVector = GeoSweepIcons.ChevronDown,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Down")
                                    }
                                    TextButton(
                                        onClick = { layers.removeAt(index) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Icon(
                                            imageVector = GeoSweepIcons.Delete,
                                            contentDescription = null,
                                            tint = extendedColors.errorRed,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Remove", color = extendedColors.errorRed)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Sticky Footer
            HorizontalDivider(color = extendedColors.hudBorder.copy(alpha = 0.6f))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .padding(bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                applyError?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = extendedColors.errorRed
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = {
                            val safeEndpoint = validateEndpoint(endpoint)
                            if (safeEndpoint == null) {
                                discoveryError =
                                    "Enter an absolute HTTP(S) base URL without user info or query parameters."
                            } else {
                                scope.launch {
                                    isApplyingConfiguration = true
                                    applyError = null
                                    try {
                                        onApply(safeEndpoint, layers.toList())
                                        onDismiss()
                                    } catch (error: Exception) {
                                        applyError = error.message ?: "Configuration could not be saved."
                                    } finally {
                                        isApplyingConfiguration = false
                                    }
                                }
                            }
                        },
                        enabled = validateEndpoint(endpoint) != null && !isApplyingConfiguration,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (isApplyingConfiguration) "Saving…" else "Apply")
                    }
                }
            }
        }
    }
}

@Composable
private fun OgcSectionCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val extendedColors = GeoSweepTheme.extendedColors
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
        border = BorderStroke(1.dp, extendedColors.hudBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }
}

@Composable
private fun catalogSourceColor(source: CatalogSource): Color {
    val extended = GeoSweepTheme.extendedColors
    return when (source) {
        CatalogSource.REMOTE_VERIFIED -> extended.liveGreen
        CatalogSource.LOCAL_CACHE_NOT_MODIFIED -> MaterialTheme.colorScheme.primary
        CatalogSource.LOCAL_CACHE_FALLBACK,
        CatalogSource.BUNDLED_ASSET_FALLBACK -> extended.staleAmber
    }
}

internal fun validateEndpoint(value: String): String? {
    val url = value.trim().toHttpUrlOrNull() ?: return null
    if (url.scheme != "https" && url.scheme != "http") return null
    if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
    if (url.query != null || url.fragment != null) return null
    return url.toString().trimEnd('/')
}

internal fun credentialOriginForEndpoint(value: String): String? {
    val endpoint = validateEndpoint(value)?.toHttpUrlOrNull() ?: return null
    if (!endpoint.isHttps || endpoint.username.isNotEmpty() || endpoint.password.isNotEmpty()) {
        return null
    }
    return endpoint.newBuilder()
        .encodedPath("/")
        .query(null)
        .fragment(null)
        .build()
        .toString()
        .trimEnd('/')
}

private enum class CredentialMode {
    BEARER,
    API_KEY
}

private fun catalogSourceLabel(source: CatalogSource): String = when (source) {
    CatalogSource.REMOTE_VERIFIED -> "Remote verified"
    CatalogSource.LOCAL_CACHE_NOT_MODIFIED -> "Cached (304)"
    CatalogSource.LOCAL_CACHE_FALLBACK -> "Cached fallback"
    CatalogSource.BUNDLED_ASSET_FALLBACK -> "Bundled fallback"
}

internal fun inferTileTemplate(collection: OgcCollection, endpoint: String): String? {
    val tileLink = collection.links.firstOrNull { link ->
        val rel = link.rel.orEmpty().lowercase()
        rel.contains("tile") || link.href.contains("/tiles", ignoreCase = true)
    } ?: return null
    var href = tileLink.href
    if (!href.contains("{z}") && !href.contains("{tileMatrix}")) {
        href = when {
            href.endsWith("/") -> "${href}WebMercatorQuad/{z}/{y}/{x}"
            href.endsWith("/tiles", ignoreCase = true) ->
                "$href/WebMercatorQuad/{z}/{y}/{x}"
            href.endsWith("/{tileMatrixSetId}") ->
                "$href/{z}/{y}/{x}"
            else -> return null
        }
    }
    val resolved = runCatching {
        val safeHref = href.replace("{", "%7B").replace("}", "%7D")
        URI(endpoint.trimEnd('/') + "/").resolve(safeHref).toString()
            .replace("%7B", "{", ignoreCase = true)
            .replace("%7D", "}", ignoreCase = true)
    }.getOrNull() ?: return null
    return runCatching { normalizeTileTemplate(resolved) }.getOrNull()
}

private fun normalizeTileTemplate(value: String): String {
    val normalized = OgcCoordinateFormatter.normalizeTileTemplate(value)
    require(normalized.startsWith("https://", ignoreCase = true) ||
        normalized.startsWith("http://", ignoreCase = true)) {
        "Tile URL template must be an absolute HTTP(S) URL."
    }
    require(
        normalized.indexOf("{z}") >= 0 &&
            normalized.indexOf("{y}") > normalized.indexOf("{z}") &&
            normalized.indexOf("{x}") > normalized.indexOf("{y}")
    ) {
        "Tile template must preserve OGC order: {z}/{y}/{x}."
    }
    return normalized
}

private fun uniqueLayerId(collectionId: String, layers: List<MapLayerConfig>): String {
    val base = collectionId.replace(Regex("[^A-Za-z0-9._-]"), "-")
        .ifBlank { "ogc-layer" }
    val existing = layers.mapTo(mutableSetOf()) { it.id }
    if (base !in existing) return base
    var suffix = 2
    while ("$base-$suffix" in existing) suffix++
    return "$base-$suffix"
}

internal fun createSatcorpsCloudParticleSizeLayer(
    layers: List<MapLayerConfig>,
    time: String
): MapLayerConfig {
    val timestamp = runCatching {
        LocalDateTime.parse(
            time,
            DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm")
                .withResolverStyle(ResolverStyle.STRICT)
        )
    }.getOrNull() ?: throw IllegalArgumentException("Enter a valid UTC time as YYYY-MM-DDTHH:mm.")
    val encodedTime = formatSatcorpsTileTime(timestamp.toInstant(ZoneOffset.UTC))
        .replace(":", "%3A")
    val template = "https://satcorps.larc.nasa.gov/api/zarr/datasets/" +
        "gcc_geo_leo_spatial/tiles/WebMercatorQuad/{z}/{y}/{x}" +
        "?variables=cloud_eff_particle_size&width=256&height=256&time=$encodedTime" +
        "&colorscalerange=2%2C60&belowmincolor=%2300000000&abovemaxcolor=%23fde725" +
        "&style=raster%2Fcustom" +
        "&colormap=%7B%220%22%3A%22%2300000000%22%2C%2240%22%3A%22%23440154%22%2C%22110%22%3A%22%2331688e%22%2C%22185%22%3A%22%2335b779%22%2C%22255%22%3A%22%23fde725%22%7D"
    return MapLayerConfig(
        id = uniqueLayerId("satcorps-cloud-eff-particle-size", layers),
        name = "SatCORPS Cloud Effective Particle Size",
        urlTemplate = template,
        type = MapLayerType.RASTER,
        cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
        minZoom = 0.0,
        maxZoom = 22.0,
        opacity = 0.72f
    )
}
