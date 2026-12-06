# Technical handoff materials for the next agent

This folder retains non-branding architecture, implementation references, and proposal packs. It is not the current app source tree and none of its starter repos should be copied over the checked-in app without source review.

## Current repository baseline

- The app is one `:app` Gradle module, namespace/application ID `com.geoauto.app`, compile/target SDK 35, min SDK 26.
- Current app architecture and verification are maintained in [`docs/architecture.md`](../docs/architecture.md) and [`docs/implementation-status.md`](../docs/implementation-status.md).
- Brand, launch, and the reconciled protocol matrix live under [`library/`](../library/). Source-checked suite findings are in [`library/03-android-engineering/APP_AND_BRAND_INTEGRATION_REVIEW.md`](../library/03-android-engineering/APP_AND_BRAND_INTEGRATION_REVIEW.md).
- Read the findings before using the technical proposals; several suites assume `app.geosweep`, API 36, a seven-module build, different dependency versions, and different Android Auto templates.

## Retained technical references

| Path | Contents | Status |
| --- | --- | --- |
| `01-architecture-and-git-migration/` | Android Auto, lifecycle, DI, Git hygiene, and execution guidance | Proposal material; verify against current app and current platform requirements. |
| `02-kotlin-gradle-code/` | Gradle and Kotlin integration snippets | Reference only. Package names, plugin/dependency versions, and architecture differ from this app. |
| `geosweep-api36-starter-repo/` | Earlier API 36 multi-module scaffold | Historical scaffold; not the current project baseline. |
| `geosweep-blockers-and-core-engines-pack/` | Proposed car, OGC, widget, and recovery implementation | Technical proposal pack; validate each component before adoption. |
| `geosweep-release-and-catalog-pack/` | Release/catalog examples and tests | Proposal material; verify signing, catalog trust, API, and policy assumptions. |
| `geosweep-tink-security-pack/` | Tink/credential security examples | Proposal material; compare with the app's existing Keystore AES-GCM/DataStore implementation before changing storage. |
| `sign_ogc_catalog.py` | Catalog signing utility | Retained as a technical reference; key management and verifier compatibility need review before use. |
| `GeoSweep — Master ADR & Policy Reconciliation Addendum.md` | Consolidated proposed system policies | Retained with a notice that it is historical and non-binding for this repository. |

The duplicate nested `geosweep-git-integration-suite/` and the marketing/branding folder have been removed after reconciliation into `library/`. No source code has been moved into the app as part of this cleanup.

Moved to the library: roadmap specs, architecture diagrams with their generator, and the Android Auto compliance and modular topology proposals now live under `library/03-android-engineering/` (`roadmap-specs/`, `architecture-diagrams/`, `proposals/`).
