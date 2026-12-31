Engineering Delivery

# CI/CD & Release Pipeline

How repository automation validates source, builds Android artifacts, measures test coverage, and deploys the public site. Workflow outcomes apply only to their recorded commit.

## Continuous Integration

`android-ci.yml` runs on pushes and pull requests targeting `main`, and on manual dispatch. Its path filter skips Android builds for site/docs/policy-only changes, and fails open when the base diff cannot be determined. The documentation job runs `tools/run_checks.py`, rebuilds Markdown mirrors and `llms-full.txt`, and checks for a clean generated diff.

When Android is selected, CI runs core and both flavor unit tests, merges JaCoCo coverage, enforces the configured threshold and regression guard, and uploads reports and badge artifacts for seven days. A successful main-branch job publishes the generated badge to `badges`.

## Site Deployment

`deploy-pages.yml` validates site content, contrast, and generated corpus before deploying `site/` to GitHub Pages. A successful run reports deployment completion for that commit; it does not certify third-party service availability.

## Release & Specialist Workflows

The manually dispatched release workflow runs unit tests, release lint, builds the Play bundle and release APKs, and assembles the sideload APK. Separate manual workflows cover instrumentation, nightly, performance, and visual checks; CodeQL analyzes code. Runtime evidence must come from the relevant run and environment.

Implemented describes code in a commit. Build/test verified describes a named passed run. Runtime verified requires recorded device, head-unit, or live-service exercise. These labels are not interchangeable. v1.0.1 remains the current public app; v1.1.0 is unreleased.

See [Coverage & Testing](./coverage-and-testing.html), [Install & Releases](../beta.html), and [Changelog & Roadmap](../changelog.html).
