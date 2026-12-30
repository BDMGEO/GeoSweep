# GeoSweep — Master Engineering, Brand, & Launch Merge Bridge

**Planning playbook: reconcile against the current app before implementation**

## 1. Purpose & Scope

This document collects proposed work for consolidating the prototype identity with GeoSweep branding and release engineering. It is **not a binding migration order**: the checked-in app remains a single `:app` module using namespace/application ID `com.geoauto.app`, SDK 35, and existing shared services. Package ID, SDK target, Android Auto product category, module topology, and release strategy require explicit engineering decisions before migration.

Start with [`APP_AND_BRAND_INTEGRATION_REVIEW.md`](APP_AND_BRAND_INTEGRATION_REVIEW.md) for source-grounded current gaps. Treat the current implementation and verification guides in `docs/` as authoritative for feature status. The proposed sequence below is a planning aid; validate each item against current source, tests, compatibility needs, and applicable Android/Play requirements before implementing it.

## 2. Ordered Consolidation Sequence (7-Step Merge Plan)

| Step | Milestone | Execution Target & Deliverables | Verification Criteria |
| --- | --- | --- | --- |
| 01 | Brand integration (low-risk first slice) | • Apply the approved display name, app icon resources, notification icon/copy, and app-wide string resources from the actual `library/` paths.<br>• Integrate Compose tokens after adapting package names and checking contrast/accessibility.<br>• Keep application ID and SDK changes out of this slice. | App surfaces use the GeoSweep identity consistently; icon masks, day/night theme, large text, and widget sizes are inspected. See the integration review checklist. |
| 02 | Current app risk review | • Review release/debug host validation and whether the current car template/category matches the intended passive map product.<br>• Decouple high-frequency map updates from template invalidation.<br>• Decide whether automatic EDR-on-location should exist and define user control/rate limits.<br>• Define backup/restore treatment for Keystore-encrypted data. | Focused tests cover selected behavior; car-host and backup/restore claims are only recorded after corresponding runtime verification. |
| 03 | Project identity and platform decisions | • Decide whether to change `applicationId`/namespace, SDK targets, module topology, MapLibre/Car App versions, or car category.<br>• Plan preservation/export for existing local configuration before any package migration. | Written decision and migration/compatibility plan before source changes. Do not assume `app.geosweep` or SDK 36 is already the repository baseline. |
| 04 | Attribution, privacy, and user-facing claims | • Review widget basemap attribution/provider configuration, backup rules, privacy copy, and any About/licensing surface.<br>• Reconcile feature claims with current `docs/implementation-status.md`; proposed GeoRecipe, corridor, geofencing, provenance, and cloud-native support remain roadmap until implemented. | Required attribution is visible on each rendering surface; privacy/feature copy matches actual behavior. |
| 05 | Release build and CI | • Review the existing Gradle and workflow setup before adopting release signing, shrinking, or CI templates from `library/03-android-engineering/`.<br>• Keep private signing material outside source control. | Release configuration is reproducible and validated without committing credentials or signing keys. |
| 06 | Web, legal, and store preparation | • Maintain the live static site under `site/` (deployed via `.github/workflows/deploy-pages.yml`), regenerate web/social assets via `library/04-website-and-github-pages/`, and keep legal/launch drafts under `library/05-launch-seo-and-legal/` reconciled.<br>• Verify domains, fingerprints, current distribution requirements, and every capability statement before publication. | Deployed artifacts and legal/store claims are checked against the final application and current external requirements. |
| 07 | QA and submission readiness | • Use `library/03-android-engineering/QA_TEST_MATRIX.csv` and device/host tests appropriate to the actual supported targets.<br>• Do not use the old Pixel XL/Android 10 Android Auto target assumption; validate the supported device matrix first. | Test evidence is recorded in the current implementation-status guide; submission readiness is not inferred from a successful build. |

## 3. Proposed Diagnostics & Privacy Guardrail

The audit package proposes a zero-tracker privacy model and user-controlled diagnostic sharing. Confirm and document the product's telemetry policy before making public privacy claims. Do not add third-party telemetry SDKs without an explicit product/privacy review.

**Proposed production crash/ANR approach:** Rely on platform/store reporting rather than adding a third-party SDK, subject to release-channel and privacy review.

**Proposed beta/in-field triage:** A localized, opt-in “Copy Diagnostic Summary” flow could provide scrubbed diagnostics for user-initiated sharing. The current app does not have this user-facing flow; `DiagnosticsLogger` currently has no event recording call sites. Define redaction, included fields, and retention before implementation.

## 4. Quick-Reference Asset Map

Use the current repository locations below. The former `GeoSweep - Brand & Marketing Suite/` path is stale and should not be used in new handoffs:

```text
library/
├── 01-brand-and-icons/          # identity, color/type rules, icon art, brand guidance
├── 02-animated-logos/            # animated logo assets and use instructions
├── 03-android-engineering/      # Android resources, design tokens, CI, QA, integration review
├── 04-website-and-github-pages/ # web graphics generator and source OG/favicon/PWA assets (live site is in site/)
├── 05-launch-seo-and-legal/     # store, privacy, terms, notices, compliance material
└── 06-marketing-and-promo/      # launch and promotional content
```

Before using any supplied implementation or launch material, verify it against the app's current source and the source-of-truth status page. This library is collateral and planning guidance; it is not the Android module itself.
