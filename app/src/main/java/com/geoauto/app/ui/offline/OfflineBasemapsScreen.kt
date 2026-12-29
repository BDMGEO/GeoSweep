package com.geoauto.app.ui.offline

import androidx.compose.ui.res.stringResource
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PointF
import android.net.ConnectivityManager
import android.os.StatFs
import android.view.MotionEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.geoauto.app.R
import com.geoauto.app.offline.OfflineBounds
import com.geoauto.app.offline.OfflineCacheManager
import com.geoauto.app.offline.OfflineDownloadScheduler
import com.geoauto.app.offline.OfflineRegionRequest
import com.geoauto.app.offline.OfflineRegionSummary
import com.geoauto.app.ui.components.SegmentedOptionRow
import com.geoauto.app.ui.theme.GeoSweepMonoStyles
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class OfflineZoomPreset(
    val label: String,
    val minZoom: Double,
    val maxZoom: Double,
) {
    REGIONAL_Z4_Z12("Z4–Z12", 4.0, 12.0),
    DETAILED_Z6_Z14("Z6–Z14", 6.0, 14.0),
}

data class ActiveOfflineDownload(
    val id: Long,
    val regionName: String,
    val zoomRangeLabel: String,
    val completedResources: Long,
    val requiredResources: Long,
    val completedTiles: Long,
    val isPaused: Boolean,
    val error: String? = null,
    val bounds: OfflineBounds? = null,
) {
    val progress: Float
        get() = if (requiredResources > 0L) {
            (completedResources.toFloat() / requiredResources).coerceIn(0f, 1f)
        } else {
            0f
        }
}

data class SavedOfflineRegion(
    val id: Long,
    val name: String,
    val sizeLabel: String,
    val bounds: OfflineBounds? = null,
)

private val ArrowBackIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ArrowBack",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
        autoMirror = true,
    ).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(19f, 12f)
            horizontalLineTo(5f)
            moveTo(12f, 19f)
            lineTo(5f, 12f)
            lineTo(12f, 5f)
        }
    }.build()
}

private val CheckIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "Check",
        defaultWidth = 16.dp,
        defaultHeight = 16.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2.4f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(5f, 12.5f)
            lineTo(9.5f, 17f)
            lineTo(19f, 7.5f)
        }
    }.build()
}

@Composable
fun OfflineBasemapsScreen(
    manager: OfflineCacheManager,
    onBack: () -> Unit,
    requestForRegion: suspend (name: String, minZoom: Double, maxZoom: Double) -> OfflineRegionRequest?,
    modifier: Modifier = Modifier,
    viewportBounds: OfflineBounds? = null,
    previewStyleUrl: String? = null,
    requestForBounds: (suspend (name: String, bounds: OfflineBounds?, minZoom: Double, maxZoom: Double) -> OfflineRegionRequest?)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val regions by manager.regions.collectAsState()
    val storageUsedBytes by manager.storageUsedBytes.collectAsState()
    val managerError by manager.lastError.collectAsState()

    var selectedZoomPreset by rememberSaveable { mutableStateOf(OfflineZoomPreset.REGIONAL_Z4_Z12) }
    var wifiUnmeteredOnly by rememberSaveable { mutableStateOf(true) }
    var showOptionsDialog by remember { mutableStateOf(false) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var regionNameInput by rememberSaveable { mutableStateOf("") }
    var actionError by remember { mutableStateOf<String?>(null) }
    var dismissedManagerError by remember { mutableStateOf<String?>(null) }
    var isBusy by remember { mutableStateOf(false) }
    var activeCaptureBounds by remember(viewportBounds) { mutableStateOf(viewportBounds) }
    var selectedRegionId by rememberSaveable { mutableStateOf<Long?>(null) }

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

    val selectedRegion = remember(regions, selectedRegionId) {
        selectedRegionId?.let { id -> regions.firstOrNull { it.id == id } }
    }

    LaunchedEffect(regions, selectedRegionId) {
        if (selectedRegionId != null && regions.none { it.id == selectedRegionId }) {
            selectedRegionId = null
        }
    }

    val freeBytes by produceState(initialValue = 0L, context, storageUsedBytes, regions.size) {
        value = withContext(Dispatchers.IO) {
            readAvailableBasemapBytes(context)
        }
    }
    val storageFraction = remember(storageUsedBytes, manager.storageLimitBytes) {
        (storageUsedBytes.toFloat() / manager.storageLimitBytes.coerceAtLeast(1L)).coerceIn(0f, 1f)
    }

    val activeDownloads = remember(regions, selectedZoomPreset) {
        regions.filterNot { it.isComplete }.map { summary ->
            ActiveOfflineDownload(
                id = summary.id,
                regionName = summary.name,
                zoomRangeLabel = selectedZoomPreset.label,
                completedResources = summary.completedResources,
                requiredResources = summary.requiredResources,
                completedTiles = summary.completedTiles,
                isPaused = !summary.isActive,
                error = summary.error,
                bounds = summary.bounds,
            )
        }
    }
    val completedRegions = remember(regions) {
        regions.filter { it.isComplete }
    }
    val savedRegions = remember(completedRegions) {
        completedRegions.map { summary ->
            SavedOfflineRegion(
                id = summary.id,
                name = summary.name,
                sizeLabel = formatStorageMegabytes(summary.completedBytes),
                bounds = summary.bounds,
            )
        }
    }

    fun performAction(block: suspend () -> Unit) {
        scope.launch {
            isBusy = true
            actionError = null
            dismissedManagerError = managerError
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                actionError = error.message ?: "Offline basemap operation failed."
            } finally {
                isBusy = false
            }
        }
    }

    val visibleError = actionError ?: managerError?.takeUnless { it == dismissedManagerError }

    val selectedBounds = selectedRegion?.bounds
    OfflineBasemapsScreenContent(
        modifier = modifier,
        viewportLabel = activeCaptureBounds?.let(::formatViewportBoundsLabel),
        usedStorageLabel = "${formatStorageMegabytes(storageUsedBytes)} used",
        freeStorageLabel = "${formatStorageSize(freeBytes)} free",
        storageFraction = storageFraction,
        activeDownloads = activeDownloads,
        savedRegions = savedRegions,
        zoomPresetLabel = selectedZoomPreset.label,
        wifiUnmeteredOnly = wifiUnmeteredOnly,
        errorMessage = visibleError,
        isBusy = isBusy,
        selectedRegionId = selectedRegion?.id,
        selectedRegionName = selectedRegion?.name,
        onSelectRegion = { regionId ->
            selectedRegionId = if (selectedRegionId == regionId) null else regionId
        },
        previewMapSlot = if (previewStyleUrl != null && !LocalInspectionMode.current) {
            {
                OfflineViewportMapPreview(
                    styleUrl = previewStyleUrl,
                    initialBounds = viewportBounds,
                    selectedBounds = selectedBounds,
                    onCaptureBoundsChanged = { captured -> activeCaptureBounds = captured },
                )
            }
        } else {
            null
        },
        onDismissError = {
            actionError = null
            dismissedManagerError = managerError
        },
        onBack = onBack,
        onOpenOptions = { showOptionsDialog = true },
        onTogglePauseDownload = { regionId ->
            val target = regions.firstOrNull { it.id == regionId } ?: return@OfflineBasemapsScreenContent
            if (!target.isActive && wifiUnmeteredOnly && isNetworkMeteredOrOffline(context)) {
                actionError = "Wi-Fi / Unmetered only is enabled. Connect to an unmetered network or update download options."
                return@OfflineBasemapsScreenContent
            }
            performAction {
                if (target.isActive) {
                    manager.pause(regionId)
                } else {
                    manager.resume(regionId)
                }
            }
        },
        onDeleteRegion = { regionId ->
            performAction { manager.deleteRegion(regionId) }
        },
        onDownloadCurrentViewport = {
            if (wifiUnmeteredOnly && isNetworkMeteredOrOffline(context)) {
                actionError = "Wi-Fi / Unmetered only is enabled. Connect to an unmetered network or disable the toggle via Tune."
                return@OfflineBasemapsScreenContent
            }
            regionNameInput = sanitizeRegionNameInput(
                suggestRegionName(activeCaptureBounds, regions.size + 1),
            )
            showCreateDialog = true
        },
    )

    if (showOptionsDialog) {
        DownloadOptionsDialog(
            selectedZoomPreset = selectedZoomPreset,
            wifiUnmeteredOnly = wifiUnmeteredOnly,
            onSelectZoomPreset = { selectedZoomPreset = it },
            onToggleWifiOnly = { wifiUnmeteredOnly = it },
            onDismiss = { showOptionsDialog = false },
        )
    }

    if (showCreateDialog) {
        CreateRegionDialog(
            regionName = regionNameInput,
            zoomPreset = selectedZoomPreset,
            wifiUnmeteredOnly = wifiUnmeteredOnly,
            onNameChange = { regionNameInput = sanitizeRegionNameInput(it) },
            onDismiss = { showCreateDialog = false },
            onConfirm = {
                val trimmed = normalizeRegionNameForSave(regionNameInput)
                if (trimmed.isEmpty()) return@CreateRegionDialog
                showCreateDialog = false
                performAction {
                    val request = if (requestForBounds != null) {
                        requestForBounds(
                            trimmed,
                            activeCaptureBounds,
                            selectedZoomPreset.minZoom,
                            selectedZoomPreset.maxZoom,
                        )
                    } else {
                        requestForRegion(
                            trimmed,
                            selectedZoomPreset.minZoom,
                            selectedZoomPreset.maxZoom,
                        )
                    } ?: throw IllegalStateException("Current map viewport is unavailable.")
                    val finalRequest = if (
                        request.minZoom != selectedZoomPreset.minZoom ||
                        request.maxZoom != selectedZoomPreset.maxZoom
                    ) {
                        request.copy(
                            name = trimmed,
                            minZoom = selectedZoomPreset.minZoom,
                            maxZoom = selectedZoomPreset.maxZoom,
                            wifiUnmeteredOnly = wifiUnmeteredOnly,
                        )
                    } else {
                        request.copy(name = trimmed, wifiUnmeteredOnly = wifiUnmeteredOnly)
                    }
                    manager.createRegion(finalRequest)
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineBasemapsScreenContent(
    usedStorageLabel: String,
    freeStorageLabel: String,
    storageFraction: Float,
    activeDownloads: List<ActiveOfflineDownload>,
    savedRegions: List<SavedOfflineRegion>,
    onBack: () -> Unit,
    onOpenOptions: () -> Unit,
    onTogglePauseDownload: (Long) -> Unit,
    onDeleteRegion: (Long) -> Unit,
    onDownloadCurrentViewport: () -> Unit,
    modifier: Modifier = Modifier,
    viewportLabel: String? = null,
    zoomPresetLabel: String = OfflineZoomPreset.REGIONAL_Z4_Z12.label,
    wifiUnmeteredOnly: Boolean = true,
    errorMessage: String? = null,
    isBusy: Boolean = false,
    selectedRegionId: Long? = null,
    selectedRegionName: String? = null,
    onSelectRegion: (Long) -> Unit = {},
    onDismissError: () -> Unit = {},
    previewMapSlot: (@Composable () -> Unit)? = null,
) {
    val colors = GeoSweepThemeTokens.colors
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colors.bgCanvas,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.ui_geosweep_offline_basemaps),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = ArrowBackIcon,
                            contentDescription = stringResource(R.string.ui_back),
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onOpenOptions) {
                        Icon(
                            painter = painterResource(R.drawable.ic_hud_tune),
                            contentDescription = stringResource(R.string.ui_download_options),
                            tint = colors.textPrimary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.bgCanvas,
                    titleContentColor = colors.textPrimary,
                    navigationIconContentColor = colors.textPrimary,
                ),
            )
        },
        bottomBar = {
            Surface(
                color = colors.bgCanvas,
                shadowElevation = 8.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(
                        onClick = onDownloadCurrentViewport,
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accentPrimary,
                            contentColor = Color.White,
                        ),
                    ) {
                        Text(
                            text = stringResource(R.string.ui_download_current_viewport),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Text(
                        text = "$zoomPresetLabel • ${if (wifiUnmeteredOnly) "Wi-Fi / Unmetered only" else "Any network"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                }
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!errorMessage.isNullOrBlank()) {
                item(contentType = "error_banner") {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colors.statusError.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, colors.statusError.copy(alpha = 0.45f)),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onDismissError) {
                                Text(stringResource(R.string.ui_dismiss), color = colors.accentRadar)
                            }
                        }
                    }
                }
            }

            // 1. MAP PREVIEW with live MapLibre TextureView + cyan dashed bounding box
            item(contentType = "map_preview") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.ui_map_preview),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                        )
                        if (previewMapSlot != null) {
                            Text(
                                text = if (selectedRegionName != null) {
                                    "Showing boundary · Tap row to clear"
                                } else {
                                    stringResource(R.string.ui_pan_or_zoom_to_frame_download)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.accentRadar,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(216.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(colors.surfaceElevated),
                    ) {
                        if (previewMapSlot != null) {
                            previewMapSlot()
                        } else {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                // Fallback vector-grid reference for @Preview / headless inspection
                                val gridColor = colors.borderSubtle.copy(alpha = 0.28f)
                                val cols = 6
                                val rows = 4
                                for (c in 1 until cols) {
                                    val x = size.width * (c.toFloat() / cols)
                                    drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx())
                                }
                                for (r in 1 until rows) {
                                    val y = size.height * (r.toFloat() / rows)
                                    drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                                }
                            }
                        }

                        if (selectedRegionId == null) {
                            val captureDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(18f, 12f)) }
                            val outerStrokeColor = colors.bgCanvas.copy(alpha = 0.45f)
                            val innerStrokeColor = colors.accentRadar
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .drawWithCache {
                                        val padX = size.width * PREVIEW_CAPTURE_INSET_X
                                        val padY = size.height * PREVIEW_CAPTURE_INSET_Y
                                        val rectTopLeft = Offset(padX, padY)
                                        val rectSize = Size(size.width - padX * 2, size.height - padY * 2)
                                        val outerStroke = Stroke(width = 4.5.dp.toPx())
                                        val innerStroke = Stroke(
                                            width = 2.5.dp.toPx(),
                                            pathEffect = captureDashEffect,
                                        )
                                        onDrawBehind {
                                            drawRect(
                                                color = outerStrokeColor,
                                                topLeft = rectTopLeft,
                                                size = rectSize,
                                                style = outerStroke,
                                            )
                                            drawRect(
                                                color = innerStrokeColor,
                                                topLeft = rectTopLeft,
                                                size = rectSize,
                                                style = innerStroke,
                                            )
                                        }
                                    },
                            )
                        }
                        val previewBadgeLabel = selectedRegionName ?: viewportLabel
                        if (!previewBadgeLabel.isNullOrBlank()) {
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(10.dp),
                                shape = RoundedCornerShape(8.dp),
                                color = colors.surfaceGlass,
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (selectedRegionName != null) colors.accentRadar else colors.borderSubtle,
                                ),
                            ) {
                                Text(
                                    text = previewBadgeLabel,
                                    style = if (selectedRegionName != null) {
                                        MaterialTheme.typography.labelSmall
                                    } else {
                                        GeoSweepMonoStyles.coordinateBadge
                                    },
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }

            // 2. Persistent Basemaps storage meter
            item(contentType = "storage_meter") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.surfaceElevated,
                    border = BorderStroke(1.dp, colors.borderSubtle),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.ui_persistent_basemaps),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                        )
                        LinearProgressIndicator(
                            progress = { storageFraction.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp)),
                            color = colors.accentRadar,
                            trackColor = colors.borderSubtle,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = colors.bgCanvas.copy(alpha = 0.55f),
                                border = BorderStroke(1.dp, colors.borderSubtle),
                            ) {
                                Text(
                                    text = usedStorageLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textPrimary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                            Text(
                                text = freeStorageLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                            )
                        }
                    }
                }
            }

            // 3. ACTIVE DOWNLOADS section
            if (activeDownloads.isNotEmpty()) {
                item(contentType = "section_header") {
                    Text(
                        text = stringResource(R.string.ui_active_downloads),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
                    )
                }
                items(
                    items = activeDownloads,
                    key = { "active-${it.id}" },
                    contentType = { "active_download" },
                ) { download ->
                    ActiveDownloadCard(
                        download = download,
                        enabled = !isBusy,
                        isSelected = download.id == selectedRegionId,
                        onClick = { onSelectRegion(download.id) },
                        onTogglePause = { onTogglePauseDownload(download.id) },
                        onDelete = { onDeleteRegion(download.id) },
                    )
                }
            }

            // 4. SAVED REGIONS section
            item(contentType = "section_header") {
                Text(
                    text = stringResource(R.string.ui_saved_regions),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                )
            }

            if (savedRegions.isEmpty()) {
                item(contentType = "empty_placeholder") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = colors.surfaceElevated,
                        border = BorderStroke(1.dp, colors.borderSubtle),
                    ) {
                        Text(
                            text = if (isBusy) "Loading saved basemap regions…" else "No saved offline basemap regions yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                        )
                    }
                }
            } else {
                items(
                    items = savedRegions,
                    key = { "saved-${it.id}" },
                    contentType = { "saved_region" },
                ) { region ->
                    SavedRegionRow(
                        region = region,
                        enabled = !isBusy,
                        isSelected = region.id == selectedRegionId,
                        onClick = { onSelectRegion(region.id) },
                        onDelete = { onDeleteRegion(region.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveDownloadCard(
    download: ActiveOfflineDownload,
    enabled: Boolean,
    isSelected: Boolean = false,
    onClick: () -> Unit = {},
    onTogglePause: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = GeoSweepThemeTokens.colors
    val progressPct = (download.progress * 100f).roundToInt().coerceIn(0, 100)
    val countText = if (download.completedTiles > 0L && download.requiredResources > 0L) {
        "${download.completedTiles} / ${download.requiredResources} tiles"
    } else {
        "${download.completedResources} / ${download.requiredResources} resources"
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (isSelected) {
            colors.accentRadar.copy(alpha = 0.14f).compositeOver(colors.surfaceElevated)
        } else {
            colors.surfaceElevated
        },
        border = if (isSelected) {
            BorderStroke(2.dp, colors.accentRadar)
        } else {
            BorderStroke(1.dp, colors.borderSubtle)
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = download.regionName,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = colors.accentRadar.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, colors.accentRadar.copy(alpha = 0.65f)),
                        ) {
                            Text(
                                text = download.zoomRangeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textPrimary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                    Text(
                        text = countText,
                        style = GeoSweepMonoStyles.coordinateBadge,
                        color = colors.textSecondary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LinearProgressIndicator(
                            progress = { download.progress },
                            modifier = Modifier
                                .weight(1f)
                                .height(10.dp)
                                .clip(RoundedCornerShape(999.dp)),
                            color = if (download.isPaused) colors.statusWarn else colors.accentRadar,
                            trackColor = colors.borderSubtle,
                        )
                        Text(
                            text = "$progressPct%",
                            style = GeoSweepMonoStyles.coordinateBadge,
                            color = colors.textPrimary,
                        )
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    OutlinedButton(
                        onClick = onTogglePause,
                        enabled = enabled,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, colors.borderSubtle),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                painter = painterResource(
                                    if (download.isPaused) R.drawable.ic_hud_play else R.drawable.ic_hud_pause,
                                ),
                                contentDescription = null,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = if (download.isPaused) "Resume" else "Pause",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textSecondary,
                            )
                        }
                    }
                    if (!download.error.isNullOrBlank()) {
                        TextButton(onClick = onDelete, enabled = enabled) {
                            Text(stringResource(R.string.ui_remove), color = colors.statusError, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            if (!download.error.isNullOrBlank()) {
                Text(
                    text = download.error,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.statusError,
                )
            }
        }
    }
}

@Composable
private fun SavedRegionRow(
    region: SavedOfflineRegion,
    enabled: Boolean,
    isSelected: Boolean = false,
    onClick: () -> Unit = {},
    onDelete: () -> Unit,
) {
    val colors = GeoSweepThemeTokens.colors
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) {
            colors.accentRadar.copy(alpha = 0.14f).compositeOver(colors.surfaceElevated)
        } else {
            colors.surfaceElevated
        },
        border = if (isSelected) {
            BorderStroke(2.dp, colors.accentRadar)
        } else {
            BorderStroke(1.dp, colors.borderSubtle)
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = region.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = region.sizeLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = colors.statusLive.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, colors.statusLive.copy(alpha = 0.55f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.ui_offline_ready),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.statusLive,
                    )
                    Icon(
                        imageVector = CheckIcon,
                        contentDescription = null,
                        tint = colors.statusLive,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
            IconButton(
                onClick = onDelete,
                enabled = enabled,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_delete_trash),
                    contentDescription = "Delete ${region.name}",
                    tint = colors.statusError,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun DownloadOptionsDialog(
    selectedZoomPreset: OfflineZoomPreset,
    wifiUnmeteredOnly: Boolean,
    onSelectZoomPreset: (OfflineZoomPreset) -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = GeoSweepThemeTokens.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceGlass.copy(alpha = 0.98f),
        title = {
            Text(
                text = stringResource(R.string.ui_offline_download_options),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.ui_zoom_range),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary,
                    )
                    SegmentedOptionRow(
                        options = OfflineZoomPresetOptions,
                        selectedOption = selectedZoomPreset,
                        onSelect = onSelectZoomPreset,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = if (selectedZoomPreset == OfflineZoomPreset.REGIONAL_Z4_Z12) {
                            "Regional corridor coverage with smaller storage footprint."
                        } else {
                            "Higher street-level detail for smaller coastal or metro areas."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.ui_wi_fi_unmetered_only),
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary,
                        )
                        Text(
                            text = stringResource(R.string.ui_unmetered_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = wifiUnmeteredOnly,
                        onCheckedChange = onToggleWifiOnly,
                        colors = SwitchDefaults.colors(
                            checkedTrackColor = colors.statusLive,
                            checkedThumbColor = colors.bgCanvas,
                        ),
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text(stringResource(R.string.ui_done))
            }
        },
    )
}

@Composable
private fun CreateRegionDialog(
    regionName: String,
    zoomPreset: OfflineZoomPreset,
    wifiUnmeteredOnly: Boolean,
    onNameChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = GeoSweepThemeTokens.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceGlass.copy(alpha = 0.98f),
        title = {
            Text(
                text = stringResource(R.string.ui_download_current_viewport),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = regionName,
                    onValueChange = onNameChange,
                    label = { Text(stringResource(R.string.ui_region_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "Zoom: ${zoomPreset.label} • ${if (wifiUnmeteredOnly) "Wi-Fi / Unmetered only" else "Any network"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = regionName.isNotBlank(),
            ) {
                Text(stringResource(R.string.ui_start_download))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.ui_cancel))
            }
        },
    )
}

private val OfflineZoomPresetOptions: List<Pair<OfflineZoomPreset, String>> =
    OfflineZoomPreset.entries.map { it to it.label }

private const val PREVIEW_CAPTURE_INSET_X = 0.14f
private const val PREVIEW_CAPTURE_INSET_Y = 0.14f
private const val OFFLINE_SELECTED_BOUNDS_SOURCE_ID = "geosweep-offline-selected-bounds-source"
private const val OFFLINE_SELECTED_BOUNDS_FILL_LAYER_ID = "geosweep-offline-selected-bounds-fill"
private const val OFFLINE_SELECTED_BOUNDS_LINE_LAYER_ID = "geosweep-offline-selected-bounds-line"

internal fun buildOfflineBoundsGeoJson(bounds: OfflineBounds?): String {
    val features = JSONArray()
    if (bounds != null) {
        val ring = JSONArray()
            .put(JSONArray().put(bounds.west).put(bounds.north))
            .put(JSONArray().put(bounds.east).put(bounds.north))
            .put(JSONArray().put(bounds.east).put(bounds.south))
            .put(JSONArray().put(bounds.west).put(bounds.south))
            .put(JSONArray().put(bounds.west).put(bounds.north))
        val geometry = JSONObject()
            .put("type", "Polygon")
            .put("coordinates", JSONArray().put(ring))
        val feature = JSONObject()
            .put("type", "Feature")
            .put("properties", JSONObject())
            .put("geometry", geometry)
        features.put(feature)
    }
    return JSONObject()
        .put("type", "FeatureCollection")
        .put("features", features)
        .toString()
}

private fun applySelectedOfflineBoundsOverlay(
    style: Style,
    bounds: OfflineBounds?,
    accentColorHex: String,
) {
    val geoJson = buildOfflineBoundsGeoJson(bounds)
    val existingSource = style.getSourceAs<GeoJsonSource>(OFFLINE_SELECTED_BOUNDS_SOURCE_ID)
    if (existingSource != null) {
        existingSource.setGeoJson(geoJson)
        style.getLayerAs<FillLayer>(OFFLINE_SELECTED_BOUNDS_FILL_LAYER_ID)?.setProperties(
            PropertyFactory.fillColor(accentColorHex),
        )
        style.getLayerAs<LineLayer>(OFFLINE_SELECTED_BOUNDS_LINE_LAYER_ID)?.setProperties(
            PropertyFactory.lineColor(accentColorHex),
        )
    } else {
        style.addSource(GeoJsonSource(OFFLINE_SELECTED_BOUNDS_SOURCE_ID, geoJson))
        style.addLayer(
            FillLayer(OFFLINE_SELECTED_BOUNDS_FILL_LAYER_ID, OFFLINE_SELECTED_BOUNDS_SOURCE_ID)
                .withProperties(
                    PropertyFactory.fillColor(accentColorHex),
                    PropertyFactory.fillOpacity(0.18f),
                ),
        )
        style.addLayer(
            LineLayer(OFFLINE_SELECTED_BOUNDS_LINE_LAYER_ID, OFFLINE_SELECTED_BOUNDS_SOURCE_ID)
                .withProperties(
                    PropertyFactory.lineColor(accentColorHex),
                    PropertyFactory.lineWidth(3f),
                ),
        )
    }
}

@SuppressLint("ClickableViewAccessibility")
@Composable
private fun OfflineViewportMapPreview(
    styleUrl: String,
    initialBounds: OfflineBounds?,
    selectedBounds: OfflineBounds?,
    onCaptureBoundsChanged: (OfflineBounds) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val accentColor = GeoSweepThemeTokens.colors.accentRadar
    val accentColorHex = remember(accentColor) {
        String.format(
            Locale.US,
            "#%06X",
            0xFFFFFF and accentColor.toArgb(),
        )
    }

    val initialCenterLat = initialBounds?.let { (it.south + it.north) / 2.0 } ?: 39.0707
    val initialCenterLon = initialBounds?.let { (it.west + it.east) / 2.0 } ?: -75.5602

    val previewMapView = remember(context) {
        val options = MapLibreMapOptions.createFromAttributes(context)
            .setPrefetchZoomDelta(0)
            .textureMode(true)
            .compassEnabled(false)
            .logoEnabled(false)
            .attributionEnabled(true)
            .rotateGesturesEnabled(false)
            .tiltGesturesEnabled(false)
            .camera(
                CameraPosition.Builder()
                    .target(LatLng(initialCenterLat, initialCenterLon))
                    .zoom(9.2)
                    .build(),
            )
        MapView(context, options).apply {
            onCreate(null)
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE ->
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        view.parent?.requestDisallowInterceptTouchEvent(false)
                }
                false
            }
        }
    }

    var previewMap by remember(previewMapView) { mutableStateOf<MapLibreMap?>(null) }
    var hasFramedInitialBounds by remember(previewMapView) { mutableStateOf(false) }
    var loadedStyle by remember(previewMapView) { mutableStateOf<Style?>(null) }
    var loadedStyleUrl by remember(previewMapView) { mutableStateOf<String?>(null) }

    DisposableEffect(lifecycleOwner, previewMapView) {
        var started = false
        var resumed = false
        var destroyed = false

        fun startIfNeeded() {
            if (!started) {
                previewMapView.onStart()
                started = true
            }
        }
        fun resumeIfNeeded() {
            if (!resumed) {
                previewMapView.onResume()
                resumed = true
            }
        }
        fun pauseIfNeeded() {
            if (resumed) {
                previewMapView.onPause()
                resumed = false
            }
        }
        fun stopIfNeeded() {
            if (started) {
                previewMapView.onStop()
                started = false
            }
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> startIfNeeded()
                Lifecycle.Event.ON_RESUME -> resumeIfNeeded()
                Lifecycle.Event.ON_PAUSE -> pauseIfNeeded()
                Lifecycle.Event.ON_STOP -> stopIfNeeded()
                Lifecycle.Event.ON_DESTROY -> {
                    pauseIfNeeded()
                    stopIfNeeded()
                    if (!destroyed) {
                        previewMapView.onDestroy()
                        destroyed = true
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) startIfNeeded()
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) resumeIfNeeded()

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            pauseIfNeeded()
            stopIfNeeded()
            if (!destroyed) {
                previewMapView.onDestroy()
                destroyed = true
            }
        }
    }

    LaunchedEffect(previewMap, styleUrl) {
        val map = previewMap ?: return@LaunchedEffect
        if (loadedStyleUrl == styleUrl && loadedStyle != null) return@LaunchedEffect
        loadedStyle = null
        map.setStyle(Style.Builder().fromUri(styleUrl)) { style ->
            loadedStyle = style
            loadedStyleUrl = styleUrl
            applySelectedOfflineBoundsOverlay(
                style = style,
                bounds = selectedBounds,
                accentColorHex = accentColorHex,
            )
        }
    }

    LaunchedEffect(loadedStyle, selectedBounds, accentColorHex) {
        val style = loadedStyle ?: return@LaunchedEffect
        applySelectedOfflineBoundsOverlay(
            style = style,
            bounds = selectedBounds,
            accentColorHex = accentColorHex,
        )
    }

    LaunchedEffect(previewMap, selectedBounds) {
        val map = previewMap ?: return@LaunchedEffect
        val bounds = selectedBounds ?: return@LaunchedEffect
        previewMapView.post {
            val w = previewMapView.width
            val h = previewMapView.height
            if (w > 0 && h > 0) {
                val padH = (w * 0.12f).roundToInt().coerceAtLeast(24)
                val padV = (h * 0.12f).roundToInt().coerceAtLeast(24)
                runCatching {
                    val llBounds = LatLngBounds.from(
                        bounds.north.coerceIn(-85.0, 85.0),
                        bounds.east.coerceIn(-180.0, 180.0),
                        bounds.south.coerceIn(-85.0, 85.0),
                        bounds.west.coerceIn(-180.0, 180.0),
                    )
                    map.animateCamera(
                        CameraUpdateFactory.newLatLngBounds(llBounds, padH, padV, padH, padV),
                        300,
                    )
                }
            }
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = {
            previewMapView.apply {
                getMapAsync { map ->
                    previewMap = map
                    map.setStyle(Style.Builder().fromUri(styleUrl)) { style ->
                        loadedStyle = style
                        loadedStyleUrl = styleUrl
                        applySelectedOfflineBoundsOverlay(
                            style = style,
                            bounds = selectedBounds,
                            accentColorHex = accentColorHex,
                        )
                    }
                    if (!hasFramedInitialBounds && initialBounds != null) {
                        hasFramedInitialBounds = true
                        post {
                            val w = width
                            val h = height
                            if (w > 0 && h > 0) {
                                val padH = (w * PREVIEW_CAPTURE_INSET_X).roundToInt().coerceAtLeast(16)
                                val padV = (h * PREVIEW_CAPTURE_INSET_Y).roundToInt().coerceAtLeast(16)
                                runCatching {
                                    val llBounds = LatLngBounds.from(
                                        initialBounds.north.coerceIn(-85.0, 85.0),
                                        initialBounds.east.coerceIn(-180.0, 180.0),
                                        initialBounds.south.coerceIn(-85.0, 85.0),
                                        initialBounds.west.coerceIn(-180.0, 180.0),
                                    )
                                    map.moveCamera(
                                        CameraUpdateFactory.newLatLngBounds(llBounds, padH, padV, padH, padV),
                                    )
                                }
                            }
                        }
                    }
                    map.addOnCameraIdleListener {
                        val w = width.toFloat()
                        val h = height.toFloat()
                        if (w <= 0f || h <= 0f) return@addOnCameraIdleListener
                        runCatching {
                            val topLeft = map.projection.fromScreenLocation(
                                PointF(w * PREVIEW_CAPTURE_INSET_X, h * PREVIEW_CAPTURE_INSET_Y),
                            )
                            val bottomRight = map.projection.fromScreenLocation(
                                PointF(w * (1f - PREVIEW_CAPTURE_INSET_X), h * (1f - PREVIEW_CAPTURE_INSET_Y)),
                            )
                            val south = minOf(topLeft.latitude, bottomRight.latitude).coerceIn(-85.0, 85.0)
                            val north = maxOf(topLeft.latitude, bottomRight.latitude).coerceIn(-85.0, 85.0)
                            val west = minOf(topLeft.longitude, bottomRight.longitude).coerceIn(-180.0, 180.0)
                            val east = maxOf(topLeft.longitude, bottomRight.longitude).coerceIn(-180.0, 180.0)
                            if (south < north && west < east) {
                                onCaptureBoundsChanged(
                                    OfflineBounds(south = south, west = west, north = north, east = east),
                                )
                            }
                        }
                    }
                }
            }
        },
    )
}

private fun readAvailableBasemapBytes(context: Context): Long = runCatching {
    val dir = OfflineCacheManager.persistentBasemapsDir(context).apply { mkdirs() }
        .takeIf { it.exists() } ?: context.applicationContext.filesDir
    StatFs(dir.path).availableBytes
}.getOrDefault(0L)

private fun isNetworkMeteredOrOffline(context: Context): Boolean {
    val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java) ?: return false
    val active = cm.activeNetwork ?: return true
    return cm.isActiveNetworkMetered
}

private fun formatViewportBoundsLabel(bounds: OfflineBounds): String {
    val latCenter = (bounds.south + bounds.north) / 2.0
    val lonCenter = (bounds.west + bounds.east) / 2.0
    val latHem = if (latCenter >= 0) "N" else "S"
    val lonHem = if (lonCenter >= 0) "E" else "W"
    return String.format(
        Locale.US,
        "%.2f°%s, %.2f°%s",
        abs(latCenter),
        latHem,
        abs(lonCenter),
        lonHem,
    )
}

internal const val MAX_OFFLINE_REGION_NAME_LENGTH = 64

internal fun sanitizeRegionNameInput(raw: String): String =
    raw.take(MAX_OFFLINE_REGION_NAME_LENGTH)

internal fun normalizeRegionNameForSave(raw: String): String =
    raw.trim().take(MAX_OFFLINE_REGION_NAME_LENGTH)

private fun suggestRegionName(bounds: OfflineBounds?, index: Int): String =
    if (bounds != null) {
        "Viewport ${formatViewportBoundsLabel(bounds)}"
    } else {
        "Offline Region $index"
    }

private fun formatStorageMegabytes(bytes: Long): String {
    val mb = bytes.coerceAtLeast(0L) / (1024.0 * 1024.0)
    return if (mb >= 10.0) {
        String.format(Locale.US, "%.0f MB", mb)
    } else {
        String.format(Locale.US, "%.1f MB", mb)
    }
}

private fun formatStorageSize(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    val gb = safe / (1024.0 * 1024.0 * 1024.0)
    return if (gb >= 1.0) {
        String.format(Locale.US, "%.1f GB", gb)
    } else {
        formatStorageMegabytes(safe)
    }
}

@Preview(name = "OfflineBasemaps Night", showBackground = true)
@Composable
private fun OfflineBasemapsNightPreview() {
    GeoSweepTheme(ThemeMode.NIGHT_HUD) {
        OfflineBasemapsScreenContent(
            viewportLabel = "38.94°N, 75.81°W",
            usedStorageLabel = "142 MB used",
            freeStorageLabel = "4.2 GB free",
            storageFraction = 0.08f,
            activeDownloads = listOf(
                ActiveOfflineDownload(
                    id = 1L,
                    regionName = "Delaware Coast Region",
                    zoomRangeLabel = "Z4–Z12",
                    completedResources = 124L,
                    requiredResources = 182L,
                    completedTiles = 124L,
                    isPaused = false,
                ),
            ),
            savedRegions = listOf(
                SavedOfflineRegion(
                    id = 2L,
                    name = "Chesapeake Corridor",
                    sizeLabel = "96 MB",
                ),
            ),
            onBack = {},
            onOpenOptions = {},
            onTogglePauseDownload = {},
            onDeleteRegion = {},
            onDownloadCurrentViewport = {},
        )
    }
}

@Preview(name = "OfflineBasemaps Daylight", showBackground = true)
@Composable
private fun OfflineBasemapsDaylightPreview() {
    GeoSweepTheme(ThemeMode.DAYLIGHT) {
        OfflineBasemapsScreenContent(
            viewportLabel = "38.94°N, 75.81°W",
            usedStorageLabel = "142 MB used",
            freeStorageLabel = "4.2 GB free",
            storageFraction = 0.08f,
            activeDownloads = emptyList(),
            savedRegions = listOf(
                SavedOfflineRegion(
                    id = 2L,
                    name = "Chesapeake Corridor",
                    sizeLabel = "96 MB",
                ),
            ),
            onBack = {},
            onOpenOptions = {},
            onTogglePauseDownload = {},
            onDeleteRegion = {},
            onDownloadCurrentViewport = {},
        )
    }
}
