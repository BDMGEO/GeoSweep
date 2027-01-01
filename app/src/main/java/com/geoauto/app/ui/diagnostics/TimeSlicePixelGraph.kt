package com.geoauto.app.ui.diagnostics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.geoauto.app.temporal.TimeSliceDiagnostic
import com.geoauto.app.temporal.TimeSliceStatus
import kotlin.math.floor

private val TimeSliceAxisLabelStyle = TimeSliceTabularStyle.copy(fontSize = 10.sp)

/**
 * Pure hit-testing helper mapping a horizontal Canvas X coordinate to a slice index.
 */
fun mapXToSliceIndex(x: Float, totalWidth: Float, sliceCount: Int): Int {
    if (sliceCount <= 1 || totalWidth <= 0f) return 0
    val normalized = (x / totalWidth).coerceIn(0f, 0.9999f)
    return floor(normalized * sliceCount).toInt().coerceIn(0, sliceCount - 1)
}

/**
 * Top coarse strip showing the active playback window (e.g., -30m -> Now) as wide rounded
 * progress containers with individual bottom-up fill levels and warning icons on failed gaps.
 */
@Composable
fun ActiveWindowSliceStrip(
    slices: List<TimeSliceDiagnostic>,
    selectedIndex: Int,
    activePlaybackIndex: Int,
    colors: TimeSliceHealthColors,
    onSelectSlice: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    ActiveWindowSliceStrip(
        slices = slices,
        selectedIndexProvider = { selectedIndex },
        activePlaybackIndexProvider = { activePlaybackIndex },
        colors = colors,
        onSelectSlice = onSelectSlice,
        modifier = modifier,
    )
}

/**
 * Deferred-state overload of [ActiveWindowSliceStrip] that reads selection and playback
 * indices only inside the Canvas `onDraw` block to avoid recomposing during drags.
 */
@Composable
fun ActiveWindowSliceStrip(
    slices: List<TimeSliceDiagnostic>,
    selectedIndexProvider: () -> Int,
    activePlaybackIndexProvider: () -> Int,
    colors: TimeSliceHealthColors,
    onSelectSlice: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (slices.isEmpty()) return

    val summaryDesc = remember(slices) { buildStripAccessibilitySummary("Active window", slices) }
    val trianglePath = remember { Path() }

    // Chronological timelines (-30m -> Now) remain strictly LTR even in RTL locales.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .semantics { contentDescription = summaryDesc }
                    .pointerInput(slices.size) {
                        detectTapGestures { offset ->
                            onSelectSlice(mapXToSliceIndex(offset.x, size.width.toFloat(), slices.size))
                        }
                    }
                    .pointerInput(slices.size) {
                        detectHorizontalDragGestures { change, _ ->
                            onSelectSlice(mapXToSliceIndex(change.position.x, size.width.toFloat(), slices.size))
                        }
                    },
            ) {
                val selectedIndex = selectedIndexProvider()
                val activePlaybackIndex = activePlaybackIndexProvider()
                val barHeight = size.height - 8.dp.toPx()
                val gapPx = if (slices.size <= 10) 7.dp.toPx() else 3.dp.toPx()
                val radiusPx = if (slices.size <= 10) 7.dp.toPx() else 3.dp.toPx()
                val totalGap = gapPx * (slices.size - 1).coerceAtLeast(0)
                val cellWidth = ((size.width - totalGap) / slices.size).coerceAtLeast(4f)
                val innerPad = if (cellWidth >= 20f) 2.5.dp.toPx() else 1.dp.toPx()
                val corner = CornerRadius(radiusPx, radiusPx)
                val selectedStroke = Stroke(width = 2.dp.toPx())
                val defaultStroke = Stroke(width = 1.25.dp.toPx())
                val warningStroke = Stroke(
                    width = 1.6.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                )

                slices.forEachIndexed { index, slice ->
                    val left = index * (cellWidth + gapPx)
                    val borderColor = when (slice.status) {
                        TimeSliceStatus.READY -> colors.ready
                        TimeSliceStatus.LOADING -> colors.loading
                        TimeSliceStatus.PARTIAL -> colors.partial
                        TimeSliceStatus.GAP_FAILED -> colors.gap
                        TimeSliceStatus.QUEUED -> colors.trackStroke
                    }

                    // Track background
                    drawRoundRect(
                        color = if (slice.status == TimeSliceStatus.GAP_FAILED) {
                            colors.gapFillTint
                        } else {
                            colors.trackEmpty
                        },
                        topLeft = Offset(left, 0f),
                        size = Size(cellWidth, barHeight),
                        cornerRadius = corner,
                    )

                    // Inner bottom-up progress fill
                    val innerWidth = (cellWidth - innerPad * 2f).coerceAtLeast(1f)
                    val innerMaxHeight = (barHeight - innerPad * 2f).coerceAtLeast(2f)
                    val innerCorner = CornerRadius(
                        (radiusPx - innerPad).coerceAtLeast(1f),
                        (radiusPx - innerPad).coerceAtLeast(1f),
                    )

                    when (slice.status) {
                        TimeSliceStatus.READY -> {
                            drawRoundRect(
                                color = colors.ready,
                                topLeft = Offset(left + innerPad, innerPad),
                                size = Size(innerWidth, innerMaxHeight),
                                cornerRadius = innerCorner,
                            )
                        }
                        TimeSliceStatus.LOADING -> {
                            val frac = slice.loadProgress.coerceIn(0.18f, 1f)
                            val fillH = (innerMaxHeight * frac).coerceAtLeast(4f)
                            drawRoundRect(
                                color = colors.loading,
                                topLeft = Offset(left + innerPad, barHeight - innerPad - fillH),
                                size = Size(innerWidth, fillH),
                                cornerRadius = innerCorner,
                            )
                        }
                        TimeSliceStatus.PARTIAL -> {
                            val frac = slice.loadProgress.coerceIn(0.35f, 0.92f)
                            val fillH = (innerMaxHeight * frac).coerceAtLeast(6f)
                            drawRoundRect(
                                color = colors.partial,
                                topLeft = Offset(left + innerPad, barHeight - innerPad - fillH),
                                size = Size(innerWidth, fillH),
                                cornerRadius = innerCorner,
                            )
                        }
                        TimeSliceStatus.GAP_FAILED -> {
                            if (cellWidth >= 22f) {
                                drawWarningTriangle(
                                    path = trianglePath,
                                    center = Offset(left + cellWidth / 2f, barHeight / 2f),
                                    sideLength = (cellWidth * 0.42f).coerceIn(10f, 18.dp.toPx()),
                                    color = colors.gap,
                                    stroke = warningStroke,
                                )
                            } else {
                                drawRoundRect(
                                    color = colors.gap,
                                    topLeft = Offset(left + innerPad, innerPad),
                                    size = Size(innerWidth, innerMaxHeight),
                                    cornerRadius = innerCorner,
                                )
                            }
                        }
                        TimeSliceStatus.QUEUED -> {
                            val stubH = (innerMaxHeight * 0.10f).coerceAtLeast(2f)
                            drawRoundRect(
                                color = colors.queuedStub.copy(alpha = 0.65f),
                                topLeft = Offset(left + innerPad, barHeight - innerPad - stubH),
                                size = Size(innerWidth, stubH),
                                cornerRadius = innerCorner,
                            )
                        }
                    }

                    // Card border (thickened highlight on inspected cell)
                    val isSelected = index == selectedIndex
                    drawRoundRect(
                        color = if (isSelected) colors.selectionOutline else borderColor.copy(alpha = 0.85f),
                        topLeft = Offset(left, 0f),
                        size = Size(cellWidth, barHeight),
                        cornerRadius = corner,
                        style = if (isSelected) selectedStroke else defaultStroke,
                    )

                    // Active playback playhead dot directly under matching frame
                    if (index == activePlaybackIndex) {
                        drawCircle(
                            color = colors.activePlayheadDot,
                            radius = 2.5.dp.toPx(),
                            center = Offset(left + cellWidth / 2f, barHeight + 5.dp.toPx()),
                        )
                    }
                }
            }

            // Axis Labels: show every label when <= 8 slices, otherwise show evenly spaced anchors
            ActiveWindowAxisLabels(slices = slices, colors = colors)
        }
    }
}

@Composable
private fun ActiveWindowAxisLabels(
    slices: List<TimeSliceDiagnostic>,
    colors: TimeSliceHealthColors,
) {
    if (slices.size <= 8) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            slices.forEach { slice ->
                Text(
                    text = slice.relativeLabel,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = TimeSliceAxisLabelStyle,
                    color = colors.textSecondary,
                    maxLines = 1,
                )
            }
        }
    } else {
        val mid = slices[slices.size / 2].relativeLabel
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = slices.first().relativeLabel,
                style = TimeSliceAxisLabelStyle,
                color = colors.textSecondary,
            )
            Text(
                text = mid,
                style = TimeSliceAxisLabelStyle,
                color = colors.textSecondary,
            )
            Text(
                text = slices.last().relativeLabel,
                style = TimeSliceAxisLabelStyle,
                color = colors.textSecondary,
            )
        }
    }
}

/**
 * Bottom high-density strip rendering up to 72 five-minute scans (6h archive) as individual
 * vertical pixel columns inside a single Compose Canvas (NASA POWER / GitHub status pattern).
 */
@Composable
@Suppress("FunctionNaming", "LongParameterList")
fun HistoryPixelCellStrip(
    slices: List<TimeSliceDiagnostic>,
    selectedIndex: Int,
    activePlaybackIndex: Int,
    colors: TimeSliceHealthColors,
    onSelectSlice: (Int) -> Unit,
    modifier: Modifier = Modifier,
    barHeight: Dp = 32.dp,
) {
    HistoryPixelCellStrip(
        slices = slices,
        selectedIndexProvider = { selectedIndex },
        activePlaybackIndexProvider = { activePlaybackIndex },
        colors = colors,
        onSelectSlice = onSelectSlice,
        barHeight = barHeight,
        modifier = modifier,
    )
}

/**
 * Deferred-state overload of [HistoryPixelCellStrip] that reads selection and playback
 * indices only inside the Canvas `onDraw` block to avoid recomposing during drags.
 */
@Composable
@Suppress("FunctionNaming", "LongParameterList", "LongMethod")
fun HistoryPixelCellStrip(
    slices: List<TimeSliceDiagnostic>,
    selectedIndexProvider: () -> Int,
    activePlaybackIndexProvider: () -> Int,
    colors: TimeSliceHealthColors,
    onSelectSlice: (Int) -> Unit,
    modifier: Modifier = Modifier,
    barHeight: Dp = 32.dp,
) {
    if (slices.isEmpty()) return

    val summaryDesc = remember(slices) { buildStripAccessibilitySummary("6-hour scan history", slices) }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(barHeight + 7.dp)
                    .semantics { contentDescription = summaryDesc }
                    .pointerInput(slices.size) {
                        detectTapGestures { offset ->
                            onSelectSlice(mapXToSliceIndex(offset.x, size.width.toFloat(), slices.size))
                        }
                    }
                    .pointerInput(slices.size) {
                        detectHorizontalDragGestures { change, _ ->
                            onSelectSlice(mapXToSliceIndex(change.position.x, size.width.toFloat(), slices.size))
                        }
                    },
            ) {
                val selectedIndex = selectedIndexProvider()
                val activePlaybackIndex = activePlaybackIndexProvider()
                val drawHeight = barHeight.toPx()
                val gapPx = if (slices.size > 48) 1.5.dp.toPx() else 2.5.dp.toPx()
                val totalGap = gapPx * (slices.size - 1).coerceAtLeast(0)
                val cellWidth = ((size.width - totalGap) / slices.size).coerceAtLeast(1.5f)
                val radiusPx = (cellWidth * 0.35f).coerceIn(0.75f, 2.dp.toPx())
                val corner = CornerRadius(radiusPx, radiusPx)
                val selectedStroke = Stroke(width = 1.5.dp.toPx())

                slices.forEachIndexed { index, slice ->
                    val left = index * (cellWidth + gapPx)

                    // Fixed-height dark track slot
                    drawRoundRect(
                        color = colors.trackEmpty,
                        topLeft = Offset(left, 0f),
                        size = Size(cellWidth, drawHeight),
                        cornerRadius = corner,
                    )

                    val fillColor: Color
                    val fillFraction: Float
                    when (slice.status) {
                        TimeSliceStatus.READY -> {
                            fillColor = colors.ready
                            fillFraction = 1f
                        }
                        TimeSliceStatus.LOADING -> {
                            fillColor = colors.loading
                            fillFraction = slice.loadProgress.coerceIn(0.20f, 1f)
                        }
                        TimeSliceStatus.PARTIAL -> {
                            fillColor = colors.partial
                            fillFraction = slice.loadProgress.coerceIn(0.40f, 0.92f)
                        }
                        TimeSliceStatus.GAP_FAILED -> {
                            fillColor = colors.gap
                            fillFraction = 1f
                        }
                        TimeSliceStatus.QUEUED -> {
                            fillColor = colors.queuedStub.copy(alpha = 0.55f)
                            fillFraction = 0.14f
                        }
                    }

                    val fillH = (drawHeight * fillFraction).coerceAtLeast(2f)
                    drawRoundRect(
                        color = fillColor,
                        topLeft = Offset(left, drawHeight - fillH),
                        size = Size(cellWidth, fillH),
                        cornerRadius = corner,
                    )

                    // Inspected slice outline
                    if (index == selectedIndex) {
                        drawRoundRect(
                            color = colors.selectionOutline,
                            topLeft = Offset(left - 0.75f, -0.75f),
                            size = Size(cellWidth + 1.5f, drawHeight + 1.5f),
                            cornerRadius = corner,
                            style = selectedStroke,
                        )
                    }

                    // Active map scrubber position indicator underneath
                    if (index == activePlaybackIndex) {
                        drawCircle(
                            color = colors.activePlayheadDot,
                            radius = 2.dp.toPx(),
                            center = Offset(left + cellWidth / 2f, drawHeight + 4.5.dp.toPx()),
                        )
                    }
                }
            }

            // Hourly axis labels (-6h .. -1h .. Now)
            val axisLabels = remember(slices.size) {
                if (slices.size >= 60) {
                    listOf("-6h", "-5h", "-4h", "-3h", "-2h", "-1h", "Now")
                } else {
                    listOf(
                        slices.first().relativeLabel,
                        slices[slices.size / 2].relativeLabel,
                        slices.last().relativeLabel,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                axisLabels.forEach { label ->
                    Text(
                        text = label,
                        style = TimeSliceAxisLabelStyle,
                        color = colors.textSecondary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawWarningTriangle(
    path: Path,
    center: Offset,
    sideLength: Float,
    color: Color,
    stroke: Stroke,
) {
    val halfW = sideLength / 2f
    val height = sideLength * 0.866f
    val topY = center.y - height * 0.55f
    val bottomY = center.y + height * 0.45f

    path.reset()
    path.moveTo(center.x, topY)
    path.lineTo(center.x + halfW, bottomY)
    path.lineTo(center.x - halfW, bottomY)
    path.close()
    drawPath(
        path = path,
        color = color,
        style = stroke,
    )

    // Exclamation vertical stroke + dot
    val lineTop = topY + height * 0.34f
    val lineBottom = bottomY - height * 0.30f
    drawLine(
        color = color,
        start = Offset(center.x, lineTop),
        end = Offset(center.x, lineBottom),
        strokeWidth = 1.5.dp.toPx(),
        cap = StrokeCap.Round,
    )
    drawCircle(
        color = color,
        radius = 1.dp.toPx(),
        center = Offset(center.x, bottomY - height * 0.14f),
    )
}

private fun buildStripAccessibilitySummary(
    prefix: String,
    slices: List<TimeSliceDiagnostic>,
): String {
    val ready = slices.count { it.status == TimeSliceStatus.READY }
    val loading = slices.count { it.status == TimeSliceStatus.LOADING }
    val gaps = slices.count { it.isGapOrPartial }
    return "$prefix: ${slices.size} slices, $ready ready, $loading loading, $gaps gaps"
}
