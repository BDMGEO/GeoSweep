package com.geoauto.app.car

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextUtils
import android.view.View
import com.geoauto.app.data.SixHourTimeline
import com.geoauto.app.temporal.PlaybackState
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max

internal class CarTimelineStampView(context: Context) : View(context) {
    private val isDarkMode =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDarkMode) 0xEB0F172A.toInt() else 0xF0F8FAFC.toInt()
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDarkMode) 0xFF334155.toInt() else 0xFFCBD5E1.toInt()
        style = Paint.Style.STROKE
    }
    private val primaryTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDarkMode) 0xFFF8FAFC.toInt() else 0xFF0F172A.toInt()
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        fontFeatureSettings = "tnum"
    }
    private val secondaryTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDarkMode) 0xFF94A3B8.toInt() else 0xFF475569.toInt()
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
        fontFeatureSettings = "tnum"
    }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDarkMode) 0xFF38BDF8.toInt() else 0xFF0369A1.toInt()
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDarkMode) 0x6694A3B8 else 0x55475569
        strokeCap = Paint.Cap.ROUND
    }
    private val liveBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDarkMode) 0x2910B981 else 0xFF0F172A.toInt()
        style = Paint.Style.FILL
    }
    private val staleBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDarkMode) 0x29F59E0B else 0xFF0F172A.toInt()
        style = Paint.Style.FILL
    }
    private val offsetBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDarkMode) 0xFF1E293B.toInt() else 0xFFE2E8F0.toInt()
        style = Paint.Style.FILL
    }
    private val statusDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDarkMode) 0xFFF8FAFC.toInt() else 0xFF0F172A.toInt()
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
        fontFeatureSettings = "tnum"
    }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDarkMode) 0x4D38BDF8 else 0x440369A1
        style = Paint.Style.FILL
    }
    private val dateFormatter = DateTimeFormatter.ofPattern(
        "MMM d, yyyy • h:mm a",
        Locale.getDefault()
    )
    private var playbackState = PlaybackState()
    private var summary = ""
    private var surfaceScale = 1f

    init {
        isClickable = false
        isFocusable = false
        contentDescription = "Six-hour timeline, loading"
    }

    fun setSurfaceDpi(dpi: Int) {
        val nextScale = (dpi.takeIf { it > 0 }?.div(160f) ?: 1f).coerceIn(0.75f, 1.5f)
        if (surfaceScale == nextScale) return
        surfaceScale = nextScale
        requestLayout()
        invalidate()
    }

    fun dp(value: Float): Int = (value * surfaceScale).toInt()

    fun setPlaybackState(state: PlaybackState) {
        playbackState = state
        contentDescription = buildDescription()
        invalidate()
    }

    fun setSummary(summary: String) {
        this.summary = summary
        contentDescription = buildDescription()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredWidth = dp(292f)
        val desiredHeight = dp(82f)
        setMeasuredDimension(
            resolveSize(desiredWidth, widthMeasureSpec),
            resolveSize(desiredHeight, heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val scale = surfaceScale
        val bounds = RectF(0f, 0f, width.toFloat(), height.toFloat())
        val radius = 12f * scale
        canvas.drawRoundRect(bounds, radius, radius, backgroundPaint)
        borderPaint.strokeWidth = scale
        canvas.drawRoundRect(bounds, radius, radius, borderPaint)

        val padding = 13f * scale
        val baseline = 23f * scale
        val timestamp = playbackState.currentTimestamp
        val displayDate = timestamp
            ?.atZone(ZoneId.systemDefault())
            ?.format(dateFormatter)
            ?: "Six-hour timeline"
        val latest = timestamp != null &&
            playbackState.timestamps.isNotEmpty() &&
            playbackState.currentFrameIndex >= playbackState.timestamps.lastIndex
        val isLive = SixHourTimeline.isLive(
            playbackState.timestamps.lastOrNull(),
            Instant.now(),
            Duration.ofMinutes(15)
        )
        val badge = when {
            timestamp == null -> "…"
            latest && isLive -> "LIVE"
            latest -> "STALE"
            else -> relativeOffset()
        }
        badgeTextPaint.textSize = 11f * scale
        val showStatusDot = latest
        val dotRadius = 2.5f * scale
        val dotGap = 4f * scale
        val dotSlot = if (showStatusDot) (dotRadius * 2f + dotGap) else 0f
        val badgeWidth = max(40f * scale, dotSlot + badgeTextPaint.measureText(badge) + 16f * scale)
        val badgeHeight = 22f * scale
        val badgeLeft = width - padding - badgeWidth
        val badgeTop = 8f * scale
        val badgeRect = RectF(badgeLeft, badgeTop, width - padding, badgeTop + badgeHeight)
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
            latest && isLive -> STATUS_LIVE_GREEN
            latest -> STATUS_STALE_AMBER
            isDarkMode -> 0xFFF8FAFC.toInt()
            else -> 0xFF0F172A.toInt()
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

        primaryTextPaint.textSize = 14f * scale
        val dateMaxWidth = max(0f, badgeLeft - padding - 8f * scale)
        val clippedDate = TextUtils.ellipsize(
            displayDate,
            android.text.TextPaint(primaryTextPaint),
            dateMaxWidth,
            TextUtils.TruncateAt.END
        ).toString()
        canvas.drawText(clippedDate, padding, baseline, primaryTextPaint)

        val lineStart = padding
        val lineEnd = width - padding
        val lineY = 49f * scale
        val progress = timelineProgress()
        trackPaint.strokeWidth = 2f * scale
        canvas.drawLine(lineStart, lineY, lineEnd, lineY, trackPaint)
        accentPaint.style = Paint.Style.STROKE
        accentPaint.strokeWidth = 2.5f * scale
        val dotX = lineStart + (lineEnd - lineStart) * progress
        canvas.drawLine(lineStart, lineY, dotX, lineY, accentPaint)
        accentPaint.style = Paint.Style.FILL

        trackPaint.strokeWidth = 1f * scale
        listOf(0f, 0.5f, 1f).forEach { fraction ->
            val x = lineStart + (lineEnd - lineStart) * fraction
            canvas.drawLine(x, lineY - 4f * scale, x, lineY + 4f * scale, trackPaint)
        }
        canvas.drawCircle(dotX, lineY, 7f * scale, haloPaint)
        canvas.drawCircle(dotX, lineY, 4f * scale, accentPaint)

        secondaryTextPaint.textSize = 9f * scale
        val labelsY = height - 7f * scale
        canvas.drawText("-6h", lineStart, labelsY, secondaryTextPaint)
        val nowWidth = secondaryTextPaint.measureText("Now")
        canvas.drawText("Now", lineEnd - nowWidth, labelsY, secondaryTextPaint)
    }

    private fun timelineProgress(): Float {
        val count = playbackState.timestamps.size
        if (count < 2) return if (count == 1) 1f else 0f
        return (playbackState.currentFrameIndex.toFloat() / (count - 1))
            .coerceIn(0f, 1f)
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
        val isLive = SixHourTimeline.isLive(
            playbackState.timestamps.lastOrNull(),
            Instant.now(),
            Duration.ofMinutes(15)
        )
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
            if (summary.isNotBlank()) append(". $summary")
        }
    }

    private companion object {
        const val STATUS_LIVE_GREEN = 0xFF10B981.toInt()
        const val STATUS_STALE_AMBER = 0xFFF59E0B.toInt()
    }
}
