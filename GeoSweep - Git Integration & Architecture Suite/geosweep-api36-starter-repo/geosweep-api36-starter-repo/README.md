# GeoSweep — API 36 Multi-Module Starter Repository

Canonical v1.0 Android repository implementing **ADR-001 through ADR-007** (reconciling gaps `S-01`–`S-28`).

## Locked Platform Baseline
- **Application ID:** `app.geosweep` (`.debug` suffix on debug builds)
- **SDK Targets:** `compileSdk = 36`, `targetSdk = 36`, `minSdk = 26` (Android Auto floor: API 30+)
- **Android Auto:** `androidx.car.app.category.WEATHER` + `MapWithContentTemplate`; 6-hour radar animation **paused while driving** (Park-only)
- **Storage & Security:** Standard Room (no SQLCipher), Tier-1 `files/basemaps/` vs Tier-2 `cache/ogc_tiles/`, Jetpack DataStore + Google Tink, and `data_extraction_rules.xml` / `backup_rules.xml` Keystore exclusions

## Module Topology
- `:app` — Application entry point, `GeoSweepApplication`, `AppServicesContainer`, manifest, backup/TLS rules
- `:core-ogc` — Pure Kotlin / JVM-only OGC API - Tiles & EDR URL builders, fair-use 429 backoff, ±180° antimeridian ring splitter, RFC 8142 `.geojsonl` logger, and offline JUnit + MockWebServer tests
- `:core-location` — Guarded `GeoForegroundLocationService` (active map/Auto sessions only, never geofencing)
- `:core-database` — Standard Room entities (including mandatory `attribution` field per layer)
- `:feature-map` — Phone map `ViewModel` with `SavedStateHandle` & zero-state denied-GPS support
- `:feature-auto` — Android Auto `WEATHER` `GeoCarAppService` & `GeoWeatherCarScreen` (`MapWithContentTemplate`)
- `:feature-widget` — Jetpack Glance 1.1.1 widget with per-`appWidgetId` isolation & `BitmapFactory` rendering

## Quick Verification
```bash
./gradlew :core-ogc:test
./gradlew assemblePlayDebug
```
