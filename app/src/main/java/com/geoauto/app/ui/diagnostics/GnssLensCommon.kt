package com.geoauto.app.ui.diagnostics

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.geoauto.app.location.GnssSignal
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.NightBgCanvas

@Composable
internal fun constellationColor(name: String): Color =
    constellationColor(name, GeoSweepThemeTokens.colors.bgCanvas == NightBgCanvas)

internal fun constellationColor(name: String, dark: Boolean): Color {
    val palette = CONSTELLATION_COLORS[name.uppercase()] ?: DEFAULT_CONSTELLATION_COLORS
    return Color(if (dark) palette.first else palette.second)
}

internal fun GnssSignal.bandLabel(): String? {
    val frequencyMhz = carrierHz?.div(MHZ_IN_HZ) ?: return null
    return SIGNAL_BANDS[constellation.uppercase()]
        ?.firstOrNull { frequencyMhz in it.range }
        ?.label
}

private data class SignalBand(val range: ClosedFloatingPointRange<Float>, val label: String)

// Frequencies are MHz boundaries for the receiver band labels shown in the diagnostics UI.
@Suppress("MagicNumber")
private val SIGNAL_BANDS = mapOf(
    "GPS" to listOf(SignalBand(1160f..1195f, "L5"), SignalBand(1200f..1240f, "L2"), SignalBand(1540f..1600f, "L1")),
    "GALILEO" to listOf(
        SignalBand(1160f..1195f, "E5a"), SignalBand(1195f..1218f, "E5b"), SignalBand(1540f..1600f, "E1")),
    "GLONASS" to listOf(SignalBand(1180f..1220f, "G3"), SignalBand(1225f..1270f, "G2"), SignalBand(1585f..1620f, "G1")),
    "BEIDOU" to listOf(
        SignalBand(1160f..1195f, "B2a"), SignalBand(1195f..1220f, "B2b"),
        SignalBand(1255f..1290f, "B3I"), SignalBand(1540f..1590f, "B1"),
    ),
    "SBAS" to listOf(SignalBand(1160f..1200f, "L5"), SignalBand(1540f..1600f, "L1")),
    "QZSS" to listOf(SignalBand(1160f..1195f, "L5"), SignalBand(1200f..1240f, "L2"), SignalBand(1540f..1600f, "L1")),
    "NAVIC" to listOf(SignalBand(1160f..1195f, "L5"), SignalBand(2480f..2510f, "S")),
    "IRNSS" to listOf(SignalBand(1160f..1195f, "L5"), SignalBand(2480f..2510f, "S")),
)

private const val MHZ_IN_HZ = 1_000_000f

private val CONSTELLATION_COLORS = mapOf(
    "GPS" to (0xFF56B4E9.toInt() to 0xFF00649E.toInt()),
    "GALILEO" to (0xFF10B981.toInt() to 0xFF046C4E.toInt()),
    "GLONASS" to (0xFFE69F00.toInt() to 0xFF9A4200.toInt()),
    "BEIDOU" to (0xFFCC79A7.toInt() to 0xFF94356A.toInt()),
    "SBAS" to (0xFFF0E442.toInt() to 0xFF334155.toInt()),
    "QZSS" to (0xFFF07144.toInt() to 0xFF4338CA.toInt()),
    "NAVIC" to (0xFFF07144.toInt() to 0xFF4338CA.toInt()),
    "IRNSS" to (0xFFF07144.toInt() to 0xFF4338CA.toInt()),
)

private val DEFAULT_CONSTELLATION_COLORS = 0xFFCBD5E1.toInt() to 0xFF334155.toInt()
