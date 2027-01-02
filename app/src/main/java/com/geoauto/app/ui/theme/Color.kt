package com.geoauto.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

val SweepNavy950 = Color(0xFF090F1A)
val SweepSlate900 = Color(0xFF0F172A)
val SweepSlate800 = Color(0xFF1E293B)
val SweepBorder = Color(0xFF334155)
val SweepCyan400 = Color(0xFF38BDF8)
val SweepBlue600 = Color(0xFF0284C7)
val SweepTextPrimary = Color(0xFFF8FAFC)
val SweepTextSecondary = Color(0xFF94A3B8)

val DaySurface = Color(0xFFF8FAFC)
val DaySurfaceVariant = Color(0xFFE2E8F0)
val DayPrimary = Color(0xFF0369A1)
val DayTextPrimary = Color(0xFF0F172A)
val DayTextSecondary = Color(0xFF475569)
val DayBorder = Color(0xFFCBD5E1)

val StatusLiveGreen = Color(0xFF10B981)
val StatusStaleAmber = Color(0xFFF59E0B)
val StatusErrorRed = Color(0xFFEF4444)

// Night HUD Overhaul Tokens (Dark)
val NightBgCanvas = Color(0xFF090F1A)
val NightSurfaceGlass = Color(0xD90F172A) // #0F172A @ 85% alpha
val NightSurfaceSolid = Color(0xFF0F172A)
val NightSurfaceElevated = Color(0xFF1E293B)
val NightBorderSubtle = Color(0xFF334155)
val NightAccentRadar = Color(0xFF38BDF8)
val NightAccentPrimary = Color(0xFF0284C7)
val NightStatusLive = Color(0xFF10B981)
val NightStatusWarn = Color(0xFFF59E0B)
val NightStatusError = Color(0xFFEF4444)
val NightTextPrimary = Color(0xFFF8FAFC)
val NightTextSecondary = Color(0xFF94A3B8)

// Daylight Overhaul Tokens (Light)
val DayBgCanvas = Color(0xFFF8FAFC)
val DaySurfaceGlass = Color(0xEBFFFFFF) // #FFFFFF @ 92% alpha
val DaySurfaceSolid = Color(0xFFFFFFFF)
val DaySurfaceElevated = Color(0xFFE2E8F0)
val DayBorderSubtle = Color(0xFFCBD5E1)
val DayAccentRadar = Color(0xFF0369A1)
val DayAccentPrimary = Color(0xFF0369A1)
private const val DAY_LIVE_ARGB = 0xFF065F46
private const val DAY_WARNING_ARGB = 0xFF9A3412
val DayStatusLive = Color(DAY_LIVE_ARGB)
val DayStatusWarn = Color(DAY_WARNING_ARGB)
val DayStatusError = Color(0xFFB91C1C)

// Color Universal Design (Okabe-Ito) Radar Legend Stops
val CudDbzLight = Color(0xFF38BDF8)
val CudDbzModerate = Color(0xFF0072B2)
val CudDbzModHeavy = Color(0xFFF0E442)
val CudDbzHeavy = Color(0xFFE69F00)
val CudDbzSevere = Color(0xFFCC79A7)
val CudDbzExtreme = Color(0xFFE11D48)

val GeoSweepDarkColorScheme = darkColorScheme(
    primary = SweepCyan400,
    onPrimary = SweepNavy950,
    primaryContainer = Color(0xFF0C4A6E),
    onPrimaryContainer = Color(0xFFE0F2FE),
    secondary = DayPrimary,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF1E3A5F),
    onSecondaryContainer = Color(0xFFBAE6FD),
    tertiary = Color(0xFF047857),
    onTertiary = Color.White,
    background = SweepNavy950,
    onBackground = SweepTextPrimary,
    surface = SweepSlate900,
    onSurface = SweepTextPrimary,
    surfaceVariant = SweepSlate800,
    onSurfaceVariant = SweepTextSecondary,
    surfaceContainerLowest = SweepNavy950,
    surfaceContainerLow = Color(0xFF0C1424),
    surfaceContainer = SweepSlate900,
    surfaceContainerHigh = SweepSlate800,
    surfaceContainerHighest = Color(0xFF273549),
    outline = SweepBorder,
    outlineVariant = SweepSlate800,
    error = Color(0xFFF87171),
    onError = NightBgCanvas,
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2)
)

val GeoSweepLightColorScheme = lightColorScheme(
    primary = DayPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0F2FE),
    onPrimaryContainer = Color(0xFF0C4A6E),
    secondary = DayPrimary,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFBAE6FD),
    onSecondaryContainer = Color(0xFF082F49),
    tertiary = Color(0xFF047857),
    onTertiary = Color.White,
    background = DaySurface,
    onBackground = DayTextPrimary,
    surface = DaySurface,
    onSurface = DayTextPrimary,
    surfaceVariant = DaySurfaceVariant,
    onSurfaceVariant = DayTextSecondary,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = DaySurface,
    surfaceContainer = Color(0xFFF1F5F9),
    surfaceContainerHigh = DaySurfaceVariant,
    surfaceContainerHighest = DayBorder,
    outline = DayBorder,
    outlineVariant = DaySurfaceVariant,
    error = DayStatusError,
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D)
)

@Immutable
data class GeoSweepExtendedColors(
    val hudSurface: Color,
    val hudElevatedSurface: Color,
    val hudBorder: Color,
    val liveGreen: Color,
    val staleAmber: Color,
    val errorRed: Color,
    val sweepCyan: Color,
    val puckBlue: Color,
    val bgCanvas: Color,
    val surfaceGlass: Color,
    val surfaceElevated: Color,
    val borderSubtle: Color,
    val accentRadar: Color,
    val accentPrimary: Color,
    val statusLive: Color,
    val statusWarn: Color,
    val statusError: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val onStatusWarn: Color,
    val onAccentRadar: Color
)

internal val DarkGeoSweepExtendedColors = GeoSweepExtendedColors(
    hudSurface = SweepSlate900.copy(alpha = 0.92f),
    hudElevatedSurface = SweepSlate800.copy(alpha = 0.95f),
    hudBorder = SweepBorder,
    liveGreen = StatusLiveGreen,
    staleAmber = StatusStaleAmber,
    errorRed = StatusErrorRed,
    sweepCyan = SweepCyan400,
    puckBlue = SweepBlue600,
    bgCanvas = NightBgCanvas,
    surfaceGlass = NightSurfaceGlass,
    surfaceElevated = NightSurfaceElevated,
    borderSubtle = NightBorderSubtle,
    accentRadar = NightAccentRadar,
    accentPrimary = Color(0xFF0369A1),
    statusLive = Color(0xFF34D399),
    statusWarn = NightStatusWarn,
    statusError = Color(0xFFF87171),
    textPrimary = NightTextPrimary,
    textSecondary = NightTextSecondary,
    onStatusWarn = NightBgCanvas,
    onAccentRadar = NightBgCanvas
)

internal val LightGeoSweepExtendedColors = GeoSweepExtendedColors(
    hudSurface = DaySurface.copy(alpha = 0.94f),
    hudElevatedSurface = DaySurfaceVariant.copy(alpha = 0.96f),
    hudBorder = DayBorder,
    liveGreen = Color(0xFF047857),
    staleAmber = Color(0xFFB45309),
    errorRed = Color(0xFFB91C1C),
    sweepCyan = DayPrimary,
    puckBlue = SweepBlue600,
    bgCanvas = DayBgCanvas,
    surfaceGlass = DaySurfaceGlass,
    surfaceElevated = DaySurfaceElevated,
    borderSubtle = DayBorderSubtle,
    accentRadar = DayAccentRadar,
    accentPrimary = DayAccentPrimary,
    statusLive = DayStatusLive,
    statusWarn = DayStatusWarn,
    statusError = DayStatusError,
    textPrimary = DayTextPrimary,
    textSecondary = DayTextSecondary,
    onStatusWarn = NightBgCanvas,
    onAccentRadar = Color.White
)

val LocalGeoSweepExtendedColors = staticCompositionLocalOf {
    DarkGeoSweepExtendedColors
}
