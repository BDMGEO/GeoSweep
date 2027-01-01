package com.geoauto.app.config

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.geoauto.app.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persists user UI preferences in SharedPreferences (`"geosweep_ui_prefs"`) and exposes reactive
 * `StateFlow` streams for the HUD and settings UI. Persisted keys:
 * - `theme_mode` (`ThemeMode`), `unit_system` (`MeasurementSystem`)
 * - `nexrad_history_window` (`NexradHistoryWindow`), `nexrad_enabled`, `nexrad_opacity` (default 0.72)
 * - `basemap_enabled`, `basemap_opacity` (default 1.0)
 * - `active_playback_layer` (`RADAR_LIVE` or `OBSERVATIONS`)
 * - `active_temporal_overlay_ids` (string set), `temporal_overlay_opacity` (default 0.55)
 */
class GeoSweepPreferencesStore(
    private val prefs: SharedPreferences,
) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    )

    private val lock = Any()

    private val _themeMode = MutableStateFlow(readThemeMode())
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _unitSystem = MutableStateFlow(readUnitSystem())
    val unitSystem: StateFlow<MeasurementSystem> = _unitSystem.asStateFlow()

    private val _nexradHistoryWindow = MutableStateFlow(readNexradHistoryWindow())
    val nexradHistoryWindow: StateFlow<NexradHistoryWindow> = _nexradHistoryWindow.asStateFlow()

    private val _activeTemporalOverlayIds = MutableStateFlow(
        prefs.getStringSet(KEY_ACTIVE_TEMPORAL_OVERLAY_IDS, emptySet()).orEmpty().toSet(),
    )
    val activeTemporalOverlayIds: StateFlow<Set<String>> = _activeTemporalOverlayIds.asStateFlow()

    private val _nexradEnabled = MutableStateFlow(
        if (_activeTemporalOverlayIds.value.isNotEmpty()) {
            false.also {
                prefs.edit {
                    putBoolean(KEY_NEXRAD_ENABLED, false)
                }
            }
        } else {
            prefs.getBoolean(KEY_NEXRAD_ENABLED, true)
        },
    )
    val nexradEnabled: StateFlow<Boolean> = _nexradEnabled.asStateFlow()

    private val _nexradOpacity = MutableStateFlow(readClampedOpacity(KEY_NEXRAD_OPACITY, DEFAULT_NEXRAD_OPACITY))
    val nexradOpacity: StateFlow<Float> = _nexradOpacity.asStateFlow()

    private val _basemapEnabled = MutableStateFlow(prefs.getBoolean(KEY_BASEMAP_ENABLED, true))
    val basemapEnabled: StateFlow<Boolean> = _basemapEnabled.asStateFlow()

    private val _basemapOpacity = MutableStateFlow(readClampedOpacity(KEY_BASEMAP_OPACITY, DEFAULT_BASEMAP_OPACITY))
    val basemapOpacity: StateFlow<Float> = _basemapOpacity.asStateFlow()

    private val _activePlaybackLayerName = MutableStateFlow(readActivePlaybackLayerName())
    val activePlaybackLayerName: StateFlow<String> = _activePlaybackLayerName.asStateFlow()

    private val _temporalOverlayOpacity = MutableStateFlow(
        readClampedOpacity(KEY_TEMPORAL_OVERLAY_OPACITY, DEFAULT_TEMPORAL_OVERLAY_OPACITY),
    )
    val temporalOverlayOpacity: StateFlow<Float> = _temporalOverlayOpacity.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        synchronized(lock) {
            prefs.edit { putString(KEY_THEME_MODE, mode.name) }
            _themeMode.value = mode
        }
    }

    fun setUnitSystem(system: MeasurementSystem) {
        synchronized(lock) {
            prefs.edit { putString(KEY_UNIT_SYSTEM, system.name) }
            _unitSystem.value = system
        }
    }

    fun setNexradHistoryWindow(window: NexradHistoryWindow) {
        synchronized(lock) {
            prefs.edit { putString(KEY_NEXRAD_HISTORY_WINDOW, window.name) }
            _nexradHistoryWindow.value = window
        }
    }

    fun setNexradEnabled(enabled: Boolean) {
        synchronized(lock) {
            val clearOverlays = enabled && _activeTemporalOverlayIds.value.isNotEmpty()
            prefs.edit {
                putBoolean(KEY_NEXRAD_ENABLED, enabled)
                if (clearOverlays) {
                    putStringSet(KEY_ACTIVE_TEMPORAL_OVERLAY_IDS, emptySet())
                }
            }
            _nexradEnabled.value = enabled
            if (clearOverlays) {
                _activeTemporalOverlayIds.value = emptySet()
            }
        }
    }

    fun setNexradOpacity(opacity: Float) {
        val clamped = clampOpacity(opacity, DEFAULT_NEXRAD_OPACITY)
        synchronized(lock) {
            prefs.edit { putFloat(KEY_NEXRAD_OPACITY, clamped) }
            _nexradOpacity.value = clamped
        }
    }

    fun setBasemapEnabled(enabled: Boolean) {
        synchronized(lock) {
            prefs.edit { putBoolean(KEY_BASEMAP_ENABLED, enabled) }
            _basemapEnabled.value = enabled
        }
    }

    fun setBasemapOpacity(opacity: Float) {
        val clamped = clampOpacity(opacity, DEFAULT_BASEMAP_OPACITY)
        synchronized(lock) {
            prefs.edit { putFloat(KEY_BASEMAP_OPACITY, clamped) }
            _basemapOpacity.value = clamped
        }
    }

    fun setActivePlaybackLayerName(name: String) {
        val normalized = normalizePlaybackLayerName(name)
        synchronized(lock) {
            prefs.edit { putString(KEY_ACTIVE_PLAYBACK_LAYER, normalized) }
            _activePlaybackLayerName.value = normalized
        }
    }

    fun setActiveTemporalOverlayIds(ids: Set<String>) {
        val snapshot = ids.toSet()
        synchronized(lock) {
            val disableNexrad = snapshot.isNotEmpty() && _nexradEnabled.value
            prefs.edit {
                putStringSet(KEY_ACTIVE_TEMPORAL_OVERLAY_IDS, snapshot)
                if (disableNexrad) {
                    putBoolean(KEY_NEXRAD_ENABLED, false)
                }
            }
            _activeTemporalOverlayIds.value = snapshot
            if (disableNexrad) {
                _nexradEnabled.value = false
            }
        }
    }

    fun setTemporalOverlayOpacity(opacity: Float) {
        val clamped = clampOpacity(opacity, DEFAULT_TEMPORAL_OVERLAY_OPACITY)
        synchronized(lock) {
            prefs.edit { putFloat(KEY_TEMPORAL_OVERLAY_OPACITY, clamped) }
            _temporalOverlayOpacity.value = clamped
        }
    }

    private fun readThemeMode(): ThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, null) ?: return ThemeMode.AUTO
        return ThemeMode.entries.firstOrNull { it.name == raw } ?: ThemeMode.AUTO
    }

    private fun readUnitSystem(): MeasurementSystem {
        val raw = prefs.getString(KEY_UNIT_SYSTEM, null) ?: return MeasurementSystem.IMPERIAL
        return MeasurementSystem.entries.firstOrNull { it.name == raw } ?: MeasurementSystem.IMPERIAL
    }

    private fun readNexradHistoryWindow(): NexradHistoryWindow =
        NexradHistoryWindow.fromName(prefs.getString(KEY_NEXRAD_HISTORY_WINDOW, null))

    private fun readClampedOpacity(key: String, defaultValue: Float): Float =
        clampOpacity(prefs.getFloat(key, defaultValue), defaultValue)

    private fun readActivePlaybackLayerName(): String =
        normalizePlaybackLayerName(prefs.getString(KEY_ACTIVE_PLAYBACK_LAYER, null))

    private fun clampOpacity(value: Float, fallback: Float): Float =
        if (value.isFinite()) value.coerceIn(0f, 1f) else fallback

    private fun normalizePlaybackLayerName(raw: String?): String =
        when (raw) {
            PLAYBACK_LAYER_OBSERVATIONS -> PLAYBACK_LAYER_OBSERVATIONS
            else -> PLAYBACK_LAYER_RADAR_LIVE
        }

    companion object {
        const val PREFS_NAME = "geosweep_ui_prefs"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_UNIT_SYSTEM = "unit_system"
        const val KEY_NEXRAD_HISTORY_WINDOW = "nexrad_history_window"
        const val KEY_NEXRAD_ENABLED = "nexrad_enabled"
        const val KEY_NEXRAD_OPACITY = "nexrad_opacity"
        const val KEY_BASEMAP_ENABLED = "basemap_enabled"
        const val KEY_BASEMAP_OPACITY = "basemap_opacity"
        const val KEY_ACTIVE_PLAYBACK_LAYER = "active_playback_layer"
        const val KEY_ACTIVE_TEMPORAL_OVERLAY_IDS = "active_temporal_overlay_ids"
        const val KEY_TEMPORAL_OVERLAY_OPACITY = "temporal_overlay_opacity"
        const val DEFAULT_NEXRAD_OPACITY = 0.72f
        const val DEFAULT_TEMPORAL_OVERLAY_OPACITY = 0.55f
        const val DEFAULT_BASEMAP_OPACITY = 1.0f
        const val PLAYBACK_LAYER_RADAR_LIVE = "RADAR_LIVE"
        const val PLAYBACK_LAYER_OBSERVATIONS = "OBSERVATIONS"
    }
}
