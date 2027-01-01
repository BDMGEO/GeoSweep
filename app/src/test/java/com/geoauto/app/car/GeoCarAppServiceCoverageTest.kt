package com.geoauto.app.car

import android.Manifest
import android.content.Context
import android.content.Intent
import android.location.Location
import android.os.IBinder
import android.util.Log
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.HandshakeInfo
import androidx.car.app.HostDispatcher
import androidx.car.app.IAppHost
import androidx.car.app.ICarHost
import androidx.car.app.ISurfaceCallback
import androidx.car.app.ScreenManager
import androidx.car.app.SurfaceCallback
import androidx.car.app.hardware.CarHardwareManager
import androidx.car.app.hardware.common.OnCarDataAvailableListener
import androidx.car.app.hardware.info.CarInfo
import androidx.car.app.hardware.info.EnergyLevel
import androidx.car.app.hardware.info.EnergyProfile
import androidx.car.app.hardware.info.EvStatus
import androidx.car.app.hardware.info.Mileage
import androidx.car.app.hardware.info.Model
import androidx.car.app.hardware.info.Speed
import androidx.car.app.hardware.info.TollCard
import androidx.car.app.serialization.Bundleable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.ui.GeoSweepFtueGate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import timber.log.Timber
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class GeoCarAppServiceCoverageTest {

    private val logTree = Timber.DebugTree()

    @Before
    fun setUp() {
        Timber.plant(logTree)
        ShadowLog.clear()
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences(GeoSweepFtueGate.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @After
    fun tearDown() {
        Timber.uproot(logTree)
        LiveGeoRepository.resetForTests()
        ShadowLog.clear()
    }

    private class FakeAppHost : IAppHost.Stub() {
        override fun getInterfaceVersion(): Int = IAppHost.VERSION

        val toasts = mutableListOf<Pair<String, Int>>()
        var invalidateCount = 0

        override fun invalidate() {
            invalidateCount++
        }

        override fun showToast(text: CharSequence?, duration: Int) {
            toasts += (text?.toString().orEmpty() to duration)
        }

        override fun setSurfaceCallback(callback: ISurfaceCallback?) = Unit
        override fun sendLocation(location: Location?) = Unit
        override fun showAlert(alert: Bundleable?) = Unit
        override fun dismissAlert(alertId: Int) = Unit
        override fun openMicrophone(request: Bundleable?): Bundleable? = null
    }

    private class FakeCarHost(private val appHost: FakeAppHost) : ICarHost.Stub() {
        override fun getInterfaceVersion(): Int = ICarHost.VERSION

        override fun startCarApp(intent: Intent?) = Unit
        override fun getHost(type: String?): IBinder? =
            if (type == CarContext.APP_SERVICE) appHost.asBinder() else null
        override fun finish() = Unit
    }

    private class FakeCarInfo : CarInfo {
        val listeners = mutableListOf<OnCarDataAvailableListener<Speed>>()

        override fun addSpeedListener(executor: Executor, listener: OnCarDataAvailableListener<Speed>) {
            listeners += listener
        }

        override fun removeSpeedListener(listener: OnCarDataAvailableListener<Speed>) {
            listeners.remove(listener)
        }

        override fun fetchModel(executor: Executor, listener: OnCarDataAvailableListener<Model>) = Unit
        override fun fetchEnergyProfile(executor: Executor, listener: OnCarDataAvailableListener<EnergyProfile>) = Unit
        override fun addTollListener(executor: Executor, listener: OnCarDataAvailableListener<TollCard>) = Unit
        override fun removeTollListener(listener: OnCarDataAvailableListener<TollCard>) = Unit
        override fun addEnergyLevelListener(executor: Executor, listener: OnCarDataAvailableListener<EnergyLevel>) = Unit
        override fun removeEnergyLevelListener(listener: OnCarDataAvailableListener<EnergyLevel>) = Unit
        override fun addMileageListener(executor: Executor, listener: OnCarDataAvailableListener<Mileage>) = Unit
        override fun removeMileageListener(listener: OnCarDataAvailableListener<Mileage>) = Unit
        override fun addEvStatusListener(executor: Executor, listener: OnCarDataAvailableListener<EvStatus>) = Unit
        override fun removeEvStatusListener(listener: OnCarDataAvailableListener<EvStatus>) = Unit
    }

    private class FakeCarContext(
        base: Context,
        lifecycle: Lifecycle,
        val appHost: FakeAppHost = FakeAppHost(),
        val carInfo: FakeCarInfo = FakeCarInfo(),
        apiLevel: Int = 7,
    ) : CarContext(lifecycle, HostDispatcher()) {
        var throwOnAppManagerService: RuntimeException? = null
        var appManagerLookupCalls = 0
        var checkPermissionFailure: RuntimeException? = null

        private val hardwareManager = object : CarHardwareManager {
            override fun getCarInfo(): CarInfo = this@FakeCarContext.carInfo
        }

        init {
            attachBaseContext(base)
            updateHandshakeInfo(HandshakeInfo("com.google.android.projection.gearhead", apiLevel))
            setCarHost(FakeCarHost(appHost))
        }

        override fun checkPermission(permission: String, pid: Int, uid: Int): Int {
            checkPermissionFailure?.let { throw it }
            return super.checkPermission(permission, pid, uid)
        }

        @Suppress("UNCHECKED_CAST")
        override fun <T : Any> getCarService(serviceClass: Class<T>): T {
            if (serviceClass == AppManager::class.java) {
                appManagerLookupCalls++
                throwOnAppManagerService?.let { throw it }
            }
            if (serviceClass == CarHardwareManager::class.java) {
                return hardwareManager as T
            }
            return super.getCarService(serviceClass)
        }
    }

    private class RecordingBridge : CarMapRendererBridge {
        override val surfaceCallback: SurfaceCallback = object : SurfaceCallback {}
        override fun recenterOnUser() = Unit
        override fun toggleRangeRings() = Unit
        override fun zoomIn() = Unit
        override fun zoomOut() = Unit
        override fun triggerPointIdentify(onResult: (summaryText: String) -> Unit) = Unit
        override fun setRadarPlaybackActive(playing: Boolean) = Unit
        override fun snapToLatestStaticFrame() = Unit
        override fun setVehicleMoving(isMoving: Boolean) = Unit
    }

    @Test
    fun geoCarSession_onDestroyCatchesRuntimeExceptionWhenClearingSurfaceCallback() {
        val app = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)

        val session = GeoCarSession(rendererBridgeFactory = { RecordingBridge() })
        val registry = LifecycleRegistry(session)
        session.setLifecycleRegistryInternal(registry)
        val carContext = FakeCarContext(app, registry)
        session.setCarContextInternal(carContext)

        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        val weatherScreen = session.onCreateScreen(Intent()) as GeoWeatherCarScreen
        carContext.getCarService(ScreenManager::class.java).push(weatherScreen)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)

        val lookupsBeforeDestroy = carContext.appManagerLookupCalls
        carContext.throwOnAppManagerService = IllegalStateException("Host binder disconnected")

        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)

        assertTrue(carContext.appManagerLookupCalls > lookupsBeforeDestroy)
    }

    @Test
    fun geoCarSession_onOpenLayersCallbackShowsPhoneSettingsToast() {
        val app = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)

        val session = GeoCarSession(rendererBridgeFactory = { RecordingBridge() })
        val registry = LifecycleRegistry(session)
        session.setLifecycleRegistryInternal(registry)
        val carContext = FakeCarContext(app, registry)
        session.setCarContextInternal(carContext)

        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        val weatherScreen = session.onCreateScreen(Intent()) as GeoWeatherCarScreen

        val onOpenLayersField = GeoWeatherCarScreen::class.java.getDeclaredField("onOpenLayers")
        onOpenLayersField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val onOpenLayers = onOpenLayersField.get(weatherScreen) as () -> Unit
        onOpenLayers.invoke()

        assertEquals(
            "Layer presets managed via GeoSweep phone settings",
            carContext.appHost.toasts.last().first,
        )
        assertEquals(CarToast.LENGTH_SHORT, carContext.appHost.toasts.last().second)

        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
    }

    @Test
    fun geoCarSession_startLocationServiceHandlesSecurityExceptionAndMarksLocationUnavailable() {
        val app = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)

        val session = GeoCarSession(rendererBridgeFactory = { RecordingBridge() })
        val registry = LifecycleRegistry(session)
        session.setLifecycleRegistryInternal(registry)
        val carContext = FakeCarContext(app, registry)
        session.setCarContextInternal(carContext)

        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        val weatherScreen = session.onCreateScreen(Intent()) as GeoWeatherCarScreen
        carContext.getCarService(ScreenManager::class.java).push(weatherScreen)
        assertFalse(weatherScreen.locationUnavailable)

        carContext.checkPermissionFailure = SecurityException("Location FGS rejected")
        registry.handleLifecycleEvent(Lifecycle.Event.ON_START)

        assertTrue(weatherScreen.locationUnavailable)
        assertTrue(
            ShadowLog.getLogsForTag("GeoCarSession").any {
                it.type == Log.WARN &&
                    it.msg.contains("Location foreground service could not start; check location permissions.")
            },
        )

        registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
    }

    @Test
    fun geoCarSession_startLocationServiceHandlesIllegalStateExceptionAndMarksLocationUnavailable() {
        val app = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)

        val session = GeoCarSession(rendererBridgeFactory = { RecordingBridge() })
        val registry = LifecycleRegistry(session)
        session.setLifecycleRegistryInternal(registry)
        val carContext = FakeCarContext(app, registry)
        session.setCarContextInternal(carContext)

        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        val weatherScreen = session.onCreateScreen(Intent()) as GeoWeatherCarScreen
        carContext.getCarService(ScreenManager::class.java).push(weatherScreen)
        assertFalse(weatherScreen.locationUnavailable)

        carContext.checkPermissionFailure = IllegalStateException("Background FGS start disallowed")
        registry.handleLifecycleEvent(Lifecycle.Event.ON_START)

        assertTrue(weatherScreen.locationUnavailable)
        assertTrue(
            ShadowLog.getLogsForTag("GeoCarSession").any {
                it.type == Log.WARN &&
                    it.msg.contains("Location foreground service start was not allowed by the system.")
            },
        )

        registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
    }
}
