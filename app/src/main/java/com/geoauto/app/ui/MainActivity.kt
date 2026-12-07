package com.geoauto.app.ui

import android.Manifest
import android.app.Activity
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.appwidget.AppWidgetManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentCallbacks2
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.config.GeoSweepPreferencesStore
import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.config.OgcMapConfiguration
import com.geoauto.app.config.OgcMapConfigurationStore
import com.geoauto.app.config.PortableConfig
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.data.LiveGeoState
import com.geoauto.app.data.network.OgcEndpointDiscoveryClient
import com.geoauto.app.data.network.SatcorpsDataFreshnessClient
import com.geoauto.app.diagnostics.BootHealth
import com.geoauto.app.location.LocationForegroundService
import com.geoauto.app.map.ConusCoverageGuard
import com.geoauto.app.map.LocationAndRangeOverlayManager
import com.geoauto.app.map.OgcLayerStyleController
import com.geoauto.app.map.RadarColorMode
import com.geoauto.app.map.RadarColorPalette
import com.geoauto.app.map.RadarColorPaletteRepository
import com.geoauto.app.networking.NetworkTransport
import com.geoauto.app.networking.SharedOkHttpFactory
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType
import com.geoauto.app.offline.OfflineBounds
import com.geoauto.app.offline.OfflineRegionRequest
import com.geoauto.app.temporal.IemRadarTimeline
import com.geoauto.app.temporal.IemRadarWmsUrlBuilder
import com.geoauto.app.temporal.MapLibreTemporalLayerPort
import com.geoauto.app.temporal.OkHttpTemporalFramePreloader
import com.geoauto.app.temporal.PlaybackSpeed
import com.geoauto.app.temporal.PlaybackState
import com.geoauto.app.temporal.StaleDataPolicy
import com.geoauto.app.temporal.TemporalCollectionExtentClient
import com.geoauto.app.temporal.TemporalLayerConfig
import com.geoauto.app.temporal.TemporalPlaybackController
import com.geoauto.app.temporal.TemporalRasterFrameSpec
import com.geoauto.app.ui.components.HudGlassCard
import com.geoauto.app.ui.components.RadarFreshnessStatus
import com.geoauto.app.ui.diagnostics.DiagnosticsSheet
import com.geoauto.app.ui.ftue.GeoSweepFtueOverlay
import com.geoauto.app.ui.identify.EdrTelemetryMapper
import com.geoauto.app.ui.identify.OgcPointIdentifySheet
import com.geoauto.app.ui.layers.OgcLayerManagerSheet
import com.geoauto.app.ui.map.MainMapHudScreen
import com.geoauto.app.ui.map.MainMapHudUiState
import com.geoauto.app.ui.navigation.GeoSweepNavHost
import com.geoauto.app.ui.offline.OfflineBasemapsScreen
import com.geoauto.app.ui.ogc.CustomOgcServerScreen
import com.geoauto.app.ui.settings.SettingsAboutScreen
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.ThemeMode
import com.geoauto.app.widget.GeoMapAppWidgetReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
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
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.style.layers.Property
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
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private var mapView: MapView? = null
    private var widgetLaunchTarget by mutableStateOf<WidgetLaunchTarget?>(null)
    private var deepLinkTarget by mutableStateOf<DeepLinkTarget?>(null)
    private var autoSetupHandoffNonce by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (!BootHealth.safeMode) {
            MapLibre.getInstance(this)
            HttpRequestUtil.setOkHttpClient(AppServicesContainer.httpClient)
        }
        handleIncomingIntent(intent)

        setContent {
            val context = LocalContext.current
            val preferencesStore = remember(context) { GeoSweepPreferencesStore(context) }
            val storedThemeMode by preferencesStore.themeMode.collectAsState()
            val storedUnitSystem by preferencesStore.unitSystem.collectAsState()
            val mainViewModel: MainViewModel = viewModel()

            LaunchedEffect(storedThemeMode) {
                mainViewModel.setThemeMode(storedThemeMode)
            }
            LaunchedEffect(storedUnitSystem) {
                mainViewModel.setUnitSystem(storedUnitSystem)
            }

            val savedThemeName by mainViewModel.themeModeName.collectAsState()
            val activeThemeMode = remember(savedThemeName) {
                ThemeMode.entries.firstOrNull { it.name == savedThemeName } ?: ThemeMode.AUTO
            }

            var safeMode by remember {
                mutableStateOf(BootHealth.safeMode)
            }

            GeoSweepTheme(themeMode = activeThemeMode) {
                if (!safeMode) {
                    LaunchedEffect(Unit) {
                        // A stable run counts as healthy and clears the crash-loop counter.
                        delay(5_000)
                        BootHealth.markHealthy()
                    }
                }

                GeoSweepPhoneRoot(
                    isSafeMode = safeMode,
                    savedInstanceState = savedInstanceState,
                    preferencesStore = preferencesStore,
                    mainViewModel = mainViewModel,
                    themeMode = activeThemeMode,
                    widgetTarget = widgetLaunchTarget,
                    deepLinkTarget = deepLinkTarget,
                    autoSetupHandoffNonce = autoSetupHandoffNonce,
                    onClearVolatileCache = {
                        runCatching { SharedOkHttpFactory.sharedCache(this@MainActivity).evictAll() }
                    },
                    onResetToDefaultCatalog = {
                        CoroutineScope(Dispatchers.Main).launch {
                            runCatching { OgcMapConfigurationStore(this@MainActivity).clear() }
                        }
                    },
                    onCopySanitizedDiagnostics = {
                        val text = AppServicesContainer.diagnosticsLogger.recentEvents()
                            .joinToString("\n")
                        val clipboard = getSystemService(ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(ClipData.newPlainText("GeoSweep diagnostics", text))
                    },
                    onRestartNormally = {
                        MapLibre.getInstance(this@MainActivity)
                        HttpRequestUtil.setOkHttpClient(AppServicesContainer.httpClient)
                        BootHealth.markHealthy()
                        safeMode = false
                    },
                    onMapViewCreated = { mapView = it },
                    onMapViewDisposed = { if (mapView === it) mapView = null },
                )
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
        val hasHandoff = intent?.getBooleanExtra(GeoSweepFtueGate.EXTRA_AUTO_SETUP_HANDOFF, false) == true ||
            intent?.getBooleanExtra(EXTRA_AUTO_SETUP_HANDOFF_LEGACY, false) == true
        if (hasHandoff) {
            autoSetupHandoffNonce += 1
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        mapView?.onSaveInstanceState(outState)
        super.onSaveInstanceState(outState)
    }

    private companion object {
        const val EXTRA_AUTO_SETUP_HANDOFF_LEGACY = "app.geosweep.extra.AUTO_SETUP_HANDOFF"
    }
}

private data class WidgetLaunchTarget(
    val latitude: Double,
    val longitude: Double,
    val zoom: Double,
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
    FREE_PAN,
}

private enum class TemporalPlaybackLayer {
    OBSERVATIONS,
    RADAR_LIVE,
    RADAR_HISTORICAL,
}

@Composable
private fun GeoSweepPhoneRoot(
    isSafeMode: Boolean,
    savedInstanceState: Bundle?,
    preferencesStore: GeoSweepPreferencesStore,
    mainViewModel: MainViewModel,
    themeMode: ThemeMode,
    widgetTarget: WidgetLaunchTarget?,
    deepLinkTarget: DeepLinkTarget?,
    autoSetupHandoffNonce: Int,
    onClearVolatileCache: () -> Unit,
    onResetToDefaultCatalog: () -> Unit,
    onCopySanitizedDiagnostics: () -> Unit,
    onRestartNormally: () -> Unit,
    onMapViewCreated: (MapView) -> Unit,
    onMapViewDisposed: (MapView) -> Unit,
) {
    if (isSafeMode) {
        SafeModeRecoveryScreen(
            onClearVolatileCache = onClearVolatileCache,
            onResetToDefaultCatalog = onResetToDefaultCatalog,
            onCopySanitizedDiagnostics = onCopySanitizedDiagnostics,
            onRestartNormally = onRestartNormally,
        )
        return
    }

    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val compositionScope = rememberCoroutineScope()

    val savedCameraLat by mainViewModel.cameraLat.collectAsState()
    val savedCameraLon by mainViewModel.cameraLon.collectAsState()
    val savedCameraZoom by mainViewModel.cameraZoom.collectAsState()
    val savedFollowModeName by mainViewModel.followMode.collectAsState()
    val savedTimestampIso by mainViewModel.selectedTimestampIso.collectAsState()
    val savedUnitSystemName by mainViewModel.unitSystemName.collectAsState()
    val isIdentifyModeActive by mainViewModel.isIdentifyModeActive.collectAsState()
    val dismissedBackoffUntilMs by mainViewModel.dismissedBackoffUntilMs.collectAsState()
    val keepScreenOn by mainViewModel.keepScreenOn.collectAsState()

    val unitSystem = remember(savedUnitSystemName) {
        MeasurementSystem.entries.firstOrNull { it.name == savedUnitSystemName } ?: MeasurementSystem.IMPERIAL
    }
    val useDarkTheme = when (themeMode) {
        ThemeMode.AUTO -> isSystemInDarkTheme()
        ThemeMode.NIGHT_HUD -> true
        ThemeMode.DAYLIGHT -> false
    }

    val state by LiveGeoRepository.state.collectAsState()
    val ogcConfigurationStore = remember(context) { OgcMapConfigurationStore(context) }
    val ftueGate = remember(context) { GeoSweepFtueGate(context) }
    val ftueState by ftueGate.state.collectAsState()
    val radarPaletteRepo = remember(context) { RadarColorPaletteRepository(context) }
    var radarColorMode by remember(radarPaletteRepo) { mutableStateOf(radarPaletteRepo.loadMode()) }
    val snackbarHostState = remember { SnackbarHostState() }
    val networkStats by AppServicesContainer.networkMonitor.state.collectAsState()
    val activeBackoff by SharedOkHttpFactory.fairUseBackoffInterceptor.activeCooldown.collectAsState()
    val satcorpsFreshnessClient = remember {
        SatcorpsDataFreshnessClient(httpClient = AppServicesContainer.httpClient)
    }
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

    val hasWidgetTarget = widgetTarget != null
    val hasDeepLinkCoords = deepLinkTarget?.latitude != null && deepLinkTarget.longitude != null
    var cameraFollowMode by remember {
        mutableStateOf(
            if (hasWidgetTarget || hasDeepLinkCoords) {
                CameraFollowMode.FREE_PAN
            } else {
                runCatching { CameraFollowMode.valueOf(savedFollowModeName) }
                    .getOrDefault(CameraFollowMode.HEADING_UP)
            },
        )
    }

    var showRangeRings by remember { mutableStateOf(true) }
    var nexradEnabled by remember { mutableStateOf(true) }
    var nexradOpacity by remember { mutableFloatStateOf(0.75f) }
    var basemapEnabled by remember { mutableStateOf(true) }
    var basemapOpacity by remember { mutableFloatStateOf(1.0f) }

    var showOgcLayerManager by remember { mutableStateOf(false) }
    var showNetworkDiagnostics by remember { mutableStateOf(false) }
    var showAboutSheet by remember { mutableStateOf(false) }
    var showIdentifySheet by remember { mutableStateOf(false) }
    var identifyCoords by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var identifyInProgress by remember { mutableStateOf(false) }

    var playbackLayer by remember { mutableStateOf(TemporalPlaybackLayer.RADAR_LIVE) }
    var radarHistoryEnd by remember { mutableStateOf(IemRadarTimeline.liveEnd()) }
    var radarHistoryHours by remember { mutableIntStateOf(6) }
    var lockedCameraBearing by remember { mutableFloatStateOf(0f) }
    var hasStartedRadarPlayback by remember { mutableStateOf(false) }
    var updateAvailableBanner by remember { mutableStateOf(false) }
    var mapTileErrorBanner by remember { mutableStateOf<String?>(null) }
    var playbackRetryNonce by remember { mutableIntStateOf(0) }
    var catalogSource by remember { mutableStateOf<com.geoauto.app.catalog.CatalogSource?>(null) }
    var isCheckingEndpoints by remember { mutableStateOf(false) }
    var endpointCheckMessage by remember { mutableStateOf<String?>(null) }
    var currentZoom by remember { mutableStateOf(savedCameraZoom ?: DEFAULT_FOLLOW_ZOOM) }
    var rateLimitRetrySeconds by remember { mutableStateOf<Int?>(null) }

    val latestShowRangeRings = rememberUpdatedState(showRangeRings)
    val latestCameraFollowMode = rememberUpdatedState(cameraFollowMode)
    val latestIsIdentifyModeActive = rememberUpdatedState(isIdentifyModeActive)
    val latestActiveStyle = rememberUpdatedState(activeStyle)
    val latestUnitSystem = rememberUpdatedState(unitSystem)
    val latestUseDarkTheme = rememberUpdatedState(useDarkTheme)
    val latestWidgetTarget = rememberUpdatedState(widgetTarget)
    val latestDeepLinkTarget = rememberUpdatedState(deepLinkTarget)

    val temporalStateFlow = remember(temporalPlaybackController) {
        temporalPlaybackController?.state ?: MutableStateFlow(PlaybackState())
    }
    val temporalPlaybackState by temporalStateFlow.collectAsState()
    val temporalTileErrorFlow = remember(temporalPlaybackController) {
        temporalPlaybackController?.tileErrorMessage ?: MutableStateFlow<String?>(null)
    }
    val temporalTileError by temporalTileErrorFlow.collectAsState()

    fun triggerPointIdentify(lat: Double, lon: Double) {
        identifyCoords = lat to lon
        identifyInProgress = true
        showIdentifySheet = true
        latestActiveStyle.value?.takeIf { it.isFullyLoaded }?.let { style ->
            locationOverlayManager.updateIdentifyCrosshair(style, lat, lon)
        }
        LiveGeoRepository.identifyAt(lon, lat)
    }

    LaunchedEffect(state.lastEdrResult, state.lastIdentifySummary, identifyInProgress) {
        if (identifyInProgress && !state.lastIdentifySummary.startsWith("Querying EDR", ignoreCase = true)) {
            identifyInProgress = false
        }
    }

    LaunchedEffect(activeBackoff, dismissedBackoffUntilMs) {
        val cooldown = activeBackoff
        if (cooldown == null || cooldown.retryUntilEpochMs == dismissedBackoffUntilMs) {
            rateLimitRetrySeconds = null
            return@LaunchedEffect
        }
        while (isActive) {
            val remaining = SharedOkHttpFactory.fairUseBackoffInterceptor.remainingCooldownSeconds()
            rateLimitRetrySeconds = remaining
            if (remaining == null) break
            delay(1_000L)
        }
    }

    LaunchedEffect(Unit) {
        val result = withContext(Dispatchers.IO) {
            runCatching { AppServicesContainer.catalogRepository.resolveCatalog() }.getOrNull()
        }
        if (result != null) {
            catalogSource = result.source
            if (result.updateRequired) {
                updateAvailableBanner = true
            }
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
            val hasPerm = hasLocationPermission(context)
            ftueGate.syncInitialState(hasLocationPermission = hasPerm, autoSetupHandoff = false)
            if (hasPerm && latestFtueState.value.hasAcceptedSafetyNotice) {
                LiveGeoRepository.acquireLocationUpdates(context, ownerToken)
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

    LaunchedEffect(mapLibreMap, useDarkTheme, state.ogcTileTemplateUrl) {
        val map = mapLibreMap ?: return@LaunchedEffect
        val styleUri = if (useDarkTheme) DARK_STYLE_URI else LIGHT_STYLE_URI
        activeStyle = null
        map.setStyle(Style.Builder().fromUri(styleUri)) { style ->
            ogcLayerStyleController.reset()
            installMapOverlays(
                style = style,
                state = latestState.value,
                showRangeRings = latestShowRangeRings.value,
                isDarkTheme = latestUseDarkTheme.value,
                unitSystem = latestUnitSystem.value,
                overlayManager = locationOverlayManager,
            )
            applyBasemapVisibility(style, basemapEnabled, basemapOpacity)
            activeStyle = style
        }
    }

    LaunchedEffect(activeStyle, basemapEnabled, basemapOpacity) {
        val style = activeStyle?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        applyBasemapVisibility(style, basemapEnabled, basemapOpacity)
    }

    LaunchedEffect(activeStyle, state.ogcLayers) {
        val style = activeStyle?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        ogcLayerStyleController.apply(style, state.ogcLayers)
    }

    LaunchedEffect(
        activeStyle,
        state.ogcTileTemplateUrl,
        compositionScope,
        playbackLayer,
        radarHistoryEnd,
        radarHistoryHours,
        playbackRetryNonce,
    ) {
        val style = activeStyle?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        val controller = TemporalPlaybackController(
            scope = compositionScope,
            layerPort = StyleTemporalLayerPort(style, radarColorMode),
            preloader = OkHttpTemporalFramePreloader(AppServicesContainer.httpClient),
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
                        opacity = if (nexradEnabled) nexradOpacity else 0f,
                    ),
                    extentClient = TemporalCollectionExtentClient(
                        baseUrl = state.edrBaseUrl,
                        httpClient = AppServicesContainer.httpClient,
                    ),
                    now = Instant.now(),
                )
            } else {
                val end = if (playbackLayer == TemporalPlaybackLayer.RADAR_LIVE) {
                    IemRadarTimeline.liveEnd()
                } else {
                    radarHistoryEnd
                }
                val window = if (playbackLayer == TemporalPlaybackLayer.RADAR_LIVE) {
                    Duration.ofHours(6)
                } else {
                    Duration.ofHours(radarHistoryHours.toLong().coerceIn(1L, 6L))
                }
                val timestamps = IemRadarTimeline.range(end, window)
                controller.loadTimeline(
                    config = TemporalLayerConfig(
                        layerId = "iem-nexrad-n0q",
                        layerName = "IEM NEXRAD N0Q",
                        tileUrlTemplate = IemRadarWmsUrlBuilder.ENDPOINT,
                        cadence = IemRadarTimeline.CADENCE,
                        maxFrames = 73,
                        opacity = if (nexradEnabled) nexradOpacity else 0f,
                        wmsTimeParameter = true,
                    ),
                    now = end,
                    observedTimestamps = timestamps,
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

    LaunchedEffect(temporalPlaybackController, nexradEnabled, nexradOpacity) {
        val controller = temporalPlaybackController ?: return@LaunchedEffect
        if (!nexradEnabled) {
            controller.pause()
            controller.setOpacity(0f)
        } else {
            controller.setOpacity(nexradOpacity)
        }
    }

    LaunchedEffect(temporalPlaybackState.currentFrameIndex, temporalPlaybackState.timestamps) {
        val currentIso = temporalPlaybackState.currentTimestamp?.toString()
        if (currentIso != null) {
            mainViewModel.updateSelectedTimestampIso(currentIso)
        }
    }

    LaunchedEffect(activeStyle, radarColorMode, temporalPlaybackState.timestamps) {
        val style = activeStyle?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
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
                duration = SnackbarDuration.Indefinite,
            )
        } finally {
            dismissJob.cancel()
        }
        if (result == SnackbarResult.ActionPerformed) {
            appWidgetManager.requestPinAppWidget(
                ComponentName(context, GeoMapAppWidgetReceiver::class.java),
                null,
                null,
            )
        }
    }

    LaunchedEffect(playbackLayer, temporalPlaybackController, nexradEnabled, nexradOpacity) {
        if (playbackLayer != TemporalPlaybackLayer.RADAR_LIVE) return@LaunchedEffect
        val controller = temporalPlaybackController ?: return@LaunchedEffect
        val radarConfig = TemporalLayerConfig(
            layerId = "iem-nexrad-n0q",
            layerName = "IEM NEXRAD N0Q",
            tileUrlTemplate = IemRadarWmsUrlBuilder.ENDPOINT,
            cadence = IemRadarTimeline.CADENCE,
            maxFrames = 73,
            opacity = if (nexradEnabled) nexradOpacity else 0f,
            wmsTimeParameter = true,
        )
        while (isActive) {
            delay(5 * 60 * 1_000L)
            controller.refreshTimeline(
                radarConfig,
                IemRadarTimeline.range(IemRadarTimeline.liveEnd(), Duration.ofHours(6)),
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
        state.fusedHeadingDegrees.takeIf { state.speedMps >= HEADING_COURSE_SPEED_MPS },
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
        val zoom = currentZoom.coerceIn(2.0, 18.0)
        map.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(LatLng(state.latitude, state.longitude))
                    .zoom(zoom)
                    .bearing(bearing.toDouble())
                    .build(),
            ),
            CAMERA_ANIMATION_MS,
        )
    }

    LaunchedEffect(mapLibreMap, widgetTarget) {
        val map = mapLibreMap ?: return@LaunchedEffect
        val target = widgetTarget ?: return@LaunchedEffect
        cameraFollowMode = CameraFollowMode.FREE_PAN
        currentZoom = target.zoom
        map.moveCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(LatLng(target.latitude, target.longitude))
                    .zoom(target.zoom)
                    .build(),
            ),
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
        val z = target.zoom ?: 10.0
        currentZoom = z
        map.moveCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(LatLng(lat, lon))
                    .zoom(z)
                    .build(),
            ),
        )
    }

    LaunchedEffect(
        activeStyle,
        state.latitude,
        state.longitude,
        state.fusedHeadingDegrees,
        state.locationStale,
        state.hasGpsFix,
        showRangeRings,
        useDarkTheme,
        unitSystem,
    ) {
        val style = activeStyle?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        locationOverlayManager.updateLocationAndRings(
            style = style,
            latitude = state.latitude,
            longitude = state.longitude,
            headingDegrees = state.fusedHeadingDegrees,
            showRings = showRangeRings,
            highContrastRings = false,
            isDarkTheme = useDarkTheme,
            isSignalLost = state.locationStale,
            unitSystem = unitSystem,
        )
    }

    GeoSweepNavHost(
        isSafeMode = false,
        mainMapContent = { onOpenCustomOgc, onOpenOfflineBasemaps, onOpenSettings ->
            BackHandler(
                enabled = showOgcLayerManager || showNetworkDiagnostics || showAboutSheet ||
                    showIdentifySheet || isIdentifyModeActive || temporalPlaybackState.isPlaying,
            ) {
                when {
                    showIdentifySheet -> {
                        showIdentifySheet = false
                        activeStyle?.let { locationOverlayManager.clearIdentifyCrosshair(it) }
                    }
                    isIdentifyModeActive -> mainViewModel.setIdentifyModeActive(false)
                    showOgcLayerManager -> showOgcLayerManager = false
                    showNetworkDiagnostics -> showNetworkDiagnostics = false
                    showAboutSheet -> showAboutSheet = false
                    temporalPlaybackState.isPlaying -> temporalPlaybackController?.pause()
                }
            }

            val totalFrames = temporalPlaybackState.timestamps.size
            val timelinePosition = if (totalFrames <= 1) {
                1f
            } else {
                (temporalPlaybackState.currentFrameIndex.toFloat() / (totalFrames - 1)).coerceIn(0f, 1f)
            }
            val activeFrameTs = temporalPlaybackState.currentTimestamp
            val latestFrameTs = temporalPlaybackState.timestamps.lastOrNull()
            val isOffline = networkStats.transport == NetworkTransport.OFFLINE
            val isStale = !isOffline && StaleDataPolicy.isStale(
                dataTimestamp = latestFrameTs,
                serverClock = SharedOkHttpFactory.serverClockInterceptor,
            )
            val freshnessStatus = when {
                isOffline -> RadarFreshnessStatus.OFFLINE
                isStale -> RadarFreshnessStatus.STALE
                else -> RadarFreshnessStatus.LIVE
            }
            val timestampLabel = when (freshnessStatus) {
                RadarFreshnessStatus.LIVE -> formatUtcHourMinute(activeFrameTs ?: Instant.now())
                RadarFreshnessStatus.STALE -> {
                    if (latestFrameTs == null) {
                        formatUtcHourMinute(Instant.now())
                    } else {
                        val ageMin = StaleDataPolicy.ageDuration(
                            dataTimestamp = latestFrameTs,
                            serverClockOffsetMs = SharedOkHttpFactory.serverClockOffsetMs(),
                        ).toMinutes().coerceAtLeast(10L)
                        "-${ageMin}m"
                    }
                }
                RadarFreshnessStatus.OFFLINE -> activeFrameTs?.let(::formatUtcHourMinute) ?: "Cached"
            }

            val hudState = MainMapHudUiState(
                freshnessStatus = freshnessStatus,
                timestampLabel = timestampLabel,
                isRangeRingsEnabled = showRangeRings,
                isFollowModeActive = cameraFollowMode != CameraFollowMode.FREE_PAN,
                isIdentifyModeActive = isIdentifyModeActive,
                isPlaying = temporalPlaybackState.isPlaying,
                timelinePosition = timelinePosition,
                canZoomIn = currentZoom < 21.5,
                canZoomOut = currentZoom > 1.5,
                rateLimitRetrySeconds = rateLimitRetrySeconds,
                showCudLegend = radarColorMode == RadarColorMode.CUD_COLORBLIND_SAFE && nexradEnabled,
                isSignalLost = state.locationStale,
                lastFixLabel = if (state.locationStale) formatUtcHourMinute(Instant.now()) else null,
                playbackSpeedLabel = "${temporalPlaybackState.playbackSpeed.multiplier.toInt()}x",
            )

            Box(modifier = Modifier.fillMaxSize()) {
                MainMapHudScreen(
                    state = hudState,
                    onOpenLayers = { showOgcLayerManager = true },
                    onToggleRangeRings = { showRangeRings = !showRangeRings },
                    onToggleIdentify = {
                        val nextActive = !isIdentifyModeActive
                        mainViewModel.setIdentifyModeActive(nextActive)
                        if (!nextActive && !showIdentifySheet) {
                            activeStyle?.let { locationOverlayManager.clearIdentifyCrosshair(it) }
                        }
                    },
                    onRecenter = {
                        cameraFollowMode = if (cameraFollowMode == CameraFollowMode.HEADING_UP) {
                            CameraFollowMode.NORTH_UP
                        } else {
                            CameraFollowMode.HEADING_UP
                        }
                        if (!state.hasGpsFix) {
                            val target = LatLng(state.latitude, state.longitude)
                            mapLibreMap?.animateCamera(CameraUpdateFactory.newLatLng(target), 350)
                        }
                    },
                    onZoomIn = {
                        val map = mapLibreMap ?: return@MainMapHudScreen
                        val nextZoom = (map.cameraPosition.zoom + 1.0).coerceIn(0.0, 22.0)
                        currentZoom = nextZoom
                        map.animateCamera(CameraUpdateFactory.zoomTo(nextZoom), 250)
                    },
                    onZoomOut = {
                        val map = mapLibreMap ?: return@MainMapHudScreen
                        val nextZoom = (map.cameraPosition.zoom - 1.0).coerceIn(0.0, 22.0)
                        currentZoom = nextZoom
                        map.animateCamera(CameraUpdateFactory.zoomTo(nextZoom), 250)
                    },
                    onTogglePlayback = {
                        if (!nexradEnabled) {
                            nexradEnabled = true
                            temporalPlaybackController?.setOpacity(nexradOpacity)
                        }
                        if (temporalPlaybackState.isPlaying) {
                            temporalPlaybackController?.pause()
                        } else {
                            temporalPlaybackController?.play()
                        }
                    },
                    onScrubTimeline = { pos ->
                        val count = temporalPlaybackState.timestamps.size
                        if (count > 0) {
                            if (temporalPlaybackState.isPlaying) {
                                temporalPlaybackController?.pause()
                            }
                            val idx = (pos * (count - 1)).roundToInt().coerceIn(0, count - 1)
                            temporalPlaybackController?.seekTo(idx)
                        }
                    },
                    onScrubFinished = {},
                    onDismissRateLimitChip = {
                        activeBackoff?.retryUntilEpochMs?.let { mainViewModel.dismissBackoffUntil(it) }
                        rateLimitRetrySeconds = null
                    },
                    onOpenOfflineBasemaps = onOpenOfflineBasemaps,
                    onOpenDiagnostics = { showNetworkDiagnostics = true },
                    onOpenSettings = onOpenSettings,
                    onCyclePlaybackSpeed = {
                        val speeds = PlaybackSpeed.entries
                        val nextIdx = (temporalPlaybackState.playbackSpeed.ordinal + 1) % speeds.size
                        temporalPlaybackController?.setPlaybackSpeed(speeds[nextIdx])
                    },
                    mapCanvasContent = {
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
                                            ?: DEFAULT_FOLLOW_ZOOM
                                        currentZoom = initZoom
                                        map.cameraPosition = CameraPosition.Builder()
                                            .target(LatLng(initLat, initLon))
                                            .zoom(initZoom)
                                            .build()
                                        map.addOnMapClickListener { point ->
                                            if (latestIsIdentifyModeActive.value) {
                                                triggerPointIdentify(point.latitude, point.longitude)
                                                mainViewModel.setIdentifyModeActive(false)
                                                true
                                            } else {
                                                false
                                            }
                                        }
                                        map.addOnMapLongClickListener { point ->
                                            triggerPointIdentify(point.latitude, point.longitude)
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
                                            currentZoom = pos.zoom
                                            pos.target?.let { target ->
                                                mainViewModel.updateCamera(
                                                    target.latitude,
                                                    target.longitude,
                                                    pos.zoom,
                                                )
                                            }
                                        }
                                    }
                                }
                            },
                        )
                    },
                    topBannerContent = {
                        Column(
                            modifier = Modifier.widthIn(max = 320.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            GeoSweepFtueOverlay(
                                gate = ftueGate,
                                state = ftueState,
                                hasLocationPermission = hasLocationPermission(context),
                                onLocationPermissionGranted = {
                                    LiveGeoRepository.acquireLocationUpdates(context, context)
                                },
                                onForegroundTrackingReady = {
                                    if (hasLocationPermission(context)) {
                                        LocationForegroundService.start(context)
                                    }
                                },
                            )

                            if (updateAvailableBanner) {
                                HudGlassCard(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = "Update Available: catalog requires a newer GeoSweep release.",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = GeoSweepThemeTokens.colors.statusWarn,
                                    )
                                }
                            }

                            val activeTileError = temporalTileError ?: mapTileErrorBanner
                            if (activeTileError != null) {
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = GeoSweepThemeTokens.colors.surfaceGlass,
                                    border = BorderStroke(1.dp, GeoSweepThemeTokens.colors.statusError.copy(alpha = 0.5f)),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = activeTileError,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = GeoSweepThemeTokens.colors.statusError,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        TextButton(
                                            onClick = {
                                                temporalPlaybackController?.clearTileError()
                                                mapTileErrorBanner = null
                                                playbackRetryNonce += 1
                                            },
                                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                                        ) { Text("Retry") }
                                        TextButton(
                                            onClick = {
                                                temporalPlaybackController?.clearTileError()
                                                mapTileErrorBanner = null
                                            },
                                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                                        ) { Text("Dismiss") }
                                    }
                                }
                            }

                            if (playbackLayer != TemporalPlaybackLayer.OBSERVATIONS &&
                                nexradEnabled &&
                                !ConusCoverageGuard.isInsideConus(
                                    savedCameraLat ?: state.latitude,
                                    savedCameraLon ?: state.longitude,
                                )
                            ) {
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = GeoSweepThemeTokens.colors.surfaceGlass,
                                    border = BorderStroke(1.dp, GeoSweepThemeTokens.colors.borderSubtle),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = "US NEXRAD outside viewport",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = GeoSweepThemeTokens.colors.statusWarn,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        AssistChip(
                                            onClick = { playbackLayer = TemporalPlaybackLayer.OBSERVATIONS },
                                            label = { Text("Global Layer", maxLines = 1) },
                                        )
                                    }
                                }
                            }
                        }
                    },
                )

                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .safeDrawingPadding()
                        .padding(bottom = 96.dp, start = 16.dp, end = 16.dp),
                )
            }

            if (showIdentifySheet) {
                val (targetLat, targetLon) = identifyCoords ?: (state.latitude to state.longitude)
                val hostLabel = remember(state.edrBaseUrl) {
                    runCatching { URI(state.edrBaseUrl).host }.getOrNull()
                        ?.takeIf { it.isNotBlank() }
                        ?: "NOAA / NWS OGC API - EDR"
                }
                val identifyUiState = remember(
                    targetLat,
                    targetLon,
                    identifyInProgress,
                    state.lastEdrResult,
                    state.lastIdentifyCoverage,
                    state.lastIdentifySummary,
                    hostLabel,
                    unitSystem,
                ) {
                    EdrTelemetryMapper.map(
                        lat = targetLat,
                        lon = targetLon,
                        isLoading = identifyInProgress,
                        edrResult = state.lastEdrResult,
                        coverage = state.lastIdentifyCoverage,
                        fallbackSummary = state.lastIdentifySummary,
                        attribution = hostLabel,
                        unitSystem = unitSystem,
                    )
                }

                OgcPointIdentifySheet(
                    state = identifyUiState,
                    unitSystem = unitSystem,
                    onSelectUnitSystem = { selected ->
                        preferencesStore.setUnitSystem(selected)
                        mainViewModel.setUnitSystem(selected)
                    },
                    onRetry = {
                        identifyInProgress = true
                        LiveGeoRepository.identifyAt(targetLon, targetLat)
                    },
                    onSwitchServer = {
                        showIdentifySheet = false
                        activeStyle?.let { locationOverlayManager.clearIdentifyCrosshair(it) }
                        onOpenCustomOgc()
                    },
                    onDismiss = {
                        showIdentifySheet = false
                        activeStyle?.let { locationOverlayManager.clearIdentifyCrosshair(it) }
                    },
                )
            }

            if (showOgcLayerManager) {
                OgcLayerManagerSheet(
                    layers = state.ogcLayers,
                    nexradEnabled = nexradEnabled,
                    nexradOpacity = nexradOpacity,
                    basemapTitle = "OpenFreeMap",
                    basemapSubtitle = if (useDarkTheme) "Dark Basemap" else "Bright Basemap",
                    basemapEnabled = basemapEnabled,
                    basemapOpacity = basemapOpacity,
                    radarColorMode = radarColorMode,
                    viewportLat = savedCameraLat ?: state.latitude,
                    viewportLon = savedCameraLon ?: state.longitude,
                    freshnessClient = satcorpsFreshnessClient,
                    catalogRepository = AppServicesContainer.catalogRepository,
                    onToggleNexrad = { enabled ->
                        nexradEnabled = enabled
                        if (enabled) {
                            playbackLayer = TemporalPlaybackLayer.RADAR_LIVE
                        }
                    },
                    onChangeNexradOpacity = { opacity ->
                        nexradOpacity = opacity
                        temporalPlaybackController?.setOpacity(if (nexradEnabled) opacity else 0f)
                    },
                    onToggleBasemap = { enabled ->
                        basemapEnabled = enabled
                    },
                    onChangeBasemapOpacity = { opacity ->
                        basemapOpacity = opacity
                    },
                    onToggleLayer = { id, enabled ->
                        val updated = state.ogcLayers.map { layer ->
                            if (layer.id == id) layer.copy(enabled = enabled) else layer
                        }
                        persistAndApplyLayers(state.ogcBaseUrl, updated, compositionScope, ogcConfigurationStore)
                    },
                    onChangeLayerOpacity = { id, opacity ->
                        val updated = state.ogcLayers.map { layer ->
                            if (layer.id == id) layer.copy(opacity = opacity) else layer
                        }
                        persistAndApplyLayers(state.ogcBaseUrl, updated, compositionScope, ogcConfigurationStore)
                    },
                    onAddLayer = { newLayer ->
                        val updated = (state.ogcLayers.filterNot { it.id == newLayer.id } + newLayer)
                        persistAndApplyLayers(state.ogcBaseUrl, updated, compositionScope, ogcConfigurationStore)
                    },
                    onRemoveLayer = { id ->
                        val updated = state.ogcLayers.filterNot { it.id == id }
                        persistAndApplyLayers(state.ogcBaseUrl, updated, compositionScope, ogcConfigurationStore)
                    },
                    onSelectRadarPalette = { nextMode ->
                        radarColorMode = nextMode
                        radarPaletteRepo.saveMode(nextMode)
                    },
                    onActivateTemporalPreset = { _ ->
                        nexradEnabled = true
                        playbackLayer = TemporalPlaybackLayer.RADAR_LIVE
                        temporalPlaybackController?.play()
                    },
                    onOpenCustomOgcServer = onOpenCustomOgc,
                    onDismiss = { showOgcLayerManager = false },
                )
            }

            if (showNetworkDiagnostics) {
                DiagnosticsSheet(
                    networkMonitor = AppServicesContainer.networkMonitor,
                    cacheStats = AppServicesContainer.cacheStats,
                    offlineCacheManager = AppServicesContainer.offlineCacheManager,
                    diagnosticsLogger = AppServicesContainer.diagnosticsLogger,
                    catalogSource = catalogSource,
                    activeBasemapLabel = if (useDarkTheme) "OpenFreeMap Dark" else "OpenFreeMap Bright",
                    backoffCooldownSeconds = rateLimitRetrySeconds?.toLong(),
                    isCheckingEndpoints = isCheckingEndpoints,
                    endpointCheckMessage = endpointCheckMessage,
                    onRunEndpointCheck = {
                        if (isCheckingEndpoints) return@DiagnosticsSheet
                        isCheckingEndpoints = true
                        endpointCheckMessage = null
                        compositionScope.launch {
                            val result = OgcEndpointDiscoveryClient(
                                httpClient = AppServicesContainer.httpClient,
                                baseUrl = state.ogcBaseUrl,
                                credentialProvider = AppServicesContainer.credentialProvider,
                            ).discoverCollections()
                            isCheckingEndpoints = false
                            endpointCheckMessage = result.fold(
                                onSuccess = { list -> "Endpoint OK (${list.size} collections discovered)." },
                                onFailure = { err -> err.message ?: "Endpoint check failed." },
                            )
                        }
                    },
                    onDismiss = { showNetworkDiagnostics = false },
                )
            }

            if (showAboutSheet) {
                val playbackSourceLabel = when (playbackLayer) {
                    TemporalPlaybackLayer.RADAR_LIVE -> "IEM NEXRAD N0Q (Live 6h)"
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
                            store = ogcConfigurationStore,
                        )
                    },
                    onDismiss = { showAboutSheet = false },
                )
            }
        },
        customOgcContent = { onBack ->
            val currentTemplate = state.ogcLayers.firstOrNull { it.enabled }?.urlTemplate
                ?: state.ogcTileTemplateUrl
            CustomOgcServerScreen(
                initialUrl = currentTemplate,
                activeLayers = state.ogcLayers,
                unitSystem = unitSystem,
                credentialProvider = AppServicesContainer.credentialProvider,
                discoveryClientFactory = { endpoint ->
                    OgcEndpointDiscoveryClient(
                        httpClient = AppServicesContainer.httpClient,
                        baseUrl = endpoint,
                        credentialProvider = AppServicesContainer.credentialProvider,
                    )
                },
                onImportPortableConfig = { imported ->
                    applyImportedPortableConfig(
                        imported = imported,
                        currentLayers = latestState.value.ogcLayers,
                        scope = compositionScope,
                        store = ogcConfigurationStore,
                    )
                },
                onApplyDeepLinkTarget = { target ->
                    target.ogcEndpoint?.let { ep ->
                        LiveGeoRepository.configureOgcLayers(ep, latestState.value.ogcLayers)
                    }
                },
                onBack = onBack,
                onSaveAndConnect = { url, selectedCollectionId ->
                    val normalizedTemplate = com.geoauto.app.data.OgcCoordinateFormatter.normalizeTileTemplate(url)
                    val baseUrl = com.geoauto.app.ui.ogc.extractDiscoveryBaseUrl(url) ?: state.ogcBaseUrl
                    val isTileTemplate = normalizedTemplate.contains("{z}") &&
                        normalizedTemplate.contains("{y}") &&
                        normalizedTemplate.contains("{x}")
                    val nextLayers = if (isTileTemplate) {
                        val customId = selectedCollectionId?.let { "custom-$it" } ?: "custom-ogc-layer"
                        val customLayer = MapLayerConfig(
                            id = customId,
                            name = selectedCollectionId ?: "Custom OGC Layer",
                            urlTemplate = normalizedTemplate,
                            type = MapLayerType.RASTER,
                            cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
                            minZoom = 0.0,
                            maxZoom = 18.0,
                            opacity = 0.8f,
                        )
                        state.ogcLayers.filterNot { it.id == customId } + customLayer
                    } else {
                        state.ogcLayers
                    }
                    persistAndApplyLayers(baseUrl, nextLayers, compositionScope, ogcConfigurationStore)
                    onBack()
                },
            )
        },
        offlineBasemapsContent = { onBack ->
            val visibleBounds = remember(mapLibreMap) {
                runCatching {
                    val b = mapLibreMap?.projection?.visibleRegion?.latLngBounds ?: return@runCatching null
                    if (b.latitudeSouth < b.latitudeNorth && b.longitudeWest < b.longitudeEast) {
                        OfflineBounds(
                            south = b.latitudeSouth.coerceIn(-85.0, 85.0),
                            west = b.longitudeWest.coerceIn(-180.0, 180.0),
                            north = b.latitudeNorth.coerceIn(-85.0, 85.0),
                            east = b.longitudeEast.coerceIn(-180.0, 180.0),
                        )
                    } else {
                        null
                    }
                }.getOrNull()
            }
            OfflineBasemapsScreen(
                manager = AppServicesContainer.offlineCacheManager,
                onBack = onBack,
                viewportBounds = visibleBounds,
                requestForRegion = { name, minZoom, maxZoom ->
                    val map = mapLibreMap ?: return@OfflineBasemapsScreen null
                    val currentState = latestState.value
                    createCurrentViewportOfflineRequest(
                        name = name,
                        map = map,
                        styleUrl = if (useDarkTheme) DARK_STYLE_URI else LIGHT_STYLE_URI,
                        minZoom = minZoom,
                        maxZoom = maxZoom,
                        cacheableLayers = listOf(
                            MapLayerConfig(
                                id = "geoauto-baseline-observations",
                                name = "Observations",
                                urlTemplate = currentState.ogcTileTemplateUrl,
                                type = MapLayerType.RASTER,
                                cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
                                minZoom = 0.0,
                                maxZoom = 18.0,
                                opacity = 0.65f,
                            ),
                        ) + currentState.ogcLayers.filter {
                            it.enabled && it.cachePolicy == CachePolicy.OFFLINE_CACHEABLE
                        },
                    )
                },
            )
        },
        settingsAboutContent = { onBack ->
            SettingsAboutScreen(
                themeMode = themeMode,
                unitSystem = unitSystem,
                driveTrackLoggingController = AppServicesContainer.driveTrackLogging,
                onBack = onBack,
                onSelectTheme = { nextTheme ->
                    preferencesStore.setThemeMode(nextTheme)
                    mainViewModel.setThemeMode(nextTheme)
                },
                onSelectUnits = { nextUnits ->
                    preferencesStore.setUnitSystem(nextUnits)
                    mainViewModel.setUnitSystem(nextUnits)
                },
                onOpenPrivacyPolicy = {
                    runCatching { uriHandler.openUri("https://geosweep.app/privacy.html") }
                },
                onOpenSafetyDisclaimer = {
                    showAboutSheet = true
                    onBack()
                },
                onOpenOssLicenses = {
                    showAboutSheet = true
                    onBack()
                },
            )
        },
        safeModeRecoveryContent = {
            SafeModeRecoveryScreen(
                onClearVolatileCache = onClearVolatileCache,
                onResetToDefaultCatalog = onResetToDefaultCatalog,
                onCopySanitizedDiagnostics = onCopySanitizedDiagnostics,
                onRestartNormally = onRestartNormally,
            )
        },
    )
}

private fun persistAndApplyLayers(
    endpoint: String,
    layers: List<MapLayerConfig>,
    scope: CoroutineScope,
    store: OgcMapConfigurationStore,
) {
    LiveGeoRepository.configureOgcLayers(endpoint, layers)
    scope.launch {
        withContext(Dispatchers.IO) {
            store.save(OgcMapConfiguration(endpoint, layers))
        }
    }
}

private fun applyImportedPortableConfig(
    imported: PortableConfig,
    currentLayers: List<MapLayerConfig>,
    scope: CoroutineScope,
    store: OgcMapConfigurationStore,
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
                opacity = matched.opacity.coerceIn(0f, 1f),
            )
        } else {
            layer
        }
    }

    persistAndApplyLayers(primaryEndpoint.url, updatedLayers, scope, store)
}

private fun applyBasemapVisibility(
    style: Style,
    visible: Boolean,
    opacity: Float,
) {
    val visibilityValue = if (visible && opacity > 0.01f) Property.VISIBLE else Property.NONE
    style.layers.forEach { layer ->
        val id = layer.id
        val isGeoSweepOverlay = id.startsWith("geoauto-") ||
            id.startsWith("iem-nexrad-n0q") ||
            id.startsWith("ogc-tiles") ||
            id.startsWith("map_identify_crosshair")
        if (!isGeoSweepOverlay) {
            runCatching { layer.setProperties(PropertyFactory.visibility(visibilityValue)) }
        }
    }
}

private fun installMapOverlays(
    style: Style,
    state: LiveGeoState,
    showRangeRings: Boolean,
    isDarkTheme: Boolean,
    unitSystem: MeasurementSystem,
    overlayManager: LocationAndRangeOverlayManager,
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
            },
        )
    }
    overlayManager.installLayers(style)
    overlayManager.updateLocationAndRings(
        style = style,
        latitude = state.latitude,
        longitude = state.longitude,
        headingDegrees = state.fusedHeadingDegrees,
        showRings = showRangeRings,
        highContrastRings = false,
        isDarkTheme = isDarkTheme,
        isSignalLost = state.locationStale,
        unitSystem = unitSystem,
    )
}

private class StyleTemporalLayerPort(
    private val style: Style,
    private val radarColorMode: RadarColorMode,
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
                PropertyFactory.rasterFadeDuration(spec.rasterFadeDurationMs.toFloat()),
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
            PropertyFactory.rasterOpacity(opacity.coerceIn(0f, 1f)),
        )
    }

    override fun removeRasterFrame(sourceId: String, rasterLayerId: String) {
        runCatching { style.removeLayer(rasterLayerId) }
        runCatching { style.removeSource(sourceId) }
    }
}

private suspend fun createCurrentViewportOfflineRequest(
    name: String,
    map: MapLibreMap,
    styleUrl: String,
    minZoom: Double,
    maxZoom: Double,
    cacheableLayers: List<MapLayerConfig>,
): OfflineRegionRequest {
    val bounds = map.projection.visibleRegion.latLngBounds
    val styleJson = withContext(Dispatchers.IO) {
        AppServicesContainer.httpClient.newCall(
            Request.Builder().url(styleUrl).header("Accept", "application/json").build(),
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
            south = bounds.latitudeSouth.coerceIn(-85.0, 85.0),
            west = bounds.longitudeWest.coerceIn(-180.0, 180.0),
            north = bounds.latitudeNorth.coerceIn(-85.0, 85.0),
            east = bounds.longitudeEast.coerceIn(-180.0, 180.0),
        ),
        baseStyleJson = styleJson,
        baseStyleUrl = styleUrl,
        cacheableLayers = cacheableLayers.filter {
            it.enabled && it.cachePolicy == CachePolicy.OFFLINE_CACHEABLE
        },
        minZoom = minZoom,
        maxZoom = maxZoom,
    )
}

@Suppress("unused")
private fun showRadarDateTimePicker(
    context: Context,
    initial: Instant,
    onSelected: (Instant) -> Unit,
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
                true,
            ).show()
        },
        utc.year,
        utc.monthValue - 1,
        utc.dayOfMonth,
    ).apply {
        datePicker.minDate = IemRadarTimeline.ARCHIVE_START.toEpochMilli()
        datePicker.maxDate = System.currentTimeMillis()
    }.show()
}

private fun formatUtcHourMinute(instant: Instant): String =
    UTC_HM_FORMATTER.format(instant) + " UTC"

private fun hasLocationPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION,
    ) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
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

private val UTC_HM_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm", Locale.US).withZone(ZoneOffset.UTC)

private const val HEADING_COURSE_SPEED_MPS = 2.0f
private const val CAMERA_ANIMATION_MS = 700
private const val DEFAULT_FOLLOW_ZOOM = 11.5
private const val LIGHT_STYLE_URI = "https://tiles.openfreemap.org/styles/bright"
private const val DARK_STYLE_URI = "https://tiles.openfreemap.org/styles/dark"
