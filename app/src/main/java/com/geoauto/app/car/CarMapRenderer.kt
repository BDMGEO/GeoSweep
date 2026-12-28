package com.geoauto.app.car

import android.app.Presentation
import android.content.Context
import android.content.res.Configuration
import android.graphics.Point
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Build
import android.os.PowerManager
import android.util.Log
import android.view.Gravity
import android.view.Surface
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import androidx.car.app.CarContext
import androidx.car.app.SurfaceContainer
import androidx.core.content.ContextCompat
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.BuildConfig
import com.geoauto.app.config.NexradHistoryWindow
import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.data.LiveGeoState
import com.geoauto.app.map.LocationAndRangeOverlayManager
import com.geoauto.app.map.OgcLayerStyleController
import com.geoauto.app.map.RangeRingGeometryBuilder
import com.geoauto.app.networking.SharedOkHttpFactory
import com.geoauto.app.temporal.IemRadarTimeline
import com.geoauto.app.temporal.IemRadarWmsUrlBuilder
import com.geoauto.app.temporal.MapLibreTemporalLayerPort
import com.geoauto.app.temporal.OkHttpTemporalFramePreloader
import com.geoauto.app.temporal.PlaybackState
import com.geoauto.app.temporal.TemporalLayerConfig
import com.geoauto.app.temporal.SlidingRasterFramePool
import com.geoauto.app.temporal.TemporalPlaybackController
import com.geoauto.app.temporal.TemporalRasterFrameSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import java.time.Duration
import java.time.Instant
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log2

internal data class StableInsets(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

internal fun calculateStableInsets(
    width: Int,
    height: Int,
    stableLeft: Int?,
    stableTop: Int?,
    stableRight: Int?,
    stableBottom: Int?
): StableInsets {
    if (width <= 0 || height <= 0) return StableInsets(0, 0, 0, 0)
    val left = stableLeft?.coerceIn(0, width) ?: 0
    val top = stableTop?.coerceIn(0, height) ?: 0
    val right = stableRight?.coerceIn(0, width) ?: 0
    val bottom = stableBottom?.coerceIn(0, height) ?: 0
    return StableInsets(
        left = kotlin.math.min(left, width - right),
        top = kotlin.math.min(top, height - bottom),
        right = right,
        bottom = bottom
    )
}

internal fun shouldExecuteStyleRetry(
    closed: Boolean,
    retryMapGeneration: Int,
    currentMapGeneration: Int,
    hasActiveStyle: Boolean,
    retryRequestGeneration: Long,
    currentRequestGeneration: Long,
    retryIsDarkMode: Boolean,
    appliedStyleIsDark: Boolean?,
    currentIsDarkMode: Boolean
): Boolean =
    !closed &&
        retryMapGeneration == currentMapGeneration &&
        !hasActiveStyle &&
        retryRequestGeneration == currentRequestGeneration &&
        appliedStyleIsDark == retryIsDarkMode &&
        currentIsDarkMode == retryIsDarkMode

internal object CarThermalFpsPolicy {
    const val BASE_MAX_FPS = 30
    const val THROTTLED_MAX_FPS = 10

    fun resolveMaxFps(thermalStatus: Int, currentFps: Int): Int =
        when {
            thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE -> THROTTLED_MAX_FPS
            thermalStatus < PowerManager.THERMAL_STATUS_MODERATE -> BASE_MAX_FPS
            else -> currentFps
        }
}

internal class CarMapRenderer(
    private val context: Context,
    private val surfaceArbiter: RenderSurfaceArbiter = RenderSurfaceArbiter.Default,
    private val enforceParkGate: Boolean = BuildConfig.ENFORCE_CAR_PARK_GATE
) {
    private val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private val rendererScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _playbackState = MutableStateFlow(PlaybackState())
    val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()
    private val _playbackDecision = MutableStateFlow(
        CarPlaybackPolicy.evaluate(null, null, enforceParkGate = enforceParkGate)
    )
    val playbackDecision: StateFlow<CarPlaybackDecision> = _playbackDecision.asStateFlow()

    private var hostSurface: Surface? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var presentation: Presentation? = null
    private var mapView: MapView? = null
    private var map: MapLibreMap? = null
    private var activeStyle: Style? = null
    private val ogcLayerStyleController = OgcLayerStyleController()
    private val locationOverlayManager = LocationAndRangeOverlayManager()
    private var timelineStamp: CarTimelineStampView? = null
    private var temporalController: TemporalPlaybackController? = null
    private var previousCloseJob: Job? = null
    private var temporalStateJob: Job? = null
    private var temporalLoadJob: Job? = null
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var surfaceDpi = 0
    private var stableArea: Rect? = null
    private var state: LiveGeoState = LiveGeoRepository.state.value
    private var hostStarted = false
    private var mapViewStarted = false
    private var mapViewResumed = false
    private var generation = 0
    private var styleRequestGeneration = 0L
    private var styleLoadRetries = 0
    private var styleRetryJob: Job? = null
    private var closed = false

    private var currentMaxFps = CarThermalFpsPolicy.BASE_MAX_FPS
    private var thermalListener: Any? = null
    private var currentIsDarkMode =
        (context as? CarContext)?.isDarkMode
            ?: ((context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES)
    private var appliedStyleIsDark: Boolean? = null
    private var showRangeRings: Boolean = true

    fun onSurfaceAvailable(container: SurfaceContainer) {
        if (closed) {
            return
        }

        val surface = container.surface
        if (surface == null || !surface.isValid) {
            destroyDisplay()
            hostSurface = null
            return
        }

        if (hostSurface != null) {
            onSurfaceChanged(container)
            return
        }

        replaceHostSurface(surface)

        surfaceWidth = container.width
        surfaceHeight = container.height
        surfaceDpi = container.dpi.takeIf { it > 0 } ?: context.resources.displayMetrics.densityDpi
        if (virtualDisplay == null) ensureDisplay() else resizeDisplay()
        if (virtualDisplay != null) {
            surfaceArbiter.onCarSurfaceAvailable()
        }
        applyStableArea()
    }

    fun onSurfaceChanged(container: SurfaceContainer) {
        if (closed) return
        val newSurface = container.surface
        if (newSurface != null) {
            if (!newSurface.isValid) {
                onSurfaceAvailable(container)
                return
            }
            replaceHostSurface(newSurface)
        }

        surfaceWidth = container.width
        surfaceHeight = container.height
        surfaceDpi = container.dpi.takeIf { it > 0 } ?: surfaceDpi
        resizeDisplay()
        if (virtualDisplay != null) {
            surfaceArbiter.onCarSurfaceAvailable()
        }
        applyStableArea()
    }

    fun onSurfaceDestroyed(container: SurfaceContainer) {
        val destroyedSurface = container.surface
        if (destroyedSurface == null || destroyedSurface === hostSurface) {
            destroyDisplay()
            hostSurface = null
        }
    }

    fun onStableAreaChanged(rect: Rect) {
        stableArea = Rect(rect)
        applyStableArea()
    }

    fun onHostStarted() {
        hostStarted = true
        startMapView()
    }

    fun onHostStopped() {
        hostStarted = false
        temporalController?.pause()
        pauseMapView()
    }

    fun applyNightMode(isDarkMode: Boolean) {
        if (closed) return
        currentIsDarkMode = isDarkMode
        timelineStamp?.applyNightMode(isDarkMode)
        val loadedMap = map ?: return
        val view = mapView ?: return
        if (appliedStyleIsDark != isDarkMode) {
            styleLoadRetries = 0
            applyMapStyle(loadedMap, view, generation, isDarkMode, resetCamera = false)
        }
    }

    fun updateState(newState: LiveGeoState) {
        state = newState
        timelineStamp?.setSummary(newState.lastIdentifySummary)
        activeStyle?.let { style ->
            ogcLayerStyleController.apply(style, newState.ogcLayers)
            updateLocationOverlay(style, newState)
        }
    }

    fun setVehicleMoving(isMoving: Boolean) {
        val decision = CarPlaybackPolicy.evaluateMotion(isMoving, enforceParkGate)
        _playbackDecision.value = decision
        if (!decision.allowAnimatedRadar) enforceStaticRadarFrame()
    }

    fun togglePlayback() {
        if (!_playbackDecision.value.allowAnimatedRadar) {
            enforceStaticRadarFrame()
            return
        }
        val controller = temporalController ?: return
        if (controller.state.value.isPlaying) {
            controller.pause()
        } else {
            controller.play()
        }
    }

    fun setRadarPlaybackActive(playing: Boolean) {
        if (playing && !_playbackDecision.value.allowAnimatedRadar) {
            enforceStaticRadarFrame()
            return
        }
        val controller = temporalController ?: return
        if (playing) {
            controller.play()
        } else {
            controller.pause()
        }
    }

    fun snapToLatestStaticFrame() {
        enforceStaticRadarFrame()
    }

    /**
     * Returns (longitude, latitude) of the current map center if available,
     * falling back to the latest vehicle/GPS coordinates.
     */
    fun currentIdentifyTarget(): Pair<Double, Double> {
        val target = map?.cameraPosition?.target
        if (target != null &&
            target.latitude.isFinite() && target.latitude in -90.0..90.0 &&
            target.longitude.isFinite() && target.longitude in -180.0..180.0
        ) {
            return target.longitude to target.latitude
        }
        return state.longitude to state.latitude
    }

    fun onScroll(distanceX: Float, distanceY: Float) {
        if (!hostStarted) return
        val currentMap = map ?: return
        if (!distanceX.isFinite() || !distanceY.isFinite()) return
        val dx = distanceX.coerceIn(-MAX_GESTURE_PIXELS, MAX_GESTURE_PIXELS)
        val dy = distanceY.coerceIn(-MAX_GESTURE_PIXELS, MAX_GESTURE_PIXELS)
        currentMap.scrollBy(-dx, -dy)
    }

    fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
        if (!hostStarted) return
        val currentMap = map ?: return
        if (!scaleFactor.isFinite() || scaleFactor <= 0f) return
        val boundedScale = scaleFactor.coerceIn(MIN_SCALE_FACTOR, MAX_SCALE_FACTOR)
        val zoomDelta = (ln(boundedScale.toDouble()) / LN_2).coerceIn(-MAX_ZOOM_DELTA, MAX_ZOOM_DELTA)
        val position = currentMap.cameraPosition
        val zoom = (position.zoom + zoomDelta).coerceIn(MIN_ZOOM, MAX_ZOOM)
        if (
            focusX >= 0f && focusY >= 0f && focusX.isFinite() && focusY.isFinite() &&
            surfaceWidth > 0 && surfaceHeight > 0
        ) {
            val x = focusX.coerceIn(0f, (surfaceWidth - 1).toFloat())
            val y = focusY.coerceIn(0f, (surfaceHeight - 1).toFloat())
            currentMap.animateCamera(
                CameraUpdateFactory.zoomBy(zoom - position.zoom, Point(x.toInt(), y.toInt()))
            )
        } else {
            currentMap.animateCamera(CameraUpdateFactory.zoomTo(zoom))
        }
    }

    fun zoomBy(delta: Double) {
        if (!hostStarted || !delta.isFinite()) return
        val currentMap = map ?: return
        val zoom = (currentMap.cameraPosition.zoom + delta.coerceIn(-1.0, 1.0))
            .coerceIn(MIN_ZOOM, MAX_ZOOM)
        currentMap.animateCamera(CameraUpdateFactory.zoomTo(zoom))
    }

    fun toggleRangeRings(): Boolean {
        showRangeRings = !showRangeRings
        activeStyle?.let { style ->
            updateLocationOverlay(style, state)
        }
        return showRangeRings
    }

    fun recenter() {
        if (!hostStarted) return
        val currentMap = map ?: return
        val validCoords = state.latitude.isFinite() && state.latitude in -90.0..90.0 &&
            state.longitude.isFinite() && state.longitude in -180.0..180.0
        val target = if (validCoords) {
            LatLng(state.latitude, state.longitude)
        } else {
            currentMap.cameraPosition.target
        }
        val zoom = carRingsFitZoom(if (validCoords) state.latitude else DEFAULT_LATITUDE)
            .coerceIn(MIN_ZOOM, MAX_ZOOM)
        currentMap.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(target)
                    .zoom(zoom)
                    .build()
            )
        )
    }

    fun close() {
        if (closed) return
        closed = true
        destroyDisplay()
        rendererScope.cancel()
        hostSurface = null
    }

    private fun ensureDisplay() {
        if (virtualDisplay != null || closed) return
        val surface = hostSurface ?: return
        if (!surface.isValid || surfaceWidth <= 0 || surfaceHeight <= 0 || surfaceDpi <= 0) return

        try {
            val display = displayManager.createVirtualDisplay(
                "GeoSweep",
                surfaceWidth,
                surfaceHeight,
                surfaceDpi,
                surface,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
            ) ?: return
            virtualDisplay = display

            val displayContext = context.createDisplayContext(display.display)
            val mapPresentation = Presentation(displayContext, display.display)
            presentation = mapPresentation
            createMapView(displayContext, mapPresentation)
            mapPresentation.show()
            startMapView()
            applyStableArea()
            surfaceArbiter.onCarSurfaceAvailable()
        } catch (error: RuntimeException) {
            Log.w(TAG, "Unable to initialize the car map surface", error)
            destroyDisplay()
        } catch (error: LinkageError) {
            // Native MapLibre load failures must not take down the whole car session.
            Log.e(TAG, "Native map library unavailable for the car surface", error)
            destroyDisplay()
        }
    }

    private fun replaceHostSurface(surface: Surface) {
        if (surface === hostSurface) return
        try {
            virtualDisplay?.setSurface(surface)
            hostSurface = surface
        } catch (error: RuntimeException) {
            Log.w(TAG, "Unable to update the car map surface", error)
            destroyDisplay()
            hostSurface = surface
        }
    }

    private fun createMapView(displayContext: Context, mapPresentation: Presentation) {
        MapLibre.getInstance(context.applicationContext)
        registerThermalListener()

        val initLat = state.latitude.takeIf { it.isFinite() && it in -90.0..90.0 } ?: DEFAULT_LATITUDE
        val initLon = state.longitude.takeIf { it.isFinite() && it in -180.0..180.0 } ?: DEFAULT_LONGITUDE
        val initialOptions = MapLibreMapOptions.createFromAttributes(displayContext)
            .compassEnabled(false)
            .logoEnabled(false)
            .camera(
                CameraPosition.Builder()
                    .target(LatLng(initLat, initLon))
                    .zoom(carRingsFitZoom(initLat))
                    .build()
            )
        val root = FrameLayout(displayContext)
        val view = MapView(displayContext, initialOptions).apply {
            setMaximumFps(currentMaxFps)
        }
        val stamp = CarTimelineStampView(displayContext).apply {
            applyNightMode(currentIsDarkMode)
            setSummary(state.lastIdentifySummary)
            setSurfaceDpi(surfaceDpi)
        }
        root.addView(
            view,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        root.addView(
            stamp,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.LEFT
            )
        )
        timelineStamp = stamp
        mapPresentation.setContentView(root)
        mapView = view
        view.onCreate(null)

        val mapGeneration = generation
        view.addOnDidFailLoadingMapListener { error ->
            if (closed || mapGeneration != generation || mapView !== view) return@addOnDidFailLoadingMapListener
            if (activeStyle == null && styleLoadRetries < MAX_STYLE_LOAD_RETRIES && styleRetryJob?.isActive != true) {
                val attempt = ++styleLoadRetries
                val retryStyleIsDark = currentIsDarkMode
                val retryRequestGeneration = styleRequestGeneration
                styleRetryJob = rendererScope.launch {
                    delay(attempt * 2_000L)
                    if (
                        shouldExecuteStyleRetry(
                            closed = closed,
                            retryMapGeneration = mapGeneration,
                            currentMapGeneration = generation,
                            hasActiveStyle = activeStyle != null,
                            retryRequestGeneration = retryRequestGeneration,
                            currentRequestGeneration = styleRequestGeneration,
                            retryIsDarkMode = retryStyleIsDark,
                            appliedStyleIsDark = appliedStyleIsDark,
                            currentIsDarkMode = currentIsDarkMode
                        )
                    ) {
                        val loadedMap = map ?: return@launch
                        applyMapStyle(loadedMap, view, mapGeneration, retryStyleIsDark, resetCamera = false)
                    }
                }
            } else if (activeStyle == null) {
                Log.w(TAG, "Car map style load failed: $error")
            }
        }
        view.getMapAsync { loadedMap ->
            if (closed || mapGeneration != generation || mapView !== view) return@getMapAsync
            map = loadedMap
            applyMapStyle(loadedMap, view, mapGeneration, currentIsDarkMode, resetCamera = true)
        }
    }

    private fun applyMapStyle(
        loadedMap: MapLibreMap,
        view: MapView,
        mapGeneration: Int,
        isDarkMode: Boolean,
        resetCamera: Boolean
    ) {
        styleRetryJob?.cancel()
        styleRetryJob = null
        val requestGeneration = ++styleRequestGeneration
        val styleUrl = if (isDarkMode) DARK_STYLE_URL else LIGHT_STYLE_URL
        appliedStyleIsDark = isDarkMode
        loadedMap.setStyle(Style.Builder().fromUri(styleUrl)) { style ->
            if (
                closed ||
                mapGeneration != generation ||
                mapView !== view ||
                requestGeneration != styleRequestGeneration
            ) return@setStyle
            styleLoadRetries = 0
            styleRetryJob?.cancel()
            styleRetryJob = null
            activeStyle = style
            ogcLayerStyleController.reset()
            locationOverlayManager.installLayers(style)
            ogcLayerStyleController.apply(style, state.ogcLayers)
            updateLocationOverlay(style, state)
            startTemporalPlayback(style)
            if (resetCamera) {
                val validCoords = state.latitude.isFinite() && state.latitude in -90.0..90.0 &&
                    state.longitude.isFinite() && state.longitude in -180.0..180.0
                val targetLat = if (validCoords) state.latitude else DEFAULT_LATITUDE
                val targetLon = if (validCoords) state.longitude else DEFAULT_LONGITUDE
                loadedMap.cameraPosition = CameraPosition.Builder()
                    .target(LatLng(targetLat, targetLon))
                    .zoom(carRingsFitZoom(targetLat))
                    .build()
            }
            applyStableArea()
        }
    }

    private fun resizeDisplay() {
        val display = virtualDisplay ?: run {
            ensureDisplay()
            return
        }
        if (surfaceWidth <= 0 || surfaceHeight <= 0 || surfaceDpi <= 0) return
        try {
            display.resize(surfaceWidth, surfaceHeight, surfaceDpi)
        } catch (error: RuntimeException) {
            Log.w(TAG, "Unable to resize the car map surface", error)
            destroyDisplay()
            ensureDisplay()
        }
    }

    private fun applyStableArea() {
        val width = surfaceWidth
        val height = surfaceHeight
        if (width <= 0 || height <= 0) return

        val stable = stableArea?.let {
            Rect(it).apply {
                if (!intersect(Rect(0, 0, width, height))) setEmpty()
            }
        }?.takeUnless { it.isEmpty }
        val insets = calculateStableInsets(
            width = width,
            height = height,
            stableLeft = stable?.left,
            stableTop = stable?.top,
            stableRight = stable?.let { width - it.right },
            stableBottom = stable?.let { height - it.bottom }
        )

        map?.let { currentMap ->
            val padding = doubleArrayOf(
                insets.left.toDouble(),
                insets.top.toDouble(),
                insets.right.toDouble(),
                insets.bottom.toDouble()
            )
            if (!padding.contentEquals(currentMap.cameraPosition.padding)) {
                currentMap.moveCamera(CameraUpdateFactory.paddingTo(padding))
                currentMap.uiSettings.invalidate()
            }
        }
        timelineStamp?.let { stamp ->
            stamp.setSurfaceDpi(surfaceDpi)
            val margin = stamp.dp(12f)
            val params = stamp.layoutParams as? FrameLayout.LayoutParams ?: return@let
            val nextLeft = insets.left + margin
            val nextRight = insets.right + margin
            val nextBottom = insets.bottom + margin
            if (params.leftMargin != nextLeft ||
                params.rightMargin != nextRight ||
                params.bottomMargin != nextBottom
            ) {
                params.leftMargin = nextLeft
                params.rightMargin = nextRight
                params.bottomMargin = nextBottom
                stamp.layoutParams = params
            }
        }
    }

    private fun updateLocationOverlay(style: Style, liveState: LiveGeoState) {
        val latitude = liveState.latitude
        val longitude = liveState.longitude
        val heading = liveState.fusedHeadingDegrees
        if (
            latitude.isFinite() && latitude in -90.0..90.0 &&
            longitude.isFinite() && longitude in -180.0..180.0 &&
            heading.isFinite()
        ) {
            locationOverlayManager.updateLocationAndRings(
                style = style,
                latitude = latitude,
                longitude = longitude,
                headingDegrees = heading,
                showRings = showRangeRings,
                isDarkTheme = currentIsDarkMode,
                isSignalLost = liveState.locationStale,
                zoom = map?.cameraPosition?.zoom ?: carRingsFitZoom(latitude),
                unitSystem = if (AppServicesContainer.isInitialized) {
                    AppServicesContainer.preferencesStore.unitSystem.value
                } else MeasurementSystem.IMPERIAL
            )
        }
    }

    private fun startMapView() {
        val view = mapView ?: return
        if (!hostStarted) return
        if (!mapViewStarted) {
            view.onStart()
            mapViewStarted = true
        }
        if (!mapViewResumed) {
            view.onResume()
            mapViewResumed = true
        }
    }

    private fun pauseMapView() {
        val view = mapView ?: return
        if (mapViewResumed) {
            view.onPause()
            mapViewResumed = false
        }
        if (mapViewStarted) {
            view.onStop()
            mapViewStarted = false
        }
    }

    private fun destroyDisplay() {
        generation += 1
        styleRequestGeneration += 1
        styleRetryJob?.cancel()
        styleRetryJob = null
        styleLoadRetries = 0
        unregisterThermalListener()
        temporalController?.pause()
        disposeTemporalPlayback()
        pauseMapView()
        map = null
        activeStyle = null
        appliedStyleIsDark = null
        ogcLayerStyleController.reset()
        mapView?.onDestroy()
        try {
            presentation?.dismiss()
        } catch (_: RuntimeException) {
        }
        virtualDisplay?.release()
        mapView = null
        timelineStamp = null
        presentation = null
        virtualDisplay = null
        surfaceWidth = 0
        surfaceHeight = 0
        surfaceDpi = 0
        surfaceArbiter.onCarSurfaceDestroyed()
    }

    private fun enforceStaticRadarFrame() {
        val controller = temporalController ?: return
        controller.pause()
        val lastIndex = controller.state.value.timestamps.lastIndex
        if (lastIndex >= 0 && controller.state.value.currentFrameIndex != lastIndex) {
            controller.seekTo(lastIndex)
        }
    }

    private fun registerThermalListener() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        if (thermalListener != null) return
        val pm = powerManager ?: return
        currentMaxFps = CarThermalFpsPolicy.resolveMaxFps(
            thermalStatus = runCatching { pm.currentThermalStatus }.getOrDefault(PowerManager.THERMAL_STATUS_NONE),
            currentFps = CarThermalFpsPolicy.BASE_MAX_FPS
        )
        registerThermalListenerApi29(pm)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun registerThermalListenerApi29(pm: PowerManager) {
        val listener = PowerManager.OnThermalStatusChangedListener { status ->
            val nextFps = CarThermalFpsPolicy.resolveMaxFps(status, currentMaxFps)
            if (nextFps != currentMaxFps) {
                currentMaxFps = nextFps
                mapView?.setMaximumFps(nextFps)
            }
        }
        try {
            pm.addThermalStatusListener(ContextCompat.getMainExecutor(context), listener)
            thermalListener = listener
        } catch (error: RuntimeException) {
            Log.w(TAG, "Unable to register PowerManager thermal status listener.", error)
        }
    }

    private fun unregisterThermalListener() {
        val listener = thermalListener ?: return
        thermalListener = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val pm = powerManager ?: return
            try {
                pm.removeThermalStatusListener(listener as PowerManager.OnThermalStatusChangedListener)
            } catch (_: RuntimeException) {
            }
        }
    }

    private fun startTemporalPlayback(style: Style) {
        disposeTemporalPlayback()
        val pendingClose = previousCloseJob
        val httpClient = if (AppServicesContainer.isInitialized) {
            AppServicesContainer.httpClient
        } else {
            return
        }
        val controller = TemporalPlaybackController(
            scope = rendererScope,
            layerPort = StyleTemporalLayerPort(style),
            preloader = OkHttpTemporalFramePreloader(
                httpClient = httpClient,
                probeBboxProvider = {
                    val target = map?.cameraPosition?.target
                    val lat = target?.latitude ?: state.latitude
                    val lon = target?.longitude ?: state.longitude
                    OkHttpTemporalFramePreloader.bboxForLatLon(lat, lon)
                },
                probeTileProvider = { layer ->
                    val target = map?.cameraPosition?.target
                    val lat = target?.latitude ?: state.latitude
                    val lon = target?.longitude ?: state.longitude
                    val zoom = (map?.cameraPosition?.zoom ?: DEFAULT_ZOOM).toInt().coerceIn(0, 12)
                    if (layer.probeTile.z == 0 && layer.probeTile.x == 0 && layer.probeTile.y == 0) {
                        OkHttpTemporalFramePreloader.tileForLatLon(lat, lon, zoom)
                    } else {
                        layer.probeTile
                    }
                }
            ),
            isCarMode = true,
            frameCacheIndex = if (AppServicesContainer.isInitialized) AppServicesContainer.temporalFrameCache else null
        )
        temporalController = controller
        temporalStateJob = rendererScope.launch {
            controller.state.collect { playback ->
                _playbackState.value = playback
                timelineStamp?.setPlaybackState(playback)
            }
        }
        temporalLoadJob = rendererScope.launch {
            try {
                pendingClose?.join()
                val initialWindow = if (AppServicesContainer.isInitialized) {
                    AppServicesContainer.preferencesStore.nexradHistoryWindow.value
                } else {
                    NexradHistoryWindow.DEFAULT
                }
                val radarConfig = TemporalLayerConfig(
                    layerId = "iem-nexrad-n0q",
                    layerName = "IEM NEXRAD N0Q",
                    tileUrlTemplate = IemRadarWmsUrlBuilder.ENDPOINT,
                    cadence = IemRadarTimeline.CADENCE,
                    maxFrames = 73,
                    opacity = 0.72f,
                    wmsTimeParameter = true
                )
                val end = IemRadarTimeline.liveEndFromDeviceClock(
                    Instant.now(), SharedOkHttpFactory.serverClockOffsetMs(),
                )
                val timestamps = IemRadarTimeline.range(end, initialWindow.duration)
                controller.loadTimeline(
                    config = radarConfig,
                    now = end,
                    observedTimestamps = timestamps
                )
                controller.seekTo(controller.state.value.timestamps.lastIndex)
                if (!_playbackDecision.value.allowAnimatedRadar) {
                    enforceStaticRadarFrame()
                }
                if (AppServicesContainer.isInitialized) {
                    var loadedWindow = initialWindow
                    AppServicesContainer.preferencesStore.nexradHistoryWindow.collectLatest { nextWindow ->
                        if (nextWindow == loadedWindow) delay(60_000L)
                        while (isActive) {
                            if (!hostStarted) {
                                delay(60_000L)
                                continue
                            }
                            controller.refreshTimeline(
                                radarConfig,
                                IemRadarTimeline.range(
                                    IemRadarTimeline.liveEndFromDeviceClock(
                                        Instant.now(), SharedOkHttpFactory.serverClockOffsetMs(),
                                    ),
                                    nextWindow.duration,
                                )
                            )
                            loadedWindow = nextWindow
                            if (!_playbackDecision.value.allowAnimatedRadar) {
                                enforceStaticRadarFrame()
                            }
                            delay(60_000L)
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "Car temporal playback could not be initialized.", error)
            }
        }
    }

    private fun disposeTemporalPlayback() {
        temporalLoadJob?.cancel()
        temporalLoadJob = null
        temporalStateJob?.cancel()
        temporalStateJob = null
        val controller = temporalController
        temporalController = null
        if (controller != null) {
            val priorCloseJob = previousCloseJob
            previousCloseJob = rendererScope.launch(start = CoroutineStart.UNDISPATCHED) {
                priorCloseJob?.join()
                controller.close()
            }
        }
        _playbackState.value = PlaybackState()
        timelineStamp?.setPlaybackState(PlaybackState())
    }

    private class StyleTemporalLayerPort(
        private val style: Style
    ) : MapLibreTemporalLayerPort {
        private var anchorResolved = false
        private var cachedAnchorLayerId: String? = null

        private fun resolveAnchorLayerId(): String? {
            val existing = cachedAnchorLayerId
            if (anchorResolved) {
                if (existing == null || style.getLayer(existing) != null) return existing
            }
            val resolved = style.layers.firstOrNull { it is SymbolLayer }?.id
                ?: when {
                    style.getLayer("geoauto-range-rings-casing") != null -> "geoauto-range-rings-casing"
                    style.getLayer("geoauto-range-rings-line") != null -> "geoauto-range-rings-line"
                    else -> null
                }
            cachedAnchorLayerId = resolved
            anchorResolved = true
            return resolved
        }

        override fun addRasterFrame(spec: TemporalRasterFrameSpec) {
            if (style.getSource(spec.sourceId) != null) return
            val source = RasterSource(
                spec.sourceId,
                TileSet("2.2.0", spec.tileUrlTemplate).apply {
                    minZoom = 0f
                    maxZoom = spec.maxZoom
                },
                spec.tileSize
            )
            style.addSource(source)
            try {
                val layer = RasterLayer(spec.rasterLayerId, spec.sourceId).apply {
                    setRasterOpacityTransition(SlidingRasterFramePool.INSTANT_OPACITY_TRANSITION)
                    setProperties(
                        PropertyFactory.rasterOpacity(SlidingRasterFramePool.PRELOAD_OPACITY),
                        PropertyFactory.rasterFadeDuration(spec.rasterFadeDurationMs.toFloat())
                    )
                }
                val anchorLayerId = resolveAnchorLayerId()
                if (anchorLayerId != null) {
                    style.addLayerBelow(layer, anchorLayerId)
                } else {
                    style.addLayer(layer)
                }
            } catch (error: RuntimeException) {
                runCatching { style.removeSource(spec.sourceId) }
                throw error
            }
        }

        override fun setRasterOpacity(rasterLayerId: String, opacity: Float) {
            style.getLayer(rasterLayerId)?.setProperties(
                PropertyFactory.rasterOpacity(SlidingRasterFramePool.mapLibreEffectiveOpacity(opacity))
            )
        }

        override fun removeRasterFrame(sourceId: String, rasterLayerId: String) {
            runCatching { style.removeLayer(rasterLayerId) }
            runCatching { style.removeSource(sourceId) }
        }
    }

    private fun carRingsFitZoom(latitude: Double): Double {
        val dpi = surfaceDpi.takeIf { it > 0 } ?: 160
        val scale = dpi / 160.0
        val stable = stableArea?.takeUnless { it.isEmpty }
        val usableWidthDp = ((stable?.width() ?: surfaceWidth).takeIf { it > 0 } ?: 800) / scale
        val usableHeightDp = ((stable?.height() ?: surfaceHeight).takeIf { it > 0 } ?: 420) / scale
        val minDp = minOf(usableWidthDp, usableHeightDp).coerceAtLeast(220.0)
        val unitSystem = if (AppServicesContainer.isInitialized) {
            AppServicesContainer.preferencesStore.unitSystem.value
        } else MeasurementSystem.IMPERIAL
        val outerRadiusMeters = RangeRingGeometryBuilder.ringsFor(unitSystem).maxOf { it.meters }
        val requiredMeters = outerRadiusMeters * 2.0 * 1.32
        val cosLat = cos(Math.toRadians(latitude.coerceIn(-85.0, 85.0)))
        val zoom = log2(EARTH_CIRCUMFERENCE_METERS * cosLat * minDp / (512.0 * requiredMeters))
        return zoom.takeIf { it.isFinite() }?.coerceIn(MIN_ZOOM, MAX_ZOOM) ?: DEFAULT_ZOOM
    }

    private companion object {
        const val TAG = "CarMapRenderer"
        const val MAX_STYLE_LOAD_RETRIES = 3
        const val DARK_STYLE_URL = "https://tiles.openfreemap.org/styles/dark"
        const val LIGHT_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
        const val DEFAULT_ZOOM = 9.8
        const val EARTH_CIRCUMFERENCE_METERS = 40_075_016.686
        const val DEFAULT_LATITUDE = 39.0707
        const val DEFAULT_LONGITUDE = -75.5602
        const val MIN_ZOOM = 3.0
        const val MAX_ZOOM = 18.0
        const val MAX_ZOOM_DELTA = 1.0
        const val MIN_SCALE_FACTOR = 0.5f
        const val MAX_SCALE_FACTOR = 2.0f
        const val MAX_GESTURE_PIXELS = 250f
        const val LN_2 = 0.6931471805599453
    }
}
