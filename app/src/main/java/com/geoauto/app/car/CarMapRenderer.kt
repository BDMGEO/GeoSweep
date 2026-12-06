package com.geoauto.app.car

import android.app.Presentation
import android.content.Context
import android.content.res.Configuration
import android.graphics.Point
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.util.Log
import android.view.Gravity
import android.view.Surface
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.car.app.SurfaceContainer
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.data.LiveGeoState
import com.geoauto.app.map.LocationAndRangeOverlayManager
import com.geoauto.app.map.OgcLayerStyleController
import com.geoauto.app.temporal.MapLibreTemporalLayerPort
import com.geoauto.app.temporal.OkHttpTemporalFramePreloader
import com.geoauto.app.temporal.PlaybackState
import com.geoauto.app.temporal.TemporalCollectionExtentClient
import com.geoauto.app.temporal.TemporalLayerConfig
import com.geoauto.app.temporal.TemporalPlaybackController
import com.geoauto.app.temporal.TemporalRasterFrameSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import java.time.Duration
import kotlin.math.ln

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

internal class CarMapRenderer(private val context: Context) {
    private val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    private val rendererScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _playbackState = MutableStateFlow(PlaybackState())
    val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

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
    private var closed = false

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
        applyStableArea()
    }

    fun onSurfaceChanged(container: SurfaceContainer) {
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

    fun updateState(newState: LiveGeoState) {
        state = newState
        timelineStamp?.setSummary(newState.lastIdentifySummary)
        activeStyle?.let { style ->
            ogcLayerStyleController.apply(style, newState.ogcLayers)
            updateLocationOverlay(style, newState)
        }
    }

    fun togglePlayback() {
        val controller = temporalController ?: return
        if (controller.state.value.isPlaying) {
            controller.pause()
        } else {
            controller.play()
        }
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

    fun recenter() {
        if (!hostStarted) return
        val currentMap = map ?: return
        val zoom = currentMap.cameraPosition.zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        val target = if (
            state.latitude.isFinite() && state.latitude in -90.0..90.0 &&
            state.longitude.isFinite() && state.longitude in -180.0..180.0
        ) {
            LatLng(state.latitude, state.longitude)
        } else {
            currentMap.cameraPosition.target
        }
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
        } catch (error: RuntimeException) {
            Log.w(TAG, "Unable to initialize the car map surface", error)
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

        val root = FrameLayout(displayContext)
        val view = MapView(displayContext)
        val stamp = CarTimelineStampView(displayContext).apply {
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

        val isNightMode =
            (displayContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        val styleUrl = if (isNightMode) DARK_STYLE_URL else LIGHT_STYLE_URL

        val mapGeneration = generation
        view.getMapAsync { loadedMap ->
            if (closed || mapGeneration != generation || mapView !== view) return@getMapAsync
            loadedMap.setStyle(Style.Builder().fromUri(styleUrl)) { style ->
                if (closed || mapGeneration != generation || mapView !== view) return@setStyle
                activeStyle = style
                ogcLayerStyleController.reset()
                val tileSet = TileSet("2.2.0", state.ogcTileTemplateUrl).apply {
                    minZoom = 0f
                    maxZoom = 18f
                }
                style.addSource(RasterSource("car-ogc-tiles-src", tileSet, 256))
                style.addLayer(
                    RasterLayer("car-ogc-tiles-layer", "car-ogc-tiles-src").apply {
                        setProperties(PropertyFactory.rasterOpacity(0.65f))
                    }
                )
                ogcLayerStyleController.apply(style, state.ogcLayers)
                locationOverlayManager.installLayers(style)
                updateLocationOverlay(style, state)
                map = loadedMap
                startTemporalPlayback(style)
                val target = if (
                    state.latitude.isFinite() && state.latitude in -90.0..90.0 &&
                    state.longitude.isFinite() && state.longitude in -180.0..180.0
                ) {
                    LatLng(state.latitude, state.longitude)
                } else {
                    LatLng(DEFAULT_LATITUDE, DEFAULT_LONGITUDE)
                }
                loadedMap.cameraPosition = CameraPosition.Builder()
                    .target(target)
                    .zoom(DEFAULT_ZOOM)
                    .build()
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

        map?.setPadding(insets.left, insets.top, insets.right, insets.bottom)
        timelineStamp?.let { stamp ->
            stamp.setSurfaceDpi(surfaceDpi)
            val margin = stamp.dp(12f)
            val params = stamp.layoutParams as? FrameLayout.LayoutParams ?: return@let
            params.leftMargin = insets.left + margin
            params.bottomMargin = insets.bottom + margin
            stamp.layoutParams = params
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
                headingDegrees = heading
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
        disposeTemporalPlayback()
        pauseMapView()
        map = null
        activeStyle = null
        ogcLayerStyleController.reset()
        mapView?.onDestroy()
        mapView = null
        timelineStamp = null
        try {
            presentation?.dismiss()
        } catch (_: RuntimeException) {
        }
        presentation = null
        virtualDisplay?.release()
        virtualDisplay = null
        surfaceWidth = 0
        surfaceHeight = 0
        surfaceDpi = 0
    }

    private fun startTemporalPlayback(style: Style) {
        disposeTemporalPlayback()
        val controller = TemporalPlaybackController(
            scope = rendererScope,
            layerPort = StyleTemporalLayerPort(style),
            preloader = OkHttpTemporalFramePreloader(AppServicesContainer.httpClient)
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
                    )
                )
                controller.seekTo(controller.state.value.timestamps.lastIndex)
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
            rendererScope.launch(start = CoroutineStart.UNDISPATCHED) {
                controller.close()
            }
        }
        _playbackState.value = PlaybackState()
        timelineStamp?.setPlaybackState(PlaybackState())
    }

    private class StyleTemporalLayerPort(
        private val style: Style
    ) : MapLibreTemporalLayerPort {
        override fun addRasterFrame(spec: TemporalRasterFrameSpec) {
            if (style.getSource(spec.sourceId) != null) return
            val source = RasterSource(
                spec.sourceId,
                TileSet("2.2.0", spec.tileUrlTemplate).apply {
                    minZoom = 0f
                    maxZoom = 18f
                },
                spec.tileSize
            )
            style.addSource(source)
            try {
                style.addLayer(
                    RasterLayer(spec.rasterLayerId, spec.sourceId).apply {
                        setProperties(PropertyFactory.rasterOpacity(0f))
                    }
                )
            } catch (error: RuntimeException) {
                runCatching { style.removeSource(spec.sourceId) }
                throw error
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

    private companion object {
        const val TAG = "CarMapRenderer"
        const val DARK_STYLE_URL = "https://tiles.openfreemap.org/styles/dark"
        const val LIGHT_STYLE_URL = "https://tiles.openfreemap.org/styles/bright"
        const val DEFAULT_ZOOM = 10.0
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
