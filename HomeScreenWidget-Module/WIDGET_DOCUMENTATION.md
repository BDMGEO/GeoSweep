# HomeScreenWidget-Module — Architecture, Capabilities & Device Notes

## 1. Purpose & Design Overview
The **HomeScreenWidget-Module** adds a resizable, interactive **Jetpack Glance (`AppWidget`)** home-screen widget to **GeoAutoMap** (`com.geoauto.app`). It displays a live-rendered map snapshot combining your basemap, active **OGC API - Tiles** overlays (`WebMercatorQuad/{z}/{y}/{x}`), current GPS position puck, and **OGC API - EDR** point-identify telemetry directly on your Android home screen—without needing to unlock into the full app.

---

## 2. Why Offscreen Tile Compositing + Jetpack Glance Actions
Android home-screen widgets execute inside the system launcher process via `RemoteViews` / Jetpack Glance and **cannot** embed a live OpenGL `MapLibreMap` surface or accept freeform touch-drag gestures. This module solves both constraints cleanly:

| Challenge | Architectural Solution |
| :--- | :--- |
| **Live Map & OGC Tiles on Home Screen** | `WidgetSnapshotRenderer` computes the Web Mercator (`EPSG:3857`) tile pyramid covering the widget's exact pixel aspect ratio (`LocalSize.current`), fetches basemap + active OGC API - Tiles (`{z}/{y}/{x}`) layers via shared `OkHttp` disk cache, composites them onto an offscreen Android `Canvas`, and draws the GPS puck + date/EDR overlay onto `cacheDir/widget_map_frame.png`. |
| **Any Widget Size (`2x2` up to `5x4+`)** | `geo_map_widget_info.xml` sets `android:resizeMode="horizontal|vertical"` with compact minimums (`120dp x 90dp`). Inside `GeoMapAppWidget.kt`, `LocalSize.current` dynamically switches between **Compact Mode** (map + coordinates + Identify/Refresh) and **Expanded Mode** (full EDR telemetry + N/S/E/W directional pan pad + Zoom `+/-` + Identify + Refresh). |
| **Interactive Controls Without Opening App** | Glance `ActionCallback` handlers (`PanNorthAction`, `PanSouthAction`, `PanEastAction`, `PanWestAction`, `ZoomInAction`, `ZoomOutAction`, `IdentifyWidgetLocationAction`, `RefreshWidgetMapAction`) update `WidgetViewportStore` (`DataStore`) and trigger `WidgetSnapshotWorker` to re-render the map frame immediately. |
| **Zero OpenGL Contention** | Because `WidgetSnapshotRenderer` composites raster tiles on `Dispatchers.IO` using standard Android `Bitmap` + `Canvas`, it never conflicts with `MainActivity`'s foreground `MapView` or `GeoCarAppService`'s Android Auto `VirtualDisplay` GL context. |

---

## 3. Device-Specific Notes (Samsung S22 Ultra, Pixel 11 Pro XL & Standard Pixel)
- **Samsung Galaxy S22 Ultra (One UI):** One UI's *Device Care -> Battery -> Background usage limits* can delay periodic `WorkManager` widget refreshes if the app is placed in *Deep sleeping apps*. Exempt `GeoAutoMap` from battery restrictions or rely on event-driven refreshes when GPS updates or widget buttons are tapped.
- **Google Pixel 11 Pro XL & Standard Pixel Series:** Pixel Launcher supports smooth dynamic resizing (`targetCellWidth="4"`, `targetCellHeight="2"` default) and rounded widget container clipping. `LocalSize.current` ensures crisp, non-stretched map bitmaps on both compact 6.1"–6.3" Pixel screens and large XL/Ultra grids.
- **Binder Transaction Safety:** Rendered PNGs are written to `context.cacheDir` (`widget_map_frame.png`) and passed via file path (`ImageProvider(snapshotFile)`) rather than raw inline `Bitmap` payloads, avoiding Android's 1 MB `RemoteViews` binder limit on large `4x4` / `5x4` widgets.

---

## 4. Files Included in This Standalone Module
1. `WIDGET_DOCUMENTATION.md` — Architectural overview, sizing breakpoints, and device notes.
2. `WIDGET_INTEGRATION_INSTRUCTIONS.md` — Step-by-step manual & Gradle integration guide.
3. `AGENT_INTEGRATION_PROMPT.md` — Copy-paste prompt for external coding agents to merge this module into the main `GeoAutoMap` codebase and wire it into `LiveGeoRepository`, `OfflineCacheManager`, and `NetworkMonitor`.
4. `app/src/main/java/com/geoauto/app/widget/WidgetViewportStore.kt` — Persistent `DataStore` state for widget center `(lat, lon)`, zoom level, follow-GPS mode, and last snapshot timestamp.
5. `app/src/main/java/com/geoauto/app/widget/WidgetSnapshotRenderer.kt` — Offscreen Web Mercator (`EPSG:3857`) tile-math and `Canvas` compositor supporting basemap + OGC API - Tiles (`{z}/{y}/{x}`) + GPS puck + timestamp badge.
6. `app/src/main/java/com/geoauto/app/widget/WidgetSnapshotWorker.kt` — `CoroutineWorker` scheduling immediate (on button tap / GPS threshold) and periodic background map frame updates.
7. `app/src/main/java/com/geoauto/app/widget/GeoMapAppWidget.kt` — Jetpack Glance UI (`Compact` and `Expanded` responsive layouts) + interactive `ActionCallback` handlers + `GeoMapAppWidgetReceiver`.
8. `app/src/main/res/xml/geo_map_widget_info.xml` — Android `AppWidgetProviderInfo` metadata enabling horizontal + vertical resizing to any home-screen grid size.
9. `app/src/main/res/values/widget_strings.xml` — Widget picker label and description strings.
