# GeoSweep â€” Git Integration & Architecture Suite

> **Reference only:** This suite assumes a proposed `app.geosweep` / API 36 / multi-module baseline that is not the checked-in app. Use [`../NEXT_AGENT_README.md`](../NEXT_AGENT_README.md) and the source-checked findings in `library/` before reusing snippets or plans.

**Proposed target only:** `app.geosweep` (debug `app.geosweep.debug`), SDK 36, and the dependency versions below are not the checked-in repository baseline. The current app baseline is recorded in [`../NEXT_AGENT_README.md`](../NEXT_AGENT_README.md) and the root [documentation index](../../docs/README.md).

**Proposed stack:** Kotlin 2.0+, Jetpack Compose, MapLibre Native Android (`13.5.5`), Android for Cars App Library (`1.7.0`), Jetpack Glance (`1.1.1`), OkHttp (`4.12.0`), Kotlinx Serialization.

This suite collects proposed architecture changes, Android Auto reviews, operational guardrails, protocol guidance, and geospatial roadmap notes for a possible GeoAutoMap-to-GeoSweep migration. It has not been validated as a complete migration plan for the checked-in app.

---

## Folder Map

| Folder | Purpose | Key Deliverables |
| :--- | :--- | :--- |
| `01-architecture-and-git-migration/` | Top-level migration playbooks, Android Auto fixes, DI & lifecycle contracts, and multi-agent execution prompt | `00_README_GIT_INTEGRATION.md`, (moved to `library/03-android-engineering/proposals/`) `03_MULTI_AGENT_EXECUTION_PROMPT.md` |
| `../../library/03-android-engineering/proposals/reference-code/02-kotlin-gradle-code/` | Archived (non-buildable `.txt`) sample Gradle, Kotlin, and repo config files; validate before use | `settings.gradle.kts`, `libs.versions.toml`, `app-build.gradle.kts`, `gitignore-template.txt`, `GeoCarAppService.kt`, `SharedNetworkAndEdr.kt`, `MapViewLifecycleAndDI.kt`, `PmtilesAndGeoRecipe.kt` |

---

## Proposed Integration Sequence (Review Against Current App First)

1. **Bootstrap Repo Hygiene First:** Copy `library/03-android-engineering/proposals/reference-code/02-kotlin-gradle-code/gitignore-template.txt` to `.gitignore` before your first push so signing keys (`*.jks`, `keystore.properties`) and OGC test tokens never enter Git history.
2. **Apply Multi-Module Gradle & Version Catalog:** Drop in `settings.gradle.kts`, `gradle/libs.versions.toml`, and `app/build.gradle.kts` (`app.geosweep`, `.debug` suffix, `sideload` vs `play` product flavors, API 36, MapLibre `13.5.5`, Car App `1.7.0`).
3. **Wire DI Seam & Lifecycle Fixes:** Replace singleton `object LiveGeoRepository` calls with `AppServicesContainer` (`MapViewLifecycleAndDI.kt`) and attach `DisposableEffect` lifecycle forwarding to every `MapView`.
4. **Fix Android Auto Blockers:** Replace `GeoCarAppService.kt` with the flavor-gated `HostValidator`, `distinctUntilChanged` template invalidation, and compliant `NavigationTemplate` (no `RoutingInfo` misuse).
5. **Unify Networking & Storage Tiers:** Wire `SharedNetworkAndEdr.kt` (single `OkHttpClient` shared with MapLibre via `HttpRequestUtil.setOkHttpClient`) and `PmtilesAndGeoRecipe.kt` (Tier 1 `.pmtiles` storage separated from Tier 2 volatile radar cache).
6. **Review Compatibility Claims:** Use the source-reconciled [`library/05-launch-seo-and-legal/10_PROTOCOL_COMPATIBILITY_AND_ROADMAP.md`](../../library/05-launch-seo-and-legal/10_PROTOCOL_COMPATIBILITY_AND_ROADMAP.md) before publishing protocol claims.
7. **Keep Technical References Separate:** The checked-in `app/` source and root `docs/` remain canonical. This folder contains proposals and starter references, not the current application architecture.

Note: roadmap specs and diagrams moved to `library/03-android-engineering/roadmap-specs/` and `architecture-diagrams/`.

