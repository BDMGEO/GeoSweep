package com.geoauto.app.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.StateFlow

/**
 * Preserves phone map viewport, camera follow mode, active playback frame timestamp, and
 * keep-screen-on preference across configuration changes and process death via [SavedStateHandle].
 */
class MainViewModel(
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {

    val cameraLat: StateFlow<Double?> = savedStateHandle.getStateFlow(KEY_CAMERA_LAT, null)
    val cameraLon: StateFlow<Double?> = savedStateHandle.getStateFlow(KEY_CAMERA_LON, null)
    val cameraZoom: StateFlow<Double?> = savedStateHandle.getStateFlow(KEY_CAMERA_ZOOM, null)
    val followMode: StateFlow<String> = savedStateHandle.getStateFlow(KEY_FOLLOW_MODE, DEFAULT_FOLLOW_MODE)
    val selectedTimestampIso: StateFlow<String?> =
        savedStateHandle.getStateFlow(KEY_SELECTED_TIMESTAMP_ISO, null)
    val keepScreenOn: StateFlow<Boolean> = savedStateHandle.getStateFlow(KEY_KEEP_SCREEN_ON, false)

    fun updateCamera(lat: Double, lon: Double, zoom: Double) {
        if (!lat.isFinite() || !lon.isFinite() || !zoom.isFinite()) return
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0 || zoom !in 0.0..22.0) return
        savedStateHandle[KEY_CAMERA_LAT] = lat
        savedStateHandle[KEY_CAMERA_LON] = lon
        savedStateHandle[KEY_CAMERA_ZOOM] = zoom
    }

    fun updateFollowMode(modeName: String) {
        savedStateHandle[KEY_FOLLOW_MODE] = modeName
    }

    fun updateSelectedTimestampIso(timestampIso: String?) {
        savedStateHandle[KEY_SELECTED_TIMESTAMP_ISO] = timestampIso
    }

    fun setKeepScreenOn(enabled: Boolean) {
        savedStateHandle[KEY_KEEP_SCREEN_ON] = enabled
    }

    companion object {
        const val KEY_CAMERA_LAT = "cameraLat"
        const val KEY_CAMERA_LON = "cameraLon"
        const val KEY_CAMERA_ZOOM = "cameraZoom"
        const val KEY_FOLLOW_MODE = "followMode"
        const val KEY_SELECTED_TIMESTAMP_ISO = "selectedTimestampIso"
        const val KEY_KEEP_SCREEN_ON = "keepScreenOn"
        const val DEFAULT_FOLLOW_MODE = "HEADING_UP"
    }
}
