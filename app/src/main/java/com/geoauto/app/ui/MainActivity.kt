package com.geoauto.app.ui

import com.geoauto.app.R
import androidx.compose.ui.res.stringResource
import com.geoauto.app.BuildConfig
import android.Manifest
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ComponentCallbacks2
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.text.format.DateFormat
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.config.GeoSweepPreferencesStore
import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.config.NexradHistoryWindow
import com.geoauto.app.config.OgcMapConfiguration
import com.geoauto.app.config.OgcMapConfigurationStore
import com.geoauto.app.config.PortableConfig
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.data.LiveGeoState
import com.geoauto.app.data.network.OgcEndpointDiscoveryClient
import com.geoauto.app.diagnostics.BootHealth
import com.geoauto.app.diagnostics.DiagnosticsLogger
import com.geoauto.app.location.LocationForegroundService
import com.geoauto.app.map.ConusCoverageGuard
import com.geoauto.app.car.CarMotionPlaybackGate
import com.geoauto.app.map.LocationAndRangeOverlayManager
import com.geoauto.app.map.OgcLayerStyleController
import com.geoauto.app.map.RadarColorMode
import com.geoauto.app.map.RadarColorPalette
import com.geoauto.app.map.RadarColorPaletteRepository
import com.geoauto.app.map.RangeRingGeometryBuilder
import com.geoauto.app.networking.NetworkTransport
import com.geoauto.app.networking.SharedOkHttpFactory
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType
import com.geoauto.app.offline.OfflineBounds
import com.geoauto.app.offline.OfflineCacheManager
import com.geoauto.app.temporal.IemRadarTimeline
import com.geoauto.app.temporal.IemRadarWmsUrlBuilder
import com.geoauto.app.temporal.FrameAvailability
import com.geoauto.app.temporal.MapLibreTemporalLayerPort
import com.geoauto.app.temporal.OkHttpTemporalFramePreloader
import com.geoauto.app.temporal.PlaybackSpeed
import com.geoauto.app.temporal.PlaybackState
import com.geoauto.app.temporal.SliceErrorCategory
import com.geoauto.app.temporal.StaleDataPolicy
import com.geoauto.app.temporal.TemporalCollectionExtentClient
import com.geoauto.app.temporal.TemporalFramePreloader
import com.geoauto.app.temporal.TemporalLayerConfig
import com.geoauto.app.temporal.SlidingRasterFramePool
import com.geoauto.app.temporal.TemporalPlaybackController
import com.geoauto.app.temporal.TemporalRasterFrameSpec
import com.geoauto.app.temporal.TimeSliceHealthTracker
import com.geoauto.app.temporal.TimeSliceRetryCoordinator
import com.geoauto.app.ui.components.HudGlassCard
import com.geoauto.app.ui.components.RadarFreshnessStatus
import com.geoauto.app.ui.diagnostics.DiagnosticsSheet
import com.geoauto.app.ui.ftue.GeoSweepFtueOverlay
import com.geoauto.app.ui.identify.EdrTelemetryMapper
import com.geoauto.app.ui.identify.OgcPointIdentifySheet
import com.geoauto.app.ui.layers.OgcLayerManagerSheet
import com.geoauto.app.ui.map.MainMapHudScreen
import com.geoauto.app.ui.map.overlays.HudFeedAlertResolver
import com.geoauto.app.ui.map.overlays.HudFeedRawStatus
import com.geoauto.app.ui.map.MainMapHudUiState
import com.geoauto.app.ui.map.resolveFrameIndexForTimelinePosition
import com.geoauto.app.ui.map.resolveHudFreshness
import com.geoauto.app.ui.map.resolveTimelinePosition
import com.geoauto.app.ui.navigation.GeoSweepNavHost
import com.geoauto.app.ui.offline.OfflineBasemapsScreen
import com.geoauto.app.ui.ogc.CustomOgcServerScreen
import com.geoauto.app.ui.settings.SettingsAboutScreen
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.ThemeMode
import com.geoauto.app.widget.GeoMapAppWidgetReceiver
import com.geoauto.app.widget.WidgetSnapshotWorker
import com.geoauto.app.widget.WidgetViewportStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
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
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private var mapView: MapView? = null
    private var widgetLaunchTarget by mutableStateOf<WidgetLaunchTarget?>(null)
    private var deepLinkTarget by mutableStateOf<DeepLinkTarget?>(null)
    private var autoSetupHandoffNonce by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        BootHealth.recordUiLaunch(this)
        if (!BootHealth.safeMode) {
            MapLibre.getInstance(this)
            HttpRequestUtil.setOkHttpClient(AppServicesContainer.httpClient)
        }
        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }

        setContent {
            val context = LocalContext.current
            val preferencesStore = remember(context) {
                if (AppServicesContainer.isInitialized) {
                    AppServicesContainer.preferencesStore
                } else {
                    GeoSweepPreferencesStore(context)
                }
            }
            val storedThemeMode by preferencesStore.themeMode.collectAsState()
            val storedUnitSystem by preferencesStore.unitSystem.collectAsState()
            val storedNexradHistoryWindow by preferencesStore.nexradHistoryWindow.collectAsState()
            val mainViewModel: MainViewModel = viewModel()

            LaunchedEffect(storedThemeMode) {
                mainViewModel.setThemeMode(storedThemeMode)
            }
            LaunchedEffect(storedUnitSystem) {
                mainViewModel.setUnitSystem(storedUnitSystem)
            }
            LaunchedEffect(storedNexradHistoryWindow) {
                mainViewModel.setNexradHistoryWindow(storedNexradHistoryWindow)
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
                        lifecycleScope.launch(Dispatchers.IO) {
                            runCatching { SharedOkHttpFactory.sharedCache(this@MainActivity).evictAll() }
                            runCatching { OfflineCacheManager.clearEphemeralTileCache(this@MainActivity) }
                            if (AppServicesContainer.isInitialized) {
                                runCatching { AppServicesContainer.temporalFrameCache.clear() }
                            }
                        }
                    },
                    onResetToDefaultCatalog = {
                        lifecycleScope.launch(Dispatchers.IO) {
                            try {
                                OgcMapConfigurationStore(this@MainActivity).clear()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                // Best-effort recovery action.
                            }
                        }
                    },
                    onCopySanitizedDiagnostics = {
                        runCatching {
                            val rawText = AppServicesContainer.diagnosticsLogger.recentEvents()
                                .joinToString("\n")
                            val sanitizedText = DiagnosticsLogger.sanitizeSensitiveText(rawText)
                            val clip = ClipData.newPlainText("GeoSweep diagnostics", sanitizedText).apply {
                                description.extras = PersistableBundle().apply {
                                    putBoolean("android.content.extra.IS_SENSITIVE", true)
                                }
                            }
                            val clipboard = getSystemService(ClipboardManager::class.java)
                            clipboard?.setPrimaryClip(clip)
                        }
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
        val hasHandoffFlag = intent?.getBooleanExtra(GeoSweepFtueGate.EXTRA_AUTO_SETUP_HANDOFF, false) == true ||
            intent?.getBooleanExtra(EXTRA_AUTO_SETUP_HANDOFF_LEGACY, false) == true
        val handoffToken = intent?.getStringExtra(EXTRA_AUTO_SETUP_HANDOFF_TOKEN)
        if (hasHandoffFlag && handoffToken == INTERNAL_HANDOFF_TOKEN) {
            autoSetupHandoffNonce += 1
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        mapView?.onSaveInstanceState(outState)
        super.onSaveInstanceState(outState)
    }

    companion object {
        private const val EXTRA_AUTO_SETUP_HANDOFF_LEGACY = "app.geosweep.extra.AUTO_SETUP_HANDOFF"
        internal const val EXTRA_AUTO_SETUP_HANDOFF_TOKEN = "app.geosweep.extra.AUTO_SETUP_HANDOFF_TOKEN"
        internal val INTERNAL_HANDOFF_TOKEN: String = UUID.randomUUID().toString()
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
    val savedNexradHistoryWindowName by mainViewModel.nexradHistoryWindowName.collectAsState()
    val isIdentifyModeActive by mainViewModel.isIdentifyModeActive.collectAsState()
    val dismissedFeedAlertKeysList by mainViewModel.dismissedFeedAlertKeys.collectAsState()
    val dismissedFeedAlertKeys = remember(dismissedFeedAlertKeysList) {
        dismissedFeedAlertKeysList.toSet()
    }
    val keepScreenOn by mainViewModel.keepScreenOn.collectAsState()

    val unitSystem = remember(savedUnitSystemName) {
        MeasurementSystem.entries.firstOrNull { it.name == savedUnitSystemName } ?: MeasurementSystem.IMPERIAL
    }
    val nexradHistoryWindow = remember(savedNexradHistoryWindowName) {
        NexradHistoryWindow.fromName(savedNexradHistoryWindowName)
    }
    val latestNexradHistoryWindow = rememberUpdatedState(nexradHistoryWindow)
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
    val isOfflineFlow = remember {
        AppServicesContainer.networkMonitor.state
            .map { it.transport == NetworkTransport.OFFLINE }
            .distinctUntilChanged()
    }
    val isOffline by isOfflineFlow.collectAsState(
        initial = AppServicesContainer.networkMonitor.state.value.transport == NetworkTransport.OFFLINE,
    )
    val activeBackoff by SharedOkHttpFactory.fairUseBackoffInterceptor.activeCooldown.collectAsState()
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
    var pendingAutoPlay by remember { mutableStateOf(false) }
    var temporalPlaybackController by remember {
        mutableStateOf<TemporalPlaybackController?>(null)
    }
    val initialCameraPosition = remember(context) {
        val initLat = widgetTarget?.latitude
            ?: deepLinkTarget?.latitude
            ?: savedCameraLat?.takeIf { state.hasGpsFix }
            ?: state.latitude
        val initLon = widgetTarget?.longitude
            ?: deepLinkTarget?.longitude
            ?: savedCameraLon?.takeIf { state.hasGpsFix }
            ?: state.longitude
        val initZoom = widgetTarget?.zoom
            ?: deepLinkTarget?.zoom
            ?: ringsFitZoomForMetrics(
                widthPixels = context.resources.displayMetrics.widthPixels,
                heightPixels = context.resources.displayMetrics.heightPixels,
                density = context.resources.displayMetrics.density,
                latitude = initLat,
                unitSystem = unitSystem,
            )
        CameraPosition.Builder()
            .target(LatLng(initLat, initLon))
            .zoom(initZoom)
            .build()
    }
    val mapView = remember(context) {
        val mapOptions = MapLibreMapOptions.createFromAttributes(context)
            .compassEnabled(false)
            .logoEnabled(false)
            .camera(initialCameraPosition)
        MapView(context, mapOptions).also { view ->
            view.onCreate(savedInstanceState)
            onMapViewCreated(view)
        }
    }
    var mapListenersAttached by remember(mapView) { mutableStateOf(false) }
    var mapViewDisposed by remember(mapView) { mutableStateOf(false) }
    var styleLoadGeneration by remember(mapView) { mutableIntStateOf(0) }
    var styleRetryNonce by remember(mapView) { mutableIntStateOf(0) }
    var styleLoadRetries by remember(mapView) { mutableIntStateOf(0) }
    var styleRetryJob by remember(mapView) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var endpointCheckJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var endpointCheckGeneration by remember { mutableIntStateOf(0) }
    var onStopWidgetRefreshJob by remember(mapView) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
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
    var nexradEnabled by remember { mutableStateOf(preferencesStore.nexradEnabled.value) }
    var nexradOpacity by remember { mutableFloatStateOf(preferencesStore.nexradOpacity.value) }
    var basemapEnabled by remember { mutableStateOf(preferencesStore.basemapEnabled.value) }
    var basemapOpacity by remember { mutableFloatStateOf(preferencesStore.basemapOpacity.value) }

    var showOgcLayerManager by remember { mutableStateOf(false) }
    var showNetworkDiagnostics by remember { mutableStateOf(false) }
    val diagnosticsAlertDismissController = remember {
        com.geoauto.app.ui.diagnostics.DiagnosticsAlertDismissController()
    }
    var showAboutSheet by remember { mutableStateOf(false) }
    var showIdentifySheet by remember { mutableStateOf(false) }
    var identifyCoords by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var identifyRequestId by remember { mutableLongStateOf(0L) }
    var capturedOfflineBounds by remember { mutableStateOf<OfflineBounds?>(null) }

    var playbackLayer by remember {
        mutableStateOf(
            when (preferencesStore.activePlaybackLayerName.value) {
                GeoSweepPreferencesStore.PLAYBACK_LAYER_OBSERVATIONS -> TemporalPlaybackLayer.OBSERVATIONS
                else -> TemporalPlaybackLayer.RADAR_LIVE
            },
        )
    }
    var radarHistoryEnd by remember {
        mutableStateOf(IemRadarTimeline.liveEndFromDeviceClock(Instant.now(), SharedOkHttpFactory.serverClockOffsetMs()))
    }
    var radarHistoryHours by remember { mutableIntStateOf(6) }
    var lockedCameraBearing by remember { mutableFloatStateOf(0f) }
    var hasStartedRadarPlayback by remember { mutableStateOf(false) }
    var updateAvailableBanner by remember { mutableStateOf(false) }
    var mapTileErrorBanner by remember { mutableStateOf<String?>(null) }
    var playbackRetryNonce by remember { mutableIntStateOf(0) }
    var catalogSource by remember { mutableStateOf<com.geoauto.app.catalog.CatalogSource?>(null) }
    var catalogVersion by remember { mutableStateOf("bundled") }
    var catalogLayers by remember { mutableStateOf<List<com.geoauto.app.catalog.CatalogLayer>>(emptyList()) }
    val activeTemporalOverlayIds by preferencesStore.activeTemporalOverlayIds.collectAsState()
    val temporalOverlayOpacity by preferencesStore.temporalOverlayOpacity.collectAsState()
    var appliedTemporalOverlayIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isCheckingEndpoints by remember { mutableStateOf(false) }
    var endpointCheckMessage by remember { mutableStateOf<String?>(null) }
    var currentZoom by remember { mutableStateOf(initialCameraPosition.zoom) }
    var cameraProjectionTick by remember { mutableLongStateOf(0L) }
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
        showIdentifySheet = true
        latestActiveStyle.value?.takeIf { it.isFullyLoaded }?.let { style ->
            locationOverlayManager.updateIdentifyCrosshair(style, lat, lon)
        }
        identifyRequestId = LiveGeoRepository.identifyAt(lon, lat)
    }

    LaunchedEffect(activeBackoff) {
        if (activeBackoff == null) {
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
            catalogVersion = result.catalog.catalogVersion
            catalogLayers = result.catalog.layers
            if (result.updateRequired) {
                updateAvailableBanner = true
            }
        }
    }

    DisposableEffect(context) {
        val appContext = context.applicationContext
        val trimCallbacks = object : ComponentCallbacks2 {
            // Android 13 and earlier still deliver foreground memory-pressure callbacks.
            @Suppress("DEPRECATION")
            override fun onTrimMemory(level: Int) {
                if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
                    (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                        level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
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
            onStopWidgetRefreshJob?.cancel()
            onStopWidgetRefreshJob = null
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
            if (!AppServicesContainer.renderSurfaceArbiter.isCarSurfaceActive.value) {
                compositionScope.launch {
                    temporalPlaybackController?.onMemoryOrThermalPressure(severe = false)
                }
            }
        }

        fun onPause() {
            if (resumed) {
                mapView.onPause()
                resumed = false
            }
        }

        fun onStop() {
            temporalPlaybackController?.pause()
            if (AppServicesContainer.renderSurfaceArbiter.isCarSurfaceActive.value) {
                compositionScope.launch {
                    temporalPlaybackController?.onMemoryOrThermalPressure(severe = true)
                }
            }
            val lastMapTarget = mapLibreMap?.cameraPosition?.target
            val fallbackLat = lastMapTarget?.latitude ?: savedCameraLat
            val fallbackLon = lastMapTarget?.longitude ?: savedCameraLon
            if (started) {
                mapView.onStop()
                started = false
            }
            LiveGeoRepository.releaseLocationUpdates(ownerToken)
            val appCtx = context.applicationContext
            if (WidgetSnapshotWorker.hasInstalledWidgets(appCtx)) {
                onStopWidgetRefreshJob?.cancel()
                onStopWidgetRefreshJob = compositionScope.launch(Dispatchers.IO) {
                    if (fallbackLat != null && fallbackLon != null) {
                        runCatching {
                            WidgetViewportStore.recordAppFallbackCenter(appCtx, fallbackLat, fallbackLon)
                        }
                    }
                    WidgetSnapshotWorker.refreshNow(appCtx)
                }
            }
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
            styleRetryJob?.cancel()
            styleRetryJob = null
            endpointCheckJob?.cancel()
            endpointCheckJob = null
            onStopWidgetRefreshJob?.cancel()
            onStopWidgetRefreshJob = null
            mapViewDisposed = true
            onMapViewDisposed(mapView)
        }
    }

    LaunchedEffect(useDarkTheme) {
        styleRetryJob?.cancel()
        styleRetryJob = null
        styleLoadRetries = 0
    }

    LaunchedEffect(mapLibreMap, useDarkTheme, styleRetryNonce) {
        val map = mapLibreMap ?: return@LaunchedEffect
        val styleUri = if (useDarkTheme) DARK_STYLE_URI else LIGHT_STYLE_URI
        val requestGeneration = ++styleLoadGeneration
        styleRetryJob?.cancel()
        styleRetryJob = null
        activeStyle = null
        map.setStyle(Style.Builder().fromUri(styleUri)) { style ->
            if (requestGeneration != styleLoadGeneration || mapViewDisposed) return@setStyle
            styleLoadRetries = 0
            styleRetryJob?.cancel()
            styleRetryJob = null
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

    LaunchedEffect(activeStyle) {
        appliedTemporalOverlayIds = emptySet()
    }

    LaunchedEffect(activeStyle, activeTemporalOverlayIds, catalogLayers, temporalOverlayOpacity) {
        val style = activeStyle?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        val desiredLayers = catalogLayers.filter { layer ->
            layer.id != "iem-nexrad-n0q" &&
                layer.id in activeTemporalOverlayIds &&
                layer.protocol.equals("XYZ_TEMPORAL", ignoreCase = true) &&
                layer.tileUrlTemplate?.startsWith("https://", ignoreCase = true) == true
        }
        val desiredIds = desiredLayers.map { it.id }.toSet()

        (appliedTemporalOverlayIds - desiredIds).forEach { id ->
            val layerId = "geoauto-catalog-temporal-$id-layer"
            val sourceId = "geoauto-catalog-temporal-$id-source"
            if (style.getLayer(layerId) != null) style.removeLayer(layerId)
            if (style.getSource(sourceId) != null) style.removeSource(sourceId)
        }

        val anchorId = when {
            style.getLayer("geoauto-range-rings-casing") != null -> "geoauto-range-rings-casing"
            style.getLayer("geoauto-range-rings-line") != null -> "geoauto-range-rings-line"
            else -> null
        }

        desiredLayers.forEach { preset ->
            val template = preset.tileUrlTemplate ?: return@forEach
            val layerId = "geoauto-catalog-temporal-${preset.id}-layer"
            val sourceId = "geoauto-catalog-temporal-${preset.id}-source"
            val effectiveOpacity = temporalOverlayOpacity.coerceIn(0f, 1f)
            if (style.getSource(sourceId) == null) {
                val tileSet = org.maplibre.android.style.sources.TileSet("2.2.0", template).apply {
                    minZoom = 0f
                    maxZoom = SlidingRasterFramePool.RADAR_MAX_ZOOM
                }
                style.addSource(org.maplibre.android.style.sources.RasterSource(sourceId, tileSet, 256))
            }
            val existingLayer = style.getLayer(layerId) as? RasterLayer
            if (existingLayer == null) {
                val rasterLayer = RasterLayer(layerId, sourceId).apply {
                    setProperties(PropertyFactory.rasterOpacity(effectiveOpacity))
                }
                if (anchorId != null) {
                    style.addLayerBelow(rasterLayer, anchorId)
                } else {
                    style.addLayer(rasterLayer)
                }
            } else {
                existingLayer.setProperties(PropertyFactory.rasterOpacity(effectiveOpacity))
            }
        }

        appliedTemporalOverlayIds = desiredIds
    }

    val obsTemplateForPlayback = if (playbackLayer == TemporalPlaybackLayer.OBSERVATIONS) {
        state.ogcLayers.firstOrNull { it.enabled }?.urlTemplate
            ?.takeIf { it.contains("{z}") && it.contains("{y}") && it.contains("{x}") }
            ?: state.ogcTileTemplateUrl
    } else {
        null
    }

    LaunchedEffect(
        activeStyle,
        state.ogcTileTemplateUrl,
        obsTemplateForPlayback,
        compositionScope,
        playbackLayer,
        radarHistoryEnd,
        radarHistoryHours,
        playbackRetryNonce,
        nexradEnabled,
    ) {
        val style = activeStyle?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        val basePreloader = OkHttpTemporalFramePreloader(
            httpClient = AppServicesContainer.httpClient,
            probeBboxProvider = {
                val target = mapLibreMap?.cameraPosition?.target
                val lat = target?.latitude ?: latestState.value.latitude
                val lon = target?.longitude ?: latestState.value.longitude
                OkHttpTemporalFramePreloader.bboxForLatLon(lat, lon)
            },
            probeTileProvider = { layer ->
                val target = mapLibreMap?.cameraPosition?.target
                val lat = target?.latitude ?: latestState.value.latitude
                val lon = target?.longitude ?: latestState.value.longitude
                val zoom = (mapLibreMap?.cameraPosition?.zoom ?: 7.0).toInt().coerceIn(0, 12)
                if (layer.probeTile.z == 0 && layer.probeTile.x == 0 && layer.probeTile.y == 0) {
                    OkHttpTemporalFramePreloader.tileForLatLon(lat, lon, zoom)
                } else {
                    layer.probeTile
                }
            },
        )
        val controller = TemporalPlaybackController(
            scope = compositionScope,
            layerPort = StyleTemporalLayerPort(style, radarColorMode),
            preloader = TemporalFramePreloader { layer, frame ->
                val availability = basePreloader.preload(layer, frame)
                if (AppServicesContainer.isInitialized) {
                    when (availability) {
                        FrameAvailability.MISSING -> AppServicesContainer.timeSliceHealthTracker
                            .onSlicePreflightUnavailable(frame.timestamp.toEpochMilli(), SliceErrorCategory.MISSING_SCAN)
                        FrameAvailability.FAILED -> AppServicesContainer.timeSliceHealthTracker
                            .onSlicePreflightUnavailable(frame.timestamp.toEpochMilli(), SliceErrorCategory.IO_EXCEPTION)
                        FrameAvailability.AVAILABLE -> Unit
                    }
                }
                availability
            },
            frameCacheIndex = if (AppServicesContainer.isInitialized) AppServicesContainer.temporalFrameCache else null,
        )
        try {
            if (playbackLayer == TemporalPlaybackLayer.OBSERVATIONS) {
                val obsTemplate = state.ogcLayers.firstOrNull { it.enabled }?.urlTemplate
                    ?.takeIf { it.contains("{z}") && it.contains("{y}") && it.contains("{x}") }
                    ?: state.ogcTileTemplateUrl
                if (obsTemplate.contains("{z}") && obsTemplate.contains("{y}") && obsTemplate.contains("{x}")) {
                    controller.loadFromCollection(
                        config = TemporalLayerConfig(
                            layerId = "geoauto-observations",
                            layerName = "Observations",
                            tileUrlTemplate = obsTemplate,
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
                }
            } else if (nexradEnabled) {
                val end = if (playbackLayer == TemporalPlaybackLayer.RADAR_LIVE) {
                    IemRadarTimeline.liveEndFromDeviceClock(Instant.now(), SharedOkHttpFactory.serverClockOffsetMs())
                } else {
                    radarHistoryEnd
                }
                val window = if (playbackLayer == TemporalPlaybackLayer.RADAR_LIVE) {
                    latestNexradHistoryWindow.value.duration
                } else {
                    Duration.ofHours(radarHistoryHours.toLong().coerceIn(1L, 6L))
                }
                val timestamps = IemRadarTimeline.range(end, window)
                if (AppServicesContainer.isInitialized && timestamps.isNotEmpty()) {
                    val latestEpoch = timestamps.last().toEpochMilli()
                    val activeEpochs = timestamps.map { it.toEpochMilli() }
                    val historyEpochs = TimeSliceHealthTracker.generateAlignedEpochs(
                        latestAlignedEpochMillis = latestEpoch,
                        sliceCount = (6 * 60) / 5,
                        cadenceMinutes = 5,
                    )
                    AppServicesContainer.timeSliceHealthTracker.configureTimeline(
                        layerTitle = if (playbackLayer == TemporalPlaybackLayer.RADAR_HISTORICAL) {
                            "NEXRAD Archive (${radarHistoryHours}h)"
                        } else {
                            "NEXRAD Base Reflectivity"
                        },
                        cadenceMinutes = 5,
                        history6hEpochsUtc = historyEpochs,
                        activeWindowEpochsUtc = activeEpochs,
                        activePlaybackEpochUtc = latestEpoch,
                    )
                }
                controller.loadTimeline(
                    config = TemporalLayerConfig(
                        layerId = "iem-nexrad-n0q",
                        layerName = "IEM NEXRAD N0Q",
                        tileUrlTemplate = IemRadarWmsUrlBuilder.ENDPOINT,
                        cadence = IemRadarTimeline.CADENCE,
                        maxFrames = 73,
                        opacity = nexradOpacity,
                        wmsTimeParameter = true,
                    ),
                    now = end,
                    observedTimestamps = timestamps,
                )
            }
            val loadedTimestamps = controller.state.value.timestamps
            if (loadedTimestamps.isNotEmpty()) {
                val restoredIndex = if (playbackLayer == TemporalPlaybackLayer.RADAR_LIVE) {
                    null
                } else {
                    savedTimestampIso?.let { iso ->
                        loadedTimestamps.indexOfFirst { it.toString() == iso }.takeIf { it >= 0 }
                    }
                }
                controller.seekTo(restoredIndex ?: loadedTimestamps.lastIndex)
            }
            temporalPlaybackController = controller
            if (pendingAutoPlay) {
                pendingAutoPlay = false
                val currentState = latestState.value
                val movingNow = currentState.hasGpsFix && CarMotionPlaybackGate.evaluateIsMoving(
                    speedMps = currentState.speedMps,
                    enforceParkGate = BuildConfig.ENFORCE_CAR_PARK_GATE,
                )
                if (!movingNow && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    controller.play()
                }
            }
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

    LaunchedEffect(
        temporalPlaybackController,
        nexradEnabled,
        nexradOpacity,
    ) {
        val controller = temporalPlaybackController ?: return@LaunchedEffect
        if (!nexradEnabled) {
            controller.pause()
            controller.setOpacity(0f)
        } else {
            controller.setOpacity(nexradOpacity)
        }
    }

    LaunchedEffect(temporalPlaybackState.currentFrameIndex, temporalPlaybackState.timestamps) {
        val currentTs = temporalPlaybackState.currentTimestamp
        if (currentTs != null) {
            mainViewModel.updateSelectedTimestampIso(currentTs.toString())
            if (AppServicesContainer.isInitialized) {
                AppServicesContainer.timeSliceHealthTracker.updateActivePlaybackFrame(currentTs.toEpochMilli())
            }
        }
    }

    LaunchedEffect(
        temporalPlaybackState.timestamps,
        playbackLayer,
        nexradEnabled,
        nexradHistoryWindow,
        radarHistoryEnd,
        radarHistoryHours,
    ) {
        if (!AppServicesContainer.isInitialized) return@LaunchedEffect
        val tracker = AppServicesContainer.timeSliceHealthTracker
        val isTemporalActive = nexradEnabled || playbackLayer == TemporalPlaybackLayer.OBSERVATIONS
        val activeTimestamps = temporalPlaybackState.timestamps
        if (!isTemporalActive || activeTimestamps.isEmpty()) {
            tracker.configureTimeline(
                layerTitle = if (playbackLayer == TemporalPlaybackLayer.OBSERVATIONS) {
                    "Observations"
                } else {
                    "NEXRAD Base Reflectivity"
                },
                cadenceMinutes = if (playbackLayer == TemporalPlaybackLayer.OBSERVATIONS) 10 else 5,
                history6hEpochsUtc = emptyList(),
                activeWindowEpochsUtc = emptyList(),
                activePlaybackEpochUtc = null,
            )
            return@LaunchedEffect
        }
        val cadenceMinutes = if (playbackLayer == TemporalPlaybackLayer.OBSERVATIONS) 10 else 5
        val layerTitle = when (playbackLayer) {
            TemporalPlaybackLayer.OBSERVATIONS -> "OGC Observations"
            TemporalPlaybackLayer.RADAR_HISTORICAL -> "NEXRAD Archive (${radarHistoryHours}h)"
            TemporalPlaybackLayer.RADAR_LIVE -> "NEXRAD Base Reflectivity"
        }
        val latestEpoch = activeTimestamps.last().toEpochMilli()
        val activeEpochs = activeTimestamps.map { it.toEpochMilli() }
        val historyEpochs = if (playbackLayer == TemporalPlaybackLayer.OBSERVATIONS) {
            activeEpochs
        } else {
            val archiveCount = (6 * 60) / cadenceMinutes // 72 five-minute slices
            TimeSliceHealthTracker.generateAlignedEpochs(
                latestAlignedEpochMillis = latestEpoch,
                sliceCount = archiveCount,
                cadenceMinutes = cadenceMinutes,
            )
        }
        tracker.configureTimeline(
            layerTitle = layerTitle,
            cadenceMinutes = cadenceMinutes,
            history6hEpochsUtc = historyEpochs,
            activeWindowEpochsUtc = activeEpochs,
            activePlaybackEpochUtc = temporalPlaybackState.currentTimestamp?.toEpochMilli() ?: latestEpoch,
        )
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

    LaunchedEffect(
        lifecycleOwner,
        playbackLayer,
        temporalPlaybackController,
        nexradEnabled,
        nexradOpacity,
        nexradHistoryWindow,
    ) {
        if (playbackLayer != TemporalPlaybackLayer.RADAR_LIVE || !nexradEnabled) {
            return@LaunchedEffect
        }
        val controller = temporalPlaybackController ?: return@LaunchedEffect
        val radarConfig = TemporalLayerConfig(
            layerId = "iem-nexrad-n0q",
            layerName = "IEM NEXRAD N0Q",
            tileUrlTemplate = IemRadarWmsUrlBuilder.ENDPOINT,
            cadence = IemRadarTimeline.CADENCE,
            maxFrames = 73,
            opacity = nexradOpacity,
            wmsTimeParameter = true,
        )
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                controller.refreshTimeline(
                    radarConfig,
                    IemRadarTimeline.range(
                        IemRadarTimeline.liveEndFromDeviceClock(Instant.now(), SharedOkHttpFactory.serverClockOffsetMs()),
                        nexradHistoryWindow.duration,
                    ),
                )
                delay(60 * 1_000L)
            }
        }
    }

    var hasCenteredOnFirstFix by remember { mutableStateOf(false) }

    LaunchedEffect(
        mapLibreMap,
        cameraFollowMode,
        state.latitude,
        state.longitude,
        state.hasGpsFix,
        state.hasCachedLocation,
        state.fusedHeadingDegrees.takeIf { state.speedMps >= HEADING_COURSE_SPEED_MPS },
    ) {
        val map = mapLibreMap ?: return@LaunchedEffect
        if ((!state.hasGpsFix && !state.hasCachedLocation) || cameraFollowMode == CameraFollowMode.FREE_PAN) {
            return@LaunchedEffect
        }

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
        if (!hasCenteredOnFirstFix) {
            // First fix: frame all three range rings cleanly without repeated zoom animations.
            hasCenteredOnFirstFix = true
            val fitZoom = ringsFitZoom(mapView, state.latitude, unitSystem)
            val liveZoom = map.cameraPosition.zoom
            val zoom = if (kotlin.math.abs(liveZoom - fitZoom) > 0.35) fitZoom else liveZoom
            currentZoom = zoom
            map.cancelTransitions()
            map.moveCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(state.latitude, state.longitude))
                        .zoom(zoom)
                        .bearing(bearing.toDouble())
                        .build(),
                ),
            )
            return@LaunchedEffect
        }
        // Follow updates keep the user's current zoom and only glide target/bearing, so the
        // camera never pumps the zoom level in and out on each location update.
        map.easeCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(LatLng(state.latitude, state.longitude))
                    .zoom(map.cameraPosition.zoom)
                    .bearing(bearing.toDouble())
                    .build(),
            ),
            CAMERA_ANIMATION_MS,
            false,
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

    var pendingDeepLinkEndpoint by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        AppServicesContainer.renderSurfaceArbiter.isCarSurfaceActive.collect { carActive ->
            if (!carActive) {
                temporalPlaybackController?.onMemoryOrThermalPressure(severe = false)
            }
        }
    }

    LaunchedEffect(mapLibreMap, deepLinkTarget) {
        val target = deepLinkTarget ?: return@LaunchedEffect
        target.radarColorMode?.let { mode ->
            // Apply color mode for this session without silently overwriting persisted user preference.
            radarColorMode = mode
        }
        when (target.playbackMode) {
            "observations" -> {
                playbackLayer = TemporalPlaybackLayer.OBSERVATIONS
                preferencesStore.setActivePlaybackLayerName(TemporalPlaybackLayer.OBSERVATIONS.name)
            }
            "radar_historical" -> playbackLayer = TemporalPlaybackLayer.RADAR_HISTORICAL
            "radar_live" -> {
                playbackLayer = TemporalPlaybackLayer.RADAR_LIVE
                preferencesStore.setActivePlaybackLayerName(TemporalPlaybackLayer.RADAR_LIVE.name)
            }
        }
        if (target.presetId == "iem-nexrad-n0q") {
            playbackLayer = TemporalPlaybackLayer.RADAR_LIVE
            preferencesStore.setActivePlaybackLayerName(TemporalPlaybackLayer.RADAR_LIVE.name)
        }
        target.ogcEndpoint?.let { endpoint ->
            pendingDeepLinkEndpoint = endpoint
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
        currentZoom,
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
            zoom = currentZoom,
            showRingLabels = false,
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

            var hudClockNow by remember { mutableStateOf(Instant.now()) }
            LaunchedEffect(lifecycleOwner) {
                lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    while (isActive) {
                        hudClockNow = Instant.now()
                        delay(15_000L)
                    }
                }
            }

            val serverClockOffsetMs = SharedOkHttpFactory.serverClockOffsetMs()
            val timelineAnchorNow = hudClockNow.plusMillis(serverClockOffsetMs)
            val timelineAnchorEnd: Instant? = when (playbackLayer) {
                TemporalPlaybackLayer.RADAR_LIVE,
                TemporalPlaybackLayer.OBSERVATIONS -> timelineAnchorNow
                TemporalPlaybackLayer.RADAR_HISTORICAL -> null
            }
            val timelineWindowDuration: Duration? = when (playbackLayer) {
                TemporalPlaybackLayer.RADAR_LIVE -> nexradHistoryWindow.duration
                TemporalPlaybackLayer.OBSERVATIONS -> {
                    val ts = temporalPlaybackState.timestamps
                    if (ts.size >= 2) {
                        Duration.between(ts.first(), ts.last()).coerceAtLeast(Duration.ofMinutes(15))
                    } else {
                        Duration.ofHours(6)
                    }
                }
                TemporalPlaybackLayer.RADAR_HISTORICAL -> null
            }
            val totalFrames = temporalPlaybackState.timestamps.size
            val minPlayablePosition = if (totalFrames <= 1) {
                0f
            } else {
                val firstPlayable = temporalPlaybackState.firstPlayableFrameIndex ?: (totalFrames - 1)
                resolveTimelinePosition(
                    timestamps = temporalPlaybackState.timestamps,
                    frameIndex = firstPlayable,
                    anchorEnd = timelineAnchorEnd,
                    windowDuration = timelineWindowDuration,
                )
            }
            val timelinePosition = if (totalFrames == 0) {
                1f
            } else {
                resolveTimelinePosition(
                    timestamps = temporalPlaybackState.timestamps,
                    frameIndex = temporalPlaybackState.currentFrameIndex,
                    anchorEnd = timelineAnchorEnd,
                    windowDuration = timelineWindowDuration,
                ).coerceIn(minPlayablePosition, 1f)
            }
            val activeFrameTs = temporalPlaybackState.currentTimestamp
            val latestAvailableTs = temporalPlaybackState.latestAvailableTimestamp
            val hasMissingLatestData = temporalPlaybackState.hasMissingLatestData
            val latestFrameTs = latestAvailableTs
            val freshnessDisplay = remember(
                isOffline,
                hasMissingLatestData,
                activeFrameTs,
                latestFrameTs,
                serverClockOffsetMs,
                hudClockNow,
                context,
            ) {
                resolveHudFreshness(
                    isOffline = isOffline,
                    hasMissingLatestData = hasMissingLatestData,
                    activeFrameTs = activeFrameTs,
                    latestFrameTs = latestFrameTs,
                    serverClockOffsetMs = serverClockOffsetMs,
                    now = hudClockNow,
                    formatTime = { ts -> formatLocalHourMinute(context, ts) },
                )
            }
            val freshnessStatus = freshnessDisplay.status
            val timestampLabel = freshnessDisplay.timestampLabel
            LaunchedEffect(freshnessStatus, timestampLabel) {
                if (!AppServicesContainer.isInitialized) return@LaunchedEffect
                val isStale = freshnessStatus != RadarFreshnessStatus.LIVE
                val badgeLabel = when (freshnessStatus) {
                    RadarFreshnessStatus.LIVE -> "LIVE"
                    RadarFreshnessStatus.OFFLINE -> "OFFLINE"
                    RadarFreshnessStatus.STALE -> {
                        val trimmed = timestampLabel.trim()
                        if (trimmed.isNotEmpty() && !trimmed.equals("LIVE", ignoreCase = true)) {
                            "STALE $trimmed"
                        } else {
                            "STALE"
                        }
                    }
                }
                AppServicesContainer.timeSliceHealthTracker.updateFreshness(
                    statusPillLabel = badgeLabel,
                    isStale = isStale,
                )
            }

            val timelineTicks = remember(
                playbackLayer,
                nexradHistoryWindow,
                radarHistoryHours,
                temporalPlaybackState.timestamps,
            ) {
                when {
                    playbackLayer == TemporalPlaybackLayer.RADAR_LIVE -> nexradHistoryWindow.timelineTicks()
                    playbackLayer == TemporalPlaybackLayer.RADAR_HISTORICAL -> {
                        val totalMin = radarHistoryHours.coerceIn(1, 6) * 60L
                        listOf(
                            formatTimelineOffset(-totalMin),
                            formatTimelineOffset(-totalMin * 2L / 3L),
                            formatTimelineOffset(-totalMin / 3L),
                            "Now",
                        )
                    }
                    else -> {
                        val timestamps = temporalPlaybackState.timestamps
                        if (timestamps.size >= 2) {
                            val totalMin = Duration.between(timestamps.first(), timestamps.last()).toMinutes().coerceAtLeast(15L)
                            listOf(
                                formatTimelineOffset(-totalMin),
                                formatTimelineOffset(-totalMin * 2L / 3L),
                                formatTimelineOffset(-totalMin / 3L),
                                "Now",
                            )
                        } else {
                            listOf("-6h", "-4h", "-2h", "Now")
                        }
                    }
                }
            }

            val isVehicleMoving = state.hasGpsFix && CarMotionPlaybackGate.evaluateIsMoving(
                speedMps = state.speedMps,
                enforceParkGate = BuildConfig.ENFORCE_CAR_PARK_GATE,
            )
            LaunchedEffect(isVehicleMoving, temporalPlaybackState.isPlaying) {
                if (isVehicleMoving && temporalPlaybackState.isPlaying) {
                    temporalPlaybackController?.pause()
                }
            }

            val activeTileErrorMessage = temporalTileError ?: mapTileErrorBanner
            val failedTileIsoTimestamp = when {
                temporalTileError?.startsWith("Tile frame unavailable at ") == true ->
                    temporalTileError!!.removePrefix("Tile frame unavailable at ").trim()
                temporalTileError != null -> "tile_error"
                mapTileErrorBanner != null -> "map_tile_error"
                else -> null
            }
            val failedTileReason = when {
                temporalTileError?.startsWith("Tile frame unavailable at ") == true -> null
                activeTileErrorMessage != null -> activeTileErrorMessage
                else -> null
            }
            val feedRawStatus = HudFeedRawStatus(
                rateLimitRemainingSeconds = rateLimitRetrySeconds,
                rateLimitWindowId = if (rateLimitRetrySeconds != null && rateLimitRetrySeconds!! > 0) {
                    activeBackoff?.retryUntilEpochMs
                } else {
                    null
                },
                failedTileIsoTimestamp = failedTileIsoTimestamp,
                failedTileReason = failedTileReason,
                isWaitingForRadar = !isOffline && hasMissingLatestData,
                dismissedKeys = dismissedFeedAlertKeys,
            )
            val resolvedFeedStatus = remember(feedRawStatus) {
                HudFeedAlertResolver.resolve(feedRawStatus)
            }
            LaunchedEffect(
                rateLimitRetrySeconds,
                activeBackoff?.retryUntilEpochMs,
                failedTileIsoTimestamp,
                isOffline,
                hasMissingLatestData,
            ) {
                val pruned = HudFeedAlertResolver.pruneStaleDismissKeys(
                    dismissedKeys = dismissedFeedAlertKeys,
                    raw = feedRawStatus,
                )
                if (pruned != dismissedFeedAlertKeys) {
                    mainViewModel.setDismissedFeedAlertKeys(pruned)
                }
            }

            val isFollowModeActive = cameraFollowMode != CameraFollowMode.FREE_PAN
            val canZoomIn = currentZoom < 21.5
            val canZoomOut = currentZoom > 1.5
            val showCudLegend = radarColorMode == RadarColorMode.CUD_COLORBLIND_SAFE && nexradEnabled
            val playbackSpeedLabel = "${temporalPlaybackState.playbackSpeed.multiplier.toInt()}x"
            val lastFixLabel = remember(state.locationStale, state.lastFixTimestampMs, context) {
                if (state.locationStale && state.lastFixTimestampMs > 0L) {
                    formatLocalHourMinute(context, Instant.ofEpochMilli(state.lastFixTimestampMs))
                } else {
                    null
                }
            }
            val hudState = remember(
                freshnessStatus,
                timestampLabel,
                showRangeRings,
                isFollowModeActive,
                isIdentifyModeActive,
                temporalPlaybackState.isPlaying,
                timelinePosition,
                minPlayablePosition,
                timelineTicks,
                canZoomIn,
                canZoomOut,
                resolvedFeedStatus,
                showCudLegend,
                state.locationStale,
                lastFixLabel,
                playbackSpeedLabel,
                isVehicleMoving,
            ) {
                MainMapHudUiState(
                    freshnessStatus = freshnessStatus,
                    timestampLabel = timestampLabel,
                    isRangeRingsEnabled = showRangeRings,
                    isFollowModeActive = isFollowModeActive,
                    isIdentifyModeActive = isIdentifyModeActive,
                    isPlaying = temporalPlaybackState.isPlaying,
                    timelinePosition = timelinePosition,
                    minPlayablePosition = minPlayablePosition,
                    timelineTicks = timelineTicks,
                    canZoomIn = canZoomIn,
                    canZoomOut = canZoomOut,
                    feedStatus = resolvedFeedStatus,
                    showCudLegend = showCudLegend,
                    isSignalLost = state.locationStale,
                    lastFixLabel = lastFixLabel,
                    playbackSpeedLabel = playbackSpeedLabel,
                    isVehicleMoving = isVehicleMoving,
                )
            }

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
                        val nextMode = if (cameraFollowMode == CameraFollowMode.FREE_PAN) {
                            CameraFollowMode.HEADING_UP
                        } else if (cameraFollowMode == CameraFollowMode.HEADING_UP) {
                            CameraFollowMode.NORTH_UP
                        } else {
                            CameraFollowMode.HEADING_UP
                        }
                        cameraFollowMode = nextMode
                        val targetBearing = if (nextMode == CameraFollowMode.NORTH_UP) {
                            0f.also { lockedCameraBearing = 0f }
                        } else {
                            lockedCameraBearing
                        }
                        // Always frame all three range rings when recentering / zooming to location.
                        val zoom = ringsFitZoom(mapView, state.latitude, unitSystem)
                        currentZoom = zoom
                        mapLibreMap?.easeCamera(
                            CameraUpdateFactory.newCameraPosition(
                                CameraPosition.Builder()
                                    .target(LatLng(state.latitude, state.longitude))
                                    .zoom(zoom)
                                    .bearing(targetBearing.toDouble())
                                    .build(),
                            ),
                            380,
                        )
                    },
                    onZoomIn = {
                        val map = mapLibreMap ?: return@MainMapHudScreen
                        val baseZoom = currentZoom.takeIf { it.isFinite() } ?: map.cameraPosition.zoom
                        val nextZoom = (baseZoom + 1.0).coerceIn(1.5, 22.0)
                        currentZoom = nextZoom
                        map.easeCamera(CameraUpdateFactory.zoomTo(nextZoom), 180)
                    },
                    onZoomOut = {
                        val map = mapLibreMap ?: return@MainMapHudScreen
                        val baseZoom = currentZoom.takeIf { it.isFinite() } ?: map.cameraPosition.zoom
                        val nextZoom = (baseZoom - 1.0).coerceIn(1.5, 22.0)
                        currentZoom = nextZoom
                        map.easeCamera(CameraUpdateFactory.zoomTo(nextZoom), 180)
                    },
                    onTogglePlayback = {
                        if (!nexradEnabled) {
                            nexradEnabled = true
                            preferencesStore.setNexradEnabled(true)
                            preferencesStore.setActiveTemporalOverlayIds(emptySet())
                            if (playbackLayer == TemporalPlaybackLayer.OBSERVATIONS) {
                                playbackLayer = TemporalPlaybackLayer.RADAR_LIVE
                                preferencesStore.setActivePlaybackLayerName(TemporalPlaybackLayer.RADAR_LIVE.name)
                            }
                            pendingAutoPlay = true
                            return@MainMapHudScreen
                        }
                        if (temporalPlaybackState.isPlaying) {
                            temporalPlaybackController?.pause()
                        } else {
                            temporalPlaybackController?.play()
                        }
                    },
                    onScrubTimeline = { pos ->
                        val timestamps = temporalPlaybackState.timestamps
                        if (timestamps.isNotEmpty()) {
                            if (temporalPlaybackState.isPlaying) {
                                temporalPlaybackController?.pause()
                            }
                            val firstIdx = temporalPlaybackState.firstPlayableFrameIndex ?: 0
                            val idx = resolveFrameIndexForTimelinePosition(
                                position = pos,
                                timestamps = timestamps,
                                minPlayableIndex = firstIdx,
                                anchorEnd = timelineAnchorEnd,
                                windowDuration = timelineWindowDuration,
                            )
                            temporalPlaybackController?.seekTo(idx)
                        }
                    },
                    onScrubFinished = {},
                    isDarkTheme = useDarkTheme,
                    onRetryFeed = {
                        if (resolvedFeedStatus.canRetryInSheet) {
                            temporalPlaybackController?.clearTileError()
                            mapTileErrorBanner = null
                            playbackRetryNonce += 1
                        }
                    },
                    onDismissFeedAlertKeys = { keys ->
                        mainViewModel.dismissFeedAlertKeys(keys)
                    },
                    onOpenOfflineBasemaps = {
                        capturedOfflineBounds = captureCurrentMapOfflineBounds(
                            map = mapLibreMap,
                            fallbackLat = savedCameraLat ?: state.latitude,
                            fallbackLon = savedCameraLon ?: state.longitude,
                        )
                        onOpenOfflineBasemaps()
                    },
                    onOpenDiagnostics = { showNetworkDiagnostics = true },
                    onOpenSettings = onOpenSettings,
                    onStatusPillClick = { showNetworkDiagnostics = true },
                    themeMode = themeMode,
                    onSelectTheme = { nextTheme ->
                        preferencesStore.setThemeMode(nextTheme)
                        mainViewModel.setThemeMode(nextTheme)
                    },
                    nexradHistoryWindow = nexradHistoryWindow,
                    onSelectNexradHistoryWindow = { nextWindow ->
                        preferencesStore.setNexradHistoryWindow(nextWindow)
                        mainViewModel.setNexradHistoryWindow(nextWindow)
                    },
                    onCyclePlaybackSpeed = {
                        val speeds = PlaybackSpeed.entries
                        val nextIdx = (temporalPlaybackState.playbackSpeed.ordinal + 1) % speeds.size
                        temporalPlaybackController?.setPlaybackSpeed(speeds[nextIdx])
                    },
                    mapCanvasContent = {
                        Box(modifier = Modifier.fillMaxSize()) {
                            AndroidView(
                                modifier = Modifier.fillMaxSize(),
                            factory = {
                                mapView.apply {
                                    if (!mapListenersAttached) {
                                        mapListenersAttached = true
                                        addOnDidFailLoadingMapListener { error ->
                                            if (!error.contains("fonts/", ignoreCase = true)) {
                                                mapTileErrorBanner = error.ifBlank { "Map tile load degraded" }
                                                if (latestActiveStyle.value == null &&
                                                    styleLoadRetries < MAX_STYLE_LOAD_RETRIES &&
                                                    styleRetryJob?.isActive != true
                                                ) {
                                                    val scheduledGeneration = styleLoadGeneration
                                                    val scheduledIsDarkTheme = latestUseDarkTheme.value
                                                    val attempt = ++styleLoadRetries
                                                    styleRetryJob = compositionScope.launch {
                                                        delay(attempt * 2_000L)
                                                        if (!mapViewDisposed &&
                                                            latestActiveStyle.value == null &&
                                                            styleLoadGeneration == scheduledGeneration &&
                                                            latestUseDarkTheme.value == scheduledIsDarkTheme
                                                        ) {
                                                            styleRetryNonce += 1
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        getMapAsync { map ->
                                            if (mapViewDisposed) return@getMapAsync
                                            val isFirstBind = mapLibreMap == null
                                            mapLibreMap = map
                                            if (isFirstBind) {
                                                val initialWidget = latestWidgetTarget.value
                                                val initialDeepLink = latestDeepLinkTarget.value
                                                val followingOnLaunch = initialWidget == null &&
                                                    initialDeepLink?.latitude == null
                                                if (!followingOnLaunch) {
                                                    hasCenteredOnFirstFix = true
                                                }
                                                val initLat = initialWidget?.latitude
                                                    ?: initialDeepLink?.latitude
                                                    ?: latestState.value.latitude.takeIf { latestState.value.hasGpsFix }
                                                    ?: savedCameraLat
                                                    ?: latestState.value.latitude
                                                val initLon = initialWidget?.longitude
                                                    ?: initialDeepLink?.longitude
                                                    ?: latestState.value.longitude.takeIf { latestState.value.hasGpsFix }
                                                    ?: savedCameraLon
                                                    ?: latestState.value.longitude
                                                val initZoom = initialWidget?.zoom
                                                    ?: initialDeepLink?.zoom
                                                    ?: ringsFitZoom(
                                                        mapView,
                                                        initLat,
                                                        latestUnitSystem.value,
                                                    )
                                                currentZoom = initZoom
                                                map.cameraPosition = CameraPosition.Builder()
                                                    .target(LatLng(initLat, initLon))
                                                    .zoom(initZoom)
                                                    .build()
                                            }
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
                                            map.addOnCameraMoveListener {
                                                cameraProjectionTick += 1L
                                                val active = latestActiveStyle.value?.takeIf { it.isFullyLoaded }
                                                    ?: return@addOnCameraMoveListener
                                                val s = latestState.value
                                                locationOverlayManager.updateArrowZoom(
                                                    style = active,
                                                    latitude = s.latitude,
                                                    longitude = s.longitude,
                                                    headingDegrees = s.fusedHeadingDegrees,
                                                    zoom = map.cameraPosition.zoom,
                                                )
                                            }
                                            map.addOnCameraIdleListener {
                                                cameraProjectionTick += 1L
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
                                }
                            },
                        )
                        val activeMap = mapLibreMap
                        if (showRangeRings && activeMap != null) {
                            RangeRingLabelsOverlay(
                                map = activeMap,
                                latitude = state.latitude,
                                longitude = state.longitude,
                                unitSystem = unitSystem,
                                isDarkTheme = useDarkTheme,
                                cameraProjectionTick = { cameraProjectionTick },
                            )
                        }
                        }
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

                            if (isIdentifyModeActive) {
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = GeoSweepThemeTokens.colors.surfaceGlass,
                                    border = BorderStroke(1.dp, GeoSweepThemeTokens.colors.accentRadar),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.ui_tap_map_to_identify_point),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = GeoSweepThemeTokens.colors.textPrimary,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        TextButton(
                                            onClick = {
                                                val center = mapLibreMap?.cameraPosition?.target
                                                val lat = if (state.hasGpsFix) state.latitude else (center?.latitude ?: state.latitude)
                                                val lon = if (state.hasGpsFix) state.longitude else (center?.longitude ?: state.longitude)
                                                mainViewModel.setIdentifyModeActive(false)
                                                triggerPointIdentify(lat, lon)
                                            },
                                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 40.dp),
                                        ) {
                                            Text(
                                                text = if (state.hasGpsFix) "My GPS" else "Center",
                                                color = GeoSweepThemeTokens.colors.accentRadar,
                                            )
                                        }
                                    }
                                }
                            }

                            if (updateAvailableBanner) {
                                HudGlassCard(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = stringResource(R.string.ui_catalog_requires_update),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = GeoSweepThemeTokens.colors.statusWarn,
                                    )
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
                                            text = stringResource(R.string.ui_us_nexrad_outside_viewport),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = GeoSweepThemeTokens.colors.statusWarn,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        AssistChip(
                                            onClick = {
                                                playbackLayer = TemporalPlaybackLayer.OBSERVATIONS
                                                preferencesStore.setActivePlaybackLayerName(
                                                    TemporalPlaybackLayer.OBSERVATIONS.name,
                                                )
                                            },
                                            label = { Text(stringResource(R.string.ui_global_layer), maxLines = 1) },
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
                TimedOgcPointIdentifySheet(
                    targetLat = targetLat,
                    targetLon = targetLon,
                    isIdentifying = state.isIdentifying,
                    stateIdentifyRequestId = state.identifyRequestId,
                    identifyRequestId = identifyRequestId,
                    identifyAttribution = state.identifyAttribution,
                    edrBaseUrl = state.edrBaseUrl,
                    lastEdrResult = state.lastEdrResult,
                    lastIdentifyCoverage = state.lastIdentifyCoverage,
                    lastIdentifySummary = state.lastIdentifySummary,
                    unitSystem = unitSystem,
                    onSelectUnitSystem = { selected ->
                        preferencesStore.setUnitSystem(selected)
                        mainViewModel.setUnitSystem(selected)
                    },
                    onRetry = {
                        identifyRequestId = LiveGeoRepository.identifyAt(targetLon, targetLat)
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
                    catalogRepository = AppServicesContainer.catalogRepository,
                    onToggleNexrad = { enabled ->
                        nexradEnabled = enabled
                        preferencesStore.setNexradEnabled(enabled)
                        if (enabled) {
                            preferencesStore.setActiveTemporalOverlayIds(emptySet())
                            playbackLayer = TemporalPlaybackLayer.RADAR_LIVE
                            preferencesStore.setActivePlaybackLayerName(TemporalPlaybackLayer.RADAR_LIVE.name)
                        }
                    },
                    onChangeNexradOpacity = { opacity ->
                        nexradOpacity = opacity
                        preferencesStore.setNexradOpacity(opacity)
                        temporalPlaybackController?.setOpacity(if (nexradEnabled) opacity else 0f)
                    },
                    onToggleBasemap = { enabled ->
                        basemapEnabled = enabled
                        preferencesStore.setBasemapEnabled(enabled)
                    },
                    onChangeBasemapOpacity = { opacity ->
                        basemapOpacity = opacity
                        preferencesStore.setBasemapOpacity(opacity)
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
                    activeTemporalPresetIds = remember(
                        activeTemporalOverlayIds,
                        nexradEnabled,
                        playbackLayer,
                    ) {
                        buildSet {
                            if (activeTemporalOverlayIds.isEmpty() &&
                                nexradEnabled &&
                                playbackLayer != TemporalPlaybackLayer.OBSERVATIONS
                            ) {
                                add("iem-nexrad-n0q")
                            }
                            addAll(activeTemporalOverlayIds)
                        }
                    },
                    activeCatalogOverlayOpacity = temporalOverlayOpacity,
                    onChangeCatalogOverlayOpacity = { opacity ->
                        preferencesStore.setTemporalOverlayOpacity(opacity)
                    },
                    onActivateTemporalPreset = { preset ->
                        if (preset.id == "iem-nexrad-n0q") {
                            val currentlyActive = nexradEnabled && playbackLayer != TemporalPlaybackLayer.OBSERVATIONS
                            if (currentlyActive) {
                                nexradEnabled = false
                                preferencesStore.setNexradEnabled(false)
                                temporalPlaybackController?.pause()
                            } else {
                                nexradEnabled = true
                                preferencesStore.setNexradEnabled(true)
                                preferencesStore.setActiveTemporalOverlayIds(emptySet())
                                playbackLayer = TemporalPlaybackLayer.RADAR_LIVE
                                preferencesStore.setActivePlaybackLayerName(TemporalPlaybackLayer.RADAR_LIVE.name)
                                temporalPlaybackController?.play()
                            }
                        } else if (preset.tileUrlTemplate?.startsWith("https://", ignoreCase = true) == true) {
                            if (catalogLayers.none { it.id == preset.id }) {
                                catalogLayers = catalogLayers + preset
                            }
                            if (preset.id in activeTemporalOverlayIds) {
                                preferencesStore.setActiveTemporalOverlayIds(emptySet())
                            } else {
                                nexradEnabled = false
                                preferencesStore.setNexradEnabled(false)
                                temporalPlaybackController?.pause()
                                preferencesStore.setTemporalOverlayOpacity(preset.defaultOpacity.coerceIn(0f, 1f))
                                preferencesStore.setActiveTemporalOverlayIds(setOf(preset.id))
                            }
                        }
                    },
                    onOpenCustomOgcServer = onOpenCustomOgc,
                    onDismiss = { showOgcLayerManager = false },
                    onOpenOfflineBasemaps = {
                        capturedOfflineBounds = captureCurrentMapOfflineBounds(
                            map = mapLibreMap,
                            fallbackLat = savedCameraLat ?: state.latitude,
                            fallbackLon = savedCameraLon ?: state.longitude,
                        )
                        onOpenOfflineBasemaps()
                    },
                )
            }

            if (showNetworkDiagnostics) {
                val retryCoordinator = remember(temporalPlaybackController, playbackLayer, nexradEnabled, nexradOpacity, nexradHistoryWindow) {
                    object : TimeSliceRetryCoordinator {
                        private fun triggerRefreshOrReload() {
                            if (SharedOkHttpFactory.fairUseBackoffInterceptor.remainingCooldownSeconds() != null) return
                            temporalPlaybackController?.clearTileError()
                            mapTileErrorBanner = null
                            val controller = temporalPlaybackController
                            val currentTimestamps = controller?.state?.value?.timestamps.orEmpty()
                            if (controller != null &&
                                playbackLayer == TemporalPlaybackLayer.RADAR_LIVE &&
                                nexradEnabled &&
                                currentTimestamps.isNotEmpty()
                            ) {
                                val radarConfig = TemporalLayerConfig(
                                    layerId = "iem-nexrad-n0q",
                                    layerName = "IEM NEXRAD N0Q",
                                    tileUrlTemplate = IemRadarWmsUrlBuilder.ENDPOINT,
                                    cadence = IemRadarTimeline.CADENCE,
                                    maxFrames = 73,
                                    opacity = nexradOpacity,
                                    wmsTimeParameter = true,
                                )
                                compositionScope.launch {
                                    controller.refreshTimeline(
                                        radarConfig,
                                        IemRadarTimeline.range(
                                            IemRadarTimeline.liveEndFromDeviceClock(
                                                Instant.now(),
                                                SharedOkHttpFactory.serverClockOffsetMs(),
                                            ),
                                            nexradHistoryWindow.duration,
                                        ),
                                    )
                                }
                            } else {
                                playbackRetryNonce += 1
                            }
                        }

                        override fun retrySlice(epochMillis: Long) {
                            triggerRefreshOrReload()
                        }

                        override fun retryAllGaps(epochsMillis: List<Long>) {
                            if (epochsMillis.isEmpty()) return
                            triggerRefreshOrReload()
                        }
                    }
                }
                DiagnosticsSheet(
                    networkMonitor = AppServicesContainer.networkMonitor,
                    cacheStats = AppServicesContainer.cacheStats,
                    offlineCacheManager = AppServicesContainer.offlineCacheManager,
                    diagnosticsLogger = AppServicesContainer.diagnosticsLogger,
                    catalogSource = catalogSource,
                    catalogVersion = catalogVersion,
                    activeBasemapLabel = if (useDarkTheme) "OpenFreeMap Dark" else "OpenFreeMap Liberty",
                    backoffCooldownSeconds = rateLimitRetrySeconds?.toLong(),
                    isCheckingEndpoints = isCheckingEndpoints,
                    endpointCheckMessage = endpointCheckMessage,
                    timeSliceHealthTracker = AppServicesContainer.timeSliceHealthTracker,
                    timeSliceRetryCoordinator = retryCoordinator,
                    alertDismissController = diagnosticsAlertDismissController,
                    isDarkTheme = useDarkTheme,
                    onRunEndpointCheck = {
                        if (isCheckingEndpoints) return@DiagnosticsSheet
                        val checkedUrl = state.ogcBaseUrl
                        val requestGen = ++endpointCheckGeneration
                        endpointCheckJob?.cancel()
                        isCheckingEndpoints = true
                        endpointCheckMessage = null
                        endpointCheckJob = compositionScope.launch {
                            try {
                                val result = OgcEndpointDiscoveryClient(
                                    httpClient = AppServicesContainer.httpClient,
                                    baseUrl = checkedUrl,
                                    credentialProvider = AppServicesContainer.credentialProvider,
                                ).discoverCollections()
                                if (endpointCheckGeneration == requestGen && latestState.value.ogcBaseUrl == checkedUrl) {
                                    endpointCheckMessage = result.fold(
                                        onSuccess = { list -> "Endpoint OK (${list.size} collections discovered)." },
                                        onFailure = { err -> err.message ?: "Endpoint check failed." },
                                    )
                                }
                            } finally {
                                if (endpointCheckGeneration == requestGen) {
                                    isCheckingEndpoints = false
                                }
                            }
                        }
                    },
                    onDismiss = {
                        endpointCheckGeneration += 1
                        endpointCheckJob?.cancel()
                        endpointCheckJob = null
                        isCheckingEndpoints = false
                        showNetworkDiagnostics = false
                    },
                )
            }

            if (showAboutSheet) {
                val playbackSourceLabel = when {
                    playbackLayer == TemporalPlaybackLayer.RADAR_LIVE ->
                        "IEM NEXRAD N0Q (Live ${nexradHistoryWindow.summaryLabel})"
                    playbackLayer == TemporalPlaybackLayer.RADAR_HISTORICAL -> "IEM NEXRAD N0Q (Archive ${radarHistoryHours}h)"
                    else -> "OGC Observations"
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
                ?: state.ogcTileTemplateUrl.ifBlank { state.ogcBaseUrl }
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
                    if (!isTileTemplate && !selectedCollectionId.isNullOrBlank()) {
                        LiveGeoRepository.configureEdrEndpoint(baseUrl, selectedCollectionId)
                    }
                    persistAndApplyLayers(baseUrl, nextLayers, compositionScope, ogcConfigurationStore)
                    onBack()
                },
            )
        },
        offlineBasemapsContent = { onBack ->
            val initialOfflineBounds = remember(capturedOfflineBounds, state.latitude, state.longitude) {
                capturedOfflineBounds ?: captureCurrentMapOfflineBounds(
                    map = mapLibreMap,
                    fallbackLat = savedCameraLat ?: state.latitude,
                    fallbackLon = savedCameraLon ?: state.longitude,
                )
            }
            val activePreviewStyleUrl = if (useDarkTheme) DARK_STYLE_URI else LIGHT_STYLE_URI
            OfflineBasemapsScreen(
                manager = AppServicesContainer.offlineCacheManager,
                onBack = onBack,
                viewportBounds = initialOfflineBounds,
                previewStyleUrl = activePreviewStyleUrl,
                requestForRegion = { name, minZoom, maxZoom ->
                    val currentState = latestState.value
                    createCurrentViewportOfflineRequest(
                        name = name,
                        explicitBounds = initialOfflineBounds,
                        map = mapLibreMap,
                        styleUrl = activePreviewStyleUrl,
                        minZoom = minZoom,
                        maxZoom = maxZoom,
                        cacheableLayers = currentState.ogcLayers.filter {
                            it.enabled && it.cachePolicy == CachePolicy.OFFLINE_CACHEABLE
                        },
                    )
                },
                requestForBounds = { name, previewBounds, minZoom, maxZoom ->
                    val currentState = latestState.value
                    createCurrentViewportOfflineRequest(
                        name = name,
                        explicitBounds = previewBounds ?: initialOfflineBounds,
                        map = mapLibreMap,
                        styleUrl = activePreviewStyleUrl,
                        minZoom = minZoom,
                        maxZoom = maxZoom,
                        cacheableLayers = currentState.ogcLayers.filter {
                            it.enabled && it.cachePolicy == CachePolicy.OFFLINE_CACHEABLE
                        },
                    )
                },
            )
        },
        settingsAboutContent = { onBack, onOpenOfflineFromSettings ->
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
                nexradHistoryWindow = nexradHistoryWindow,
                onSelectNexradHistoryWindow = { nextWindow ->
                    preferencesStore.setNexradHistoryWindow(nextWindow)
                    mainViewModel.setNexradHistoryWindow(nextWindow)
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
                onOpenOfflineBasemaps = {
                    capturedOfflineBounds = captureCurrentMapOfflineBounds(
                        map = mapLibreMap,
                        fallbackLat = savedCameraLat ?: state.latitude,
                        fallbackLon = savedCameraLon ?: state.longitude,
                    )
                    onOpenOfflineFromSettings()
                },
                onOpenDiagnostics = {
                    onBack()
                    showNetworkDiagnostics = true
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

    pendingDeepLinkEndpoint?.let { candidateEndpoint ->
        AlertDialog(
            onDismissRequest = { pendingDeepLinkEndpoint = null },
            title = { Text(stringResource(R.string.ui_connect_to_ogc_endpoint)) },
            text = {
                Text(
                    "An external link requested switching your OGC endpoint to:\n\n$candidateEndpoint\n\n" +
                        "Connecting will send map tile and viewport requests to this host.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val validated = validateEndpoint(candidateEndpoint)
                        if (validated != null) {
                            LiveGeoRepository.configureOgcLayers(validated, latestState.value.ogcLayers)
                        }
                        pendingDeepLinkEndpoint = null
                    },
                ) {
                    Text(stringResource(R.string.ui_connect))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeepLinkEndpoint = null }) {
                    Text(stringResource(R.string.ui_cancel))
                }
            },
        )
    }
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
    val validatedUrl = validateEndpoint(primaryEndpoint.url) ?: return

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

    persistAndApplyLayers(validatedUrl, updatedLayers, scope, store)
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
        showRingLabels = false,
    )
}

@Composable
private fun RangeRingLabelsOverlay(
    map: MapLibreMap,
    latitude: Double,
    longitude: Double,
    unitSystem: MeasurementSystem,
    isDarkTheme: Boolean,
    cameraProjectionTick: () -> Long,
) {
    if (!latitude.isFinite() || !longitude.isFinite()) return
    val rings = remember(unitSystem) { RangeRingGeometryBuilder.ringsFor(unitSystem) }
    val placements = remember(latitude, longitude, rings) {
        RangeRingGeometryBuilder.buildRingLabelPlacements(latitude, longitude, rings)
    }
    val textColorInt = if (isDarkTheme) android.graphics.Color.rgb(56, 189, 248) else android.graphics.Color.rgb(2, 132, 199)
    val haloColorInt = if (isDarkTheme) android.graphics.Color.rgb(15, 23, 42) else android.graphics.Color.WHITE
    val typeface = remember { Typeface.create("sans-serif-medium", Typeface.BOLD) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val textSizePx = with(density) { 13.sp.toPx() }
    val haloWidthPx = with(density) { 3.5.dp.toPx() }
    val minRadiusPx = with(density) { 24.dp.toPx() }
    val marginX = with(density) { 80.dp.toPx() }
    val marginY = with(density) { 32.dp.toPx() }
    val haloPaint = remember(haloColorInt, typeface, textSizePx, haloWidthPx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = haloColorInt
            textSize = textSizePx
            this.typeface = typeface
            fontFeatureSettings = "tnum"
            textAlign = Paint.Align.CENTER
            style = Paint.Style.STROKE
            strokeWidth = haloWidthPx
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
    }
    val textPaint = remember(textColorInt, typeface, textSizePx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColorInt
            textSize = textSizePx
            this.typeface = typeface
            fontFeatureSettings = "tnum"
            textAlign = Paint.Align.CENTER
            style = Paint.Style.FILL
        }
    }
    val baselineOffset = remember(textPaint) {
        val fm = textPaint.fontMetrics
        -(fm.ascent + fm.descent) / 2f
    }
    val centerLatLng = remember(latitude, longitude) { LatLng(latitude, longitude) }
    val placementLatLngs = remember(placements) {
        placements.map { LatLng(it.latitude, it.longitude) }
    }

    Canvas(modifier = Modifier.fillMaxSize()) {
        // Read projection tick inside draw scope so pan/zoom updates screen coordinates without recomposition.
        @Suppress("UNUSED_VARIABLE")
        val tick = cameraProjectionTick()

        val centerPx = map.projection.toScreenLocation(centerLatLng)

        drawIntoCanvas { canvas ->
            val nativeCanvas = canvas.nativeCanvas
            for (i in placements.indices) {
                val placement = placements[i]
                val pt = map.projection.toScreenLocation(placementLatLngs[i])
                val distPx = kotlin.math.hypot(pt.x - centerPx.x, pt.y - centerPx.y)
                if (distPx < minRadiusPx) continue
                if (pt.x < -marginX || pt.x > size.width + marginX ||
                    pt.y < -marginY || pt.y > size.height + marginY
                ) {
                    continue
                }
                val baselineY = pt.y + baselineOffset
                nativeCanvas.drawText(placement.label, pt.x, baselineY, haloPaint)
                nativeCanvas.drawText(placement.label, pt.x, baselineY, textPaint)
            }
        }
    }
}

private class StyleTemporalLayerPort(
    private val style: Style,
    private val radarColorMode: RadarColorMode,
) : MapLibreTemporalLayerPort {
    private var anchorResolved = false
    private var cachedAnchorLayerId: String? = null

    private fun resolveAnchorLayerId(): String? {
        if (anchorResolved) {
            val cached = cachedAnchorLayerId
            if (cached == null || style.getLayer(cached) != null) return cached
        }
        val resolved = style.layers.firstOrNull {
            it is SymbolLayer && !it.id.startsWith("geoauto-") && !it.id.startsWith("map_identify_")
        }?.id
            ?: "geoauto-range-rings-casing".takeIf { style.getLayer(it) != null }
            ?: "geoauto-range-rings-line".takeIf { style.getLayer(it) != null }
        cachedAnchorLayerId = resolved
        anchorResolved = true
        return resolved
    }

    override fun addRasterFrame(spec: TemporalRasterFrameSpec) {
        if (style.getSource(spec.sourceId) != null) return
        val tileSet = TileSet("2.2.0", spec.tileUrlTemplate).apply {
            minZoom = 0f
            maxZoom = spec.maxZoom
        }
        style.addSource(RasterSource(spec.sourceId, tileSet, spec.tileSize))
        val layer = RasterLayer(spec.rasterLayerId, spec.sourceId).apply {
            setRasterOpacityTransition(SlidingRasterFramePool.INSTANT_OPACITY_TRANSITION)
            setProperties(
                PropertyFactory.rasterOpacity(SlidingRasterFramePool.PRELOAD_OPACITY),
                PropertyFactory.rasterFadeDuration(spec.rasterFadeDurationMs.toFloat()),
            )
            if (spec.rasterLayerId.contains("iem-nexrad-n0q")) {
                RadarColorPalette.applyTo(this, radarColorMode)
            }
        }
        val anchorId = resolveAnchorLayerId()
        if (anchorId != null) {
            style.addLayerBelow(layer, anchorId)
        } else {
            style.addLayer(layer)
        }
    }

    override fun setRasterOpacity(rasterLayerId: String, opacity: Float) {
        style.getLayer(rasterLayerId)?.setProperties(
            PropertyFactory.rasterOpacity(SlidingRasterFramePool.mapLibreEffectiveOpacity(opacity)),
        )
    }

    override fun removeRasterFrame(sourceId: String, rasterLayerId: String) {
        runCatching { style.removeLayer(rasterLayerId) }
        runCatching { style.removeSource(sourceId) }
    }
}

@Composable
private fun TimedOgcPointIdentifySheet(
    targetLat: Double,
    targetLon: Double,
    isIdentifying: Boolean,
    stateIdentifyRequestId: Long,
    identifyRequestId: Long,
    identifyAttribution: String?,
    edrBaseUrl: String,
    lastEdrResult: com.geoauto.app.data.EdrResult?,
    lastIdentifyCoverage: com.geoauto.app.data.CoverageJson?,
    lastIdentifySummary: String,
    unitSystem: MeasurementSystem,
    onSelectUnitSystem: (MeasurementSystem) -> Unit,
    onRetry: () -> Unit,
    onSwitchServer: () -> Unit,
    onDismiss: () -> Unit,
) {
    var identifyClock by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            identifyClock = Instant.now()
            delay(1_000L)
        }
    }
    val hostLabel = remember(identifyAttribution, edrBaseUrl) {
        identifyAttribution
            ?: runCatching { URI(edrBaseUrl).host }.getOrNull()
                ?.takeIf {
                    it.isNotBlank() &&
                        !it.equals("api.weather.gc.ca", ignoreCase = true) &&
                        !it.equals("edr.geosweep.app", ignoreCase = true)
                }
            ?: "NOAA / NWS & GeoSweep OGC API - EDR"
    }
    val identifyUiState = remember(
        targetLat,
        targetLon,
        isIdentifying,
        stateIdentifyRequestId,
        identifyRequestId,
        identifyClock,
        lastEdrResult,
        lastIdentifyCoverage,
        lastIdentifySummary,
        hostLabel,
        unitSystem,
    ) {
        if (stateIdentifyRequestId != identifyRequestId) {
            com.geoauto.app.ui.identify.PointIdentifyUiState.Error(
                crs84Point = com.geoauto.app.data.OgcCoordinateFormatter.formatCrs84Point(targetLon, targetLat),
                message = "Identify changed on another surface. Tap Retry to query this point."
            )
        } else EdrTelemetryMapper.map(
            lat = targetLat,
            lon = targetLon,
            isLoading = isIdentifying,
            edrResult = lastEdrResult,
            coverage = lastIdentifyCoverage,
            fallbackSummary = lastIdentifySummary,
            attribution = hostLabel,
            unitSystem = unitSystem,
            now = identifyClock,
            serverClockOffsetMs = SharedOkHttpFactory.serverClockOffsetMs(),
        )
    }

    OgcPointIdentifySheet(
        state = identifyUiState,
        unitSystem = unitSystem,
        onSelectUnitSystem = onSelectUnitSystem,
        onRetry = onRetry,
        onSwitchServer = onSwitchServer,
        onDismiss = onDismiss,
    )
}

private fun formatLocalHourMinute(context: Context, instant: Instant): String {
    val formatter = if (DateFormat.is24HourFormat(context)) {
        LOCAL_24H_FORMATTER
    } else {
        LOCAL_12H_FORMATTER
    }
    return formatter.withZone(ZoneId.systemDefault()).format(instant)
}

/**
 * Zoom level at which the outer (5 mi / 8 km) range ring fits inside the map viewport with
 * room for the HUD chrome, so all three rings are visible.
 */
private fun ringsFitZoom(mapView: MapView, latitude: Double, unitSystem: MeasurementSystem): Double =
    ringsFitZoomForMetrics(
        widthPixels = mapView.width.takeIf { it > 0 } ?: mapView.resources.displayMetrics.widthPixels,
        heightPixels = mapView.height.takeIf { it > 0 } ?: mapView.resources.displayMetrics.heightPixels,
        density = mapView.resources.displayMetrics.density,
        latitude = latitude,
        unitSystem = unitSystem,
    )

private fun ringsFitZoomForMetrics(
    widthPixels: Int,
    heightPixels: Int,
    density: Float,
    latitude: Double,
    unitSystem: MeasurementSystem,
): Double {
    val safeDensity = density.takeIf { it > 0f } ?: 1f
    val widthDp = widthPixels / safeDensity
    val heightDp = heightPixels / safeDensity
    // Subtract left/right HUD action rails (128dp) and top/bottom HUD chrome (220dp) so the
    // outer 5 mi / 8 km ring and its northern label sit completely unobstructed inside the viewport.
    val clearWidthDp = (widthDp - HUD_HORIZONTAL_CHROME_DP).coerceAtLeast(180f)
    val clearHeightDp = (heightDp - HUD_VERTICAL_CHROME_DP).coerceAtLeast(180f)
    val minDp = minOf(clearWidthDp, clearHeightDp).toDouble()
    val outerRadiusMeters = RangeRingGeometryBuilder.ringsFor(unitSystem).maxOf { it.meters }
    val requiredMeters = outerRadiusMeters * 2.0 * RING_FIT_MARGIN
    val cosLat = kotlin.math.cos(Math.toRadians(latitude.coerceIn(-85.0, 85.0)))
    val zoom = kotlin.math.log2(EARTH_CIRCUMFERENCE_METERS * cosLat * minDp / (512.0 * requiredMeters))
    return zoom.takeIf { it.isFinite() }?.coerceIn(3.0, 16.0) ?: DEFAULT_FOLLOW_ZOOM
}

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

internal fun formatTimelineOffset(offsetMinutes: Long): String {
    val absMin = kotlin.math.abs(offsetMinutes)
    return if (absMin >= 60L && absMin % 60L == 0L) {
        "-${absMin / 60L}h"
    } else {
        "-${absMin}m"
    }
}

internal fun isEdrRetryableError(summary: String): Boolean =
    summary.startsWith("EDR Error", ignoreCase = true) ||
        summary.contains("EDR timeout", ignoreCase = true)

private val LOCAL_12H_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())
private val LOCAL_24H_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())

private const val HUD_HORIZONTAL_CHROME_DP = 128f
private const val HUD_VERTICAL_CHROME_DP = 220f
private const val RING_FIT_MARGIN = 1.24
private const val EARTH_CIRCUMFERENCE_METERS = 40_075_016.686

private const val HEADING_COURSE_SPEED_MPS = 2.0f
private const val CAMERA_ANIMATION_MS = 480
private const val DEFAULT_FOLLOW_ZOOM = 9.8
private const val LIGHT_STYLE_URI = "https://tiles.openfreemap.org/styles/liberty"
private const val DARK_STYLE_URI = "https://tiles.openfreemap.org/styles/dark"
private const val MAX_STYLE_LOAD_RETRIES = 3
