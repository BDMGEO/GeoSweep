package com.geoauto.app.car

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.car.app.AppManager
import androidx.car.app.CarAppService
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.ScreenManager
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.geoauto.app.BuildConfig
import timber.log.Timber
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

/**
 * Android Auto CarAppService registered under `androidx.car.app.category.WEATHER`
 * for Passive Coexistence alongside Google Maps or Waze in Coolwalk split-screen. A
 * `androidx.car.app.category.POI` fallback category is also declared so hosts that do not
 * recognize `WEATHER` still list the app.
 */
class GeoCarAppService : CarAppService() {
    override fun createHostValidator(): HostValidator {
        // Debuggable (sideload/DHU) builds accept any host; release builds enforce the allowlist.
        return CarHostValidators.create(
            this,
            allowAll = CarHostValidators.shouldAllowAllCarHosts(applicationInfo.flags)
        )
    }

    override fun onCreateSession(): Session = GeoCarSession()
}

class GeoCarSession(
    private val rendererBridgeFactory: (Session) -> CarMapRendererBridge? = { session ->
        GeoCarMapRendererBridge(
            carContext = session.carContext,
            initialState = LiveGeoRepository.state.value,
        )
    },
) : Session() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var weatherScreen: GeoWeatherCarScreen
    private var rendererBridge: CarMapRendererBridge? = null
    private var stateJob: Job? = null
    private var playbackStateJob: Job? = null
    private var locationServiceStarted = false

    private val sessionLifecycleObserver = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
            startLocationServiceIfPermitted()
            (rendererBridge as? GeoCarMapRendererBridge)?.onHostStarted()
            stateJob?.cancel()
            stateJob = scope.launch {
                LiveGeoRepository.state.collect { state ->
                    (rendererBridge as? GeoCarMapRendererBridge)?.updateState(state)
                }
            }
            playbackStateJob?.cancel()
            val bridge = rendererBridge as? GeoCarMapRendererBridge
            if (bridge != null) {
                playbackStateJob = scope.launch {
                    bridge.playbackState.collect { playback ->
                        weatherScreen.isPlaying = playback.isPlaying
                    }
                }
            }
        }

        override fun onStop(owner: LifecycleOwner) {
            stateJob?.cancel()
            stateJob = null
            playbackStateJob?.cancel()
            playbackStateJob = null
            (rendererBridge as? GeoCarMapRendererBridge)?.onHostStopped()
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
                carContext.getCarService(AppManager::class.java).setSurfaceCallback(null)
            } catch (_: RuntimeException) {
            }
            (rendererBridge as? GeoCarMapRendererBridge)?.close()
        }
    }

    override fun onCreateScreen(intent: Intent): Screen {
        rendererBridge = rendererBridgeFactory(this)
        rendererBridge?.let { bridge ->
            carContext.getCarService(AppManager::class.java)
                .setSurfaceCallback(bridge.surfaceCallback)
        }

        weatherScreen = GeoWeatherCarScreen(
            carContext = carContext,
            onRecenter = { rendererBridge?.recenterOnUser() },
            onToggleRangeRings = { rendererBridge?.toggleRangeRings() },
            onIdentify = {
                val bridge = rendererBridge
                if (bridge != null) {
                    bridge.triggerPointIdentify { summary ->
                        CarToast.makeText(carContext, summary, CarToast.LENGTH_LONG).show()
                    }
                } else {
                    CarToast.makeText(
                        carContext,
                        "Point Identify ready — connect CarMapRendererBridge",
                        CarToast.LENGTH_SHORT,
                    ).show()
                }
            },
            onOpenLayers = {
                CarToast.makeText(
                    carContext,
                    "Layer presets managed via GeoSweep phone settings",
                    CarToast.LENGTH_SHORT,
                ).show()
            },
            onTogglePlayback = {
                val nextPlaying = !weatherScreen.isPlaying
                rendererBridge?.setRadarPlaybackActive(nextPlaying)
            },
            onZoomIn = { rendererBridge?.zoomIn() },
            onZoomOut = { rendererBridge?.zoomOut() },
        )

        val motionGate = CarMotionPlaybackGate(
            carContext = carContext,
            enforceParkGate = BuildConfig.ENFORCE_CAR_PARK_GATE,
        ) { isMoving ->
            weatherScreen.isMoving = isMoving
            val bridge = rendererBridge
            if (bridge != null) {
                bridge.setVehicleMoving(isMoving)
            } else if (isMoving && weatherScreen.isPlaying) {
                weatherScreen.isPlaying = false
            }
        }

        lifecycle.addObserver(sessionLifecycleObserver)
        lifecycle.addObserver(motionGate)

        return if (CarSetupRequirements.needsPhoneSetup(carContext)) {
            ParkedPhoneSetupScreen(
                carContext = carContext,
                onContinueWithoutGps = {
                    val screenManager = carContext.getCarService(ScreenManager::class.java)
                    if (screenManager.top !is GeoWeatherCarScreen) {
                        screenManager.push(weatherScreen)
                    }
                },
            )
        } else {
            weatherScreen
        }
    }

    override fun onCarConfigurationChanged(newConfiguration: Configuration) {
        super.onCarConfigurationChanged(newConfiguration)
        (rendererBridge as? GeoCarMapRendererBridge)?.applyNightMode(carContext.isDarkMode)
        if (::weatherScreen.isInitialized) {
            weatherScreen.invalidate()
        }
    }

    private fun startLocationServiceIfPermitted() {
        val hasLocationPermission =
            carContext.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED ||
                carContext.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        if (!hasLocationPermission) {
            setLocationNotice(true)
            return
        }
        if (locationServiceStarted) return

        try {
            val started = LocationForegroundService.start(carContext)
            locationServiceStarted = started
            setLocationNotice(!started)
        } catch (error: SecurityException) {
            Timber.tag(TAG).w(error, "Location foreground service could not start; check location permissions.")
            setLocationNotice(true)
        } catch (error: IllegalStateException) {
            Timber.tag(TAG).w(error, "Location foreground service start was not allowed by the system.")
            setLocationNotice(true)
        }
    }

    private fun setLocationNotice(unavailable: Boolean) {
        if (::weatherScreen.isInitialized) {
            weatherScreen.locationUnavailable = unavailable
        }
    }

    private fun stopLocationService() {
        if (!locationServiceStarted) return
        LocationForegroundService.stop(carContext)
        locationServiceStarted = false
    }

    private companion object {
        const val TAG = "GeoCarSession"
    }
}
