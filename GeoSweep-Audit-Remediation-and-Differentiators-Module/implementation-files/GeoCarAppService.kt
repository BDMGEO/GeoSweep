package app.geosweep.car

import android.content.Intent
import android.content.pm.ApplicationInfo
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
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.geosweep.BuildConfig
import app.geosweep.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Low-frequency template state: ONLY fields that appear in Car App templates/buttons.
 * High-frequency GPS/bearing updates MUST flow directly to the MapLibre Surface renderer
 * without calling Screen.invalidate(), preventing Android Auto host throttling.
 */
data class CarTemplateUiState(
    val isOffline: Boolean = false,
    val isPlaying6h: Boolean = false,
    val lastEdrSummary: String = "Tap Identify for OGC EDR",
    val activeGeofenceAlert: String? = null
)

class GeoCarAppService : CarAppService() {

    override fun createHostValidator(): HostValidator {
        val isDebuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        return if (BuildConfig.DEBUG || isDebuggable) {
            HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        } else {
            HostValidator.Builder(applicationContext)
                .addAllowedHosts(R.array.hosts_allowlist_sample)
                .build()
        }
    }

    override fun onCreateSession(): Session = GeoCarSession()
}

class GeoCarSession : Session() {
    override fun onCreateScreen(intent: Intent): Screen {
        return GeoMapCarScreen(carContext)
    }
}

class GeoMapCarScreen(
    carContext: CarContext
) : Screen(carContext), DefaultLifecycleObserver {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var templateJob: Job? = null
    private var currentUiState = CarTemplateUiState()

    private val surfaceCallback = object : SurfaceCallback {
        override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
            // Attach Presentation-backed MapLibre renderer here using createDisplayContext()
        }

        override fun onVisibleAreaChanged(visibleArea: android.graphics.Rect) {
            // Update MapLibre camera padding
        }

        override fun onStableAreaChanged(stableArea: android.graphics.Rect) {
            // Anchor bottom-left Date Stamp & Moving-Dot timeline strictly inside stableArea
        }

        override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
            // Release MapLibre & Presentation cleanly to prevent EGL_BAD_SURFACE
        }
    }

    init {
        lifecycle.addObserver(this)
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(surfaceCallback)
    }

    fun bindTemplateState(flow: StateFlow<CarTemplateUiState>) {
        templateJob?.cancel()
        templateJob = scope.launch {
            flow.distinctUntilChanged().collect { next ->
                val alertChanged = next.activeGeofenceAlert != null &&
                    next.activeGeofenceAlert != currentUiState.activeGeofenceAlert
                currentUiState = next
                if (alertChanged) {
                    CarToast.makeText(carContext, next.activeGeofenceAlert!!, CarToast.LENGTH_LONG).show()
                }
                invalidate()
            }
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        templateJob?.cancel()
    }

    override fun onGetTemplate(): Template {
        val actionStrip = ActionStrip.Builder()
            .addAction(
                Action.Builder()
                    .setTitle(if (currentUiState.isPlaying6h) "Pause 6h" else "Play 6h")
                    .setOnClickListener { /* Toggle TemporalPlaybackController */ }
                    .build()
            )
            .addAction(
                Action.Builder()
                    .setTitle("Identify")
                    .setOnClickListener {
                        CarToast.makeText(carContext, currentUiState.lastEdrSummary, CarToast.LENGTH_LONG).show()
                    }
                    .build()
            )
            .build()

        val mapActionStrip = ActionStrip.Builder()
            .addAction(Action.PAN)
            .build()

        return NavigationTemplate.Builder()
            .setActionStrip(actionStrip)
            .setMapActionStrip(mapActionStrip)
            .build()
    }
}
