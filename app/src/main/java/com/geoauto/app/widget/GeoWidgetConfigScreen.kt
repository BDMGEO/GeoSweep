package com.geoauto.app.widget

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.map.WidgetBoundaryOverlayDrawer
import com.geoauto.app.map.WidgetLocationAndRingsDrawer
import java.util.Locale
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan

private const val PREVIEW_TILE_SIZE_PX = 256
private const val MIN_CONFIG_ZOOM = 6f
private const val MAX_CONFIG_ZOOM = 12f

private val PreviewCardShape = RoundedCornerShape(20.dp)
private val PillShape = RoundedCornerShape(999.dp)
private val CoordBadgeShape = RoundedCornerShape(8.dp)
private val CoordKeyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text)
private val TabularNumTextStyle = TextStyle(fontFeatureSettings = "tnum")
private val LocateReticleStroke = Stroke(2f)

private class GestureCommitState {
    var pendingCenter: Boolean = false
    var pendingZoom: Boolean = false
}

@Composable
fun GeoWidgetConfigScreen(
    settings: WidgetSettings,
    onSettingsChange: (WidgetSettings) -> Unit,
    onSaveWidget: (WidgetSettings) -> Unit,
    modifier: Modifier = Modifier,
    fallbackCenterLat: Double = 39.0707,
    fallbackCenterLon: Double = -75.5602,
    unitSystem: MeasurementSystem = MeasurementSystem.IMPERIAL,
) {
    var latInput by remember(settings.locationSource) {
        mutableStateOf(settings.pinnedLat?.let { formatCoordInput(it) }.orEmpty())
    }
    var lonInput by remember(settings.locationSource) {
        mutableStateOf(settings.pinnedLon?.let { formatCoordInput(it) }.orEmpty())
    }

    val safeFallbackLat = fallbackCenterLat.takeIf { it.isFinite() && it in -85.0..85.0 } ?: 39.0707
    val safeFallbackLon = fallbackCenterLon.takeIf { it.isFinite() && it in -180.0..180.0 } ?: -75.5602

    val isPinned = settings.locationSource == WidgetLocationSource.PINNED_COORDINATE
    val parsedLat = latInput.trim().toDoubleOrNull()
    val parsedLon = lonInput.trim().toDoubleOrNull()
    val validPinnedCoords = parsedLat != null && parsedLat in -85.0..85.0 &&
        parsedLon != null && parsedLon in -180.0..180.0
    val canSave = !isPinned || validPinnedCoords

    val pinnedLatVal = settings.pinnedLat
    val pinnedLonVal = settings.pinnedLon
    val pinnedPairValid = isPinned &&
        pinnedLatVal != null && pinnedLatVal.isFinite() && pinnedLatVal in -85.0..85.0 &&
        pinnedLonVal != null && pinnedLonVal.isFinite() && pinnedLonVal in -180.0..180.0
    val previewLat = if (pinnedPairValid) pinnedLatVal else safeFallbackLat
    val previewLon = if (pinnedPairValid) pinnedLonVal else safeFallbackLon
    val previewZoom = settings.zoomLevel.coerceIn(MIN_CONFIG_ZOOM, MAX_CONFIG_ZOOM)

    val currentSettings by rememberUpdatedState(settings)
    val currentOnSettingsChange by rememberUpdatedState(onSettingsChange)
    val currentFallbackLat by rememberUpdatedState(safeFallbackLat)
    val currentFallbackLon by rememberUpdatedState(safeFallbackLon)

    val onViewportChange = remember {
        { newLat: Double?, newLon: Double?, newZoom: Float? ->
            var updated = currentSettings
            if (newLat != null && newLon != null) {
                latInput = formatCoordInput(newLat)
                lonInput = formatCoordInput(newLon)
                updated = updated.copy(
                    locationSource = WidgetLocationSource.PINNED_COORDINATE,
                    pinnedLabel = if (updated.pinnedLabel.isBlank() ||
                        updated.pinnedLabel == "Current Location"
                    ) {
                        "Pinned Location"
                    } else {
                        updated.pinnedLabel
                    },
                    pinnedLat = newLat,
                    pinnedLon = newLon,
                )
            }
            if (newZoom != null) {
                updated = updated.copy(
                    zoomLevel = newZoom.coerceIn(MIN_CONFIG_ZOOM, MAX_CONFIG_ZOOM),
                )
            }
            currentOnSettingsChange(updated)
        }
    }
    val onLocateCenter = remember {
        {
            latInput = formatCoordInput(currentFallbackLat)
            lonInput = formatCoordInput(currentFallbackLon)
            currentOnSettingsChange(
                currentSettings.copy(
                    locationSource = WidgetLocationSource.CURRENT_GPS,
                    pinnedLabel = "Current Location",
                    pinnedLat = null,
                    pinnedLon = null,
                ),
            )
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = "Widget Settings",
            style = MaterialTheme.typography.headlineSmall,
        )

        // Live interactive preview map matching home-screen widget framing
        WidgetPreviewMapCard(
            centerLat = previewLat,
            centerLon = previewLon,
            zoomLevel = previewZoom,
            showRangeRings = settings.showRangeRings,
            showBlueLocationDot = settings.showBlueLocationDot,
            startInLiveMode = settings.startInLiveMode,
            unitSystem = unitSystem,
            onViewportChange = onViewportChange,
            onLocateCenter = onLocateCenter,
        )

        // 1. Location Mode
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Location", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !isPinned,
                    onClick = {
                        onSettingsChange(settings.copy(locationSource = WidgetLocationSource.CURRENT_GPS))
                    },
                    label = { Text("Follow GPS") },
                )
                FilterChip(
                    selected = isPinned,
                    onClick = {
                        val initialLat = settings.pinnedLat?.takeIf { it.isFinite() && it in -85.0..85.0 } ?: safeFallbackLat
                        val initialLon = settings.pinnedLon?.takeIf { it.isFinite() && it in -180.0..180.0 } ?: safeFallbackLon
                        latInput = formatCoordInput(initialLat)
                        lonInput = formatCoordInput(initialLon)
                        onSettingsChange(
                            settings.copy(
                                locationSource = WidgetLocationSource.PINNED_COORDINATE,
                                pinnedLabel = settings.pinnedLabel.ifBlank { "Pinned Location" },
                                pinnedLat = initialLat,
                                pinnedLon = initialLon,
                            ),
                        )
                    },
                    label = {
                        Text(
                            if (isPinned && settings.pinnedLabel.isNotBlank() &&
                                settings.pinnedLabel != "Current Location"
                            ) {
                                settings.pinnedLabel
                            } else {
                                "Pick Location"
                            },
                        )
                    },
                )
            }

            if (isPinned) {
                Text(
                    text = "Drag the preview map or enter WGS84 coordinates.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = if (settings.pinnedLabel == "Current Location") "" else settings.pinnedLabel,
                    onValueChange = { label ->
                        onSettingsChange(settings.copy(pinnedLabel = label))
                    },
                    label = { Text("Location label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = latInput,
                        onValueChange = { value ->
                            latInput = value
                            val lat = value.trim().toDoubleOrNull()
                            onSettingsChange(
                                settings.copy(pinnedLat = lat?.takeIf { it in -85.0..85.0 }),
                            )
                        },
                        label = { Text("Latitude") },
                        placeholder = { Text("39.0707") },
                        isError = latInput.isNotBlank() && (parsedLat == null || parsedLat !in -85.0..85.0),
                        singleLine = true,
                        keyboardOptions = CoordKeyboardOptions,
                        textStyle = TabularNumTextStyle,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = lonInput,
                        onValueChange = { value ->
                            lonInput = value
                            val lon = value.trim().toDoubleOrNull()
                            onSettingsChange(
                                settings.copy(pinnedLon = lon?.takeIf { it in -180.0..180.0 }),
                            )
                        },
                        label = { Text("Longitude") },
                        placeholder = { Text("-75.5602") },
                        isError = lonInput.isNotBlank() && (parsedLon == null || parsedLon !in -180.0..180.0),
                        singleLine = true,
                        keyboardOptions = CoordKeyboardOptions,
                        textStyle = TabularNumTextStyle,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // 2. Default Zoom (replaces removed +/- buttons)
        Column {
            Text(
                text = "Map Zoom: Z${previewZoom.roundToInt()}",
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            )
            val zoomSliderState = remember {
                SliderState(
                    value = previewZoom,
                    steps = 5,
                    trackRange = MIN_CONFIG_ZOOM..MAX_CONFIG_ZOOM,
                )
            }
            LaunchedEffect(previewZoom) {
                if (!zoomSliderState.isDragging && zoomSliderState.value != previewZoom) {
                    zoomSliderState.value = previewZoom
                }
            }
            Slider(
                state = zoomSliderState,
                onValueChange = {
                    zoomSliderState.value = it
                    onSettingsChange(settings.copy(zoomLevel = it))
                },
            )
        }

        // 3. Buffer / Range Rings vs. Blue Dot Only
        SettingsToggleRow(
            title = if (unitSystem == MeasurementSystem.METRIC) {
                "Range Rings (1.6 km, 4.0 km, and 8.0 km)"
            } else {
                "Range Rings (1 mi, 2.5 mi, and 5 mi)"
            },
            subtitle = "Disable to keep the map clean with only your location dot",
            checked = settings.showRangeRings,
            onCheckedChange = { onSettingsChange(settings.copy(showRangeRings = it)) },
        )

        SettingsToggleRow(
            title = "Blue Location Dot",
            subtitle = "Show your position marker on the widget map",
            checked = settings.showBlueLocationDot,
            onCheckedChange = { onSettingsChange(settings.copy(showBlueLocationDot = it)) },
        )

        // 4. Bandwidth Default
        SettingsToggleRow(
            title = "Live Background Updates",
            subtitle = "Tap the top status pill anytime to pause or fetch the latest image only",
            checked = settings.startInLiveMode,
            onCheckedChange = { onSettingsChange(settings.copy(startInLiveMode = it)) },
        )

        Button(
            onClick = {
                val finalSettings = if (isPinned && validPinnedCoords) {
                    settings.copy(
                        pinnedLabel = settings.pinnedLabel.trim().ifBlank { "Pinned Location" },
                        pinnedLat = parsedLat,
                        pinnedLon = parsedLon,
                    )
                } else {
                    settings
                }
                onSettingsChange(finalSettings)
                onSaveWidget(finalSettings)
            },
            enabled = canSave,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) {
            Text("Save Widget")
        }
    }
}

@Composable
private fun WidgetPreviewMapCard(
    centerLat: Double,
    centerLon: Double,
    zoomLevel: Float,
    showRangeRings: Boolean,
    showBlueLocationDot: Boolean,
    startInLiveMode: Boolean,
    unitSystem: MeasurementSystem,
    onViewportChange: (newLat: Double?, newLon: Double?, newZoom: Float?) -> Unit,
    onLocateCenter: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val zoomInt = zoomLevel.roundToInt().coerceIn(MIN_CONFIG_ZOOM.toInt(), MAX_CONFIG_ZOOM.toInt())

    var localLat by remember { mutableDoubleStateOf(centerLat) }
    var localLon by remember { mutableDoubleStateOf(centerLon) }
    var localZoom by remember { mutableFloatStateOf(zoomLevel) }
    var isGesturing by remember { mutableStateOf(false) }
    val gestureState = remember { GestureCommitState() }

    LaunchedEffect(centerLat, centerLon, zoomLevel, isGesturing) {
        if (!isGesturing) {
            localLat = centerLat
            localLon = centerLon
            localZoom = zoomLevel
        }
    }

    val currentOnViewportChange by rememberUpdatedState(onViewportChange)

    val tileSizePx = remember(density) {
        (PREVIEW_TILE_SIZE_PX * (density * 0.5f).coerceIn(1f, 1.5f)).roundToInt()
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "Preview (drag to center, pinch or tap +/− to zoom)",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .clip(PreviewCardShape)
                .background(Color(0xFF000000))
                .border(1.dp, Color(0xFF334155), PreviewCardShape)
                .semantics { contentDescription = "Widget map preview" }
                .pointerInput(gestureState) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        isGesturing = true
                        try {
                            do {
                                val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                            } while (event.changes.any { it.pressed })
                        } finally {
                            val commitCenter = gestureState.pendingCenter
                            val commitZoom = gestureState.pendingZoom
                            gestureState.pendingCenter = false
                            gestureState.pendingZoom = false
                            if (commitCenter || commitZoom) {
                                currentOnViewportChange(
                                    if (commitCenter) localLat else null,
                                    if (commitCenter) localLon else null,
                                    if (commitZoom) localZoom else null,
                                )
                            }
                            isGesturing = false
                        }
                    }
                }
                .pointerInput(tileSizePx) {
                    detectTransformGestures { _, pan, gestureZoom, _ ->
                        val activeZoom = localZoom.roundToInt()
                            .coerceIn(MIN_CONFIG_ZOOM.toInt(), MAX_CONFIG_ZOOM.toInt())
                        if (pan.x != 0f || pan.y != 0f) {
                            val (nextLat, nextLon) = panPreviewCenter(
                                lat = localLat,
                                lon = localLon,
                                zoom = activeZoom,
                                dragDxPx = pan.x,
                                dragDyPx = pan.y,
                                tileSizePx = tileSizePx,
                            )
                            localLat = nextLat
                            localLon = nextLon
                            gestureState.pendingCenter = true
                        }
                        if (gestureZoom != 1f && gestureZoom.isFinite()) {
                            val delta = when {
                                gestureZoom > 1.06f -> 0.25f
                                gestureZoom < 0.94f -> -0.25f
                                else -> 0f
                            }
                            if (delta != 0f) {
                                localZoom = (localZoom + delta).coerceIn(MIN_CONFIG_ZOOM, MAX_CONFIG_ZOOM)
                                gestureState.pendingZoom = true
                            }
                        }
                    }
                },
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val drawLat = localLat
                val drawLon = localLon
                val drawZoomInt = localZoom.roundToInt()
                    .coerceIn(MIN_CONFIG_ZOOM.toInt(), MAX_CONFIG_ZOOM.toInt())
                val canvasWidth = size.width.roundToInt().coerceAtLeast(1)
                val canvasHeight = size.height.roundToInt().coerceAtLeast(1)
                val centerX = size.width / 2f
                val centerY = size.height / 2f

                // Subtle geographic reference grid so the preview stays informative even without coastline nearby
                val gridColor = Color(0xFF1E293B)
                val gridStep = 48.dp.toPx()
                var gx = centerX % gridStep
                while (gx < size.width) {
                    drawLine(gridColor, Offset(gx, 0f), Offset(gx, size.height), strokeWidth = 1f)
                    gx += gridStep
                }
                var gy = centerY % gridStep
                while (gy < size.height) {
                    drawLine(gridColor, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f)
                    gy += gridStep
                }

                drawIntoCanvas { composeCanvas ->
                    val nativeCanvas = composeCanvas.nativeCanvas
                    runCatching {
                        WidgetBoundaryOverlayDrawer.drawBoundaries(
                            context = context,
                            canvas = nativeCanvas,
                            width = canvasWidth,
                            height = canvasHeight,
                            centerLatitude = drawLat,
                            centerLongitude = drawLon,
                            zoom = drawZoomInt,
                            tileSizePx = tileSizePx,
                        )
                    }

                    val dotDensity = (density * 0.5f).coerceIn(1f, 1.8f)
                    val safeDrawOverlays = WidgetSnapshotRenderer.shouldDrawLocationOverlays(
                        showRangeRings = showRangeRings,
                        showBlueLocationDot = showBlueLocationDot,
                        latitude = drawLat,
                        longitude = drawLon,
                    )
                    if (safeDrawOverlays) {
                        WidgetLocationOverlayRenderer.drawOverlays(
                            canvas = nativeCanvas,
                            centerX = centerX,
                            centerY = centerY,
                            density = dotDensity,
                            showRangeRings = showRangeRings,
                            showBlueLocationDot = showBlueLocationDot,
                            drawRangeRings = {
                                WidgetLocationAndRingsDrawer.drawRingsOnly(
                                    canvas = nativeCanvas,
                                    centerPxX = centerX,
                                    centerPxY = centerY,
                                    latitude = drawLat,
                                    zoom = drawZoomInt,
                                    tileSizePx = tileSizePx,
                                    longitude = drawLon,
                                    unitSystem = unitSystem,
                                )
                            },
                        )
                    }
                }
            }

            // Matching widget top header ribbon preview
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xCC0F172A))
                    .padding(horizontal = 12.dp, vertical = 7.dp)
                    .align(Alignment.TopCenter),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "GeoSweep",
                    color = Color(0xFFF8FAFC),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .clip(PillShape)
                        .background(
                            if (startInLiveMode) Color(0xFF10B981) else Color(0xE61E293B),
                        )
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = if (startInLiveMode) "LIVE" else "PAUSED",
                        color = if (startInLiveMode) Color(0xFF090F1A) else Color(0xFFF8FAFC),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            // Preview-only coordinates + zoom badge (not shown on home-screen widget)
            PreviewCoordinateBadge(
                latProvider = { localLat },
                lonProvider = { localLon },
                zoomIntProvider = {
                    localZoom.roundToInt().coerceIn(MIN_CONFIG_ZOOM.toInt(), MAX_CONFIG_ZOOM.toInt())
                },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp),
            )

            // Compact locate & zoom controls (>= 48.dp touch targets)
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PreviewMapButton(
                    description = "Zoom in",
                    enabled = zoomLevel < MAX_CONFIG_ZOOM,
                    onClick = {
                        val nextZoom = (zoomInt + 1).toFloat().coerceAtMost(MAX_CONFIG_ZOOM)
                        localZoom = nextZoom
                        currentOnViewportChange(null, null, nextZoom)
                    },
                ) {
                    Text("+", color = Color(0xFFF8FAFC), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                PreviewMapButton(
                    description = "Zoom out",
                    enabled = zoomLevel > MIN_CONFIG_ZOOM,
                    onClick = {
                        val nextZoom = (zoomInt - 1).toFloat().coerceAtLeast(MIN_CONFIG_ZOOM)
                        localZoom = nextZoom
                        currentOnViewportChange(null, null, nextZoom)
                    },
                ) {
                    Text("−", color = Color(0xFFF8FAFC), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                PreviewMapButton(
                    description = "Center on current location",
                    enabled = true,
                    onClick = onLocateCenter,
                ) {
                    Canvas(modifier = Modifier.size(16.dp)) {
                        val c = Offset(size.width / 2f, size.height / 2f)
                        val stroke = Color(0xFF38BDF8)
                        drawCircle(
                            color = stroke,
                            radius = size.minDimension * 0.30f,
                            center = c,
                            style = LocateReticleStroke,
                        )
                        drawCircle(color = stroke, radius = 2.5f, center = c)
                        drawLine(stroke, Offset(c.x, 0f), Offset(c.x, size.height * 0.22f), strokeWidth = 2f)
                        drawLine(stroke, Offset(c.x, size.height * 0.78f), Offset(c.x, size.height), strokeWidth = 2f)
                        drawLine(stroke, Offset(0f, c.y), Offset(size.width * 0.22f, c.y), strokeWidth = 2f)
                        drawLine(stroke, Offset(size.width * 0.78f, c.y), Offset(size.width, c.y), strokeWidth = 2f)
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewCoordinateBadge(
    latProvider: () -> Double,
    lonProvider: () -> Double,
    zoomIntProvider: () -> Int,
    modifier: Modifier = Modifier,
) {
    val lat = latProvider()
    val lon = lonProvider()
    val zoomInt = zoomIntProvider()
    val coordText = remember(lat, lon, zoomInt) {
        String.format(Locale.US, "%.3f, %.3f · Z%d", lat, lon, zoomInt)
    }
    Box(
        modifier = modifier
            .clip(CoordBadgeShape)
            .background(Color(0xCC0F172A))
            .border(1.dp, Color(0xFF334155), CoordBadgeShape)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            text = coordText,
            color = Color(0xFFE2E8F0),
            fontSize = 11.sp,
            style = TabularNumTextStyle,
        )
    }
}

@Composable
private fun PreviewMapButton(
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = Color(0xD90F172A),
        modifier = Modifier
            .size(48.dp)
            .border(1.dp, Color(0xFF334155), CircleShape)
            .semantics { contentDescription = description },
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
        }
    }
}

internal fun panPreviewCenter(
    lat: Double,
    lon: Double,
    zoom: Int,
    dragDxPx: Float,
    dragDyPx: Float,
    tileSizePx: Int = PREVIEW_TILE_SIZE_PX,
): Pair<Double, Double> {
    if (!lat.isFinite() || !lon.isFinite() || !dragDxPx.isFinite() || !dragDyPx.isFinite()) {
        val safeLat = if (lat.isFinite()) lat.coerceIn(-85.0, 85.0) else com.geoauto.app.data.DefaultEndpoints.DEFAULT_LATITUDE
        val safeLon = if (lon.isFinite()) com.geoauto.app.geo.WebMercator.wrapLongitude(lon) else com.geoauto.app.data.DefaultEndpoints.DEFAULT_LONGITUDE
        return safeLat to safeLon
    }
    val safeZoom = zoom.coerceIn(2, 17)
    val worldTiles = (1 shl safeZoom).toDouble()
    val safeTileSize = tileSizePx.coerceAtLeast(1).toDouble()
    val centerTileX = com.geoauto.app.geo.WebMercator.lonToWorld(lon, worldTiles)
    val centerTileY = com.geoauto.app.geo.WebMercator.latToWorld(lat, worldTiles, maxLat = 85.0)

    // Dragging the map right/down moves the camera left/up in Web Mercator tile coordinates.
    val nextTileX = centerTileX - dragDxPx / safeTileSize
    val nextTileY = (centerTileY - dragDyPx / safeTileSize).coerceIn(0.0, worldTiles)

    val wrappedLon = com.geoauto.app.geo.WebMercator.wrapLongitude(
        com.geoauto.app.geo.WebMercator.worldToLon(nextTileX, worldTiles)
    )
    val nextLat = com.geoauto.app.geo.WebMercator.worldToLat(nextTileY, worldTiles).coerceIn(-85.0, 85.0)
    return nextLat to wrappedLon
}

private fun formatCoordInput(value: Double): String =
    String.format(Locale.US, "%.4f", value)

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
        ) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
