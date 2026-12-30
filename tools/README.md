# Repository Tooling Inventory (`tools/`)

Complete inventory of utility scripts, validators, asset builders, Windows
emulator/DHU/hardware helpers, release scripts, and Python tests for
**GeoSweep** (`app.geosweep`). Run Python commands from the repository root.

> **Scope note:** No Gradle files (`*.gradle.kts`) invoke scripts under `tools/`.
> Brand, social, and print asset generators live alongside their asset suites
> under `library/` (see [Related tools outside `tools/`](#related-tools-outside-tools)).

## Summary Inventory (20 tracked files)

Status legend:
- **Active (CI)** — executed or imported directly/indirectly in GitHub Actions workflows.
- **Manual / conditional** — run locally, on demand, during releases, or on physical hardware; not executed automatically in CI.

| File | Status | Primary Caller / Evidence | Inputs -> Outputs |
| --- | --- | --- | --- |
| `README.md` | Active (docs) | `docs/README.md`, `android-ci.yml` path filter | Inventory & usage reference for `tools/` |
| `run_checks.py` | Active (CI) | `.github/workflows/android-ci.yml`, `.github/workflows/deploy-pages.yml`, `CONTRIBUTING.md` | Runs `validate_site.py`, `validate_repo_policy.py`, `check_contrast.py`, and all `tools/test_*.py` |
| `validate_site.py` | Active (CI) | Imported by `run_checks.py` and `test_tooling_properties.py`; `deploy-pages.yml` `paths:` | `site/`, root/`docs/`/`.agents/` Markdown, `library/` -> exit code + validation summary (incl. `site/press-kit.json` hash/size parity vs. `site/press-kit.zip`) |
| `validate_repo_policy.py` | Active (CI) | Imported by `run_checks.py` and `test_repo_policy.py`; `deploy-pages.yml` `paths:` | Public docs, `docs/QA_TEST_MATRIX.csv`, `default_ogc_catalog.json`, agent docs -> exit code + policy summary |
| `check_contrast.py` | Active (CI) | Imported by `run_checks.py`; `deploy-pages.yml` `paths:` | `site/styles.css`, `site/print-media.css` -> WCAG 2.x AA (`>= 4.5:1`) report |
| `build_llms_corpus.py` | Active (CI) | Executed by `android-ci.yml` and `deploy-pages.yml` (`git diff --exit-code`) | `site/docs/*.html`, core `site/*.html` -> `site/docs/*.md`, `site/llms-full.txt` |
| `verify_16kb_elf_alignment.py` | Active (CI) | Executed by `android-ci.yml` and `release.yml`; imported by `test_16kb_alignment.py` and `test_tooling_properties.py`; called by `verify_hardware_and_dhu.ps1` and `release/publish_github_release.ps1` | `.apk` / `.aab` -> strict 16 KB (`0x4000`) ELF64 `PT_LOAD`, `PT_GNU_RELRO`, and APK `ZIP_STORED` offset verification |
| `test_16kb_alignment.py` | Active (CI) | Discovered by `run_checks.py`; `deploy-pages.yml` `paths:` (`tools/test_*.py`) | Unit tests for `verify_16kb_elf_alignment.relro_page_safe` |
| `test_repo_policy.py` | Active (CI) | Discovered by `run_checks.py`; `deploy-pages.yml` `paths:` (`tools/test_*.py`) | Mutation/negative unit tests for `validate_repo_policy.py` |
| `test_tooling_properties.py` | Active (CI) | Discovered by `run_checks.py`; `deploy-pages.yml` `paths:` (`tools/test_*.py`) | Property-based tests for `validate_site.py` and `verify_16kb_elf_alignment.py` |
| `check_live_headers.py` | Manual / conditional | Referenced by `validate_site.py` warning output | HTTP `HEAD` against `https://geosweep.app/` (or custom URL arg) -> security-header check (not run in offline CI) |
| `build_press_kit.py` | Manual / conditional | `docs/components/github-pages-website.md`, `library/04-website-and-github-pages/README.md` | Canonical brand assets from `library/` + `site/og-image-1200x630.png` -> copies 12 files to `site/assets/` and deterministically builds `site/press-kit.zip` (28 entries) |
| `build_press_kit_manifest.py` | Manual / conditional | `docs/SITE_UPDATE_CHECKLIST.md` (historical); parity enforced by `validate_site.py` | `site/press-kit.zip` (+ `app/build.gradle.kts` fallback version) -> `site/press-kit.json` (byte size, SHA-256, UTC timestamp) |
| `build_widget_boundaries.py` | Manual / conditional | Output consumed by `app/src/main/java/com/geoauto/app/map/WidgetBoundaryOverlayDrawer.kt` | External `--input-dir` (Natural Earth 1:50m + US Census 20m GeoJSON/JSON, not in repo) -> `app/src/main/assets/widget_boundaries.bin` (`GSWB v1`) |
| `sign_ogc_catalog.py` | Manual / conditional | `CatalogSignatureVerifier.kt`, `docs/manual-steps.md`, `docs/components/catalog-and-ci.md`, `docs/guides/self-hosting-ogc.md`, `docs/operations/maintenance-runbook.md` | Offline Ed25519 keygen, schema-v2 validation, detached Base64 `.sig` sign/verify (`GEOSWEEP_CATALOG_PUBKEY_HEX`) |
| `android_helpers.ps1` | Manual / conditional | Dot-sourced by `start_android_emulator.ps1`, `start_android_auto.ps1`, `verify_hardware_and_dhu.ps1` | Shared PowerShell ADB helpers (`Invoke-AdbLines`, `Get-AdbDevicesByState`, `Wait-EmulatorReady`) |
| `start_android_emulator.ps1` | Manual / conditional | `.vscode/tasks.json` (`Android: Start all`), `START-EMULATOR.md` | Builds debug APK (`sideload`/`play`), starts `GeoAuto_API_35` if needed, installs, launches GeoSweep |
| `start_android_auto.ps1` | Manual / conditional | `.vscode/tasks.json` (`Android Auto: Start all`), `START-EMULATOR.md`, `docs/performance.md` | Sets up/starts `GeoAuto_Play_API_35`, builds/installs debug APK, forwards `tcp:5277`, launches DHU |
| `verify_hardware_and_dhu.ps1` | Manual / conditional | Open hardware/DHU gates (`docs/manual-steps.md` `U-21`–`U-23`) | Optional endpoint probes, 16 KB check, deep links, 2.0x font scale, soak capture, API 36+ `RESTRICT_LOCAL_NETWORK` (opt-in, auto-reset), DHU -> `verification-reports/<timestamp>/VERIFICATION_EVIDENCE.md` (gitignored) |
| `release/publish_github_release.ps1` | Manual / conditional | Local Windows fallback matching `.github/workflows/release.yml` | Builds/verifies signed APKs (+ optional internal `-IncludePlayBundle`), checks `assetlinks.json` SHA-256 and tag vs. `versionName`, publishes/updates `sideload` APK + `SHA256SUMS.txt` via `gh` (`--verify-tag`) |

> **Generated runtime directory (gitignored):** `tools/__pycache__/` stores Python `.pyc` bytecode caches and is not tracked in Git.

## Quick Usage Reference

### Validation & Policy Checks
```powershell
python tools/run_checks.py
python tools/check_live_headers.py https://geosweep.app/
python tools/verify_16kb_elf_alignment.py app/build/outputs/apk/sideload/debug/app-sideload-debug.apk
```

### Site, Press Kit, and Asset Builders
```powershell
python tools/build_llms_corpus.py
python tools/build_press_kit.py
python tools/build_press_kit_manifest.py
python tools/build_widget_boundaries.py --input-dir <boundary-inputs-dir> --output app/src/main/assets/widget_boundaries.bin
```

Required input filenames for `build_widget_boundaries.py` (public-domain datasets, not committed to the repo):
`coastline.geojson`, `lakes.geojson`, `admin0_lines.geojson`, `admin1_lines.geojson`, and `us_counties.json` (see script docstring for dataset names).

### Catalog Signing (Offline Keys Outside Repo)
```powershell
python tools/sign_ogc_catalog.py keygen --out-dir "$env:USERPROFILE\geosweep-offline-keys"
python tools/sign_ogc_catalog.py sign --input app\src\main\assets\default_ogc_catalog.json `
  --private-key "$env:USERPROFILE\geosweep-offline-keys\catalog_signing_private.pem" `
  --out-sig .\out\v1.json.sig --copy-catalog-to .\out\v1.json
python tools/sign_ogc_catalog.py verify --input .\out\v1.json --sig .\out\v1.json.sig `
  --public-key "$env:USERPROFILE\geosweep-offline-keys\catalog_signing_public.pem"
```

See [key handling notes](../library/03-android-engineering/tools/README.md); never commit private keys (`*.pem`, `offline-keys/`, `*.jks`, `*.keystore`, `keystore.properties`).

### Emulator, DHU, Hardware QA, and Local Release
```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools\start_android_emulator.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools\start_android_auto.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools\verify_hardware_and_dhu.ps1 -Run16KbCheck -CheckDeepLinks -CheckLocalNetworkRestriction
powershell -NoProfile -ExecutionPolicy Bypass -File tools\release\publish_github_release.ps1 -DryRun -IncludePlayBundle
```

## CI Workflow Path-Filter Notes

- `.github/workflows/deploy-pages.yml` triggers on `tools/run_checks.py`, `tools/build_llms_corpus.py`, `tools/check_contrast.py`, `tools/validate_repo_policy.py`, `tools/validate_site.py`, and `tools/test_*.py`.
- `.github/workflows/android-ci.yml` skips full Android builds when only `tools/README.md` or web/docs-only Python tooling (`validate_site.py`, `validate_repo_policy.py`, `check_contrast.py`, `check_live_headers.py`, `build_llms_corpus.py`, `build_press_kit.py`, `build_press_kit_manifest.py`, `test_repo_policy.py`) changes.

## Related Tools Outside `tools/`

- **Brand/print asset generators:** Located alongside their asset suites under `library/01-brand-and-icons/`, `library/04-website-and-github-pages/`, `library/06-marketing-and-promo/`, and `library/08-print-content/`.
- **Catalog signing redirect & key hygiene:** [`library/03-android-engineering/tools/README.md`](../library/03-android-engineering/tools/README.md).
- **Cloudflare EDR Bridge Worker tests:** `workers/edr-bridge/edr-bridge-worker.test.mjs` (run in `android-ci.yml`).
