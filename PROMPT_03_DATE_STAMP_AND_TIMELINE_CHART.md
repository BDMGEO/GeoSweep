# Task: Add Bottom-Left Date Stamp Block & Moving-Dot 6-Hour Timeline Chart

## Context
Read `ARCHITECTURE_AND_NOTES.md` and inspect the existing `GeoAutoMap` Android project (`com.geoauto.app`), specifically:
- `app/src/main/java/com/geoauto/app/data/TemporalPlaybackController.kt` (or `LiveGeoRepository.kt` playback state)
- `app/src/main/java/com/geoauto/app/ui/MainActivity.kt`
- `app/src/main/java/com/geoauto/app/car/GeoCarAppService.kt`

This app uses **MapLibre Native for Android**, **Jetpack Compose** for the phone UI, and the **Android for Cars App Library** (`NavigationTemplate`) for Android Auto.

## Objective
Add a compact, high-contrast **Date Stamp & Timeline Indicator Block** anchored to the **bottom-left** of the map that gives an immediate visual readout of the active temporal playback frame:
1. **Date & Time Stamp:** Shows the active frame's local date, time, and relative offset (e.g., `Dec 5, 2026 • 11:20 AM` and `-1h 50m` or `LIVE`).
2. **Moving-Dot Line Chart (`-6h` → `Now`):** A horizontal timeline line with a prominent moving dot that travels from the far left (**6 hours ago**) to the far right (**current time / Now**), making it immediately obvious at a glance where the current playback frame sits in the 6-hour window.

---

## Technical Requirements

### 1. Timeline Progress Model
- Derive normalized progress `progress: Float` (`0.0f` = 6 hours ago, `1.0f` = current/latest frame) directly from `TemporalPlaybackController`'s `StateFlow<PlaybackState>` using `currentFrameIndex` and `timestamps` (clamped safely to `0f..1f` when fewer than 2 frames exist).
- Format the active `Instant` in the device's local time zone (`ZoneId.systemDefault()`) for both date (`MMM d, yyyy`) and time (`h:mm a`), plus a concise relative label (`-6h 00m`, `-2h 15m`, or `LIVE` when on the latest frame).

### 2. Phone UI Component (`TemporalDateStampOverlay.kt` in Jetpack Compose)
- Anchor the block to the **bottom-left** of the map (`Alignment.BottomStart`), respecting `safeDrawingPadding()` and positioned cleanly above any bottom HUD card or playback controls so it never overlaps on standard **6.1"–6.3" Pixel** screens, **Pixel XL**, or **S22 Ultra** displays.
- **Visual Design:**
  - Compact translucent dark/surface-tinted rounded card (`Surface` or `Card` with ~88–92% alpha and subtle border) so it remains legible over bright satellite/basemap imagery and dark night-mode maps.
  - **Top row:** Formatted date & time stamp (`Dec 5 • 11:20 AM`) alongside a subtle pill/badge for the relative offset (`-1h 50m` or green/accent `LIVE` dot when at `progress == 1.0f`).
  - **Bottom row (Line Chart with Moving Dot):**
    - Draw using Jetpack Compose `Canvas`:
      - A clean horizontal baseline track with subtle vertical tick marks at `-6h` (left), `-3h` (center), and `Now` (right).
      - An accented active-progress line segment from the left edge (`-6h`) up to the current dot position.
      - A prominent **moving dot** (with a subtle outer halo/ring for visibility) whose X-position smoothly interpolates via `animateFloatAsState` as frames advance.
    - Compact axis labels directly beneath the line: `-6h` aligned left and `Now` aligned right.
- **Optional Touch Interaction:** Allow tapping or dragging along the line chart to jump directly to the corresponding frame in `TemporalPlaybackController`.

### 3. Android Auto Map Overlay (`GeoCarAppService.kt`)
- Because Android Auto `NavigationTemplate` does not allow arbitrary Compose widgets over the map, draw a lightweight, read-only version of the **bottom-left Date Stamp + Moving-Dot Line** onto the car display's map overlay (or via the Car `Surface` renderer):
  - Respect `SurfaceCallback.onVisibleAreaChanged(visibleArea: Rect)` and `onStableAreaChanged(stableArea: Rect)` so the bottom-left block is anchored inside `stableArea` and never clipped by Android Auto's navigation cards, action strips, or curved screen corners.
  - Scale font size, line stroke width, and dot radius using `SurfaceContainer.dpi` for legibility at arm's length while driving.
  - Use high-contrast colors that adapt to day/night mode (`carContext.isDarkMode`).

---

## Deliverables & Acceptance Criteria
1. Create `TemporalDateStampOverlay.kt` and integrate it into `MainActivity.kt` in the bottom-left corner of the map.
2. Integrate the read-only, `stableArea`-aware bottom-left date stamp and moving-dot line chart into `GeoCarAppService.kt` for Android Auto.
3. Verify smooth dot movement from `-6h` (left) to `Now` (right) during 6-hour playback and clean layout spacing across both compact Pixel and large XL/Ultra screen profiles.
4. Update `ARCHITECTURE_AND_NOTES.md` with notes on the `stableArea` inset handling for Android Auto and the Compose `Canvas` timeline component.
5. Verify the project compiles cleanly with `./gradlew assembleDebug` using JDK 17.
