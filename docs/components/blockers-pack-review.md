# Blockers pack and suite review

Review of the retired "Git Integration & Architecture Suite" technical packs against the checked-in `com.geoauto.app` source. Nothing here is build- or runtime-verified: new files were **not compiled or run** by this review (the coordinator builds). Existing source, manifest and Gradle files were not modified. Archived code lives in [library/03-android-engineering/proposals/reference-code](../../library/03-android-engineering/proposals/reference-code/README.md) (non-buildable `.txt`).

Legend: **Integrated** = new, unwired file added; **Present** = app already covers it; **Rejected**; **Proposal** = diff to apply by the owner of the shared file.

## geosweep-blockers-and-core-engines-pack

| Source file | Verdict | Notes |
| --- | --- | --- |
| `SafeModeRecoveryScreen.kt` | Integrated (unwired) | [SafeModeRecoveryScreen.kt](../../app/src/main/java/com/geoauto/app/ui/SafeModeRecoveryScreen.kt): Compose material3 only; callbacks supplied by caller; wording adapted (no catalog claims). |
| `GeoSweepApplication.kt` (`CrashLoopSafeModeGuard`) | Integrated (unwired) | [CrashLoopSafeModeGuard.kt](../../app/src/main/java/com/geoauto/app/diagnostics/CrashLoopSafeModeGuard.kt) with a `BootHealthStore` seam, injectable clock and a real 10 s window (pack counted forever). Tests: [CrashLoopSafeModeGuardTest.kt](../../app/src/test/java/com/geoauto/app/diagnostics/CrashLoopSafeModeGuardTest.kt). Wiring (Application, MainActivity routing, `markBootHealthy` after stable frame, cache clearing) is **proposal**; those are shared files. |
| `CarHostValidationProvider.kt`, `GeoCarAppService.kt` (feature-auto) | Integrated (unwired) | [CarHostValidators.kt](../../app/src/main/java/com/geoauto/app/car/CarHostValidators.kt): provider interface + `create(context, allowAll)`. Current `GeoCarAppService` still returns `ALLOW_ALL_HOSTS_VALIDATOR`. Proposal: pass a flavor/BuildConfig flag (requires Gradle `buildConfigField`, off-limits here); default for non-sideload builds should be the allowlist. `GeoWeatherCarScreen` and `WEATHER` category rejected: the app uses a navigation-style map template/category already declared in the manifest. |
| `WidgetViewportStore.kt` | Proposal | Pack keys state per `appWidgetId` (delete on widget removal, `updateDimensions`, `markRendered`). App store is a single global viewport, so multiple widgets share state. Proposed diff: add `appWidgetId` to all keys (`lat_$id` ...), migrate the legacy global keys as defaults, call `deleteForWidget` from `GeoMapAppWidget` receiver `onDeleted`, keep the existing basemap-template validation and `normalizeCenter/Zoom/Dimensions` (the pack's `coerceIn` limits are looser and drop validation: **do not** take those). |
| `WidgetSnapshotWorker.kt` | Proposal | Pack adds per-widget input data, network constraint and iterating Glance ids. App worker is simpler and handles cancellation correctly. Take only: `Constraints(NetworkType.CONNECTED)` and per-id rendering once the viewport store is per-widget; keep `normalizePeriodicInterval`. |
| `WidgetSnapshotRenderer.kt`, `GeoMapAppWidget.kt`, `geosweep_widget_info.xml` | Present | Existing Widget* classes cover rendering/tiles/resize; pack's `Semaphore(6)` bounded tile fetch is a possible later optimisation. |
| `HeadingSensorFusion.kt` | Present / rejected | App has `HeadingSensorFusion` + pure, tested `HeadingFusionState` (GPS at driving speed, stationary lock). Pack depends on `app.geosweep.ogc.AntimeridianRingSplitter` and mixes ring geometry into the sensor class. |
| `OgcEdrClient.kt` + test | Present / rejected | App has `data/OgcEdrClient` with a format regression (`f=json`, not `CoverageJSON`) and `POINT(lon lat)` order. Pack requests `application/prs.coverage+json` and kotlinx-serialization (not a dependency). Sentinel (-999/NaN) to "--" mapping is a possible parser enhancement; not taken. |
| `CarMapRenderer.kt`, `GeoWeatherCarScreen.kt` | Present | App `CarMapRenderer` + `CarMapRendererStableAreaTest` exist. Pack's `createDisplayContext`, `onSurfaceChanged` resize, stable area and FPS cap should be checked against the app renderer by its owner; not diffed line-by-line. |
| `MainActivity.kt`, `AndroidManifest.xml`, `app/build.gradle.kts`, strings | Rejected | Different package/flavors/modules; shared integration points. Flavor idea (`sideload`/`play`, `ALLOW_ALL_CAR_HOSTS`) is recorded as proposal above. |

## geosweep-api36-starter-repo

| Source | Verdict |
| --- | --- |
| Gradle files, `libs.versions.toml`, CI workflow, `proguard-rules.pro`, XML resources, manifest | Rejected as baseline (API 36, seven modules, other versions); archived under `starter-repo-scaffold/`. CI workflow is a reasonable starting point if CI is wanted. |
| `AppServicesContainer`, `GeoSweepApplication`, database, location service, `MapViewModel`, widget, car screen | Present (app has equivalents) or rejected; archived as `.txt`. Pure OGC utilities from this repo were handled separately (see [ogc-utilities.md](ogc-utilities.md)). |
| `docs/ADR_MASTER_RECONCILIATION.md` | Moved to [proposals](../../library/03-android-engineering/proposals/Starter_Repo_ADR_Master_Reconciliation.md). |

## 02-kotlin-gradle-code

| Source | Verdict |
| --- | --- |
| `app-build.gradle.kts`, `settings.gradle.kts`, `libs.versions.toml` | Rejected (version/topology mismatch). Archived. |
| `GeoCarAppService.kt`, `MapViewLifecycleAndDI.kt` | Present / reference; archived. |
| `SharedNetworkAndEdr.kt` | Present (`SharedOkHttpFactory`, `OgcEdrClient`); 429 `Retry-After` backoff and `/corridor` are possible future work. Archived. |
| `PmtilesAndGeoRecipe.kt` | Rejected for now (new feature: PMTiles tier, deep links, geofence). Archived. |
| `gitignore-template.txt` | Archived; compare with the repository `.gitignore`. |

## Master ADR addendum and 01-architecture-and-git-migration

- Addendum moved to [Master_ADR_Policy_Reconciliation_Addendum.md](../../library/03-android-engineering/proposals/Master_ADR_Policy_Reconciliation_Addendum.md); historical, non-binding.
- `01-architecture-and-git-migration/` docs remain in the suite folder with fixed links.

