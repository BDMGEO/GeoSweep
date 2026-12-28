package com.geoauto.app.ui

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.geoauto.app.data.SixHourTimeline
import com.geoauto.app.temporal.StaleDataPolicy
import com.geoauto.app.ui.components.HudGlassCard
import com.geoauto.app.ui.components.HudStatusPill
import com.geoauto.app.ui.theme.GeoSweepShapes
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.TelemetryNumericStyle
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/**
 * Temporal date stamp and six-hour playback timeline card.
 *
 * [timestamps] are ordered playback frames; [currentFrameIndex] selects the active frame.
 * The callback receives the closest frame index when the timeline is tapped or dragged.
 * When [embedded] is true, the card renders directly with [modifier] without full-screen
 * wrapper positioning.
 */
@Composable
fun TemporalDateStampOverlay(
    timestamps: List<Instant>,
    currentFrameIndex: Int,
    modifier: Modifier = Modifier,
    bottomOffset: Dp = 176.dp,
    staleAfter: Duration = Duration.ofMinutes(10),
    serverClockOffsetMs: Long = 0L,
    embedded: Boolean = false,
    onFrameSelected: (Int) -> Unit = {}
) {
    val validFrameIndex = currentFrameIndex.takeIf { it in timestamps.indices }
    val activeTimestamp = validFrameIndex?.let(timestamps::get)
    val latestTimestamp = timestamps.lastOrNull()
    var clockTick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(latestTimestamp) {
        while (true) {
            clockTick = System.currentTimeMillis()
            delay(30_000L)
        }
    }

    val now = remember(clockTick) { Instant.now() }
    val anchoredNow = remember(now, serverClockOffsetMs) { now.plusMillis(serverClockOffsetMs) }
    val latestIsLive = !StaleDataPolicy.isStale(
        dataTimestamp = latestTimestamp,
        deviceNow = now,
        serverClockOffsetMs = serverClockOffsetMs,
        threshold = staleAfter
    )
    val progress = remember(timestamps, validFrameIndex, anchoredNow) {
        timelineProgress(timestamps, validFrameIndex, anchoredNow)
    }
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(durationMillis = 350),
        label = "temporalTimelineProgress"
    )

    if (activeTimestamp == null || latestTimestamp == null) return

    val context = androidx.compose.ui.platform.LocalContext.current
    val is24Hour = remember(context) { android.text.format.DateFormat.is24HourFormat(context) }
    val locale = Locale.getDefault()
    val zoneId = ZoneId.systemDefault()
    val dateFormatter = remember(is24Hour, locale, zoneId) {
        val pattern = if (is24Hour) "MMM d, yyyy • HH:mm" else "MMM d, yyyy • h:mm a"
        DateTimeFormatter.ofPattern(pattern, locale).withZone(zoneId)
    }
    val localDateTime = remember(activeTimestamp, dateFormatter) {
        dateFormatter.format(activeTimestamp)
    }
    val relativeLabel = if (validFrameIndex == timestamps.lastIndex && latestIsLive) {
        "LIVE"
    } else {
        formatRelativeOffset(Duration.between(activeTimestamp, now))
    }

    val cardModifier = if (embedded) {
        modifier.widthIn(min = 180.dp, max = 340.dp)
    } else {
        Modifier
            .safeDrawingPadding()
            .padding(start = 12.dp, bottom = bottomOffset)
            .widthIn(min = 180.dp, max = 340.dp)
    }

    val cardContent: @Composable () -> Unit = {
        TemporalStampCard(
            localDateTime = localDateTime,
            relativeLabel = relativeLabel,
            latestIsLive = latestIsLive,
            animatedProgress = animatedProgress,
            timestamps = timestamps,
            anchorEnd = anchoredNow,
            onFrameSelected = onFrameSelected,
            modifier = cardModifier
        )
    }

    if (embedded) {
        cardContent()
    } else {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.BottomStart
        ) {
            cardContent()
        }
    }
}

@Composable
private fun TemporalStampCard(
    localDateTime: String,
    relativeLabel: String,
    latestIsLive: Boolean,
    animatedProgress: Float,
    timestamps: List<Instant>,
    anchorEnd: Instant,
    onFrameSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val isLargeFontScale = LocalDensity.current.fontScale >= 1.3f
    val tnumLabelLarge = MaterialTheme.typography.labelLarge
        .merge(TelemetryNumericStyle)
        .merge(TextStyle(fontFeatureSettings = "tnum"))
    val tnumLabelSmall = MaterialTheme.typography.labelSmall
        .merge(TelemetryNumericStyle)
        .merge(TextStyle(fontFeatureSettings = "tnum"))

    HudGlassCard(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = "Temporal frame $localDateTime, $relativeLabel"
        },
        shape = GeoSweepShapes.medium
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (isLargeFontScale) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = localDateTime,
                        style = tnumLabelLarge,
                        color = colors.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Clip
                    )
                    FreshnessBadge(isLive = latestIsLive)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = localDateTime,
                        modifier = Modifier.weight(1f),
                        style = tnumLabelLarge,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.size(8.dp))
                    FreshnessBadge(isLive = latestIsLive)
                }
            }
            Text(
                text = relativeLabel,
                style = tnumLabelSmall,
                color = colors.onSurfaceVariant,
                maxLines = if (isLargeFontScale) 2 else 1,
                overflow = if (isLargeFontScale) TextOverflow.Clip else TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            TimelineChart(
                progress = animatedProgress,
                timestamps = timestamps,
                anchorEnd = anchorEnd,
                relativeLabel = relativeLabel,
                onFrameSelected = onFrameSelected
            )
        }
    }
}

@Composable
private fun FreshnessBadge(isLive: Boolean) {
    val extendedColors = GeoSweepTheme.extendedColors
    val color = if (isLive) extendedColors.liveGreen else extendedColors.staleAmber
    HudStatusPill(
        text = if (isLive) "LIVE" else "STALE",
        color = color,
        showDot = true
    )
}

@Composable
private fun TimelineChart(
    progress: Float,
    timestamps: List<Instant>,
    anchorEnd: Instant,
    relativeLabel: String,
    onFrameSelected: (Int) -> Unit
) {
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.30f)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val activeColor = MaterialTheme.colorScheme.primary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val animatedProgress = progress.coerceIn(0f, 1f)

    val gestureExclusionModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        Modifier.systemGestureExclusion()
    } else {
        Modifier
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .then(gestureExclusionModifier)
                .semantics {
                    contentDescription = "Six-hour playback timeline, current position $relativeLabel"
                    stateDescription = relativeLabel
                    progressBarRangeInfo = ProgressBarRangeInfo(progress.coerceIn(0f, 1f), 0f..1f)
                    setProgress { requestedProgress ->
                        onFrameSelected(frameIndexAt(requestedProgress, timestamps, anchorEnd))
                        true
                    }
                }
                .pointerInput(timestamps, anchorEnd) {
                    detectTapGestures { point ->
                        onFrameSelected(
                            frameIndexAt(point.x / size.width, timestamps, anchorEnd)
                        )
                    }
                }
                .pointerInput(timestamps, anchorEnd) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        onFrameSelected(
                            frameIndexAt(change.position.x / size.width, timestamps, anchorEnd)
                        )
                    }
                }
        ) {
            val inset = 8.dp.toPx()
            val lineY = size.height / 2f
            val left = inset
            val right = size.width - inset
            val dotX = left + (right - left) * animatedProgress

            drawLine(
                color = trackColor,
                start = Offset(left, lineY),
                end = Offset(right, lineY),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
            listOf(0f, 0.5f, 1f).forEach { tick ->
                val x = left + (right - left) * tick
                drawLine(
                    color = trackColor,
                    start = Offset(x, lineY - 5.dp.toPx()),
                    end = Offset(x, lineY + 5.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
                )
            }
            drawLine(
                color = activeColor,
                start = Offset(left, lineY),
                end = Offset(dotX, lineY),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(
                color = activeColor.copy(alpha = 0.28f),
                radius = 9.dp.toPx(),
                center = Offset(dotX, lineY)
            )
            drawCircle(
                color = activeColor,
                radius = 5.dp.toPx(),
                center = Offset(dotX, lineY)
            )
            drawCircle(
                color = surfaceColor,
                radius = 2.dp.toPx(),
                center = Offset(dotX, lineY)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 1.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "-6h",
                style = MaterialTheme.typography.labelSmall.merge(TelemetryNumericStyle),
                color = labelColor
            )
            Text(
                text = "-3h",
                style = MaterialTheme.typography.labelSmall.merge(TelemetryNumericStyle),
                color = labelColor
            )
            Text(
                text = "Now",
                style = MaterialTheme.typography.labelSmall.merge(TelemetryNumericStyle),
                color = labelColor
            )
        }
    }
}

private fun timelineProgress(
    timestamps: List<Instant>,
    currentFrameIndex: Int?,
    anchorEnd: Instant
): Float {
    if (timestamps.isEmpty() || currentFrameIndex == null) return 1f
    val active = timestamps.getOrNull(currentFrameIndex) ?: return 1f
    val windowStart = anchorEnd.minus(Duration.ofHours(6))
    val totalWindowMillis = Duration.ofHours(6).toMillis().toDouble()
    val elapsedMillis = Duration.between(windowStart, active).toMillis().toDouble()
    return (elapsedMillis / totalWindowMillis).toFloat().coerceIn(0f, 1f)
}

private fun frameIndexAt(
    requestedProgress: Float,
    timestamps: List<Instant>,
    anchorEnd: Instant
): Int {
    if (timestamps.isEmpty()) return -1
    if (timestamps.size == 1) return 0
    val target = anchorEnd.minus(Duration.ofHours(6)).plusMillis(
        (requestedProgress.coerceIn(0f, 1f) * Duration.ofHours(6).toMillis()).toLong()
    )
    return timestamps.indices.minByOrNull { index ->
        abs(Duration.between(timestamps[index], target).toMillis())
    } ?: timestamps.lastIndex
}

private fun formatRelativeOffset(duration: Duration): String {
    val totalMinutes = abs(duration.toMinutes())
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    val sign = if (duration.isNegative) "+" else "-"
    return "$sign${hours}h ${minutes.toString().padStart(2, '0')}m"
}
