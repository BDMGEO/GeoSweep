# Architecture

## Project shape

GeoSweep is a single-module Android application: the root Gradle project
contains `:app`. The phone UI is Jetpack Compose with MapLibre Native, Android
Auto uses the Android for Cars App Library and a MapLibre renderer hosted by a
`Presentation`, and the home-screen widget uses Jetpack Glance with an
off-screen bitmap renderer.

Application code is under
[`app/src/main/java/com/geoauto/app/`](../app/src/main/java/com/geoauto/app/).
The main packages are:

| Package | Responsibility |
| --- | --- |
| `data/` | Shared location/identify state, OGC EDR parsing and queries, collection discovery |
| `networking/` | Shared OkHttp setup, connectivity telemetry, cache statistics, credentials |
| `offline/` | Layer policy/configuration, offline region management, style composition |
| `temporal/` | Six-hour frame timeline and playback state |
| `map/`, `location/` | Map overlays, heading fusion, and range-ring geometry |
| `car/` | Android Auto service, surface renderer, and car timeline overlay |
| `widget/` | Glance UI, viewport persistence, tile snapshot rendering, background refresh |
| `ui/` | Phone activity and Compose UI |

The widget and location/heading/range-ring features are integrated in this
single app source tree. Their maintained component guides link to the canonical
files; standalone handoff copies are not part of the Gradle project.

## Shared services and state

[`GeoAutoApplication`](../app/src/main/java/com/geoauto/app/GeoAutoApplication.kt)
initializes MapLibre first, then
[`AppServicesContainer`](../app/src/main/java/com/geoauto/app/AppServicesContainer.kt)
constructs the shared HTTP client, telemetry/cache services, credential
provider, network monitor, and offline cache manager. MapLibre receives that
same OkHttp client through `HttpRequestUtil`.

[`LiveGeoRepository`](../app/src/main/java/com/geoauto/app/data/LiveGeoRepository.kt)
owns the canonical live location and identify state. Phone and car consumers
acquire/release location updates; the widget consumes persisted viewport state
and refreshes snapshots through WorkManager. Avoid adding parallel polling or
duplicating mutable location state in a presentation layer.

## Mapping and OGC conventions

- MapLibre Native renders the phone and Android Auto maps.
- OGC API - Tiles URLs must keep the standard tile matrix, row, column order:
  `{z}/{y}/{x}`. Layer configuration validates this order.
- OGC EDR CRS84 point requests use `POINT(lon lat)` (longitude first).
- Offline-capable layers are distinguished from real-time/network-only layers
  through `MapLayerConfig` and `CachePolicy`. EDR identify requests remain
  network operations.
- Shared OkHttp configuration handles the app's network telemetry and
  origin-scoped credentials. Never bypass it with a per-request client or log
  secrets.

## Temporal playback

[`TemporalPlaybackController`](../app/src/main/java/com/geoauto/app/temporal/TemporalPlaybackController.kt)
owns the phone's shared temporal playback model. It can display the OGC
observations timeline or Iowa Environmental Mesonet N0Q radar frames through
the same play, pause, speed, and scrub controls. Radar frames use the
five-minute WMS-T endpoint and discrete MapLibre raster sources so playback
switches opacity without replacing the active source. Live radar slides its
two-hour frame window while retaining the overlapping layers. Historical
windows are selectable from one to six hours, with timestamps aligned to UTC
five-minute boundaries. Frame preloads classify unavailable scans so the
controller can skip them. Each controller remains scoped to its map style and
is closed when that style is replaced. The Android Auto renderer continues to
own its separate presentation timeline.

## Android Auto lifecycle

[`GeoCarAppService`](../app/src/main/java/com/geoauto/app/car/GeoCarAppService.kt)
connects the car screen lifecycle to a
[`CarMapRenderer`](../app/src/main/java/com/geoauto/app/car/CarMapRenderer.kt).
The renderer owns the surface, virtual display, presentation, MapView, style,
and temporal layers. Surface size and stable-area changes must be respected;
release GL/display resources when the surface is destroyed. Implementation is
present, but Android Auto host behavior remains unverified (see
[implementation status](implementation-status.md)).

## Cross-cutting constraints

- `GeoAutoApplication` must call `MapLibre.getInstance(this)` before
  `HttpRequestUtil.setOkHttpClient(...)`; reversing this order can crash startup.
- `LiveGeoRepository`, `AppServicesContainer`, `MainActivity`,
  `GeoCarAppService`/`CarMapRenderer`, manifest, and Gradle files are shared
  integration points.
- Keep network security scoped. Do not enable global cleartext traffic to
  accommodate a development endpoint.
- Preserve credential confidentiality and origin scoping.
- The project-level test and runtime evidence, including known limitations, is
  maintained in [implementation status](implementation-status.md).
