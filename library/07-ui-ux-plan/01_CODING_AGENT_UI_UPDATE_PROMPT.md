# Coding Agent Prompt: Update GeoSweep Map HUD Layout

Copy and paste the prompt below directly into your coding agent:

```text
You are updating the GeoSweep mobile (portrait and landscape) and Android Auto map HUD UI to match the approved layout while preserving the existing visual style, colors, and map/radar data layers.

Requirements:
1. Keep the underlying map canvas, raster/radar layers, concentric 1 mi / 2.5 mi / 5 mi distance rings, and location heading marker untouched in behavior and rendering.
2. Preserve existing daylight/night tokens, frosted HUD card styling, and tabular numerals (tnum).
3. Arrange the map HUD controls:
   - Top-center: Status pill (e.g., STALE -11m or LIVE status) aligned cleanly within safe-area insets.
   - Left side: Stacked Zoom (+ / -) control with Locate Me / Recenter directly underneath.
   - Right side: Stacked Layers and Range Rings controls, with Point Identify detached below and horizontally aligned with Locate Me.
   - Bottom playback bar: Play/Pause button on the left, timeline slider with tick labels (-15m, -10m, -5m, Now) in the middle, and 1x speed control on the right with the Settings gear icon placed directly below 1x inside the playback bar.
4. Support portrait, landscape (16:9 / widescreen), and Android Auto surfaces using WindowInsets.safeDrawing, system gesture exclusion rects on the horizontal scrubber, and park/motion gating (pausing animated playback when the vehicle is moving).
5. Ensure secondary views (Map Layers, Offline Basemaps, Settings, and Diagnostics) remain reachable without adding extra floating icons to the map canvas (e.g., via Settings, Layers, and tapping stale/error status indicators).

Inspect the existing UI files first, explain your plan concisely, apply the edits cleanly, and run unit/lint/build checks afterward.
```
