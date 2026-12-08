package app.geosweep.ui.map

enum class HudSurfaceMode {
    PORTRAIT,
    LANDSCAPE,
    ANDROID_AUTO,
}

data class HudActionCallbacks(
    val onZoomIn: () -> Unit,
    val onZoomOut: () -> Unit,
    val onLocateMe: () -> Unit,
    val onOpenLayers: () -> Unit,
    val onToggleRangeRings: () -> Unit,
    val onIdentify: () -> Unit,
    val onTogglePlayback: () -> Unit,
    val onScrubTimeline: (Float) -> Unit,
    val onCyclePlaybackSpeed: () -> Unit,
    val onOpenSettings: () -> Unit,
    val onStalePillClick: () -> Unit,
)

data class HudUiState(
    val statusText: String = "STALE -11m",
    val isStale: Boolean = true,
    val isRangeRingsEnabled: Boolean = true,
    val isFollowModeActive: Boolean = true,
    val isIdentifyActive: Boolean = false,
    val isPlaying: Boolean = false,
    val isVehicleMoving: Boolean = false,
    val timelineFraction: Float = 0.85f,
    val playbackSpeedLabel: String = "1x",
    val surfaceMode: HudSurfaceMode = HudSurfaceMode.PORTRAIT,
)
