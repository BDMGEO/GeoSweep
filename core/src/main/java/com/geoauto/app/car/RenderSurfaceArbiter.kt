package com.geoauto.app.car

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Tracks whether the Android Auto map surface is actively rendering so phone-side GL
 * surfaces can yield or throttle when car projection is active.
 */
class RenderSurfaceArbiter {
    private val _isCarSurfaceActive = MutableStateFlow(false)
    val isCarSurfaceActive: StateFlow<Boolean> = _isCarSurfaceActive.asStateFlow()

    fun onCarSurfaceAvailable() {
        _isCarSurfaceActive.value = true
    }

    fun onCarSurfaceDestroyed() {
        _isCarSurfaceActive.value = false
    }

    companion object {
        val Default: RenderSurfaceArbiter = RenderSurfaceArbiter()
    }
}
