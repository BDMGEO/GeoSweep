# Reference code (NOT buildable)

Rejected or unintegrated snippets from the retired "Git Integration & Architecture Suite". They target the
proposed `app.geosweep` / API 36 / multi-module baseline, not this single-module `com.geoauto.app` app.
Kotlin files carry a `.txt` suffix so tooling never compiles them. Do not copy them over `app/` unreviewed.

| Folder | Origin | Notes |
| --- | --- | --- |
| `02-kotlin-gradle-code/` | Suite `02-kotlin-gradle-code` | Gradle/TOML and Kotlin sketches (shared OkHttp+EDR, PMTiles recipe, MapView lifecycle). |
| `blockers-pack-widget/` | blockers pack, `feature-widget` | Per-`appWidgetId` viewport store and worker (see proposal in `docs/components/blockers-pack-review.md`). |
| `blockers-pack-auto-app/` | blockers pack | Flavor-gated host validator wiring in the Application. Pure pieces were re-implemented in `app/` as `CarHostValidators`. |
| `starter-repo-scaffold/` | `geosweep-api36-starter-repo` | Seven-module Gradle scaffold, CI workflow, manifest, XML resources, Kotlin sketches. |

Reconciliation of what was adopted: [docs/components/blockers-pack-review.md](../../../../docs/components/blockers-pack-review.md).

| `blockers-pack-other/` | blockers pack | Remaining pack sources (EDR client, heading fusion, car renderer, MainActivity, snapshot renderer, widget, tests). Superseded by existing app classes; kept for comparison. |
