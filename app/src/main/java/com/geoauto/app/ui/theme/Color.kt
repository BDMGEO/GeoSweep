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

val GeoSweepDarkColorScheme = darkColorScheme(
    primary = SweepCyan400,
    onPrimary = SweepNavy950,
    primaryContainer = Color(0xFF0C4A6E),
    onPrimaryContainer = Color(0xFFE0F2FE),
    secondary = SweepBlue600,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF1E3A5F),
    onSecondaryContainer = Color(0xFFBAE6FD),
    tertiary = StatusLiveGreen,
    onTertiary = SweepNavy950,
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
    error = StatusErrorRed,
    onError = Color.White,
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2)
)

val GeoSweepLightColorScheme = lightColorScheme(
    primary = DayPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0F2FE),
    onPrimaryContainer = Color(0xFF0C4A6E),
    secondary = SweepBlue600,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFBAE6FD),
    onSecondaryContainer = Color(0xFF082F49),
    tertiary = StatusLiveGreen,
    onTertiary = SweepNavy950,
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
    error = StatusErrorRed,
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
    val puckBlue: Color
)

internal val DarkGeoSweepExtendedColors = GeoSweepExtendedColors(
    hudSurface = SweepSlate900.copy(alpha = 0.92f),
    hudElevatedSurface = SweepSlate800.copy(alpha = 0.95f),
    hudBorder = SweepBorder,
    liveGreen = StatusLiveGreen,
    staleAmber = StatusStaleAmber,
    errorRed = StatusErrorRed,
    sweepCyan = SweepCyan400,
    puckBlue = SweepBlue600
)

internal val LightGeoSweepExtendedColors = GeoSweepExtendedColors(
    hudSurface = DaySurface.copy(alpha = 0.94f),
    hudElevatedSurface = DaySurfaceVariant.copy(alpha = 0.96f),
    hudBorder = DayBorder,
    liveGreen = Color(0xFF047857),
    staleAmber = Color(0xFFB45309),
    errorRed = Color(0xFFB91C1C),
    sweepCyan = DayPrimary,
    puckBlue = SweepBlue600
)

val LocalGeoSweepExtendedColors = staticCompositionLocalOf {
    DarkGeoSweepExtendedColors
}
