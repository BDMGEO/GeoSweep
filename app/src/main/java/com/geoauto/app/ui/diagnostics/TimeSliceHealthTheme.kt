package com.geoauto.app.ui.diagnostics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.NightBgCanvas

/**
 * Calibrated Night HUD and Daylight palettes for Radar Time-Slice Health.
 * Matches GeoSweep's Night HUD (#090F1A / #0F172A / #1E293B) and WCAG AA Daylight tokens.
 */
@Immutable
data class TimeSliceHealthColors(
    val cardSurface: Color,
    val insetSurface: Color,
    val border: Color,
    val subtleDivider: Color,
    val trackEmpty: Color,
    val trackStroke: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val ready: Color,
    val loading: Color,
    val partial: Color,
    val gap: Color,
    val gapFillTint: Color,
    val queuedStub: Color,
    val selectionOutline: Color,
    val activePlayheadDot: Color,
)

object TimeSliceHealthPalette {
    val NightHud = TimeSliceHealthColors(
        cardSurface = Color(0xFF131D2E),
        insetSurface = Color(0xFF0B1220),
        border = Color(0xFF26364F),
        subtleDivider = Color(0xFF1E2D45),
        trackEmpty = Color(0xFF182438),
        trackStroke = Color(0xFF334766),
        textPrimary = Color(0xFFF8FAFC),
        textSecondary = Color(0xFF94A3B8),
        ready = Color(0xFF10B981),
        loading = Color(0xFF38BDF8),
        partial = Color(0xFFF59E0B),
        gap = Color(0xFFEF4444),
        gapFillTint = Color(0x38EF4444),
        queuedStub = Color(0xFF334155),
        selectionOutline = Color(0xFFF8FAFC),
        activePlayheadDot = Color(0xFF38BDF8),
    )

    val Daylight = TimeSliceHealthColors(
        cardSurface = Color(0xFFFFFFFF),
        insetSurface = Color(0xFFF1F5F9),
        border = Color(0xFFCBD5E1),
        subtleDivider = Color(0xFFE2E8F0),
        trackEmpty = Color(0xFFE2E8F0),
        trackStroke = Color(0xFF94A3B8),
        textPrimary = Color(0xFF0F172A),
        textSecondary = Color(0xFF475569),
        ready = Color(0xFF059669),
        loading = Color(0xFF0284C7),
        partial = Color(0xFFD97706),
        gap = Color(0xFFDC2626),
        gapFillTint = Color(0x26DC2626),
        queuedStub = Color(0xFF94A3B8),
        selectionOutline = Color(0xFF0F172A),
        activePlayheadDot = Color(0xFF0284C7),
    )

    @Composable
    fun current(
        isDarkHud: Boolean = GeoSweepThemeTokens.colors.bgCanvas == NightBgCanvas,
    ): TimeSliceHealthColors = if (isDarkHud) NightHud else Daylight
}

val TimeSliceTabularStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontFeatureSettings = "tnum",
)
