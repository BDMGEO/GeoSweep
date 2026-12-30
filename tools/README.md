# Repository tooling (`tools/`)

Utility scripts, validators, asset builders, Windows emulator/DHU launchers, and
release helpers for **GeoSweep** (`app.geosweep`). Run Python scripts from the
repository root.

## Validation & policy checks

| Script | Purpose |
| --- | --- |
| `run_checks.py` | Runs `validate_site.py`, `validate_repo_policy.py`, `check_contrast.py`, and all `tools/test_*.py` unit tests in one process (invoked by CI in `.github/workflows/android-ci.yml` and `.github/workflows/deploy-pages.yml`). |
| `validate_site.py` | Validates required files, CSP/headers, zero inline executable `<script>` blocks, Cloudflare Web Analytics beacon count, canonical `https://geosweep.app/` URLs, `sitemap.xml`, `press-kit.zip`, banned terms, `library/` duplicate-config hygiene, and relative Markdown links across root docs, `docs/`, and `.agents/`. |
| `validate_repo_policy.py` | Validates public-doc editorial rules, `OGC API - Tiles` / `OGC API - EDR` spaced hyphens, `docs/QA_TEST_MATRIX.csv` parity, UTF-8 no-BOM `app/src/main/assets/default_ogc_catalog.json`, and backticked paths in agent docs. |
| `check_contrast.py` | Checks WCAG 2.x AA (`>= 4.5:1`) contrast ratios for Night HUD and Daylight tokens and same-rule pairs in `site/styles.css`. |
| `check_live_headers.py` | Verifies live HTTP security headers served by `https://geosweep.app/` (external network check; not run in offline CI). |
| `verify_16kb_elf_alignment.py` | Verifies 16 KB (`0x4000`) ELF64 `PT_LOAD` and `PT_GNU_RELRO` alignment and uncompressed APK offsets inside `.apk` / `.aab` artifacts. |

## Site, press-kit, and asset builders

| Script | Purpose |
| --- | --- |
| `build_llms_corpus.py` | Generates `site/docs/*.md` mirrors and `site/llms-full.txt` from `site/docs/*.html` and `site/*.html` inputs. CI checks for drift with `git diff --exit-code site/docs site/llms-full.txt`. |
| `build_press_kit.py` | Deterministically builds `site/press-kit.zip` from canonical brand assets under `site/`. |
| `build_press_kit_manifest.py` | Computes exact byte size and SHA-256 of `site/press-kit.zip` into `site/press-kit.json`. |
| `build_widget_boundaries.py` | Builds `app/src/main/assets/widget_boundaries.bin` (GSWB v1 compact vector boundary format) from public-domain Natural Earth and US Census data. |
| `sign_ogc_catalog.py` | Generates offline Ed25519 keypairs, validates BOM-free schema-v2 catalogs, and writes/verifies detached Base64 `.sig` files (see [key handling notes](../library/03-android-engineering/tools/README.md); never commit private keys). |

## Windows emulator, Android Auto & hardware helpers

| Script | Purpose |
| --- | --- |
| `android_helpers.ps1` | Shared PowerShell ADB helper functions loaded by the emulator and Android Auto launcher scripts. |
| `start_android_emulator.ps1` | Builds `app-sideload-debug.apk` (or `play`), starts `GeoAuto_API_35` if needed, installs, and launches GeoSweep (used by `.vscode/tasks.json`). |
| `start_android_auto.ps1` | Sets up/starts `GeoAuto_Play_API_35` if needed, builds and installs the debug APK, forwards `tcp:5277`, and launches Desktop Head Unit (DHU). |
| `verify_hardware_and_dhu.ps1` | Guided PowerShell runner for manual physical-device and Android Auto DHU verification checks. |

## Release tooling (`tools/release/`)

| File | Purpose |
| --- | --- |
| `release/publish_github_release.ps1` | Local PowerShell script matching `.github/workflows/release.yml`: builds, verifies, hashes, and publishes only the `sideload` APK + `SHA256SUMS.txt` to GitHub Releases (`-IncludePlayBundle` stages internal `play` artifacts separately without publishing). |
| `release/RELEASE_NOTES_v1.0.0-rc1.md` | Historical release notes draft for `v1.0.0-rc1`. |

## Tests & planning notes

| File | Purpose |
| --- | --- |
| `test_16kb_alignment.py` | Unit tests for `verify_16kb_elf_alignment.py` (`PT_GNU_RELRO` checks). |
| `test_repo_policy.py` | Mutation/negative unit tests verifying `validate_repo_policy.py` catches drift. |
| `test_tooling_properties.py` | Property-based unit tests for tooling helpers. |
| `ASTRO_MIGRATION_PLAN.md` | Future consolidation plan (deferred; `site/` currently ships as buildless static HTML). |

## Related tools outside `tools/`

- **Brand/print asset generators:** Located alongside their asset suites under `library/01-brand-and-icons/`, `library/04-website-and-github-pages/`, `library/06-marketing-and-promo/`, and `library/08-print-content/`.
