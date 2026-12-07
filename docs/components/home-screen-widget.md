# Home-screen widget

## Overview

The integrated home-screen widget uses Jetpack Glance and displays a rendered
map snapshot rather than embedding a live MapLibre GL surface. The snapshot
renderer fetches map tiles and composites overlays into an image; the widget
offers compact and expanded layouts with viewport/map actions.

## Implementation

- Glance UI and actions (`SizeMode.Responsive`, `48.dp` touch targets on `>= 240.dp` width, compact glanceable mode, `"Offline • Cached"` badge):
  [`GeoMapAppWidget.kt`](../../app/src/main/java/com/geoauto/app/widget/GeoMapAppWidget.kt)
- Receiver (`onDeleted` state/snapshot cleanup):
  [`GeoMapAppWidgetReceiver.kt`](../../app/src/main/java/com/geoauto/app/widget/GeoMapAppWidgetReceiver.kt)
- Snapshot rendering (per-`appWidgetId` PNGs under `filesDir/widget_frames/frame_<id>.png`, bounded `Semaphore(6)` tile concurrency, offline flag preservation):
  [`WidgetSnapshotRenderer.kt`](../../app/src/main/java/com/geoauto/app/widget/WidgetSnapshotRenderer.kt)
- Background refresh (`NetworkType.CONNECTED` WorkManager constraint, unique `"geosweep_widget_<id>"` work):
  [`WidgetSnapshotWorker.kt`](../../app/src/main/java/com/geoauto/app/widget/WidgetSnapshotWorker.kt)
- Persisted viewport state (per-`appWidgetId` DataStore keys, configurable VersaTiles default basemap template):
  [`WidgetViewportStore.kt`](../../app/src/main/java/com/geoauto/app/widget/WidgetViewportStore.kt)
- Location/ring drawing helper:
  [`WidgetLocationAndRingsDrawer.kt`](../../app/src/main/java/com/geoauto/app/map/WidgetLocationAndRingsDrawer.kt)
- Widget metadata (`minResizeWidth="180dp"`, `minResizeHeight="110dp"`), `#10B981` preview, and strings are under `app/src/main/res/`.

The widget uses its own bitmap/Canvas rendering path to avoid OpenGL surface
contention with the phone map and Android Auto renderer. OGC tiles retain
`{z}/{y}/{x}` order, and `WidgetLocationAndRingsDrawer` projects antimeridian-split
ring segments (`AntimeridianRingSplitter`) with world-wrap horizontal offsets.
Keep tile work bounded and off the UI thread, and avoid passing large raw bitmap
payloads through widget RemoteViews.

## Validation

Multi-widget state isolation, per-`appWidgetId` cleanup, User-Agent, and basemap
attribution mapping are covered by [`WidgetUnitTest.kt`](../../app/src/test/java/com/geoauto/app/widget/WidgetUnitTest.kt)
(9 tests passing). Refreshed multi-instance resizing (`2×2`–`5×4`) and live
launcher refresh behavior on Pixel Launcher and Samsung One UI still require
on-device launcher validation. See
[implementation status](../implementation-status.md) for current verification
boundaries.

Use this page and the current [architecture guide](../architecture.md) as the
maintained implementation reference; completed integration prompts are not
retained.
