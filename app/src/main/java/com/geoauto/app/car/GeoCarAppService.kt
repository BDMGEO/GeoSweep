package com.geoauto.app.car

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.util.Log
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
import androidx.car.app.model.Distance
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.navigation.model.RoutingInfo
import androidx.car.app.navigation.model.Step
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.location.LocationForegroundService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class GeoCarAppService : CarAppService() {
    override fun createHostValidator(): HostValidator {
        // Debuggable (sideload/DHU) builds accept any host; release builds enforce the allowlist.
        val debuggable = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        return CarHostValidators.create(this, allowAll = debuggable)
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
                invalidate()
            }
        }
        playbackStateJob?.cancel()
        playbackStateJob = scope.launch {
            mapRenderer.playbackState.collect {
                invalidate()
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

        val actionStrip = ActionStrip.Builder()
            .addAction(
                Action.Builder()
                    .setTitle("Identify Here")
                    .setOnClickListener {
                        LiveGeoRepository.identifyCurrentPosition()
                    }
                    .build()
            )
            .addAction(
                Action.Builder()
                    .setTitle(
                        if (mapRenderer.playbackState.value.isPlaying) "Pause 6h" else "Play 6h"
                    )
                    .setOnClickListener {
                        mapRenderer.togglePlayback()
                        invalidate()
                    }
                    .build()
            )
            .build()

        val mapActionStrip = ActionStrip.Builder()
            .addAction(
                Action.Builder()
                    .setTitle("Zoom in")
                    .setOnClickListener { mapRenderer.zoomBy(1.0) }
                    .build()
            )
            .addAction(
                Action.Builder()
                    .setTitle("Zoom out")
                    .setOnClickListener { mapRenderer.zoomBy(-1.0) }
                    .build()
            )
            .addAction(
                Action.Builder()
                    .setTitle("Recenter")
                    .setOnClickListener { mapRenderer.recenter() }
                    .build()
            )
            .build()

        val step = Step.Builder(state.lastIdentifySummary)
            .setRoad("Lat %.4f, Lon %.4f".format(state.latitude, state.longitude))
            .build()

        val routingInfo = RoutingInfo.Builder()
            .setCurrentStep(step, Distance.create(0.0, Distance.UNIT_KILOMETERS))
            .build()

        val templateBuilder = NavigationTemplate.Builder()
            .setActionStrip(actionStrip)
            .setNavigationInfo(routingInfo)
            .setBackgroundColor(CarColor.PRIMARY)

        if (hostContext.carAppApiLevel >= 2) {
            templateBuilder.setMapActionStrip(mapActionStrip)
        }
        return templateBuilder.build()
    }

    private companion object {
        const val TAG = "GeoMapCarScreen"
    }
}
