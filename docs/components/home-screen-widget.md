# Home-screen widget

## Overview

The integrated home-screen widget uses Jetpack Glance and displays a rendered
map snapshot rather than embedding a live MapLibre GL surface. The snapshot
renderer fetches map tiles and composites overlays into an image; the widget
offers compact and expanded layouts with viewport/map actions.

## Implementation

- Glance UI and actions (`SizeMode.Responsive` via `WidgetResponsiveSizeBucketsAdapter`: `110x110`, `180x110`, `250x110`, and `250x220 dp` buckets; `48.dp` touch targets on `>= 180.dp` width, compact `2x2` glanceable mode, `"Offline • Cached"` badge):
  [`GeoMapAppWidget.kt`](../../app/src/main/java/com/geoauto/app/widget/GeoMapAppWidget.kt) / [`WidgetResponsiveSizeBucketsAdapter.kt`](../../app/src/main/java/com/geoauto/app/widget/WidgetResponsiveSizeBucketsAdapter.kt)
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
- Widget metadata (`minResizeWidth="110dp"`, `minResizeHeight="110dp"`), `#10B981` preview, `backup_rules.xml` / `data_extraction_rules.xml` (`widget_frames/` exclusion), and strings are under `app/src/main/res/`.

The widget uses its own bitmap/Canvas rendering path to avoid OpenGL surface
contention with the phone map and Android Auto renderer. OGC tiles retain
`{z}/{y}/{x}` order, and `WidgetLocationAndRingsDrawer` projects antimeridian-split
ring segments (`AntimeridianRingSplitter`) with world-wrap horizontal offsets.
Keep tile work bounded and off the UI thread, and avoid passing large raw bitmap
payloads through widget RemoteViews.

## Validation

Multi-widget state isolation, per-`appWidgetId` cleanup, User-Agent, and basemap
attribution mapping are covered by [`WidgetUnitTest.kt`](../../app/src/test/java/com/geoauto/app/widget/WidgetUnitTest.kt)
(`WidgetUnitTest.kt` + `WidgetResponsiveSizeBucketsAdapterTest.kt`). Refreshed multi-instance resizing (`2×2`–`5×4`) and live
launcher refresh behavior on Pixel Launcher and Samsung One UI still require
on-device launcher validation. See
[implementation status](../implementation-status.md) for current verification
boundaries.

Use this page and the current [architecture guide](../architecture.md) as the
maintained implementation reference; completed integration prompts are not
retained.
