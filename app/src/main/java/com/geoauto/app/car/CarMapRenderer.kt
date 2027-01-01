package com.geoauto.app.car

import com.geoauto.app.geo.GeoPoint
import android.app.Presentation
import android.content.Context
import android.content.res.Configuration
import android.graphics.Point
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Build
import android.os.PowerManager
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
import com.geoauto.app.config.MeasurementSystem
import timber.log.Timber
import com.geoauto.app.data.LiveGeoState
import com.geoauto.app.map.LocationAndRangeOverlayManager
import com.geoauto.app.map.getViewportMapAsync
import com.geoauto.app.map.OgcLayerStyleController
import com.geoauto.app.offline.BasemapRecovery
import com.geoauto.app.networking.NetworkTransport
import com.geoauto.app.networking.SharedOkHttpFactory
import com.geoauto.app.map.RangeRingGeometryBuilder
import com.geoauto.app.temporal.IemRadarLayerConfig
import com.geoauto.app.temporal.MapLibreTemporalLayerPort
import com.geoauto.app.temporal.PlaybackState
import com.geoauto.app.temporal.TemporalPlaybackController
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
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
import kotlin.math.log2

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
    private val enforceParkGate: Boolean = BuildConfig.ENFORCE_CAR_PARK_GATE,
    initialState: LiveGeoState = LiveGeoState(),
) {
    private val displayManager = context.getSystemService(DisplayManager::class.java)
    private val powerManager = context.getSystemService(PowerManager::class.java)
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
    private val locationOverlayManager = LocationAndRangeOverlayManager(rendererScope)
    private var timelineStamp: CarTimelineStampView? = null
    private var temporalController: TemporalPlaybackController? = null
    private var previousCloseJob: Job? = null
    private var temporalStateJob: Job? = null
    private var temporalLoadJob: Job? = null
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var surfaceDpi = 0
    private var stableArea: Rect? = null
    private var state: LiveGeoState = initialState
    private val hostActive = MutableStateFlow(false)
    private val hostStarted get() = hostActive.value
    private var mapViewStarted = false
    private var mapViewResumed = false
    private var generation = 0
    private var styleRequestGeneration = 0L
    private var styleLoadRetries = 0
    private var styleRetryJob: Job? = null
    private var basemapObserver: Job? = null
    private var styleSelection: Job? = null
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
        hostActive.value = true
        startMapView()
    }

    fun onHostStopped() {
        hostActive.value = false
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
    fun currentIdentifyTarget(): GeoPoint {
        val target = map?.cameraPosition?.target
        if (target != null && isValidLatLon(target.latitude, target.longitude)) {
            return GeoPoint(target.latitude, target.longitude)
        }
        return GeoPoint(state.latitude, state.longitude)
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
        val zoomDelta = log2(boundedScale.toDouble()).coerceIn(-MAX_ZOOM_DELTA, MAX_ZOOM_DELTA)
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
        val validCoords = isValidLatLon(state.latitude, state.longitude)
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
            Timber.tag(TAG).w(error, "Unable to initialize the car map surface")
            destroyDisplay()
        } catch (error: LinkageError) {
            // Native MapLibre load failures must not take down the whole car session.
            Timber.tag(TAG).e(error, "Native map library unavailable for the car surface")
            destroyDisplay()
        }
    }

    private fun replaceHostSurface(surface: Surface) {
        if (surface === hostSurface) return
        try {
            virtualDisplay?.setSurface(surface)
            hostSurface = surface
        } catch (error: RuntimeException) {
            Timber.tag(TAG).w(error, "Unable to update the car map surface")
            destroyDisplay()
            hostSurface = surface
        }
    }

    private fun createMapView(displayContext: Context, mapPresentation: Presentation) {
        MapLibre.getInstance(context.applicationContext)
        registerThermalListener()

        val validCoords = isValidLatLon(state.latitude, state.longitude)
        val initLat = if (validCoords) state.latitude else DEFAULT_LATITUDE
        val initLon = if (validCoords) state.longitude else DEFAULT_LONGITUDE
        val initialOptions = MapLibreMapOptions.createFromAttributes(displayContext)
            .setPrefetchZoomDelta(0)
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
                Gravity.BOTTOM or Gravity.START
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
                    delay(
                        if (attempt == 1) {
                            INITIAL_STYLE_RETRY_DELAY_MS
                        } else {
                            SUBSEQUENT_STYLE_RETRY_DELAY_MS
                        },
                    )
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
                Timber.tag(TAG).w("Car map style load failed: %s", error)
            }
        }
        view.getViewportMapAsync { loadedMap ->
            if (closed || mapGeneration != generation || mapView !== view) return@getViewportMapAsync
            map = loadedMap
            val services = AppServicesContainer
            basemapObserver?.cancel()
            basemapObserver = rendererScope.launch {
                launch { runCatching { services.offlineCacheManager.refresh() } }
                var first = true
                combine(services.basemapStore.options, services.networkMonitor.state,
                    SharedOkHttpFactory.fairUseBackoffInterceptor.activeCooldown,
                    services.offlineCacheManager.regions) { options, network, backoff, regions ->
                    val cooldown = backoff?.takeIf { it.host == com.geoauto.app.data.DefaultEndpoints.OPENFREEMAP_HOST }
                    val offline = network.transport == NetworkTransport.OFFLINE
                    val saved = if (offline) regions.filter { it.isComplete }.map { it.id } else emptyList()
                    Triple(options, offline, cooldown to saved)
                }.distinctUntilChanged().collect {
                    if (closed || mapGeneration != generation || mapView !== view) return@collect
                    styleLoadRetries = 0
                    applyMapStyle(loadedMap, view, mapGeneration, currentIsDarkMode, resetCamera = first)
                    first = false
                }
            }
        }
    }

    @Suppress("CyclomaticComplexMethod")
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
        appliedStyleIsDark = isDarkMode
        activeStyle = null
        styleSelection?.cancel()
        styleSelection = rendererScope.launch {
            val services = AppServicesContainer
            val pos = loadedMap.cameraPosition
            val region = BasemapRecovery.matchingRegion(services.offlineCacheManager.regions.value,
                if (resetCamera) state.latitude else pos.target?.latitude ?: state.latitude,
                if (resetCamera) state.longitude else pos.target?.longitude ?: state.longitude,
                if (resetCamera) carRingsFitZoom(state.latitude) else pos.zoom)
            val choice = BasemapRecovery.select(services.basemapStore, services.basemapStore.options.value,
                isDarkMode, services.networkMonitor.state.value.transport, region, styleLoadRetries)
            if (
                closed ||
                mapGeneration != generation ||
                mapView !== view ||
                requestGeneration != styleRequestGeneration
            ) return@launch
            styleLoadRetries = choice.step
            loadedMap.setStyle(choice.builder()) { style ->
                if (
                    closed ||
                    mapGeneration != generation ||
                    mapView !== view ||
                    requestGeneration != styleRequestGeneration
                ) return@setStyle
                styleRetryJob?.cancel()
                styleRetryJob = null
                activeStyle = style
                ogcLayerStyleController.reset()
                locationOverlayManager.installLayers(style)
                ogcLayerStyleController.apply(style, state.ogcLayers)
                updateLocationOverlay(style, state)
                startTemporalPlayback(style, view)
                if (resetCamera) {
                    val validCoords = isValidLatLon(state.latitude, state.longitude)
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
            Timber.tag(TAG).w(error, "Unable to resize the car map surface")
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
        if (isValidLatLon(latitude, longitude) && heading.isFinite()) {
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
        locationOverlayManager.cancelRingBuild()
        generation += 1
        styleRequestGeneration += 1
        basemapObserver?.cancel()
        styleSelection?.cancel()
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
                rendererScope.launch {
                    temporalController?.onMemoryOrThermalPressure(nextFps == CarThermalFpsPolicy.THROTTLED_MAX_FPS)
                }
            }
        }
        try {
            pm.addThermalStatusListener(ContextCompat.getMainExecutor(context), listener)
            thermalListener = listener
        } catch (error: RuntimeException) {
            Timber.tag(TAG).w(error, "Unable to register PowerManager thermal status listener.")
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

    private fun startTemporalPlayback(style: Style, view: MapView) {
        disposeTemporalPlayback()
        val pendingClose = previousCloseJob
        if (!AppServicesContainer.isInitialized) return
        val preferencesStore = AppServicesContainer.preferencesStore
        val controller = TemporalPlaybackController(
            scope = rendererScope,
            layerPort = createTemporalLayerPort(style, view),
            isCarMode = true,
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
                controller.onMemoryOrThermalPressure(currentMaxFps == CarThermalFpsPolicy.THROTTLED_MAX_FPS)
                combine(
                    hostActive,
                    preferencesStore.nexradEnabled,
                    preferencesStore.nexradOpacity,
                    preferencesStore.nexradHistoryWindow,
                ) { started, enabled, opacity, window ->
                    if (started && enabled && opacity > 0f) opacity to window else null
                }.distinctUntilChanged().collectLatest { selection ->
                    if (selection == null) {
                        controller.close()
                        return@collectLatest
                    }
                    val (opacity, window) = selection
                    controller.setOpacity(opacity)
                    val radarConfig = IemRadarLayerConfig.create(opacity)
                    while (isActive) {
                        // refreshTimeline loads the latest frame on the first visible window.
                        IemRadarLayerConfig.refreshOnce(
                            controller = controller,
                            config = radarConfig,
                            windowDuration = window.duration,
                            latestScan = AppServicesContainer.radarScans::latest,
                        )
                        if (!_playbackDecision.value.allowAnimatedRadar) {
                            enforceStaticRadarFrame()
                        }
                        delay(60_000L)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Timber.tag(TAG).w(error, "Car temporal playback could not be initialized.")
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

    private fun createTemporalLayerPort(style: Style, view: MapView): MapLibreTemporalLayerPort =
        com.geoauto.app.map.MapLibreTemporalLayerPortAdapter(
            style = style,
            mapView = view,
            removeSourceOnLayerFailure = true,
        )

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
        return com.geoauto.app.geo.WebMercator.ringsFitZoom(
            minDimensionDp = minDp,
            latitude = latitude,
            outerRadiusMeters = outerRadiusMeters,
            margin = 1.32,
            minZoom = MIN_ZOOM,
            maxZoom = MAX_ZOOM,
            defaultZoom = DEFAULT_ZOOM,
        )
    }

    private companion object {
        const val TAG = "CarMapRenderer"
        const val MAX_STYLE_LOAD_RETRIES = 4
        private const val INITIAL_STYLE_RETRY_DELAY_MS = 1_000L
        private const val SUBSEQUENT_STYLE_RETRY_DELAY_MS = 250L
        const val DARK_STYLE_URL = com.geoauto.app.data.DefaultEndpoints.DARK_STYLE_URL
        const val LIGHT_STYLE_URL = com.geoauto.app.data.DefaultEndpoints.LIGHT_STYLE_URL
        const val DEFAULT_ZOOM = 9.8
        const val DEFAULT_LATITUDE = com.geoauto.app.data.DefaultEndpoints.DEFAULT_LATITUDE
        const val DEFAULT_LONGITUDE = com.geoauto.app.data.DefaultEndpoints.DEFAULT_LONGITUDE
        const val MIN_ZOOM = 3.0
        const val MAX_ZOOM = 18.0
        const val MAX_ZOOM_DELTA = 1.0
        const val MIN_SCALE_FACTOR = 0.5f
        const val MAX_SCALE_FACTOR = 2.0f
        const val MAX_GESTURE_PIXELS = 250f

        fun isValidLatLon(latitude: Double, longitude: Double): Boolean =
            GeoPoint.inBounds(latitude, longitude)
    }
}
