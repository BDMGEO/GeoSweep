package com.geoauto.app.ui

import com.geoauto.app.geo.GeoPoint
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.config.NexradHistoryWindow
import com.geoauto.app.ui.theme.ThemeMode
import kotlinx.coroutines.flow.StateFlow

/**
 * Preserves phone map viewport, camera follow mode, active playback frame timestamp,
 * keep-screen-on preference, theme/unit/NEXRAD history window selection, and identify
 * inspect state across configuration changes and process death via [SavedStateHandle].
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
    val themeModeName: StateFlow<String> =
        savedStateHandle.getStateFlow(KEY_THEME_MODE, ThemeMode.AUTO.name)
    val unitSystemName: StateFlow<String> =
        savedStateHandle.getStateFlow(KEY_UNIT_SYSTEM, MeasurementSystem.IMPERIAL.name)
    val nexradHistoryWindowName: StateFlow<String> =
        savedStateHandle.getStateFlow(KEY_NEXRAD_HISTORY_WINDOW, NexradHistoryWindow.DEFAULT.name)
    val isIdentifyModeActive: StateFlow<Boolean> =
        savedStateHandle.getStateFlow(KEY_IDENTIFY_MODE_ACTIVE, false)
    val dismissedBackoffUntilMs: StateFlow<Long> =
        savedStateHandle.getStateFlow(KEY_DISMISSED_BACKOFF_UNTIL_MS, 0L)
    val dismissedFeedAlertKeys: StateFlow<List<String>> =
        savedStateHandle.getStateFlow(KEY_DISMISSED_FEED_ALERT_KEYS, emptyList())

    fun updateCamera(lat: Double, lon: Double, zoom: Double) {
        if (!lat.isFinite() || !lon.isFinite() || !zoom.isFinite()) return
        if (!GeoPoint.inBounds(lat, lon) || zoom !in 0.0..22.0) return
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

    fun setThemeMode(mode: ThemeMode) {
        savedStateHandle[KEY_THEME_MODE] = mode.name
    }

    fun setUnitSystem(unitSystem: MeasurementSystem) {
        savedStateHandle[KEY_UNIT_SYSTEM] = unitSystem.name
    }

    fun setNexradHistoryWindow(window: NexradHistoryWindow) {
        savedStateHandle[KEY_NEXRAD_HISTORY_WINDOW] = window.name
    }

    fun setIdentifyModeActive(active: Boolean) {
        savedStateHandle[KEY_IDENTIFY_MODE_ACTIVE] = active
    }

    fun dismissBackoffUntil(retryUntilEpochMs: Long) {
        savedStateHandle[KEY_DISMISSED_BACKOFF_UNTIL_MS] = retryUntilEpochMs
    }

    fun dismissFeedAlertKeys(keys: Set<String>) {
        if (keys.isEmpty()) return
        val current = savedStateHandle.get<List<String>>(KEY_DISMISSED_FEED_ALERT_KEYS).orEmpty()
        savedStateHandle[KEY_DISMISSED_FEED_ALERT_KEYS] = (current + keys).distinct()
    }

    fun setDismissedFeedAlertKeys(keys: Set<String>) {
        savedStateHandle[KEY_DISMISSED_FEED_ALERT_KEYS] = keys.toList()
    }

    companion object {
        const val KEY_CAMERA_LAT = "cameraLat"
        const val KEY_CAMERA_LON = "cameraLon"
        const val KEY_CAMERA_ZOOM = "cameraZoom"
        const val KEY_FOLLOW_MODE = "followMode"
        const val KEY_SELECTED_TIMESTAMP_ISO = "selectedTimestampIso"
        const val KEY_KEEP_SCREEN_ON = "keepScreenOn"
        const val KEY_THEME_MODE = "themeMode"
        const val KEY_UNIT_SYSTEM = "unitSystem"
        const val KEY_NEXRAD_HISTORY_WINDOW = "nexradHistoryWindow"
        const val KEY_IDENTIFY_MODE_ACTIVE = "identifyModeActive"
        const val KEY_DISMISSED_BACKOFF_UNTIL_MS = "dismissedBackoffUntilMs"
        const val KEY_DISMISSED_FEED_ALERT_KEYS = "dismissedFeedAlertKeys"
        const val DEFAULT_FOLLOW_MODE = "HEADING_UP"
    }
}
