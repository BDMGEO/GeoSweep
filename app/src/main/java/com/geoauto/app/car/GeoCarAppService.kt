package com.geoauto.app.car

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.util.Log
import androidx.annotation.DrawableRes
import androidx.car.app.AppManager
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Distance
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.navigation.model.RoutingInfo
import androidx.car.app.navigation.model.Step
import androidx.car.app.validation.HostValidator
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.geoauto.app.R
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.data.LiveGeoState
import com.geoauto.app.location.LocationForegroundService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

internal data class CarTemplateRenderKey(
    val summary: String,
    val formattedCoords: String
) {
    companion object {
        fun from(state: LiveGeoState): CarTemplateRenderKey = CarTemplateRenderKey(
            summary = state.lastIdentifySummary,
            formattedCoords = "Lat %.4f, Lon %.4f".format(Locale.US, state.latitude, state.longitude)
        )
    }
}

class GeoCarAppService : CarAppService() {
    override fun createHostValidator(): HostValidator {
        // Debuggable (sideload/DHU) builds accept any host; release builds enforce the allowlist.
        return CarHostValidators.create(
            this,
            allowAll = CarHostValidators.shouldAllowAllCarHosts(applicationInfo.flags)
        )
    }

    override fun onCreateSession(): Session {
        return GeoCarSession()
    }
}

class GeoCarSession : Session() {
    override fun onCreateScreen(intent: Intent): Screen {
        return GeoMapCarScreen(carContext)
    }
}

class GeoMapCarScreen(carContext: CarContext) : Screen(carContext), DefaultLifecycleObserver {
    private val hostContext = carContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mapRenderer = CarMapRenderer(carContext)
    private val appManager = carContext.getCarService(AppManager::class.java)
    private var stateJob: Job? = null
    private var playbackStateJob: Job? = null
    private var locationServiceStarted = false
    private var lastInvalidatedRenderKey: CarTemplateRenderKey? = null
    private var lastInvalidatedIsPlaying: Boolean? = null

    private val surfaceCallback = object : SurfaceCallback {
        override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
            // Car App 1.4 reports surface size/DPI changes through repeated availability callbacks.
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
        lifecycle.addObserver(this)
        appManager.setSurfaceCallback(surfaceCallback)
        mapRenderer.updateState(LiveGeoRepository.state.value)
    }

    override fun onStart(owner: LifecycleOwner) {
        startLocationServiceIfPermitted()
        mapRenderer.onHostStarted()
        stateJob?.cancel()
        stateJob = scope.launch {
            LiveGeoRepository.state.collect { state ->
                mapRenderer.updateState(state)
                val renderKey = CarTemplateRenderKey.from(state)
                if (renderKey != lastInvalidatedRenderKey) {
                    lastInvalidatedRenderKey = renderKey
                    invalidate()
                }
            }
        }
        playbackStateJob?.cancel()
        playbackStateJob = scope.launch {
            mapRenderer.playbackState.collect { playback ->
                if (playback.isPlaying != lastInvalidatedIsPlaying) {
                    lastInvalidatedIsPlaying = playback.isPlaying
                    invalidate()
                }
            }
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        stateJob?.cancel()
        stateJob = null
        playbackStateJob?.cancel()
        playbackStateJob = null
        mapRenderer.onHostStopped()
        stopLocationService()
    }

    override fun onDestroy(owner: LifecycleOwner) {
        stateJob?.cancel()
        stateJob = null
        playbackStateJob?.cancel()
        playbackStateJob = null
        stopLocationService()
        scope.cancel()
        try {
            appManager.setSurfaceCallback(null)
        } catch (_: RuntimeException) {
        }
        mapRenderer.close()
    }

    private fun startLocationServiceIfPermitted() {
        val hasLocationPermission =
            hostContext.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED ||
                hostContext.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        if (!hasLocationPermission || locationServiceStarted) return

        try {
            LocationForegroundService.start(hostContext)
            locationServiceStarted = true
        } catch (error: SecurityException) {
            Log.w(TAG, "Location foreground service could not start; check location permissions.", error)
        } catch (error: IllegalStateException) {
            Log.w(TAG, "Location foreground service start was not allowed by the system.", error)
        }
    }

    private fun stopLocationService() {
        if (!locationServiceStarted) return
        LocationForegroundService.stop(hostContext)
        locationServiceStarted = false
    }

    override fun onGetTemplate(): Template {
        val state = LiveGeoRepository.state.value
        val renderKey = CarTemplateRenderKey.from(state)
        val isPlaying = mapRenderer.playbackState.value.isPlaying
        lastInvalidatedRenderKey = renderKey
        lastInvalidatedIsPlaying = isPlaying

        val actionStrip = ActionStrip.Builder()
            .addAction(
                Action.Builder()
                    .setTitle(hostContext.getString(R.string.auto_action_identify))
                    .setIcon(carIcon(R.drawable.ic_auto_identify, GeoSweepCarPalette.IdentifyAccent))
                    .setOnClickListener {
                        LiveGeoRepository.identifyCurrentPosition()
                    }
                    .build()
            )
            .addAction(
                Action.Builder()
                    .setTitle(
                        hostContext.getString(
                            if (isPlaying) R.string.auto_action_pause_6h else R.string.auto_action_play_6h
                        )
                    )
                    .setIcon(
                        carIcon(
                            if (isPlaying) R.drawable.ic_auto_pause_6h else R.drawable.ic_auto_play_6h
                        )
                    )
                    .setOnClickListener {
                        mapRenderer.togglePlayback()
                        invalidate()
                    }
                    .build()
            )
            .build()

        // Car App Library requires mapActionStrip actions to have an icon and no title.
        val mapActionStrip = ActionStrip.Builder()
            .addAction(
                Action.Builder()
                    .setIcon(carIcon(R.drawable.ic_auto_zoom_in))
                    .setOnClickListener { mapRenderer.zoomBy(1.0) }
                    .build()
            )
            .addAction(
                Action.Builder()
                    .setIcon(carIcon(R.drawable.ic_auto_zoom_out))
                    .setOnClickListener { mapRenderer.zoomBy(-1.0) }
                    .build()
            )
            .addAction(
                Action.Builder()
                    .setIcon(carIcon(R.drawable.ic_auto_recenter))
                    .setOnClickListener { mapRenderer.recenter() }
                    .build()
            )
            .build()

        val step = Step.Builder(renderKey.summary)
            .setRoad(renderKey.formattedCoords)
            .build()

        val routingInfo = RoutingInfo.Builder()
            .setCurrentStep(step, Distance.create(0.0, Distance.UNIT_KILOMETERS))
            .build()

        val templateBuilder = NavigationTemplate.Builder()
            .setActionStrip(actionStrip)
            .setNavigationInfo(routingInfo)
            .setBackgroundColor(GeoSweepCarPalette.NavigationCardBackground)

        if (hostContext.carAppApiLevel >= 2) {
            templateBuilder.setMapActionStrip(mapActionStrip)
        }
        return templateBuilder.build()
    }

    private fun carIcon(@DrawableRes drawableRes: Int, tint: CarColor? = null): CarIcon {
        val builder = CarIcon.Builder(IconCompat.createWithResource(hostContext, drawableRes))
        if (tint != null) {
            builder.setTint(tint)
        }
        return builder.build()
    }

    private companion object {
        const val TAG = "GeoMapCarScreen"
    }
}
