# Moved architecture proposals and diagrams

Moved from the Git Integration & Architecture Suite. All are **proposals/concepts**, not current app behavior. They assume package `app.geosweep`, API 36 and a multi-module build; the app is `com.geoauto.app`, API 35, single `:app` module. Check [../../docs/architecture.md](../../docs/architecture.md) and [APP_AND_BRAND_INTEGRATION_REVIEW.md](APP_AND_BRAND_INTEGRATION_REVIEW.md) first.

| Folder | Contents |
| --- | --- |
| `architecture-diagrams/` | `generate_geosweep_diagrams.py` (matplotlib; writes PNGs next to the script) and the 3 concept PNGs: modular topology/DI, cache tiers/PMTiles, Android Auto/EDR corridor. The suite's stale protocol-matrix diagram was dropped. |
| `roadmap-specs/` | v1.1 specs: cloud-native geospatial, EDR 4D corridor/geofencing, synced temporal playback, swipe curtain and legend schema. |
| `proposals/` | Android Auto compliance/lifecycle guide and modular topology/DI/Git hygiene guide. |