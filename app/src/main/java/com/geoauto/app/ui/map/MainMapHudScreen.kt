package com.geoauto.app.ui.map

import android.graphics.Rect
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.geoauto.app.R
import com.geoauto.app.ui.components.HudGlassCard
import com.geoauto.app.ui.components.LiveStatusPill
import com.geoauto.app.ui.components.RadarFreshnessStatus
import com.geoauto.app.ui.components.SlimZoomPill
import com.geoauto.app.ui.map.overlays.CudDbzLegendCard
import com.geoauto.app.ui.map.overlays.RateLimitBackoffChip
import com.geoauto.app.ui.map.overlays.SignalLossChip
import com.geoauto.app.ui.theme.GeoSweepMonoStyles
import com.geoauto.app.ui.theme.GeoSweepSpacing
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.ThemeMode
import kotlin.math.roundToInt

data class MainMapHudUiState(
    val freshnessStatus: RadarFreshnessStatus = RadarFreshnessStatus.LIVE,
    val timestampLabel: String = "7:55 PM",
    val isRangeRingsEnabled: Boolean = true,
    val isFollowModeActive: Boolean = true,
    val isIdentifyModeActive: Boolean = false,
    val isPlaying: Boolean = false,
    val timelinePosition: Float = 1f, // 0f = window start, 1f = Now
    val minPlayablePosition: Float = 0f, // Earliest loaded/available slice fraction
    val timelineTicks: List<String> = listOf("-15m", "-10m", "-5m", "Now"),
    val canZoomIn: Boolean = true,
    val canZoomOut: Boolean = true,
    val rateLimitRetrySeconds: Int? = null,
    val showCudLegend: Boolean = false,
    val isSignalLost: Boolean = false,
    val lastFixLabel: String? = null,
    val playbackSpeedLabel: String? = null,
)

@Composable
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
    onDismissRateLimitChip: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenOfflineBasemaps: () -> Unit = {},
    onOpenDiagnostics: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onCyclePlaybackSpeed: (() -> Unit)? = null,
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
            // Top-center status stack (Timestamp pill + optional 429 chip + optional signal-loss chip + optional banner)
            // Keep 58dp horizontal clearance so banners never overlap the 48dp left/right rail buttons.
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 58.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(GeoSweepSpacing.sm),
            ) {
                LiveStatusPill(
                    status = state.freshnessStatus,
                    timestampText = state.timestampLabel,
                )

                state.rateLimitRetrySeconds?.let { retrySec ->
                    RateLimitBackoffChip(
                        retryAfterSeconds = retrySec,
                        onDismiss = onDismissRateLimitChip,
                    )
                }

                if (state.isSignalLost) {
                    SignalLossChip(lastFixLabel = state.lastFixLabel)
                }

                topBannerContent?.invoke()
            }

            // Top-left compact utility cluster (Offline Basemaps, Diagnostics, Settings & About)
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 56.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                HudUtilityButton(
                    iconRes = R.drawable.ic_hud_offline,
                    description = "Offline basemaps",
                    onClick = onOpenOfflineBasemaps,
                )
                HudUtilityButton(
                    iconRes = R.drawable.ic_hud_diagnostics,
                    description = "Network and cache diagnostics",
                    onClick = onOpenDiagnostics,
                )
                HudUtilityButton(
                    iconRes = R.drawable.ic_hud_settings,
                    description = "Settings and about",
                    onClick = onOpenSettings,
                )
            }

            // Top-right vertical 4-button action rail (Layers, Rings, Identify, Recenter)
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 56.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                HudRailButton(
                    iconRes = R.drawable.ic_hud_layers,
                    description = "Map layers",
                    isHighlighted = false,
                    onClick = onOpenLayers,
                )
                HudRailButton(
                    iconRes = R.drawable.ic_hud_rings,
                    description = "Toggle range rings",
                    isHighlighted = state.isRangeRingsEnabled,
                    stateDesc = if (state.isRangeRingsEnabled) "On" else "Off",
                    onClick = onToggleRangeRings,
                )
                HudRailButton(
                    iconRes = R.drawable.ic_hud_identify,
                    description = "Point identify",
                    isHighlighted = state.isIdentifyModeActive,
                    stateDesc = if (state.isIdentifyModeActive) "Active" else "Inactive",
                    onClick = onToggleIdentify,
                )
                HudRailButton(
                    iconRes = R.drawable.ic_hud_recenter,
                    description = "Recenter on GPS",
                    // Highlight cyan when user has panned away so they can snap back in 1 tap
                    isHighlighted = !state.isFollowModeActive,
                    stateDesc = if (state.isFollowModeActive) "Following GPS" else "Free pan",
                    onClick = onRecenter,
                )
            }

            // Bottom HUD cluster: optional CUD legend (bottom-left), slim zoom pill (bottom-right),
            // and 6-hour timeline scrubber (bottom-center).
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(GeoSweepSpacing.md),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    if (state.showCudLegend) {
                        CudDbzLegendCard()
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }

                    SlimZoomPill(
                        onZoomIn = onZoomIn,
                        onZoomOut = onZoomOut,
                        canZoomIn = state.canZoomIn,
                        canZoomOut = state.canZoomOut,
                    )
                }

                // 6-hour radar timeline scrubber with Android back-gesture exclusion
                RadarTimelineScrubber(
                    isPlaying = state.isPlaying,
                    position = state.timelinePosition,
                    minPlayablePosition = state.minPlayablePosition,
                    timelineTicks = state.timelineTicks,
                    timestampLabel = state.timestampLabel,
                    playbackSpeedLabel = state.playbackSpeedLabel,
                    onTogglePlayback = onTogglePlayback,
                    onScrub = onScrubTimeline,
                    onScrubFinished = onScrubFinished,
                    onCyclePlaybackSpeed = onCyclePlaybackSpeed,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { coords ->
                            if (coords.isAttached && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                val bounds = coords.boundsInWindow()
                                rootView.systemGestureExclusionRects = listOf(
                                    Rect(
                                        bounds.left.roundToInt(),
                                        bounds.top.roundToInt(),
                                        bounds.right.roundToInt(),
                                        bounds.bottom.roundToInt(),
                                    ),
                                )
                            }
                        },
                )
            }
        }
    }
}

@Composable
private fun HudUtilityButton(
    iconRes: Int,
    description: String,
    onClick: () -> Unit,
) {
    val colors = GeoSweepThemeTokens.colors
    Box(
        modifier = Modifier
            .size(GeoSweepSpacing.minTouchTarget)
            .semantics { contentDescription = description }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.size(40.dp),
            shape = RoundedCornerShape(12.dp),
            color = colors.surfaceGlass,
            border = BorderStroke(1.dp, colors.borderSubtle),
            shadowElevation = 4.dp,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = colors.textPrimary,
                    modifier = Modifier.size(20.dp),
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
    position: Float,
    minPlayablePosition: Float,
    timelineTicks: List<String>,
    timestampLabel: String,
    playbackSpeedLabel: String?,
    onTogglePlayback: () -> Unit,
    onScrub: (Float) -> Unit,
    onScrubFinished: () -> Unit,
    onCyclePlaybackSpeed: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = GeoSweepThemeTokens.colors
    val clampedMin = minPlayablePosition.coerceIn(0f, 1f)
    val clampedPosition = position.coerceIn(clampedMin, 1f)
    val isHistorical = clampedPosition < 0.98f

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
                        contentDescription = if (isPlaying) "Pause radar playback" else "Play radar loop"
                    }
                    .clickable(role = Role.Button, onClick = onTogglePlayback),
                shape = CircleShape,
                color = colors.surfaceElevated,
                border = BorderStroke(1.5.dp, colors.accentRadar),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(
                            if (isPlaying) R.drawable.ic_hud_pause else R.drawable.ic_hud_play,
                        ),
                        contentDescription = null,
                        tint = colors.accentRadar,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Slider(
                    value = clampedPosition,
                    onValueChange = { next -> onScrub(next.coerceIn(clampedMin, 1f)) },
                    onValueChangeFinished = onScrubFinished,
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = colors.accentRadar,
                        activeTrackColor = colors.accentRadar,
                        inactiveTrackColor = colors.borderSubtle,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(28.dp)
                        .semantics {
                            contentDescription = "Radar timeline scrubber"
                            stateDescription = "Frame $timestampLabel"
                        },
                )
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

            if (!playbackSpeedLabel.isNullOrBlank()) {
                val badgeModifier = if (onCyclePlaybackSpeed != null) {
                    Modifier
                        .size(width = GeoSweepSpacing.minTouchTarget, height = GeoSweepSpacing.minTouchTarget)
                        .semantics { contentDescription = "Playback speed $playbackSpeedLabel" }
                        .clickable(role = Role.Button, onClick = onCyclePlaybackSpeed)
                } else {
                    Modifier
                }
                Box(
                    modifier = badgeModifier,
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = colors.surfaceElevated,
                        border = BorderStroke(
                            1.dp,
                            if (isPlaying) colors.accentRadar else colors.borderSubtle,
                        ),
                    ) {
                        Text(
                            text = playbackSpeedLabel,
                            style = GeoSweepMonoStyles.coordinateBadge,
                            color = if (isPlaying) colors.accentRadar else colors.textPrimary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        )
                    }
                }
            }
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
            onDismissRateLimitChip = {},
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
            onDismissRateLimitChip = {},
        )
    }
}
