package app.geosweep.auto

import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.hardware.CarHardwareManager
import androidx.car.app.hardware.common.OnCarDataAvailableListener
import androidx.car.app.hardware.info.CarHardwareLocation
import androidx.car.app.hardware.info.Speed
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.MapController
import androidx.car.app.navigation.model.MapWithContentTemplate
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

/**
 * ADR-002 (S-19, S-20, S-24) & Blockers 3 & 4:
 * - Registers CarMapRenderer via AppManager.setSurfaceCallback().
 * - Subscribes to CarHardwareManager CarInfo speed updates to enforce S-19 (paused radar while driving).
 * - Uses MapWithContentTemplate under the WEATHER category (zero NavigationManager hijack).
 */
class GeoWeatherCarScreen(carContext: CarContext) : Screen(carContext), DefaultLifecycleObserver {

    private var isParked: Boolean = true
    private var isPlaying6hLoop: Boolean = false
    private var activeStatusSummary: String = "Live Radar • Static (Now)"

    private val carMapRenderer = CarMapRenderer(context = carContext)

    private val speedListener = OnCarDataAvailableListener<Speed> { speedData ->
        val rawSpeedMps = speedData.rawSpeedMetersPerSecond.value ?: speedData.displaySpeedMetersPerSecond.value
        if (rawSpeedMps != null) {
            onVehicleDrivingStateChanged(parked = rawSpeedMps < DRIVING_SPEED_THRESHOLD_MPS, speedMps = rawSpeedMps)
        }
    }

    init {
        lifecycle.addObserver(this)
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(carMapRenderer)
    }

    override fun onStart(owner: LifecycleOwner) {
        registerCarSpeedListener()
    }

    override fun onStop(owner: LifecycleOwner) {
        unregisterCarSpeedListener()
    }

    override fun onDestroy(owner: LifecycleOwner) {
        carMapRenderer.releaseSurface()
    }

    private fun registerCarSpeedListener() {
        runCatching {
            val hw = carContext.getCarService(CarHardwareManager::class.java)
            hw.carInfo.addSpeedListener(ContextCompat.getMainExecutor(carContext), speedListener)
        }
    }

    private fun unregisterCarSpeedListener() {
        runCatching {
            val hw = carContext.getCarService(CarHardwareManager::class.java)
            hw.carInfo.removeSpeedListener(speedListener)
        }
    }

    fun onVehicleDrivingStateChanged(parked: Boolean, speedMps: Float) {
        val nextParked = parked && speedMps < DRIVING_SPEED_THRESHOLD_MPS
        val stateChanged = (nextParked != isParked)
        isParked = nextParked

        // S-19: Immediately pause animation and snap to latest static frame while driving
        if (!isParked && isPlaying6hLoop) {
            isPlaying6hLoop = false
            activeStatusSummary = "Live Radar • Paused While Driving (Now)"
            invalidate()
        } else if (stateChanged) {
            invalidate()
        }
    }

    override fun onGetTemplate(): Template {
        val actionStripBuilder = ActionStrip.Builder()
            .addAction(
                Action.Builder()
                    .setTitle("Identify")
                    .setOnClickListener {
                        CarToast.makeText(carContext, "Querying OGC EDR at current position...", CarToast.LENGTH_SHORT).show()
                    }
                    .build()
            )
            .addAction(
                Action.Builder()
                    .setTitle("Layers")
                    .setOnClickListener {
                        screenManager.push(GeoCarLayersScreen(carContext))
                    }
                    .build()
            )

        if (isParked) {
            actionStripBuilder.addAction(
                Action.Builder()
                    .setTitle(if (isPlaying6hLoop) "Pause 6h" else "Play 6h")
                    .setOnClickListener {
                        isPlaying6hLoop = !isPlaying6hLoop
                        activeStatusSummary = if (isPlaying6hLoop) "Playing 6h Loop (Parked)" else "Live Radar • Static (Now)"
                        invalidate()
                    }
                    .build()
            )
        }

        val mapController = MapController.Builder()
            .setMapActionStrip(
                ActionStrip.Builder()
                    .addAction(Action.PAN)
                    .build()
            )
            .build()

        val contentTemplate = MessageTemplate.Builder(activeStatusSummary)
            .setTitle("GeoSweep Weather")
            .setHeaderAction(Action.APP_ICON)
            .build()

        return MapWithContentTemplate.Builder()
            .setActionStrip(actionStripBuilder.build())
            .setMapController(mapController)
            .setContentTemplate(contentTemplate)
            .build()
    }

    companion object {
        const val MAX_WEATHER_ANNOTATIONS = 5
        private const val DRIVING_SPEED_THRESHOLD_MPS = 0.5f
    }
}

class GeoCarLayersScreen(carContext: CarContext) : Screen(carContext) {
    override fun onGetTemplate(): Template {
        val list = ItemList.Builder()
            .addItem(
                Row.Builder()
                    .setTitle("NEXRAD Base Reflectivity")
                    .addText("Active • NOAA/IEM")
                    .build()
            )
            .addItem(
                Row.Builder()
                    .setTitle("GOES-East Cloud IR")
                    .addText("Tap to toggle")
                    .build()
            )
            .addItem(
                Row.Builder()
                    .setTitle("Range Rings (1 / 2.5 / 5 mi)")
                    .addText("Geodesic WGS84")
                    .build()
            )
            .build()

        return ListTemplate.Builder()
            .setTitle("Radar & Overlay Layers")
            .setHeaderAction(Action.BACK)
            .setSingleList(list)
            .build()
    }
}
