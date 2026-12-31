package com.geoauto.app.car

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.os.PowerManager
import android.view.Display
import android.view.Surface
import androidx.car.app.CarContext
import androidx.car.app.HandshakeInfo
import androidx.car.app.HostDispatcher
import androidx.car.app.SurfaceContainer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.geoauto.app.BuildConfig
import com.geoauto.app.data.IdentifyState
import com.geoauto.app.data.LiveGeoState
import com.geoauto.app.data.LocationState
import com.geoauto.app.geo.GeoPoint
import com.geoauto.app.temporal.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class CarMapRendererBehaviorTest {

    private class TestLifecycleOwner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle
            get() = registry
    }

    private class TestCarContext(
        base: Context,
        lifecycle: Lifecycle,
    ) : CarContext(lifecycle, HostDispatcher()) {
        init {
            attachBaseContext(base)
            updateHandshakeInfo(HandshakeInfo("com.google.android.projection.gearhead", 7))
        }
    }

    private fun contextWithNightMode(isNight: Boolean): Context {
        val base = RuntimeEnvironment.getApplication()
        val config = Configuration(base.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                if (isNight) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        }
        return base.createConfigurationContext(config)
    }

    @Test
    fun thermalFpsPolicy_throttlesAtSevereAndAboveAndPreservesHysteresisAtModerate() {
        assertEquals(30, CarThermalFpsPolicy.BASE_MAX_FPS)
        assertEquals(10, CarThermalFpsPolicy.THROTTLED_MAX_FPS)

        // SEVERE and higher always step down to 10 fps
        assertEquals(10, CarThermalFpsPolicy.resolveMaxFps(PowerManager.THERMAL_STATUS_SEVERE, 30))
        assertEquals(10, CarThermalFpsPolicy.resolveMaxFps(PowerManager.THERMAL_STATUS_CRITICAL, 30))
        assertEquals(10, CarThermalFpsPolicy.resolveMaxFps(PowerManager.THERMAL_STATUS_EMERGENCY, 30))
        assertEquals(10, CarThermalFpsPolicy.resolveMaxFps(PowerManager.THERMAL_STATUS_SHUTDOWN, 30))
        assertEquals(10, CarThermalFpsPolicy.resolveMaxFps(PowerManager.THERMAL_STATUS_SEVERE, 10))

        // MODERATE holds current fps (hysteresis band)
        assertEquals(30, CarThermalFpsPolicy.resolveMaxFps(PowerManager.THERMAL_STATUS_MODERATE, 30))
        assertEquals(10, CarThermalFpsPolicy.resolveMaxFps(PowerManager.THERMAL_STATUS_MODERATE, 10))

        // LIGHT and NONE restore full 30 fps
        assertEquals(30, CarThermalFpsPolicy.resolveMaxFps(PowerManager.THERMAL_STATUS_LIGHT, 10))
        assertEquals(30, CarThermalFpsPolicy.resolveMaxFps(PowerManager.THERMAL_STATUS_NONE, 10))
        assertEquals(30, CarThermalFpsPolicy.resolveMaxFps(PowerManager.THERMAL_STATUS_NONE, 30))
    }

    @Test
    fun stableInsetsAndStyleRetryPolicy_clampOutOfRangeAndNullThemeEdgeCases() {
        // Negative stable insets clamp to 0; out-of-range height clamps to 0
        assertEquals(
            StableInsets(0, 0, 0, 0),
            calculateStableInsets(1280, -1, 10, 10, 10, 10),
        )
        assertEquals(
            StableInsets(0, 0, 1280, 720),
            calculateStableInsets(1280, 720, -50, -30, 2000, 1500),
        )
        assertEquals(
            StableInsets(0, 0, 0, 0),
            calculateStableInsets(800, 480, -10, -20, -30, -40),
        )

        // Null appliedStyleIsDark prevents stale retry
        assertFalse(
            shouldExecuteStyleRetry(
                closed = false,
                retryMapGeneration = 1,
                currentMapGeneration = 1,
                hasActiveStyle = false,
                retryRequestGeneration = 1L,
                currentRequestGeneration = 1L,
                retryIsDarkMode = false,
                appliedStyleIsDark = null,
                currentIsDarkMode = false,
            )
        )
    }

    @Test
    fun initialState_playEnforcesParkGateSideloadAllowsContinuous() {
        val playRenderer = CarMapRenderer(
            context = contextWithNightMode(isNight = false),
            surfaceArbiter = RenderSurfaceArbiter(),
            enforceParkGate = true,
        )
        assertFalse(playRenderer.playbackDecision.value.allowAnimatedRadar)
        assertEquals(CarPlaybackPolicy.STATUS_STATIC_DRIVING, playRenderer.playbackDecision.value.statusLabel)
        assertEquals(PlaybackState(), playRenderer.playbackState.value)
        playRenderer.close()

        val sideloadRenderer = CarMapRenderer(
            context = contextWithNightMode(isNight = true),
            surfaceArbiter = RenderSurfaceArbiter(),
            enforceParkGate = false,
        )
        assertTrue(sideloadRenderer.playbackDecision.value.allowAnimatedRadar)
        assertEquals("CONTINUOUS", sideloadRenderer.playbackDecision.value.statusLabel)
        sideloadRenderer.close()
    }

    @Test
    fun setVehicleMoving_updatesPlaybackDecisionForPlayAndSideload() {
        val playRenderer = CarMapRenderer(
            context = RuntimeEnvironment.getApplication(),
            surfaceArbiter = RenderSurfaceArbiter(),
            enforceParkGate = true,
        )
        playRenderer.setVehicleMoving(false)
        assertTrue(playRenderer.playbackDecision.value.allowAnimatedRadar)
        assertEquals(CarPlaybackPolicy.STATUS_PARKED, playRenderer.playbackDecision.value.statusLabel)

        playRenderer.setVehicleMoving(true)
        assertFalse(playRenderer.playbackDecision.value.allowAnimatedRadar)
        assertEquals(CarPlaybackPolicy.STATUS_STATIC_DRIVING, playRenderer.playbackDecision.value.statusLabel)
        playRenderer.close()

        val sideloadRenderer = CarMapRenderer(
            context = RuntimeEnvironment.getApplication(),
            surfaceArbiter = RenderSurfaceArbiter(),
            enforceParkGate = false,
        )
        sideloadRenderer.setVehicleMoving(true)
        assertTrue(sideloadRenderer.playbackDecision.value.allowAnimatedRadar)
        sideloadRenderer.setVehicleMoving(false)
        assertTrue(sideloadRenderer.playbackDecision.value.allowAnimatedRadar)
        sideloadRenderer.close()
    }

    @Test
    fun toggleRangeRings_alternatesVisibility() {
        val renderer = CarMapRenderer(
            context = RuntimeEnvironment.getApplication(),
            surfaceArbiter = RenderSurfaceArbiter(),
            enforceParkGate = true,
        )
        assertFalse(renderer.toggleRangeRings())
        assertTrue(renderer.toggleRangeRings())
        assertFalse(renderer.toggleRangeRings())
        renderer.close()
    }

    @Test
    fun currentIdentifyTarget_fallsBackToLatestStateCoordinatesWhenMapUnavailable() {
        val initial = LiveGeoState(location = LocationState.Fallback(38.8977, -77.0365))
        val renderer = CarMapRenderer(
            context = RuntimeEnvironment.getApplication(),
            surfaceArbiter = RenderSurfaceArbiter(),
            enforceParkGate = true,
            initialState = initial,
        )

        assertEquals(GeoPoint(38.8977, -77.0365), renderer.currentIdentifyTarget())

        val moved = LiveGeoState(location = LocationState.Live(latitude = 40.0150, longitude = -105.2705))
        renderer.updateState(moved)
        assertEquals(GeoPoint(40.0150, -105.2705), renderer.currentIdentifyTarget())

        renderer.close()
    }

    @Test
    fun surfaceLifecycle_nullAndInvalidSurfacesAndZeroDimensionsKeepArbiterInactive() {
        val arbiter = RenderSurfaceArbiter()
        val renderer = CarMapRenderer(
            context = RuntimeEnvironment.getApplication(),
            surfaceArbiter = arbiter,
            enforceParkGate = true,
        )

        // Null surface -> destroyDisplay, arbiter stays inactive
        arbiter.onCarSurfaceAvailable()
        renderer.onSurfaceAvailable(SurfaceContainer(null, 1280, 720, 160))
        assertFalse(arbiter.isCarSurfaceActive.value)

        // Released/invalid surface -> destroyDisplay, arbiter stays inactive
        val releasedSurface = Surface(SurfaceTexture(0))
        releasedSurface.release()
        assertFalse(releasedSurface.isValid)
        arbiter.onCarSurfaceAvailable()
        renderer.onSurfaceAvailable(SurfaceContainer(releasedSurface, 1280, 720, 160))
        assertFalse(arbiter.isCarSurfaceActive.value)

        // Valid surface with zero width/height -> ensureDisplay aborts cleanly
        val validSurface = Surface(SurfaceTexture(0))
        assertTrue(validSurface.isValid)
        renderer.onSurfaceAvailable(SurfaceContainer(validSurface, 0, 720, 160))
        assertFalse(arbiter.isCarSurfaceActive.value)

        renderer.onSurfaceChanged(SurfaceContainer(validSurface, 1280, 0, 160))
        assertFalse(arbiter.isCarSurfaceActive.value)

        renderer.onSurfaceDestroyed(SurfaceContainer(validSurface, 1280, 720, 160))
        validSurface.release()
        renderer.close()
    }

    @Test
    fun surfaceLifecycle_nativeMapLibreUnavailableDegradesGracefullyWithoutCrashingSession() {
        val arbiter = RenderSurfaceArbiter()
        val renderer = CarMapRenderer(
            context = RuntimeEnvironment.getApplication(),
            surfaceArbiter = arbiter,
            enforceParkGate = true,
            initialState = LiveGeoState(location = LocationState.Fallback(39.7392, -104.9903)),
        )
        val surface = Surface(SurfaceTexture(0))

        // Valid surface + dimensions (dpi = 0 tests displayMetrics fallback):
        // In JVM tests native MapLibre is absent; CarMapRenderer must catch LinkageError/RuntimeException,
        // clean up display state, leave arbiter inactive, and keep the renderer usable.
        renderer.onSurfaceAvailable(SurfaceContainer(surface, 1280, 720, 0))
        assertFalse(arbiter.isCarSurfaceActive.value)

        // Renderer remains operational after native load failure
        renderer.updateState(LiveGeoState(location = LocationState.Fallback(41.8781, -87.6298)))
        assertEquals(GeoPoint(41.8781, -87.6298), renderer.currentIdentifyTarget())
        assertFalse(renderer.toggleRangeRings())
        renderer.setVehicleMoving(false)
        assertTrue(renderer.playbackDecision.value.allowAnimatedRadar)

        renderer.onSurfaceDestroyed(SurfaceContainer(surface, 1280, 720, 160))
        surface.release()
        renderer.close()
    }

    @Test
    fun surfaceLifecycle_onSurfaceChangedReplacementAndDestroyedFiltering() {
        val arbiter = RenderSurfaceArbiter()
        val renderer = CarMapRenderer(
            context = RuntimeEnvironment.getApplication(),
            surfaceArbiter = arbiter,
            enforceParkGate = true,
        )
        val surfaceA = Surface(SurfaceTexture(0))
        val surfaceB = Surface(SurfaceTexture(0))

        // First surface available
        renderer.onSurfaceAvailable(SurfaceContainer(surfaceA, 800, 480, 160))

        // Second onSurfaceAvailable with existing hostSurface routes to onSurfaceChanged
        renderer.onSurfaceAvailable(SurfaceContainer(surfaceA, 1024, 600, 240))

        // Surface replacement to surfaceB
        renderer.onSurfaceChanged(SurfaceContainer(surfaceB, 1280, 720, 240))

        // onSurfaceChanged with null surface preserves current host surface and resizes
        renderer.onSurfaceChanged(SurfaceContainer(null, 1280, 720, 0))

        // Destroying stale surfaceA (not current hostSurface) must NOT trigger destroyDisplay
        arbiter.onCarSurfaceAvailable()
        renderer.onSurfaceDestroyed(SurfaceContainer(surfaceA, 800, 480, 160))
        assertTrue(
            "Destroying a non-matching surface must leave current surface arbiter state intact",
            arbiter.isCarSurfaceActive.value,
        )

        // Destroying matching surfaceB triggers destroyDisplay -> arbiter becomes inactive
        renderer.onSurfaceDestroyed(SurfaceContainer(surfaceB, 1280, 720, 240))
        assertFalse(arbiter.isCarSurfaceActive.value)

        // onSurfaceChanged with an invalid surface delegates to onSurfaceAvailable cleanup
        val invalidSurface = Surface(SurfaceTexture(0)).apply { release() }
        arbiter.onCarSurfaceAvailable()
        renderer.onSurfaceChanged(SurfaceContainer(invalidSurface, 800, 480, 160))
        assertFalse(arbiter.isCarSurfaceActive.value)

        // Destroying with null surface always triggers destroyDisplay
        arbiter.onCarSurfaceAvailable()
        renderer.onSurfaceDestroyed(SurfaceContainer(null, 0, 0, 0))
        assertFalse(arbiter.isCarSurfaceActive.value)

        surfaceA.release()
        surfaceB.release()
        renderer.close()
    }

    @Test
    fun hostLifecycleNightModePlaybackAndGestures_handleMissingMapAndClosedStateSafely() {
        val arbiter = RenderSurfaceArbiter()
        val renderer = CarMapRenderer(
            context = contextWithNightMode(isNight = false),
            surfaceArbiter = arbiter,
            enforceParkGate = true,
        )

        // Gestures before host started -> early return
        renderer.onScroll(10f, 10f)
        renderer.onScale(100f, 100f, 1.5f)
        renderer.zoomBy(1.0)
        renderer.recenter()

        // Host started: gestures with valid, boundary, and non-finite inputs
        renderer.onHostStarted()
        renderer.onScroll(Float.NaN, 10f)
        renderer.onScroll(500f, -500f)
        renderer.onScale(50f, 50f, Float.NaN)
        renderer.onScale(50f, 50f, -1f)
        renderer.onScale(-1f, -1f, 1.5f)
        renderer.onScale(100f, 100f, 2.0f)
        renderer.zoomBy(Double.NaN)
        renderer.zoomBy(1.0)
        renderer.zoomBy(-1.0)
        renderer.recenter()

        // Playback controls while moving (blocked) and while parked (allowed, no controller yet)
        renderer.togglePlayback()
        renderer.setRadarPlaybackActive(true)
        renderer.setRadarPlaybackActive(false)
        renderer.snapToLatestStaticFrame()
        renderer.setVehicleMoving(false)
        renderer.togglePlayback()
        renderer.setRadarPlaybackActive(true)
        renderer.setRadarPlaybackActive(false)

        // Night mode toggle
        renderer.applyNightMode(true)
        renderer.applyNightMode(false)

        renderer.onHostStopped()

        // Close is idempotent and guards subsequent calls
        renderer.close()
        renderer.close()
        renderer.applyNightMode(true)
        val surface = Surface(SurfaceTexture(0))
        renderer.onSurfaceAvailable(SurfaceContainer(surface, 1280, 720, 160))
        renderer.onSurfaceChanged(SurfaceContainer(surface, 1280, 720, 160))
        assertFalse(arbiter.isCarSurfaceActive.value)
        surface.release()
    }

    @Test
    fun stableAreaChanged_handlesValidClippedAndNonIntersectingRects() {
        val renderer = CarMapRenderer(
            context = RuntimeEnvironment.getApplication(),
            surfaceArbiter = RenderSurfaceArbiter(),
            enforceParkGate = true,
        )
        // Before any surface is sized
        renderer.onStableAreaChanged(Rect(40, 20, 1200, 680))

        // With a surface present (even if native display creation fails cleanly)
        val surface = Surface(SurfaceTexture(0))
        renderer.onSurfaceAvailable(SurfaceContainer(surface, 1280, 720, 160))
        renderer.onStableAreaChanged(Rect(-20, -10, 1400, 800))
        renderer.onStableAreaChanged(Rect(2000, 2000, 2400, 2400)) // non-intersecting -> setEmpty
        renderer.onStableAreaChanged(Rect())

        renderer.onSurfaceDestroyed(SurfaceContainer(surface, 1280, 720, 160))
        surface.release()
        renderer.close()
    }

    @Test
    fun stableAreaClamping_handlesOverlapZeroHeightMixedNullsAndDefensiveCopy() {
        assertEquals(
            StableInsets(0, 0, 0, 0),
            calculateStableInsets(0, 480, 10, 10, 10, 10),
        )
        assertEquals(
            StableInsets(0, 0, 0, 0),
            calculateStableInsets(1280, 0, 10, 10, 10, 10),
        )
        assertEquals(
            StableInsets(200, 150, 600, 350),
            calculateStableInsets(
                width = 800,
                height = 500,
                stableLeft = 400,
                stableTop = 250,
                stableRight = 600,
                stableBottom = 350,
            ),
        )
        assertEquals(
            StableInsets(64, 0, 96, 0),
            calculateStableInsets(
                width = 1280,
                height = 720,
                stableLeft = 64,
                stableTop = null,
                stableRight = 96,
                stableBottom = null,
            ),
        )

        val renderer = CarMapRenderer(
            context = RuntimeEnvironment.getApplication(),
            surfaceArbiter = RenderSurfaceArbiter(),
            enforceParkGate = true,
        )
        val callerRect = Rect(80, 40, 1200, 680)
        renderer.onStableAreaChanged(callerRect)
        callerRect.setEmpty()

        val surface = Surface(SurfaceTexture(0))
        renderer.onSurfaceAvailable(SurfaceContainer(surface, 1280, 720, 160))
        renderer.onSurfaceChanged(SurfaceContainer(surface, 800, 480, 240))
        renderer.onSurfaceDestroyed(SurfaceContainer(surface, 800, 480, 240))
        surface.release()
        renderer.close()
    }

    @Test
    fun thermalFpsPolicy_fullHeatingAndCoolingSequencePreservesHysteresis() {
        val statuses = listOf(
            PowerManager.THERMAL_STATUS_NONE,
            PowerManager.THERMAL_STATUS_LIGHT,
            PowerManager.THERMAL_STATUS_MODERATE,
            PowerManager.THERMAL_STATUS_SEVERE,
            PowerManager.THERMAL_STATUS_CRITICAL,
            PowerManager.THERMAL_STATUS_EMERGENCY,
            PowerManager.THERMAL_STATUS_SHUTDOWN,
            PowerManager.THERMAL_STATUS_MODERATE,
            PowerManager.THERMAL_STATUS_LIGHT,
            PowerManager.THERMAL_STATUS_NONE,
        )
        val resolved = mutableListOf<Int>()
        var currentFps = CarThermalFpsPolicy.BASE_MAX_FPS
        for (status in statuses) {
            currentFps = CarThermalFpsPolicy.resolveMaxFps(status, currentFps)
            resolved += currentFps
        }
        assertEquals(listOf(30, 30, 30, 10, 10, 10, 10, 10, 30, 30), resolved)
        assertEquals(30, CarThermalFpsPolicy.resolveMaxFps(-1, 10))
    }

    @Test
    fun nightModeAndStyleRetry_handlesCarContextThemeAndRejectsMidRetryThemeFlip() {
        val dayOwner = TestLifecycleOwner()
        val nightOwner = TestLifecycleOwner()
        val dayCarContext = TestCarContext(contextWithNightMode(isNight = false), dayOwner.lifecycle)
        val nightCarContext = TestCarContext(contextWithNightMode(isNight = true), nightOwner.lifecycle)

        val dayRenderer = CarMapRenderer(
            context = dayCarContext,
            surfaceArbiter = RenderSurfaceArbiter(),
            enforceParkGate = true,
        )
        val nightRenderer = CarMapRenderer(
            context = nightCarContext,
            surfaceArbiter = RenderSurfaceArbiter(),
            enforceParkGate = true,
        )

        dayRenderer.onHostStarted()
        dayRenderer.applyNightMode(true)
        dayRenderer.applyNightMode(false)
        nightRenderer.applyNightMode(false)
        nightRenderer.applyNightMode(true)

        // Day -> Night flip while a day style retry was pending must cancel execution
        assertFalse(
            shouldExecuteStyleRetry(
                closed = false,
                retryMapGeneration = 1,
                currentMapGeneration = 1,
                hasActiveStyle = false,
                retryRequestGeneration = 4L,
                currentRequestGeneration = 4L,
                retryIsDarkMode = false,
                appliedStyleIsDark = false,
                currentIsDarkMode = true,
            )
        )
        // Matching light-mode retry executes
        assertTrue(
            shouldExecuteStyleRetry(
                closed = false,
                retryMapGeneration = 1,
                currentMapGeneration = 1,
                hasActiveStyle = false,
                retryRequestGeneration = 4L,
                currentRequestGeneration = 4L,
                retryIsDarkMode = false,
                appliedStyleIsDark = false,
                currentIsDarkMode = false,
            )
        )

        dayRenderer.close()
        nightRenderer.close()
    }

    @Test
    fun playbackAndFrameSelection_gatesAnimationByMotionAndResetsOnSnap() {
        val playRenderer = CarMapRenderer(
            context = RuntimeEnvironment.getApplication(),
            surfaceArbiter = RenderSurfaceArbiter(),
            enforceParkGate = true,
        )
        // While moving: animation blocked, play requests snap to static
        playRenderer.setRadarPlaybackActive(true)
        playRenderer.togglePlayback()
        playRenderer.snapToLatestStaticFrame()
        assertFalse(playRenderer.playbackDecision.value.allowAnimatedRadar)
        assertFalse(playRenderer.playbackState.value.isPlaying)

        // Parked: animation permitted
        playRenderer.setVehicleMoving(false)
        assertTrue(playRenderer.playbackDecision.value.allowAnimatedRadar)
        assertEquals(CarPlaybackPolicy.STATUS_PARKED, playRenderer.playbackDecision.value.statusLabel)
        playRenderer.setRadarPlaybackActive(true)
        playRenderer.togglePlayback()
        playRenderer.setRadarPlaybackActive(false)
        playRenderer.snapToLatestStaticFrame()

        // Returning to driving re-locks static frame
        playRenderer.setVehicleMoving(true)
        assertFalse(playRenderer.playbackDecision.value.allowAnimatedRadar)
        assertEquals(CarPlaybackPolicy.STATUS_STATIC_DRIVING, playRenderer.playbackDecision.value.statusLabel)
        playRenderer.close()

        // Sideload flavor bypasses motion gate
        val sideloadRenderer = CarMapRenderer(
            context = RuntimeEnvironment.getApplication(),
            surfaceArbiter = RenderSurfaceArbiter(),
            enforceParkGate = false,
        )
        sideloadRenderer.setVehicleMoving(true)
        assertTrue(sideloadRenderer.playbackDecision.value.allowAnimatedRadar)
        assertEquals("CONTINUOUS", sideloadRenderer.playbackDecision.value.statusLabel)
        sideloadRenderer.setRadarPlaybackActive(true)
        sideloadRenderer.togglePlayback()
        sideloadRenderer.snapToLatestStaticFrame()
        sideloadRenderer.close()
    }

    @Test
    fun surfaceResizeDetachAndStateTargets_handleSameSurfaceReattachAndLocationVariants() {
        val arbiter = RenderSurfaceArbiter()
        val renderer = CarMapRenderer(
            context = RuntimeEnvironment.getApplication(),
            surfaceArbiter = arbiter,
            enforceParkGate = true,
        )

        val surfaceA = Surface(SurfaceTexture(0))
        val surfaceB = Surface(SurfaceTexture(0))

        // Negative width/height & dpi fall back safely
        renderer.onSurfaceAvailable(SurfaceContainer(surfaceA, -100, -50, -1))
        assertFalse(arbiter.isCarSurfaceActive.value)

        // Same-surface resize and null-surface dimension update with dpi=0 preserve prior state safely
        renderer.onSurfaceChanged(SurfaceContainer(surfaceA, 1024, 600, 200))
        renderer.onSurfaceChanged(SurfaceContainer(surfaceA, 1280, 720, 0))
        renderer.onSurfaceChanged(SurfaceContainer(null, 1280, 720, 0))

        // Detach surfaceA and re-attach fresh surfaceB
        renderer.onSurfaceDestroyed(SurfaceContainer(surfaceA, 1280, 720, 200))
        assertFalse(arbiter.isCarSurfaceActive.value)
        renderer.onSurfaceAvailable(SurfaceContainer(surfaceB, 1920, 1080, 240))
        renderer.onSurfaceDestroyed(SurfaceContainer(surfaceB, 1920, 1080, 240))
        assertFalse(arbiter.isCarSurfaceActive.value)

        // State updates across LocationState variants update currentIdentifyTarget()
        renderer.updateState(LiveGeoState(location = LocationState.Cached(34.0522, -118.2437)))
        assertEquals(GeoPoint(34.0522, -118.2437), renderer.currentIdentifyTarget())

        renderer.updateState(
            LiveGeoState(
                location = LocationState.Stale(latitude = 47.6062, longitude = -122.3321),
                identify = IdentifyState.Idle(summary = "Stale fix"),
                fusedHeadingDegrees = Float.NaN,
            )
        )
        assertEquals(GeoPoint(47.6062, -122.3321), renderer.currentIdentifyTarget())

        renderer.updateState(
            LiveGeoState(location = LocationState.Live(latitude = 29.7604, longitude = -95.3698))
        )
        assertEquals(GeoPoint(29.7604, -95.3698), renderer.currentIdentifyTarget())

        surfaceA.release()
        surfaceB.release()
        renderer.close()
    }

    @Test
    fun teardownIdempotency_repeatedCloseAndPostCloseCallsAreSafeNoOps() {
        val arbiter = RenderSurfaceArbiter()
        val renderer = CarMapRenderer(
            context = RuntimeEnvironment.getApplication(),
            surfaceArbiter = arbiter,
            enforceParkGate = true,
            initialState = LiveGeoState(location = LocationState.Fallback(39.7392, -104.9903)),
        )

        // Stopping before start and repeated start/stop cycles must not crash
        renderer.onHostStopped()
        renderer.onHostStarted()
        renderer.onHostStarted()
        renderer.onHostStopped()
        renderer.onHostStopped()

        arbiter.onCarSurfaceAvailable()
        renderer.close()
        assertFalse(arbiter.isCarSurfaceActive.value)

        // Second close and all subsequent callbacks/controls remain safe no-ops
        renderer.close()
        val surface = Surface(SurfaceTexture(0))
        renderer.onSurfaceAvailable(SurfaceContainer(surface, 1280, 720, 160))
        renderer.onSurfaceChanged(SurfaceContainer(surface, 1280, 720, 160))
        renderer.onSurfaceDestroyed(SurfaceContainer(surface, 1280, 720, 160))
        renderer.onStableAreaChanged(Rect(20, 20, 1260, 700))
        renderer.onHostStarted()
        renderer.onHostStopped()
        renderer.applyNightMode(true)
        renderer.updateState(LiveGeoState(location = LocationState.Fallback(40.0, -105.0)))
        renderer.setVehicleMoving(false)
        renderer.togglePlayback()
        renderer.setRadarPlaybackActive(true)
        renderer.snapToLatestStaticFrame()
        renderer.toggleRangeRings()
        renderer.recenter()
        renderer.zoomBy(1.0)
        renderer.onScroll(5f, 5f)
        renderer.onScale(100f, 100f, 1.5f)
        assertEquals(GeoPoint(40.0, -105.0), renderer.currentIdentifyTarget())
        assertFalse(arbiter.isCarSurfaceActive.value)

        surface.release()
    }

    @Test
    fun ensureDisplay_runtimeExceptionDuringDisplayContextCleansUpDisplayAndArbiter() {
        var displayContextAttempts = 0
        val failingDisplayContext = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun createDisplayContext(display: Display): Context {
                displayContextAttempts++
                throw IllegalStateException("Simulated display context failure")
            }
        }
        val arbiter = RenderSurfaceArbiter()
        val renderer = CarMapRenderer(
            context = failingDisplayContext,
            surfaceArbiter = arbiter,
            enforceParkGate = true,
            initialState = LiveGeoState(location = LocationState.Fallback(39.7392, -104.9903)),
        )
        val surface = Surface(SurfaceTexture(0))

        // RuntimeException after VirtualDisplay creation must trigger destroyDisplay() and clear arbiter
        arbiter.onCarSurfaceAvailable()
        renderer.onSurfaceAvailable(SurfaceContainer(surface, 1280, 720, 160))
        assertEquals(1, displayContextAttempts)
        assertFalse(arbiter.isCarSurfaceActive.value)

        // Renderer remains usable and a subsequent surface change retries cleanly
        renderer.updateState(LiveGeoState(location = LocationState.Fallback(42.3601, -71.0589)))
        assertEquals(GeoPoint(42.3601, -71.0589), renderer.currentIdentifyTarget())
        assertFalse(renderer.toggleRangeRings())
        renderer.setVehicleMoving(false)
        assertTrue(renderer.playbackDecision.value.allowAnimatedRadar)

        arbiter.onCarSurfaceAvailable()
        renderer.onSurfaceChanged(SurfaceContainer(surface, 1024, 600, 240))
        assertEquals(2, displayContextAttempts)
        assertFalse(arbiter.isCarSurfaceActive.value)

        surface.release()
        renderer.close()
    }

    @Test
    fun surfaceChangedWithoutHostSurface_preservesDimensionsDpiAndExecutesApplyStableArea() {
        val arbiter = RenderSurfaceArbiter()
        val renderer = CarMapRenderer(
            context = RuntimeEnvironment.getApplication(),
            surfaceArbiter = arbiter,
            enforceParkGate = true,
        )

        // onSurfaceChanged with null surface while hostSurface == null keeps dimensions/dpi
        // because ensureDisplay() returns early before destroyDisplay(), allowing applyStableArea() to run
        renderer.onSurfaceChanged(SurfaceContainer(null, 1280, 720, 160))
        assertFalse(arbiter.isCarSurfaceActive.value)

        // Intersecting and non-intersecting stable areas execute against active 1280x720 bounds
        renderer.onStableAreaChanged(Rect(40, 20, 1200, 680))
        renderer.onStableAreaChanged(Rect(2000, 2000, 2400, 2400))

        // Subsequent onSurfaceChanged with dpi=0 preserves prior surfaceDpi=160
        renderer.onSurfaceChanged(SurfaceContainer(null, 800, 480, 0))
        assertFalse(arbiter.isCarSurfaceActive.value)

        // Destroying a non-null surface when hostSurface == null must NOT invoke destroyDisplay()
        val unrelatedSurface = Surface(SurfaceTexture(0))
        arbiter.onCarSurfaceAvailable()
        renderer.onSurfaceDestroyed(SurfaceContainer(unrelatedSurface, 800, 480, 160))
        assertTrue(arbiter.isCarSurfaceActive.value)

        // Destroying with null surface triggers destroyDisplay()
        renderer.onSurfaceDestroyed(SurfaceContainer(null, 0, 0, 0))
        assertFalse(arbiter.isCarSurfaceActive.value)

        unrelatedSurface.release()
        renderer.close()
    }

    @Test
    fun defaultConstructorAndNullSurfaceReset_clearsHostSurfaceAndResetsDefaultArbiter() {
        val renderer = CarMapRenderer(context = RuntimeEnvironment.getApplication())
        val surfaceA = Surface(SurfaceTexture(0))
        try {
            assertEquals(
                CarPlaybackPolicy.evaluate(null, null, enforceParkGate = BuildConfig.ENFORCE_CAR_PARK_GATE),
                renderer.playbackDecision.value,
            )
            val defaultState = LiveGeoState()
            assertEquals(
                GeoPoint(defaultState.latitude, defaultState.longitude),
                renderer.currentIdentifyTarget(),
            )

            // Infinite zoomBy deltas are ignored without crashing once host is active
            renderer.onHostStarted()
            renderer.zoomBy(Double.POSITIVE_INFINITY)
            renderer.zoomBy(Double.NEGATIVE_INFINITY)

            // Establish hostSurface = surfaceA, then clear it via onSurfaceAvailable(null)
            renderer.onSurfaceAvailable(SurfaceContainer(surfaceA, 800, 480, 160))
            RenderSurfaceArbiter.Default.onCarSurfaceAvailable()
            renderer.onSurfaceAvailable(SurfaceContainer(null, 800, 480, 160))
            assertFalse(RenderSurfaceArbiter.Default.isCarSurfaceActive.value)

            // Because hostSurface was cleared to null, destroying surfaceA is now a no-op
            RenderSurfaceArbiter.Default.onCarSurfaceAvailable()
            renderer.onSurfaceDestroyed(SurfaceContainer(surfaceA, 800, 480, 160))
            assertTrue(RenderSurfaceArbiter.Default.isCarSurfaceActive.value)
        } finally {
            surfaceA.release()
            renderer.close()
            assertFalse(RenderSurfaceArbiter.Default.isCarSurfaceActive.value)
        }
    }
}
