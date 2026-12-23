package com.geoauto.app.car

/**
 * Policy decision for animated 6-hour radar playback on the Android Auto projection surface.
 */
data class CarPlaybackDecision(
    val allowAnimatedRadar: Boolean,
    val statusLabel: String
)

/**
 * Gates animated radar loops to stationary/parked vehicle states and fails safe to static
 * frames whenever speed exceeds the stationary threshold or telemetry is unavailable.
 */
object CarPlaybackPolicy {
    const val STATIONARY_SPEED_THRESHOLD_MPS = 0.5f
    const val STATUS_PARKED = "PARKED"
    const val STATUS_STATIC_DRIVING = "STATIC • DRIVING"

    fun evaluateMotion(isMoving: Boolean, enforceParkGate: Boolean = true): CarPlaybackDecision =
        evaluate(
            speedMps = if (isMoving) STATIONARY_SPEED_THRESHOLD_MPS else 0f,
            enforceParkGate = enforceParkGate,
        )

    fun evaluate(
        speedMps: Float?,
        isParkGearEngaged: Boolean? = null,
        enforceParkGate: Boolean = true
    ): CarPlaybackDecision {
        if (!enforceParkGate) {
            return CarPlaybackDecision(
                allowAnimatedRadar = true,
                statusLabel = "CONTINUOUS"
            )
        }
        val isStationaryBySpeed =
            speedMps != null &&
                speedMps.isFinite() &&
                speedMps >= 0f &&
                speedMps < STATIONARY_SPEED_THRESHOLD_MPS
        val isKnownMoving =
            speedMps != null &&
                speedMps.isFinite() &&
                speedMps >= STATIONARY_SPEED_THRESHOLD_MPS

        return if ((isParkGearEngaged == true && !isKnownMoving) || isStationaryBySpeed) {
            CarPlaybackDecision(
                allowAnimatedRadar = true,
                statusLabel = STATUS_PARKED
            )
        } else {
            CarPlaybackDecision(
                allowAnimatedRadar = false,
                statusLabel = STATUS_STATIC_DRIVING
            )
        }
    }
}
