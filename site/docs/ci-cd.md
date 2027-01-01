Engineering Delivery

# CI/CD & Release Pipeline

How repository automation validates source, builds Android artifacts, measures test coverage, and deploys the public site. Workflow outcomes apply only to their recorded commit.

## Continuous Integration

`android-ci.yml` runs on pushes and pull requests targeting `main`, and on manual dispatch. Its path filter skips Android builds for site/docs/policy-only changes, and fails open when the base diff cannot be determined. The documentation job runs Python formatting/contract checks, `tools/run_checks.py`, rebuilds Markdown mirrors and `llms-full.txt`, and checks for a clean generated diff.

When Android is selected, CI runs core and both flavor unit tests, merges JaCoCo coverage (including Robolectric-loaded classes), enforces the configured 80% floor and one-percentage-point regression guard, and uploads reports and badge artifacts for seven days. The lint and release job verifies `dependencyGuard` and `runtimeIntegrity`, runs full `lintPlayRelease` and `lintSideloadRelease` with SARIF upload, builds debug and unsigned release artifacts, and checks 16 KB ELF alignment and the 64 MiB APK budget. A successful main-branch job publishes the generated badge to `badges`.

## Site Deployment

`deploy-pages.yml` validates site content, contrast, and generated corpus before deploying `site/` to GitHub Pages. A successful run reports deployment completion for that commit; it does not certify third-party service availability.

## Release & Specialist Workflows

The release workflow triggers on `v*.*.*` tags and manual dispatch; it verifies that the tag matches `versionName`, checks `runtimeIntegrity`, runs core and both flavor unit tests, full `lintPlayRelease` and `lintSideloadRelease`, builds the Play bundle and signed release APKs, and verifies APK metadata, signatures, and 16 KB ELF alignment. Separate manual workflows cover instrumentation, nightly, performance, and visual checks; CodeQL analyzes code. Runtime evidence must come from the relevant run and environment.

Implemented describes code in a commit. Build/test verified describes a named passed run. Runtime verified requires recorded device, head-unit, or live-service exercise. These labels are not interchangeable. v1.1.0 was published and then superseded by v1.1.1. The signed v1.1.1 APK is the current public Android release; the browser app is live at [geosweep.app/app/](../app/). GitHub marks v1.1.1 immutable: its tag and assets are locked, while release title/body metadata can still be edited. Verify release APKs with the published checksum and `apksigner` certificate digest.

See [Coverage & Testing](./coverage-and-testing.html), [Install & Releases](../beta.html), and [Changelog & Roadmap](../changelog.html).
