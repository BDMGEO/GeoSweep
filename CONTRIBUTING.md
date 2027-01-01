# Contributing to GeoSweep

Thank you for your interest in **GeoSweep** (`app.geosweep`), an open-standards, source-available weather radar, satellite cloud, and `OGC API - Tiles` / `OGC API - EDR` viewer for Android, Jetpack Glance widgets, Android Auto, and the no-download [browser web app](https://geosweep.app/app/).

## Maintenance Scope

GeoSweep v1.1.2 is in maintenance mode. New feature proposals are paused; contributions are limited to security fixes, upstream feed corrections, documentation, and required platform-registration updates. See the [maintenance runbook](docs/operations/maintenance-runbook.md#6-v112-maintenance-mode) for scope and verification boundaries.

## How to Contribute

Community participation is warmly welcomed across the following areas:

- **Bug Reports:** Use the structured [Bug Report form](.github/ISSUE_TEMPLATE/bug-report.yml) and run diagnostics through the 100%-local scrubber at [https://geosweep.app/support.html](https://geosweep.app/support.html) before posting.
- **Public OGC Catalog Presets:** Propose compliant, public `OGC API - Tiles` or `OGC API - EDR` endpoints using the [OGC Preset Request form](.github/ISSUE_TEMPLATE/ogc-preset-request.yml). Presets must use HTTPS, follow `{z}/{y}/{x}` (`WebMercatorQuad`) or `CRS84` `POINT(lon lat)` ordering, and include provider attribution, data license terms, and fair-use limits.
- **Documentation Corrections:** Report discrepancies or broken examples using the [Documentation Issue form](.github/ISSUE_TEMPLATE/docs-issue.yml).
- **Android Auto Head-Unit Compatibility & Q&A:** Share compatibility observations and self-hosting notes in [GitHub Discussions](https://github.com/BDMGEO/GeoSweep/discussions).

## External Source-Code Pull Requests & Licensing Terms

GeoSweep's source code is distributed under the **[PolyForm Noncommercial License 1.0.0](./LICENSE)** (`open-standards, source-available`). Commercial licensing, fleet deployments, and enterprise OGC relay rights are offered separately through `support@geosweep.app`.

Because accepting unsolicited external source-code Pull Requests without inbound licensing terms would prevent code from being maintained under both noncommercial and commercial licenses:

- **Please open an issue or Discussion before writing a large code patch.**
- **External source-code Pull Requests require a written Contributor License Agreement (CLA) or explicit dual-licensing grant** before merging, confirming you own the rights to the contribution and grant the maintainer permission to distribute it under both PolyForm Noncommercial 1.0.0 and separate commercial licenses.

## Local Build Setup & Required Checks

See [docs/development.md](docs/development.md) for the Java 17 / Android SDK (`compileSdk = 37.2`, `targetSdk = 36`) toolchain setup. Before opening any approved code PR, verify:

```bash
./gradlew --no-daemon :app:testPlayDebugUnitTest :app:testSideloadDebugUnitTest :app:lintVitalPlayRelease :app:lintVitalSideloadRelease
python3 tools/checks/verify_16kb_elf_alignment.py <path-to-apk-or-aab>
python3 tools/run_checks.py
```

Key repository rules:
- Preserve `OGC API - Tiles` `{z}/{y}/{x}` template ordering and `OGC API - EDR` `CRS84` `POINT(lon lat)` coordinate ordering.
- Keep `app/src/main/assets/default_ogc_catalog.json` encoded as UTF-8 **without** a BOM.
- Never commit credentials, Bearer tokens, API keys, keystores (`*.jks`, `*.keystore`, `keystore.properties`), or signing keys (`*.pem`, `offline-keys/`).
- Keep `site/` and `docs/` documentation accurate and aligned with [docs/implementation-status.md](docs/implementation-status.md), following [docs/AGENTS.md](docs/AGENTS.md) and the index at [docs/README.md](docs/README.md).

## Forking and Brand Assets

You may fork and build GeoSweep for personal, educational, research, and other noncommercial purposes permitted by [PolyForm Noncommercial License 1.0.0](./LICENSE).

The **GeoSweep** name, Supercell v2 emblem, and brand visual assets are **All Rights Reserved**. If you publish or distribute a derivative noncommercial build, you must:

1. Change the Android `applicationId` (do not use `app.geosweep`).
2. Change the app display name (do not use `GeoSweep`).
3. Replace the Supercell v2 emblem, launcher icons, and GeoSweep brand assets.
4. Clearly mark your build as an unofficial derivative unaffiliated with `BDMGEO/GeoSweep`.
