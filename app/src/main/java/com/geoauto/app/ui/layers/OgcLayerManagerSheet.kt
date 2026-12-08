package com.geoauto.app.ui.layers

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.geoauto.app.R
import com.geoauto.app.catalog.CatalogLayer
import com.geoauto.app.catalog.CatalogLayerMapper
import com.geoauto.app.catalog.CatalogLoadResult
import com.geoauto.app.catalog.CatalogRepository
import com.geoauto.app.catalog.CatalogSource
import com.geoauto.app.data.network.SatcorpsDataFreshnessClient
import com.geoauto.app.data.network.formatSatcorpsTileTime
import com.geoauto.app.map.ConusCoverageGuard
import com.geoauto.app.map.RadarColorMode
import com.geoauto.app.map.RadarColorPalette
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType
import com.geoauto.app.ui.components.SegmentedOptionRow
import com.geoauto.app.ui.createSatcorpsCloudParticleSizeLayer
import com.geoauto.app.ui.theme.GeoSweepIcons
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.TelemetryNumericStyle
import com.geoauto.app.ui.theme.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OgcLayerManagerSheet(
    layers: List<MapLayerConfig>,
    nexradEnabled: Boolean,
    nexradOpacity: Float,
    basemapTitle: String = "OpenFreeMap",
    basemapSubtitle: String = "Dark Basemap",
    basemapEnabled: Boolean = true,
    basemapOpacity: Float = 1.0f,
    radarColorMode: RadarColorMode = RadarColorMode.STANDARD_NEXRAD,
    viewportLat: Double? = null,
    viewportLon: Double? = null,
    freshnessClient: SatcorpsDataFreshnessClient? = null,
    catalogRepository: CatalogRepository? = null,
    onToggleNexrad: (Boolean) -> Unit,
    onChangeNexradOpacity: (Float) -> Unit,
    onToggleBasemap: (Boolean) -> Unit = {},
    onChangeBasemapOpacity: (Float) -> Unit = {},
    onToggleLayer: (id: String, enabled: Boolean) -> Unit,
    onChangeLayerOpacity: (id: String, opacity: Float) -> Unit,
    onAddLayer: (MapLayerConfig) -> Unit,
    onRemoveLayer: (id: String) -> Unit = {},
    onSelectRadarPalette: (RadarColorMode) -> Unit,
    onActivateTemporalPreset: ((CatalogLayer) -> Unit)? = null,
    onOpenCustomOgcServer: () -> Unit,
    onDismiss: () -> Unit,
    onOpenOfflineBasemaps: (() -> Unit)? = null,
) {
    val colors = GeoSweepThemeTokens.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surfaceGlass.copy(alpha = 0.96f),
    ) {
        OgcLayerManagerContent(
            layers = layers,
            nexradEnabled = nexradEnabled,
            nexradOpacity = nexradOpacity,
            basemapTitle = basemapTitle,
            basemapSubtitle = basemapSubtitle,
            basemapEnabled = basemapEnabled,
            basemapOpacity = basemapOpacity,
            radarColorMode = radarColorMode,
            viewportLat = viewportLat,
            viewportLon = viewportLon,
            freshnessClient = freshnessClient,
            catalogRepository = catalogRepository,
            onToggleNexrad = onToggleNexrad,
            onChangeNexradOpacity = onChangeNexradOpacity,
            onToggleBasemap = onToggleBasemap,
            onChangeBasemapOpacity = onChangeBasemapOpacity,
            onToggleLayer = onToggleLayer,
            onChangeLayerOpacity = onChangeLayerOpacity,
            onAddLayer = onAddLayer,
            onRemoveLayer = onRemoveLayer,
            onSelectRadarPalette = onSelectRadarPalette,
            onActivateTemporalPreset = onActivateTemporalPreset,
            onOpenCustomOgcServer = {
                onDismiss()
                onOpenCustomOgcServer()
            },
            onOpenOfflineBasemaps = onOpenOfflineBasemaps?.let { openOffline ->
                {
                    onDismiss()
                    openOffline()
                }
            },
            onDismiss = onDismiss,
        )
    }
}

@Composable
fun OgcLayerManagerContent(
    layers: List<MapLayerConfig>,
    nexradEnabled: Boolean,
    nexradOpacity: Float,
    basemapTitle: String = "OpenFreeMap",
    basemapSubtitle: String = "Dark Basemap",
    basemapEnabled: Boolean = true,
    basemapOpacity: Float = 1.0f,
    radarColorMode: RadarColorMode = RadarColorMode.STANDARD_NEXRAD,
    viewportLat: Double? = null,
    viewportLon: Double? = null,
    freshnessClient: SatcorpsDataFreshnessClient? = null,
    catalogRepository: CatalogRepository? = null,
    onToggleNexrad: (Boolean) -> Unit,
    onChangeNexradOpacity: (Float) -> Unit,
    onToggleBasemap: (Boolean) -> Unit = {},
    onChangeBasemapOpacity: (Float) -> Unit = {},
    onToggleLayer: (id: String, enabled: Boolean) -> Unit,
    onChangeLayerOpacity: (id: String, opacity: Float) -> Unit,
    onAddLayer: (MapLayerConfig) -> Unit,
    onRemoveLayer: (id: String) -> Unit = {},
    onSelectRadarPalette: (RadarColorMode) -> Unit,
    onActivateTemporalPreset: ((CatalogLayer) -> Unit)? = null,
    onOpenCustomOgcServer: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenOfflineBasemaps: (() -> Unit)? = null,
) {
    val colors = GeoSweepThemeTokens.colors

    var satcorpsLatestTime by remember { mutableStateOf<String?>(null) }
    var satcorpsLatestDisplayTime by remember { mutableStateOf<String?>(null) }
    var satcorpsFreshnessOk by remember { mutableStateOf<Boolean?>(null) }
    var satcorpsPendingOpacity by remember { mutableFloatStateOf(0.8f) }
    var satcorpsError by remember { mutableStateOf<String?>(null) }

    var catalogResult by remember { mutableStateOf<CatalogLoadResult?>(null) }
    var catalogError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(freshnessClient) {
        if (freshnessClient == null) return@LaunchedEffect
        freshnessClient.fetchLatestDataTime().fold(
            onSuccess = { instant ->
                satcorpsLatestTime = formatSatcorpsTileTime(instant)
                satcorpsLatestDisplayTime = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())
                    .withZone(ZoneId.systemDefault())
                    .format(instant)
                satcorpsFreshnessOk = true
                satcorpsError = null
            },
            onFailure = {
                satcorpsFreshnessOk = false
            },
        )
    }

    LaunchedEffect(catalogRepository) {
        val repo = catalogRepository ?: return@LaunchedEffect
        catalogError = null
        try {
            catalogResult = withContext(Dispatchers.IO) {
                repo.resolveCatalog()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            catalogError = error.message ?: "Could not load catalog presets."
        }
    }

    val satcorpsLayer = remember(layers) {
        layers.firstOrNull { isSatcorpsLayer(it) }
    }
    val extraCustomLayers = remember(layers, satcorpsLayer) {
        layers.filter { it.id != satcorpsLayer?.id }
    }
    val conusWarning = remember(viewportLat, viewportLon) {
        if (viewportLat != null && viewportLon != null) {
            ConusCoverageGuard.coverageWarning(viewportLat, viewportLon)
        } else {
            null
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Map Layers",
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.textPrimary,
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = "Close map layers",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        // Optional Out-of-CONUS warning banner
        if (conusWarning != null) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = colors.statusWarn.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, colors.statusWarn.copy(alpha = 0.45f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = GeoSweepIcons.WarningAmber,
                            contentDescription = null,
                            tint = colors.statusWarn,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = conusWarning,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textPrimary,
                        )
                    }
                }
            }
        }

        // 1. US NEXRAD Card
        item {
            LayerControlCard(
                title = "US NEXRAD",
                subtitle = "Base Reflectivity",
                enabled = nexradEnabled,
                opacity = nexradOpacity,
                onToggle = onToggleNexrad,
                onChangeOpacity = onChangeNexradOpacity,
                footerContent = {
                    val stops = RadarColorPalette.stopsFor(radarColorMode).map { it.toComposeColor() }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(104.dp)
                                .height(10.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(Brush.horizontalGradient(stops))
                                .border(0.75.dp, colors.borderSubtle, RoundedCornerShape(3.dp)),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "dBZ",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                        )
                    }
                },
            )
        }

        // 2. NASA SatCORPS Card
        item {
            val satcorpsEnabled = satcorpsLayer?.enabled == true
            val satcorpsOpacity = satcorpsLayer?.opacity ?: satcorpsPendingOpacity
            val satcorpsSubtitle = when {
                satcorpsLatestDisplayTime != null -> "Cloud Particle Size · $satcorpsLatestDisplayTime"
                freshnessClient != null && satcorpsFreshnessOk == null ->
                    "Cloud Particle Size · Checking latest…"
                else -> "Cloud Particle Size"
            }

            LayerControlCard(
                title = "NASA SatCORPS",
                subtitle = satcorpsSubtitle,
                enabled = satcorpsEnabled,
                opacity = satcorpsOpacity,
                onToggle = { enable ->
                    if (satcorpsLayer != null) {
                        onToggleLayer(satcorpsLayer.id, enable)
                    } else if (enable) {
                        val targetTime = satcorpsLatestTime ?: defaultSatcorpsUtcTime()
                        runCatching {
                            createSatcorpsCloudParticleSizeLayer(layers, targetTime)
                                .copy(opacity = satcorpsPendingOpacity.coerceIn(0f, 1f), enabled = true)
                        }.onSuccess { created ->
                            satcorpsError = null
                            onAddLayer(created)
                        }.onFailure { err ->
                            satcorpsError = err.message ?: "Could not add SatCORPS layer."
                        }
                    }
                },
                onChangeOpacity = { nextOpacity ->
                    if (satcorpsLayer != null) {
                        onChangeLayerOpacity(satcorpsLayer.id, nextOpacity)
                    } else {
                        satcorpsPendingOpacity = nextOpacity
                    }
                },
                footerContent = satcorpsError?.let { errorMsg ->
                    {
                        Text(
                            text = errorMsg,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.statusError,
                        )
                    }
                },
            )
        }

        // 3. Active Vector Basemap Card
        item {
            LayerControlCard(
                title = basemapTitle,
                subtitle = basemapSubtitle,
                enabled = basemapEnabled,
                opacity = basemapOpacity,
                onToggle = onToggleBasemap,
                onChangeOpacity = onChangeBasemapOpacity,
            )
        }

        // Additional user/catalog OGC layers
        items(extraCustomLayers, key = { it.id }) { layer ->
            LayerControlCard(
                title = layer.name,
                subtitle = layer.attributionText.ifBlank {
                    if (layer.type == MapLayerType.RASTER) "OGC Raster Tiles" else "OGC Vector Tiles"
                },
                enabled = layer.enabled,
                opacity = layer.opacity,
                onToggle = { enabled -> onToggleLayer(layer.id, enabled) },
                onChangeOpacity = { opacity -> onChangeLayerOpacity(layer.id, opacity) },
                footerContent = {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            onClick = { onRemoveLayer(layer.id) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = "Remove",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.statusError,
                            )
                        }
                    }
                },
            )
        }

        // 4. Verified Catalog Presets Section
        if (catalogRepository != null && (catalogResult != null || catalogError != null)) {
            item {
                CatalogPresetsCard(
                    catalogResult = catalogResult,
                    catalogError = catalogError,
                    activeLayers = layers,
                    onAddPreset = onAddLayer,
                    onActivateTemporalPreset = onActivateTemporalPreset,
                )
            }
        }

        // 5. Radar Palette Segmented Control
        item {
            Column(
                modifier = Modifier.padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Radar Palette",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                SegmentedOptionRow(
                    options = listOf(
                        RadarColorMode.STANDARD_NEXRAD to "Classic NEXRAD",
                        RadarColorMode.CUD_COLORBLIND_SAFE to "Colorblind CUD",
                    ),
                    selectedOption = radarColorMode,
                    onSelect = onSelectRadarPalette,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // 6. Offline Basemaps & Advanced Custom OGC Server Rows
        if (onOpenOfflineBasemaps != null) {
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("row_offline_basemaps")
                        .clickable(role = Role.Button, onClick = onOpenOfflineBasemaps),
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surfaceElevated,
                    border = BorderStroke(1.dp, colors.borderSubtle),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Offline Basemaps",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.textPrimary,
                        )
                        Icon(
                            imageVector = ChevronRightIcon,
                            contentDescription = null,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp)
                    .testTag("row_advanced_ogc")
                    .clickable(role = Role.Button, onClick = onOpenCustomOgcServer),
                shape = RoundedCornerShape(14.dp),
                color = colors.surfaceElevated,
                border = BorderStroke(1.dp, colors.borderSubtle),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Advanced & Custom OGC Server",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.textPrimary,
                    )
                    Icon(
                        imageVector = ChevronRightIcon,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun LayerControlCard(
    title: String,
    subtitle: String,
    enabled: Boolean,
    opacity: Float,
    onToggle: (Boolean) -> Unit,
    onChangeOpacity: (Float) -> Unit,
    footerContent: (@Composable () -> Unit)? = null,
) {
    val colors = GeoSweepThemeTokens.colors
    val clampedOpacity = opacity.coerceIn(0f, 1f)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.borderSubtle),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = onToggle,
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = colors.accentRadar,
                        checkedThumbColor = colors.bgCanvas,
                        uncheckedTrackColor = colors.bgCanvas.copy(alpha = 0.55f),
                        uncheckedThumbColor = colors.textSecondary,
                        uncheckedBorderColor = colors.borderSubtle,
                    ),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Opacity",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
                Slider(
                    value = clampedOpacity,
                    onValueChange = onChangeOpacity,
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(
                        thumbColor = colors.accentRadar,
                        activeTrackColor = colors.accentRadar,
                        inactiveTrackColor = colors.borderSubtle,
                        disabledThumbColor = colors.textSecondary.copy(alpha = 0.45f),
                        disabledActiveTrackColor = colors.borderSubtle.copy(alpha = 0.5f),
                        disabledInactiveTrackColor = colors.borderSubtle.copy(alpha = 0.35f),
                    ),
                )
                if (enabled) {
                    Text(
                        text = "${(clampedOpacity * 100).roundToInt()}%",
                        style = TelemetryNumericStyle.merge(MaterialTheme.typography.labelSmall),
                        color = colors.textPrimary,
                    )
                }
            }

            footerContent?.invoke()
        }
    }
}

@Composable
private fun CatalogPresetsCard(
    catalogResult: CatalogLoadResult?,
    catalogError: String?,
    activeLayers: List<MapLayerConfig>,
    onAddPreset: (MapLayerConfig) -> Unit,
    onActivateTemporalPreset: ((CatalogLayer) -> Unit)?,
) {
    val colors = GeoSweepThemeTokens.colors
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.borderSubtle),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Catalog presets",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                catalogResult?.let { resolved ->
                    val isVerified = resolved.source == CatalogSource.REMOTE_VERIFIED ||
                        resolved.source == CatalogSource.LOCAL_CACHE_NOT_MODIFIED
                    val badgeColor = if (isVerified) colors.statusLive else colors.statusWarn
                    val badgeLabel = if (isVerified) "Signed Catalog Verified" else "Bundled catalog"
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = badgeColor.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.35f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            if (isVerified) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_shield_verified),
                                    contentDescription = null,
                                    tint = badgeColor,
                                    modifier = Modifier.size(12.dp),
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(badgeColor),
                                )
                            }
                            Text(
                                text = badgeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeColor,
                            )
                        }
                    }
                }
            }

            if (catalogError != null) {
                Text(
                    text = catalogError,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.statusError,
                )
            }

            catalogResult?.catalog?.layers?.forEach { catalogLayer ->
                val mappedPreset = CatalogLayerMapper.toMapLayerConfig(catalogLayer, activeLayers)
                val alreadyActive = mappedPreset != null && activeLayers.any {
                    it.urlTemplate == mappedPreset.urlTemplate
                }
                val isTemporal = mappedPreset == null &&
                    catalogLayer.protocol.equals("XYZ_TEMPORAL", ignoreCase = true)

                if (mappedPreset != null || (isTemporal && onActivateTemporalPreset != null)) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = colors.bgCanvas.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, colors.borderSubtle),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = catalogLayer.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = catalogLayer.attribution,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (mappedPreset != null) {
                                FilledTonalButton(
                                    onClick = { onAddPreset(mappedPreset) },
                                    enabled = !alreadyActive,
                                    modifier = Modifier.heightIn(min = 40.dp),
                                ) {
                                    Text(if (alreadyActive) "Added" else "Add")
                                }
                            } else if (isTemporal && onActivateTemporalPreset != null) {
                                FilledTonalButton(
                                    onClick = { onActivateTemporalPreset(catalogLayer) },
                                    modifier = Modifier.heightIn(min = 40.dp),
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
}

internal fun isSatcorpsLayer(layer: MapLayerConfig): Boolean =
    layer.id.startsWith("satcorps-cloud-eff-particle-size") ||
        layer.urlTemplate.contains("satcorps.larc.nasa.gov", ignoreCase = true)

private fun defaultSatcorpsUtcTime(): String {
    val truncated = Instant.now().truncatedTo(ChronoUnit.HOURS)
    return formatSatcorpsTileTime(truncated)
}

private val ChevronRightIcon: ImageVector by lazy {
    ImageVector.Builder("LayersChevronRight", 24.dp, 24.dp, 24f, 24f).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(9f, 6f)
            lineTo(15f, 12f)
            lineTo(9f, 18f)
        }
    }.build()
}

@Preview(name = "LayerManager Night", showBackground = true)
@Composable
private fun LayerManagerPreview() {
    GeoSweepTheme(ThemeMode.NIGHT_HUD) {
        Surface(color = GeoSweepThemeTokens.colors.surfaceGlass) {
            OgcLayerManagerContent(
                layers = listOf(
                    MapLayerConfig(
                        id = "custom-radar",
                        name = "Regional Radar",
                        urlTemplate = "https://example.test/tiles/{z}/{y}/{x}",
                        type = MapLayerType.RASTER,
                        cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
                        opacity = 0.7f,
                    ),
                ),
                nexradEnabled = true,
                nexradOpacity = 0.75f,
                basemapTitle = "OpenFreeMap",
                basemapSubtitle = "Dark Basemap",
                basemapEnabled = true,
                basemapOpacity = 1.0f,
                radarColorMode = RadarColorMode.STANDARD_NEXRAD,
                onToggleNexrad = {},
                onChangeNexradOpacity = {},
                onToggleBasemap = {},
                onChangeBasemapOpacity = {},
                onToggleLayer = { _, _ -> },
                onChangeLayerOpacity = { _, _ -> },
                onAddLayer = {},
                onSelectRadarPalette = {},
                onOpenCustomOgcServer = {},
                onDismiss = {},
            )
        }
    }
}
