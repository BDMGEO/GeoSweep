package com.geoauto.app.config

import android.content.Context
import android.content.SharedPreferences
import com.geoauto.app.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persists user UI preferences (`ThemeMode`, `MeasurementSystem`, and `NexradHistoryWindow`) in SharedPreferences
 * (`"geosweep_ui_prefs"`) and exposes reactive `StateFlow` streams for the HUD and settings UI.
 */
class GeoSweepPreferencesStore(
    private val prefs: SharedPreferences,
) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    )

    private val _themeMode = MutableStateFlow(readThemeMode())
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _unitSystem = MutableStateFlow(readUnitSystem())
    val unitSystem: StateFlow<MeasurementSystem> = _unitSystem.asStateFlow()

    private val _nexradHistoryWindow = MutableStateFlow(readNexradHistoryWindow())
    val nexradHistoryWindow: StateFlow<NexradHistoryWindow> = _nexradHistoryWindow.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _themeMode.value = mode
    }

    fun setUnitSystem(system: MeasurementSystem) {
        prefs.edit().putString(KEY_UNIT_SYSTEM, system.name).apply()
        _unitSystem.value = system
    }

    fun setNexradHistoryWindow(window: NexradHistoryWindow) {
        prefs.edit().putString(KEY_NEXRAD_HISTORY_WINDOW, window.name).apply()
        _nexradHistoryWindow.value = window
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

    companion object {
        const val PREFS_NAME = "geosweep_ui_prefs"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_UNIT_SYSTEM = "unit_system"
        const val KEY_NEXRAD_HISTORY_WINDOW = "nexrad_history_window"
    }
}
