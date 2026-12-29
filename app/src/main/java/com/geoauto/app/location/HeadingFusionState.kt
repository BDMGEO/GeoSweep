package com.geoauto.app.location

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

/** Android-independent state and transitions used by [HeadingSensorFusion]. */
internal class HeadingFusionState {
    private val lock = Any()
    private val _heading = MutableStateFlow(HeadingReading())
    val heading: StateFlow<HeadingReading> = _heading.asStateFlow()

    private enum class MotionMode { STATIONARY, DRIVING }

    private var lastGpsCourseTimeMs: Long = 0L
    private var lastGpsCourseDegrees: Float? = null
    private var motionMode: MotionMode = MotionMode.STATIONARY
    private var smoothedHeading: Float? = null
    private var lastEmitted: HeadingReading? = null
    private var compassAccuracyReliable: Boolean = false

    fun setMode(mode: HeadingMode) {
        synchronized(lock) {
            if (mode == HeadingMode.GPS_ONLY) {
                lastGpsCourseDegrees?.let { emitGpsCourse(it) }
            }
        }
    }

    fun onLocationUpdate(
        hasBearing: Boolean,
        hasSpeed: Boolean,
        speedMetersPerSecond: Float,
        bearingDegrees: Float,
        mode: HeadingMode,
        nowMs: Long
    ) {
        synchronized(lock) {
            val safeSpeed = if (hasSpeed && speedMetersPerSecond.isFinite() && speedMetersPerSecond >= 0f) {
                speedMetersPerSecond
            } else {
                0f
            }
            val wasDriving = motionMode == MotionMode.DRIVING
            motionMode = when {
                !hasSpeed -> MotionMode.STATIONARY
                wasDriving && safeSpeed > EXIT_DRIVING_SPEED_MPS -> MotionMode.DRIVING
                !wasDriving && safeSpeed >= ENTER_DRIVING_SPEED_MPS -> MotionMode.DRIVING
                else -> MotionMode.STATIONARY
            }
            if (wasDriving && motionMode == MotionMode.STATIONARY && mode == HeadingMode.AUTO) {
                lastGpsCourseTimeMs = 0L
            }

            if (hasBearing && bearingDegrees.isFinite() && motionMode == MotionMode.DRIVING) {
                lastGpsCourseTimeMs = nowMs
                lastGpsCourseDegrees = bearingDegrees
                if (mode != HeadingMode.COMPASS_ONLY) {
                    val alpha = if (mode == HeadingMode.AUTO) GPS_AUTO_SMOOTHING_ALPHA else SMOOTHING_ALPHA
                    emitSmoothed(bearingDegrees, "GPS_COURSE", alpha)
                }
            } else if (mode == HeadingMode.GPS_ONLY && hasBearing && bearingDegrees.isFinite()) {
                lastGpsCourseDegrees = bearingDegrees
                lastGpsCourseTimeMs = nowMs
                emitGpsCourse(bearingDegrees)
            }
        }
    }

    fun shouldProcessCompass(mode: HeadingMode, nowMs: Long): Boolean =
        synchronized(lock) {
            mode != HeadingMode.GPS_ONLY &&
                !(mode == HeadingMode.AUTO && isGpsCourseFresh(nowMs))
        }

    fun onCompassHeading(degrees: Float) {
        synchronized(lock) {
            emitSmoothed(degrees, "COMPASS")
        }
    }

    fun onCompassAccuracyChanged(isReliable: Boolean) {
        synchronized(lock) {
            compassAccuracyReliable = isReliable
            _heading.value = _heading.value.copy(isCompassAccuracyReliable = isReliable)
        }
    }

    private fun isGpsCourseFresh(nowMs: Long): Boolean =
        lastGpsCourseTimeMs != 0L &&
            nowMs >= lastGpsCourseTimeMs &&
            nowMs - lastGpsCourseTimeMs < GPS_COURSE_FRESHNESS_MS

    private fun emitGpsCourse(degrees: Float) {
        emitSmoothed(degrees, "GPS_COURSE", SMOOTHING_ALPHA)
    }

    private fun emitSmoothed(targetDegrees: Float, source: String, alpha: Float = SMOOTHING_ALPHA) {
        if (!targetDegrees.isFinite()) return
        val normalizedTarget = (targetDegrees % 360f + 360f) % 360f
        val nextHeading = smoothedHeading?.let { current ->
            lerpAngleDegrees(current, normalizedTarget, alpha)
        } ?: normalizedTarget
        smoothedHeading = nextHeading
        val previous = lastEmitted
        if (previous != null &&
            previous.source == source &&
            previous.isCompassAccuracyReliable == compassAccuracyReliable &&
            abs((nextHeading - previous.trueHeadingDegrees + 540f) % 360f - 180f) < MIN_EMIT_DELTA_DEGREES
        ) {
            // Avoid flooding the UI/map with sub-degree updates from a 60 Hz sensor.
            return
        }
        val reading = HeadingReading(
            trueHeadingDegrees = nextHeading,
            source = source,
            isCompassAccuracyReliable = compassAccuracyReliable
        )
        lastEmitted = reading
        _heading.value = reading
    }

    private fun lerpAngleDegrees(current: Float, target: Float, alpha: Float): Float {
        val delta = (target - current + 540f) % 360f - 180f
        if (abs(delta) < 0.4f) return current
        return (current + delta * alpha + 360f) % 360f
    }

    private companion object {
        const val ENTER_DRIVING_SPEED_MPS = 2.2f
        const val EXIT_DRIVING_SPEED_MPS = 1.2f
        const val GPS_COURSE_FRESHNESS_MS = 3_000L
        const val SMOOTHING_ALPHA = 0.25f
        const val GPS_AUTO_SMOOTHING_ALPHA = 0.78f
        const val MIN_EMIT_DELTA_DEGREES = 1.0f
    }
}
