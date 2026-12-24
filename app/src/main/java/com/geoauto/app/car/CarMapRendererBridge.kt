package com.geoauto.app.car

import android.graphics.Rect
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.data.LiveGeoState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import com.geoauto.app.networking.SharedOkHttpFactory
import com.geoauto.app.ui.identify.EdrTelemetryMapper
import com.geoauto.app.data.EdrResult
import java.time.Instant
import kotlinx.coroutines.launch

/**
 * Bridge contract connecting [GeoWeatherCarScreen] / [GeoCarSession] to GeoSweep's
 * MapLibre Native [CarMapRenderer], temporal radar playback loop, and OGC EDR identify client.
 */
interface CarMapRendererBridge {
    /** SurfaceCallback passed to AppManager.setSurfaceCallback for MapLibre VirtualDisplay rendering. */
    val surfaceCallback: SurfaceCallback

    fun recenterOnUser()
    fun toggleRangeRings()
    fun zoomIn()
    fun zoomOut()

    /**
     * Triggers an explicit OGC API - EDR point identify at the current map center / vehicle location
     * and invokes [onResult] with a concise single-line telemetry summary for CarToast.
     */
    fun triggerPointIdentify(onResult: (summaryText: String) -> Unit)

    /** Starts or pauses the 6-hour radar animation loop on the car surface. */
    fun setRadarPlaybackActive(playing: Boolean)

    /** Immediately pauses animation and snaps to the latest live static radar frame. */
    fun snapToLatestStaticFrame()

    /** Applies the session's authoritative vehicle-motion decision to renderer playback. */
    fun setVehicleMoving(isMoving: Boolean)
}

internal class GeoCarMapRendererBridge(
    private val carContext: CarContext,
    private val mapRenderer: CarMapRenderer = CarMapRenderer(carContext)
) : CarMapRendererBridge {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var identifyJob: Job? = null

    val playbackState: StateFlow<com.geoauto.app.temporal.PlaybackState>
        get() = mapRenderer.playbackState

    override val surfaceCallback: SurfaceCallback = object : SurfaceCallback {
        override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
            mapRenderer.onSurfaceAvailable(surfaceContainer)
        }

        override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
            mapRenderer.onSurfaceDestroyed(surfaceContainer)
        }

        override fun onStableAreaChanged(stableArea: Rect) {
            mapRenderer.onStableAreaChanged(stableArea)
        }

        override fun onScroll(distanceX: Float, distanceY: Float) {
            mapRenderer.onScroll(distanceX, distanceY)
        }

        override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
            mapRenderer.onScale(focusX, focusY, scaleFactor)
        }
    }

    init {
        mapRenderer.updateState(LiveGeoRepository.state.value)
    }

    fun onHostStarted() {
        mapRenderer.applyNightMode(carContext.isDarkMode)
        mapRenderer.onHostStarted()
    }

    fun onHostStopped() {
        identifyJob?.cancel()
        identifyJob = null
        mapRenderer.onHostStopped()
    }

    fun applyNightMode(isDarkMode: Boolean) {
        mapRenderer.applyNightMode(isDarkMode)
    }

    fun updateState(state: LiveGeoState) {
        mapRenderer.updateState(state)
    }

    fun close() {
        identifyJob?.cancel()
        identifyJob = null
        scope.cancel()
        mapRenderer.close()
    }

    override fun recenterOnUser() {
        mapRenderer.recenter()
    }

    override fun toggleRangeRings() {
        val visible = mapRenderer.toggleRangeRings()
        CarToast.makeText(
            carContext,
            if (visible) "Range rings shown" else "Range rings hidden",
            CarToast.LENGTH_SHORT
        ).show()
    }

    override fun zoomIn() {
        mapRenderer.zoomBy(1.0)
    }

    override fun zoomOut() {
        mapRenderer.zoomBy(-1.0)
    }

    override fun triggerPointIdentify(onResult: (summaryText: String) -> Unit) {
        val (lon, lat) = mapRenderer.currentIdentifyTarget()
        identifyJob?.cancel()
        val requestId = LiveGeoRepository.identifyAt(lon, lat)
        identifyJob = scope.launch {
            val state = LiveGeoRepository.state.first {
                it.identifyRequestId > requestId || (it.identifyRequestId == requestId && !it.isIdentifying)
            }
            if (state.identifyRequestId != requestId) {
                onResult("Identify changed on another surface. Retry to query this point.")
            } else {
                val stale = state.lastEdrResult is EdrResult.Success && !EdrTelemetryMapper.isFresh(
                    state.lastEdrResult, Instant.now(), SharedOkHttpFactory.serverClockOffsetMs()
                )
                onResult(if (stale) "STALE - ${state.lastIdentifySummary}" else state.lastIdentifySummary)
            }
        }
    }

    override fun setRadarPlaybackActive(playing: Boolean) {
        mapRenderer.setRadarPlaybackActive(playing)
    }

    override fun snapToLatestStaticFrame() {
        mapRenderer.snapToLatestStaticFrame()
    }

    override fun setVehicleMoving(isMoving: Boolean) {
        mapRenderer.setVehicleMoving(isMoving)
    }
}
