# Moved architecture proposals and diagrams

Moved from the Git Integration & Architecture Suite. All are **historical proposals/concepts (v1.1+)**, not current v1.0 app behavior. They assume future modular layouts (`:feature-*`, `:core-*`), `PMTiles`, `GeoRecipe`, `EDR /corridor`, and `NavigationTemplate`. The current app uses package `app.geosweep` (namespace `com.geoauto.app`), `compileSdk = 37.2` / `targetSdk = 36`, a two-module Gradle build (`:core` + `:app`), and `MapWithContentTemplate` under `androidx.car.app.category.WEATHER`. Check [../../docs/architecture.md](../../docs/architecture.md) and [../../docs/implementation-status.md](../../docs/implementation-status.md) first.

| Folder | Contents |
| --- | --- |
| `architecture-diagrams/` | `generate_geosweep_diagrams.py` (matplotlib; writes PNGs next to the script) and the 3 concept PNGs: modular topology/DI, cache tiers/PMTiles, Android Auto/EDR corridor. The suite's stale protocol-matrix diagram was dropped. |
| `roadmap-specs/` | v1.1 specs: cloud-native geospatial, EDR 4D corridor/geofencing, synced temporal playback, swipe curtain and legend schema. |
| `proposals/` | Android Auto compliance/lifecycle guide and modular topology/DI/Git hygiene guide. |