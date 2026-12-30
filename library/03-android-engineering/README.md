# Android engineering library

This folder contains Android implementation references, resources, design tokens, release/QA material, and reconciled planning documents. It is not a second Android source tree; integrated Kotlin implementation lives in the app module.

| Content | Purpose |
| --- | --- |
| [`APP_AND_BRAND_INTEGRATION_REVIEW.md`](APP_AND_BRAND_INTEGRATION_REVIEW.md) | Source-checked findings and crosswalk for the Audit Remediation and Differentiators package, including brand integration status. |
| [`MASTER_MERGE_AND_LAUNCH_BRIDGE.md`](MASTER_MERGE_AND_LAUNCH_BRIDGE.md) | Reconciled implementation sequence and current paths; proposals require validation against app source and status. |
| [`design-tokens/`](design-tokens/) | GeoSweep Compose and car color token examples. |
| [`android-res/`](android-res/) | Android icon/action resources, including the six-band Supercell v2 launcher foreground; `proposals/` contains unintegrated copy references. |
| [`examples/`](examples/) | Sanitized schema examples, not working server presets. |
| [`visual-assets/`](visual-assets/) | Selected audit package diagrams with source and evidence caveats. |
| [`QA_TEST_MATRIX.csv`](QA_TEST_MATRIX.csv) | Historical proposed QA coverage; canonical matrix lives at [`docs/QA_TEST_MATRIX.csv`](../../docs/QA_TEST_MATRIX.csv) and current results belong in [`docs/implementation-status.md`](../../docs/implementation-status.md). |
| [`android-ci.yml`](android-ci.yml) | Historical CI proposal; active workflow lives at [`.github/workflows/android-ci.yml`](../../.github/workflows/android-ci.yml). Canonical [`proguard-rules.pro`](../../app/proguard-rules.pro) and [`default_ogc_catalog.json`](../../app/src/main/assets/default_ogc_catalog.json) live in `app/` (duplicates removed from `library/`). |
| [`tools/`](tools/README.md) | Redirect note: `sign_ogc_catalog.py` moved to [`tools/release/sign_ogc_catalog.py`](../../tools/release/sign_ogc_catalog.py). |

For current app behavior and verification, use the root [`docs/README.md`](../../docs/README.md) index.

