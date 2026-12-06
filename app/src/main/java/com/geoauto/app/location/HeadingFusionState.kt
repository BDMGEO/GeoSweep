package com.geoauto.app.location

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

/** Android-independent state and transitions used by [HeadingSensorFusion]. */
internal class HeadingFusionState {
    private val _heading = MutableStateFlow(HeadingReading())
    val heading: StateFlow<HeadingReading> = _heading.asStateFlow()

    private var lastGpsCourseTimeMs: Long = 0L
    private var lastGpsCourseDegrees: Float? = null
    private var smoothedHeading: Float = 0f
    private var hasInitialHeading: Boolean = false
    private var compassAccuracyReliable: Boolean = false

    fun setMode(mode: HeadingMode) {
        if (mode == HeadingMode.GPS_ONLY) {
            lastGpsCourseDegrees?.let { emitGpsCourse(it) }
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
        if (hasBearing && hasSpeed && speedMetersPerSecond >= DRIVING_SPEED_THRESHOLD_MPS) {
            lastGpsCourseTimeMs = nowMs
            lastGpsCourseDegrees = bearingDegrees
            if (mode != HeadingMode.COMPASS_ONLY) emitGpsCourse(bearingDegrees)
        } else if (mode == HeadingMode.GPS_ONLY && hasBearing) {
            lastGpsCourseDegrees = bearingDegrees
            lastGpsCourseTimeMs = nowMs
            emitGpsCourse(bearingDegrees)
        }
    }

    fun shouldProcessCompass(mode: HeadingMode, nowMs: Long): Boolean =
        mode != HeadingMode.GPS_ONLY &&
            !(mode == HeadingMode.AUTO && isGpsCourseFresh(nowMs))

    fun onCompassHeading(degrees: Float) {
        emitSmoothed(degrees, "COMPASS")
    }

    fun onCompassAccuracyChanged(isReliable: Boolean) {
        compassAccuracyReliable = isReliable
        _heading.value = _heading.value.copy(isCompassAccuracyReliable = isReliable)
    }

    private fun isGpsCourseFresh(nowMs: Long): Boolean =
        lastGpsCourseTimeMs != 0L && nowMs - lastGpsCourseTimeMs < GPS_COURSE_FRESHNESS_MS

    private fun emitGpsCourse(degrees: Float) {
        emitSmoothed(degrees, "GPS_COURSE")
    }

    private fun emitSmoothed(targetDegrees: Float, source: String) {
        val normalizedTarget = (targetDegrees % 360f + 360f) % 360f
        if (!hasInitialHeading) {
            smoothedHeading = normalizedTarget
            hasInitialHeading = true
        } else {
            smoothedHeading = lerpAngleDegrees(smoothedHeading, normalizedTarget, SMOOTHING_ALPHA)
        }
        _heading.value = HeadingReading(
            trueHeadingDegrees = smoothedHeading,
            source = source,
            isCompassAccuracyReliable = compassAccuracyReliable
        )
    }

    private fun lerpAngleDegrees(current: Float, target: Float, alpha: Float): Float {
        val delta = (target - current + 540f) % 360f - 180f
        if (abs(delta) < 0.4f) return current
        return (current + delta * alpha + 360f) % 360f
    }

    private companion object {
        const val DRIVING_SPEED_THRESHOLD_MPS = 2.0f
        const val GPS_COURSE_FRESHNESS_MS = 3_000L
        const val SMOOTHING_ALPHA = 0.25f
    }
}
