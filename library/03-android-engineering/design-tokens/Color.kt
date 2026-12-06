package app.geosweep.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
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
val DayTextSecondary = Color(0xFF475569)

val StatusLiveGreen = Color(0xFF10B981)
val StatusStaleAmber = Color(0xFFF59E0B)
val StatusErrorRed = Color(0xFFEF4444)

val GeoSweepDarkColorScheme = darkColorScheme(
    primary = SweepCyan400,
    onPrimary = SweepNavy950,
    secondary = SweepBlue600,
    onSecondary = Color.White,
    background = SweepNavy950,
    onBackground = SweepTextPrimary,
    surface = SweepSlate900,
    onSurface = SweepTextPrimary,
    surfaceVariant = SweepSlate800,
    onSurfaceVariant = SweepTextSecondary,
    outline = SweepBorder,
    error = StatusErrorRed
)

val GeoSweepLightColorScheme = lightColorScheme(
    primary = DayPrimary,
    onPrimary = Color.White,
    secondary = SweepBlue600,
    onSecondary = Color.White,
    background = DaySurface,
    onBackground = SweepSlate900,
    surface = DaySurface,
    onSurface = SweepSlate900,
    surfaceVariant = DaySurfaceVariant,
    onSurfaceVariant = DayTextSecondary,
    outline = Color(0xFFCBD5E1),
    error = StatusErrorRed
)
