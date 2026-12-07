package com.geoauto.app.ui

import android.Manifest
import android.app.Activity
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.appwidget.AppWidgetManager
import android.content.ComponentCallbacks2
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.R
import com.geoauto.app.config.OgcMapConfiguration
import com.geoauto.app.config.OgcMapConfigurationStore
import com.geoauto.app.config.PhysicalUnit
import com.geoauto.app.config.PortableConfig
import com.geoauto.app.data.CoverageJson
import com.geoauto.app.data.CoverageValue
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.data.LiveGeoState
import com.geoauto.app.data.network.OgcEndpointDiscoveryClient
import com.geoauto.app.data.network.SatcorpsDataFreshnessClient
import com.geoauto.app.location.LocationForegroundService
import com.geoauto.app.map.ConusCoverageGuard
import com.geoauto.app.map.LocationAndRangeOverlayManager
import com.geoauto.app.map.OgcLayerStyleController
import com.geoauto.app.map.RadarColorMode
import com.geoauto.app.map.RadarColorPalette
import com.geoauto.app.map.RadarColorPaletteRepository
import com.geoauto.app.widget.GeoMapAppWidgetReceiver
import com.geoauto.app.networking.LayerCacheStats
import com.geoauto.app.networking.NetworkCacheDiagnosticsSheet
import com.geoauto.app.networking.NetworkStats
import com.geoauto.app.networking.NetworkTransport
import com.geoauto.app.networking.SharedOkHttpFactory
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType
import com.geoauto.app.offline.OfflineBounds
import com.geoauto.app.offline.OfflineMapsSheet
import com.geoauto.app.offline.OfflineRegionRequest
import com.geoauto.app.temporal.IemRadarTimeline
import com.geoauto.app.temporal.IemRadarWmsUrlBuilder
import com.geoauto.app.temporal.MapLibreTemporalLayerPort
import com.geoauto.app.temporal.OkHttpTemporalFramePreloader
import com.geoauto.app.temporal.PlaybackSpeed
import com.geoauto.app.temporal.PlaybackState
import com.geoauto.app.temporal.TemporalCollectionExtentClient
import com.geoauto.app.temporal.TemporalLayerConfig
import com.geoauto.app.temporal.TemporalPlaybackController
import com.geoauto.app.temporal.TemporalRasterFrameSpec
import com.geoauto.app.ui.components.GeoSweepEmblem
import com.geoauto.app.ui.components.HudGlassCard
import com.geoauto.app.ui.components.HudStatusPill
import com.geoauto.app.ui.theme.GeoSweepIcons
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.TelemetryNumericStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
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
import java.net.URI
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var mapView: MapView? = null
    private var widgetLaunchTarget by mutableStateOf<WidgetLaunchTarget?>(null)
    private var deepLinkTarget by mutableStateOf<DeepLinkTarget?>(null)
    private var autoSetupHandoffNonce by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        MapLibre.getInstance(this)
        handleIncomingIntent(intent)

        setContent {
            GeoSweepTheme {
                var safeMode by remember {
                    mutableStateOf(com.geoauto.app.diagnostics.BootHealth.safeMode)
                }
                if (safeMode) {
                    SafeModeRecoveryScreen(
                        onClearVolatileCache = {
                            // Live HTTP cache only; offline map regions are not touched.
                            runCatching { com.geoauto.app.networking.SharedOkHttpFactory.sharedCache(this@MainActivity).evictAll() }
                        },
                        onResetToDefaultCatalog = {
                            kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch {
                                runCatching { OgcMapConfigurationStore(this@MainActivity).clear() }
                            }
                        },
                        onCopySanitizedDiagnostics = {
                            val text = AppServicesContainer.diagnosticsLogger.recentEvents()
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
                    LaunchedEffect(Unit) {
                        // A stable run counts as healthy and clears the crash-loop counter.
                        delay(5_000)
                        com.geoauto.app.diagnostics.BootHealth.markHealthy()
                    }
                    Surface(modifier = Modifier.fillMaxSize()) {
                        GeoMapPhoneScreen(
                            savedInstanceState = savedInstanceState,
                            widgetTargetLat = widgetLaunchTarget?.latitude,
                            widgetTargetLon = widgetLaunchTarget?.longitude,
                            widgetTargetZoom = widgetLaunchTarget?.zoom,
                            deepLinkTarget = deepLinkTarget,
                            autoSetupHandoffNonce = autoSetupHandoffNonce,
                            onMapViewCreated = { mapView = it },
                            onMapViewDisposed = { if (mapView === it) mapView = null }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        widgetLaunchTarget = extractWidgetTarget(intent)
        deepLinkTarget = DeepLinkParser.parse(intent?.dataString)
        if (intent?.getBooleanExtra(GeoSweepFtueGate.EXTRA_AUTO_SETUP_HANDOFF, false) == true) {
            autoSetupHandoffNonce += 1
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        mapView?.onSaveInstanceState(outState)
        super.onSaveInstanceState(outState)
    }
}

private data class WidgetLaunchTarget(
    val latitude: Double,
    val longitude: Double,
    val zoom: Double
)

private fun extractWidgetTarget(intent: Intent?): WidgetLaunchTarget? {
    val lat = intent?.getDoubleExtra("lat", Double.NaN) ?: Double.NaN
    val lon = intent?.getDoubleExtra("lon", Double.NaN) ?: Double.NaN
    if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) {
        return null
    }
    val zoom = intent?.getDoubleExtra("zoom", Double.NaN)
        ?.takeIf { it.isFinite() && it in 0.0..22.0 }
        ?: 10.0
    return WidgetLaunchTarget(latitude = lat, longitude = lon, zoom = zoom)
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
    widgetTargetLat: Double? = null,
    widgetTargetLon: Double? = null,
    widgetTargetZoom: Double? = null,
    deepLinkTarget: DeepLinkTarget? = null,
    autoSetupHandoffNonce: Int = 0,
    onMapViewCreated: (MapView) -> Unit = {},
    onMapViewDisposed: (MapView) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val compositionScope = rememberCoroutineScope()
    val mainViewModel: MainViewModel = viewModel()
    val savedCameraLat by mainViewModel.cameraLat.collectAsState()
    val savedCameraLon by mainViewModel.cameraLon.collectAsState()
    val savedCameraZoom by mainViewModel.cameraZoom.collectAsState()
    val savedFollowModeName by mainViewModel.followMode.collectAsState()
    val savedTimestampIso by mainViewModel.selectedTimestampIso.collectAsState()
    val keepScreenOn by mainViewModel.keepScreenOn.collectAsState()
    val state by LiveGeoRepository.state.collectAsState()
    val ogcConfigurationStore = remember(context) { OgcMapConfigurationStore(context) }
    val ftueGate = remember(context) { GeoSweepFtueGate(context) }
    val ftueState by ftueGate.state.collectAsState()
    val radarPaletteRepo = remember(context) { RadarColorPaletteRepository(context) }
    var radarColorMode by remember(radarPaletteRepo) { mutableStateOf(radarPaletteRepo.loadMode()) }
    val snackbarHostState = remember { SnackbarHostState() }
    val networkStats by AppServicesContainer.networkMonitor.state.collectAsState()
    val cacheStats by AppServicesContainer.cacheStats.state.collectAsState()
    val driveTrackState by AppServicesContainer.driveTrackLogging.state.collectAsState()
    val satcorpsFreshnessClient = remember {
        SatcorpsDataFreshnessClient(httpClient = AppServicesContainer.httpClient)
    }
    val isDarkTheme = isSystemInDarkTheme()
    val latestState = rememberUpdatedState(state)
    val latestFtueState = rememberUpdatedState(ftueState)

    DisposableEffect(keepScreenOn, context) {
        val window = (context as? Activity)?.window
        if (keepScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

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
    val hasWidgetTarget = widgetTargetLat != null && widgetTargetLon != null
    val hasDeepLinkCoords = deepLinkTarget?.latitude != null && deepLinkTarget.longitude != null
    var cameraFollowMode by remember {
        mutableStateOf(
            if (hasWidgetTarget || hasDeepLinkCoords) {
                CameraFollowMode.FREE_PAN
            } else {
                runCatching { CameraFollowMode.valueOf(savedFollowModeName) }
                    .getOrDefault(CameraFollowMode.HEADING_UP)
            }
        )
    }
    var showRangeRings by remember { mutableStateOf(true) }
    var highContrastRings by remember { mutableStateOf(false) }
    var isForegroundTracking by remember { mutableStateOf(false) }
    var showOfflineMaps by remember { mutableStateOf(false) }
    var showNetworkDiagnostics by remember { mutableStateOf(false) }
    var showOgcLayerManager by remember { mutableStateOf(false) }
    var showAboutSheet by remember { mutableStateOf(false) }
    var playbackLayer by remember { mutableStateOf(TemporalPlaybackLayer.RADAR_LIVE) }
    var radarHistoryEnd by remember { mutableStateOf(IemRadarTimeline.liveEnd()) }
    var radarHistoryHours by remember { mutableStateOf(1) }
    var lockedCameraBearing by remember { mutableFloatStateOf(0f) }
    var hasStartedRadarPlayback by remember { mutableStateOf(false) }
    var updateAvailableBanner by remember { mutableStateOf(false) }
    var mapTileErrorBanner by remember { mutableStateOf<String?>(null) }
    var playbackRetryNonce by remember { mutableIntStateOf(0) }
    val latestShowRangeRings = rememberUpdatedState(showRangeRings)
    val latestHighContrastRings = rememberUpdatedState(highContrastRings)
    val latestCameraFollowMode = rememberUpdatedState(cameraFollowMode)
    val latestWidgetTarget = rememberUpdatedState(
        if (widgetTargetLat != null && widgetTargetLon != null) {
            WidgetLaunchTarget(widgetTargetLat, widgetTargetLon, widgetTargetZoom ?: 10.0)
        } else {
            null
        }
    )
    val latestDeepLinkTarget = rememberUpdatedState(deepLinkTarget)
    val temporalStateFlow = remember(temporalPlaybackController) {
        temporalPlaybackController?.state ?: MutableStateFlow(PlaybackState())
    }
    val temporalPlaybackState by temporalStateFlow.collectAsState()
    val temporalTileErrorFlow = remember(temporalPlaybackController) {
        temporalPlaybackController?.tileErrorMessage ?: MutableStateFlow<String?>(null)
    }
    val temporalTileError by temporalTileErrorFlow.collectAsState()

    LaunchedEffect(Unit) {
        val catalogResult = withContext(Dispatchers.IO) {
            runCatching { AppServicesContainer.catalogRepository.resolveCatalog() }.getOrNull()
        }
        if (catalogResult?.updateRequired == true) {
            updateAvailableBanner = true
        }
    }

    DisposableEffect(context) {
        val appContext = context.applicationContext
        val trimCallbacks = object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) {
                if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                    level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
                ) {
                    compositionScope.launch {
                        temporalPlaybackController?.onMemoryOrThermalPressure(severe = true)
                    }
                }
            }

            override fun onConfigurationChanged(newConfig: Configuration) = Unit

            @Deprecated("Deprecated in Java")
            override fun onLowMemory() {
                compositionScope.launch {
                    temporalPlaybackController?.onMemoryOrThermalPressure(severe = true)
                }
            }
        }
        appContext.registerComponentCallbacks(trimCallbacks)
        onDispose {
            appContext.unregisterComponentCallbacks(trimCallbacks)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        val activity = context as? Activity
        val shouldShowRationale = activity?.let {
            ActivityCompat.shouldShowRequestPermissionRationale(
                it,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) || ActivityCompat.shouldShowRequestPermissionRationale(
                it,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        } ?: false
        ftueGate.onLocationPermissionResult(
            granted = granted,
            shouldShowRequestRationale = shouldShowRationale
        )
        if (granted) {
            LiveGeoRepository.acquireLocationUpdates(context, context)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        if (hasLocationPermission(context)) {
            LocationForegroundService.start(context)
            isForegroundTracking = true
        }
    }

    LaunchedEffect(cameraFollowMode) {
        mainViewModel.updateFollowMode(cameraFollowMode.name)
    }

    LaunchedEffect(autoSetupHandoffNonce) {
        val hasPerm = hasLocationPermission(context)
        if (autoSetupHandoffNonce > 0) {
            ftueGate.onAutoSetupHandoff(hasLocationPermission = hasPerm)
        } else {
            ftueGate.syncInitialState(hasLocationPermission = hasPerm, autoSetupHandoff = false)
        }
    }

    LaunchedEffect(ftueState.locationPermissionRequestNonce) {
        if (ftueState.locationPermissionRequestNonce > 0) {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    LaunchedEffect(ftueState.notificationPermissionRequestNonce) {
        if (ftueState.notificationPermissionRequestNonce > 0 &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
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
            if (hasLocationPermission(context) && latestFtueState.value.hasAcceptedSafetyNotice) {
                LiveGeoRepository.acquireLocationUpdates(context, ownerToken)
            }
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
            if (AppServicesContainer.renderSurfaceArbiter.isCarSurfaceActive.value) {
                compositionScope.launch {
                    temporalPlaybackController?.onMemoryOrThermalPressure(severe = true)
                }
                temporalPlaybackController?.pause()
            }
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
                style = style,
                state = latestState.value,
                showRangeRings = latestShowRangeRings.value,
                highContrastRings = latestHighContrastRings.value,
                overlayManager = locationOverlayManager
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
        playbackLayer, radarHistoryEnd, radarHistoryHours, playbackRetryNonce
    ) {
        val style = activeStyle ?: return@LaunchedEffect
        val controller = TemporalPlaybackController(
            scope = compositionScope,
            layerPort = StyleTemporalLayerPort(style, radarColorMode),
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
            val loadedTimestamps = controller.state.value.timestamps
            val restoredIndex = savedTimestampIso?.let { iso ->
                loadedTimestamps.indexOfFirst { it.toString() == iso }.takeIf { it >= 0 }
            }
            controller.seekTo(restoredIndex ?: loadedTimestamps.lastIndex)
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

    LaunchedEffect(temporalPlaybackState.currentFrameIndex, temporalPlaybackState.timestamps) {
        val currentIso = temporalPlaybackState.currentTimestamp?.toString()
        if (currentIso != null) {
            mainViewModel.updateSelectedTimestampIso(currentIso)
        }
    }

    LaunchedEffect(activeStyle, radarColorMode, temporalPlaybackState.timestamps) {
        val style = activeStyle ?: return@LaunchedEffect
        style.layers.forEach { layer ->
            if (layer is RasterLayer && layer.id.contains("iem-nexrad-n0q")) {
                RadarColorPalette.applyTo(layer, radarColorMode)
            }
        }
    }

    LaunchedEffect(temporalPlaybackState.isPlaying, playbackLayer) {
        if (temporalPlaybackState.isPlaying && playbackLayer != TemporalPlaybackLayer.OBSERVATIONS) {
            hasStartedRadarPlayback = true
        }
    }

    LaunchedEffect(hasStartedRadarPlayback) {
        if (!hasStartedRadarPlayback || ftueGate.hasPromptedWidgetPin()) return@LaunchedEffect
        val appWidgetManager = AppWidgetManager.getInstance(context)
        if (!appWidgetManager.isRequestPinAppWidgetSupported) return@LaunchedEffect
        ftueGate.markWidgetPinPrompted()
        val timeoutMs = recommendedHudTimeoutMillis(context, 8_000L)
        val dismissJob = compositionScope.launch {
            delay(timeoutMs)
            snackbarHostState.currentSnackbarData?.dismiss()
        }
        val result = try {
            snackbarHostState.showSnackbar(
                message = "Pin the GeoSweep Live Map widget to your home screen?",
                actionLabel = "Pin Widget",
                duration = SnackbarDuration.Indefinite
            )
        } finally {
            dismissJob.cancel()
        }
        if (result == SnackbarResult.ActionPerformed) {
            appWidgetManager.requestPinAppWidget(
                ComponentName(context, GeoMapAppWidgetReceiver::class.java),
                null,
                null
            )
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

    LaunchedEffect(mapLibreMap, widgetTargetLat, widgetTargetLon, widgetTargetZoom) {
        val map = mapLibreMap ?: return@LaunchedEffect
        val targetLat = widgetTargetLat ?: return@LaunchedEffect
        val targetLon = widgetTargetLon ?: return@LaunchedEffect
        cameraFollowMode = CameraFollowMode.FREE_PAN
        map.moveCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(LatLng(targetLat, targetLon))
                    .zoom(widgetTargetZoom ?: 10.0)
                    .build()
            )
        )
    }

    LaunchedEffect(mapLibreMap, deepLinkTarget) {
        val target = deepLinkTarget ?: return@LaunchedEffect
        target.radarColorMode?.let { mode ->
            radarColorMode = mode
            radarPaletteRepo.saveMode(mode)
        }
        when (target.playbackMode) {
            "observations" -> playbackLayer = TemporalPlaybackLayer.OBSERVATIONS
            "radar_historical" -> playbackLayer = TemporalPlaybackLayer.RADAR_HISTORICAL
            "radar_live" -> playbackLayer = TemporalPlaybackLayer.RADAR_LIVE
        }
        if (target.presetId == "iem-nexrad-n0q") {
            playbackLayer = TemporalPlaybackLayer.RADAR_LIVE
        }
        target.ogcEndpoint?.let { endpoint ->
            LiveGeoRepository.configureOgcLayers(endpoint, latestState.value.ogcLayers)
        }
        val map = mapLibreMap ?: return@LaunchedEffect
        val lat = target.latitude ?: return@LaunchedEffect
        val lon = target.longitude ?: return@LaunchedEffect
        cameraFollowMode = CameraFollowMode.FREE_PAN
        map.moveCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(LatLng(lat, lon))
                    .zoom(target.zoom ?: 10.0)
                    .build()
            )
        )
    }

    BackHandler(
        enabled = showOfflineMaps || showNetworkDiagnostics || showOgcLayerManager ||
            showAboutSheet || temporalPlaybackState.isPlaying
    ) {
        when {
            showOfflineMaps -> showOfflineMaps = false
            showNetworkDiagnostics -> showNetworkDiagnostics = false
            showOgcLayerManager -> showOgcLayerManager = false
            showAboutSheet -> showAboutSheet = false
            temporalPlaybackState.isPlaying -> temporalPlaybackController?.pause()
        }
    }

    LaunchedEffect(
        activeStyle,
        state.latitude,
        state.longitude,
        state.fusedHeadingDegrees,
        showRangeRings,
        highContrastRings
    ) {
        val style = activeStyle ?: return@LaunchedEffect
        locationOverlayManager.updateLocationAndRings(
            style = style,
            latitude = state.latitude,
            longitude = state.longitude,
            headingDegrees = state.fusedHeadingDegrees,
            showRings = showRangeRings,
            highContrastRings = highContrastRings
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                mapView.apply {
                    addOnDidFailLoadingMapListener { error ->
                        mapTileErrorBanner = error.ifBlank { "Map tile load degraded" }
                    }
                    getMapAsync { map ->
                        mapLibreMap = map
                        val initialWidget = latestWidgetTarget.value
                        val initialDeepLink = latestDeepLinkTarget.value
                        val initLat = initialWidget?.latitude
                            ?: initialDeepLink?.latitude
                            ?: savedCameraLat
                            ?: latestState.value.latitude
                        val initLon = initialWidget?.longitude
                            ?: initialDeepLink?.longitude
                            ?: savedCameraLon
                            ?: latestState.value.longitude
                        val initZoom = initialWidget?.zoom
                            ?: initialDeepLink?.zoom
                            ?: savedCameraZoom
                            ?: 10.0
                        map.cameraPosition = CameraPosition.Builder()
                            .target(LatLng(initLat, initLon))
                            .zoom(initZoom)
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
                        map.addOnCameraIdleListener {
                            val pos = map.cameraPosition
                            pos.target?.let { target ->
                                mainViewModel.updateCamera(target.latitude, target.longitude, pos.zoom)
                            }
                        }
                    }
                }
            }
        )

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .safeDrawingPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .widthIn(max = 310.dp)
                    .padding(end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TopBrandPlaybackCard(
                    networkStats = networkStats,
                    playbackLayer = playbackLayer,
                    radarHistoryHours = radarHistoryHours,
                    radarColorMode = radarColorMode,
                    onSelectPlaybackLayer = { selected ->
                        playbackLayer = selected
                        if (selected == TemporalPlaybackLayer.RADAR_HISTORICAL) {
                            showRadarDateTimePicker(context, radarHistoryEnd) { radarHistoryEnd = it }
                        }
                    },
                    onCycleHistoryHours = {
                        radarHistoryHours = when (radarHistoryHours) {
                            1 -> 3
                            3 -> 6
                            else -> 1
                        }
                    },
                    onOpenAbout = { showAboutSheet = true }
                )

                if (updateAvailableBanner) {
                    HudGlassCard(modifier = Modifier.widthIn(max = 310.dp)) {
                        Text(
                            text = "Update Available: catalog requires a newer GeoSweep release.",
                            style = MaterialTheme.typography.labelMedium,
                            color = GeoSweepTheme.extendedColors.staleAmber
                        )
                    }
                }

                if (playbackLayer != TemporalPlaybackLayer.OBSERVATIONS &&
                    !ConusCoverageGuard.isInsideConus(
                        savedCameraLat ?: state.latitude,
                        savedCameraLon ?: state.longitude
                    )
                ) {
                    HudGlassCard(modifier = Modifier.widthIn(max = 310.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "US NEXRAD outside current viewport.",
                                style = MaterialTheme.typography.labelMedium,
                                color = GeoSweepTheme.extendedColors.staleAmber,
                                modifier = Modifier.weight(1f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            AssistChip(
                                onClick = { playbackLayer = TemporalPlaybackLayer.OBSERVATIONS },
                                label = { Text("Global Layer", maxLines = 1) },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            )
                        }
                    }
                }

                val activeTileError = temporalTileError ?: mapTileErrorBanner
                if (activeTileError != null) {
                    HudGlassCard(modifier = Modifier.widthIn(max = 310.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = activeTileError,
                                style = MaterialTheme.typography.labelSmall,
                                color = GeoSweepTheme.extendedColors.errorRed,
                                modifier = Modifier.weight(1f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            TextButton(
                                onClick = {
                                    temporalPlaybackController?.clearTileError()
                                    mapTileErrorBanner = null
                                    playbackRetryNonce += 1
                                },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            ) {
                                Text("Retry")
                            }
                            TextButton(
                                onClick = {
                                    temporalPlaybackController?.clearTileError()
                                    mapTileErrorBanner = null
                                },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            ) {
                                Text("Dismiss")
                            }
                        }
                    }
                }

                if (ftueState.showGpsOffBanner) {
                    GpsOffHudBanner(
                        openSettings = ftueState.openAppSettingsForLocation,
                        onActionClick = {
                            if (ftueState.openAppSettingsForLocation) {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.fromParts("package", context.packageName, null)
                                    )
                                )
                            } else {
                                ftueGate.onEnableGpsTapped(hasLocationPermission(context))
                            }
                        }
                    )
                }

                state.lastIdentifyCoverage?.toLegendReading()?.let { reading ->
                    LegendThresholdStatus(
                        layerName = reading.parameterId,
                        minimum = reading.minimum,
                        maximum = reading.maximum,
                        sourceUnit = reading.unit,
                        displayUnit = reading.unit,
                        currentValue = reading.currentValue,
                        modifier = Modifier.widthIn(max = 280.dp)
                    )
                }
            }

            MapControlDock(
                cameraFollowMode = cameraFollowMode,
                showRangeRings = showRangeRings,
                highContrastRings = highContrastRings,
                keepScreenOn = keepScreenOn,
                isForegroundTracking = isForegroundTracking,
                temporalPlaybackState = temporalPlaybackState,
                onRecenter = { cameraFollowMode = CameraFollowMode.HEADING_UP },
                onToggleOrientation = {
                    cameraFollowMode = when (cameraFollowMode) {
                        CameraFollowMode.HEADING_UP -> CameraFollowMode.NORTH_UP
                        CameraFollowMode.NORTH_UP, CameraFollowMode.FREE_PAN ->
                            CameraFollowMode.HEADING_UP
                    }
                },
                onToggleHighContrastRings = { highContrastRings = !highContrastRings },
                onToggleKeepScreenOn = { mainViewModel.setKeepScreenOn(!keepScreenOn) },
                onToggleForegroundTracking = {
                    if (isForegroundTracking) {
                        LocationForegroundService.stop(context)
                        isForegroundTracking = false
                    } else if (!hasLocationPermission(context)) {
                        ftueGate.onEnableGpsTapped(false)
                    } else {
                        val needsNotifications = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) != PackageManager.PERMISSION_GRANTED
                        if (ftueGate.onStartForegroundTrackingRequested(needsNotifications)) {
                            LocationForegroundService.start(context)
                            isForegroundTracking = true
                        }
                    }
                },
                onTogglePlayPause = {
                    if (temporalPlaybackState.isPlaying) {
                        temporalPlaybackController?.pause()
                    } else {
                        temporalPlaybackController?.play()
                    }
                },
                onCycleSpeed = {
                    val speeds = PlaybackSpeed.values()
                    val nextIndex = (temporalPlaybackState.playbackSpeed.ordinal + 1) % speeds.size
                    temporalPlaybackController?.setPlaybackSpeed(speeds[nextIndex])
                }
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .safeDrawingPadding()
                .padding(12.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SnackbarHost(hostState = snackbarHostState)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.BottomStart
                ) {
                    TemporalDateStampOverlay(
                        timestamps = temporalPlaybackState.timestamps,
                        currentFrameIndex = temporalPlaybackState.currentFrameIndex,
                        serverClockOffsetMs = SharedOkHttpFactory.serverClockOffsetMs(),
                        embedded = true,
                        onFrameSelected = { temporalPlaybackController?.seekTo(it) }
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                BasemapAttributionPill(onClick = { showAboutSheet = true })
            }

            BottomTelemetryHudCard(
                state = state,
                networkStats = networkStats,
                cacheStats = cacheStats,
                temporalPlaybackState = temporalPlaybackState,
                showRangeRings = showRangeRings,
                onToggleRangeRings = { showRangeRings = !showRangeRings },
                onIdentifyCurrentPosition = { LiveGeoRepository.identifyCurrentPosition() },
                onOpenOfflineMaps = { showOfflineMaps = true },
                onOpenNetworkDiagnostics = { showNetworkDiagnostics = true },
                onOpenOgcLayerManager = { showOgcLayerManager = true },
                onOpenAbout = { showAboutSheet = true }
            )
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
                radarColorMode = radarColorMode,
                onRadarColorModeChange = { nextMode ->
                    radarColorMode = nextMode
                    radarPaletteRepo.saveMode(nextMode)
                },
                onActivateTemporalPreset = { _ ->
                    playbackLayer = TemporalPlaybackLayer.RADAR_LIVE
                    temporalPlaybackController?.play()
                },
                onDismiss = { showOgcLayerManager = false }
            )
        }

        if (showAboutSheet) {
            val playbackSourceLabel = when (playbackLayer) {
                TemporalPlaybackLayer.RADAR_LIVE -> "IEM NEXRAD N0Q (Live 2h)"
                TemporalPlaybackLayer.RADAR_HISTORICAL -> "IEM NEXRAD N0Q (Archive ${radarHistoryHours}h)"
                TemporalPlaybackLayer.OBSERVATIONS -> "OGC Observations"
            }
            AboutGeoSweepSheet(
                activeEndpoint = state.ogcBaseUrl,
                activeLayers = state.ogcLayers,
                playbackSourceLabel = playbackSourceLabel,
                onImportPortableConfig = { imported ->
                    applyImportedPortableConfig(
                        imported = imported,
                        currentLayers = latestState.value.ogcLayers,
                        scope = compositionScope,
                        store = ogcConfigurationStore
                    )
                },
                onDismiss = { showAboutSheet = false }
            )
        }

        if (ftueState.showSafetyModal) {
            AlertDialog(
                onDismissRequest = {},
                properties = DialogProperties(
                    dismissOnBackPress = false,
                    dismissOnClickOutside = false
                ),
                title = { Text(text = stringResource(R.string.safety_modal_title)) },
                text = { Text(text = stringResource(R.string.safety_modal_body)) },
                confirmButton = {
                    Button(
                        onClick = {
                            ftueGate.onSafetyAccepted(hasLocationPermission(context))
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(text = stringResource(R.string.safety_modal_accept))
                    }
                }
            )
        } else if (ftueState.showLocationRationale) {
            AlertDialog(
                onDismissRequest = { ftueGate.onLocationRationaleDismissed() },
                title = { Text(text = stringResource(R.string.location_rationale_title)) },
                text = { Text(text = stringResource(R.string.location_rationale_body)) },
                confirmButton = {
                    Button(
                        onClick = { ftueGate.onLocationRationaleConfirmed() },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(text = stringResource(R.string.location_rationale_confirm))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { ftueGate.onLocationRationaleDismissed() },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(text = stringResource(R.string.location_rationale_dismiss))
                    }
                }
            )
        } else if (ftueState.showNotificationRationale) {
            AlertDialog(
                onDismissRequest = { ftueGate.onNotificationRationaleDismissed() },
                title = { Text(text = stringResource(R.string.notification_rationale_title)) },
                text = { Text(text = stringResource(R.string.notification_rationale_body)) },
                confirmButton = {
                    Button(
                        onClick = { ftueGate.onNotificationRationaleConfirmed() },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(text = stringResource(R.string.notification_rationale_confirm))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            ftueGate.onNotificationRationaleDismissed()
                            if (hasLocationPermission(context)) {
                                LocationForegroundService.start(context)
                                isForegroundTracking = true
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(text = stringResource(R.string.notification_rationale_dismiss))
                    }
                }
            )
        }
    }
}

@Composable
private fun GpsOffHudBanner(
    openSettings: Boolean,
    onActionClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extendedColors = GeoSweepTheme.extendedColors
    val enableGpsCd = stringResource(R.string.cd_enable_gps_range_rings)
    HudGlassCard(modifier = modifier.widthIn(max = 310.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.gps_off_banner_text),
                style = MaterialTheme.typography.labelMedium,
                color = extendedColors.staleAmber,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            AssistChip(
                onClick = onActionClick,
                label = {
                    Text(
                        text = stringResource(
                            if (openSettings) R.string.gps_off_chip_settings else R.string.gps_off_chip_enable
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1
                    )
                },
                modifier = Modifier
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .semantics { contentDescription = enableGpsCd },
                colors = AssistChipDefaults.assistChipColors(
                    containerColor = extendedColors.hudElevatedSurface,
                    labelColor = MaterialTheme.colorScheme.primary
                )
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TopBrandPlaybackCard(
    networkStats: NetworkStats,
    playbackLayer: TemporalPlaybackLayer,
    radarHistoryHours: Int,
    radarColorMode: RadarColorMode,
    onSelectPlaybackLayer: (TemporalPlaybackLayer) -> Unit,
    onCycleHistoryHours: () -> Unit,
    onOpenAbout: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extendedColors = GeoSweepTheme.extendedColors
    val (networkLabel, networkColor) = when (networkStats.transport) {
        NetworkTransport.WIFI -> "Wi-Fi" to extendedColors.liveGreen
        NetworkTransport.CELLULAR -> "5G" to if (networkStats.isMetered) extendedColors.staleAmber else extendedColors.liveGreen
        NetworkTransport.VPN -> "VPN" to extendedColors.liveGreen
        NetworkTransport.OFFLINE -> "Offline" to extendedColors.errorRed
        NetworkTransport.UNKNOWN -> "Unknown" to extendedColors.staleAmber
    }

    HudGlassCard(modifier = modifier.widthIn(max = 310.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GeoSweepEmblem(size = 24.dp)
                Text(
                    text = "GeoSweep",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onOpenAbout,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                ) {
                    Icon(
                        imageVector = GeoSweepIcons.InfoShield,
                        contentDescription = "About GeoSweep",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                PlaybackSourceChip(
                    label = "Live radar",
                    selected = playbackLayer == TemporalPlaybackLayer.RADAR_LIVE,
                    onClick = { onSelectPlaybackLayer(TemporalPlaybackLayer.RADAR_LIVE) }
                )
                PlaybackSourceChip(
                    label = "Data",
                    selected = playbackLayer == TemporalPlaybackLayer.OBSERVATIONS,
                    onClick = { onSelectPlaybackLayer(TemporalPlaybackLayer.OBSERVATIONS) }
                )
                PlaybackSourceChip(
                    label = "Archive",
                    selected = playbackLayer == TemporalPlaybackLayer.RADAR_HISTORICAL,
                    onClick = { onSelectPlaybackLayer(TemporalPlaybackLayer.RADAR_HISTORICAL) }
                )
                if (playbackLayer == TemporalPlaybackLayer.RADAR_HISTORICAL) {
                    PlaybackSourceChip(
                        label = "${radarHistoryHours}h",
                        selected = true,
                        onClick = onCycleHistoryHours
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                HudStatusPill(
                    text = networkLabel,
                    color = networkColor,
                    showDot = true
                )
                if (playbackLayer != TemporalPlaybackLayer.OBSERVATIONS) {
                    Text(
                        text = if (radarColorMode == RadarColorMode.CUD_COLORBLIND_SAFE) {
                            "NOAA / IEM · CUD"
                        } else {
                            "NOAA / IEM NEXRAD"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaybackSourceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val extendedColors = GeoSweepTheme.extendedColors
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1
            )
        },
        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
        shape = RoundedCornerShape(8.dp),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = extendedColors.hudElevatedSurface,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = extendedColors.hudBorder,
            selectedBorderColor = MaterialTheme.colorScheme.primary
        )
    )
}

@Composable
private fun MapControlDock(
    cameraFollowMode: CameraFollowMode,
    showRangeRings: Boolean,
    highContrastRings: Boolean,
    keepScreenOn: Boolean,
    isForegroundTracking: Boolean,
    temporalPlaybackState: PlaybackState,
    onRecenter: () -> Unit,
    onToggleOrientation: () -> Unit,
    onToggleHighContrastRings: () -> Unit,
    onToggleKeepScreenOn: () -> Unit,
    onToggleForegroundTracking: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onCycleSpeed: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isNorthUp = cameraFollowMode == CameraFollowMode.NORTH_UP
    val hasFrames = temporalPlaybackState.timestamps.isNotEmpty()

    HudGlassCard(modifier = modifier.width(IntrinsicSize.Min)) {
        Column(
            modifier = Modifier.width(IntrinsicSize.Max),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.End
        ) {
            if (cameraFollowMode == CameraFollowMode.FREE_PAN) {
                DockControlButton(
                    label = "Recenter",
                    icon = GeoSweepIcons.Recenter,
                    highlighted = true,
                    onClick = onRecenter
                )
            }
            DockControlButton(
                label = if (isNorthUp) "Heading Up" else "North Up",
                icon = if (isNorthUp) GeoSweepIcons.NavigationArrow else GeoSweepIcons.CompassNorth,
                onClick = onToggleOrientation
            )
            if (showRangeRings) {
                DockControlButton(
                    label = if (highContrastRings) "Hi-Con Rings" else "Std Rings",
                    icon = GeoSweepIcons.RangeRings,
                    highlighted = highContrastRings,
                    onClick = onToggleHighContrastRings
                )
            }
            DockControlButton(
                label = if (isForegroundTracking) "Bg GPS On" else "Bg GPS",
                icon = GeoSweepIcons.NavigationArrow,
                highlighted = isForegroundTracking,
                onClick = onToggleForegroundTracking
            )
            DockControlButton(
                label = if (keepScreenOn) "Screen On" else "Keep On",
                icon = GeoSweepIcons.CheckCircle,
                highlighted = keepScreenOn,
                onClick = onToggleKeepScreenOn
            )
            DockControlButton(
                label = if (temporalPlaybackState.isPlaying) "Pause" else "Play",
                icon = if (temporalPlaybackState.isPlaying) GeoSweepIcons.Pause else GeoSweepIcons.Play,
                enabled = hasFrames,
                onClick = onTogglePlayPause
            )
            DockControlButton(
                label = "${temporalPlaybackState.playbackSpeed.multiplier.toInt()}x",
                icon = GeoSweepIcons.Speed,
                enabled = hasFrames,
                onClick = onCycleSpeed
            )
        }
    }
}

@Composable
private fun DockControlButton(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    enabled: Boolean = true,
    highlighted: Boolean = false
) {
    val extendedColors = GeoSweepTheme.extendedColors
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp),
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = if (highlighted) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                extendedColors.hudElevatedSurface
            },
            contentColor = if (highlighted) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            }
        ),
        border = BorderStroke(
            width = 1.dp,
            color = if (highlighted) MaterialTheme.colorScheme.primary else extendedColors.hudBorder
        )
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(15.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1
        )
    }
}

@Composable
private fun BasemapAttributionPill(onClick: () -> Unit) {
    val extendedColors = GeoSweepTheme.extendedColors
    Surface(
        modifier = Modifier
            .widthIn(min = 48.dp, max = 160.dp)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .semantics { contentDescription = "Map attribution and About GeoSweep" },
        shape = RoundedCornerShape(8.dp),
        color = extendedColors.hudSurface,
        border = BorderStroke(1.dp, extendedColors.hudBorder),
        shadowElevation = 4.dp
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Text(
                text = "© OpenFreeMap · © OSM",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun BottomTelemetryHudCard(
    state: LiveGeoState,
    networkStats: NetworkStats,
    cacheStats: Map<String, LayerCacheStats>,
    temporalPlaybackState: PlaybackState,
    showRangeRings: Boolean,
    onToggleRangeRings: () -> Unit,
    onIdentifyCurrentPosition: () -> Unit,
    onOpenOfflineMaps: () -> Unit,
    onOpenNetworkDiagnostics: () -> Unit,
    onOpenOgcLayerManager: () -> Unit,
    onOpenAbout: () -> Unit
) {
    val extendedColors = GeoSweepTheme.extendedColors
    var identifyExpanded by remember { mutableStateOf(false) }
    val cacheHits = cacheStats.values.sumOf { it.sessionHits }
    val cacheRequests = cacheStats.values.sumOf { it.sessionHits + it.sessionNetworkFetches }
    val hasLongIdentifySummary = state.lastIdentifySummary.length > 72

    HudGlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(
                                color = if (state.hasGpsFix) {
                                    extendedColors.liveGreen
                                } else {
                                    extendedColors.staleAmber
                                },
                                shape = CircleShape
                            )
                    )
                    Text(
                        text = "GPS: %.5f, %.5f (%.0f°)".format(
                            Locale.US,
                            state.latitude,
                            state.longitude,
                            state.fusedHeadingDegrees
                        ),
                        style = MaterialTheme.typography.labelMedium.merge(TelemetryNumericStyle),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = if (identifyExpanded) 96.dp else 54.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = hasLongIdentifySummary || identifyExpanded) {
                        identifyExpanded = !identifyExpanded
                    },
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val textScrollState = rememberScrollState()
                    Text(
                        text = state.lastIdentifySummary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = if (identifyExpanded) 8 else 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .then(
                                if (identifyExpanded) {
                                    Modifier.verticalScroll(textScrollState)
                                } else {
                                    Modifier
                                }
                            )
                    )
                    if (hasLongIdentifySummary) {
                        Text(
                            text = if (identifyExpanded) "Collapse" else "Expand",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            if (isEdrRetryableError(state.lastIdentifySummary)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "EDR telemetry request failed.",
                        style = MaterialTheme.typography.labelSmall,
                        color = extendedColors.errorRed,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onIdentifyCurrentPosition,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        Text("Retry")
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Network: ${networkStats.transport.name.lowercase(Locale.ROOT)} · " +
                        "${if (networkStats.isMetered) "metered" else "unmetered"} · " +
                        "${networkStats.lastLatencyMs} ms · Cache: $cacheHits/$cacheRequests hits",
                    style = MaterialTheme.typography.labelSmall.merge(TelemetryNumericStyle),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (temporalPlaybackState.isBuffering) {
                    val progress = (
                        temporalPlaybackState.framesLoaded.toFloat() /
                            temporalPlaybackState.totalFrames.coerceAtLeast(1)
                        ).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(CircleShape)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onToggleRangeRings,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .semantics {
                            contentDescription = "Concentric distance rings"
                            stateDescription = if (showRangeRings) {
                                "On: 1, 2.5, and 5 mile geodesic rings visible"
                            } else {
                                "Off"
                            }
                        },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = GeoSweepIcons.RangeRings,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (showRangeRings) "Hide Rings" else "Show Rings",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Button(
                    onClick = onIdentifyCurrentPosition,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = GeoSweepIcons.Crosshair,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Identify GPS Point",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                BottomSheetNavPill(
                    label = "Offline",
                    icon = GeoSweepIcons.OfflineCloud,
                    onClick = onOpenOfflineMaps
                )
                BottomSheetNavPill(
                    label = "Network",
                    icon = GeoSweepIcons.NetworkPulse,
                    onClick = onOpenNetworkDiagnostics
                )
                BottomSheetNavPill(
                    label = "OGC Layers",
                    icon = GeoSweepIcons.Layers,
                    onClick = onOpenOgcLayerManager
                )
                BottomSheetNavPill(
                    label = "About",
                    icon = GeoSweepIcons.InfoShield,
                    onClick = onOpenAbout
                )
            }
        }
    }
}

@Composable
private fun BottomSheetNavPill(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        shape = RoundedCornerShape(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(15.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun applyImportedPortableConfig(
    imported: PortableConfig,
    currentLayers: List<MapLayerConfig>,
    scope: kotlinx.coroutines.CoroutineScope,
    store: OgcMapConfigurationStore
) {
    val primaryEndpoint = imported.endpoints.firstOrNull() ?: return
    val endpointUri = runCatching { URI(primaryEndpoint.url) }.getOrNull() ?: return
    val scheme = endpointUri.scheme?.lowercase(Locale.ROOT)
    if ((scheme != "http" && scheme != "https") || endpointUri.host.isNullOrBlank()) return

    val presetByName = imported.layerPresets.associateBy { it.name.trim().lowercase(Locale.ROOT) }
    val updatedLayers = currentLayers.map { layer ->
        val matched = presetByName[layer.name.trim().lowercase(Locale.ROOT)]
        if (matched != null) {
            layer.copy(
                enabled = matched.enabled,
                opacity = matched.opacity.coerceIn(0f, 1f)
            )
        } else {
            layer
        }
    }

    scope.launch {
        withContext(Dispatchers.IO) {
            store.save(OgcMapConfiguration(primaryEndpoint.url, updatedLayers))
        }
        LiveGeoRepository.configureOgcLayers(primaryEndpoint.url, updatedLayers)
    }
}

private fun installMapOverlays(
    style: Style,
    state: LiveGeoState,
    showRangeRings: Boolean,
    highContrastRings: Boolean,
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
        style = style,
        latitude = state.latitude,
        longitude = state.longitude,
        headingDegrees = state.fusedHeadingDegrees,
        showRings = showRangeRings,
        highContrastRings = highContrastRings
    )
}

private class StyleTemporalLayerPort(
    private val style: Style,
    private val radarColorMode: RadarColorMode
) : MapLibreTemporalLayerPort {
    override fun addRasterFrame(spec: TemporalRasterFrameSpec) {
        if (style.getSource(spec.sourceId) != null) return
        val tileSet = TileSet("2.2.0", spec.tileUrlTemplate).apply {
            minZoom = 0f
            maxZoom = spec.maxZoom
        }
        style.addSource(RasterSource(spec.sourceId, tileSet, spec.tileSize))
        val layer = RasterLayer(spec.rasterLayerId, spec.sourceId).apply {
            setProperties(
                PropertyFactory.rasterOpacity(0f),
                PropertyFactory.rasterFadeDuration(spec.rasterFadeDurationMs.toFloat())
            )
            if (spec.rasterLayerId.contains("iem-nexrad-n0q")) {
                RadarColorPalette.applyTo(this, radarColorMode)
            }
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

private fun hasLocationPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

internal fun recommendedHudTimeoutMillis(context: Context, baseTimeoutMs: Long = 5_000L): Long {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return baseTimeoutMs
    val manager = context.getSystemService(AccessibilityManager::class.java) ?: return baseTimeoutMs
    val flags = AccessibilityManager.FLAG_CONTENT_CONTROLS or AccessibilityManager.FLAG_CONTENT_TEXT
    return manager.getRecommendedTimeoutMillis(baseTimeoutMs.toInt(), flags).toLong()
        .coerceAtLeast(baseTimeoutMs)
}

internal fun isEdrRetryableError(summary: String): Boolean =
    summary.startsWith("EDR Error", ignoreCase = true) ||
        summary.contains("EDR timeout", ignoreCase = true)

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
            "c", "°c", "degc", "celsius", "degree_celsius" -> PhysicalUnit.CELSIUS
            "f", "°f", "degf", "fahrenheit" -> PhysicalUnit.FAHRENHEIT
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
