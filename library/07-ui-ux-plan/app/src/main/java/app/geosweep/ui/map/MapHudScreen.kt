package app.geosweep.ui.map

import android.graphics.Rect
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable
fun MapHudScreen(
    state: HudUiState,
    callbacks: HudActionCallbacks,
    modifier: Modifier = Modifier,
    mapCanvas: @Composable () -> Unit,
) {
    val rootView = LocalView.current
    val buttonSize: Dp = 48.dp
    val sideTopPadding: Dp = if (state.surfaceMode == HudSurfaceMode.LANDSCAPE) 8.dp else 12.dp

    Box(modifier = modifier.fillMaxSize()) {
        mapCanvas()

        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            // Top-center freshness pill
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 2.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .semantics { contentDescription = "Radar freshness status ${state.statusText}" }
                    .clickable(role = Role.Button, onClick = callbacks.onStalePillClick),
                shape = RoundedCornerShape(999.dp),
                color = if (state.isStale) Color(0xFFD97706) else Color(0xFF059669),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.7f)),
                shadowElevation = 3.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.85f)),
                    )
                    Text(
                        text = state.statusText,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        fontFeatureSettings = "tnum",
                        fontSize = if (state.surfaceMode == HudSurfaceMode.ANDROID_AUTO) 16.sp else 14.sp,
                        maxLines = 1,
                    )
                }
            }

            // Left cluster: Zoom (+ / -) stacked above Locate Me
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = sideTopPadding),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                HudCardSurface(shape = RoundedCornerShape(12.dp)) {
                    Column {
                        HudIconTile(
                            icon = Icons.Default.Add,
                            contentDescription = "Zoom in",
                            size = buttonSize,
                            onClick = callbacks.onZoomIn,
                        )
                        HudIconTile(
                            icon = Icons.Default.Remove,
                            contentDescription = "Zoom out",
                            size = buttonSize,
                            onClick = callbacks.onZoomOut,
                        )
                    }
                }

                HudCardSurface(shape = RoundedCornerShape(12.dp)) {
                    HudIconTile(
                        icon = Icons.Default.MyLocation,
                        contentDescription = "Locate me and recenter",
                        size = buttonSize,
                        tint = if (state.isFollowModeActive) Color(0xFF1D78C1) else Color(0xFF0F172A),
                        onClick = callbacks.onLocateMe,
                    )
                }
            }

            // Right cluster: Layers + Range Rings stacked, with Identify aligned below
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = sideTopPadding),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                HudCardSurface(shape = RoundedCornerShape(12.dp)) {
                    Column {
                        HudIconTile(
                            icon = Icons.Default.Layers,
                            contentDescription = "Map layers",
                            size = buttonSize,
                            onClick = callbacks.onOpenLayers,
                        )
                        HudIconTile(
                            icon = Icons.Default.TrackChanges,
                            contentDescription = "Toggle range rings",
                            size = buttonSize,
                            tint = if (state.isRangeRingsEnabled) Color(0xFF1D78C1) else Color(0xFF334155),
                            onClick = callbacks.onToggleRangeRings,
                        )
                    }
                }

                HudCardSurface(shape = RoundedCornerShape(12.dp)) {
                    HudIconTile(
                        icon = Icons.Default.GpsFixed,
                        contentDescription = "Point identify",
                        size = buttonSize,
                        tint = if (state.isIdentifyActive) Color(0xFF1D78C1) else Color(0xFF0F172A),
                        onClick = callbacks.onIdentify,
                    )
                }
            }

            // Bottom playback bar with 1x pill and Settings gear stacked on the right
            HudCardSurface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .onGloballyPositioned { coords ->
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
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
                shape = RoundedCornerShape(20.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val playbackEnabled = !(state.surfaceMode == HudSurfaceMode.ANDROID_AUTO && state.isVehicleMoving)
                    Surface(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .semantics {
                                contentDescription = if (state.isPlaying) "Pause playback" else "Play timeline"
                            }
                            .clickable(enabled = playbackEnabled, role = Role.Button, onClick = callbacks.onTogglePlayback),
                        shape = CircleShape,
                        color = if (playbackEnabled) Color(0xFF1D78C1) else Color(0xFF94A3B8),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (state.isPlaying && playbackEnabled) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Slider(
                            value = state.timelineFraction,
                            enabled = playbackEnabled,
                            onValueChange = callbacks.onScrubTimeline,
                            valueRange = 0f..1f,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(28.dp)
                                .semantics {
                                    contentDescription = "Radar timeline scrubber"
                                    stateDescription = if (playbackEnabled) state.statusText else "Paused while driving"
                                },
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            listOf("-15m", "-10m", "-5m", "Now").forEach { label ->
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    fontFeatureSettings = "tnum",
                                    color = Color(0xFF475569),
                                )
                            }
                        }
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .semantics { contentDescription = "Playback speed ${state.playbackSpeedLabel}" }
                                .clickable(role = Role.Button, onClick = callbacks.onCyclePlaybackSpeed),
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0xFFE2E8F0),
                            border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                        ) {
                            Text(
                                text = state.playbackSpeedLabel,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                fontFeatureSettings = "tnum",
                                color = Color(0xFF0F172A),
                                maxLines = 1,
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .semantics { contentDescription = "Settings" }
                                .clickable(role = Role.Button, onClick = callbacks.onOpenSettings),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = null,
                                tint = Color(0xFF0F172A),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HudCardSurface(
    shape: RoundedCornerShape,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = shape,
        color = Color(0xFFF8FAFC).copy(alpha = 0.94f),
        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
        shadowElevation = 4.dp,
        content = content,
    )
}

@Composable
private fun HudIconTile(
    icon: ImageVector,
    contentDescription: String,
    size: Dp,
    onClick: () -> Unit,
    tint: Color = Color(0xFF0F172A),
) {
    Box(
        modifier = Modifier
            .size(size)
            .semantics { this.contentDescription = contentDescription }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
    }
}
