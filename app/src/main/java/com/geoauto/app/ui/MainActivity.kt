package com.geoauto.app.ui

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.viewinterop.AndroidView
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.data.LiveGeoState
import com.geoauto.app.config.OgcMapConfiguration
import com.geoauto.app.config.OgcMapConfigurationStore
import com.geoauto.app.data.CoverageJson
import com.geoauto.app.data.CoverageValue
import com.geoauto.app.config.PhysicalUnit
import com.geoauto.app.map.LocationAndRangeOverlayManager
import com.geoauto.app.map.OgcLayerStyleController
import com.geoauto.app.networking.NetworkCacheDiagnosticsSheet
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType
import com.geoauto.app.offline.OfflineBounds
import com.geoauto.app.offline.OfflineMapsSheet
import com.geoauto.app.offline.OfflineRegionRequest
import com.geoauto.app.data.network.OgcEndpointDiscoveryClient
import com.geoauto.app.data.network.SatcorpsDataFreshnessClient
import com.geoauto.app.temporal.MapLibreTemporalLayerPort
import com.geoauto.app.temporal.OkHttpTemporalFramePreloader
import com.geoauto.app.temporal.PlaybackState
import com.geoauto.app.temporal.PlaybackSpeed
import com.geoauto.app.temporal.TemporalCollectionExtentClient
import com.geoauto.app.temporal.TemporalLayerConfig
import com.geoauto.app.temporal.TemporalPlaybackController
import com.geoauto.app.temporal.TemporalRasterFrameSpec
import com.geoauto.app.temporal.IemRadarTimeline
import com.geoauto.app.temporal.IemRadarWmsUrlBuilder
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var mapView: MapView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)

        setContent {
            MaterialTheme {
                var safeMode by androidx.compose.runtime.remember {
                    androidx.compose.runtime.mutableStateOf(com.geoauto.app.diagnostics.BootHealth.safeMode)
                }
                if (safeMode) {
                    SafeModeRecoveryScreen(
                        onClearVolatileCache = {
                            // Live HTTP cache only; offline map regions are not touched.
                            runCatching { com.geoauto.app.networking.SharedOkHttpFactory.sharedCache(this@MainActivity).evictAll() }
                        },
                        onResetToDefaultCatalog = {
                            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
                                runCatching { com.geoauto.app.config.OgcMapConfigurationStore(this@MainActivity).clear() }
                            }
                        },
                        onCopySanitizedDiagnostics = {
                            val text = com.geoauto.app.AppServicesContainer.diagnosticsLogger.recentEvents()
                                .joinToString("\n")
                            val clipboard = getSystemService(android.content.ClipboardManager::class.java)
                            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("GeoSweep diagnostics", text))
                        },
                        onRestartNormally = {
                            com.geoauto.app.diagnostics.BootHealth.markHealthy()
                            safeMode = false
                        }
                    )
                } else {
                    androidx.compose.runtime.LaunchedEffect(Unit) {
                        // A stable run counts as healthy and clears the crash-loop counter.
                        kotlinx.coroutines.delay(5_000)
                        com.geoauto.app.diagnostics.BootHealth.markHealthy()
                    }
                    Surface(modifier = Modifier.fillMaxSize()) {
                        GeoMapPhoneScreen(
                            savedInstanceState = savedInstanceState,
                            onMapViewCreated = { mapView = it },
                            onMapViewDisposed = { if (mapView === it) mapView = null }
                        )
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        mapView?.onSaveInstanceState(outState)
        super.onSaveInstanceState(outState)
    }
}

private enum class CameraFollowMode {
    HEADING_UP,
    NORTH_UP,
    FREE_PAN
}

private enum class TemporalPlaybackLayer {
    OBSERVATIONS,
    RADAR_LIVE,
    RADAR_HISTORICAL
}

@Composable
fun GeoMapPhoneScreen(
    savedInstanceState: Bundle? = null,
    onMapViewCreated: (MapView) -> Unit = {},
    onMapViewDisposed: (MapView) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val compositionScope = rememberCoroutineScope()
    val state by LiveGeoRepository.state.collectAsState()
    val ogcConfigurationStore = remember(context) { OgcMapConfigurationStore(context) }
    val networkStats by AppServicesContainer.networkMonitor.state.collectAsState()
    val cacheStats by AppServicesContainer.cacheStats.state.collectAsState()
    val driveTrackState by AppServicesContainer.driveTrackLogging.state.collectAsState()
    val satcorpsFreshnessClient = remember {
        SatcorpsDataFreshnessClient(httpClient = AppServicesContainer.httpClient)
    }
    val isDarkTheme = isSystemInDarkTheme()
    val latestState = rememberUpdatedState(state)

    LaunchedEffect(ogcConfigurationStore) {
        val saved = withContext(Dispatchers.IO) { ogcConfigurationStore.load() }
        if (saved != null) {
            LiveGeoRepository.configureOgcLayers(saved.endpoint, saved.layers)
        }
    }
    var mapLibreMap by remember { mutableStateOf<MapLibreMap?>(null) }
    var activeStyle by remember { mutableStateOf<Style?>(null) }
    var temporalPlaybackController by remember {
        mutableStateOf<TemporalPlaybackController?>(null)
    }
    val mapView = remember(context) {
        MapView(context).also { view ->
            view.onCreate(savedInstanceState)
            onMapViewCreated(view)
        }
    }
    val locationOverlayManager = remember(mapView) { LocationAndRangeOverlayManager() }
    val ogcLayerStyleController = remember(mapView) { OgcLayerStyleController() }
    var cameraFollowMode by remember { mutableStateOf(CameraFollowMode.HEADING_UP) }
    var showRangeRings by remember { mutableStateOf(true) }
    var showOfflineMaps by remember { mutableStateOf(false) }
    var showNetworkDiagnostics by remember { mutableStateOf(false) }
    var showOgcLayerManager by remember { mutableStateOf(false) }
    var playbackLayer by remember { mutableStateOf(TemporalPlaybackLayer.RADAR_LIVE) }
    var radarHistoryEnd by remember { mutableStateOf(IemRadarTimeline.liveEnd()) }
    var radarHistoryHours by remember { mutableStateOf(1) }
    var lockedCameraBearing by remember { mutableFloatStateOf(0f) }
    val latestShowRangeRings = rememberUpdatedState(showRangeRings)
    val latestCameraFollowMode = rememberUpdatedState(cameraFollowMode)
    val temporalStateFlow = remember(temporalPlaybackController) {
        temporalPlaybackController?.state ?: MutableStateFlow(PlaybackState())
    }
    val temporalPlaybackState by temporalStateFlow.collectAsState()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        ) {
            LiveGeoRepository.acquireLocationUpdates(context, context)
        }
    }

    LaunchedEffect(Unit) {
        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val ownerToken = context
        var started = false
        var resumed = false
        var destroyed = false

        fun onStart() {
            if (!started) {
                mapView.onStart()
                started = true
            }
            LiveGeoRepository.acquireLocationUpdates(context, ownerToken)
        }

        fun onResume() {
            if (!resumed) {
                mapView.onResume()
                resumed = true
            }
        }

        fun onPause() {
            if (resumed) {
                mapView.onPause()
                resumed = false
            }
        }

        fun onStop() {
            if (started) {
                mapView.onStop()
                started = false
            }
            LiveGeoRepository.releaseLocationUpdates(ownerToken)
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> onStart()
                Lifecycle.Event.ON_RESUME -> onResume()
                Lifecycle.Event.ON_PAUSE -> onPause()
                Lifecycle.Event.ON_STOP -> onStop()
                Lifecycle.Event.ON_DESTROY -> {
                    onPause()
                    onStop()
                    if (!destroyed) {
                        mapView.onDestroy()
                        destroyed = true
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            onStart()
        }
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            onResume()
        }

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            onPause()
            onStop()
            if (!destroyed) {
                mapView.onDestroy()
                destroyed = true
            }
            onMapViewDisposed(mapView)
        }
    }

    LaunchedEffect(mapLibreMap, isDarkTheme, state.ogcTileTemplateUrl) {
        val map = mapLibreMap ?: return@LaunchedEffect
        val styleUri = if (isDarkTheme) DARK_STYLE_URI else LIGHT_STYLE_URI
        map.setStyle(Style.Builder().fromUri(styleUri)) { style ->
            ogcLayerStyleController.reset()
            installMapOverlays(
                style,
                latestState.value,
                latestShowRangeRings.value,
                locationOverlayManager
            )
            activeStyle = style
        }
    }

    LaunchedEffect(activeStyle, state.ogcLayers) {
        val style = activeStyle ?: return@LaunchedEffect
        ogcLayerStyleController.apply(style, state.ogcLayers)
    }

    LaunchedEffect(
        activeStyle, state.ogcTileTemplateUrl, compositionScope,
        playbackLayer, radarHistoryEnd, radarHistoryHours
    ) {
        val style = activeStyle ?: return@LaunchedEffect
        val controller = TemporalPlaybackController(
            scope = compositionScope,
            layerPort = StyleTemporalLayerPort(style),
            preloader = OkHttpTemporalFramePreloader(AppServicesContainer.httpClient)
        )
        temporalPlaybackController = controller
        try {
            if (playbackLayer == TemporalPlaybackLayer.OBSERVATIONS) {
                controller.loadFromCollection(
                    config = TemporalLayerConfig(
                        layerId = "geoauto-observations",
                        layerName = "Observations",
                        tileUrlTemplate = state.ogcTileTemplateUrl,
                        collectionId = "obs",
                        cadence = Duration.ofMinutes(10),
                        opacity = 0.65f
                    ),
                    extentClient = TemporalCollectionExtentClient(
                        baseUrl = state.edrBaseUrl,
                        httpClient = AppServicesContainer.httpClient
                    ),
                    now = Instant.now()
                )
            } else {
                val end = if (playbackLayer == TemporalPlaybackLayer.RADAR_LIVE) {
                    IemRadarTimeline.liveEnd()
                } else {
                    radarHistoryEnd
                }
                val window = if (playbackLayer == TemporalPlaybackLayer.RADAR_LIVE) {
                    Duration.ofHours(2)
                } else {
                    Duration.ofHours(radarHistoryHours.toLong())
                }
                val timestamps = IemRadarTimeline.range(end, window)
                controller.loadTimeline(
                    config = TemporalLayerConfig(
                        layerId = "iem-nexrad-n0q",
                        layerName = "IEM NEXRAD N0Q",
                        tileUrlTemplate = IemRadarWmsUrlBuilder.ENDPOINT,
                        cadence = IemRadarTimeline.CADENCE,
                        maxFrames = 73,
                        opacity = 0.75f,
                        wmsTimeParameter = true
                    ),
                    now = end,
                    observedTimestamps = timestamps
                )
            }
            controller.seekTo(controller.state.value.timestamps.lastIndex)
            awaitCancellation()
        } finally {
            withContext(NonCancellable) {
                controller.close()
            }
            if (temporalPlaybackController === controller) {
                temporalPlaybackController = null
            }
        }
    }

    LaunchedEffect(playbackLayer, temporalPlaybackController) {
        if (playbackLayer != TemporalPlaybackLayer.RADAR_LIVE) return@LaunchedEffect
        val controller = temporalPlaybackController ?: return@LaunchedEffect
        val radarConfig = TemporalLayerConfig(
            layerId = "iem-nexrad-n0q",
            layerName = "IEM NEXRAD N0Q",
            tileUrlTemplate = IemRadarWmsUrlBuilder.ENDPOINT,
            cadence = IemRadarTimeline.CADENCE,
            maxFrames = 73,
            opacity = 0.75f,
            wmsTimeParameter = true
        )
        while (true) {
            delay(5 * 60 * 1_000L)
            controller.refreshTimeline(
                radarConfig,
                IemRadarTimeline.range(IemRadarTimeline.liveEnd(), Duration.ofHours(2))
            )
        }
    }

    LaunchedEffect(
        mapLibreMap,
        cameraFollowMode,
        state.latitude,
        state.longitude,
        state.hasGpsFix,
        state.speedMps,
        state.fusedHeadingDegrees.takeIf { state.speedMps >= HEADING_COURSE_SPEED_MPS }
    ) {
        val map = mapLibreMap ?: return@LaunchedEffect
        if (!state.hasGpsFix || cameraFollowMode == CameraFollowMode.FREE_PAN) return@LaunchedEffect

        val bearing = when (cameraFollowMode) {
            CameraFollowMode.NORTH_UP -> 0f.also { lockedCameraBearing = it }
            CameraFollowMode.HEADING_UP -> {
                if (state.speedMps >= HEADING_COURSE_SPEED_MPS) {
                    lockedCameraBearing = state.fusedHeadingDegrees
                }
                lockedCameraBearing
            }
            CameraFollowMode.FREE_PAN -> return@LaunchedEffect
        }
        val zoom = if (state.speedMps >= HEADING_COURSE_SPEED_MPS) 15.0 else 16.0
        map.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(LatLng(state.latitude, state.longitude))
                    .zoom(zoom)
                    .bearing(bearing.toDouble())
                    .build()
            ),
            CAMERA_ANIMATION_MS
        )
    }

    LaunchedEffect(
        activeStyle,
        state.latitude,
        state.longitude,
        state.fusedHeadingDegrees,
        showRangeRings
    ) {
        val style = activeStyle ?: return@LaunchedEffect
        locationOverlayManager.updateLocationAndRings(
            style = style,
            latitude = state.latitude,
            longitude = state.longitude,
            headingDegrees = state.fusedHeadingDegrees,
            showRings = showRangeRings
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                mapView.apply {
                    getMapAsync { map ->
                        mapLibreMap = map
                        map.cameraPosition = CameraPosition.Builder()
                            .target(LatLng(latestState.value.latitude, latestState.value.longitude))
                            .zoom(10.0)
                            .build()
                        map.addOnMapClickListener { point ->
                            LiveGeoRepository.identifyAt(point.longitude, point.latitude)
                            true
                        }
                        map.addOnCameraMoveStartedListener { reason ->
                            if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE &&
                                latestCameraFollowMode.value != CameraFollowMode.FREE_PAN
                            ) {
                                cameraFollowMode = CameraFollowMode.FREE_PAN
                            }
                        }
                    }
                }
            }
        )

        TemporalDateStampOverlay(
            timestamps = temporalPlaybackState.timestamps,
            currentFrameIndex = temporalPlaybackState.currentFrameIndex,
            bottomOffset = 264.dp,
            onFrameSelected = { temporalPlaybackController?.seekTo(it) }
        )

        Card(
            modifier = Modifier
                .align(Alignment.TopStart)
                .safeDrawingPadding()
                .padding(start = 12.dp, top = 12.dp)
                .widthIn(max = 300.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
            )
        ) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Global playback layer", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { playbackLayer = TemporalPlaybackLayer.RADAR_LIVE }) {
                        Text(if (playbackLayer == TemporalPlaybackLayer.RADAR_LIVE) "â€¢ Live radar" else "Live radar")
                    }
                    TextButton(onClick = { playbackLayer = TemporalPlaybackLayer.OBSERVATIONS }) {
                        Text(if (playbackLayer == TemporalPlaybackLayer.OBSERVATIONS) "â€¢ Data" else "Data")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        playbackLayer = TemporalPlaybackLayer.RADAR_HISTORICAL
                        showRadarDateTimePicker(context, radarHistoryEnd) { radarHistoryEnd = it }
                    }) {
                        Text(if (playbackLayer == TemporalPlaybackLayer.RADAR_HISTORICAL) "â€¢ Archive" else "Archive")
                    }
                    if (playbackLayer == TemporalPlaybackLayer.RADAR_HISTORICAL) {
                        TextButton(onClick = {
                            radarHistoryHours = when (radarHistoryHours) { 1 -> 3; 3 -> 6; else -> 1 }
                        }) { Text("${radarHistoryHours}h window") }
                    }
                }
                if (playbackLayer != TemporalPlaybackLayer.OBSERVATIONS) {
                    Text(
                        "NOAA / Iowa Environmental Mesonet",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        state.lastIdentifyCoverage?.toLegendReading()?.let { reading ->
            LegendThresholdStatus(
                layerName = reading.parameterId,
                minimum = reading.minimum,
                maximum = reading.maximum,
                sourceUnit = reading.unit,
                displayUnit = reading.unit,
                currentValue = reading.currentValue,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .safeDrawingPadding()
                    .padding(12.dp)
                    .widthIn(max = 280.dp)
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .safeDrawingPadding()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.End
        ) {
            if (cameraFollowMode == CameraFollowMode.FREE_PAN) {
                Button(onClick = { cameraFollowMode = CameraFollowMode.HEADING_UP }) {
                    Text("Recenter")
                }
            }
            Button(
                onClick = {
                    cameraFollowMode = when (cameraFollowMode) {
                        CameraFollowMode.HEADING_UP -> CameraFollowMode.NORTH_UP
                        CameraFollowMode.NORTH_UP, CameraFollowMode.FREE_PAN ->
                            CameraFollowMode.HEADING_UP
                    }
                }
            ) {
                Text(if (cameraFollowMode == CameraFollowMode.NORTH_UP) "Heading Up" else "North Up")
            }
            Button(
                onClick = {
                    if (temporalPlaybackState.isPlaying) {
                        temporalPlaybackController?.pause()
                    } else {
                        temporalPlaybackController?.play()
                    }
                },
                enabled = temporalPlaybackState.timestamps.isNotEmpty()
            ) {
                Text(if (temporalPlaybackState.isPlaying) "Pause" else "Play")
            }
            Button(
                onClick = {
                    val speeds = PlaybackSpeed.values()
                    val nextIndex = (temporalPlaybackState.playbackSpeed.ordinal + 1) % speeds.size
                    temporalPlaybackController?.setPlaybackSpeed(speeds[nextIndex])
                },
                enabled = temporalPlaybackState.timestamps.isNotEmpty()
            ) {
                Text("${temporalPlaybackState.playbackSpeed.multiplier.toInt()}x")
            }
        }

        Card(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .safeDrawingPadding()
                .padding(12.dp)
                .fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
            )
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "GPS: %.5f, %.5f (%.0fÂ°)".format(
                        state.latitude,
                        state.longitude,
                        state.fusedHeadingDegrees
                    ),
                    style = MaterialTheme.typography.labelMedium
                )
                Text(
                    text = state.lastIdentifySummary,
                    style = MaterialTheme.typography.bodyMedium
                )
                val cacheHits = cacheStats.values.sumOf { it.sessionHits }
                val cacheRequests = cacheStats.values.sumOf {
                    it.sessionHits + it.sessionNetworkFetches
                }
                Text(
                    text = "Network: ${networkStats.transport.name.lowercase()} " +
                        "Â· ${if (networkStats.isMetered) "metered" else "unmetered"} " +
                        "Â· ${networkStats.lastLatencyMs} ms " +
                        "Â· Cache: $cacheHits/$cacheRequests hits",
                    style = MaterialTheme.typography.labelSmall
                )
                if (temporalPlaybackState.isBuffering) {
                    Text(
                        text = "Playback buffering: ${temporalPlaybackState.framesLoaded}/" +
                            temporalPlaybackState.totalFrames,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Button(onClick = { showRangeRings = !showRangeRings }) {
                        Text(if (showRangeRings) "Hide Rings" else "Show Rings")
                    }
                    Button(onClick = { LiveGeoRepository.identifyCurrentPosition() }) {
                        Text("Identify GPS Point")
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    TextButton(onClick = { showOfflineMaps = true }) {
                        Text("Offline")
                    }
                    TextButton(onClick = { showNetworkDiagnostics = true }) {
                        Text("Network")
                    }
                    TextButton(onClick = { showOgcLayerManager = true }) {
                        Text("OGC Layers")
                    }
                }
            }
        }

        if (showOfflineMaps) {
            OfflineMapsSheet(
                manager = AppServicesContainer.offlineCacheManager,
                onDismissRequest = { showOfflineMaps = false },
                requestForRegion = { name ->
                    val map = mapLibreMap
                    if (map == null) {
                        null
                    } else {
                        val currentState = latestState.value
                        createCurrentViewportOfflineRequest(
                            name = name,
                            map = map,
                            styleUrl = if (isDarkTheme) DARK_STYLE_URI else LIGHT_STYLE_URI,
                            cacheableLayers = listOf(
                                MapLayerConfig(
                                    id = "geoauto-baseline-observations",
                                    name = "Observations",
                                    urlTemplate = currentState.ogcTileTemplateUrl,
                                    type = MapLayerType.RASTER,
                                    cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
                                    minZoom = 0.0,
                                    maxZoom = 18.0,
                                    opacity = 0.65f
                                )
                            ) + currentState.ogcLayers.filter {
                                it.enabled && it.cachePolicy == CachePolicy.OFFLINE_CACHEABLE
                            }
                        )
                    }
                }
            )
        }

        if (showNetworkDiagnostics) {
            NetworkCacheDiagnosticsSheet(
                networkStats = networkStats,
                layerCacheStats = cacheStats,
                onClearLayerCache = AppServicesContainer.cacheStats::clearLayerCache,
                onResetSessionCounters = {
                    AppServicesContainer.cacheStats.resetSessionCounters()
                },
                onResetNetworkStats = AppServicesContainer.networkMonitor::resetSessionStats,
                onDismiss = { showNetworkDiagnostics = false },
                driveTrackState = driveTrackState,
                onToggleDriveTrackLogging = AppServicesContainer.driveTrackLogging::setEnabled,
                onDeleteDriveTracks = AppServicesContainer.driveTrackLogging::deleteAllTracks
            )
        }

        if (showOgcLayerManager) {
            OgcLayerManagerSheet(
                initialEndpoint = state.ogcBaseUrl,
                initialLayers = state.ogcLayers,
                credentialProvider = AppServicesContainer.credentialProvider,
                discoveryClientFactory = { endpoint ->
                    OgcEndpointDiscoveryClient(
                        httpClient = AppServicesContainer.httpClient,
                        baseUrl = endpoint,
                        credentialProvider = AppServicesContainer.credentialProvider
                    )
                },
                onApply = { endpoint, layers ->
                    withContext(Dispatchers.IO) {
                        ogcConfigurationStore.save(OgcMapConfiguration(endpoint, layers))
                    }
                    LiveGeoRepository.configureOgcLayers(endpoint, layers)
                },
                freshnessClient = satcorpsFreshnessClient,
                catalogRepository = AppServicesContainer.catalogRepository,
                onDismiss = { showOgcLayerManager = false }
            )
        }
    }
}

private fun installMapOverlays(
    style: Style,
    state: LiveGeoState,
    showRangeRings: Boolean,
    overlayManager: LocationAndRangeOverlayManager
) {
    if (style.getSource("ogc-tiles-src") == null) {
        val tileSet = TileSet("2.2.0", state.ogcTileTemplateUrl).apply {
            minZoom = 0f
            maxZoom = 18f
        }
        style.addSource(RasterSource("ogc-tiles-src", tileSet, 256))
        style.addLayer(
            RasterLayer("ogc-tiles-layer", "ogc-tiles-src").apply {
                setProperties(PropertyFactory.rasterOpacity(0.65f))
            }
        )
    }
    overlayManager.installLayers(style)
    overlayManager.updateLocationAndRings(
        style,
        state.latitude,
        state.longitude,
        state.fusedHeadingDegrees,
        showRangeRings
    )
}

private class StyleTemporalLayerPort(
    private val style: Style
) : MapLibreTemporalLayerPort {
    override fun addRasterFrame(spec: TemporalRasterFrameSpec) {
        if (style.getSource(spec.sourceId) != null) return
        val tileSet = TileSet("2.2.0", spec.tileUrlTemplate).apply {
            minZoom = 0f
            maxZoom = 18f
        }
        style.addSource(RasterSource(spec.sourceId, tileSet, spec.tileSize))
        val layer = RasterLayer(spec.rasterLayerId, spec.sourceId).apply {
            setProperties(PropertyFactory.rasterOpacity(0f))
        }
        val firstSymbolLayer = style.layers.firstOrNull { it is SymbolLayer }
        if (firstSymbolLayer != null) {
            style.addLayerBelow(layer, firstSymbolLayer.id)
        } else if (style.getLayer("geoauto-range-rings-line") != null) {
            style.addLayerBelow(layer, "geoauto-range-rings-line")
        } else {
            style.addLayer(layer)
        }
    }

    override fun setRasterOpacity(rasterLayerId: String, opacity: Float) {
        style.getLayer(rasterLayerId)?.setProperties(
            PropertyFactory.rasterOpacity(opacity.coerceIn(0f, 1f))
        )
    }

    override fun removeRasterFrame(sourceId: String, rasterLayerId: String) {
        runCatching { style.removeLayer(rasterLayerId) }
        runCatching { style.removeSource(sourceId) }
    }
}

private fun showRadarDateTimePicker(
    context: android.content.Context,
    initial: Instant,
    onSelected: (Instant) -> Unit
) {
    val utc = LocalDateTime.ofInstant(initial, ZoneOffset.UTC)
    DatePickerDialog(
        context,
        { _, year, month, day ->
            TimePickerDialog(
                context,
                { _, hour, minute ->
                    val selected = LocalDateTime.of(year, month + 1, day, hour, minute)
                        .withMinute((minute / 5) * 5)
                        .withSecond(0)
                        .withNano(0)
                        .toInstant(ZoneOffset.UTC)
                    onSelected(selected)
                },
                utc.hour,
                utc.minute,
                true
            ).show()
        },
        utc.year,
        utc.monthValue - 1,
        utc.dayOfMonth
    ).apply {
        datePicker.minDate = IemRadarTimeline.ARCHIVE_START.toEpochMilli()
        datePicker.maxDate = System.currentTimeMillis()
    }.show()
}

private const val HEADING_COURSE_SPEED_MPS = 2.0f
private const val CAMERA_ANIMATION_MS = 700
private const val LIGHT_STYLE_URI = "https://tiles.openfreemap.org/styles/bright"
private const val DARK_STYLE_URI = "https://tiles.openfreemap.org/styles/dark"

private data class LegendReading(
    val parameterId: String,
    val minimum: Double,
    val maximum: Double,
    val currentValue: Double,
    val unit: PhysicalUnit
)

private fun CoverageJson.toLegendReading(): LegendReading? {
    for ((parameterId, range) in ranges) {
        val numericValues = range.values.mapNotNull {
            (it as? CoverageValue.NumberValue)?.value
        }.filter { it.isFinite() }
        val unitSymbol = parameters[parameterId]?.let { it.unitSymbol ?: it.unitLabel }
            ?: continue
        val unit = when (unitSymbol.trim().lowercase(Locale.ROOT)) {
            "m/s", "m s-1", "m.s-1" -> PhysicalUnit.METERS_PER_SECOND
            "km/h", "km h-1", "kmh" -> PhysicalUnit.KILOMETERS_PER_HOUR
            "mph", "mi/h" -> PhysicalUnit.MILES_PER_HOUR
            "k", "kelvin" -> PhysicalUnit.KELVIN
            "c", "Â°c", "degc", "celsius", "degree_celsius" -> PhysicalUnit.CELSIUS
            "f", "Â°f", "degf", "fahrenheit" -> PhysicalUnit.FAHRENHEIT
            else -> continue
        }
        if (numericValues.size < 2) continue
        return LegendReading(
            parameterId = parameterId,
            minimum = numericValues.minOrNull() ?: continue,
            maximum = numericValues.maxOrNull() ?: continue,
            currentValue = numericValues.last(),
            unit = unit
        )
    }
    return null
}

private suspend fun createCurrentViewportOfflineRequest(
    name: String,
    map: MapLibreMap,
    styleUrl: String,
    cacheableLayers: List<MapLayerConfig>
): OfflineRegionRequest {
    val bounds = map.projection.visibleRegion.latLngBounds
    val styleJson = withContext(Dispatchers.IO) {
        AppServicesContainer.httpClient.newCall(
            Request.Builder().url(styleUrl).header("Accept", "application/json").build()
        ).execute().use { response ->
            check(response.isSuccessful) {
                "Could not load map style for offline download: HTTP ${response.code}"
            }
            response.body?.string() ?: error("Map style response was empty.")
        }
    }

    return OfflineRegionRequest(
        name = name,
        bounds = OfflineBounds(
            south = bounds.latitudeSouth,
            west = bounds.longitudeWest,
            north = bounds.latitudeNorth,
            east = bounds.longitudeEast
        ),
        baseStyleJson = styleJson,
        baseStyleUrl = styleUrl,
        cacheableLayers = cacheableLayers.filter {
            it.enabled && it.cachePolicy == CachePolicy.OFFLINE_CACHEABLE
        }
    )
}
