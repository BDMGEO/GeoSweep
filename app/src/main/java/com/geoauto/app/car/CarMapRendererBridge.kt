package com.geoauto.app.car

import android.graphics.Rect
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.data.IdentifyState
import com.geoauto.app.data.LiveGeoState
import com.geoauto.app.data.PointIdentifyService
import com.geoauto.app.data.network.NoOgcCredentialProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import com.geoauto.app.networking.SharedOkHttpFactory
import com.geoauto.app.ui.identify.EdrTelemetryMapper
import java.time.Instant
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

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
    initialState: LiveGeoState = LiveGeoState(),
    private val mapRenderer: CarMapRenderer = CarMapRenderer(carContext, initialState = initialState),
    private val identifyServiceProvider: () -> PointIdentifyService = {
        if (AppServicesContainer.isInitialized) {
            AppServicesContainer.pointIdentifyService
        } else {
            PointIdentifyService(
                httpClient = OkHttpClient(),
                credentialProvider = NoOgcCredentialProvider,
            )
        }
    },
) : CarMapRendererBridge {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var identifyJob: Job? = null
    private var latestState: LiveGeoState = initialState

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
        mapRenderer.updateState(initialState)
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
        latestState = state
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
        val point = mapRenderer.currentIdentifyTarget()
        val configSnapshot = latestState
        identifyJob?.cancel()
        identifyJob = scope.launch {
            val service = identifyServiceProvider()
            val resolved = service.resolvePlan(
                edrBaseUrl = configSnapshot.edrBaseUrl,
                edrCollectionId = configSnapshot.edrCollectionId,
                point = point,
                catalogEndpoint = com.geoauto.app.data.LiveGeoRepository.selectedEdrPreset(
                    configSnapshot.edrBaseUrl, configSnapshot.edrCollectionId,
                ),
            )
            val outcome = service.identify(resolved)
            val stale = outcome is IdentifyState.Succeeded && !EdrTelemetryMapper.isFresh(
                outcome.result,
                Instant.now(),
                SharedOkHttpFactory.serverClockOffsetMs(),
            )
            onResult(if (stale) "STALE - ${outcome.summary}" else outcome.summary)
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
