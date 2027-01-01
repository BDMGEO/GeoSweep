# Home-screen widget

## Overview

The integrated home-screen widget uses Jetpack Glance and displays a full-bleed
rendered radar snapshot rather than embedding a live MapLibre GL surface. The
bottom control bar (`-`, `+`, `GPS`, `Sync`) has been removed across all widget
sizes (`2x2`, `3x2`, `4x2`, and `4x4`). Configuration lives in a native,
reconfigurable drop-in activity (`GeoWidgetConfigActivity`), and the top-right
status pill provides direct per-widget bandwidth control.

## Implementation

- **Glance UI (`SizeMode.Responsive` via `WidgetResponsiveSizeBucketsAdapter`):**
  [`GeoMapAppWidget.kt`](../../app/src/main/java/com/geoauto/app/widget/GeoMapAppWidget.kt) /
  [`WidgetResponsiveSizeBucketsAdapter.kt`](../../app/src/main/java/com/geoauto/app/widget/WidgetResponsiveSizeBucketsAdapter.kt)
  - Full-bleed radar canvas (`20.dp` corner radius, `#090F1A` canvas) with
    top header ribbon (`GeoSweep` mark/title on the left, interactive status
    pill on the right).
  - Tapping the radar canvas outside the status pill deep-links into
    `MainActivity` centered on that `appWidgetId` viewport.
  - `WidgetResponsiveSizeBucketsAdapter.SUPPORTED_SIZES` (`110x110`, `180x110`,
    `250x110`, and `250x220 dp`) remains active; the bottom action strip is no
    longer rendered in `GeoMapAppWidget`.
- **Interactive status pill (`ToggleWidgetStatusAction`):**
  [`ToggleWidgetStatusAction.kt`](../../app/src/main/java/com/geoauto/app/widget/ToggleWidgetStatusAction.kt) /
  [`WidgetSettingsModels.kt`](../../core/src/main/java/com/geoauto/app/widget/WidgetSettingsModels.kt)
  - `LIVE` (`#10B981` fill / `#090F1A` text): switches to `PAUSED`, immediately
    cancels per-widget periodic `WidgetSnapshotWorker` updates, and shows
    `PAUSED · <time>`.
  - `PAUSED` (`#E61E293B` fill / `#F8FAFC` text) or `Offline` (`#F59E0B` fill /
    `#090F1A` text): sets `isFetchingSingleFrame = true` (`LOADING...`,
    `#38BDF8` fill / `#090F1A` text), enqueues a one-shot single-frame fetch
    constrained by `NetworkType.CONNECTED`, clears `isFetchingSingleFrame`, and
    stays `PAUSED`.
  - Taps while `isFetchingSingleFrame` is `true` are ignored (in-flight guard). The pill shows `LOADING...` during a single-frame fetch, then prioritizes `PAUSED` and `Offline` over live freshness. A live frame at least 10 minutes old shows `STALE`. Fresh frames show `LIVE`.
- **Drop-in configuration (`APPWIDGET_CONFIGURE`, `reconfigurable`):**
  [`GeoWidgetConfigActivity.kt`](../../app/src/main/java/com/geoauto/app/widget/GeoWidgetConfigActivity.kt) /
  [`GeoWidgetConfigScreen.kt`](../../app/src/main/java/com/geoauto/app/widget/GeoWidgetConfigScreen.kt)
  - Per-`appWidgetId` options: interactive offline preview map
    (`WidgetPreviewMapCard` using `WidgetBoundaryOverlayDrawer`,
    `WidgetLocationAndRingsDrawer`, and `WidgetLocationOverlayRenderer` with
    drag-to-pan, pinch-to-zoom, `48.dp` `+`/`−`/Center buttons, and a
    preview-only coordinate/zoom badge), Location (`Follow GPS` or
    `Pick Location` with inline WGS84 label/latitude/longitude fallback),
    Map Zoom (`Z6`–`Z12`), independent `Range Rings` toggle, independent
    `Blue Location Dot` toggle, and `Live Background Updates` default (`LIVE`
    vs. `PAUSED`).
  - Registered in `AndroidManifest.xml` and wired in
    `res/xml/geo_map_widget_info.xml`.
- **Receiver (`onDeleted` cleanup & paused-widget guard):**
  [`GeoMapAppWidgetReceiver.kt`](../../app/src/main/java/com/geoauto/app/widget/GeoMapAppWidgetReceiver.kt)
  - Cancels per-widget periodic and one-shot work and purges DataStore keys and
    cached PNGs in `onDeleted`.
  - Skips widgets in `PAUSED` mode on `onUpdate`.
  - Does not schedule global periodic work in `onEnabled` (per-widget periodic
    schedules are owned by `GeoWidgetConfigActivity`; `onDisabled` still cancels
    any legacy global periodic work).
- **Snapshot rendering & independent overlays:**
  [`WidgetSnapshotRenderer.kt`](../../app/src/main/java/com/geoauto/app/widget/WidgetSnapshotRenderer.kt) /
  [`WidgetLocationOverlayRenderer.kt`](../../app/src/main/java/com/geoauto/app/widget/WidgetLocationOverlayRenderer.kt) /
  [`WidgetLocationAndRingsDrawer.kt`](../../app/src/main/java/com/geoauto/app/map/WidgetLocationAndRingsDrawer.kt)
  - Renders raster radar/imagery tiles first, then bundled offline vector
    boundaries (`WidgetBoundaryOverlayDrawer`), and draws range rings and the
    `#38BDF8` blue location dot **last** so they always appear on top of all
    other map elements at the resolved viewport center (even when
    `liveState.hasGpsFix` is false during background WorkManager renders).
  - Evaluates `showRangeRings` and `showBlueLocationDot` independently: both
    on renders concentric rings + `#38BDF8` dot; rings off + dot on renders a
    clean radar map with only the blue location dot and white border ring; both
    off renders a pure radar canvas.
  - Bottom timestamp and source attribution pills have been removed from the
    rendered snapshot bitmap; status and refresh time live solely in the top
    header status pill.
  - Uses per-`appWidgetId` PNGs under `filesDir/widget_frames/frame_<id>.png`
    with bounded `Semaphore(6)` tile concurrency and offline flag preservation.
- **Background refresh (`NetworkType.CONNECTED`):**
  [`WidgetSnapshotWorker.kt`](../../app/src/main/java/com/geoauto/app/widget/WidgetSnapshotWorker.kt)
  - Unique one-shot work: `geosweep_widget_<id>`.
  - Unique periodic work: `geosweep_widget_periodic_<id>` (minimum 15 minutes).
  - Single-frame loads (`keepPausedAfterLoad = true`) clear
    `isFetchingSingleFrame` and preserve `PAUSED`, including on Safe-Mode early
    exit.
- **Persisted viewport & settings state:**
  [`WidgetViewportStore.kt`](../../app/src/main/java/com/geoauto/app/widget/WidgetViewportStore.kt)
  - Per-`appWidgetId` DataStore keys for viewport, `feedMode`,
    `isFetchingSingleFrame`, `pinnedLabel`, `showRangeRings`,
    `showBlueLocationDot`, and `startInLiveMode`. All keys and cached PNGs
    (including any legacy `widget_map_frame_<id>.png`) are deleted on widget
    removal.
- Widget metadata (`minResizeWidth="110dp"`, `minResizeHeight="110dp"`,
  `widgetFeatures="reconfigurable"`), `#10B981` preview,
  `backup_rules.xml` / `data_extraction_rules.xml` (`widget_frames/` exclusion),
  and strings are under `app/src/main/res/`.

The widget uses its own bitmap/Canvas rendering path to avoid OpenGL surface
contention with the phone map and Android Auto renderer. OGC tiles retain
`{z}/{y}/{x}` order, and `WidgetLocationAndRingsDrawer` projects antimeridian-split
ring segments (`AntimeridianRingSplitter`) with world-wrap horizontal offsets.
Keep tile work bounded and off the UI thread, and avoid passing large raw bitmap
payloads through widget RemoteViews.

## Validation

- **Build & unit tests verified:**
  [`WidgetUnitTest.kt`](../../app/src/test/java/com/geoauto/app/widget/WidgetUnitTest.kt),
  [`WidgetResponsiveSizeBucketsAdapterTest.kt`](../../app/src/test/java/com/geoauto/app/widget/WidgetResponsiveSizeBucketsAdapterTest.kt),
  and
  [`WidgetStatusTransitionTest.kt`](../../app/src/test/java/com/geoauto/app/widget/WidgetStatusTransitionTest.kt)
  cover viewport/settings isolation, per-`appWidgetId` cleanup, status pill
  transitions, in-flight guards, Night HUD pill styling, User-Agent,
  basemap attribution mapping, unconditional valid-coordinate overlay gating
  (`shouldDrawLocationOverlays`), and preview-map Web Mercator panning
  (`panPreviewCenter`).
- **Runtime verification pending:** Placing a new widget to launch
  `GeoWidgetConfigActivity`, interactive preview-map pan/pinch/locate gestures,
  long-press reconfiguration, bottom-bar and bottom-pill removal across
  `2x2`–`5x4` sizes, blue dot/ring z-order on top of radar and boundaries,
  live `LIVE` → `PAUSED` → `LOADING...` → `PAUSED` pill taps, blue-dot-only
  rendering, and deletion cleanup on Pixel Launcher and Samsung One UI require
  on-device launcher testing. See
  [implementation status](../implementation-status.md) for current verification
  boundaries.

Use this page and the current [architecture guide](../architecture.md) as the
maintained implementation reference; completed integration prompts are not
retained.
