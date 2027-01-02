package com.geoauto.app.ui.layers

import androidx.compose.ui.res.stringResource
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.graphics.toColorInt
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
import com.geoauto.app.catalog.CatalogEdrEndpoint
import com.geoauto.app.catalog.CatalogLayerMapper
import com.geoauto.app.catalog.CatalogLoadResult
import com.geoauto.app.catalog.CatalogRepository
import com.geoauto.app.catalog.CatalogSource
import com.geoauto.app.map.ConusCoverageGuard
import com.geoauto.app.map.RadarColorMode
import com.geoauto.app.map.RadarColorPalette
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType
import com.geoauto.app.ui.components.SegmentedOptionRow
import com.geoauto.app.ui.theme.GeoSweepIcons
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.TelemetryNumericStyle
import com.geoauto.app.ui.theme.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    activeTemporalPresetIds: Set<String> = emptySet(),
    activeCatalogOverlayOpacity: Float = 0.55f,
    onChangeCatalogOverlayOpacity: (Float) -> Unit = {},
    onActivateTemporalPreset: ((CatalogLayer) -> Unit)? = null,
    activeEdrBaseUrl: String? = null,
    onSelectEdrPreset: ((CatalogEdrEndpoint) -> Unit)? = null,
    onOpenCustomOgcServer: () -> Unit,
    onDismiss: () -> Unit,
    onOpenOfflineBasemaps: (() -> Unit)? = null,
) {
    val colors = GeoSweepThemeTokens.colors
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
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
            activeTemporalPresetIds = activeTemporalPresetIds,
            activeCatalogOverlayOpacity = activeCatalogOverlayOpacity,
            onChangeCatalogOverlayOpacity = onChangeCatalogOverlayOpacity,
            onActivateTemporalPreset = onActivateTemporalPreset,
            activeEdrBaseUrl = activeEdrBaseUrl,
            onSelectEdrPreset = onSelectEdrPreset,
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
@Suppress("FunctionNaming", "LongParameterList", "LongMethod", "CyclomaticComplexMethod")
fun OgcLayerManagerContent(
    layers: List<MapLayerConfig>,
    nexradEnabled: Boolean,
    nexradOpacity: Float,
    modifier: Modifier = Modifier,
    basemapTitle: String = "OpenFreeMap",
    basemapSubtitle: String = "Dark Basemap",
    basemapEnabled: Boolean = true,
    basemapOpacity: Float = 1.0f,
    radarColorMode: RadarColorMode = RadarColorMode.STANDARD_NEXRAD,
    viewportLat: Double? = null,
    viewportLon: Double? = null,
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
    activeTemporalPresetIds: Set<String> = emptySet(),
    activeCatalogOverlayOpacity: Float = 0.55f,
    onChangeCatalogOverlayOpacity: (Float) -> Unit = {},
    onActivateTemporalPreset: ((CatalogLayer) -> Unit)? = null,
    activeEdrBaseUrl: String? = null,
    onSelectEdrPreset: ((CatalogEdrEndpoint) -> Unit)? = null,
    onOpenCustomOgcServer: () -> Unit,
    onDismiss: () -> Unit,
    onOpenOfflineBasemaps: (() -> Unit)? = null,
) {
    val colors = GeoSweepThemeTokens.colors

    var catalogResult by remember { mutableStateOf<CatalogLoadResult?>(null) }
    var catalogError by remember { mutableStateOf<String?>(null) }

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

    val activeNonNexradCatalogLayer = remember(catalogResult, activeTemporalPresetIds) {
        catalogResult?.catalog?.layers?.firstOrNull { layer ->
            layer.id != NEXRAD_CATALOG_ID && layer.id in activeTemporalPresetIds
        }
    }
    val isNexradActive = nexradEnabled && activeNonNexradCatalogLayer == null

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
        item(contentType = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.ui_map_layers),
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.textPrimary,
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.ui_close_map_layers),
                        tint = colors.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        // Optional Out-of-CONUS warning banner
        if (conusWarning != null) {
            item(contentType = "warning_banner") {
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

        // 1. Active Catalog Layer / US NEXRAD Card
        item(contentType = "layer_card") {
            val activeOverlay = activeNonNexradCatalogLayer
            if (activeOverlay != null) {
                val colorBar = remember(activeOverlay) { resolveCatalogColorBar(activeOverlay) }
                val colorBarBrush = remember(colorBar.colors) { Brush.horizontalGradient(colorBar.colors) }
                LayerControlCard(
                    title = activeOverlay.title,
                    subtitle = activeOverlay.attribution.ifBlank { stringResource(R.string.ui_catalog_presets) },
                    enabled = true,
                    opacity = activeCatalogOverlayOpacity,
                    onToggle = { enabled ->
                        if (!enabled) {
                            onActivateTemporalPreset?.invoke(activeOverlay)
                        }
                    },
                    onChangeOpacity = onChangeCatalogOverlayOpacity,
                    footerContent = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(104.dp)
                                    .height(10.dp)
                                    .clip(LegendBarShape)
                                    .background(colorBarBrush)
                                    .border(0.75.dp, colors.borderSubtle, LegendBarShape),
                            )
                            if (colorBar.label.isNotBlank()) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = colorBar.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textSecondary,
                                )
                            }
                        }
                    },
                )
            } else {
                LayerControlCard(
                    title = stringResource(R.string.ui_us_nexrad),
                    subtitle = stringResource(R.string.ui_base_reflectivity),
                    enabled = nexradEnabled,
                    opacity = nexradOpacity,
                    onToggle = onToggleNexrad,
                    onChangeOpacity = onChangeNexradOpacity,
                    footerContent = {
                        val stops = remember(radarColorMode) {
                            RadarColorPalette.stopsFor(radarColorMode).map { it.toComposeColor() }
                        }
                        val nexradBrush = remember(stops) { Brush.horizontalGradient(stops) }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(104.dp)
                                    .height(10.dp)
                                    .clip(LegendBarShape)
                                    .background(nexradBrush)
                                    .border(0.75.dp, colors.borderSubtle, LegendBarShape),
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
        }

        // 3. Active Vector Basemap Card
        item(contentType = "layer_card") {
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
        items(
            items = layers,
            key = { it.id },
            contentType = { "layer_card" },
        ) { layer ->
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
                                text = stringResource(R.string.ui_remove),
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
            item(contentType = "catalog_presets") {
                CatalogPresetsCard(
                    catalogResult = catalogResult,
                    catalogError = catalogError,
                    activeLayers = layers,
                    activeTemporalPresetIds = activeTemporalPresetIds,
                    onAddPreset = onAddLayer,
                    onActivateTemporalPreset = onActivateTemporalPreset,
                    activeEdrBaseUrl = activeEdrBaseUrl,
                    onSelectEdrPreset = onSelectEdrPreset,
                )
            }
        }

        // 5. Radar Palette Segmented Control (visible only when NEXRAD is active)
        if (isNexradActive) {
            item(contentType = "radar_palette") {
                Column(
                    modifier = Modifier.padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.ui_radar_palette),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    val paletteOptions = remember {
                        listOf(
                            RadarColorMode.STANDARD_NEXRAD to "Classic NEXRAD",
                            RadarColorMode.CUD_COLORBLIND_SAFE to "Colorblind CUD",
                        )
                    }
                    SegmentedOptionRow(
                        options = paletteOptions,
                        selectedOption = radarColorMode,
                        onSelect = onSelectRadarPalette,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        // 6. Offline Basemaps & Advanced Custom OGC Server Rows
        if (onOpenOfflineBasemaps != null) {
            item(contentType = "action_row") {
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
                            text = stringResource(R.string.ui_offline_basemaps),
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

        item(contentType = "action_row") {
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
                        text = stringResource(R.string.ui_advanced_custom_ogc_server),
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
    val labelSmall = MaterialTheme.typography.labelSmall
    val opacityValueStyle = remember(labelSmall) { TelemetryNumericStyle.merge(labelSmall) }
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
                    text = stringResource(R.string.ui_opacity),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
                val opacitySliderState = remember {
                    SliderState(value = clampedOpacity, steps = 0, trackRange = 0f..1f)
                }
                LaunchedEffect(clampedOpacity) {
                    if (!opacitySliderState.isDragging && opacitySliderState.value != clampedOpacity) {
                        opacitySliderState.value = clampedOpacity
                    }
                }
                Slider(
                    state = opacitySliderState,
                    onValueChange = {
                        opacitySliderState.value = it
                        onChangeOpacity(it)
                    },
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
                        style = opacityValueStyle,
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
    activeTemporalPresetIds: Set<String>,
    onAddPreset: (MapLayerConfig) -> Unit,
    onActivateTemporalPreset: ((CatalogLayer) -> Unit)?,
    activeEdrBaseUrl: String?,
    onSelectEdrPreset: ((CatalogEdrEndpoint) -> Unit)?,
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
                    text = stringResource(R.string.ui_catalog_presets),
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

            val hasTemporalCallback = onActivateTemporalPreset != null
            val mappedPresets = remember(catalogResult, activeLayers, hasTemporalCallback) {
                catalogResult?.catalog?.layers.orEmpty().mapNotNull { catalogLayer ->
                    val mappedPreset = CatalogLayerMapper.toMapLayerConfig(catalogLayer, activeLayers)
                    val alreadyActive = mappedPreset != null && activeLayers.any {
                        it.urlTemplate == mappedPreset.urlTemplate
                    }
                    val isTemporal = mappedPreset == null &&
                        catalogLayer.protocol.equals("XYZ_TEMPORAL", ignoreCase = true)
                    if (mappedPreset != null || (isTemporal && hasTemporalCallback)) {
                        Triple(catalogLayer, mappedPreset, alreadyActive)
                    } else {
                        null
                    }
                }
            }
            mappedPresets.forEach { (catalogLayer, mappedPreset, alreadyActive) ->
                if (mappedPreset != null || onActivateTemporalPreset != null) {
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
                            } else if (onActivateTemporalPreset != null) {
                                val isTemporalActive = catalogLayer.id in activeTemporalPresetIds
                                FilledTonalButton(
                                    onClick = { onActivateTemporalPreset(catalogLayer) },
                                    colors = if (isTemporalActive) {
                                        ButtonDefaults.filledTonalButtonColors(
                                            containerColor = colors.statusLive,
                                            contentColor = colors.bgCanvas,
                                        )
                                    } else {
                                        ButtonDefaults.filledTonalButtonColors()
                                    },
                                    modifier = Modifier.heightIn(min = 40.dp),
                                ) {
                                    Text(
                                        stringResource(
                                            if (isTemporalActive) R.string.ui_active else R.string.ui_activate,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (onSelectEdrPreset != null) {
                Text("Point telemetry source (this session)", style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
                catalogResult?.catalog?.edrEndpoints.orEmpty().filter { endpoint ->
                    val url = endpoint.baseCollectionUrl.trimEnd('/')
                    url == com.geoauto.app.data.DefaultEndpoints.NOAA_NWS_BASE_URL ||
                        (url.startsWith("https://") && url.substringAfterLast("/collections/", "").let {
                            it.isNotBlank() && '/' !in it && '?' !in it && '#' !in it
                        } && !com.geoauto.app.data.EdrEndpointResolverAndFallback.isLegacyBrokenDefault(url))
                }.forEach { endpoint ->
                    val active = endpoint.baseCollectionUrl.trimEnd('/')
                        .equals(activeEdrBaseUrl?.trimEnd('/'), ignoreCase = true)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(endpoint.title, style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
                            Text(endpoint.attribution, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                        }
                        FilledTonalButton(onClick = { onSelectEdrPreset(endpoint) }, enabled = !active) {
                            Text(if (active) "Active" else "Select")
                        }
                    }
                }
            }
        }
    }
}

private const val NEXRAD_CATALOG_ID = "iem-nexrad-n0q"
private val LegendBarShape = RoundedCornerShape(3.dp)

private data class LayerColorBar(
    val colors: List<Color>,
    val label: String,
)

private fun resolveCatalogColorBar(layer: CatalogLayer): LayerColorBar {
    val legendStops = layer.legend?.stops.orEmpty().mapNotNull { stop ->
        try {
            Color(stop.color.toColorInt())
        } catch (_: IllegalArgumentException) {
            null
        }
    }
    if (legendStops.size >= 2) {
        return LayerColorBar(
            colors = legendStops,
            label = layer.legend?.unit.orEmpty(),
        )
    }
    val isInfrared = layer.id.contains("goes", ignoreCase = true) ||
        layer.id.contains("ir", ignoreCase = true) ||
        layer.title.contains("IR", ignoreCase = false)
    if (isInfrared) {
        return LayerColorBar(
            colors = listOf(
                Color(0xFF0F172A),
                Color(0xFF475569),
                Color(0xFF94A3B8),
                Color(0xFFE2E8F0),
                Color(0xFF38BDF8),
            ),
            label = "IR",
        )
    }
    return LayerColorBar(
        colors = listOf(
            Color(0xFF1E293B),
            Color(0xFF64748B),
            Color(0xFFCBD5E1),
            Color(0xFFF8FAFC),
        ),
        label = "",
    )
}

private val ChevronRightIcon: ImageVector by lazy {
    ImageVector.Builder("LayersChevronRight", 24.dp, 24.dp, 24f, 24f, autoMirror = true).apply {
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
