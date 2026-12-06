# GeoSweep — Audit Remediation, Operational Gaps & Geospatial Differentiators Package

This standalone package implements every technical oversight, operational/marketing gap, and geospatial differentiator identified during the independent audit of `GeoAutoMap - Android Native App Draft`. It is structured so you can hand it directly to an external coding agent alongside your GitHub repository.

## Master Overview Table

| # | Area | Category | Priority | Target Artifacts | Key Gotcha Prevented |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **1** | `HostValidator` Release Gating | Android Auto | **Critical** | `GeoCarAppService.kt` | Play Store rejects `ALLOW_ALL_HOSTS_VALIDATOR` in release builds |
| **2** | Remove `RoutingInfo` Misuse | Android Auto | **Critical** | `GeoCarAppService.kt` | Fake `0.0 km` turn-by-turn steps trigger Car App review rejection |
| **3** | Split `CarTemplateUiState` | Android Auto | **High** | `GeoCarAppService.kt` | Calling `invalidate()` every 2s GPS tick triggers host throttling |
| **4** | Shared `OkHttpClient` + DI Seam | Architecture | **Critical** | `AppServicesContainer.kt` | Per-call `OkHttpClient` leaks sockets; `object` singletons block tests |
| **5** | `MapView` Compose Lifecycle | Phone UI | **High** | `MapViewLifecycleHost.kt` | Missing `onStart/onResume/onDestroy` causes GL leaks & black screens |
| **6** | MapLibre `11.8.0` + PMTiles | Offline / Tiles | **High** | `app-build.gradle.kts` | `OfflineManager` does NOT cache `pmtiles://` — use Tier 1 `filesDir` |
| **7** | API 36 + `.debug` Suffix + `.gitignore` | Repo / Ops | **High** | `app-build.gradle.kts`, `.gitignore` | Side-by-side dev/release installs & zero leaked `.jks` keys |
| **8** | Protocol Compatibility Matrix | Marketing / Docs | **Medium** | `03_MARKETING_OPS_AND_PROTOCOL_MATRIX.md` | Prevents 1-star reviews from unsupported Esri/WMS URLs |
| **9** | OSS vs. Monetization Clarity | Marketing / Docs | **Medium** | `03_MARKETING_OPS_AND_PROTOCOL_MATRIX.md` | Avoids community friction on `r/gis` & `r/selfhosted` |
| **10** | Legend & Color-Ramp Schema | OGC / UX | **Medium** | `GeoRecipeModels.kt` | OGC `/collections` rarely embeds color ramps — explicit schema needed |
| **11** | OGC API - EDR Corridor-Ahead & 4D | Differentiator | **High** | `OgcEdrCorridorClient.kt` | Strictly CRS84 `LINESTRING(lon lat, ...)` — never swap lat/lon |
| **12** | Cloud-Native Trio (STAC/COG/PMTiles/FGB) | Differentiator | **Roadmap** | `02_GEOSPATIAL_DIFFERENTIATORS_IMPLEMENTATION.md` | Use HTTP Range requests for PMTiles/FGB; TiTiler for dynamic COG |
| **13** | Multi-Layer Temporal + Swipe Curtain | Differentiator | **Roadmap** | `02_GEOSPATIAL_DIFFERENTIATORS_IMPLEMENTATION.md` | Lock heterogeneous cadences (5m radar + 15m satellite) to 1 UTC clock |
| **14** | Zero-Friction GeoRecipe QR / Deep Links | Differentiator | **High** | `GeoRecipeModels.kt`, `geosweep-sample-recipe.json` | Always strip `api_key`/`token` query params before sharing |
| **15** | Zero-Cloud On-Device Geofencing | Differentiator | **High** | `LocalGeofenceEngine.kt` | Local ray-casting + Haversine keeps zero-tracker promise intact |
| **16** | Scientific Provenance & Field Coords | Differentiator | **Medium** | `FieldCoordinateFormatter.kt` | Instant WGS84 DD, DMS & OGC WKT `POINT(lon lat)` copy |
