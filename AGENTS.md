# Agent Handoff

## Executable Guardrails (Run Before Claiming Done)

Most repo invariants are enforced by code, tests, and CI rather than prose. Run the matching gate for files you touch:

| Scope | Enforced By | What It Verifies |
| :--- | :--- | :--- |
| Android architecture, security, manifest, Gradle, ProGuard, catalog | `app/src/test/java/com/geoauto/app/policy/RepoPolicyContractTest.kt` | `compileSdk = 37.2` / `targetSdk = 36`, `app.geosweep`, `16 KB` `useLegacyPackaging = false`, APK v3 signing, `127.0.0.1`-only cleartext, backup exclusions, no `ACCESS_BACKGROUND_LOCATION` / ad SDKs / `EncryptedSharedPreferences` / `ALLOW_ALL_HOSTS_VALIDATOR` / `NavigationTemplate` / `WidgetSnapshotWorker.setForeground`, `THERMAL_STATUS_SEVERE` throttling, `StaleDataPolicy` `10 min`, `MapLibre.getInstance` ordering, UTF-8 no-BOM catalog, `AntimeridianRingSplitter` wiring |
| Android theme & contrast | `app/src/test/java/com/geoauto/app/ui/theme/GeoSweepThemeTest.kt` | Calibrated `Color.kt` tokens, `tnum`, `48.dp` touch target, WCAG AA `>= 4.5:1` on `DaySurface` (including `GeoSweepLightColorScheme.error`) |
| `site/`, `tools/`, `.github/workflows/deploy-pages.yml` | `python tools/checks/validate_site.py` + `python tools/checks/check_contrast.py` | Required files, zero inline executable `<script>`, CSP/headers, Cloudflare beacon count, canonical `https://geosweep.app/`, sitemap, Markdown links, WCAG AA CSS contrast |
| Public docs, QA matrix, catalog BOM, agent-doc paths | `python tools/checks/validate_repo_policy.py` | Banned/stale terms, `OGC API - Tiles` / `OGC API - EDR` spaced hyphens, `QA_TEST_MATRIX.csv` parity, no BOM on `default_ogc_catalog.json`, every backticked path in agent docs exists |

Specialist prose modules remain in `.agents/` **only** for judgment calls that cannot be checked statically (read the relevant file before editing that domain):
- Copy/editorial voice: [`.agents/01_TONE_LANGUAGE_AND_EDITORIAL.md`](.agents/01_TONE_LANGUAGE_AND_EDITORIAL.md)
- Visual design & print judgment: [`.agents/02_BRAND_CONSISTENCY_AND_COLOR_SYSTEM.md`](.agents/02_BRAND_CONSISTENCY_AND_COLOR_SYSTEM.md)
- Product scope, sideload track, open UX decisions: [`.agents/03_PRODUCT_SCOPE_AND_SIDELOAD_TRUTH.md`](.agents/03_PRODUCT_SCOPE_AND_SIDELOAD_TRUTH.md)
- API 36 / Android Auto engineering judgment: [`.agents/04_ANDROID_ENGINEERING_SECURITY_API36.md`](.agents/04_ANDROID_ENGINEERING_SECURITY_API36.md)
- Web security & GEO judgment: [`.agents/05_WEB_SECURITY_CSP_GEO_ZERO_COOKIE.md`](.agents/05_WEB_SECURITY_CSP_GEO_ZERO_COOKIE.md)
- QA & anti-fabrication: [`.agents/06_QA_EVIDENCE_AND_ANTI_FABRICATION.md`](.agents/06_QA_EVIDENCE_AND_ANTI_FABRICATION.md)
- Documentation maintenance workflow (skill): [`.agents/skills/geosweep-docs-maintenance/SKILL.md`](.agents/skills/geosweep-docs-maintenance/SKILL.md) (use when auditing, moving, or updating root/`docs/` Markdown; see [docs/AGENTS.md](docs/AGENTS.md))
- Branch promotion & release workflow (skill): [`.agents/skills/promoting-develop-to-main/SKILL.md`](.agents/skills/promoting-develop-to-main/SKILL.md) (use when promoting `develop` to `main`, compacting `changelog.d/` pre-PR, squash-merging under `Protect main`, realigning `develop`, or tagging `v*` releases)

## Irreducible Non-Negotiables

- **Identity & License:** Brand is `GeoSweep`, public package ID is `app.geosweep`, and license is **PolyForm Noncommercial 1.0.0** — always **"open-standards, source-available"**, never `"open source"`.
- **Truth Boundaries:** Never present v1.1+ features (`PMTiles`, `GeoRecipe`, `EDR /corridor`, `4D z-levels`, native `GeoJSON / OGC API - Features`) as shipping v1.0. (`STALE` threshold is enforced by `StaleDataPolicy` + `RepoPolicyContractTest.kt`.)
- **Anti-Fabrication & Escalation:** Separate **implemented**, **build/test verified**, and **runtime verified**. Never fabricate SHA-256 fingerprints, logs, or hardware captures. Mark external gaps `[!] Blocked on External Asset`. Stop after **two failed verification attempts** and ask the owner.
- **Shared Integration Points:** Avoid parallel edits to `LiveGeoRepository`, `AppServicesContainer`, `MainActivity`, `GeoCarAppService`/`CarMapRenderer`, `AndroidManifest.xml`, and Gradle files.
- **Never Commit/Log Secrets:** Release signing reads `keystore.properties` (gitignored) or `GEOSWEEP_*` env vars; never enable global cleartext to bypass TLS.
- **GitHub Rulesets:** `main` is protected by **Protect main** (ID `30951114`, `pull_request`-only admin bypass, linear squash-only PRs, `CodeQL` gate, and `Android CI` required checks; `android-quality.yml`'s `quality` check stays optional due to its `paths:` filter). Release tags `refs/tags/v*` are protected by **Protect release tags** (ID `30951115`, admin `always` bypass). See [docs/operations/release-signing-runbook.md](docs/operations/release-signing-runbook.md).

## Project Layout & Toolchain

- Two-module Gradle project: `:core` (pure Kotlin/JVM domain logic under `core/src/main/java/com/geoauto/app/`) and `:app` (Android UI/Auto/widget under `app/src/main/java/com/geoauto/app/`); docs index at [docs/README.md](docs/README.md); architecture at [docs/architecture.md](docs/architecture.md); runtime truth at [docs/implementation-status.md](docs/implementation-status.md).
- Windows toolchain: Miniforge at `%USERPROFILE%\miniforge3\envs\geoauto-android` (JDK 17 + Android SDK 37.2). See [docs/development.md](docs/development.md) and [START-EMULATOR.md](START-EMULATOR.md).
- Primary local commands:
  - `./gradlew :core:test :app:testPlayDebugUnitTest :app:testSideloadDebugUnitTest :app:lintVitalPlayRelease :app:assemblePlayDebug :app:assembleSideloadDebug`
  - `python tools/checks/validate_site.py; python tools/checks/validate_repo_policy.py; python tools/checks/check_contrast.py; python -m unittest discover -s tools/tests -p "test_*.py"`

## Windows Emulator & Automation Quirks (Cannot Be Statically Checked)

- **Read-only AVD lock recovery:** If `GeoAuto_API_35` fails with access-denied errors on `snapshot.lock.lock`, do **not** delete/wipe the AVD. Point `ANDROID_USER_HOME` and `ANDROID_EMULATOR_HOME` to `.\.emulator-user` and start `emulator.exe -avd GeoAuto_API_35 -read-only -no-snapshot -no-window -no-audio -gpu swiftshader_indirect`.
- **PowerShell 5.1 `sdkmanager.bat` quoting:** Wrap semicolon-delimited SDK package IDs in `cmd /c` (PS 5.1 splits `;`).
- **DHU limitation:** `GeoAuto_API_35` (`google_apis`) ships only `AndroidAutoStubPrebuilt` (`1.2.542030-stub`) without a head-unit server. Live DHU testing requires a Play-enabled image or physical Android 11+ device with full `com.google.android.projection.gearhead`.
- **`uiautomator dump` & Compose:** Always `rm -f /sdcard/*.xml` first and retry (MapLibre GL continuous frames cause idle timeouts). Check `dumpsys input_method` for `mInputShown=true` before tapping lower-sheet controls. Compose Material3 `Switch` reports `checkable="true"` on `android.view.View`. `ModalBottomSheet` opens half-expanded; scroll inside sheet bounds. When polling `geoauto_boot_health.xml`, match `start_timestamps_ms">[0-9]{10,}` (bare `[0-9]` false-matches XML declaration). Use inland coords (e.g. `-105.0, 40.0`) for EDR bottom-bar checks.
- **EDR endpoint quirk:** Pygeoapi demo accepts `f=json`, not `f=CoverageJSON` (HTTP 400). Legacy public demos can return HTTP 400/500; treat custom third-party EDR endpoints as upstream-dependent.
