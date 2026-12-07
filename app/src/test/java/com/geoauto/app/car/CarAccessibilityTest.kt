package com.geoauto.app.car

import android.os.PowerManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.pow

class CarAccessibilityTest {
    @Test
    fun primaryTimestampEnforcesAtLeast24SpForGlanceability() {
        assertTrue(MIN_PRIMARY_TIMESTAMP_SP >= 24f)
        assertEquals(24f, enforcePrimaryTimestampSp(14f))
        assertEquals(24f, enforcePrimaryTimestampSp(23.9f))
        assertEquals(28f, enforcePrimaryTimestampSp(28f))
        assertEquals(24f, enforcePrimaryTimestampSp(Float.NaN))
    }

    @Test
    fun secondaryTelemetryIsSingleLineAndBounded() {
        assertNull(sanitizeSecondaryTelemetry(null))
        assertNull(sanitizeSecondaryTelemetry("   \n\t  "))

        val multiline = "SST:\n18.2 C\t •  Wind:\t4.1 m/s"
        assertEquals("SST: 18.2 C • Wind: 4.1 m/s", sanitizeSecondaryTelemetry(multiline))

        val oversized = "A".repeat(MAX_SECONDARY_TELEMETRY_CHARS + 30)
        val bounded = sanitizeSecondaryTelemetry(oversized)!!
        assertTrue(bounded.length <= MAX_SECONDARY_TELEMETRY_CHARS)
        assertTrue(bounded.endsWith("…"))
    }

    @Test
    fun timelineStampStyleUpdatesDayAndNightFromCarPaletteWithAccessibleContrast() {
        val day = CarTimelineStampStyle.forNightMode(isDarkMode = false)
        val night = CarTimelineStampStyle.forNightMode(isDarkMode = true)

        assertFalse(day.isDarkMode)
        assertTrue(night.isDarkMode)
        assertNotEquals(day.backgroundColor, night.backgroundColor)
        assertNotEquals(day.primaryTextColor, night.primaryTextColor)
        assertEquals(GeoSweepCarPalette.IdentifyAccent.color, day.accentColor)
        assertEquals(GeoSweepCarPalette.IdentifyAccent.colorDark, night.accentColor)
        assertEquals(GeoSweepCarPalette.StaleWarning.color, day.staleStatusColor)
        assertEquals(GeoSweepCarPalette.StaleWarning.colorDark, night.staleStatusColor)
        assertEquals(GeoSweepCarPalette.NavigationCardBackground.color, day.borderColor)

        assertTrue(wcagContrastRatio(day.primaryTextColor, day.backgroundColor) >= 4.5)
        assertTrue(wcagContrastRatio(night.primaryTextColor, night.backgroundColor) >= 4.5)
    }

    @Test
    fun navigationTemplateOmitsRoutingInfoAndGatesPlaybackWhileDriving() {
        val drivingSpec = CarNavigationTemplateFactory.describe(
            identifyTitle = "Identify",
            playTitle = "Play 6h",
            pauseTitle = "Pause 6h",
            isPlaying = false,
            playbackDecision = CarPlaybackPolicy.evaluate(speedMps = 12f, isParkGearEngaged = null),
            includeMapActionStrip = true
        )

        assertFalse(drivingSpec.hasNavigationInfo)
        assertTrue(drivingSpec.includeMapActionStrip)
        assertEquals(GeoSweepCarPalette.NavigationCardBackground, drivingSpec.backgroundColor)
        assertEquals("Static (Driving)", drivingSpec.playbackAction.title)
        assertFalse(drivingSpec.playbackAction.isEnabled)
        assertTrue(drivingSpec.playbackAction.usesPauseIcon)

        val parkedPlayingSpec = CarNavigationTemplateFactory.describe(
            identifyTitle = "Identify",
            playTitle = "Play 6h",
            pauseTitle = "Pause 6h",
            isPlaying = true,
            playbackDecision = CarPlaybackPolicy.evaluate(speedMps = 0f, isParkGearEngaged = true),
            includeMapActionStrip = true
        )

        assertFalse(parkedPlayingSpec.hasNavigationInfo)
        assertEquals("Pause 6h", parkedPlayingSpec.playbackAction.title)
        assertTrue(parkedPlayingSpec.playbackAction.isEnabled)
        assertTrue(parkedPlayingSpec.playbackAction.usesPauseIcon)

        val parkedPausedSpec = CarNavigationTemplateFactory.describe(
            identifyTitle = "Identify",
            playTitle = "Play 6h",
            pauseTitle = "Pause 6h",
            isPlaying = false,
            playbackDecision = CarPlaybackPolicy.evaluate(speedMps = 0f, isParkGearEngaged = null),
            includeMapActionStrip = false
        )

        assertEquals("Play 6h", parkedPausedSpec.playbackAction.title)
        assertTrue(parkedPausedSpec.playbackAction.isEnabled)
        assertFalse(parkedPausedSpec.playbackAction.usesPauseIcon)
        assertFalse(parkedPausedSpec.includeMapActionStrip)
    }

    @Test
    fun geoCarAppServiceContainsNoRoutingInfoOrNavigationStartedMisuse() {
        val candidates = listOf(
            File("src/main/java/com/geoauto/app/car/GeoCarAppService.kt"),
            File("app/src/main/java/com/geoauto/app/car/GeoCarAppService.kt")
        )
        val sourceFile = candidates.firstOrNull { it.isFile }
            ?: error("Could not locate GeoCarAppService.kt from working dir ${File(".").absolutePath}")
        val source = sourceFile.readText()

        assertFalse(source.contains("RoutingInfo"))
        assertFalse(source.contains("Step.Builder"))
        assertFalse(source.contains("navigationStarted"))
        assertTrue(source.contains("CarToast"))
    }

    @Test
    fun renderSurfaceArbiterTracksCarSurfaceLifecycle() {
        val arbiter = RenderSurfaceArbiter()
        assertFalse(arbiter.isCarSurfaceActive.value)

        arbiter.onCarSurfaceAvailable()
        assertTrue(arbiter.isCarSurfaceActive.value)

        arbiter.onCarSurfaceDestroyed()
        assertFalse(arbiter.isCarSurfaceActive.value)
    }

    @Test
    fun thermalFpsPolicyStepsDownOnSevereAndRestoresBelowModerate() {
        assertEquals(30, CarThermalFpsPolicy.BASE_MAX_FPS)
        assertEquals(10, CarThermalFpsPolicy.THROTTLED_MAX_FPS)

        assertEquals(
            10,
            CarThermalFpsPolicy.resolveMaxFps(PowerManager.THERMAL_STATUS_SEVERE, 30)
        )
        assertEquals(
            10,
            CarThermalFpsPolicy.resolveMaxFps(PowerManager.THERMAL_STATUS_CRITICAL, 30)
        )
        assertEquals(
            10,
            CarThermalFpsPolicy.resolveMaxFps(PowerManager.THERMAL_STATUS_MODERATE, 10)
        )
        assertEquals(
            30,
            CarThermalFpsPolicy.resolveMaxFps(PowerManager.THERMAL_STATUS_MODERATE, 30)
        )
        assertEquals(
            30,
            CarThermalFpsPolicy.resolveMaxFps(PowerManager.THERMAL_STATUS_LIGHT, 10)
        )
        assertEquals(
            30,
            CarThermalFpsPolicy.resolveMaxFps(PowerManager.THERMAL_STATUS_NONE, 10)
        )
    }

    private fun wcagContrastRatio(foregroundArgb: Int, backgroundArgb: Int): Double {
        val l1 = relativeLuminance(foregroundArgb)
        val l2 = relativeLuminance(backgroundArgb)
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun relativeLuminance(argb: Int): Double {
        fun linearize(channelByte: Int): Double {
            val c = channelByte / 255.0
            return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return 0.2126 * linearize(r) + 0.7152 * linearize(g) + 0.0722 * linearize(b)
    }
}
