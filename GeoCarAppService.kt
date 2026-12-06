package com.geoauto.app.car

import android.content.Intent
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class GeoCarAppService : CarAppService() {
    override fun createHostValidator(): HostValidator {
        return HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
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
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var stateJob: Job? = null

    private val surfaceCallback = object : SurfaceCallback {
        override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
            // Attach MapLibre offscreen/Surface MapRenderer to surfaceContainer.surface here
        }

        override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
            // Release MapLibre GL surface resources cleanly
        }
    }

    init {
        lifecycle.addObserver(this)
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(surfaceCallback)
        LiveGeoRepository.startLocationUpdates(carContext)
    }

    override fun onStart(owner: LifecycleOwner) {
        stateJob = scope.launch {
            LiveGeoRepository.state.collect {
                invalidate()
            }
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        stateJob?.cancel()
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
            .build()

        val step = Step.Builder(state.lastIdentifySummary)
            .setRoad("Lat %.4f, Lon %.4f".format(state.latitude, state.longitude))
            .build()

        val routingInfo = RoutingInfo.Builder()
            .setCurrentStep(step, Distance.create(0.0, Distance.UNIT_KILOMETERS))
            .build()

        return NavigationTemplate.Builder()
            .setActionStrip(actionStrip)
            .setNavigationInfo(routingInfo)
            .setBackgroundColor(CarColor.PRIMARY)
            .build()
    }
}
