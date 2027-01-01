package com.geoauto.app.car

import androidx.car.app.CarContext
import androidx.car.app.hardware.CarHardwareManager
import androidx.car.app.hardware.common.CarValue
import androidx.car.app.hardware.common.OnCarDataAvailableListener
import androidx.car.app.hardware.info.Speed
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.geoauto.app.BuildConfig
import timber.log.Timber

/**
 * Observes Android Auto vehicle speed to enforce Google Play's park-only radar animation rule.
 *
 * - In `play` builds (`BuildConfig.ENFORCE_CAR_PARK_GATE == true`), any speed >= 0.5 m/s
 *   (or unavailable speed telemetry) reports `isMoving = true`, locking out looping animation.
 * - In `sideload` builds (`BuildConfig.ENFORCE_CAR_PARK_GATE == false`), the gate is bypassed
 *   and `isMoving = false` is reported immediately so continuous radar playback stays enabled.
 */
class CarMotionPlaybackGate(
    private val carContext: CarContext,
    private val enforceParkGate: Boolean = BuildConfig.ENFORCE_CAR_PARK_GATE,
    private val onMotionChanged: (isMoving: Boolean) -> Unit,
) : DefaultLifecycleObserver {

    private var listenerRegistered = false

    private val speedListener = OnCarDataAvailableListener<Speed> { speed ->
        if (!listenerRegistered) return@OnCarDataAvailableListener
        val speedMps = extractSpeedMps(speed)
        onMotionChanged(evaluateIsMoving(speedMps, enforceParkGate))
    }

    override fun onStart(owner: LifecycleOwner) {
        if (!enforceParkGate) {
            onMotionChanged(false)
            return
        }
        if (listenerRegistered) return
        // Never reuse a parked reading from the previous host session.
        onMotionChanged(true)
        val apiLevel = runCatching { carContext.carAppApiLevel }.getOrDefault(1)
        if (apiLevel < 3) {
            onMotionChanged(true)
            return
        }
        try {
            val carInfo = carContext.getCarService(CarHardwareManager::class.java).carInfo
            listenerRegistered = true
            carInfo.addSpeedListener(ContextCompat.getMainExecutor(carContext), speedListener)
        } catch (error: SecurityException) {
            listenerRegistered = false
            Timber.tag(TAG).w(error, "Car speed telemetry permission unavailable; failing safe to parked gate.")
            onMotionChanged(true)
        } catch (error: RuntimeException) {
            listenerRegistered = false
            Timber.tag(TAG).w(error, "CarHardwareManager speed telemetry unavailable; failing safe to parked gate.")
            onMotionChanged(true)
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        if (!enforceParkGate || !listenerRegistered) return
        listenerRegistered = false
        try {
            val carInfo = carContext.getCarService(CarHardwareManager::class.java).carInfo
            carInfo.removeSpeedListener(speedListener)
        } catch (_: RuntimeException) {
        }
    }

    companion object {
        private const val TAG = "CarMotionPlaybackGate"
        const val MOVING_THRESHOLD_MPS = 0.5f

        internal fun extractSpeedMps(speed: Speed): Float? {
            val raw = speed.rawSpeedMetersPerSecond
            val display = speed.displaySpeedMetersPerSecond
            return when {
                raw.status == CarValue.STATUS_SUCCESS && raw.value != null -> raw.value
                display.status == CarValue.STATUS_SUCCESS && display.value != null -> display.value
                else -> null
            }
        }

        /**
         * Pure evaluation helper for unit testing.
         * Fail-safe in Play builds: if speed is null (telemetry unavailable), treat as moving.
         */
        fun evaluateIsMoving(speedMps: Float?, enforceParkGate: Boolean): Boolean {
            if (!enforceParkGate) return false
            return speedMps == null ||
                !speedMps.isFinite() ||
                speedMps < 0f ||
                speedMps >= MOVING_THRESHOLD_MPS
        }
    }
}
