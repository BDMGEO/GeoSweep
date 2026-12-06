# Home-screen widget

## Overview

The integrated home-screen widget uses Jetpack Glance and displays a rendered
map snapshot rather than embedding a live MapLibre GL surface. The snapshot
renderer fetches map tiles and composites overlays into an image; the widget
offers compact and expanded layouts with viewport/map actions.

## Implementation

- Glance UI and actions:
  [`GeoMapAppWidget.kt`](../../app/src/main/java/com/geoauto/app/widget/GeoMapAppWidget.kt)
- Snapshot rendering:
  [`WidgetSnapshotRenderer.kt`](../../app/src/main/java/com/geoauto/app/widget/WidgetSnapshotRenderer.kt)
- Background refresh:
  [`WidgetSnapshotWorker.kt`](../../app/src/main/java/com/geoauto/app/widget/WidgetSnapshotWorker.kt)
- Persisted viewport state:
  [`WidgetViewportStore.kt`](../../app/src/main/java/com/geoauto/app/widget/WidgetViewportStore.kt)
- Location/ring drawing helper:
  [`WidgetLocationAndRingsDrawer.kt`](../../app/src/main/java/com/geoauto/app/map/WidgetLocationAndRingsDrawer.kt)
- Widget metadata and strings are under `app/src/main/res/`.

The widget uses its own bitmap/Canvas rendering path to avoid OpenGL surface
contention with the phone map and Android Auto renderer. OGC tiles retain
`{z}/{y}/{x}` order, and `WidgetLocationAndRingsDrawer` projects antimeridian-split
ring segments (`AntimeridianRingSplitter`) with world-wrap horizontal offsets.
Keep tile work bounded and off the UI thread, and avoid passing large raw bitmap
payloads through widget RemoteViews.

## Validation

The widget is integrated in the app, but it has not been validated in an
Android launcher. Resizing, action isolation, refresh cadence, and rendered
content still need launcher/device testing. See
[implementation status](../implementation-status.md) for current verification
boundaries.

Use this page and the current [architecture guide](../architecture.md) as the
maintained implementation reference; completed integration prompts are not
retained.
