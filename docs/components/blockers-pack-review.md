# Blockers pack and suite review

> **Historical review context.** Records per-file verdicts from evaluating the retired "Git Integration & Architecture Suite" against checked-in source. See [implementation-status.md](../implementation-status.md) for current verification state.

Review of the retired "Git Integration & Architecture Suite" technical packs against the checked-in `com.geoauto.app` source. Archived non-buildable `.txt` reference code lives in [library/03-android-engineering/proposals/reference-code](../../library/03-android-engineering/proposals/reference-code/README.md).

Legend: **Wired** = integrated in `com.geoauto.app`; **Present** = app already covers it; **Rejected**; **Proposal** = historical or deferred diff.

## geosweep-blockers-and-core-engines-pack

| Source file | Verdict | Notes |
| --- | --- | --- |
| `SafeModeRecoveryScreen.kt` | Wired & runtime-verified | [SafeModeRecoveryScreen.kt](../../app/src/main/java/com/geoauto/app/ui/SafeModeRecoveryScreen.kt): wired in [MainActivity.kt](../../app/src/main/java/com/geoauto/app/ui/MainActivity.kt). Runtime-verified on `GeoAuto_API_35` (`emulator-5554`): 3 launches within 10 s displayed the screen and all 4 recovery buttons worked. |
| `GeoSweepApplication.kt` (`CrashLoopSafeModeGuard`) | Wired & runtime-verified | [CrashLoopSafeModeGuard.kt](../../app/src/main/java/com/geoauto/app/diagnostics/CrashLoopSafeModeGuard.kt) + [BootHealth.kt](../../app/src/main/java/com/geoauto/app/diagnostics/BootHealth.kt), wired into [GeoAutoApplication.kt](../../app/src/main/java/com/geoauto/app/GeoAutoApplication.kt) and [MainActivity.kt](../../app/src/main/java/com/geoauto/app/ui/MainActivity.kt) (`markHealthy()` after 5 s). Tests: [CrashLoopSafeModeGuardTest.kt](../../app/src/test/java/com/geoauto/app/diagnostics/CrashLoopSafeModeGuardTest.kt). |
| `CarHostValidationProvider.kt`, `GeoCarAppService.kt` (feature-auto) | Wired & release-APK verified | [CarHostValidators.kt](../../app/src/main/java/com/geoauto/app/car/CarHostValidators.kt): wired into [GeoCarAppService.kt](../../app/src/main/java/com/geoauto/app/car/GeoCarAppService.kt) using `shouldAllowAllCarHosts(applicationInfo.flags)`. Unit-tested in [CarHostValidatorsTest.kt](../../app/src/test/java/com/geoauto/app/car/CarHostValidatorsTest.kt); `aapt2` confirmed non-debuggable release APK + packaged `hosts_allowlist_sample`. DHU host test still pending. |
| `WidgetViewportStore.kt` | Wired & unit-tested | Implemented per-`appWidgetId` state isolation (`lat_$id`, `deleteForWidget` on `onDeleted`, basemap-template validation, and `normalizeCenter/Zoom/Dimensions`). See [home-screen-widget.md](home-screen-widget.md). |
| `WidgetSnapshotWorker.kt` | Wired & unit-tested | Implemented per-widget `WorkManager` refresh with `Constraints(NetworkType.CONNECTED)` and `normalizePeriodicInterval`. See [home-screen-widget.md](home-screen-widget.md). |
| `WidgetSnapshotRenderer.kt`, `GeoMapAppWidget.kt`, `geosweep_widget_info.xml` | Present | Existing Widget* classes cover rendering/tiles/resize; pack's `Semaphore(6)` bounded tile fetch is a possible later optimisation. |
| `HeadingSensorFusion.kt` | Present / rejected | App has `HeadingSensorFusion` + pure, tested `HeadingFusionState` (GPS at driving speed, stationary lock). Pack depends on `app.geosweep.ogc.AntimeridianRingSplitter` and mixes ring geometry into the sensor class. |
| `OgcEdrClient.kt` + test | Present / rejected | App has `data/OgcEdrClient` with a format regression (`f=json`, not `CoverageJSON`) and `POINT(lon lat)` order. Pack requests `application/prs.coverage+json` and kotlinx-serialization (not a dependency). Sentinel (-999/NaN) to "--" mapping is a possible parser enhancement; not taken. |
| `CarMapRenderer.kt`, `GeoWeatherCarScreen.kt` | Present | App `CarMapRenderer` + `CarMapRendererStableAreaTest` exist. Pack's `createDisplayContext`, `onSurfaceChanged` resize, stable area and FPS cap should be checked against the app renderer by its owner; not diffed line-by-line. |
| `MainActivity.kt`, `AndroidManifest.xml`, `app/build.gradle.kts`, strings | Rejected (pack baseline); flavor split wired | Different package/modules; shared integration points. The `play` / `sideload` `distribution` flavor split (`ENFORCE_CAR_PARK_GATE`) was subsequently implemented in [app/build.gradle.kts](../../app/build.gradle.kts). |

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

