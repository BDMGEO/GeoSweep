package com.geoauto.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoSweepThemeTest {
    @Test
    fun darkAndLightSchemesApplyCalibratedBrandTokens() {
        assertEquals(SweepCyan400, GeoSweepDarkColorScheme.primary)
        assertEquals(SweepNavy950, GeoSweepDarkColorScheme.background)
        assertEquals(SweepSlate900, GeoSweepDarkColorScheme.surface)
        assertEquals(SweepBorder, GeoSweepDarkColorScheme.outline)

        assertEquals(DayPrimary, GeoSweepLightColorScheme.primary)
        assertEquals(DaySurface, GeoSweepLightColorScheme.background)
        assertEquals(DaySurface, GeoSweepLightColorScheme.surface)
        assertEquals(DayTextPrimary, GeoSweepLightColorScheme.onSurface)
    }

    @Test
    fun tabularNumeralsAreEnabledOnTelemetryLabelStyles() {
        assertEquals("tnum", GeoSweepTypography.labelLarge.fontFeatureSettings)
        assertEquals("tnum", GeoSweepTypography.labelMedium.fontFeatureSettings)
        assertEquals("tnum", GeoSweepTypography.labelSmall.fontFeatureSettings)
        assertEquals("tnum", TelemetryNumericStyle.fontFeatureSettings)
        assertEquals("tnum", GeoSweepMonoStyles.timestampPill.fontFeatureSettings)
        assertEquals("tnum", GeoSweepMonoStyles.telemetryValue.fontFeatureSettings)
        assertEquals("tnum", GeoSweepMonoStyles.coordinateBadge.fontFeatureSettings)
    }

    @Test
    fun spacingAndOverhaulExtendedTokensMatchDesignSpec() {
        assertEquals(48.dp, GeoSweepSpacing.minTouchTarget)
        assertEquals(38.dp, GeoSweepSpacing.slimZoomPillVisualWidth)
        assertEquals(NightBgCanvas, DarkGeoSweepExtendedColors.bgCanvas)
        assertEquals(NightAccentRadar, DarkGeoSweepExtendedColors.accentRadar)
        assertEquals(DayBgCanvas, LightGeoSweepExtendedColors.bgCanvas)
        assertEquals(DayAccentRadar, LightGeoSweepExtendedColors.accentRadar)
        assertEquals(3, ThemeMode.entries.size)
    }

    @Test
    fun extendedLightSemanticColorsMeetWcagAaContrastOnDaySurface() {
        assertTrue(wcagContrastRatio(LightGeoSweepExtendedColors.liveGreen, DaySurface) >= 4.5)
        assertTrue(wcagContrastRatio(LightGeoSweepExtendedColors.staleAmber, DaySurface) >= 4.5)
        assertTrue(wcagContrastRatio(LightGeoSweepExtendedColors.errorRed, DaySurface) >= 4.5)
        assertTrue(wcagContrastRatio(GeoSweepLightColorScheme.error, DaySurface) >= 4.5)
        assertTrue(wcagContrastRatio(GeoSweepLightColorScheme.onError, GeoSweepLightColorScheme.error) >= 4.5)
    }

    private fun wcagContrastRatio(foreground: Color, background: Color): Double {
        val l1 = relativeLuminance(foreground)
        val l2 = relativeLuminance(background)
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun relativeLuminance(color: Color): Double {
        fun linearize(channel: Float): Double {
            val c = channel.toDouble()
            return if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * linearize(color.red) +
            0.7152 * linearize(color.green) +
            0.0722 * linearize(color.blue)
    }
}
