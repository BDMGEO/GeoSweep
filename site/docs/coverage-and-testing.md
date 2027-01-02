Test Strategy

# Coverage & Testing

A guide to site checks, Android unit tests, JaCoCo coverage, release builds, and the boundary between automated checks and runtime evidence.

## Site & Repository Gates

`python tools/run_checks.py` runs the Python validation suite. Site checks include `validate_site.py` and `check_contrast.py`; they cover links, metadata, headers/CSP, static script rules, and CSS contrast. They do not check live production behavior or upstream uptime. The corpus builder regenerates Markdown mirrors and `site/llms-full.txt`; CI requires no resulting diff. Browser app checks include `node --test tools/tests/webapp/*.test.mjs`, Playwright configuration and `tests/e2e/`, plus HTML validation, Biome, Lighthouse, Markdown lint, and typo configuration in `.htmlvalidate.json`, `biome.json`, `.lighthouserc.json`, `.markdownlint-cli2.jsonc`, and `.typos.toml`.

## JaCoCo Coverage

Android CI runs `:core:test`, `:app:testPlayDebugUnitTest`, `:app:testSideloadDebugUnitTest`, and `:jacocoMergedReport` (merging `:core:jacocoTestReport`, `:app:jacocoPlayDebugReport`, and `:app:jacocoSideloadDebugReport` so Robolectric-loaded classes are counted). It generates coverage JSON and SVG, requires at least 80% combined line coverage, and limits a decline to one percentage point below the previous badge value when available. Coverage is a repository gate, not proof that every behavior is covered. CI uploads test and coverage reports for seven days, and publishes the badge from successful main runs.

This page does not state a current percentage. The badge is generated data and can change with each run.

## v1.1.2 Regression Checks

The Android tests check that WorkManager job IDs stay below the offline download range, that widget settings remain separate, and that the HUD displays localized counts. Both Android release lint reports returned zero findings after remediation of 106 alerts.

For browser changes, review the mobile catalog layout, keyboard navigation, and screenshots. Confirm location permission, offline storage, and live map requests separately on each supported browser.

## Build & Runtime Boundaries

Release checks include both flavor unit tests, release lint, bundle and APK builds, and sideload APK assembly. Static builds do not demonstrate installation, GNSS, vehicle projection, or live service behavior. Runtime work requires matching devices, head-unit hosts, credentials, and live endpoints; consult the QA matrix and record the environment and result.

At v1.1.1 (commit `348f8af`), CI reports 88.99% merged line coverage (23,404 / 26,299 lines) and 76.03% branch coverage. Native location/GNSS diagnostics, NOAA-only default Identify routing, basemap recovery changes, and PMTiles are included in the published release. Physical-device, head-unit, and cross-browser runtime evidence remains pending. See [CI/CD & Release Pipeline](./ci-cd.html) and the [capability matrix](../features.html#capability-matrix).

## Android location and GNSS testing

The [four-view dashboard](./diagnostics-and-recovery.html#gnss) has automated checks for calculated readings and layouts. On an API 36 emulator, accessibility tests passed with simulated readings at 1.5× and 2× font scale, including a run with TalkBack enabled. The tests inspect accessibility labels and controls. Spoken feedback still needs a listening check.

Physical receiver accuracy, loss and recovery in tunnels, behavior on devices without Play services, and battery impact remain open in [QA-31](https://github.com/BDMGEO/GeoSweep/blob/develop/docs/manual-steps.md#qa-31-location-and-gnss).
