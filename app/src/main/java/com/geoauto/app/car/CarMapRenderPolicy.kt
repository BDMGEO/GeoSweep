package com.geoauto.app.car

internal data class StableInsets(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

internal fun calculateStableInsets(
    width: Int,
    height: Int,
    stableLeft: Int?,
    stableTop: Int?,
    stableRight: Int?,
    stableBottom: Int?,
): StableInsets {
    if (width <= 0 || height <= 0) return StableInsets(0, 0, 0, 0)
    val left = stableLeft?.coerceIn(0, width) ?: 0
    val top = stableTop?.coerceIn(0, height) ?: 0
    val right = stableRight?.coerceIn(0, width) ?: 0
    val bottom = stableBottom?.coerceIn(0, height) ?: 0
    return StableInsets(
        left = kotlin.math.min(left, width - right),
        top = kotlin.math.min(top, height - bottom),
        right = right,
        bottom = bottom,
    )
}

internal fun shouldExecuteStyleRetry(
    closed: Boolean,
    retryMapGeneration: Int,
    currentMapGeneration: Int,
    hasActiveStyle: Boolean,
    retryRequestGeneration: Long,
    currentRequestGeneration: Long,
    retryIsDarkMode: Boolean,
    appliedStyleIsDark: Boolean?,
    currentIsDarkMode: Boolean,
): Boolean =
    !closed &&
        retryMapGeneration == currentMapGeneration &&
        !hasActiveStyle &&
        retryRequestGeneration == currentRequestGeneration &&
        appliedStyleIsDark == retryIsDarkMode &&
        currentIsDarkMode == retryIsDarkMode
