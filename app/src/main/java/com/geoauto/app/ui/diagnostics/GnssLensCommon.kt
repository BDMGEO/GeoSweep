package com.geoauto.app.ui.diagnostics

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.geoauto.app.location.GnssSignal
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.NightBgCanvas

@Composable
internal fun constellationColor(name: String): Color = constellationColor(name, GeoSweepThemeTokens.colors.bgCanvas == NightBgCanvas)

internal fun constellationColor(name: String, dark: Boolean): Color {
    return when (name.uppercase()) {
        "GPS" -> if (dark) Color(0xFF56B4E9) else Color(0xFF00649E)
        "GALILEO" -> if (dark) Color(0xFF10B981) else Color(0xFF046C4E)
        "GLONASS" -> if (dark) Color(0xFFE69F00) else Color(0xFF9A4200)
        "BEIDOU" -> if (dark) Color(0xFFCC79A7) else Color(0xFF94356A)
        "SBAS" -> if (dark) Color(0xFFF0E442) else Color(0xFF334155)
        "QZSS", "NAVIC", "IRNSS" -> if (dark) Color(0xFFF07144) else Color(0xFF4338CA)
        else -> if (dark) Color(0xFFCBD5E1) else Color(0xFF334155)
    }
}

internal fun GnssSignal.bandLabel(): String? {
    val mhz = carrierHz?.div(1_000_000f) ?: return null
    val constellation = constellation.uppercase()
    return when (constellation) {
        "GPS" -> when { mhz in 1160f..1195f -> "L5"; mhz in 1200f..1240f -> "L2"; mhz in 1540f..1600f -> "L1"; else -> null }
        "GALILEO" -> when { mhz in 1160f..1195f -> "E5a"; mhz in 1195f..1218f -> "E5b"; mhz in 1540f..1600f -> "E1"; else -> null }
        "GLONASS" -> when { mhz in 1180f..1220f -> "G3"; mhz in 1225f..1270f -> "G2"; mhz in 1585f..1620f -> "G1"; else -> null }
        "BEIDOU" -> when { mhz in 1160f..1195f -> "B2a"; mhz in 1195f..1220f -> "B2b"; mhz in 1255f..1290f -> "B3I"; mhz in 1540f..1590f -> "B1"; else -> null }
        "SBAS" -> when { mhz in 1160f..1200f -> "L5"; mhz in 1540f..1600f -> "L1"; else -> null }
        "QZSS" -> when { mhz in 1160f..1195f -> "L5"; mhz in 1200f..1240f -> "L2"; mhz in 1540f..1600f -> "L1"; else -> null }
        "NAVIC", "IRNSS" -> when { mhz in 1160f..1195f -> "L5"; mhz in 2480f..2510f -> "S"; else -> null }
        else -> null
    }
}
