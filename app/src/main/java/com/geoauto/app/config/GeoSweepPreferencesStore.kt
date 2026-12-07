package com.geoauto.app.config

import android.content.Context
import android.content.SharedPreferences
import com.geoauto.app.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persists user UI preferences (`ThemeMode` and `MeasurementSystem`) in SharedPreferences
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

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _themeMode.value = mode
    }

    fun setUnitSystem(system: MeasurementSystem) {
        prefs.edit().putString(KEY_UNIT_SYSTEM, system.name).apply()
        _unitSystem.value = system
    }

    private fun readThemeMode(): ThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, null) ?: return ThemeMode.AUTO
        return ThemeMode.entries.firstOrNull { it.name == raw } ?: ThemeMode.AUTO
    }

    private fun readUnitSystem(): MeasurementSystem {
        val raw = prefs.getString(KEY_UNIT_SYSTEM, null) ?: return MeasurementSystem.IMPERIAL
        return MeasurementSystem.entries.firstOrNull { it.name == raw } ?: MeasurementSystem.IMPERIAL
    }

    companion object {
        const val PREFS_NAME = "geosweep_ui_prefs"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_UNIT_SYSTEM = "unit_system"
    }
}
