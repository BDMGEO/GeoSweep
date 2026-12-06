package com.geoauto.app.car

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextUtils
import android.view.View
import com.geoauto.app.temporal.PlaybackState
import java.time.Duration
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max

internal class CarTimelineStampView(context: Context) : View(context) {
    private val isDarkMode =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDarkMode) 0xE61B2733.toInt() else 0xE6FFFFFF.toInt()
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDarkMode) 0x70FFFFFF else 0x70000000
        style = Paint.Style.STROKE
    }
    private val primaryTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDarkMode) 0xFFFFFFFF.toInt() else 0xFF18212B.toInt()
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
    }
    private val secondaryTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDarkMode) 0xBFFFFFFF.toInt() else 0xB318212B.toInt()
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
    }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDarkMode) 0xFF7DD3FC.toInt() else 0xFF087EA4.toInt()
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDarkMode) 0x75FFFFFF else 0x55000000
        strokeCap = Paint.Cap.ROUND
    }
    private val latestBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDarkMode) 0xFF1E462E.toInt() else 0xFFDDF5E5.toInt()
        style = Paint.Style.FILL
    }
    private val offsetBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDarkMode) 0x55FFFFFF.toInt() else 0x18000000
        style = Paint.Style.FILL
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDarkMode) 0xFFFFFFFF.toInt() else 0xFF18212B.toInt()
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDarkMode) 0x667DD3FC else 0x55087EA4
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
        val radius = 10f * scale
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
        val badge = if (timestamp == null) "…" else if (latest) "LIVE" else relativeOffset()
        badgeTextPaint.textSize = 11f * scale
        val badgeWidth = max(40f * scale, badgeTextPaint.measureText(badge) + 16f * scale)
        val badgeHeight = 22f * scale
        val badgeLeft = width - padding - badgeWidth
        val badgeTop = 8f * scale
        val badgeRect = RectF(badgeLeft, badgeTop, width - padding, badgeTop + badgeHeight)
        canvas.drawRoundRect(
            badgeRect,
            badgeHeight / 2f,
            badgeHeight / 2f,
            if (latest) latestBadgePaint else offsetBadgePaint
        )
        canvas.drawText(
            badge,
            badgeRect.centerX(),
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
        return buildString {
            append("Six-hour timeline, ")
            append(timestamp ?: "loading")
            append(", ")
            append(if (timestamp != null && playbackState.currentFrameIndex >= playbackState.timestamps.lastIndex) {
                "live"
            } else {
                "${relativeOffset()} from latest"
            })
            append(", $progress percent")
            if (summary.isNotBlank()) append(". $summary")
        }
    }
}
