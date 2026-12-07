package com.geoauto.app.car

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.util.Log
import androidx.annotation.DrawableRes
import androidx.car.app.AppManager
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.ScreenManager
import androidx.car.app.Session
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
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

internal data class CarActionSpec(
    val title: String,
    val isEnabled: Boolean,
    val usesPauseIcon: Boolean
)

internal data class CarNavigationTemplateSpec(
    val identifyAction: CarActionSpec,
    val playbackAction: CarActionSpec,
    val hasNavigationInfo: Boolean,
    val includeMapActionStrip: Boolean,
    val backgroundColor: CarColor
)

internal object CarNavigationTemplateFactory {
    const val STATIC_DRIVING_TITLE = "Static (Driving)"

    fun describe(
        identifyTitle: String,
        playTitle: String,
        pauseTitle: String,
        isPlaying: Boolean,
        playbackDecision: CarPlaybackDecision,
        includeMapActionStrip: Boolean
    ): CarNavigationTemplateSpec {
        val allowAnimated = playbackDecision.allowAnimatedRadar
        val playbackTitle = when {
            !allowAnimated -> STATIC_DRIVING_TITLE
            isPlaying -> pauseTitle
            else -> playTitle
        }
        return CarNavigationTemplateSpec(
            identifyAction = CarActionSpec(
                title = identifyTitle,
                isEnabled = true,
                usesPauseIcon = false
            ),
            playbackAction = CarActionSpec(
                title = playbackTitle,
                isEnabled = allowAnimated,
                usesPauseIcon = !allowAnimated || isPlaying
            ),
            hasNavigationInfo = false,
            includeMapActionStrip = includeMapActionStrip,
            backgroundColor = GeoSweepCarPalette.NavigationCardBackground
        )
    }

    fun build(
        identifyTitle: String,
        identifyIcon: CarIcon,
        playTitle: String,
        pauseTitle: String,
        playIcon: CarIcon,
        pauseIcon: CarIcon,
        zoomInIcon: CarIcon,
        zoomOutIcon: CarIcon,
        recenterIcon: CarIcon,
        isPlaying: Boolean,
        playbackDecision: CarPlaybackDecision,
        includeMapActionStrip: Boolean,
        onIdentify: () -> Unit,
        onTogglePlayback: () -> Unit,
        onBlockedPlayback: () -> Unit,
        onZoomIn: () -> Unit,
        onZoomOut: () -> Unit,
        onRecenter: () -> Unit
    ): NavigationTemplate {
        val spec = describe(
            identifyTitle = identifyTitle,
            playTitle = playTitle,
            pauseTitle = pauseTitle,
            isPlaying = isPlaying,
            playbackDecision = playbackDecision,
            includeMapActionStrip = includeMapActionStrip
        )
        val allowAnimated = spec.playbackAction.isEnabled
        val playbackAction = Action.Builder()
            .setTitle(spec.playbackAction.title)
            .setIcon(if (spec.playbackAction.usesPauseIcon) pauseIcon else playIcon)
            .setEnabled(allowAnimated)
            .setOnClickListener {
                if (allowAnimated) {
                    onTogglePlayback()
                } else {
                    onBlockedPlayback()
                }
            }
            .build()

        val actionStrip = ActionStrip.Builder()
            .addAction(
                Action.Builder()
                    .setTitle(spec.identifyAction.title)
                    .setIcon(identifyIcon)
                    .setOnClickListener { onIdentify() }
                    .build()
            )
            .addAction(playbackAction)
            .build()

        val templateBuilder = NavigationTemplate.Builder()
            .setActionStrip(actionStrip)
            .setBackgroundColor(spec.backgroundColor)

        if (spec.includeMapActionStrip) {
            // Car App Library requires mapActionStrip actions to have an icon and no title.
            val mapActionStrip = ActionStrip.Builder()
                .addAction(
                    Action.Builder()
                        .setIcon(zoomInIcon)
                        .setOnClickListener { onZoomIn() }
                        .build()
                )
                .addAction(
                    Action.Builder()
                        .setIcon(zoomOutIcon)
                        .setOnClickListener { onZoomOut() }
                        .build()
                )
                .addAction(
                    Action.Builder()
                        .setIcon(recenterIcon)
                        .setOnClickListener { onRecenter() }
                        .build()
                )
                .build()
            templateBuilder.setMapActionStrip(mapActionStrip)
        }

        return templateBuilder.build()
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
        return if (CarSetupRequirements.needsPhoneSetup(carContext)) {
            ParkedPhoneSetupScreen(carContext)
        } else {
            GeoMapCarScreen(carContext)
        }
    }

    override fun onCarConfigurationChanged(newConfiguration: Configuration) {
        super.onCarConfigurationChanged(newConfiguration)
        val isDarkMode = carContext.isDarkMode
        val screenManager = carContext.getCarService(ScreenManager::class.java)
        screenManager.screenStack
            .filterIsInstance<GeoMapCarScreen>()
            .forEach { screen ->
                screen.onCarConfigurationChanged(isDarkMode)
            }
    }
}

class GeoMapCarScreen(carContext: CarContext) : Screen(carContext), DefaultLifecycleObserver {
    private val hostContext = carContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mapRenderer = CarMapRenderer(carContext)
    private val appManager = carContext.getCarService(AppManager::class.java)
    private var stateJob: Job? = null
    private var playbackStateJob: Job? = null
    private var playbackDecisionJob: Job? = null
    private var locationServiceStarted = false
    private var lastInvalidatedRenderKey: CarTemplateRenderKey? = null
    private var lastInvalidatedIsPlaying: Boolean? = null
    private var lastInvalidatedPlaybackDecision: CarPlaybackDecision? = null
    private var lastToastedIdentifySummary: String = LiveGeoRepository.state.value.lastIdentifySummary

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

    fun onCarConfigurationChanged(isDarkMode: Boolean) {
        mapRenderer.applyNightMode(isDarkMode)
        invalidate()
    }

    override fun onStart(owner: LifecycleOwner) {
        startLocationServiceIfPermitted()
        mapRenderer.applyNightMode(hostContext.isDarkMode)
        mapRenderer.onHostStarted()
        stateJob?.cancel()
        stateJob = scope.launch {
            LiveGeoRepository.state.collect { state ->
                mapRenderer.updateState(state)
                maybeShowIdentifyToast(state.lastIdentifySummary)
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
        playbackDecisionJob?.cancel()
        playbackDecisionJob = scope.launch {
            mapRenderer.playbackDecision.collect { decision ->
                if (decision != lastInvalidatedPlaybackDecision) {
                    lastInvalidatedPlaybackDecision = decision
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
        playbackDecisionJob?.cancel()
        playbackDecisionJob = null
        mapRenderer.onHostStopped()
        stopLocationService()
    }

    override fun onDestroy(owner: LifecycleOwner) {
        stateJob?.cancel()
        stateJob = null
        playbackStateJob?.cancel()
        playbackStateJob = null
        playbackDecisionJob?.cancel()
        playbackDecisionJob = null
        stopLocationService()
        scope.cancel()
        try {
            appManager.setSurfaceCallback(null)
        } catch (_: RuntimeException) {
        }
        mapRenderer.close()
    }

    private fun maybeShowIdentifyToast(summary: String) {
        val trimmed = summary.trim()
        if (trimmed.isEmpty() || trimmed == lastToastedIdentifySummary) return
        if (trimmed.startsWith("Querying EDR")) return
        lastToastedIdentifySummary = trimmed
        CarToast.makeText(hostContext, trimmed, CarToast.LENGTH_LONG).show()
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
        val playbackDecision = mapRenderer.playbackDecision.value
        lastInvalidatedRenderKey = renderKey
        lastInvalidatedIsPlaying = isPlaying
        lastInvalidatedPlaybackDecision = playbackDecision

        return CarNavigationTemplateFactory.build(
            identifyTitle = hostContext.getString(R.string.auto_action_identify),
            identifyIcon = carIcon(R.drawable.ic_auto_identify, GeoSweepCarPalette.IdentifyAccent),
            playTitle = hostContext.getString(R.string.auto_action_play_6h),
            pauseTitle = hostContext.getString(R.string.auto_action_pause_6h),
            playIcon = carIcon(R.drawable.ic_auto_play_6h),
            pauseIcon = carIcon(R.drawable.ic_auto_pause_6h),
            zoomInIcon = carIcon(R.drawable.ic_auto_zoom_in),
            zoomOutIcon = carIcon(R.drawable.ic_auto_zoom_out),
            recenterIcon = carIcon(R.drawable.ic_auto_recenter),
            isPlaying = isPlaying,
            playbackDecision = playbackDecision,
            includeMapActionStrip = hostContext.carAppApiLevel >= 2,
            onIdentify = { LiveGeoRepository.identifyCurrentPosition() },
            onTogglePlayback = {
                mapRenderer.togglePlayback()
                invalidate()
            },
            onBlockedPlayback = {
                CarToast.makeText(
                    hostContext,
                    "Radar playback is paused while driving.",
                    CarToast.LENGTH_SHORT
                ).show()
            },
            onZoomIn = { mapRenderer.zoomBy(1.0) },
            onZoomOut = { mapRenderer.zoomBy(-1.0) },
            onRecenter = { mapRenderer.recenter() }
        )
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
