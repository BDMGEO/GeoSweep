# Master Multi-Agent Git Integration Prompt (GeoSweep v1.0 → v1.1)

Use this prompt to orchestrate a team of specialized coding agents (e.g., Architecture/Gradle Agent, Android Auto Agent, Geospatial Core Agent, and QA/CI Agent) against your new `GeoSweep` Git repository.

---

## Context & Canonical Inputs
Read all files in `GeoSweep-Git-Integration-Suite/`:
- `01-architecture-and-git-migration/` (Compliance, DI, Git hygiene)
- `02-kotlin-gradle-code/` (Starter Gradle, Kotlin, `.gitignore`)
- `03-geospatial-v1.1-roadmap/` (PMTiles, STAC/COG, EDR Corridor, Swipe Curtain, Geofencing)
- `04-marketing-protocol-and-ops/` (Protocol Matrix, GeoRecipe Presets, Licensing/AAOS)

---

## Agent Workstreams (Parallelizable)

### Agent 1 — Build, Topology & DI Lead
1. Initialize the 7-module Gradle workspace (`:app`, `:core-ogc`, `:core-location`, `:core-database`, `:feature-map`, `:feature-auto`, `:feature-widget`) using `settings.gradle.kts`, `libs.versions.toml`, and `app-build.gradle.kts`.
2. Enforce `applicationId = "app.geosweep"`, `debug { applicationIdSuffix = ".debug" }`, `compileSdk = 36`, `targetSdk = 36`, `minSdk = 26`, and `sideload` vs `play` product flavors.
3. Wire `GeoSweepApplication` + `AppServicesContainer` with a single shared `OkHttpClient` registered via `HttpRequestUtil.setOkHttpClient(...)`.
4. Commit `.gitignore` first and verify zero secrets or `com.geoauto.app` leftovers remain.

### Agent 2 — Android Auto & Multi-Surface UI Lead
1. Integrate `GeoCarAppService.kt` with flavor-gated `HostValidator`, `distinctUntilChanged` template state, and compliant `NavigationTemplate` (no `RoutingInfo` telemetry misuse, no `navigationStarted()` during passive viewing).
2. Wire `CarMapRenderer` using `createDisplayContext(vd.display)`, `onSurfaceChanged` resize, `stableArea` padding, `setMaximumFps(30)`, and per-surface `LocationAndRangeOverlayManager`.
3. Wire `MainActivity` `MapView` with `DisposableEffect` lifecycle forwarding (`onStart`/`onResume`/`onPause`/`onStop`/`onDestroy`) and `TemporalDateStampOverlay`.
4. Fix Glance widget (`BitmapFactory.decodeFile`, `Spacer`, `onAppWidgetOptionsChanged`, `Semaphore(6)` parallel tile fetch).

### Agent 3 — Geospatial Core & v1.1 Differentiators Lead
1. Implement `SharedNetworkAndEdr.kt`: `User-Agent: GeoSweep/1.0 (+https://geosweep.app)`, HTTP 429 `Retry-After` backoff, opt-in auto-EDR, full CoverageJSON unit/null/time-series parsing, and EDR `/corridor` ahead-of-vehicle queries.
2. Implement `PmtilesAndGeoRecipe.kt`: Tier 1 `.pmtiles` offline storage manager (isolated from Tier 2 250 MB volatile radar cache), `geosweep://preset` deep-link/QR parser, and on-device point-in-polygon proximity alerts.
3. Implement synchronized multi-layer UTC timeline playback, phone-only split-screen swipe curtain, and MGRS/USNG/WKT coordinate provenance utilities.

### Agent 4 — Deterministic QA & CI Lead
1. Add `MockWebServer` unit tests in `:core-ogc` covering `{z}/{y}/{x}` normalization, `POINT(lon lat)` WKT ordering, EDR `/corridor` LINESTRING projection, CoverageJSON unit/null parsing, HTTP 429 backoff, and DST-safe UTC 6-hour timeline progress.
2. Add unit tests in `:core-location` covering geodesic `1 / 2.5 / 5 mi` rings and point-in-polygon geofence entry/distance alerts.
3. Verify `./gradlew lintDebug testDebugUnitTest assembleSideloadDebug bundlePlayRelease` succeeds cleanly under JDK 17.
