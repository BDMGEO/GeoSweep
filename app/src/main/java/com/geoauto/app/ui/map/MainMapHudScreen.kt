package com.geoauto.app.ui.map

import androidx.compose.ui.res.stringResource
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.geoauto.app.R
import com.geoauto.app.config.NexradHistoryWindow
import com.geoauto.app.temporal.StaleDataPolicy
import com.geoauto.app.ui.components.HudGlassCard
import com.geoauto.app.ui.components.HudQuickSettingsPopup
import com.geoauto.app.ui.components.LiveStatusPill
import com.geoauto.app.ui.components.RadarFreshnessStatus
import com.geoauto.app.ui.map.overlays.CudDbzLegendCard
import com.geoauto.app.ui.map.overlays.HudFeedStatusHost
import com.geoauto.app.ui.map.overlays.ResolvedHudFeedStatus
import com.geoauto.app.ui.map.overlays.SignalLossChip
import com.geoauto.app.ui.map.overlays.rememberHudFeedStatusSheetState
import com.geoauto.app.ui.theme.GeoSweepMonoStyles
import com.geoauto.app.ui.theme.GeoSweepSpacing
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.ThemeMode
import java.time.Duration
import java.time.Instant
import kotlin.math.roundToInt

internal data class HudFreshnessDisplay(
    val status: RadarFreshnessStatus,
    val timestampLabel: String,
)

/**
 * Resolves the top HUD freshness status and timestamp label.
 *
 * When [RadarFreshnessStatus.STALE] is active, the label reports the age in minutes
 * of the latest available image ([latestFrameTs]) rather than the currently scrubbed
 * playback frame ([activeFrameTs]), so it stays anchored to the newest image.
 */
internal fun resolveHudFreshness(
    isOffline: Boolean,
    hasMissingLatestData: Boolean,
    activeFrameTs: Instant?,
    latestFrameTs: Instant?,
    serverClockOffsetMs: Long,
    now: Instant = Instant.now(),
    formatTime: (Instant) -> String,
): HudFreshnessDisplay {
    val latestAge = latestFrameTs?.let {
        StaleDataPolicy.ageDuration(
            dataTimestamp = it,
            deviceNow = now,
            serverClockOffsetMs = serverClockOffsetMs,
        )
    }
    val isStale = !isOffline && (latestAge == null || latestAge.toMinutes() > 5L)
    val status = when {
        isOffline -> RadarFreshnessStatus.OFFLINE
        isStale -> RadarFreshnessStatus.STALE
        else -> RadarFreshnessStatus.LIVE
    }
    val timestampLabel = when (status) {
        RadarFreshnessStatus.LIVE -> formatTime(activeFrameTs ?: now)
        RadarFreshnessStatus.STALE -> {
            if (latestAge == null) {
                if (hasMissingLatestData) "No data" else formatTime(now)
            } else {
                val ageMin = latestAge.toMinutes().coerceAtLeast(0L)
                "-${ageMin}m"
            }
        }
        RadarFreshnessStatus.OFFLINE -> activeFrameTs?.let(formatTime) ?: "Cached"
    }
    return HudFreshnessDisplay(status = status, timestampLabel = timestampLabel)
}

/**
 * Maps a playback frame index onto a normalized `0f..1f` scrubber position.
 *
 * When [anchorEnd] and [windowDuration] are provided (live real-time modes), the axis spans
 * `[anchorEnd - windowDuration, anchorEnd]` so delayed or stale frames sit at their true
 * offset left of `Now` rather than being pinned to `1f`.
 *
 * When [anchorEnd] is null (historical archive mode), falls back to `[0, totalFrames - 1]`.
 */
internal fun resolveTimelinePosition(
    timestamps: List<Instant>,
    frameIndex: Int,
    anchorEnd: Instant?,
    windowDuration: Duration?,
): Float {
    val count = timestamps.size
    if (count == 0) return 0f
    if (anchorEnd != null && windowDuration != null && !windowDuration.isZero && !windowDuration.isNegative) {
        val ts = timestamps.getOrNull(frameIndex.coerceIn(0, count - 1)) ?: return 1f
        val windowStart = anchorEnd.minus(windowDuration)
        val totalMs = windowDuration.toMillis().toDouble()
        val elapsedMs = Duration.between(windowStart, ts).toMillis().toDouble()
        return (elapsedMs / totalMs).toFloat().coerceIn(0f, 1f)
    }
    if (count == 1) return 1f
    return (frameIndex.toFloat() / (count - 1)).coerceIn(0f, 1f)
}

/**
 * Inverse of [resolveTimelinePosition]: maps a normalized `0f..1f` scrubber position back to
 * the closest frame index at or after [minPlayableIndex].
 */
internal fun resolveFrameIndexForTimelinePosition(
    position: Float,
    timestamps: List<Instant>,
    minPlayableIndex: Int,
    anchorEnd: Instant?,
    windowDuration: Duration?,
): Int {
    val count = timestamps.size
    if (count <= 0) return 0
    val safeMin = minPlayableIndex.coerceIn(0, count - 1)
    val clampedPos = position.coerceIn(0f, 1f)
    if (anchorEnd != null && windowDuration != null && !windowDuration.isZero && !windowDuration.isNegative) {
        val windowStart = anchorEnd.minus(windowDuration)
        val offsetMs = (clampedPos * windowDuration.toMillis().toDouble()).toLong()
        val target = windowStart.plusMillis(offsetMs)
        return (safeMin until count).minByOrNull { idx ->
            kotlin.math.abs(Duration.between(timestamps[idx], target).toMillis())
        } ?: (count - 1)
    }
    if (count == 1) return 0
    return (clampedPos * (count - 1)).roundToInt().coerceIn(safeMin, count - 1)
}

@Immutable
data class MainMapHudUiState(
    val freshnessStatus: RadarFreshnessStatus = RadarFreshnessStatus.LIVE,
    val timestampLabel: String = "7:55 PM",
    val isRangeRingsEnabled: Boolean = true,
    val isFollowModeActive: Boolean = true,
    val isIdentifyModeActive: Boolean = false,
    val isPlaying: Boolean = false,
    val timelinePosition: Float = 1f, // 0f = window start, 1f = Now
    val minPlayablePosition: Float = 0f, // Earliest loaded/available slice fraction
    val timelineTicks: List<String> = NexradHistoryWindow.DEFAULT.timelineTicks(),
    val canZoomIn: Boolean = true,
    val canZoomOut: Boolean = true,
    val feedStatus: ResolvedHudFeedStatus = ResolvedHudFeedStatus(
        topPillAlert = null,
        suppressedCount = 0,
        allActiveAlerts = emptyList(),
        activeRateLimitSeconds = null,
    ),
    val showCudLegend: Boolean = false,
    val isSignalLost: Boolean = false,
    val lastFixLabel: String? = null,
    val playbackSpeedLabel: String? = null,
    val isVehicleMoving: Boolean = false,
)

@Composable
@Suppress("FunctionNaming", "LongParameterList", "LongMethod", "CyclomaticComplexMethod")
fun MainMapHudScreen(
    state: MainMapHudUiState,
    onOpenLayers: () -> Unit,
    onToggleRangeRings: () -> Unit,
    onToggleIdentify: () -> Unit,
    onRecenter: () -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onTogglePlayback: () -> Unit,
    onScrubTimeline: (Float) -> Unit,
    onScrubFinished: () -> Unit,
    modifier: Modifier = Modifier,
    onRetryFeed: () -> Unit = {},
    onDismissFeedAlertKeys: (Set<String>) -> Unit = {},
    isDarkTheme: Boolean = true,
    onOpenOfflineBasemaps: () -> Unit = {},
    onOpenDiagnostics: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onStatusPillClick: () -> Unit = onOpenDiagnostics,
    onCyclePlaybackSpeed: (() -> Unit)? = null,
    themeMode: ThemeMode = ThemeMode.AUTO,
    onSelectTheme: (ThemeMode) -> Unit = {},
    nexradHistoryWindow: NexradHistoryWindow = NexradHistoryWindow.DEFAULT,
    onSelectNexradHistoryWindow: (NexradHistoryWindow) -> Unit = {},
    mapCanvasContent: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(GeoSweepThemeTokens.colors.bgCanvas),
        )
    },
    topBannerContent: (@Composable () -> Unit)? = null,
) {
    val rootView = LocalView.current
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val sideTopPadding = if (isLandscape) 8.dp else 12.dp
    var showQuickSettingsPopup by remember { mutableStateOf(false) }
    val feedSheetState = rememberHudFeedStatusSheetState()
    val hasActiveAlert = state.feedStatus.hasAnyActiveAlert
    val lastExclusionRect = remember { arrayOfNulls<Rect>(1) }

    BackHandler(enabled = showQuickSettingsPopup) {
        showQuickSettingsPopup = false
    }

    Box(modifier = modifier.fillMaxSize()) {
        // 1. Full-bleed MapLibre Native canvas
        mapCanvasContent()

        // 2. Floating HUD Chrome respecting edge-to-edge WindowInsets
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = GeoSweepSpacing.md, vertical = GeoSweepSpacing.sm),
        ) {
            // Top-center status stack (freshness pill + single-line feed status capsule + optional signal-loss chip + banners)
            // Enclosing box already applies 12.dp horizontal padding; sideRailClearance = 56.dp matches 48.dp rail + 8.dp gutter.
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                LiveStatusPill(
                    status = state.freshnessStatus,
                    timestampText = state.timestampLabel,
                    onClick = {
                        if (hasActiveAlert) {
                            feedSheetState.openSheet()
                        } else {
                            onStatusPillClick()
                        }
                    },
                )

                HudFeedStatusHost(
                    resolvedStatus = state.feedStatus,
                    isDarkTheme = isDarkTheme,
                    sheetState = feedSheetState,
                    sideRailClearance = 56.dp,
                    onRetryNow = onRetryFeed,
                    onDismissKeys = onDismissFeedAlertKeys,
                    onOpenDiagnostics = onOpenDiagnostics,
                )

                if (state.isSignalLost) {
                    SignalLossChip(
                        lastFixLabel = state.lastFixLabel,
                        modifier = Modifier.padding(horizontal = 56.dp, vertical = 2.dp),
                    )
                }

                if (topBannerContent != null) {
                    Box(modifier = Modifier.padding(horizontal = 56.dp)) {
                        topBannerContent()
                    }
                }
            }

            // Left cluster: Stacked Zoom (+ / -) with Locate Me / Recenter directly underneath
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = sideTopPadding),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                HudStackedZoomCard(
                    onZoomIn = onZoomIn,
                    onZoomOut = onZoomOut,
                    canZoomIn = state.canZoomIn,
                    canZoomOut = state.canZoomOut,
                )
                HudRailButton(
                    iconRes = R.drawable.ic_hud_recenter,
                    description = stringResource(R.string.ui_recenter_on_gps),
                    // Highlight cyan when user has panned away so they can snap back in 1 tap
                    isHighlighted = !state.isFollowModeActive,
                    stateDesc = if (state.isFollowModeActive) "Following GPS" else "Free pan",
                    onClick = onRecenter,
                )
            }

            // Right cluster: Stacked Layers + Range Rings, with Point Identify detached below
            // and horizontally aligned with Locate Me.
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = sideTopPadding),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                HudStackedLayersRingsCard(
                    isRangeRingsEnabled = state.isRangeRingsEnabled,
                    onOpenLayers = onOpenLayers,
                    onToggleRangeRings = onToggleRangeRings,
                )
                HudRailButton(
                    iconRes = R.drawable.ic_hud_identify,
                    description = stringResource(R.string.ui_point_identify_action),
                    isHighlighted = state.isIdentifyModeActive,
                    stateDesc = if (state.isIdentifyModeActive) "Active" else "Inactive",
                    onClick = onToggleIdentify,
                )
            }

            // Bottom HUD cluster: optional CUD legend (bottom-left) and timeline scrubber (bottom-center).
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(GeoSweepSpacing.md),
            ) {
                if (state.showCudLegend) {
                    CudDbzLegendCard()
                }

                // 6-hour radar timeline scrubber with Android back-gesture exclusion
                RadarTimelineScrubber(
                    isPlaying = state.isPlaying,
                    isVehicleMoving = state.isVehicleMoving,
                    position = state.timelinePosition,
                    minPlayablePosition = state.minPlayablePosition,
                    timelineTicks = state.timelineTicks,
                    timestampLabel = state.timestampLabel,
                    playbackSpeedLabel = state.playbackSpeedLabel,
                    onTogglePlayback = onTogglePlayback,
                    onScrub = onScrubTimeline,
                    onScrubFinished = onScrubFinished,
                    onCyclePlaybackSpeed = onCyclePlaybackSpeed,
                    onOpenSettings = { showQuickSettingsPopup = !showQuickSettingsPopup },
                    modifier = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { coords ->
                            if (coords.isAttached && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                val bounds = coords.boundsInWindow()
                                val left = bounds.left.roundToInt()
                                val top = bounds.top.roundToInt()
                                val right = bounds.right.roundToInt()
                                val bottom = bounds.bottom.roundToInt()
                                val previous = lastExclusionRect[0]
                                if (previous == null ||
                                    previous.left != left ||
                                    previous.top != top ||
                                    previous.right != right ||
                                    previous.bottom != bottom
                                ) {
                                    val next = Rect(left, top, right, bottom)
                                    lastExclusionRect[0] = next
                                    rootView.systemGestureExclusionRects = listOf(next)
                                }
                            }
                        },
                )
            }

            if (showQuickSettingsPopup) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { showQuickSettingsPopup = false },
                )
                HudQuickSettingsPopup(
                    onOpenOfflineBasemaps = {
                        showQuickSettingsPopup = false
                        onOpenOfflineBasemaps()
                    },
                    onOpenSettings = {
                        showQuickSettingsPopup = false
                        onOpenSettings()
                    },
                    onOpenDiagnostics = {
                        showQuickSettingsPopup = false
                        onOpenDiagnostics()
                    },
                    nexradHistoryWindow = nexradHistoryWindow,
                    onSelectNexradHistoryWindow = onSelectNexradHistoryWindow,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(bottom = 88.dp),
                )
            }
        }
    }
}

@Composable
private fun HudStackedZoomCard(
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    canZoomIn: Boolean,
    canZoomOut: Boolean,
) {
    val labelZoomIn = stringResource(R.string.hud_zoom_in)
    val labelZoomOut = stringResource(R.string.hud_zoom_out)
    val colors = GeoSweepThemeTokens.colors
    val haptics = LocalHapticFeedback.current
    Surface(
        modifier = Modifier.width(GeoSweepSpacing.minTouchTarget),
        shape = RoundedCornerShape(12.dp),
        color = colors.surfaceGlass,
        border = BorderStroke(1.dp, colors.borderSubtle),
        shadowElevation = 4.dp,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(GeoSweepSpacing.minTouchTarget)
                    .semantics { contentDescription = labelZoomIn }
                    .clickable(enabled = canZoomIn, role = Role.Button) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onZoomIn()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_hud_zoom_in),
                    contentDescription = null,
                    tint = if (canZoomIn) colors.textPrimary else colors.textSecondary.copy(alpha = 0.4f),
                    modifier = Modifier.size(20.dp),
                )
            }
            HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)
            Box(
                modifier = Modifier
                    .size(GeoSweepSpacing.minTouchTarget)
                    .semantics { contentDescription = labelZoomOut }
                    .clickable(enabled = canZoomOut, role = Role.Button) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onZoomOut()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_hud_zoom_out),
                    contentDescription = null,
                    tint = if (canZoomOut) colors.textPrimary else colors.textSecondary.copy(alpha = 0.4f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun HudStackedLayersRingsCard(
    isRangeRingsEnabled: Boolean,
    onOpenLayers: () -> Unit,
    onToggleRangeRings: () -> Unit,
) {
    val labelLayers = stringResource(R.string.hud_layers)
    val labelToggleRings = stringResource(R.string.hud_toggle_rings)
    val labelOn = stringResource(R.string.hud_on)
    val labelOff = stringResource(R.string.hud_off)
    val colors = GeoSweepThemeTokens.colors
    Surface(
        modifier = Modifier.width(GeoSweepSpacing.minTouchTarget),
        shape = RoundedCornerShape(12.dp),
        color = colors.surfaceGlass,
        border = BorderStroke(1.dp, colors.borderSubtle),
        shadowElevation = 4.dp,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(GeoSweepSpacing.minTouchTarget)
                    .semantics { contentDescription = labelLayers }
                    .clickable(role = Role.Button, onClick = onOpenLayers),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_hud_layers),
                    contentDescription = null,
                    tint = colors.textPrimary,
                    modifier = Modifier.size(22.dp),
                )
            }
            HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)
            Box(
                modifier = Modifier
                    .size(GeoSweepSpacing.minTouchTarget)
                    .semantics {
                        contentDescription = labelToggleRings
                        stateDescription = if (isRangeRingsEnabled) labelOn else labelOff
                    }
                    .clickable(role = Role.Button, onClick = onToggleRangeRings),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_hud_rings),
                    contentDescription = null,
                    tint = if (isRangeRingsEnabled) colors.accentRadar else colors.textPrimary,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun HudRailButton(
    iconRes: Int,
    description: String,
    isHighlighted: Boolean,
    onClick: () -> Unit,
    stateDesc: String? = null,
) {
    val colors = GeoSweepThemeTokens.colors
    Box(
        modifier = Modifier
            .size(GeoSweepSpacing.minTouchTarget)
            .semantics {
                contentDescription = description
                if (stateDesc != null) stateDescription = stateDesc
            }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.size(GeoSweepSpacing.hudRailButtonVisual),
            shape = RoundedCornerShape(12.dp),
            color = colors.surfaceGlass,
            border = BorderStroke(
                width = if (isHighlighted) 1.5.dp else 1.dp,
                color = if (isHighlighted) colors.accentRadar else colors.borderSubtle,
            ),
            shadowElevation = 4.dp,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = if (isHighlighted) colors.accentRadar else colors.textPrimary,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun RadarTimelineScrubber(
    isPlaying: Boolean,
    isVehicleMoving: Boolean,
    position: Float,
    minPlayablePosition: Float,
    timelineTicks: List<String>,
    timestampLabel: String,
    playbackSpeedLabel: String?,
    onTogglePlayback: () -> Unit,
    onScrub: (Float) -> Unit,
    onScrubFinished: () -> Unit,
    onCyclePlaybackSpeed: (() -> Unit)?,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val labelPause = stringResource(R.string.hud_pause)
    val labelPlay = stringResource(R.string.hud_play)
    val labelPausedMoving = stringResource(R.string.hud_paused_moving)
    val labelTimeline = stringResource(R.string.hud_timeline)
    val labelFrame = stringResource(R.string.hud_frame, timestampLabel)
    val labelSettingsAbout = stringResource(R.string.hud_settings_about)
    val colors = GeoSweepThemeTokens.colors
    val clampedMin = minPlayablePosition.coerceIn(0f, 1f)
    val clampedPosition = position.coerceIn(clampedMin, 1f)
    val latestPosition by rememberUpdatedState(clampedPosition)
    val isHistorical by remember { derivedStateOf { latestPosition < 0.98f } }
    val playbackEnabled = !isVehicleMoving
    val effectivePlaying = isPlaying && playbackEnabled

    HudGlassCard(
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier
                    .size(GeoSweepSpacing.minTouchTarget)
                    .clip(CircleShape)
                    .semantics {
                        contentDescription = if (effectivePlaying) labelPause else labelPlay
                        if (!playbackEnabled) {
                            stateDescription = labelPausedMoving
                        }
                    }
                    .clickable(enabled = playbackEnabled, role = Role.Button, onClick = onTogglePlayback),
                shape = CircleShape,
                color = colors.surfaceElevated,
                border = BorderStroke(
                    1.5.dp,
                    if (playbackEnabled) colors.accentRadar else colors.borderSubtle,
                ),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(
                            if (effectivePlaying) R.drawable.ic_hud_pause else R.drawable.ic_hud_play,
                        ),
                        contentDescription = null,
                        tint = if (playbackEnabled) colors.accentRadar else colors.textSecondary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Column(modifier = Modifier.weight(1f)) {
                    val timelineSliderState = remember {
                        SliderState(value = clampedPosition, steps = 0, trackRange = 0f..1f)
                    }
                    LaunchedEffect(clampedPosition) {
                        if (!timelineSliderState.isDragging && timelineSliderState.value != clampedPosition) {
                            timelineSliderState.value = clampedPosition
                        }
                    }
                    Slider(
                        state = timelineSliderState,
                        enabled = playbackEnabled,
                        onValueChange = { next ->
                            val clamped = next.coerceIn(clampedMin, 1f)
                            timelineSliderState.value = clamped
                            onScrub(clamped)
                        },
                        onValueChangeFinished = onScrubFinished,
                        colors = SliderDefaults.colors(
                            thumbColor = colors.accentRadar,
                            activeTrackColor = colors.accentRadar,
                            inactiveTrackColor = colors.borderSubtle,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(GeoSweepSpacing.minTouchTarget)
                            .semantics {
                                contentDescription = labelTimeline
                                stateDescription = if (playbackEnabled) {
                                    labelFrame
                                } else {
                                    labelPausedMoving
                                }
                            },
                    )
                    TimelineTickRow(
                        timelineTicks = timelineTicks,
                        isHistorical = isHistorical,
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val speedText = playbackSpeedLabel?.takeIf { it.isNotBlank() } ?: "1x"
                val speedDescription = stringResource(R.string.hud_speed, speedText)
                val speedModifier = if (onCyclePlaybackSpeed != null) {
                    Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .semantics { contentDescription = speedDescription }
                        .clickable(role = Role.Button, onClick = onCyclePlaybackSpeed)
                } else {
                    Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                }
                Box(
                    modifier = speedModifier,
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = colors.surfaceElevated,
                        border = BorderStroke(
                            1.dp,
                            if (effectivePlaying) colors.accentRadar else colors.borderSubtle,
                        ),
                    ) {
                        Text(
                            text = speedText,
                            style = GeoSweepMonoStyles.coordinateBadge,
                            color = if (effectivePlaying) colors.accentRadar else colors.textPrimary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .semantics { contentDescription = labelSettingsAbout }
                        .clickable(role = Role.Button, onClick = onOpenSettings),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_hud_settings),
                        contentDescription = null,
                        tint = colors.textPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TimelineTickRow(
    timelineTicks: List<String>,
    isHistorical: Boolean,
) {
    val colors = GeoSweepThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        timelineTicks.forEachIndexed { idx, tick ->
            Text(
                text = tick,
                style = MaterialTheme.typography.labelSmall,
                color = if (idx == timelineTicks.lastIndex && !isHistorical) {
                    colors.accentRadar
                } else {
                    colors.textSecondary
                },
            )
        }
    }
}

@Preview(name = "MainMapHud Night", showBackground = true)
@Composable
private fun MainMapHudNightPreview() {
    var pos by remember { mutableFloatStateOf(1f) }
    GeoSweepTheme(ThemeMode.NIGHT_HUD) {
        MainMapHudScreen(
            state = MainMapHudUiState(timelinePosition = pos),
            onOpenLayers = {},
            onToggleRangeRings = {},
            onToggleIdentify = {},
            onRecenter = {},
            onZoomIn = {},
            onZoomOut = {},
            onTogglePlayback = {},
            onScrubTimeline = { pos = it },
            onScrubFinished = {},
            isDarkTheme = true,
        )
    }
}

@Preview(name = "MainMapHud Daylight", showBackground = true)
@Composable
private fun MainMapHudDayPreview() {
    GeoSweepTheme(ThemeMode.DAYLIGHT) {
        MainMapHudScreen(
            state = MainMapHudUiState(
                isPlaying = true,
                timelinePosition = 0.85f,
                playbackSpeedLabel = "2x",
            ),
            onOpenLayers = {},
            onToggleRangeRings = {},
            onToggleIdentify = {},
            onRecenter = {},
            onZoomIn = {},
            onZoomOut = {},
            onTogglePlayback = {},
            onScrubTimeline = {},
            onScrubFinished = {},
            isDarkTheme = false,
        )
    }
}
