package com.geoauto.app.car

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.location.Location
import android.os.IBinder
import android.view.Surface
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.HandshakeInfo
import androidx.car.app.HostDispatcher
import androidx.car.app.IAppHost
import androidx.car.app.ICarHost
import androidx.car.app.ISurfaceCallback
import androidx.car.app.OnDoneCallback
import androidx.car.app.ScreenManager
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.hardware.CarHardwareManager
import androidx.car.app.hardware.common.CarValue
import androidx.car.app.hardware.common.OnCarDataAvailableListener
import androidx.car.app.hardware.info.CarInfo
import androidx.car.app.hardware.info.EnergyLevel
import androidx.car.app.hardware.info.EnergyProfile
import androidx.car.app.hardware.info.EvStatus
import androidx.car.app.hardware.info.Mileage
import androidx.car.app.hardware.info.Model
import androidx.car.app.hardware.info.Speed
import androidx.car.app.hardware.info.TollCard
import androidx.car.app.model.Action
import androidx.car.app.model.CarColor
import androidx.car.app.model.MessageTemplate
import androidx.car.app.navigation.model.MapWithContentTemplate
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.serialization.Bundleable
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.geoauto.app.BuildConfig
import com.geoauto.app.R
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.data.LiveGeoState
import com.geoauto.app.data.LocationState
import com.geoauto.app.data.PointIdentifyService
import com.geoauto.app.data.network.NoOgcCredentialProvider
import com.geoauto.app.ui.GeoSweepFtueGate
import com.geoauto.app.ui.MainActivity
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class CarScreensAndBridgeTest {

    @After
    fun tearDown() {
        LiveGeoRepository.resetForTests()
    }

    private class TestLifecycleOwner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle
            get() = registry
    }

    private class FakeAppHost : IAppHost.Stub() {
        override fun getInterfaceVersion(): Int = IAppHost.VERSION

        val toasts = mutableListOf<Pair<String, Int>>()
        var invalidateCount = 0
        val surfaceCallbacks = mutableListOf<ISurfaceCallback?>()

        override fun invalidate() {
            invalidateCount++
        }

        override fun showToast(text: CharSequence?, duration: Int) {
            toasts += (text?.toString().orEmpty() to duration)
        }

        override fun setSurfaceCallback(callback: ISurfaceCallback?) {
            surfaceCallbacks += callback
        }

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

        fun emitSpeed(rawMps: Float) {
            val speed = Speed.Builder()
                .setRawSpeedMetersPerSecond(CarValue(rawMps, 1_000L, CarValue.STATUS_SUCCESS))
                .build()
            listeners.toList().forEach { it.onCarDataAvailable(speed) }
        }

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
        val startedActivities = mutableListOf<Intent>()
        private val hardwareManager = object : CarHardwareManager {
            override fun getCarInfo(): CarInfo = this@FakeCarContext.carInfo
        }

        init {
            attachBaseContext(base)
            updateHandshakeInfo(HandshakeInfo("com.google.android.projection.gearhead", apiLevel))
            setCarHost(FakeCarHost(appHost))
        }

        override fun startActivity(intent: Intent) {
            startedActivities += intent
        }

        @Suppress("UNCHECKED_CAST")
        override fun <T : Any> getCarService(serviceClass: Class<T>): T {
            if (serviceClass == CarHardwareManager::class.java) {
                return hardwareManager as T
            }
            return super.getCarService(serviceClass)
        }
    }

    private class RecordingBridge : CarMapRendererBridge {
        var recenterCalls = 0
        var toggleRingsCalls = 0
        var zoomInCalls = 0
        var zoomOutCalls = 0
        val playbackRequests = mutableListOf<Boolean>()
        var snapStaticCalls = 0
        val motionUpdates = mutableListOf<Boolean>()
        var identifyHandler: ((String) -> Unit) -> Unit = { cb -> cb("Temp: 21.0 C") }

        override val surfaceCallback: SurfaceCallback = object : SurfaceCallback {}
        override fun recenterOnUser() { recenterCalls++ }
        override fun toggleRangeRings() { toggleRingsCalls++ }
        override fun zoomIn() { zoomInCalls++ }
        override fun zoomOut() { zoomOutCalls++ }
        override fun triggerPointIdentify(onResult: (summaryText: String) -> Unit) {
            identifyHandler(onResult)
        }
        override fun setRadarPlaybackActive(playing: Boolean) { playbackRequests += playing }
        override fun snapToLatestStaticFrame() { snapStaticCalls++ }
        override fun setVehicleMoving(isMoving: Boolean) { motionUpdates += isMoving }
    }

    private fun clickAction(action: Action) {
        val delegate = action.onClickDelegate
        assertNotNull("Expected action '${action.title}' to have an OnClickDelegate", delegate)
        delegate!!.sendClick(object : OnDoneCallback {})
        ShadowLooper.idleMainLooper()
    }

    private fun awaitWithMainLooper(latch: CountDownLatch, timeoutSeconds: Long = 5L): Boolean {
        val deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
        while (latch.count > 0 && System.nanoTime() < deadlineNanos) {
            ShadowLooper.idleMainLooper()
            if (latch.await(15L, TimeUnit.MILLISECONDS)) {
                ShadowLooper.idleMainLooper()
                return true
            }
        }
        ShadowLooper.idleMainLooper()
        return latch.count == 0L
    }

    private fun coverageJsonClient(timestampIso: String, tempCelsius: Double = 18.5): OkHttpClient {
        val body = """
            {
              "type": "Coverage",
              "domain": {
                "type": "Domain",
                "domainType": "Point",
                "axes": {
                  "x": { "values": [-105.0] },
                  "y": { "values": [40.0] },
                  "t": { "values": ["$timestampIso"] }
                }
              },
              "parameters": {
                "temp": {
                  "type": "Parameter",
                  "description": "Temperature",
                  "unit": { "symbol": "C" }
                }
              },
              "ranges": {
                "temp": {
                  "type": "NdArray",
                  "axisNames": ["t"],
                  "shape": [1],
                  "values": [$tempCelsius]
                }
              }
            }
        """.trimIndent()
        return OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "application/prs.coverage+json")
                    .body(body.toResponseBody("application/prs.coverage+json".toMediaType()))
                    .build()
            })
            .build()
    }

    // --- GeoWeatherCarScreen tests ---
    // Note: GeoWeatherCarScreen.onGetTemplate() currently hits a real production bug in
    // GeoWeatherCarScreen.kt:99-112 (calling setTitle("+") / setTitle("-") on MapController.setMapActionStrip
    // throws IllegalArgumentException: Action list exceeded max number of 0 actions with custom titles).
    // These tests are intentionally preserved to document that production failure.

    @Test
    fun weatherScreen_buildsPassiveMapWithContentTemplateAndWiresAllActions() {
        val owner = TestLifecycleOwner()
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        val carContext = FakeCarContext(RuntimeEnvironment.getApplication(), owner.lifecycle)

        var recenterCount = 0
        var ringsCount = 0
        var identifyCount = 0
        var togglePlaybackCount = 0
        var zoomInCount = 0
        var zoomOutCount = 0

        val screen = GeoWeatherCarScreen(
            carContext = carContext,
            onRecenter = { recenterCount++ },
            onToggleRangeRings = { ringsCount++ },
            onIdentify = { identifyCount++ },
            onOpenLayers = {},
            onTogglePlayback = { togglePlaybackCount++ },
            onZoomIn = { zoomInCount++ },
            onZoomOut = { zoomOutCount++ },
        )

        val template = screen.onGetTemplate()
        assertTrue("Expected passive MapWithContentTemplate", template is MapWithContentTemplate)
        assertFalse("Must never use NavigationTemplate", template is NavigationTemplate)

        val mapTemplate = template as MapWithContentTemplate
        val content = mapTemplate.contentTemplate as MessageTemplate
        assertEquals(carContext.getString(R.string.auto_content_message), content.message.toString())

        val actions = mapTemplate.actionStrip!!.actions
        assertEquals(4, actions.size)
        assertEquals(carContext.getString(R.string.auto_action_recenter), actions[0].title.toString())
        assertEquals(carContext.getString(R.string.auto_action_rings), actions[1].title.toString())
        assertEquals(carContext.getString(R.string.auto_action_identify), actions[2].title.toString())
        assertEquals(carContext.getString(R.string.auto_action_play), actions[3].title.toString())

        val mapActions = mapTemplate.mapController!!.mapActionStrip!!.actions
        assertEquals(2, mapActions.size)
        assertNull(mapActions[0].title)
        assertNull(mapActions[1].title)
        assertEquals(R.drawable.ic_hud_zoom_in, mapActions[0].icon!!.icon!!.resId)
        assertEquals(R.drawable.ic_hud_zoom_out, mapActions[1].icon!!.icon!!.resId)

        clickAction(actions[0])
        clickAction(actions[1])
        clickAction(actions[2])
        clickAction(actions[3])
        clickAction(mapActions[0])
        clickAction(mapActions[1])

        assertEquals(1, recenterCount)
        assertEquals(1, ringsCount)
        assertEquals(1, identifyCount)
        assertEquals(1, togglePlaybackCount)
        assertEquals(1, zoomInCount)
        assertEquals(1, zoomOutCount)
    }

    @Test
    fun weatherScreen_playbackActionReflectsMovingAndPlayingStatesAndToastsWhenDriving() {
        val owner = TestLifecycleOwner()
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        val carContext = FakeCarContext(RuntimeEnvironment.getApplication(), owner.lifecycle)
        var toggleCount = 0

        val screen = GeoWeatherCarScreen(
            carContext = carContext,
            onRecenter = {},
            onToggleRangeRings = {},
            onIdentify = {},
            onOpenLayers = {},
            onTogglePlayback = { toggleCount++ },
            onZoomIn = {},
            onZoomOut = {},
        )
        screen.dispatchLifecycleEvent(Lifecycle.Event.ON_CREATE)
        screen.dispatchLifecycleEvent(Lifecycle.Event.ON_START)

        // Playing while stationary -> Pause title, clicking toggles playback
        screen.isPlaying = true
        val pauseAction = (screen.onGetTemplate() as MapWithContentTemplate).actionStrip!!.actions[3]
        assertEquals(carContext.getString(R.string.auto_action_pause), pauseAction.title.toString())
        clickAction(pauseAction)
        assertEquals(1, toggleCount)

        // Moving -> Static title, clicking shows driving toast instead of toggling playback
        screen.isMoving = true
        val staticAction = (screen.onGetTemplate() as MapWithContentTemplate).actionStrip!!.actions[3]
        assertEquals(carContext.getString(R.string.auto_action_static), staticAction.title.toString())
        clickAction(staticAction)
        assertEquals(1, toggleCount)
        assertEquals(
            carContext.getString(R.string.auto_playback_paused_driving),
            carContext.appHost.toasts.last().first,
        )
        assertEquals(CarToast.LENGTH_SHORT, carContext.appHost.toasts.last().second)
    }

    @Test
    fun weatherScreen_locationUnavailableSwitchesContentMessageAndInvalidatesOnChangeOnly() {
        val owner = TestLifecycleOwner()
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        val carContext = FakeCarContext(RuntimeEnvironment.getApplication(), owner.lifecycle)
        val screen = GeoWeatherCarScreen(
            carContext = carContext,
            onRecenter = {},
            onToggleRangeRings = {},
            onIdentify = {},
            onOpenLayers = {},
            onTogglePlayback = {},
            onZoomIn = {},
            onZoomOut = {},
        )
        screen.dispatchLifecycleEvent(Lifecycle.Event.ON_CREATE)
        screen.dispatchLifecycleEvent(Lifecycle.Event.ON_START)
        val baselineInvalidates = carContext.appHost.invalidateCount

        screen.locationUnavailable = true
        assertEquals(baselineInvalidates + 1, carContext.appHost.invalidateCount)
        // Redundant write must not re-invalidate
        screen.locationUnavailable = true
        assertEquals(baselineInvalidates + 1, carContext.appHost.invalidateCount)

        val content = (screen.onGetTemplate() as MapWithContentTemplate).contentTemplate as MessageTemplate
        assertEquals(
            carContext.getString(R.string.auto_content_location_unavailable),
            content.message.toString(),
        )

        screen.isPlaying = false // already false -> no invalidate
        screen.isMoving = false // already false -> no invalidate
        assertEquals(baselineInvalidates + 1, carContext.appHost.invalidateCount)
    }

    // --- ParkedPhoneSetupScreen & CarSetupRequirements tests ---

    @Test
    fun carSetupRequirements_evaluatesFineLocationAndSafetyNoticeStates() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = app.getSharedPreferences(GeoSweepFtueGate.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        assertFalse(CarSetupRequirements.hasFineLocationPermission(app))
        assertTrue(CarSetupRequirements.hasAcceptedSafetyNotice(app))
        assertTrue(CarSetupRequirements.needsPhoneSetup(app))

        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        assertTrue(CarSetupRequirements.hasFineLocationPermission(app))
        assertFalse(CarSetupRequirements.needsPhoneSetup(app))

        prefs.edit().putBoolean(GeoSweepFtueGate.KEY_HAS_ACCEPTED_SAFETY_NOTICE, false).commit()
        assertFalse(CarSetupRequirements.hasAcceptedSafetyNotice(app))
        assertTrue(CarSetupRequirements.needsPhoneSetup(app))

        prefs.edit().putBoolean(GeoSweepFtueGate.KEY_HAS_ACCEPTED_SAFETY_NOTICE, true).commit()
        assertTrue(CarSetupRequirements.hasAcceptedSafetyNotice(app))
        assertFalse(CarSetupRequirements.needsPhoneSetup(app))
    }

    @Test
    fun parkedPhoneSetupScreen_templateHasParkedOnlyPhoneHandoffAndMapFallback() {
        val owner = TestLifecycleOwner()
        val carContext = FakeCarContext(RuntimeEnvironment.getApplication(), owner.lifecycle)
        val screen = ParkedPhoneSetupScreen(carContext) {}

        val template = screen.onGetTemplate() as MessageTemplate
        assertEquals(ParkedPhoneSetupScreen.TITLE_TEXT, template.header!!.title.toString())
        assertEquals(Action.APP_ICON, template.header!!.startHeaderAction)
        assertEquals(ParkedPhoneSetupScreen.BODY_TEXT, template.message.toString())
        assertEquals(2, template.actions.size)

        val setupAction = template.actions[0]
        assertEquals(ParkedPhoneSetupScreen.ACTION_SETUP_ON_PHONE, setupAction.title.toString())
        assertEquals(CarColor.PRIMARY, setupAction.backgroundColor)
        assertTrue("Setup on Phone must be parked-only", setupAction.onClickDelegate!!.isParkedOnly)

        val mapOnlyAction = template.actions[1]
        assertEquals(ParkedPhoneSetupScreen.ACTION_VIEW_MAP_ONLY, mapOnlyAction.title.toString())
        assertFalse("View Map Only fallback should not be parked-only", mapOnlyAction.onClickDelegate!!.isParkedOnly)
    }

    @Test
    fun parkedPhoneSetupScreen_setupOnPhoneLaunchesMainActivityWithHandoffTokenAndToast() {
        val owner = TestLifecycleOwner()
        val carContext = FakeCarContext(RuntimeEnvironment.getApplication(), owner.lifecycle)
        val screen = ParkedPhoneSetupScreen(carContext) {}
        val setupAction = (screen.onGetTemplate() as MessageTemplate).actions[0]

        clickAction(setupAction)

        assertEquals(1, carContext.startedActivities.size)
        val launched = carContext.startedActivities.single()
        assertEquals(MainActivity::class.java.name, launched.component?.className)
        assertTrue(launched.getBooleanExtra(ParkedPhoneSetupScreen.EXTRA_AUTO_SETUP_HANDOFF, false))
        assertEquals(
            MainActivity.INTERNAL_HANDOFF_TOKEN,
            launched.getStringExtra(MainActivity.EXTRA_AUTO_SETUP_HANDOFF_TOKEN),
        )
        assertTrue((launched.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
        assertTrue((launched.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP) != 0)
        assertTrue((launched.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0)

        assertEquals(1, carContext.appHost.toasts.size)
        assertEquals("Continue location setup on your phone", carContext.appHost.toasts.single().first)
        assertEquals(CarToast.LENGTH_LONG, carContext.appHost.toasts.single().second)
    }

    @Test
    fun parkedPhoneSetupScreen_viewMapOnlyAndOnResumeContinueToMapIdempotently() {
        val app = RuntimeEnvironment.getApplication()
        val owner = TestLifecycleOwner()
        val carContext = FakeCarContext(app, owner.lifecycle)
        var continueCount = 0
        val screen = ParkedPhoneSetupScreen(carContext) { continueCount++ }

        // onResume while permission still missing -> does NOT continue
        screen.dispatchLifecycleEvent(Lifecycle.Event.ON_CREATE)
        screen.dispatchLifecycleEvent(Lifecycle.Event.ON_START)
        screen.dispatchLifecycleEvent(Lifecycle.Event.ON_RESUME)
        assertEquals(0, continueCount)

        // Clicking View Map Only twice invokes callback only once
        val mapOnlyAction = (screen.onGetTemplate() as MessageTemplate).actions[1]
        clickAction(mapOnlyAction)
        clickAction(mapOnlyAction)
        assertEquals(1, continueCount)

        // Fresh screen auto-continues onResume once fine location permission is granted
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        var autoContinueCount = 0
        val autoScreen = ParkedPhoneSetupScreen(carContext) { autoContinueCount++ }
        autoScreen.dispatchLifecycleEvent(Lifecycle.Event.ON_CREATE)
        autoScreen.dispatchLifecycleEvent(Lifecycle.Event.ON_START)
        autoScreen.dispatchLifecycleEvent(Lifecycle.Event.ON_RESUME)
        assertEquals(1, autoContinueCount)
        autoScreen.onResume(owner)
        assertEquals(1, autoContinueCount)
    }

    // --- GeoCarAppService & GeoCarSession tests ---

    @Test
    fun geoCarAppService_createHostValidatorFollowsDebuggableFlagAndCreatesGeoCarSession() {
        val service = Robolectric.buildService(GeoCarAppService::class.java).create().get()

        service.applicationInfo.flags = ApplicationInfo.FLAG_DEBUGGABLE
        assertSame(HostValidator.ALLOW_ALL_HOSTS_VALIDATOR, service.createHostValidator())

        service.applicationInfo.flags = 0
        val releaseValidator = service.createHostValidator()
        assertNotSame(HostValidator.ALLOW_ALL_HOSTS_VALIDATOR, releaseValidator)
        assertTrue(releaseValidator.allowedHosts.isNotEmpty())

        assertTrue(service.onCreateSession() is GeoCarSession)
    }

    @Test
    fun geoCarSession_routesToParkedSetupWithoutPermissionAndPushesWeatherScreenOnContinue() {
        val app = RuntimeEnvironment.getApplication()
        val bridge = RecordingBridge()
        val session = GeoCarSession(rendererBridgeFactory = { bridge })
        val registry = LifecycleRegistry(session)
        session.setLifecycleRegistryInternal(registry)
        val carContext = FakeCarContext(app, registry)
        session.setCarContextInternal(carContext)

        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        val initialScreen = session.onCreateScreen(Intent())
        assertTrue(initialScreen is ParkedPhoneSetupScreen)

        val screenManager = carContext.getCarService(ScreenManager::class.java)
        screenManager.push(initialScreen)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_START)

        val mapOnlyAction = (initialScreen.onGetTemplate() as MessageTemplate).actions[1]
        clickAction(mapOnlyAction)

        assertTrue("Expected GeoWeatherCarScreen pushed on top", screenManager.top is GeoWeatherCarScreen)
        val weatherScreen = screenManager.top as GeoWeatherCarScreen
        assertTrue(
            "Starting session without location permission should mark locationUnavailable",
            weatherScreen.locationUnavailable,
        )

        registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
    }

    @Test
    fun geoCarSession_routesToWeatherScreenWithPermissionAndDelegatesActionsToBridge() {
        val app = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)

        val bridge = RecordingBridge().apply {
            identifyHandler = { cb -> cb("Temp: 22.4 C | Wind: 5 mph") }
        }
        val session = GeoCarSession(rendererBridgeFactory = { bridge })
        val registry = LifecycleRegistry(session)
        session.setLifecycleRegistryInternal(registry)
        val carContext = FakeCarContext(app, registry)
        session.setCarContextInternal(carContext)

        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        val screen = session.onCreateScreen(Intent())
        assertTrue(screen is GeoWeatherCarScreen)
        assertEquals(1, carContext.appHost.surfaceCallbacks.size)
        assertNotNull(carContext.appHost.surfaceCallbacks.single())

        val weatherScreen = screen as GeoWeatherCarScreen
        val screenManager = carContext.getCarService(ScreenManager::class.java)
        screenManager.push(weatherScreen)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_START)

        // With Play flavor park gate active, emit parked speed (0 m/s) so Play action is unlocked
        if (BuildConfig.ENFORCE_CAR_PARK_GATE) {
            assertTrue(weatherScreen.isMoving)
            carContext.carInfo.emitSpeed(0.0f)
            assertFalse(weatherScreen.isMoving)
            assertEquals(false, bridge.motionUpdates.last())
        } else {
            assertFalse(weatherScreen.isMoving)
            assertEquals(false, bridge.motionUpdates.last())
        }

        val template = weatherScreen.onGetTemplate() as MapWithContentTemplate
        val actions = template.actionStrip!!.actions
        val mapActions = template.mapController!!.mapActionStrip!!.actions

        clickAction(actions[0]) // Recenter
        clickAction(actions[1]) // Rings
        clickAction(actions[2]) // Identify
        clickAction(actions[3]) // Play
        clickAction(mapActions[0]) // +
        clickAction(mapActions[1]) // -

        assertEquals(1, bridge.recenterCalls)
        assertEquals(1, bridge.toggleRingsCalls)
        assertEquals(listOf(true), bridge.playbackRequests)
        assertEquals(1, bridge.zoomInCalls)
        assertEquals(1, bridge.zoomOutCalls)
        assertEquals("Temp: 22.4 C | Wind: 5 mph", carContext.appHost.toasts.last().first)
        assertEquals(CarToast.LENGTH_LONG, carContext.appHost.toasts.last().second)

        val registeredSurfaceCallback = carContext.appHost.surfaceCallbacks.single()
        assertNotNull(registeredSurfaceCallback)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        // CarContext$2 calls HostDispatcher.resetHosts() before Session.onDestroy invokes
        // setSurfaceCallback(null), so the stub remains in FakeAppHost but ignores post-destroy IPC.
        assertEquals(1, carContext.appHost.surfaceCallbacks.size)
        assertSame(registeredSurfaceCallback, carContext.appHost.surfaceCallbacks.single())
        registeredSurfaceCallback!!.onScroll(10f, 10f)
    }

    @Test
    fun geoCarSession_nullBridgeShowsIdentifyFallbackToastAndClearsPlayingWhenMoving() {
        val app = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)

        val session = GeoCarSession(rendererBridgeFactory = { null })
        val registry = LifecycleRegistry(session)
        session.setLifecycleRegistryInternal(registry)
        val carContext = FakeCarContext(app, registry)
        session.setCarContextInternal(carContext)

        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        val weatherScreen = session.onCreateScreen(Intent()) as GeoWeatherCarScreen
        carContext.getCarService(ScreenManager::class.java).push(weatherScreen)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_START)

        // Identify with null bridge displays fallback toast
        val identifyAction = (weatherScreen.onGetTemplate() as MapWithContentTemplate).actionStrip!!.actions[2]
        clickAction(identifyAction)
        assertEquals(
            "Point Identify ready — connect CarMapRendererBridge",
            carContext.appHost.toasts.last().first,
        )

        if (BuildConfig.ENFORCE_CAR_PARK_GATE) {
            carContext.carInfo.emitSpeed(0.0f)
            weatherScreen.isPlaying = true
            carContext.carInfo.emitSpeed(8.0f)
            assertTrue(weatherScreen.isMoving)
            assertFalse("Null bridge fallback must clear isPlaying when vehicle starts moving", weatherScreen.isPlaying)
        }

        registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
    }

    @Test
    fun geoCarSession_lifecycleWithRealBridgeUpdatesLocationStateNightModeAndCleansUp() {
        val app = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)

        val session = GeoCarSession()
        val registry = LifecycleRegistry(session)
        session.setLifecycleRegistryInternal(registry)
        val carContext = FakeCarContext(app, registry)
        session.setCarContextInternal(carContext)

        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        val screen = session.onCreateScreen(Intent()) as GeoWeatherCarScreen
        carContext.getCarService(ScreenManager::class.java).push(screen)

        registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        assertFalse(screen.locationUnavailable)

        // Push a state update through LiveGeoRepository -> collected by session stateJob
        LiveGeoRepository.seedLocationForTests(39.7392, -104.9903)
        ShadowLooper.idleMainLooper()

        // Trigger configuration change (day/night transition)
        val beforeInvalidates = carContext.appHost.invalidateCount
        val nightConfig = Configuration(carContext.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
        }
        session.onCarConfigurationChanged(nightConfig)
        val afterConfigInvalidates = carContext.appHost.invalidateCount
        assertTrue(afterConfigInvalidates > beforeInvalidates)

        val registeredSurfaceCallback = carContext.appHost.surfaceCallbacks.single()
        assertNotNull(registeredSurfaceCallback)

        registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)

        // CarContext registers its HostDispatcher.resetHosts() observer on `registry` after Session
        // registers LifecycleObserverImpl, so LifecycleRegistry invokes resetHosts() before
        // GeoCarSession.sessionLifecycleObserver.onDestroy calls AppManager.setSurfaceCallback(null).
        // HostDispatcher drops that trailing null IPC once unbound; FakeAppHost keeps the initial stub,
        // while SurfaceCallbackStub clears its callback and rejects post-destroy dispatches.
        assertEquals(1, carContext.appHost.surfaceCallbacks.size)
        assertSame(registeredSurfaceCallback, carContext.appHost.surfaceCallbacks.single())
        registeredSurfaceCallback!!.onScroll(10f, 10f)
        LiveGeoRepository.seedLocationForTests(40.0150, -105.2705)
        ShadowLooper.idleMainLooper()
        assertEquals(afterConfigInvalidates, carContext.appHost.invalidateCount)
    }

    // --- GeoCarMapRendererBridge tests ---

    @Test
    fun bridge_delegatesSurfaceLifecycleGesturesCameraPlaybackAndRangeRingToasts() {
        val owner = TestLifecycleOwner()
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        val carContext = FakeCarContext(RuntimeEnvironment.getApplication(), owner.lifecycle)
        val arbiter = RenderSurfaceArbiter()
        val initialState = LiveGeoState(location = LocationState.Fallback(39.74, -104.99))
        val renderer = CarMapRenderer(
            context = carContext,
            surfaceArbiter = arbiter,
            enforceParkGate = true,
            initialState = initialState,
        )
        val bridge = GeoCarMapRendererBridge(
            carContext = carContext,
            initialState = initialState,
            mapRenderer = renderer,
        )

        assertEquals(renderer.playbackState.value, bridge.playbackState.value)

        bridge.onHostStarted()
        bridge.applyNightMode(true)
        bridge.updateState(LiveGeoState(location = LocationState.Fallback(40.01, -105.27)))
        assertEquals(40.01, renderer.currentIdentifyTarget().latitude, 0.0001)
        assertEquals(-105.27, renderer.currentIdentifyTarget().longitude, 0.0001)

        // Motion & playback delegation
        bridge.setVehicleMoving(false)
        assertTrue(renderer.playbackDecision.value.allowAnimatedRadar)
        bridge.setRadarPlaybackActive(true)
        bridge.setRadarPlaybackActive(false)
        bridge.setVehicleMoving(true)
        assertFalse(renderer.playbackDecision.value.allowAnimatedRadar)
        bridge.snapToLatestStaticFrame()

        // Range rings toggle emits CarToasts
        bridge.toggleRangeRings()
        assertEquals("Range rings hidden", carContext.appHost.toasts.last().first)
        bridge.toggleRangeRings()
        assertEquals("Range rings shown", carContext.appHost.toasts.last().first)

        // Camera & gesture controls
        bridge.recenterOnUser()
        bridge.zoomIn()
        bridge.zoomOut()

        // SurfaceCallback delegation
        val surface = Surface(SurfaceTexture(0))
        val container = SurfaceContainer(surface, 1280, 720, 160)
        bridge.surfaceCallback.onSurfaceAvailable(container)
        bridge.surfaceCallback.onStableAreaChanged(Rect(40, 20, 1240, 680))
        bridge.surfaceCallback.onScroll(12f, -8f)
        bridge.surfaceCallback.onScale(640f, 360f, 1.25f)
        bridge.surfaceCallback.onSurfaceDestroyed(container)
        surface.release()

        bridge.onHostStopped()
        bridge.close()
    }

    @Test
    fun bridge_triggerPointIdentifyFormatsFreshAndStaleEdrResults() {
        val owner = TestLifecycleOwner()
        val carContext = FakeCarContext(RuntimeEnvironment.getApplication(), owner.lifecycle)
        val initialState = LiveGeoState(
            location = LocationState.Fallback(40.0, -105.0),
            edrBaseUrl = "https://edr.example.org/ogc",
            edrCollectionId = "weather",
        )

        // Fresh observation (< 10 min old) -> no STALE prefix
        val freshTimestamp = Instant.now().minusSeconds(60).toString()
        val freshBridge = GeoCarMapRendererBridge(
            carContext = carContext,
            initialState = initialState,
            identifyServiceProvider = {
                PointIdentifyService(
                    httpClient = coverageJsonClient(freshTimestamp, tempCelsius = 21.5),
                    credentialProvider = NoOgcCredentialProvider,
                )
            },
        )
        val freshLatch = CountDownLatch(1)
        val freshResult = AtomicReference<String>()
        freshBridge.triggerPointIdentify { summary ->
            freshResult.set(summary)
            freshLatch.countDown()
        }
        assertTrue("Timed out waiting for fresh identify callback", awaitWithMainLooper(freshLatch))
        assertNotNull(freshResult.get())
        assertFalse("Fresh telemetry must not be prefixed with STALE", freshResult.get().startsWith("STALE - "))
        assertTrue(freshResult.get().contains("21.5"))
        freshBridge.close()

        // Stale observation (30 min old >= 10 min threshold) -> prefixed with "STALE - "
        val staleTimestamp = Instant.now().minus(Duration.ofMinutes(30)).toString()
        val staleBridge = GeoCarMapRendererBridge(
            carContext = carContext,
            initialState = initialState,
            identifyServiceProvider = {
                PointIdentifyService(
                    httpClient = coverageJsonClient(staleTimestamp, tempCelsius = 12.0),
                    credentialProvider = NoOgcCredentialProvider,
                )
            },
        )
        val staleLatch = CountDownLatch(1)
        val staleResult = AtomicReference<String>()
        staleBridge.triggerPointIdentify { summary ->
            staleResult.set(summary)
            staleLatch.countDown()
        }
        assertTrue("Timed out waiting for stale identify callback", awaitWithMainLooper(staleLatch))
        assertNotNull(staleResult.get())
        assertTrue("Stale telemetry must be prefixed with STALE - ", staleResult.get().startsWith("STALE - "))
        assertTrue(staleResult.get().contains("12.0"))
        staleBridge.close()
    }

    @Test
    fun bridge_triggerPointIdentifyReportsNonHttpsErrorWithoutStalePrefix() {
        val owner = TestLifecycleOwner()
        val carContext = FakeCarContext(RuntimeEnvironment.getApplication(), owner.lifecycle)
        val insecureState = LiveGeoState(
            location = LocationState.Fallback(40.0, -105.0),
            edrBaseUrl = "http://insecure.example.org/ogc",
            edrCollectionId = "weather",
        )
        val bridge = GeoCarMapRendererBridge(
            carContext = carContext,
            initialState = insecureState,
            identifyServiceProvider = {
                PointIdentifyService(
                    httpClient = OkHttpClient(),
                    credentialProvider = NoOgcCredentialProvider,
                )
            },
        )

        val latch = CountDownLatch(1)
        val result = AtomicReference<String>()
        bridge.triggerPointIdentify { summary ->
            result.set(summary)
            latch.countDown()
        }
        assertTrue("Timed out waiting for error identify callback", awaitWithMainLooper(latch))
        assertEquals("EDR Error: Custom OGC API - EDR endpoints must use HTTPS.", result.get())
        bridge.close()
    }

    @Test
    fun bridge_onHostStoppedAndCloseCancelInFlightIdentify() {
        val owner = TestLifecycleOwner()
        val carContext = FakeCarContext(RuntimeEnvironment.getApplication(), owner.lifecycle)
        val state = LiveGeoState(
            location = LocationState.Fallback(40.0, -105.0),
            edrBaseUrl = "https://edr.example.org/ogc",
            edrCollectionId = "weather",
        )
        val requestStarted = CountDownLatch(1)
        val releaseRequest = CountDownLatch(1)
        val slowClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                requestStarted.countDown()
                releaseRequest.await(2, TimeUnit.SECONDS)
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "application/json")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val bridge = GeoCarMapRendererBridge(
            carContext = carContext,
            initialState = state,
            identifyServiceProvider = {
                PointIdentifyService(
                    httpClient = slowClient,
                    credentialProvider = NoOgcCredentialProvider,
                )
            },
        )

        val callbackInvoked = AtomicReference(false)
        bridge.triggerPointIdentify { callbackInvoked.set(true) }
        assertTrue(requestStarted.await(2, TimeUnit.SECONDS))

        bridge.onHostStopped()
        releaseRequest.countDown()
        ShadowLooper.idleMainLooper()
        Thread.sleep(50L)
        ShadowLooper.idleMainLooper()

        assertFalse("Cancelled identify job must not deliver callback after onHostStopped", callbackInvoked.get())
        bridge.close()
    }
}
