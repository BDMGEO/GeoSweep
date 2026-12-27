package com.geoauto.app.ui.diagnostics

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.geoauto.app.R
import com.geoauto.app.temporal.TimeSliceDiagnostic
import com.geoauto.app.temporal.TimeSliceHealthUiState
import com.geoauto.app.temporal.TimeSliceStatus
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.NightBgCanvas
import java.util.Locale

/**
 * Top-level Diagnostics card displaying per-slice radar coverage, active-window vertical
 * tile-load progress, 6-hour 72-slice pixel history, and a tap/drag slice inspector.
 *
 * Place directly above the "Network & Transport" card inside DiagnosticsSheet.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimeSliceHealthCard(
    state: TimeSliceHealthUiState,
    onRetrySlice: (TimeSliceDiagnostic) -> Unit,
    onRetryAllGaps: () -> Unit,
    modifier: Modifier = Modifier,
    isDarkHud: Boolean = GeoSweepThemeTokens.colors.bgCanvas == NightBgCanvas,
) {
    val colors = TimeSliceHealthPalette.current(isDarkHud)
    val allSlices = state.allSlices

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = colors.cardSurface,
        border = BorderStroke(1.dp, colors.border),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 1. Header Row: Title + Active Layer Subtitle + Live/Stale Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.diag_time_slice_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = stringResource(
                            R.string.diag_time_slice_subtitle_format,
                            state.layerTitle,
                            state.cadenceMinutes,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(10.dp))
                FreshnessBadgePill(
                    label = state.statusPillLabel,
                    isStale = state.isStale,
                    colors = colors,
                )
            }

            if (allSlices.isEmpty()) {
                Text(
                    text = stringResource(R.string.diag_time_slice_empty_layer),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
                return@Column
            }

            val defaultSelection = remember(allSlices) {
                val latestGap = allSlices.indexOfLast { it.isGapOrPartial }
                if (latestGap >= 0) latestGap else allSlices.lastIndex
            }
            var selectedHistoryIndex by remember(allSlices.size) { mutableIntStateOf(defaultSelection) }
            val clampedHistoryIndex = selectedHistoryIndex.coerceIn(0, allSlices.lastIndex)
            val selectedSlice = allSlices[clampedHistoryIndex]

            val selectedActiveIndex = state.activeWindowSlices.indexOfFirst {
                it.epochMillis == selectedSlice.epochMillis
            }

            // 2. Inset 3-Column KPI Strip (NASA POWER pattern)
            KpiMetricsStrip(
                coveragePercent = state.activeCoveragePercent,
                readyCount = state.readyHistoryCount,
                gapCount = state.totalGapCount,
                averageLoadSeconds = state.averageLoadSeconds,
                colors = colors,
            )

            // 3. Active Window Strip (-30m -> Now)
            if (state.activeWindowSlices.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(
                            R.string.diag_time_slice_active_window_format,
                            state.activeWindowStartLabel,
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = colors.textPrimary,
                    )
                    ActiveWindowSliceStrip(
                        slices = state.activeWindowSlices,
                        selectedIndex = selectedActiveIndex,
                        activePlaybackIndex = state.activeWindowFrameIndex,
                        colors = colors,
                        onSelectSlice = { activeIdx ->
                            val tappedEpoch = state.activeWindowSlices[activeIdx].epochMillis
                            val mappedIdx = allSlices.indexOfFirst { it.epochMillis == tappedEpoch }
                            if (mappedIdx >= 0) selectedHistoryIndex = mappedIdx
                        },
                    )
                }
            }

            // 4. 6-Hour History Pixel-Cell Graph (72 slices)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(
                        R.string.diag_time_slice_history_header_format,
                        allSlices.size,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = colors.textPrimary,
                )
                HistoryPixelCellStrip(
                    slices = allSlices,
                    selectedIndex = clampedHistoryIndex,
                    activePlaybackIndex = state.activeHistoryFrameIndex,
                    colors = colors,
                    onSelectSlice = { idx -> selectedHistoryIndex = idx },
                )
            }

            // 5. Pinned Selected-Slice Inspector Box
            SelectedSliceInspectorBox(
                slice = selectedSlice,
                colors = colors,
                onRetrySlice = { onRetrySlice(selectedSlice) },
            )

            // 6. Legend + Optional Bulk Retry Gaps Button (FlowRow reflows cleanly at 2.0x font scale)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SliceLegendDot(stringResource(R.string.diag_time_slice_legend_ready), colors.ready, colors.textSecondary)
                    SliceLegendDot(stringResource(R.string.diag_time_slice_legend_loading), colors.loading, colors.textSecondary)
                    SliceLegendDot(stringResource(R.string.diag_time_slice_legend_partial), colors.partial, colors.textSecondary)
                    SliceLegendDot(stringResource(R.string.diag_time_slice_legend_gap), colors.gap, colors.textSecondary)
                }

                if (state.totalGapCount > 0) {
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = onRetryAllGaps,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .defaultMinSize(minHeight = 36.dp),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        border = BorderStroke(1.dp, colors.loading.copy(alpha = 0.65f)),
                    ) {
                        Text(
                            text = stringResource(R.string.diag_time_slice_retry_gaps_format, state.totalGapCount),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.loading,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KpiMetricsStrip(
    coveragePercent: Int,
    readyCount: Int,
    gapCount: Int,
    averageLoadSeconds: Float?,
    colors: TimeSliceHealthColors,
) {
    val coverageColor = when {
        coveragePercent >= 85 -> colors.ready
        coveragePercent >= 50 -> colors.partial
        else -> colors.gap
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = colors.insetSurface,
        border = BorderStroke(1.dp, colors.subtleDivider),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(vertical = 10.dp, horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KpiCell(
                label = stringResource(R.string.diag_time_slice_kpi_coverage),
                modifier = Modifier.weight(1f),
                labelColor = colors.textSecondary,
            ) {
                Text(
                    text = "$coveragePercent%",
                    style = TimeSliceTabularStyle.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = coverageColor,
                    maxLines = 1,
                )
            }

            VerticalDivider(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(vertical = 4.dp),
                color = colors.subtleDivider,
            )

            KpiCell(
                label = stringResource(R.string.diag_time_slice_kpi_ready_gaps),
                modifier = Modifier.weight(1f),
                labelColor = colors.textSecondary,
            ) {
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = colors.textPrimary)) {
                            append("$readyCount")
                        }
                        withStyle(SpanStyle(color = colors.textSecondary)) {
                            append(" / ")
                        }
                        withStyle(
                            SpanStyle(
                                color = if (gapCount > 0) colors.gap else colors.ready,
                            ),
                        ) {
                            append("$gapCount")
                        }
                    },
                    style = TimeSliceTabularStyle.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
            }

            VerticalDivider(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(vertical = 4.dp),
                color = colors.subtleDivider,
            )

            KpiCell(
                label = stringResource(R.string.diag_time_slice_kpi_avg_load),
                modifier = Modifier.weight(1f),
                labelColor = colors.textSecondary,
            ) {
                Text(
                    text = averageLoadSeconds?.let { String.format(Locale.US, "%.2f s", it) } ?: "—",
                    style = TimeSliceTabularStyle.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = colors.textPrimary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun KpiCell(
    label: String,
    labelColor: Color,
    modifier: Modifier = Modifier,
    valueContent: @Composable () -> Unit,
) {
    Column(
        modifier = modifier.padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        valueContent()
    }
}

@Composable
private fun SelectedSliceInspectorBox(
    slice: TimeSliceDiagnostic,
    colors: TimeSliceHealthColors,
    onRetrySlice: () -> Unit,
) {
    val accent = when (slice.status) {
        TimeSliceStatus.READY -> colors.ready
        TimeSliceStatus.LOADING -> colors.loading
        TimeSliceStatus.PARTIAL -> colors.partial
        TimeSliceStatus.GAP_FAILED -> colors.gap
        TimeSliceStatus.QUEUED -> colors.queuedStub
    }

    val loadLabel = if (slice.isPrimarilyCached) {
        stringResource(R.string.diag_time_slice_cached_format, slice.loadPercent)
    } else {
        stringResource(R.string.diag_time_slice_loaded_format, slice.loadPercent)
    }
    val speedLabel = slice.loadDurationMs?.let {
        String.format(Locale.US, "%.2f s", it / 1000f)
    } ?: "—"

    val statusLine = when (slice.status) {
        TimeSliceStatus.READY -> if (slice.isPrimarilyCached) {
            stringResource(R.string.diag_time_slice_status_ready_cached)
        } else {
            stringResource(R.string.diag_time_slice_status_ready_live)
        }
        TimeSliceStatus.LOADING -> stringResource(R.string.diag_time_slice_status_loading)
        TimeSliceStatus.QUEUED -> stringResource(R.string.diag_time_slice_status_queued)
        TimeSliceStatus.PARTIAL, TimeSliceStatus.GAP_FAILED -> {
            slice.formattedErrorDetail() ?: "Incomplete radar scan"
        }
    }

    val retryA11y = stringResource(R.string.diag_time_slice_a11y_retry_slice, slice.relativeLabel)
    val canRetry = slice.status == TimeSliceStatus.GAP_FAILED ||
        slice.status == TimeSliceStatus.PARTIAL ||
        slice.status == TimeSliceStatus.QUEUED

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = colors.insetSurface,
        border = BorderStroke(1.dp, colors.subtleDivider),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(2.dp))
                    .background(accent),
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(
                        R.string.diag_time_slice_selected_format,
                        slice.relativeLabel,
                        slice.utcWindowLabel,
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                Text(
                    text = "${stringResource(R.string.diag_time_slice_tiles_format, slice.loadedTiles, slice.totalTiles)}  ·  $loadLabel  ·  $speedLabel",
                    style = TimeSliceTabularStyle.copy(fontSize = 12.sp),
                    color = colors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.diag_time_slice_status_prefix, statusLine),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (slice.isGapOrPartial) colors.gap else colors.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    if (canRetry) {
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = onRetrySlice,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .defaultMinSize(minHeight = 36.dp)
                                .semantics {
                                    contentDescription = retryA11y
                                },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            border = BorderStroke(1.dp, colors.border),
                        ) {
                            Text(
                                text = stringResource(R.string.diag_time_slice_retry),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FreshnessBadgePill(
    label: String,
    isStale: Boolean,
    colors: TimeSliceHealthColors,
) {
    val tint = if (isStale) colors.partial else colors.ready
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = tint.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.50f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(tint),
            )
            Text(
                text = label,
                style = TimeSliceTabularStyle.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = tint,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SliceLegendDot(
    label: String,
    dotColor: Color,
    textColor: Color,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = textColor,
        )
    }
}
