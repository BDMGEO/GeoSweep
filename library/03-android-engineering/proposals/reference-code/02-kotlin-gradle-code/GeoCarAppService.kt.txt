package app.geosweep.auto

import android.content.Intent
import android.graphics.Rect
import androidx.car.app.AppManager
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.MapActionStrip
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.geosweep.BuildConfig
import app.geosweep.di.AppServicesContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Low-frequency template state: ONLY fields that change Android Auto template buttons/status.
 * High-frequency GPS/heading/playback frames go straight to the MapLibre Surface, avoiding
 * Screen.invalidate() throttling storms.
 */
data class CarTemplateUiState(
    val isPlaying: Boolean = false,
    val isOffline: Boolean = false,
    val isStale: Boolean = false,
    val activeLayerTitle: String = "Radar"
)

class GeoCarAppService : CarAppService() {

    override fun createHostValidator(): HostValidator {
        return if (BuildConfig.DEBUG || BuildConfig.ALLOW_SIDELOAD_HOSTS) {
            HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        } else {
            HostValidator.Builder(applicationContext)
                .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
                .build()
        }
    }

    override fun onCreateSession(): Session = GeoCarSession()
}

class GeoCarSession : Session() {
    override fun onCreateScreen(intent: Intent): Screen {
        val services = AppServicesContainer.from(carContext.applicationContext)
        return GeoMapCarScreen(carContext, services)
    }
}

class GeoMapCarScreen(
    carContext: CarContext,
    private val services: AppServicesContainer
) : Screen(carContext), DefaultLifecycleObserver {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var templateStateJob: Job? = null
    private var surfaceStateJob: Job? = null
    private var lastTemplateState = CarTemplateUiState()
    private var currentStableArea: Rect = Rect()

    private val surfaceCallback = object : SurfaceCallback {
        override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
            // Attach CarMapRenderer using createDisplayContext(virtualDisplay.display)
            // and cap car MapView to 30 fps via mapView.setMaximumFps(30).
        }

        override fun onVisibleAreaChanged(visibleArea: Rect) {
            // Update camera padding if needed
        }

        override fun onStableAreaChanged(stableArea: Rect) {
            currentStableArea = stableArea
            // Forward stableArea insets to MapLibreMap.setPadding(...) and CarTimelineStampView
        }

        override fun onScroll(distanceX: Float, distanceY: Float) {
            // Pan MapLibre camera safely
        }

        override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
            // Zoom MapLibre camera safely within [2.0, 18.0]
        }

        override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
            // Release VirtualDisplay, Presentation, and MapView cleanly
        }
    }

    init {
        lifecycle.addObserver(this)
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(surfaceCallback)
    }

    override fun onStart(owner: LifecycleOwner) {
        services.liveGeoRepository.acquireLocationUpdates("android-auto")

        // 1. Low-frequency template invalidation (strictly distinctUntilChanged)
        templateStateJob = scope.launch {
            services.liveGeoRepository.state
                .map { s ->
                    CarTemplateUiState(
                        isPlaying = s.isTemporalPlaying,
                        isOffline = s.isOffline,
                        isStale = s.isFeedStale,
                        activeLayerTitle = s.activeLayerName
                    )
                }
                .distinctUntilChanged()
                .collect { next ->
                    lastTemplateState = next
                    invalidate()
                }
        }

        // 2. High-frequency map canvas + geofence alerts (NO invalidate() call)
        surfaceStateJob = scope.launch {
            services.liveGeoRepository.geofenceAlerts.collect { alert ->
                CarToast.makeText(carContext, alert.shortCarMessage, CarToast.LENGTH_LONG).show()
            }
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        templateStateJob?.cancel()
        surfaceStateJob?.cancel()
        services.liveGeoRepository.releaseLocationUpdates("android-auto")
    }

    override fun onGetTemplate(): Template {
        // NOTE: Do NOT populate RoutingInfo with non-navigation EDR telemetry and do NOT
        // call NavigationManager.navigationStarted(), preserving passive coexistence with
        // Google Maps / Waze turn-by-turn routes.
        val actionStrip = ActionStrip.Builder()
            .addAction(
                Action.Builder()
                    .setTitle(if (lastTemplateState.isPlaying) "Pause 6h" else "Play 6h")
                    .setOnClickListener { services.temporalPlaybackController.togglePlayPause() }
                    .build()
            )
            .addAction(
                Action.Builder()
                    .setTitle("Identify")
                    .setOnClickListener {
                        scope.launch {
                            val summary = services.liveGeoRepository.identifyCurrentPositionNow()
                            CarToast.makeText(carContext, summary, CarToast.LENGTH_LONG).show()
                        }
                    }
                    .build()
            )
            .build()

        val mapActionStrip = MapActionStrip.Builder()
            .addAction(Action.PAN)
            .addAction(
                Action.Builder()
                    .setTitle("+")
                    .setOnClickListener { /* Zoom in */ }
                    .build()
            )
            .addAction(
                Action.Builder()
                    .setTitle("-")
                    .setOnClickListener { /* Zoom out */ }
                    .build()
            )
            .build()

        return NavigationTemplate.Builder()
            .setActionStrip(actionStrip)
            .setMapActionStrip(mapActionStrip)
            .setBackgroundColor(CarColor.PRIMARY)
            .build()
    }
}
