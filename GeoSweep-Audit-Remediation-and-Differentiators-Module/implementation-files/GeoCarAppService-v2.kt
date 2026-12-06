package app.geosweep.car

import android.content.Intent
import android.content.pm.ApplicationInfo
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
 * =============================================================================
 * GeoSweep Android Auto Service & Screen (GeoCarAppService.kt)
 * =============================================================================
 * THREE CRITICAL AUDIT FIXES IMPLEMENTED HERE:
 *
 * FIX #1 — HostValidator Release Gating:
 *   Personal sideloading & Desktop Head Unit (DHU) require `ALLOW_ALL_HOSTS_VALIDATOR`,
 *   but Google Play rejects production releases that allow arbitrary hosts.
 *   We gate `ALLOW_ALL_HOSTS_VALIDATOR` behind `BuildConfig.DEBUG || isDebuggable`
 *   and enforce `R.array.hosts_allowlist_sample` in release builds.
 *
 * FIX #2 — Eliminate RoutingInfo Template Misuse:
 *   The v0.1 draft stuffed EDR telemetry text into `RoutingInfo` / `Step(0.0 km)`.
 *   Google Play Car App review flags that as template misuse. Here, we keep
 *   `NavigationTemplate` strictly for the MapLibre Surface + `ActionStrip` +
 *   `MapActionStrip(Action.PAN)`, and surface EDR summaries & local geofence
 *   warnings via `CarToast` or a `stableArea`-padded Presentation overlay.
 *   We also NEVER call `NavigationManager.navigationStarted()`, preserving
 *   passive coexistence alongside active Google Maps / Waze turn-by-turn routes.
 *
 * FIX #3 — Stop High-Frequency `Screen.invalidate()` Storms:
 *   The v0.1 draft called `invalidate()` on every 2-second GPS tick, risking
 *   Android Auto host rate-limit disconnects. We isolate `CarTemplateUiState`
 *   to ONLY template-visible properties and collect with `.distinctUntilChanged()`.
 *   High-frequency GPS/heading updates MUST go directly to the MapLibre Surface
 *   renderer without ever calling `invalidate()`.
 * =============================================================================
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
            // Permits ADB sideloading & Android Auto Desktop Head Unit (DHU)
            HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        } else {
            // Production Play Store compliance: allow only signed Google/OEM hosts
            HostValidator.Builder(applicationContext)
                .addAllowedHosts(R.array.hosts_allowlist_sample)
                .build()
        }
    }

    override fun onCreateSession(): Session = GeoCarSession()
}

class GeoCarSession : Session() {
    override fun onCreateScreen(intent: Intent): Screen = GeoMapCarScreen(carContext)
}

class GeoMapCarScreen(
    carContext: CarContext
) : Screen(carContext), DefaultLifecycleObserver {

    // Main.immediate ensures template invalidations execute on the Car App main looper
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var templateJob: Job? = null
    private var currentUiState = CarTemplateUiState()

    /**
     * SurfaceCallback receives the head unit's hardware Surface independently of
     * Phone MainActivity lifecycle. Agents must attach MapLibre via a VirtualDisplay
     * / Presentation context (`createDisplayContext`) and tear down EGL resources
     * strictly inside `onSurfaceDestroyed` to avoid `EGL_BAD_SURFACE` crashes.
     */
    private val surfaceCallback = object : SurfaceCallback {
        override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
            // TODO (Agent): Bind MapLibre CarMapRenderer to surfaceContainer.surface
            // using surfaceContainer.width, height, and dpi.
        }

        override fun onVisibleAreaChanged(visibleArea: Rect) {
            // TODO (Agent): Update MapLibre camera content padding to visibleArea
            // so Coolwalk split-screen cards never obscure the blue location dot.
        }

        override fun onStableAreaChanged(stableArea: Rect) {
            // TODO (Agent): Anchor the read-only bottom-left Date Stamp & Moving-Dot
            // timeline (-6h -> Now) strictly inside stableArea.
        }

        override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
            // TODO (Agent): Pause & destroy CarMapRenderer GL context cleanly.
        }
    }

    init {
        lifecycle.addObserver(this)
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(surfaceCallback)
    }

    /**
     * Binds ONLY low-frequency template state changes.
     * High-frequency GPS coordinates should be observed directly by CarMapRenderer.
     */
    fun bindTemplateState(flow: StateFlow<CarTemplateUiState>) {
        templateJob?.cancel()
        templateJob = scope.launch {
            flow.distinctUntilChanged().collect { next ->
                val newAlert = next.activeGeofenceAlert
                val alertChanged = !newAlert.isNullOrBlank() &&
                    newAlert != currentUiState.activeGeofenceAlert
                val wentOffline = next.isOffline && !currentUiState.isOffline

                currentUiState = next

                if (alertChanged) {
                    CarToast.makeText(carContext, newAlert!!, CarToast.LENGTH_LONG).show()
                } else if (wentOffline) {
                    CarToast.makeText(
                        carContext,
                        carContext.getString(R.string.auto_offline_toast),
                        CarToast.LENGTH_SHORT
                    ).show()
                }

                // Safe: only fires when button labels or status actually changed
                invalidate()
            }
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        // Release coroutine collector when user switches away from GeoSweep on head unit
        templateJob?.cancel()
    }

    override fun onGetTemplate(): Template {
        // Concise driver-safe top ActionStrip (max 4 actions; keep to 2-3 for clarity)
        val actionStrip = ActionStrip.Builder()
            .addAction(
                Action.Builder()
                    .setTitle(
                        carContext.getString(
                            if (currentUiState.isPlaying6h) R.string.auto_action_pause_6h
                            else R.string.auto_action_play_6h
                        )
                    )
                    .setOnClickListener {
                        // TODO (Agent): Toggle TemporalPlaybackController.togglePlayPause()
                    }
                    .build()
            )
            .addAction(
                Action.Builder()
                    .setTitle(carContext.getString(R.string.auto_action_identify))
                    .setOnClickListener {
                        // Trigger OGC EDR at current vehicle GPS and show latest summary
                        CarToast.makeText(
                            carContext,
                            currentUiState.lastEdrSummary,
                            CarToast.LENGTH_LONG
                        ).show()
                    }
                    .build()
            )
            .build()

        // Interactive map pan/zoom strip supported on rotary & touch head units
        val mapActionStrip = ActionStrip.Builder()
            .addAction(Action.PAN)
            .build()

        return NavigationTemplate.Builder()
            .setActionStrip(actionStrip)
            .setMapActionStrip(mapActionStrip)
            .build()
    }
}
