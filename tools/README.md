# Repository Tooling Inventory (`tools/`)

Complete inventory of utility scripts, validators, asset builders, Windows
emulator/DHU/hardware helpers, release/signing scripts, and Python tests for
**GeoSweep** (`app.geosweep`). Run commands from the repository root.

> **Scope note:** No Gradle files (`*.gradle.kts`) invoke scripts under `tools/`.
> Brand, social, and print asset generators live alongside their asset suites
> under `library/` (see [Related tools outside `tools/`](#related-tools-outside-tools)).

## Python Quality Checks

Use Python 3.11 or later. Install the pinned development tools in a local
environment and activate it before committing. In PowerShell, run

~~~powershell
python -m venv .cache/quality
.\.cache\quality\Scripts\Activate.ps1
python -m pip install -r requirements-dev.txt
pre-commit install
~~~

If Git already uses the repository's [.githooks](../.githooks/) directory,
keep that configuration and skip the install command. On Linux, activate
the environment with `source .cache/quality/bin/activate`.

Ruff fixes safe lint findings and formats staged Python files. Review the
changes and stage them again before retrying the commit. The contract check
compares tracked files against Ruff discovery, validates NumPy docstrings,
and runs strict mypy across the project, including hidden automation scripts.
CI runs the following read-only checks.

~~~shell
ruff check .
ruff format --check .
python tools/checks/check_python_contracts.py
python tools/run_checks.py
~~~

Use typed parameters and return values, including for private functions.
Document public APIs with an imperative summary and NumPy sections for
parameters, attributes, returned or yielded values, and raised exceptions
as applicable. Review the meaning of those descriptions against callers and tests.
The type stubs support static checks. Running asset generators still requires
their runtime dependencies and source assets.

## Directory Layout

| Path | Contents |
| --- | --- |
| [`tools/`](./) | Root inventory (`README.md`) and unified check entrypoint (`run_checks.py`) |
| [`checks/`](checks/) | Site, repo-policy, docs/web hygiene, change-scope, icon SVG, contrast, live HTTP header, and 16 KB ELF alignment checks |
| [`builders/`](builders/) | Static docs/LLM corpus, press kit, manifest, and offline widget boundary builders |
| [`android/`](android/) | Windows emulator, Android Auto DHU, and physical-device QA PowerShell helpers |
| [`automation/`](automation/) | Local CI runner and Windows automation helpers |
| [`release/`](release/) | Offline Ed25519 catalog signer and local GitHub Release publishing fallback |
| [`tests/`](tests/) | Python unit and property-based tests for tooling checks |

*(Gitignored runtime cache: `tools/__pycache__/` and subfolder `__pycache__/` directories store Python `.pyc` bytecode caches and are not tracked in Git.)*

---

## Full File Inventory

Status legend:
- **Active (CI)** — executed or imported directly/indirectly in GitHub Actions workflows.
- **Manual / conditional** — run locally, on demand, during releases, or on physical hardware; not executed automatically in CI.

### Root (`tools/`)

| File | Status | Primary Caller / Evidence | Purpose (Inputs -> Outputs) |
| --- | --- | --- | --- |
| [`README.md`](README.md) | Active (docs) | `docs/README.md`, `android-ci.yml` path filter | Root inventory & usage reference for `tools/` |
| [`run_checks.py`](run_checks.py) | Active (CI) | `.github/workflows/android-ci.yml`, `.github/workflows/deploy-pages.yml`, `CONTRIBUTING.md` | Runs `checks/validate_site.py`, `checks/validate_repo_policy.py`, `checks/check_contrast.py`, and discovers all `tests/test_*.py` |

### Checks (`tools/checks/`)

| File | Status | Primary Caller / Evidence | Purpose (Inputs -> Outputs) |
| --- | --- | --- | --- |
| [`checks/validate_site.py`](checks/validate_site.py) | Active (CI) | Imported by `run_checks.py` and `tests/test_tooling_properties.py`; `deploy-pages.yml` `paths:` | Validates `site/` required files, CSP/beacon hygiene, zero inline scripts/styles, `sitemap.xml`, `press-kit.zip`, `press-kit.json` size/SHA-256 parity, banned terms, `library/` duplicates, and Markdown links |
| [`checks/validate_repo_policy.py`](checks/validate_repo_policy.py) | Active (CI) | Imported by `run_checks.py` and `tests/test_repo_policy.py`; `deploy-pages.yml` `paths:` | Validates public-doc editorial rules, `OGC API - Tiles`/`EDR` spaced hyphens, `docs/QA_TEST_MATRIX.csv` parity, BOM-free `default_ogc_catalog.json`, and backticked paths in agent docs |
| [`checks/check_contrast.py`](checks/check_contrast.py) | Active (CI) | Imported by `run_checks.py`; `deploy-pages.yml` `paths:` | Checks WCAG 2.x AA (`>= 4.5:1`) contrast ratios for Night HUD / Daylight tokens and same-rule CSS pairs in `site/` |
| [`checks/check_live_headers.py`](checks/check_live_headers.py) | Manual / conditional | Referenced by `checks/validate_site.py` warning output | Sends HTTP `HEAD` to `https://geosweep.app/` (or custom URL arg) to verify live security headers (not run in offline CI) |
| [`checks/check_docs_hygiene.py`](checks/check_docs_hygiene.py) | Manual / conditional | `docs/README.md`, `tools/automation/run-ci-local.ps1` | Validates Markdown structure, heading hierarchy, and repository documentation hygiene |
| [`checks/check_web_hygiene.py`](checks/check_web_hygiene.py) | Manual / conditional | `tools/automation/run-ci-local.ps1` | Checks `site/` HTML/CSS/asset hygiene rules beyond core `validate_site.py` checks |
| [`checks/check_changes.py`](checks/check_changes.py) | Manual / conditional | Local pre-commit / PR triage | Reports newly added files over the configured size limit |
| [`checks/check_python_contracts.py`](checks/check_python_contracts.py) | Active (CI) | Pre-commit and Android CI | Checks Python file discovery, public API documentation, and strict typing |
| [`checks/check_icons.mjs`](checks/check_icons.mjs) | Manual / conditional | `docs/checklists/media-pipeline.md` | Validates SVG icon cleanliness, metadata stripping, and safe inline markup via Node.js |
| [`checks/verify_16kb_elf_alignment.py`](checks/verify_16kb_elf_alignment.py) | Active (CI) | Executed by `android-ci.yml` and `release.yml`; imported by `tests/test_16kb_alignment.py` and `tests/test_tooling_properties.py`; called by `android/verify_hardware_and_dhu.ps1` and `release/publish_github_release.ps1` | Verifies strict 16 KB (`0x4000`) ELF64 `PT_LOAD`, `PT_GNU_RELRO`, and APK `ZIP_STORED` offsets inside `.apk` / `.aab` artifacts |

### Builders (`tools/builders/`)

| File | Status | Primary Caller / Evidence | Purpose (Inputs -> Outputs) |
| --- | --- | --- | --- |
| [`builders/build_llms_corpus.py`](builders/build_llms_corpus.py) | Active (CI) | Executed by `android-ci.yml` and `deploy-pages.yml` (`git diff --exit-code`) | Converts `site/docs/*.html` and core `site/*.html` -> `site/docs/*.md` mirrors and `site/llms-full.txt` |
| [`builders/build_press_kit.py`](builders/build_press_kit.py) | Manual / conditional | `docs/components/github-pages-website.md`, `library/04-website-and-github-pages/README.md` | Copies 12 canonical brand assets from `library/` to `site/assets/` and deterministically builds `site/press-kit.zip` (28 entries; reads `site/og-image-1200x630.png` + `library/` sources) |
| [`builders/build_press_kit_manifest.py`](builders/build_press_kit_manifest.py) | Manual / conditional | `docs/SITE_UPDATE_CHECKLIST.md` (historical); parity enforced by `checks/validate_site.py` | Computes exact byte size and SHA-256 of `site/press-kit.zip` -> `site/press-kit.json` (fallback version read from `app/build.gradle.kts`) |
| [`builders/build_widget_boundaries.py`](builders/build_widget_boundaries.py) | Manual / conditional | Output consumed by `app/src/main/java/com/geoauto/app/map/WidgetBoundaryOverlayDrawer.kt` | External `--input-dir` (Natural Earth 1:50m + US Census 20m GeoJSON/JSON, not in repo) -> `app/src/main/assets/widget_boundaries.bin` (`GSWB v1`) |

### Android & Hardware Helpers (`tools/android/`)

| File | Status | Primary Caller / Evidence | Purpose (Inputs -> Outputs) |
| --- | --- | --- | --- |
| [`android/android_helpers.ps1`](android/android_helpers.ps1) | Manual / conditional | Dot-sourced by all sibling `.ps1` scripts in `tools/android/` | Shared PowerShell ADB helpers (`Invoke-AdbLines`, `Get-AdbDevicesByState`, `Wait-EmulatorReady`) |
| [`android/start_android_emulator.ps1`](android/start_android_emulator.ps1) | Manual / conditional | `.vscode/tasks.json` (`Android: Start all`), `START-EMULATOR.md` | Builds debug APK (`sideload`/`play`), starts `GeoAuto_API_35` if needed, installs, launches GeoSweep |
| [`android/start_android_auto.ps1`](android/start_android_auto.ps1) | Manual / conditional | `.vscode/tasks.json` (`Android Auto: Start all`), `START-EMULATOR.md`, `docs/performance.md` | Sets up/starts `GeoAuto_Play_API_35`, builds/installs debug APK, forwards `tcp:5277`, launches Desktop Head Unit (DHU) |
| [`android/verify_hardware_and_dhu.ps1`](android/verify_hardware_and_dhu.ps1) | Manual / conditional | Open hardware/DHU gates (`docs/manual-steps.md` `U-21`–`U-23`) | Optional endpoint probes, 16 KB check, deep links, 2.0x font scale (auto-restored), soak capture, opt-in API 36+ `RESTRICT_LOCAL_NETWORK` (auto-reset), DHU -> `verification-reports/<timestamp>/VERIFICATION_EVIDENCE.md` (gitignored) |

### Automation (`tools/automation/`)

| File | Status | Primary Caller / Evidence | Purpose (Inputs -> Outputs) |
| --- | --- | --- | --- |
| [`automation/run-ci-local.ps1`](automation/run-ci-local.ps1) | Manual / conditional | Local Windows pre-PR verification | Runs local CI validation checks (repo policy, site/web/docs hygiene, and Gradle/test gates) |

### Release & Signing (`tools/release/`)

| File | Status | Primary Caller / Evidence | Purpose (Inputs -> Outputs) |
| --- | --- | --- | --- |
| [`release/sign_ogc_catalog.py`](release/sign_ogc_catalog.py) | Manual / conditional | `CatalogSignatureVerifier.kt`, `docs/manual-steps.md`, `docs/components/catalog-and-ci.md`, `docs/guides/self-hosting-ogc.md`, `docs/operations/maintenance-runbook.md` | Offline Ed25519 keygen, schema-v2 validation, detached Base64 `.sig` sign/verify (`GEOSWEEP_CATALOG_PUBKEY_HEX`) |
| [`release/publish_github_release.ps1`](release/publish_github_release.ps1) | Manual / conditional | Local Windows fallback matching `.github/workflows/release.yml` | Builds/verifies signed APKs (+ optional internal `-IncludePlayBundle`), verifies tag vs. `versionName` and `assetlinks.json` certificate SHA-256, publishes/updates `sideload` APK + `SHA256SUMS.txt` via `gh` (`--verify-tag`) |

### Tests (`tools/tests/`)

| File | Status | Primary Caller / Evidence | Purpose (Inputs -> Outputs) |
| --- | --- | --- | --- |
| [`tests/test_16kb_alignment.py`](tests/test_16kb_alignment.py) | Active (CI) | Discovered by `run_checks.py`; `deploy-pages.yml` `paths:` (`tools/tests/test_*.py`) | Unit tests for `checks/verify_16kb_elf_alignment.py` (`relro_page_safe`) |
| [`tests/test_repo_policy.py`](tests/test_repo_policy.py) | Active (CI) | Discovered by `run_checks.py`; `deploy-pages.yml` `paths:` (`tools/tests/test_*.py`) | Mutation/negative unit tests for `checks/validate_repo_policy.py` |
| [`tests/test_tooling_properties.py`](tests/test_tooling_properties.py) | Active (CI) | Discovered by `run_checks.py`; `deploy-pages.yml` `paths:` (`tools/tests/test_*.py`) | Property-based tests for `checks/validate_site.py` and `checks/verify_16kb_elf_alignment.py` |
| [`tests/test_docs_hygiene.py`](tests/test_docs_hygiene.py) | Active (CI) | Discovered by `run_checks.py`; `deploy-pages.yml` `paths:` (`tools/tests/test_*.py`) | Unit tests for `checks/check_docs_hygiene.py` |
| [`tests/test_web_hygiene.py`](tests/test_web_hygiene.py) | Active (CI) | Discovered by `run_checks.py`; `deploy-pages.yml` `paths:` (`tools/tests/test_*.py`) | Unit tests for `checks/check_web_hygiene.py` |

---

## Quick Usage Reference

### Validation & Policy Checks
```powershell
python tools/run_checks.py
python tools/checks/check_live_headers.py https://geosweep.app/
python tools/checks/verify_16kb_elf_alignment.py app/build/outputs/apk/sideload/debug/app-sideload-debug.apk
python -m unittest discover -s tools/tests -p "test_*.py"
```

### Site, Press Kit, and Asset Builders
```powershell
python tools/builders/build_llms_corpus.py
python tools/builders/build_press_kit.py
python tools/builders/build_press_kit_manifest.py
python tools/builders/build_widget_boundaries.py --input-dir <boundary-inputs-dir> --output app/src/main/assets/widget_boundaries.bin
```

Required input filenames for `build_widget_boundaries.py` (public-domain datasets, not committed to the repo):
`coastline.geojson`, `lakes.geojson`, `admin0_lines.geojson`, `admin1_lines.geojson`, and `us_counties.json` (see script docstring for dataset names).

### Catalog Signing (Offline Keys Outside Repo)
```powershell
python tools/release/sign_ogc_catalog.py keygen --out-dir "$env:USERPROFILE\geosweep-offline-keys"
python tools/release/sign_ogc_catalog.py sign --input app\src\main\assets\default_ogc_catalog.json `
  --private-key "$env:USERPROFILE\geosweep-offline-keys\catalog_signing_private.pem" `
  --out-sig .\out\v1.json.sig --copy-catalog-to .\out\v1.json
python tools/release/sign_ogc_catalog.py verify --input .\out\v1.json --sig .\out\v1.json.sig `
  --public-key "$env:USERPROFILE\geosweep-offline-keys\catalog_signing_public.pem"
```

See [key handling notes](../library/03-android-engineering/tools/README.md); never commit private keys (`*.pem`, `offline-keys/`, `*.jks`, `*.keystore`, `keystore.properties`).

### Emulator, DHU, Hardware QA, and Local Release
```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools\android\start_android_emulator.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools\android\start_android_auto.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools\android\verify_hardware_and_dhu.ps1 -Run16KbCheck -CheckDeepLinks -CheckLocalNetworkRestriction
powershell -NoProfile -ExecutionPolicy Bypass -File tools\release\publish_github_release.ps1 -DryRun -IncludePlayBundle
```

## CI Workflow Path-Filter Notes

- `.github/workflows/deploy-pages.yml` triggers on `tools/run_checks.py`, `tools/builders/build_llms_corpus.py`, `tools/checks/check_contrast.py`, `tools/checks/validate_repo_policy.py`, `tools/checks/validate_site.py`, and `tools/tests/test_*.py`.
- `.github/workflows/android-ci.yml` skips full Android builds when only `tools/README.md`, `tools/checks/(validate_site|validate_repo_policy|check_contrast|check_live_headers).py`, `tools/builders/(build_llms_corpus|build_press_kit|build_press_kit_manifest).py`, or `tools/tests/test_repo_policy.py` changes.

## Related Tools Outside `tools/`

- **Brand/print asset generators:** Located alongside their asset suites under `library/01-brand-and-icons/`, `library/04-website-and-github-pages/`, `library/06-marketing-and-promo/`, and `library/08-print-content/`.
- **Catalog signing redirect & key hygiene:** [`library/03-android-engineering/tools/README.md`](../library/03-android-engineering/tools/README.md).
