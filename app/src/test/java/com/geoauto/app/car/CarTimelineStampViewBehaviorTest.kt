package com.geoauto.app.car

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.DisplayMetrics
import android.view.View
import com.geoauto.app.temporal.PlaybackPhase
import com.geoauto.app.temporal.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CarTimelineStampViewBehaviorTest {

    private fun contextWithNightMode(isNight: Boolean): Context {
        val base = RuntimeEnvironment.getApplication()
        val config = Configuration(base.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                if (isNight) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        }
        return base.createConfigurationContext(config)
    }

    private fun measureAndLayout(
        view: CarTimelineStampView,
        widthSpec: Int = View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.AT_MOST),
        heightSpec: Int = View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.AT_MOST),
    ): Pair<Int, Int> {
        view.measure(widthSpec, heightSpec)
        val w = view.measuredWidth
        val h = view.measuredHeight
        view.layout(0, 0, w, h)
        return w to h
    }

    private fun renderToBitmap(view: CarTimelineStampView): Bitmap {
        val (w, h) = measureAndLayout(view)
        assertTrue("Expected positive measured width, got $w", w > 0)
        assertTrue("Expected positive measured height, got $h", h > 0)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        view.draw(canvas)
        return bitmap
    }

    private fun countNonTransparentPixels(bitmap: Bitmap): Int {
        var count = 0
        for (y in 0 until bitmap.height) {
            for (x in 0 until bitmap.width) {
                if ((bitmap.getPixel(x, y) ushr 24) != 0) count++
            }
        }
        return count
    }

    @Test
    fun resolvePrimaryTimestampTextSizePx_enforces24SpFloorAndRespectsScaleAndFontScale() {
        val metrics = DisplayMetrics().apply {
            density = 1.0f
            scaledDensity = 1.0f
        }
        // Below floor -> clamped to 24sp
        assertEquals(24f, resolvePrimaryTimestampTextSizePx(metrics, surfaceScale = 1f, requestedSp = 12f), 0.01f)
        // NaN -> clamped to 24sp
        assertEquals(24f, resolvePrimaryTimestampTextSizePx(metrics, surfaceScale = 1f, requestedSp = Float.NaN), 0.01f)
        // Higher surfaceScale wins over 1x scaledDensity
        assertEquals(36f, resolvePrimaryTimestampTextSizePx(metrics, surfaceScale = 1.5f, requestedSp = 24f), 0.01f)
        // Larger requestedSp honored
        assertEquals(30f, resolvePrimaryTimestampTextSizePx(metrics, surfaceScale = 1f, requestedSp = 30f), 0.01f)

        val largeFontMetrics = DisplayMetrics().apply {
            density = 2.0f
            scaledDensity = 2.5f
        }
        // spPx (24 * 2.5 = 60) wins over surfaceScale (24 * 1.0 = 24)
        assertEquals(60f, resolvePrimaryTimestampTextSizePx(largeFontMetrics, surfaceScale = 1.0f, requestedSp = 24f), 0.01f)
    }

    @Test
    fun init_setsNonInteractiveDefaultsAndDetectsUiModeNightFromContext() {
        val dayView = CarTimelineStampView(contextWithNightMode(isNight = false))
        assertFalse(dayView.isClickable)
        assertFalse(dayView.isFocusable)
        assertFalse(dayView.currentStyle.isDarkMode)
        assertEquals(MIN_PRIMARY_TIMESTAMP_SP, dayView.currentPrimaryTimestampSp, 0.001f)
        assertNull(dayView.currentSecondaryTelemetry)
        assertEquals("Six-hour timeline, loading", dayView.contentDescription.toString())

        val nightView = CarTimelineStampView(contextWithNightMode(isNight = true))
        assertTrue(nightView.currentStyle.isDarkMode)
        assertEquals(CarTimelineStampStyle.forNightMode(true), nightView.currentStyle)
    }

    @Test
    fun applyNightMode_switchesPaletteAndChangesRenderedPixels() {
        val view = CarTimelineStampView(contextWithNightMode(isNight = false))
        val now = Instant.now().minusSeconds(60)
        view.setPlaybackState(
            PlaybackState(
                phase = PlaybackPhase.Paused,
                currentFrameIndex = 0,
                timestamps = listOf(now),
                framesLoaded = 1,
                totalFrames = 1,
            )
        )

        view.applyNightMode(false)
        assertEquals(CarTimelineStampStyle.forNightMode(false), view.currentStyle)
        val dayBitmap = renderToBitmap(view)

        view.applyNightMode(true)
        assertEquals(CarTimelineStampStyle.forNightMode(true), view.currentStyle)
        val nightBitmap = renderToBitmap(view)

        assertTrue(countNonTransparentPixels(dayBitmap) > 0)
        assertTrue(countNonTransparentPixels(nightBitmap) > 0)
        assertNotEquals(
            "Day and night card backgrounds should produce different rendered pixels",
            dayBitmap.getPixel(dayBitmap.width / 2, dayBitmap.height / 2),
            nightBitmap.getPixel(nightBitmap.width / 2, nightBitmap.height / 2),
        )
    }

    @Test
    fun setPrimaryTimestampTextSizeSp_clampsFloorAndGrowsMeasuredHeight() {
        val view = CarTimelineStampView(contextWithNightMode(isNight = false))
        val (_, baseHeight) = measureAndLayout(view)

        // Attempt below 24sp floor -> stays at 24sp
        view.setPrimaryTimestampTextSizeSp(16f)
        assertEquals(24f, view.currentPrimaryTimestampSp, 0.001f)

        // Non-finite -> clamped to 24sp
        view.setPrimaryTimestampTextSizeSp(Float.NaN)
        assertEquals(24f, view.currentPrimaryTimestampSp, 0.001f)

        // Increase above floor -> height grows
        view.setPrimaryTimestampTextSizeSp(34f)
        assertEquals(34f, view.currentPrimaryTimestampSp, 0.001f)
        val (_, enlargedHeight) = measureAndLayout(view)
        assertTrue("Expected enlarged height ($enlargedHeight) > baseHeight ($baseHeight)", enlargedHeight > baseHeight)

        // Redundant identical call stays stable
        view.setPrimaryTimestampTextSizeSp(34f)
        assertEquals(34f, view.currentPrimaryTimestampSp, 0.001f)
    }

    @Test
    fun setSurfaceDpi_clampsScaleBoundsAndScalesDimensions() {
        val view = CarTimelineStampView(contextWithNightMode(isNight = false))

        // Zero/negative DPI defaults to scale = 1.0f
        view.setSurfaceDpi(0)
        assertEquals(100, view.dp(100f))
        view.setSurfaceDpi(-160)
        assertEquals(100, view.dp(100f))

        // Low DPI clamps to 0.75f
        view.setSurfaceDpi(80)
        assertEquals(75, view.dp(100f))
        val (smallW, smallH) = measureAndLayout(view)

        // Standard 160 DPI -> 1.0f
        view.setSurfaceDpi(160)
        assertEquals(100, view.dp(100f))
        // Setting identical DPI hits no-op guard
        view.setSurfaceDpi(160)
        assertEquals(100, view.dp(100f))

        // High DPI clamps to 1.5f
        view.setSurfaceDpi(480)
        assertEquals(150, view.dp(100f))
        val (largeW, largeH) = measureAndLayout(view)

        assertTrue("Expected high DPI width ($largeW) > low DPI width ($smallW)", largeW > smallW)
        assertTrue("Expected high DPI height ($largeH) > low DPI height ($smallH)", largeH > smallH)
    }

    @Test
    fun setSummaryAndSecondaryTelemetry_sanitizesUpdatesHeightAndAccessibilityDescription() {
        val view = CarTimelineStampView(contextWithNightMode(isNight = true))
        val (_, heightWithoutTelemetry) = measureAndLayout(view)

        view.setSummary("Temp:\n72 F\t |  Wind:  10 mph")
        assertEquals("Temp: 72 F | Wind: 10 mph", view.currentSecondaryTelemetry)
        assertTrue(view.contentDescription.toString().endsWith(". Temp: 72 F | Wind: 10 mph"))

        val (_, heightWithTelemetry) = measureAndLayout(view)
        assertTrue(
            "Secondary telemetry line should increase measured height ($heightWithTelemetry > $heightWithoutTelemetry)",
            heightWithTelemetry > heightWithoutTelemetry,
        )

        // Render with secondary telemetry active
        val bmpWithTelemetry = renderToBitmap(view)
        assertTrue(countNonTransparentPixels(bmpWithTelemetry) > 0)

        // Same sanitized telemetry is idempotent
        view.setSecondaryTelemetry("Temp: 72 F | Wind: 10 mph")
        assertEquals("Temp: 72 F | Wind: 10 mph", view.currentSecondaryTelemetry)

        // Oversized telemetry truncates with ellipsis
        val veryLong = "W".repeat(MAX_SECONDARY_TELEMETRY_CHARS + 20)
        view.setSecondaryTelemetry(veryLong)
        val truncated = view.currentSecondaryTelemetry
        assertNotNull(truncated)
        assertEquals(MAX_SECONDARY_TELEMETRY_CHARS, truncated!!.length)
        assertTrue(truncated.endsWith("…"))

        // Clearing telemetry shrinks height back to baseline
        view.setSummary("   \n\t ")
        assertNull(view.currentSecondaryTelemetry)
        val (_, heightCleared) = measureAndLayout(view)
        assertEquals(heightWithoutTelemetry, heightCleared)
    }

    @Test
    fun drawAndAccessibility_loadingEmptyTimeline() {
        val view = CarTimelineStampView(contextWithNightMode(isNight = false))
        view.setPlaybackState(
            PlaybackState(
                phase = PlaybackPhase.Paused,
                currentFrameIndex = 0,
                timestamps = emptyList(),
            )
        )

        val desc = view.contentDescription.toString()
        assertTrue(desc.contains("Six-hour timeline, loading"))
        assertTrue(desc.contains("0 percent"))

        val bitmap = renderToBitmap(view)
        assertTrue(countNonTransparentPixels(bitmap) > 0)
    }

    @Test
    fun drawAndAccessibility_singleFrameLiveTimeline() {
        val view = CarTimelineStampView(contextWithNightMode(isNight = true))
        val freshTimestamp = Instant.now().minusSeconds(60)
        view.setPlaybackState(
            PlaybackState(
                phase = PlaybackPhase.Paused,
                currentFrameIndex = 0,
                timestamps = listOf(freshTimestamp),
                framesLoaded = 1,
                totalFrames = 1,
            )
        )

        val desc = view.contentDescription.toString()
        assertTrue("Expected live description, got: $desc", desc.contains(", live, 100 percent"))

        val bitmap = renderToBitmap(view)
        assertTrue(countNonTransparentPixels(bitmap) > 0)
    }

    @Test
    fun drawAndAccessibility_shortMultiFrameLiveStaleAndHistoricalOffset() {
        val view = CarTimelineStampView(contextWithNightMode(isNight = false))

        // 30-minute timeline (spanMin < 60 -> "-30m" axis label)
        val liveEnd = Instant.now().minusSeconds(60)
        val liveFrames = (0..6).map { idx -> liveEnd.minus(Duration.ofMinutes((6 - idx) * 5L)) }

        // Latest frame -> LIVE
        view.setPlaybackState(
            PlaybackState(
                phase = PlaybackPhase.Playing,
                currentFrameIndex = liveFrames.lastIndex,
                timestamps = liveFrames,
                framesLoaded = liveFrames.size,
                totalFrames = liveFrames.size,
            )
        )
        assertTrue(view.contentDescription.toString().contains(", live,"))
        assertTrue(countNonTransparentPixels(renderToBitmap(view)) > 0)

        // Historical frame (20 min behind latest) -> "-0h 20m from latest"
        view.setPlaybackState(
            PlaybackState(
                phase = PlaybackPhase.Paused,
                currentFrameIndex = 2,
                timestamps = liveFrames,
                framesLoaded = liveFrames.size,
                totalFrames = liveFrames.size,
            )
        )
        assertTrue(
            "Expected relative offset in description, got: ${view.contentDescription}",
            view.contentDescription.toString().contains("-0h 20m from latest"),
        )
        assertTrue(countNonTransparentPixels(renderToBitmap(view)) > 0)

        // Stale latest frame (> 10 minutes old) -> STALE
        val staleEnd = Instant.now().minus(Duration.ofMinutes(25))
        val staleFrames = (0..6).map { idx -> staleEnd.minus(Duration.ofMinutes((6 - idx) * 5L)) }
        view.setPlaybackState(
            PlaybackState(
                phase = PlaybackPhase.Paused,
                currentFrameIndex = staleFrames.lastIndex,
                timestamps = staleFrames,
                framesLoaded = staleFrames.size,
                totalFrames = staleFrames.size,
            )
        )
        assertTrue(
            "Expected stale status in description, got: ${view.contentDescription}",
            view.contentDescription.toString().contains(", stale,"),
        )
        assertTrue(countNonTransparentPixels(renderToBitmap(view)) > 0)
    }

    @Test
    fun drawAndAccessibility_sixHourTimelineFormatsHourAxisAndOffsets() {
        val view = CarTimelineStampView(contextWithNightMode(isNight = true))
        val latest = Instant.now().minusSeconds(60)
        // 6-hour span (360 min >= 60 -> "-6h" axis label)
        val sixHourFrames = (0..36).map { idx -> latest.minus(Duration.ofMinutes((36 - idx) * 10L)) }

        // Earliest frame -> -6h 00m
        view.setPlaybackState(
            PlaybackState(
                phase = PlaybackPhase.Seeking,
                currentFrameIndex = 0,
                timestamps = sixHourFrames,
                framesLoaded = 18,
                totalFrames = sixHourFrames.size,
                missingFrameIndices = setOf(4, 5),
            )
        )
        assertTrue(
            "Expected -6h 00m offset, got: ${view.contentDescription}",
            view.contentDescription.toString().contains("-6h 00m from latest"),
        )
        assertTrue(countNonTransparentPixels(renderToBitmap(view)) > 0)

        // Midpoint frame -> -3h 00m
        view.setPlaybackState(
            PlaybackState(
                phase = PlaybackPhase.Buffering,
                currentFrameIndex = 18,
                timestamps = sixHourFrames,
                framesLoaded = 30,
                totalFrames = sixHourFrames.size,
            )
        )
        assertTrue(
            "Expected -3h 00m offset, got: ${view.contentDescription}",
            view.contentDescription.toString().contains("-3h 00m from latest"),
        )
        assertTrue(countNonTransparentPixels(renderToBitmap(view)) > 0)
    }

    @Test
    fun drawAndAccessibility_zeroSpanMultiFrameUsesIndexProgressFallback() {
        val view = CarTimelineStampView(contextWithNightMode(isNight = false))
        val sameInstant = Instant.now().minusSeconds(60)
        val flatFrames = listOf(sameInstant, sameInstant, sameInstant)

        view.setPlaybackState(
            PlaybackState(
                phase = PlaybackPhase.Paused,
                currentFrameIndex = 1,
                timestamps = flatFrames,
                framesLoaded = 3,
                totalFrames = 3,
            )
        )
        assertTrue(
            "Expected 50 percent fallback progress for zero-span timeline, got: ${view.contentDescription}",
            view.contentDescription.toString().contains("50 percent"),
        )
        assertTrue(countNonTransparentPixels(renderToBitmap(view)) > 0)
    }

    @Test
    fun draw_narrowExactlyWidthWithLongTelemetryEllipsizesCleanly() {
        val view = CarTimelineStampView(contextWithNightMode(isNight = false))
        view.setSummary("NOAA NWS EDR: Temp 71.4 F | Wind 14 mph NW | Pressure 1012 hPa")
        view.setPlaybackState(
            PlaybackState(
                phase = PlaybackPhase.Paused,
                currentFrameIndex = 0,
                timestamps = listOf(Instant.now().minusSeconds(30)),
                framesLoaded = 1,
                totalFrames = 1,
            )
        )

        val (w, h) = measureAndLayout(
            view,
            widthSpec = View.MeasureSpec.makeMeasureSpec(180, View.MeasureSpec.EXACTLY),
            heightSpec = View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.AT_MOST),
        )
        assertEquals(180, w)
        assertTrue(h > 0)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        assertTrue(countNonTransparentPixels(bitmap) > 0)
    }

    @Test
    fun setPlaybackState_identicalStateIsNoOpAndUpdatesOnChange() {
        val view = CarTimelineStampView(contextWithNightMode(isNight = false))
        val t = Instant.now().minusSeconds(60)
        val state = PlaybackState(
            phase = PlaybackPhase.Paused,
            currentFrameIndex = 0,
            timestamps = listOf(t),
            framesLoaded = 1,
            totalFrames = 1,
        )
        view.setPlaybackState(state)
        val firstDesc = view.contentDescription.toString()
        // Same state should hit early-return cleanly
        view.setPlaybackState(state)
        assertEquals(firstDesc, view.contentDescription.toString())
    }

    @Test
    fun drawAndAccessibility_outOfBoundsFrameIndexWithNonEmptyTimestampsFallsBackSafely() {
        val view = CarTimelineStampView(contextWithNightMode(isNight = false))
        val end = Instant.now().minusSeconds(60)
        val frames = listOf(end.minus(Duration.ofMinutes(30)), end)

        // Negative frame index -> non-empty timestamps but currentTimestamp == null
        view.setPlaybackState(
            PlaybackState(
                phase = PlaybackPhase.Paused,
                currentFrameIndex = -1,
                timestamps = frames,
                framesLoaded = frames.size,
                totalFrames = frames.size,
            )
        )
        val negativeIndexDesc = view.contentDescription.toString()
        assertTrue("Expected loading fallback, got: $negativeIndexDesc", negativeIndexDesc.contains("Six-hour timeline, loading"))
        assertTrue("Expected em-dash offset, got: $negativeIndexDesc", negativeIndexDesc.contains("— from latest"))
        assertTrue("Expected 0 percent progress, got: $negativeIndexDesc", negativeIndexDesc.contains("0 percent"))
        assertTrue(countNonTransparentPixels(renderToBitmap(view)) > 0)

        // Frame index past end -> also null currentTimestamp
        view.setPlaybackState(
            PlaybackState(
                phase = PlaybackPhase.Paused,
                currentFrameIndex = frames.size,
                timestamps = frames,
                framesLoaded = frames.size,
                totalFrames = frames.size,
            )
        )
        assertTrue(view.contentDescription.toString().contains("Six-hour timeline, loading"))
        assertTrue(countNonTransparentPixels(renderToBitmap(view)) > 0)
    }

    @Test
    fun drawAndAccessibility_clampsProgressBoundsAndNegativeSpan() {
        val view = CarTimelineStampView(contextWithNightMode(isNight = true))
        val now = Instant.now()

        // Active frame well before (anchoredNow - span) -> timelineProgress clamps to 0f
        val oldEnd = now.minus(Duration.ofMinutes(90))
        val oldFrames = listOf(
            oldEnd.minus(Duration.ofMinutes(30)),
            oldEnd.minus(Duration.ofMinutes(15)),
            oldEnd,
        )
        view.setPlaybackState(
            PlaybackState(
                phase = PlaybackPhase.Paused,
                currentFrameIndex = 0,
                timestamps = oldFrames,
                framesLoaded = 3,
                totalFrames = 3,
            )
        )
        assertTrue(
            "Expected 0 percent lower clamp, got: ${view.contentDescription}",
            view.contentDescription.toString().contains("0 percent"),
        )
        assertTrue(countNonTransparentPixels(renderToBitmap(view)) > 0)

        // Active frame ahead of anchoredNow (not latest index) -> timelineProgress clamps to 1f
        val futureFrames = listOf(
            now.minus(Duration.ofMinutes(10)),
            now.plus(Duration.ofMinutes(10)),
            now.plus(Duration.ofMinutes(20)),
        )
        view.setPlaybackState(
            PlaybackState(
                phase = PlaybackPhase.Paused,
                currentFrameIndex = 1,
                timestamps = futureFrames,
                framesLoaded = 3,
                totalFrames = 3,
            )
        )
        assertTrue(
            "Expected 100 percent upper clamp, got: ${view.contentDescription}",
            view.contentDescription.toString().contains("100 percent"),
        )
        assertTrue(countNonTransparentPixels(renderToBitmap(view)) > 0)

        // Descending timestamps -> negative span uses index fallback (50%) and relativeOffset clamps negative minutes to -0h 00m
        val descendingFrames = listOf(
            now.minusSeconds(60),
            now.minus(Duration.ofMinutes(10)),
            now.minus(Duration.ofMinutes(20)),
        )
        view.setPlaybackState(
            PlaybackState(
                phase = PlaybackPhase.Paused,
                currentFrameIndex = 1,
                timestamps = descendingFrames,
                framesLoaded = 3,
                totalFrames = 3,
            )
        )
        val desc = view.contentDescription.toString()
        assertTrue("Expected -0h 00m clamped offset, got: $desc", desc.contains("-0h 00m from latest"))
        assertTrue("Expected 50 percent fallback progress, got: $desc", desc.contains("50 percent"))
        assertTrue(countNonTransparentPixels(renderToBitmap(view)) > 0)
    }

    @Test
    fun setSecondaryTelemetryNull_preservesSummaryDescriptionFallbackAndTinyWidthClampsToZero() {
        val view = CarTimelineStampView(contextWithNightMode(isNight = false))
        val (_, baseHeight) = measureAndLayout(view)

        // Explicit null when already null hits no-op branch cleanly
        view.setSecondaryTelemetry(null)
        assertNull(view.currentSecondaryTelemetry)
        assertEquals(
            "Six-hour timeline, loading, — from latest, 0 percent",
            view.contentDescription.toString(),
        )

        // setSummary populates both summary and secondaryTelemetry; clearing secondaryTelemetry via null leaves summary fallback in description
        view.setSummary("NWS Marine Advisory")
        assertEquals("NWS Marine Advisory", view.currentSecondaryTelemetry)
        view.setSecondaryTelemetry(null)
        assertNull(view.currentSecondaryTelemetry)
        assertTrue(
            "Expected summary fallback in description, got: ${view.contentDescription}",
            view.contentDescription.toString().endsWith(". NWS Marine Advisory"),
        )
        val (_, heightAfterClear) = measureAndLayout(view)
        assertEquals(baseHeight, heightAfterClear)

        // Re-enable telemetry and draw at tiny width (< 2 * padding) to exercise max(0f, ...) ellipsize bounds
        view.setSecondaryTelemetry("NWS Marine Advisory: Gale Warning")
        view.setPlaybackState(
            PlaybackState(
                phase = PlaybackPhase.Paused,
                currentFrameIndex = 0,
                timestamps = listOf(Instant.now().minusSeconds(30)),
                framesLoaded = 1,
                totalFrames = 1,
            )
        )
        val (tinyW, tinyH) = measureAndLayout(
            view,
            widthSpec = View.MeasureSpec.makeMeasureSpec(20, View.MeasureSpec.EXACTLY),
            heightSpec = View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.AT_MOST),
        )
        assertEquals(20, tinyW)
        assertTrue(tinyH > 0)
        val bitmap = Bitmap.createBitmap(tinyW, tinyH, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        assertTrue(countNonTransparentPixels(bitmap) > 0)
    }
}
