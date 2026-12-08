package app.geosweep.ui.map.auto

/**
 * Android Auto Car App Library integration notes for the GeoSweep HUD layout:
 *
 * 1. Surface & Insets:
 *    - Render MapLibre onto the Car App Library Surface within `stableArea` bounds so Coolwalk
 *      split-screen navigation panes never clip the top-center STALE/LIVE pill, left Zoom + Locate Me
 *      cluster, right Layers + Range Rings + Identify cluster, or bottom playback bar.
 *
 * 2. Motion / Park Safety Gating:
 *    - Observe `CarHardwareManager` speed (`speed >= 0.5f` m/s). When moving, set
 *      `HudUiState.isVehicleMoving = true` so animated timeline playback pauses and snaps to `Now`,
 *      while keeping Zoom, Locate Me, Layers, Range Rings, and Identify accessible.
 *
 * 3. Template Compliance:
 *    - Use `NavigationTemplate` only for map rendering + `ActionStrip` / `MapActionStrip` (never
 *      emit fake turn-by-turn `RoutingInfo` / `Step` maneuvers).
 *    - Gate phone handoff flows (`Settings` / permissions setup) behind `ParkedOnlyOnClickListener`.
 */
object GeoSweepAutoHudGuidelines {
    const val MOVING_SPEED_THRESHOLD_MPS = 0.5f
    const val MIN_TOUCH_TARGET_DP = 48
}
