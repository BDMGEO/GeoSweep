package com.geoauto.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import com.geoauto.app.data.SixHourTimeline
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/**
 * Bottom-left temporal date stamp and six-hour playback timeline.
 *
 * [timestamps] are ordered playback frames; [currentFrameIndex] selects the active frame.
 * The callback receives the closest frame index when the timeline is tapped or dragged.
 */
@Composable
fun TemporalDateStampOverlay(
    timestamps: List<Instant>,
    currentFrameIndex: Int,
    modifier: Modifier = Modifier,
    bottomOffset: Dp = 176.dp,
    staleAfter: Duration = Duration.ofMinutes(10),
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
    val latestIsLive = SixHourTimeline.isLive(latestTimestamp, now, staleAfter)
    val progress = remember(timestamps, validFrameIndex) {
        timelineProgress(timestamps, validFrameIndex)
    }
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(durationMillis = 350),
        label = "temporalTimelineProgress"
    )

    if (activeTimestamp == null || latestTimestamp == null) return

    val localDateTime = remember(activeTimestamp) {
        DateTimeFormatter.ofPattern("MMM d, yyyy • h:mm a", Locale.getDefault())
            .withZone(ZoneId.systemDefault())
            .format(activeTimestamp)
    }
    val utcDateTime = remember(activeTimestamp) {
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'", Locale.ROOT)
            .withZone(ZoneId.of("UTC"))
            .format(activeTimestamp)
    }
    val relativeLabel = if (validFrameIndex == timestamps.lastIndex && latestIsLive) {
        "LIVE"
    } else {
        formatRelativeOffset(Duration.between(activeTimestamp, now))
    }
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.BottomStart
    ) {
        Surface(
            modifier = Modifier
                .safeDrawingPadding()
                .padding(start = 12.dp, bottom = bottomOffset)
                .widthIn(max = 320.dp),
            shape = shape,
            color = colors.surface.copy(alpha = 0.91f),
            border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.14f)),
            shadowElevation = 4.dp
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = localDateTime,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.onSurface,
                        maxLines = 1
                    )
                    Spacer(Modifier.size(8.dp))
                    FreshnessBadge(isLive = latestIsLive)
                }
                Text(
                    text = relativeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
                Text(
                    text = utcDateTime,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
                Spacer(Modifier.height(2.dp))
                TimelineChart(
                    progress = animatedProgress,
                    timestamps = timestamps,
                    latestTimestamp = latestTimestamp,
                    onFrameSelected = onFrameSelected
                )
            }
        }
    }
}

@Composable
private fun FreshnessBadge(isLive: Boolean) {
    val color = if (isLive) {
        MaterialTheme.colorScheme.tertiary
    } else {
        MaterialTheme.colorScheme.error
    }
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 7.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Spacer(
            Modifier
                .size(6.dp)
                .background(color, CircleShape)
        )
        Text(
            text = if (isLive) "LIVE" else "STALE",
            style = MaterialTheme.typography.labelSmall,
            color = color,
            maxLines = 1
        )
    }
}

@Composable
private fun TimelineChart(
    progress: Float,
    timestamps: List<Instant>,
    latestTimestamp: Instant,
    onFrameSelected: (Int) -> Unit
) {
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.30f)
    val activeColor = MaterialTheme.colorScheme.primary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val animatedProgress = progress.coerceIn(0f, 1f)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp)
            .pointerInput(timestamps, latestTimestamp) {
                detectTapGestures { point ->
                    onFrameSelected(
                        frameIndexAt(point.x / size.width, timestamps, latestTimestamp)
                    )
                }
            }
            .pointerInput(timestamps, latestTimestamp) {
                detectDragGestures { change, _ ->
                    change.consume()
                    onFrameSelected(
                        frameIndexAt(change.position.x / size.width, timestamps, latestTimestamp)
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
        Text("-6h", style = MaterialTheme.typography.labelSmall, color = trackColor)
        Text("Now", style = MaterialTheme.typography.labelSmall, color = trackColor)
    }
}

private fun timelineProgress(
    timestamps: List<Instant>,
    currentFrameIndex: Int?
): Float {
    if (timestamps.size < 2 || currentFrameIndex == null) return 1f
    val active = timestamps[currentFrameIndex]
    val latest = timestamps.last()
    val windowStart = latest.minus(Duration.ofHours(6))
    val totalWindowMillis = Duration.ofHours(6).toMillis().toDouble()
    val elapsedMillis = Duration.between(windowStart, active).toMillis().toDouble()
    return (elapsedMillis / totalWindowMillis).toFloat().coerceIn(0f, 1f)
}

private fun frameIndexAt(
    requestedProgress: Float,
    timestamps: List<Instant>,
    latestTimestamp: Instant
): Int {
    if (timestamps.isEmpty()) return -1
    if (timestamps.size == 1) return 0
    val target = latestTimestamp.minus(Duration.ofHours(6)).plusMillis(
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
