# GeoSweep — Git Integration & Architecture Suite

**Canonical Package:** `app.geosweep` (Debug: `app.geosweep.debug`)  
**Target Platform:** Android 16 (`compileSdk = 36`, `targetSdk = 36`, `minSdk = 26`; Android Auto projected floor API 30+)  
**Core Stack:** Kotlin 2.0+, Jetpack Compose, MapLibre Native Android (`13.5.5`), Android for Cars App Library (`1.7.0`), Jetpack Glance (`1.1.1`), OkHttp (`4.12.0`), Kotlinx Serialization.

This suite consolidates every architectural fix, Android Auto compliance remediation, operational guardrail, marketing/protocol gap, and v1.1 cloud-native geospatial specification needed to migrate **GeoAutoMap** into a clean, production-grade **GeoSweep** Git repository.

---

## Folder Map

| Folder | Purpose | Key Deliverables |
| :--- | :--- | :--- |
| `01-architecture-and-git-migration/` | Top-level migration playbooks, Android Auto fixes, DI & lifecycle contracts, and multi-agent execution prompt | `00_README_GIT_INTEGRATION.md`, `01_ANDROID_AUTO_COMPLIANCE_AND_LIFECYCLE.md`, `02_MODULAR_TOPOLOGY_DI_AND_GIT_HYGIENE.md`, `03_MULTI_AGENT_EXECUTION_PROMPT.md` |
| `02-kotlin-gradle-code/` | Drop-in Gradle, Kotlin, and repo config files ready to commit | `settings.gradle.kts`, `libs.versions.toml`, `app-build.gradle.kts`, `gitignore-template.txt`, `GeoCarAppService.kt`, `SharedNetworkAndEdr.kt`, `MapViewLifecycleAndDI.kt`, `PmtilesAndGeoRecipe.kt` |
| `03-geospatial-v1.1-roadmap/` | Next-generation geospatial differentiators missing from other Android map apps | `01_CLOUD_NATIVE_GEOSPATIAL_SPEC.md`, `02_EDR_4D_CORRIDOR_AND_GEOFENCING_SPEC.md`, `03_SYNCED_TEMPORAL_PLAYBACK_AND_SWIPE_CURTAIN.md` |
| `04-marketing-protocol-and-ops/` | Protocol matrix, OSS/monetization decision, AAOS boundary, closed-testing plan, and GeoRecipe presets | `01_PROTOCOL_AND_SERVER_COMPATIBILITY_MATRIX.md`, `02_LICENSING_MONETIZATION_AND_AAOS_DECISION.md`, `03_GEORECIPE_PRESETS_AND_DEMO_CAPTURE_GUIDE.md` |
| `05-diagrams-and-python-scripts/` | Reproducible Python diagram script and 4 high-resolution PNG diagrams | `generate_geosweep_diagrams.py`, `01_modular_topology_and_di.png`, `02_cache_tiers_and_pmtiles_pipeline.png`, `03_android_auto_coolwalk_and_edr_corridor.png`, `04_protocol_compatibility_matrix.png` |

---

## Recommended Git Integration Sequence

1. **Bootstrap Repo Hygiene First:** Copy `02-kotlin-gradle-code/gitignore-template.txt` to `.gitignore` before your first push so signing keys (`*.jks`, `keystore.properties`) and OGC test tokens never enter Git history.
2. **Apply Multi-Module Gradle & Version Catalog:** Drop in `settings.gradle.kts`, `gradle/libs.versions.toml`, and `app/build.gradle.kts` (`app.geosweep`, `.debug` suffix, `sideload` vs `play` product flavors, API 36, MapLibre `13.5.5`, Car App `1.7.0`).
3. **Wire DI Seam & Lifecycle Fixes:** Replace singleton `object LiveGeoRepository` calls with `AppServicesContainer` (`MapViewLifecycleAndDI.kt`) and attach `DisposableEffect` lifecycle forwarding to every `MapView`.
4. **Fix Android Auto Blockers:** Replace `GeoCarAppService.kt` with the flavor-gated `HostValidator`, `distinctUntilChanged` template invalidation, and compliant `NavigationTemplate` (no `RoutingInfo` misuse).
5. **Unify Networking & Storage Tiers:** Wire `SharedNetworkAndEdr.kt` (single `OkHttpClient` shared with MapLibre via `HttpRequestUtil.setOkHttpClient`) and `PmtilesAndGeoRecipe.kt` (Tier 1 `.pmtiles` storage separated from Tier 2 volatile radar cache).
6. **Publish Compatibility Matrix & Presets:** Add `04-marketing-protocol-and-ops/01_PROTOCOL_AND_SERVER_COMPATIBILITY_MATRIX.md` and `04_protocol_compatibility_matrix.png` to your GitHub README and `geosweep.app`.
7. **Archive Superseded Drive Drafts:** Keep Git as the single source of truth; move old `com.geoauto.app` / API 35 drafts and duplicate brand folders into `_archive/`.
