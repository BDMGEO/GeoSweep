package com.geoauto.app.car

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.View
import com.geoauto.app.data.SixHourTimeline
import com.geoauto.app.temporal.PlaybackState
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max

internal const val MIN_PRIMARY_TIMESTAMP_SP = 24f
internal const val MAX_SECONDARY_TELEMETRY_CHARS = 72

internal fun enforcePrimaryTimestampSp(requestedSp: Float): Float =
    if (requestedSp.isFinite()) max(requestedSp, MIN_PRIMARY_TIMESTAMP_SP) else MIN_PRIMARY_TIMESTAMP_SP

internal fun sanitizeSecondaryTelemetry(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    val collapsed = raw
        .replace('\r', ' ')
        .replace('\n', ' ')
        .replace('\t', ' ')
        .trim()
        .replace(Regex("\\s+"), " ")
    if (collapsed.isEmpty()) return null
    return if (collapsed.length > MAX_SECONDARY_TELEMETRY_CHARS) {
        collapsed.take(MAX_SECONDARY_TELEMETRY_CHARS - 1).trimEnd() + "…"
    } else {
        collapsed
    }
}

internal fun resolvePrimaryTimestampTextSizePx(
    displayMetrics: DisplayMetrics,
    surfaceScale: Float = 1f,
    requestedSp: Float = MIN_PRIMARY_TIMESTAMP_SP
): Float {
    val clampedSp = enforcePrimaryTimestampSp(requestedSp)
    val spPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, clampedSp, displayMetrics)
    return max(spPx, clampedSp * surfaceScale)
}

internal data class CarTimelineStampStyle(
    val isDarkMode: Boolean,
    val backgroundColor: Int,
    val borderColor: Int,
    val primaryTextColor: Int,
    val secondaryTextColor: Int,
    val accentColor: Int,
    val trackColor: Int,
    val haloColor: Int,
    val liveBadgeColor: Int,
    val staleBadgeColor: Int,
    val offsetBadgeColor: Int,
    val badgeTextColor: Int,
    val liveStatusColor: Int,
    val staleStatusColor: Int
) {
    companion object {
        fun forNightMode(isDarkMode: Boolean): CarTimelineStampStyle {
            val accent = if (isDarkMode) {
                GeoSweepCarPalette.IdentifyAccent.colorDark
            } else {
                GeoSweepCarPalette.IdentifyAccent.color
            }
            val staleStatus = if (isDarkMode) {
                GeoSweepCarPalette.StaleWarning.colorDark
            } else {
                GeoSweepCarPalette.StaleWarning.color
            }
            val darkSurface = GeoSweepCarPalette.NavigationCardBackground.colorDark
            val lightBorder = GeoSweepCarPalette.NavigationCardBackground.color

            return if (isDarkMode) {
                CarTimelineStampStyle(
                    isDarkMode = true,
                    backgroundColor = withAlpha(darkSurface, 0xEB),
                    borderColor = 0xFF334155.toInt(),
                    primaryTextColor = 0xFFF8FAFC.toInt(),
                    secondaryTextColor = 0xFFCBD5E1.toInt(),
                    accentColor = accent,
                    trackColor = 0x6694A3B8,
                    haloColor = withAlpha(accent, 0x4D),
                    liveBadgeColor = 0x2910B981,
                    staleBadgeColor = withAlpha(staleStatus, 0x29),
                    offsetBadgeColor = 0xFF1E293B.toInt(),
                    badgeTextColor = 0xFFF8FAFC.toInt(),
                    liveStatusColor = 0xFF10B981.toInt(),
                    staleStatusColor = staleStatus
                )
            } else {
                CarTimelineStampStyle(
                    isDarkMode = false,
                    backgroundColor = 0xF5F8FAFC.toInt(),
                    borderColor = lightBorder,
                    primaryTextColor = 0xFF0F172A.toInt(),
                    secondaryTextColor = 0xFF334155.toInt(),
                    accentColor = accent,
                    trackColor = 0x55475569,
                    haloColor = withAlpha(accent, 0x44),
                    liveBadgeColor = 0xFF0F172A.toInt(),
                    staleBadgeColor = 0xFF0F172A.toInt(),
                    offsetBadgeColor = 0xFFE2E8F0.toInt(),
                    badgeTextColor = 0xFF0F172A.toInt(),
                    liveStatusColor = 0xFF10B981.toInt(),
                    staleStatusColor = staleStatus
                )
            }
        }

        private fun withAlpha(color: Int, alpha: Int): Int =
            (color and 0x00FFFFFF) or ((alpha and 0xFF) shl 24)
    }
}

internal class CarTimelineStampView(context: Context) : View(context) {
    private var style: CarTimelineStampStyle = CarTimelineStampStyle.forNightMode(
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    )
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.STROKE
    }
    private val primaryTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        fontFeatureSettings = "tnum"
    }
    private val secondaryTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        fontFeatureSettings = "tnum"
    }
    private val cardBounds = RectF()
    private val badgeBounds = RectF()
    private val axisTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        fontFeatureSettings = "tnum"
    }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
    }
    private val liveBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.FILL
    }
    private val staleBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.FILL
    }
    private val offsetBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.FILL
    }
    private val statusDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.FILL
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
        fontFeatureSettings = "tnum"
    }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.FILL
    }
    private val dateFormatter = DateTimeFormatter.ofPattern(
        "MMM d, yyyy • h:mm a",
        Locale.getDefault()
    )
    private var playbackState = PlaybackState()
    private var summary = ""
    private var secondaryTelemetry: String? = null
    private var surfaceScale = 1f
    private var primaryTimestampSp = MIN_PRIMARY_TIMESTAMP_SP

    init {
        isClickable = false
        isFocusable = false
        applyNightMode(style.isDarkMode)
        updatePaintTextSizes()
        contentDescription = "Six-hour timeline, loading"
    }

    val currentStyle: CarTimelineStampStyle
        get() = style

    val currentSecondaryTelemetry: String?
        get() = secondaryTelemetry

    val currentPrimaryTimestampSp: Float
        get() = primaryTimestampSp

    fun applyNightMode(isDarkMode: Boolean) {
        val nextStyle = CarTimelineStampStyle.forNightMode(isDarkMode)
        style = nextStyle
        backgroundPaint.color = nextStyle.backgroundColor
        borderPaint.color = nextStyle.borderColor
        primaryTextPaint.color = nextStyle.primaryTextColor
        secondaryTextPaint.color = nextStyle.secondaryTextColor
        axisTextPaint.color = nextStyle.secondaryTextColor
        accentPaint.color = nextStyle.accentColor
        trackPaint.color = nextStyle.trackColor
        liveBadgePaint.color = nextStyle.liveBadgeColor
        staleBadgePaint.color = nextStyle.staleBadgeColor
        offsetBadgePaint.color = nextStyle.offsetBadgeColor
        badgeTextPaint.color = nextStyle.badgeTextColor
        haloPaint.color = nextStyle.haloColor
        invalidate()
    }

    fun setPrimaryTimestampTextSizeSp(sp: Float) {
        val nextSp = enforcePrimaryTimestampSp(sp)
        if (primaryTimestampSp == nextSp) return
        primaryTimestampSp = nextSp
        updatePaintTextSizes()
        requestLayout()
        invalidate()
    }

    fun setSurfaceDpi(dpi: Int) {
        val nextScale = (dpi.takeIf { it > 0 }?.div(160f) ?: 1f).coerceIn(0.75f, 1.5f)
        if (surfaceScale == nextScale) return
        surfaceScale = nextScale
        updatePaintTextSizes()
        requestLayout()
        invalidate()
    }

    fun dp(value: Float): Int = (value * surfaceScale).toInt()

    fun setPlaybackState(state: PlaybackState) {
        if (playbackState == state) return
        playbackState = state
        contentDescription = buildDescription()
        invalidate()
    }

    fun setSummary(summary: String) {
        this.summary = summary
        setSecondaryTelemetry(summary)
    }

    fun setSecondaryTelemetry(telemetry: String?) {
        val sanitized = sanitizeSecondaryTelemetry(telemetry)
        val visibilityChanged = (secondaryTelemetry == null) != (sanitized == null)
        if (secondaryTelemetry == sanitized) {
            contentDescription = buildDescription()
            return
        }
        secondaryTelemetry = sanitized
        contentDescription = buildDescription()
        if (visibilityChanged) {
            requestLayout()
        }
        invalidate()
    }

    private fun updatePaintTextSizes() {
        primaryTextPaint.textSize = resolvePrimaryTimestampTextSizePx(
            displayMetrics = resources.displayMetrics,
            surfaceScale = surfaceScale,
            requestedSp = primaryTimestampSp
        )
        secondaryTextPaint.textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            14f,
            resources.displayMetrics
        ).coerceAtLeast(14f * surfaceScale)
        axisTextPaint.textSize = 11f * surfaceScale
        badgeTextPaint.textSize = 12f * surfaceScale
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        updatePaintTextSizes()
        val scale = surfaceScale
        val padding = 14f * scale
        val primaryFm = primaryTextPaint.fontMetrics
        val primaryHeight = primaryFm.descent - primaryFm.ascent
        val axisFm = axisTextPaint.fontMetrics
        val axisHeight = axisFm.descent - axisFm.ascent
        val timelineSectionHeight = 14f * scale + 10f * scale + axisHeight
        val telemetryHeight = if (secondaryTelemetry != null) {
            val secondaryFm = secondaryTextPaint.fontMetrics
            8f * scale + (secondaryFm.descent - secondaryFm.ascent)
        } else {
            0f
        }
        val desiredWidth = dp(396f)
        val desiredHeight = ceil(padding + primaryHeight + timelineSectionHeight + telemetryHeight + padding).toInt()
        setMeasuredDimension(
            resolveSize(desiredWidth, widthMeasureSpec),
            resolveSize(desiredHeight, heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val scale = surfaceScale
        cardBounds.set(0f, 0f, width.toFloat(), height.toFloat())
        val radius = 12f * scale
        canvas.drawRoundRect(cardBounds, radius, radius, backgroundPaint)
        borderPaint.strokeWidth = max(1f, scale)
        canvas.drawRoundRect(cardBounds, radius, radius, borderPaint)

        val padding = 14f * scale
        val primaryFm = primaryTextPaint.fontMetrics
        val primaryBaseline = padding - primaryFm.ascent
        val primaryBottom = primaryBaseline + primaryFm.descent
        val timestamp = playbackState.currentTimestamp
        val displayDate = timestamp
            ?.atZone(ZoneId.systemDefault())
            ?.format(dateFormatter)
            ?: "Six-hour timeline"
        val latest = timestamp != null &&
            playbackState.timestamps.isNotEmpty() &&
            playbackState.currentFrameIndex >= playbackState.timestamps.lastIndex
        val isLive = playbackState.timestamps.lastOrNull()?.let { newest ->
            !com.geoauto.app.temporal.StaleDataPolicy.isStale(
                dataTimestamp = newest,
                serverClock = com.geoauto.app.networking.SharedOkHttpFactory.serverClockInterceptor
            )
        } ?: false
        val badge = when {
            timestamp == null -> "…"
            latest && isLive -> "LIVE"
            latest -> "STALE"
            else -> relativeOffset()
        }
        val showStatusDot = latest
        val dotRadius = 3f * scale
        val dotGap = 4f * scale
        val dotSlot = if (showStatusDot) (dotRadius * 2f + dotGap) else 0f
        val badgeWidth = max(44f * scale, dotSlot + badgeTextPaint.measureText(badge) + 16f * scale)
        val badgeHeight = 24f * scale
        val badgeLeft = width - padding - badgeWidth
        val badgeTop = max(
            padding - 2f * scale,
            ((primaryBaseline + primaryFm.ascent + primaryBottom) - badgeHeight) / 2f
        )
        badgeBounds.set(badgeLeft, badgeTop, width - padding, badgeTop + badgeHeight)
        val badgeRect = badgeBounds
        val badgeBgPaint = when {
            latest && isLive -> liveBadgePaint
            latest -> staleBadgePaint
            else -> offsetBadgePaint
        }
        canvas.drawRoundRect(
            badgeRect,
            badgeHeight / 2f,
            badgeHeight / 2f,
            badgeBgPaint
        )
        badgeTextPaint.color = when {
            latest && isLive -> style.liveStatusColor
            latest -> style.staleStatusColor
            else -> style.badgeTextColor
        }
        if (showStatusDot) {
            statusDotPaint.color = badgeTextPaint.color
            val dotCenterX = badgeRect.left + 8f * scale + dotRadius
            canvas.drawCircle(dotCenterX, badgeRect.centerY(), dotRadius, statusDotPaint)
        }
        val textCenterX = if (showStatusDot) {
            (badgeRect.left + 8f * scale + dotSlot + badgeRect.right - 8f * scale) / 2f
        } else {
            badgeRect.centerX()
        }
        canvas.drawText(
            badge,
            textCenterX,
            badgeRect.centerY() - (badgeTextPaint.ascent() + badgeTextPaint.descent()) / 2f,
            badgeTextPaint
        )

        val dateMaxWidth = max(0f, badgeLeft - padding - 10f * scale)
        val clippedDate = TextUtils.ellipsize(
            displayDate,
            primaryTextPaint,
            dateMaxWidth,
            TextUtils.TruncateAt.END
        ).toString()
        canvas.drawText(clippedDate, padding, primaryBaseline, primaryTextPaint)

        val lineStart = padding
        val lineEnd = width - padding
        val lineY = primaryBottom + 14f * scale
        val progress = timelineProgress()
        trackPaint.strokeWidth = 2f * scale
        canvas.drawLine(lineStart, lineY, lineEnd, lineY, trackPaint)
        accentPaint.style = Paint.Style.STROKE
        accentPaint.strokeWidth = 2.5f * scale
        val dotX = lineStart + (lineEnd - lineStart) * progress
        canvas.drawLine(lineStart, lineY, dotX, lineY, accentPaint)
        accentPaint.style = Paint.Style.FILL

        trackPaint.strokeWidth = 1f * scale
        val tickTop = lineY - 4f * scale
        val tickBottom = lineY + 4f * scale
        val lineSpan = lineEnd - lineStart
        canvas.drawLine(lineStart, tickTop, lineStart, tickBottom, trackPaint)
        val midX = lineStart + lineSpan * 0.5f
        canvas.drawLine(midX, tickTop, midX, tickBottom, trackPaint)
        canvas.drawLine(lineEnd, tickTop, lineEnd, tickBottom, trackPaint)
        canvas.drawCircle(dotX, lineY, 7f * scale, haloPaint)
        canvas.drawCircle(dotX, lineY, 4f * scale, accentPaint)

        val axisFm = axisTextPaint.fontMetrics
        val labelsBaseline = lineY + 10f * scale - axisFm.ascent
        val startLabel = if (playbackState.timestamps.size >= 2) {
            val spanMin = java.time.Duration.between(
                playbackState.timestamps.first(),
                playbackState.timestamps.last()
            ).toMinutes().coerceAtLeast(1L)
            if (spanMin < 60L) "-${spanMin}m" else "-${spanMin / 60L}h"
        } else {
            "-30m"
        }
        canvas.drawText(startLabel, lineStart, labelsBaseline, axisTextPaint)
        val nowWidth = axisTextPaint.measureText("Now")
        canvas.drawText("Now", lineEnd - nowWidth, labelsBaseline, axisTextPaint)

        secondaryTelemetry?.let { telemetry ->
            val secondaryFm = secondaryTextPaint.fontMetrics
            val telemetryBaseline = labelsBaseline + axisFm.descent + 8f * scale - secondaryFm.ascent
            val maxTelemetryWidth = max(0f, width - padding * 2f)
            val clippedTelemetry = TextUtils.ellipsize(
                telemetry,
                secondaryTextPaint,
                maxTelemetryWidth,
                TextUtils.TruncateAt.END
            ).toString()
            canvas.drawText(clippedTelemetry, padding, telemetryBaseline, secondaryTextPaint)
        }
    }

    private fun timelineProgress(): Float {
        val timestamps = playbackState.timestamps
        if (timestamps.isEmpty()) return 0f
        val active = playbackState.currentTimestamp ?: return 0f
        if (timestamps.size < 2) return 1f
        val span = Duration.between(timestamps.first(), timestamps.last())
        if (span.isZero || span.isNegative) {
            return (playbackState.currentFrameIndex.toFloat() / (timestamps.size - 1))
                .coerceIn(0f, 1f)
        }
        val anchoredNow = Instant.now()
            .plusMillis(com.geoauto.app.networking.SharedOkHttpFactory.serverClockOffsetMs())
        val windowStart = anchoredNow.minus(span)
        val elapsedMs = Duration.between(windowStart, active).toMillis().toDouble()
        return (elapsedMs / span.toMillis().toDouble()).toFloat().coerceIn(0f, 1f)
    }

    private fun relativeOffset(): String {
        val current = playbackState.currentTimestamp ?: return "—"
        val latest = playbackState.timestamps.lastOrNull() ?: return "—"
        val minutes = Duration.between(current, latest).toMinutes().coerceAtLeast(0)
        return "-${minutes / 60}h %02dm".format(Locale.getDefault(), minutes % 60)
    }

    private fun buildDescription(): String {
        val timestamp = playbackState.currentTimestamp
            ?.atZone(ZoneId.systemDefault())
            ?.format(dateFormatter)
        val progress = (timelineProgress() * 100).toInt()
        val latest = playbackState.currentTimestamp != null &&
            playbackState.timestamps.isNotEmpty() &&
            playbackState.currentFrameIndex >= playbackState.timestamps.lastIndex
        val isLive = playbackState.timestamps.lastOrNull()?.let { newest ->
            !com.geoauto.app.temporal.StaleDataPolicy.isStale(
                dataTimestamp = newest,
                serverClock = com.geoauto.app.networking.SharedOkHttpFactory.serverClockInterceptor
            )
        } ?: false
        return buildString {
            append("Six-hour timeline, ")
            append(timestamp ?: "loading")
            append(", ")
            append(
                when {
                    latest && isLive -> "live"
                    latest -> "stale"
                    else -> "${relativeOffset()} from latest"
                }
            )
            append(", $progress percent")
            val detail = secondaryTelemetry ?: summary.takeIf { it.isNotBlank() }
            if (!detail.isNullOrBlank()) append(". $detail")
        }
    }
}
