package com.geoauto.app.map

import android.content.Context
import androidx.core.content.edit
import androidx.core.graphics.toColorInt
import androidx.compose.ui.graphics.Color
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer

/**
 * Selectable radar color presentation modes.
 *
 * [CUD_COLORBLIND_SAFE] shifts green/red NEXRAD bands into Color Universal Design (Okabe-Ito)
 * blue/amber/purple contrast ranges and pairs with CUD legend stops.
 */
enum class RadarColorMode {
    STANDARD_NEXRAD,
    CUD_COLORBLIND_SAFE;

    companion object {
        fun fromStoredValue(raw: String?): RadarColorMode =
            entries.firstOrNull { it.name == raw } ?: STANDARD_NEXRAD
    }
}

data class RadarColorStop(
    val dbz: Int,
    val hexColor: String,
    val label: String
) {
    fun toComposeColor(): Color = Color(hexColor.toColorInt())
}

data class RadarRasterPaintConfig(
    val hueRotateDegrees: Float,
    val saturation: Float,
    val contrast: Float,
    val brightnessMin: Float,
    val brightnessMax: Float
)

interface RadarPaletteStorage {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
}

class SharedPreferencesRadarPaletteStorage(
    context: Context
) : RadarPaletteStorage {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun putString(key: String, value: String) {
        prefs.edit {
            putString(key, value)
        }
    }

    private companion object {
        const val PREFS_NAME = "geosweep_radar_prefs"
    }
}

class RadarColorPaletteRepository(
    private val storage: RadarPaletteStorage
) {
    constructor(context: Context) : this(SharedPreferencesRadarPaletteStorage(context))

    fun loadMode(): RadarColorMode =
        RadarColorMode.fromStoredValue(storage.getString(KEY_RADAR_COLOR_MODE))

    fun saveMode(mode: RadarColorMode) {
        storage.putString(KEY_RADAR_COLOR_MODE, mode.name)
    }

    private companion object {
        const val KEY_RADAR_COLOR_MODE = "radar_color_mode"
    }
}

/**
 * Provides Color Universal Design (CUD) color LUT stops and MapLibre raster paint configuration.
 *
 * MapLibre Native Android 11.8.0 does not expose `PropertyFactory.rasterColor`, so CUD mode applies
 * deterministic raster LUT adjustments (`rasterHueRotate`, `rasterSaturation`, `rasterContrast`,
 * `rasterBrightnessMin`, `rasterBrightnessMax`) and provides explicit CUD legend stops.
 */
object RadarColorPalette {

    val STANDARD_NEXRAD_STOPS: List<RadarColorStop> = listOf(
        RadarColorStop(5, "#04E9E7", "Light"),
        RadarColorStop(20, "#019FF4", "Light-Mod"),
        RadarColorStop(35, "#02FD02", "Moderate"),
        RadarColorStop(45, "#FDF802", "Heavy"),
        RadarColorStop(55, "#FD0000", "Severe"),
        RadarColorStop(65, "#F800FD", "Extreme")
    )

    val CUD_SAFE_STOPS: List<RadarColorStop> = listOf(
        RadarColorStop(5, "#56B4E9", "Light (Sky Blue)"),
        RadarColorStop(20, "#0072B2", "Light-Mod (Blue)"),
        RadarColorStop(35, "#F0E442", "Moderate (Yellow)"),
        RadarColorStop(45, "#E69F00", "Heavy (Orange)"),
        RadarColorStop(55, "#D55E00", "Severe (Vermilion)"),
        RadarColorStop(65, "#CC79A7", "Extreme (Magenta)")
    )

    fun stopsFor(mode: RadarColorMode): List<RadarColorStop> = when (mode) {
        RadarColorMode.STANDARD_NEXRAD -> STANDARD_NEXRAD_STOPS
        RadarColorMode.CUD_COLORBLIND_SAFE -> CUD_SAFE_STOPS
    }

    fun paintConfigFor(mode: RadarColorMode): RadarRasterPaintConfig = when (mode) {
        RadarColorMode.STANDARD_NEXRAD -> RadarRasterPaintConfig(
            hueRotateDegrees = 0f,
            saturation = 0f,
            contrast = 0f,
            brightnessMin = 0f,
            brightnessMax = 1f
        )
        RadarColorMode.CUD_COLORBLIND_SAFE -> RadarRasterPaintConfig(
            hueRotateDegrees = 195f,
            saturation = 0.25f,
            contrast = 0.22f,
            brightnessMin = 0.04f,
            brightnessMax = 1f
        )
    }

    fun applyTo(layer: RasterLayer, mode: RadarColorMode) {
        val config = paintConfigFor(mode)
        layer.setProperties(
            PropertyFactory.rasterHueRotate(config.hueRotateDegrees),
            PropertyFactory.rasterSaturation(config.saturation),
            PropertyFactory.rasterContrast(config.contrast),
            PropertyFactory.rasterBrightnessMin(config.brightnessMin),
            PropertyFactory.rasterBrightnessMax(config.brightnessMax)
        )
    }
}
