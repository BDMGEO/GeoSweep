package com.geoauto.app.car

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import androidx.car.app.CarContext
import androidx.car.app.HandshakeInfo
import androidx.car.app.HostDispatcher
import androidx.car.app.HostInfo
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
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class CarMotionAndHostBehaviorTest {

    private class TestLifecycleOwner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle
            get() = registry
    }

    private class FakeCarInfo(
        private val throwOnAdd: RuntimeException? = null,
        private val throwOnRemove: RuntimeException? = null,
    ) : CarInfo {
        val registeredListeners = mutableListOf<OnCarDataAvailableListener<Speed>>()
        var addCalls = 0
        var removeCalls = 0

        fun emitSpeed(speed: Speed) {
            registeredListeners.toList().forEach { it.onCarDataAvailable(speed) }
        }

        override fun addSpeedListener(
            executor: Executor,
            listener: OnCarDataAvailableListener<Speed>,
        ) {
            addCalls++
            throwOnAdd?.let { throw it }
            registeredListeners += listener
        }

        override fun removeSpeedListener(listener: OnCarDataAvailableListener<Speed>) {
            removeCalls++
            registeredListeners.remove(listener)
            throwOnRemove?.let { throw it }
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
        private val carHardwareManager: CarHardwareManager,
        apiLevel: Int? = 7,
    ) : CarContext(lifecycle, HostDispatcher()) {
        var hardwareServiceRequests = 0

        init {
            attachBaseContext(base)
            if (apiLevel != null) {
                updateHandshakeInfo(HandshakeInfo("com.google.android.projection.gearhead", apiLevel))
            }
        }

        @Suppress("UNCHECKED_CAST")
        override fun <T : Any> getCarService(serviceClass: Class<T>): T {
            if (serviceClass == CarHardwareManager::class.java) {
                hardwareServiceRequests++
                return carHardwareManager as T
            }
            return super.getCarService(serviceClass)
        }
    }

    private fun speedOf(
        rawMps: Float? = null,
        rawStatus: Int = if (rawMps != null) CarValue.STATUS_SUCCESS else CarValue.STATUS_UNAVAILABLE,
        displayMps: Float? = null,
        displayStatus: Int = if (displayMps != null) CarValue.STATUS_SUCCESS else CarValue.STATUS_UNAVAILABLE,
    ): Speed = Speed.Builder()
        .setRawSpeedMetersPerSecond(CarValue(rawMps, 1_000L, rawStatus))
        .setDisplaySpeedMetersPerSecond(CarValue(displayMps, 1_000L, displayStatus))
        .build()

    // --- CarMotionPlaybackGate tests ---

    @Test
    fun extractSpeedMps_prefersRawSpeedFallsBackToDisplayAndReturnsNullWhenUnavailable() {
        val both = speedOf(rawMps = 0.25f, displayMps = 1.5f)
        assertEquals(0.25f, CarMotionPlaybackGate.extractSpeedMps(both))

        val displayFallback = speedOf(rawMps = null, rawStatus = CarValue.STATUS_UNAVAILABLE, displayMps = 0.4f)
        assertEquals(0.4f, CarMotionPlaybackGate.extractSpeedMps(displayFallback))

        val rawNullValueWithSuccess = speedOf(
            rawMps = null,
            rawStatus = CarValue.STATUS_SUCCESS,
            displayMps = 0.8f,
            displayStatus = CarValue.STATUS_SUCCESS,
        )
        assertEquals(0.8f, CarMotionPlaybackGate.extractSpeedMps(rawNullValueWithSuccess))

        val neitherAvailable = speedOf(
            rawMps = null,
            rawStatus = CarValue.STATUS_UNKNOWN,
            displayMps = null,
            displayStatus = CarValue.STATUS_UNIMPLEMENTED,
        )
        assertNull(CarMotionPlaybackGate.extractSpeedMps(neitherAvailable))
    }

    @Test
    fun evaluateIsMoving_boundaryThresholdsAndNonFiniteOrNegativeValues() {
        // Play flavor (enforceParkGate = true)
        assertFalse(CarMotionPlaybackGate.evaluateIsMoving(0.0f, enforceParkGate = true))
        assertFalse(CarMotionPlaybackGate.evaluateIsMoving(0.499f, enforceParkGate = true))
        assertTrue(CarMotionPlaybackGate.evaluateIsMoving(CarMotionPlaybackGate.MOVING_THRESHOLD_MPS, enforceParkGate = true))
        assertTrue(CarMotionPlaybackGate.evaluateIsMoving(0.501f, enforceParkGate = true))
        assertTrue(CarMotionPlaybackGate.evaluateIsMoving(-0.01f, enforceParkGate = true))
        assertTrue(CarMotionPlaybackGate.evaluateIsMoving(Float.NaN, enforceParkGate = true))
        assertTrue(CarMotionPlaybackGate.evaluateIsMoving(Float.POSITIVE_INFINITY, enforceParkGate = true))
        assertTrue(CarMotionPlaybackGate.evaluateIsMoving(Float.NEGATIVE_INFINITY, enforceParkGate = true))
        assertTrue(CarMotionPlaybackGate.evaluateIsMoving(null, enforceParkGate = true))

        // Sideload flavor (enforceParkGate = false)
        assertFalse(CarMotionPlaybackGate.evaluateIsMoving(-1f, enforceParkGate = false))
        assertFalse(CarMotionPlaybackGate.evaluateIsMoving(Float.NaN, enforceParkGate = false))
        assertFalse(CarMotionPlaybackGate.evaluateIsMoving(Float.POSITIVE_INFINITY, enforceParkGate = false))
        assertFalse(CarMotionPlaybackGate.evaluateIsMoving(null, enforceParkGate = false))
        assertFalse(CarMotionPlaybackGate.evaluateIsMoving(40f, enforceParkGate = false))
    }

    @Test
    fun sideloadGate_onStartEmitsNotMovingWithoutTouchingCarHardware() {
        val owner = TestLifecycleOwner()
        val fakeCarInfo = FakeCarInfo()
        val carContext = FakeCarContext(
            base = RuntimeEnvironment.getApplication(),
            lifecycle = owner.lifecycle,
            carHardwareManager = object : CarHardwareManager {
                override fun getCarInfo(): CarInfo = fakeCarInfo
            },
            apiLevel = 7,
        )
        val emissions = mutableListOf<Boolean>()
        val gate = CarMotionPlaybackGate(
            carContext = carContext,
            enforceParkGate = false,
            onMotionChanged = { emissions += it },
        )

        gate.onStart(owner)
        gate.onStop(owner)

        assertEquals(listOf(false), emissions)
        assertEquals(0, carContext.hardwareServiceRequests)
        assertEquals(0, fakeCarInfo.addCalls)
        assertEquals(0, fakeCarInfo.removeCalls)
    }

    @Test
    fun playGate_apiLevelBelow3FailsSafeToMovingWithoutRegisteringListener() {
        val owner = TestLifecycleOwner()
        val fakeCarInfo = FakeCarInfo()
        val carContext = FakeCarContext(
            base = RuntimeEnvironment.getApplication(),
            lifecycle = owner.lifecycle,
            carHardwareManager = object : CarHardwareManager {
                override fun getCarInfo(): CarInfo = fakeCarInfo
            },
            apiLevel = 2,
        )
        val emissions = mutableListOf<Boolean>()
        val gate = CarMotionPlaybackGate(
            carContext = carContext,
            enforceParkGate = true,
            onMotionChanged = { emissions += it },
        )

        gate.onStart(owner)
        gate.onStop(owner)

        assertTrue(emissions.isNotEmpty())
        assertTrue(emissions.all { it })
        assertEquals(0, fakeCarInfo.addCalls)
        assertEquals(0, fakeCarInfo.removeCalls)
    }

    @Test
    fun playGate_fullLifecycleSpeedTransitionsAndPostStopIsolation() {
        val owner = TestLifecycleOwner()
        val fakeCarInfo = FakeCarInfo()
        val carContext = FakeCarContext(
            base = RuntimeEnvironment.getApplication(),
            lifecycle = owner.lifecycle,
            carHardwareManager = object : CarHardwareManager {
                override fun getCarInfo(): CarInfo = fakeCarInfo
            },
            apiLevel = 7,
        )
        val emissions = mutableListOf<Boolean>()
        val gate = CarMotionPlaybackGate(
            carContext = carContext,
            enforceParkGate = true,
            onMotionChanged = { emissions += it },
        )

        gate.onStart(owner)
        // Initial fail-safe emission before speed reading arrives
        assertEquals(listOf(true), emissions)
        assertEquals(1, fakeCarInfo.addCalls)
        val capturedListener = fakeCarInfo.registeredListeners.single()

        // Parked reading (0.0 m/s) -> not moving
        fakeCarInfo.emitSpeed(speedOf(rawMps = 0.0f))
        assertEquals(false, emissions.last())

        // Below threshold (0.49 m/s) -> still parked
        fakeCarInfo.emitSpeed(speedOf(rawMps = 0.49f))
        assertEquals(false, emissions.last())

        // At threshold (0.5 m/s) -> moving (locks radar animation)
        fakeCarInfo.emitSpeed(speedOf(rawMps = 0.5f))
        assertEquals(true, emissions.last())

        // Display-speed fallback while raw unavailable -> parked
        fakeCarInfo.emitSpeed(speedOf(rawMps = null, displayMps = 0.2f))
        assertEquals(false, emissions.last())

        // Unavailable telemetry -> fail-safe moving
        fakeCarInfo.emitSpeed(speedOf(rawMps = null, displayMps = null))
        assertEquals(true, emissions.last())

        // Stop removes listener and suppresses any late callback delivered to stale listener
        gate.onStop(owner)
        assertEquals(1, fakeCarInfo.removeCalls)
        assertTrue(fakeCarInfo.registeredListeners.isEmpty())

        val countAfterStop = emissions.size
        capturedListener.onCarDataAvailable(speedOf(rawMps = 0.0f))
        assertEquals(countAfterStop, emissions.size)

        // Second onStop is a safe no-op
        gate.onStop(owner)
        assertEquals(1, fakeCarInfo.removeCalls)
    }

    @Test
    fun playGate_duplicateOnStartDoesNotDoubleRegisterAndRestartFailsSafe() {
        val owner = TestLifecycleOwner()
        val fakeCarInfo = FakeCarInfo()
        val carContext = FakeCarContext(
            base = RuntimeEnvironment.getApplication(),
            lifecycle = owner.lifecycle,
            carHardwareManager = object : CarHardwareManager {
                override fun getCarInfo(): CarInfo = fakeCarInfo
            },
            apiLevel = 7,
        )
        val emissions = mutableListOf<Boolean>()
        val gate = CarMotionPlaybackGate(
            carContext = carContext,
            enforceParkGate = true,
            onMotionChanged = { emissions += it },
        )

        gate.onStart(owner)
        gate.onStart(owner) // Idempotent while already registered
        assertEquals(1, fakeCarInfo.addCalls)

        // Transition to parked
        fakeCarInfo.emitSpeed(speedOf(rawMps = 0.0f))
        assertEquals(false, emissions.last())

        // Stop and restart -> must NOT reuse previous parked reading
        gate.onStop(owner)
        gate.onStart(owner)
        assertEquals(true, emissions.last())
        assertEquals(2, fakeCarInfo.addCalls)
    }

    @Test
    fun playGate_securityExceptionOnRegisterFailsSafeToMoving() {
        val owner = TestLifecycleOwner()
        val fakeCarInfo = FakeCarInfo(throwOnAdd = SecurityException("Missing CAR_SPEED"))
        val carContext = FakeCarContext(
            base = RuntimeEnvironment.getApplication(),
            lifecycle = owner.lifecycle,
            carHardwareManager = object : CarHardwareManager {
                override fun getCarInfo(): CarInfo = fakeCarInfo
            },
            apiLevel = 7,
        )
        val emissions = mutableListOf<Boolean>()
        val gate = CarMotionPlaybackGate(
            carContext = carContext,
            enforceParkGate = true,
            onMotionChanged = { emissions += it },
        )

        gate.onStart(owner)
        gate.onStop(owner)

        assertTrue(emissions.isNotEmpty())
        assertTrue(emissions.all { it })
        assertEquals(1, fakeCarInfo.addCalls)
        assertEquals(0, fakeCarInfo.removeCalls)
    }

    @Test
    fun playGate_runtimeExceptionOnRegisterAndUnregisterAreHandledGracefully() {
        val owner = TestLifecycleOwner()

        // Failure on addSpeedListener
        val failOnAdd = FakeCarInfo(throwOnAdd = IllegalStateException("Host hardware service unavailable"))
        val ctxAdd = FakeCarContext(
            base = RuntimeEnvironment.getApplication(),
            lifecycle = owner.lifecycle,
            carHardwareManager = object : CarHardwareManager {
                override fun getCarInfo(): CarInfo = failOnAdd
            },
            apiLevel = 7,
        )
        val addEmissions = mutableListOf<Boolean>()
        val gateAdd = CarMotionPlaybackGate(ctxAdd, enforceParkGate = true) { addEmissions += it }
        gateAdd.onStart(owner)
        gateAdd.onStop(owner)
        assertTrue(addEmissions.all { it })
        assertEquals(0, failOnAdd.removeCalls)

        // Failure on removeSpeedListener during onStop
        val failOnRemove = FakeCarInfo(throwOnRemove = IllegalStateException("Binder died"))
        val ctxRemove = FakeCarContext(
            base = RuntimeEnvironment.getApplication(),
            lifecycle = owner.lifecycle,
            carHardwareManager = object : CarHardwareManager {
                override fun getCarInfo(): CarInfo = failOnRemove
            },
            apiLevel = 7,
        )
        val gateRemove = CarMotionPlaybackGate(ctxRemove, enforceParkGate = true) {}
        gateRemove.onStart(owner)
        gateRemove.onStop(owner)
        assertEquals(1, failOnRemove.removeCalls)
    }

    @Test
    fun extractSpeedMps_ignoresNonSuccessValuesAndNullDisplaySuccess() {
        val rawNonSuccessFallsBackToDisplay = speedOf(
            rawMps = 0.1f,
            rawStatus = CarValue.STATUS_UNAVAILABLE,
            displayMps = 0.45f,
            displayStatus = CarValue.STATUS_SUCCESS,
        )
        assertEquals(0.45f, CarMotionPlaybackGate.extractSpeedMps(rawNonSuccessFallsBackToDisplay))

        val displayNullWithSuccess = speedOf(
            rawMps = 0.1f,
            rawStatus = CarValue.STATUS_UNKNOWN,
            displayMps = null,
            displayStatus = CarValue.STATUS_SUCCESS,
        )
        assertNull(CarMotionPlaybackGate.extractSpeedMps(displayNullWithSuccess))

        val displayNonSuccessWithValue = speedOf(
            rawMps = null,
            rawStatus = CarValue.STATUS_UNAVAILABLE,
            displayMps = 0.2f,
            displayStatus = CarValue.STATUS_UNAVAILABLE,
        )
        assertNull(CarMotionPlaybackGate.extractSpeedMps(displayNonSuccessWithValue))
    }

    @Test
    fun playGate_unsetHandshakeDefaultsApiLevelFailSafeAndApi3RegistersListener() {
        val owner = TestLifecycleOwner()
        val unsetCarInfo = FakeCarInfo()
        val unsetCtx = FakeCarContext(
            base = RuntimeEnvironment.getApplication(),
            lifecycle = owner.lifecycle,
            carHardwareManager = object : CarHardwareManager {
                override fun getCarInfo(): CarInfo = unsetCarInfo
            },
            apiLevel = null,
        )
        val unsetEmissions = mutableListOf<Boolean>()
        val unsetGate = CarMotionPlaybackGate(unsetCtx, enforceParkGate = true) { unsetEmissions += it }

        unsetGate.onStart(owner)
        unsetGate.onStop(owner)

        assertTrue(unsetEmissions.isNotEmpty())
        assertTrue(unsetEmissions.all { it })
        assertEquals(0, unsetCtx.hardwareServiceRequests)
        assertEquals(0, unsetCarInfo.addCalls)

        val api3CarInfo = FakeCarInfo()
        val api3Ctx = FakeCarContext(
            base = RuntimeEnvironment.getApplication(),
            lifecycle = owner.lifecycle,
            carHardwareManager = object : CarHardwareManager {
                override fun getCarInfo(): CarInfo = api3CarInfo
            },
            apiLevel = 3,
        )
        val api3Emissions = mutableListOf<Boolean>()
        val api3Gate = CarMotionPlaybackGate(api3Ctx, enforceParkGate = true) { api3Emissions += it }

        api3Gate.onStart(owner)
        assertEquals(1, api3CarInfo.addCalls)
        api3CarInfo.emitSpeed(speedOf(rawMps = 0.0f))
        assertEquals(listOf(true, false), api3Emissions)
        api3Gate.onStop(owner)
        assertEquals(1, api3CarInfo.removeCalls)
    }

    // --- CarHostValidators tests ---

    @Test
    fun create_allowAllTrueReturnsAllowAllValidatorAcceptingAnyHost() {
        val app = RuntimeEnvironment.getApplication()
        val validator = CarHostValidators.create(app, allowAll = true)

        assertSame(HostValidator.ALLOW_ALL_HOSTS_VALIDATOR, validator)
        assertTrue(validator.isValidHost(HostInfo("com.example.dhu.emulator", 1234)))
    }

    @Test
    fun create_allowAllFalseBuildsAllowlistValidatorRejectingUntrustedHost() {
        val app = RuntimeEnvironment.getApplication()
        val validator = CarHostValidators.create(app, allowAll = false)

        assertNotSame(HostValidator.ALLOW_ALL_HOSTS_VALIDATOR, validator)
        assertTrue(
            "Release host allowlist should contain trusted Android Auto host entries",
            validator.allowedHosts.isNotEmpty(),
        )
        assertFalse(validator.isValidHost(HostInfo("com.untrusted.spoofed.host", 99999)))
    }

    @Test
    fun create_oneArgDefaultsToAllowlistWhenApplicationIsNotProvider() {
        val app = RuntimeEnvironment.getApplication()
        val validator = CarHostValidators.create(app)

        assertNotSame(HostValidator.ALLOW_ALL_HOSTS_VALIDATOR, validator)
        assertTrue(validator.allowedHosts.isNotEmpty())
        assertFalse(validator.isValidHost(HostInfo("com.untrusted.spoofed.host", 99999)))
    }

    @Test
    fun create_oneArgRespectsCarHostValidationProviderTrueAndFalse() {
        val baseApp = RuntimeEnvironment.getApplication()

        class ProviderContext(
            base: Context,
            override val allowAllCarHosts: Boolean,
        ) : ContextWrapper(base), CarHostValidationProvider {
            override fun getApplicationContext(): Context = this
        }

        val allowAllCtx = ProviderContext(baseApp, allowAllCarHosts = true)
        assertSame(HostValidator.ALLOW_ALL_HOSTS_VALIDATOR, CarHostValidators.create(allowAllCtx))

        val strictCtx = ProviderContext(baseApp, allowAllCarHosts = false)
        val strictValidator = CarHostValidators.create(strictCtx)
        assertNotSame(HostValidator.ALLOW_ALL_HOSTS_VALIDATOR, strictValidator)
        assertTrue(strictValidator.allowedHosts.isNotEmpty())
    }

    @Test
    fun shouldAllowAllCarHosts_checksDebuggableFlagBit() {
        assertFalse(CarHostValidators.shouldAllowAllCarHosts(0))
        assertFalse(CarHostValidators.shouldAllowAllCarHosts(ApplicationInfo.FLAG_SYSTEM))
        assertTrue(CarHostValidators.shouldAllowAllCarHosts(ApplicationInfo.FLAG_DEBUGGABLE))
        assertTrue(
            CarHostValidators.shouldAllowAllCarHosts(
                ApplicationInfo.FLAG_DEBUGGABLE or ApplicationInfo.FLAG_SYSTEM
            )
        )
    }

    @Test
    fun create_oneArgInspectsApplicationContextRatherThanWrapperContext() {
        val baseApp = RuntimeEnvironment.getApplication()

        val appProvider = object : ContextWrapper(baseApp), CarHostValidationProvider {
            override val allowAllCarHosts: Boolean = true
            override fun getApplicationContext(): Context = this
        }
        val plainWrapper = ContextWrapper(appProvider)
        assertSame(HostValidator.ALLOW_ALL_HOSTS_VALIDATOR, CarHostValidators.create(plainWrapper))

        val wrapperOnlyProvider = object : ContextWrapper(baseApp), CarHostValidationProvider {
            override val allowAllCarHosts: Boolean = true
        }
        val strictValidator = CarHostValidators.create(wrapperOnlyProvider)
        assertNotSame(HostValidator.ALLOW_ALL_HOSTS_VALIDATOR, strictValidator)
        assertFalse(strictValidator.isValidHost(HostInfo("com.untrusted.spoofed.host", 99999)))
    }
}
