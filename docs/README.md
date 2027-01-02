# GeoSweep documentation

Navigation index for GeoSweep (`app.geosweep`) documentation. Keep this page
limited to navigation and source-of-truth boundaries; put details in the owning
document linked below.

## Start here & source of truth

For v1.1.2, see the [release notes](../CHANGELOG.md), [APK verification steps](operations/release-signing-runbook.md), and [test evidence](implementation-status.md).

| Page | Audience | Role |
| --- | --- | --- |
| [Implementation status](implementation-status.md) | All | **Authoritative** runtime, build, and test verification state (and known gaps) |
| [Architecture](architecture.md) | Contributors, maintainers | **Authoritative** system structure, shared services, lifecycle, and constraints |
| [Development setup](development.md) | Contributors | Windows, Miniforge/Conda, JDK 17, Android SDK, build, and install workflow |
| [Emulator quickstart](../START-EMULATOR.md) | Contributors | Repo-root Windows quickstart for `GeoAuto_API_35`, DHU, and VS Code tasks |
| [Layer rendering performance](performance.md) | Maintainers, QA | `PerfTrace` instrumentation, proposed budgets, and hardware soak protocol |
| [Remaining manual steps](manual-steps.md) | Maintainers, release/QA | External, signing-key, hosting, and physical-hardware gates (`U-21`–`U-31`) |
| [QA test matrix](QA_TEST_MATRIX.csv) | QA, maintainers | 35-row phone, browser, widget, offline, and Android Auto matrix (`QA-01`–`QA-33`, incl. `QA-06b`, `QA-19a`/`QA-19b`) |

## Guides (users, operators, & self-hosters)

| Page | Purpose |
| --- | --- |
| [Android location and GNSS diagnostics](guides/gnss-and-location.md) | Get a fix, read the four dashboard views, troubleshoot drift, and share a redacted snapshot |
| [Self-hosting OGC endpoints](guides/self-hosting-ogc.md) | `WebMercatorQuad` `{z}/{y}/{x}`, `CRS84` `POINT(lon lat)`, `f=json`, HTTPS/LAN rules, Caddy/`pygeoapi`, and signed catalogs |
| [Android Auto Developer Mode & Unknown sources](guides/android-auto-developer-mode.md) | Phone setup, Unknown sources, Customize launcher, DHU launch, and troubleshooting |
| [Android developer verification & sideloading](guides/android-developer-verification-sideloading.md) | 2027 developer verification timeline, ADB/uncertified exemptions, and sideload distribution options |

## Component reference

| Page | Purpose |
| --- | --- |
| [Home-screen widget](components/home-screen-widget.md) | Jetpack Glance widget architecture, per-`appWidgetId` isolation, config activity, and validation notes |
| [Location, heading, and range rings](components/location-heading-range-rings.md) | Provider selection, GNSS scoring and integrity checks, sensor fusion, geodesic rings, and shared map overlays |
| [OGC utilities](components/ogc-utilities.md) | `AntimeridianRingSplitter`, `FairUseBackoffInterceptor`, `RotatingGeoJsonlLogger`, and network hardening |
| [Catalog and CI](components/catalog-and-ci.md) | API 33+ Ed25519 signed catalog presets, release signing config, and GitHub Actions workflows |
| [Browser app (`site/app/`)](components/browser-app.md) | v1.1.2 no-download browser app: capabilities, browser storage/permission limits, and Android platform boundary |
| [GitHub Pages website (`site/`)](components/github-pages-website.md) | Static site layout, CSP/token rules, local preview server steps, validation, and deployment |

## Operations runbooks

| Page | Purpose |
| --- | --- |
| [Maintenance runbook](operations/maintenance-runbook.md) | Quarterly endpoint/catalog, SDK/16 KB ABI, Vitals, web/legal, and rollback cadence |
| [Release signing runbook](operations/release-signing-runbook.md) | Upload keystore vs. Play App Signing, offline escrow, GitHub secrets, v2/v3 signing, and key reset |
| [Cost and scaling runbook](operations/cost-and-scaling-runbook.md) | v1.1 roadmap boundaries and Tier 0/1/2 hosting cost thresholds |

## QA & media checklists

| Page | Purpose |
| --- | --- |
| [Screenshot sanitization checklist](checklists/screenshot-sanitization-checklist.md) | EXIF/GPS stripping, PII/token/LAN-IP scrub, clean status bar, and PNG/WebP rules |
| [Accessibility (A11y) checklist](checklists/a11y-checklist.md) | Keyboard nav, TalkBack/NVDA/VoiceOver, 2.0x/400% zoom, contrast, motion, and touch targets |
| [Live QA checklist](checklists/live-qa-checklist.md) | Post-deploy `https://geosweep.app/` HTTPS, headers, canonical/OG, discovery files, SW, and mobile checks |
| [Media & asset pipeline](checklists/media-pipeline.md) | PNG/WebP sizing, EXIF removal, SVG cleanup (`check_icons.mjs`), and press-kit rebuild flow |

## Optional / deferred Google Play track

The current public Android distribution is sideload-only via signed GitHub
Releases. The docs below are retained for reference if a future `play` flavor
submission is pursued; they are deferred and are not active v1.1.2 release
requirements.

| Page | Purpose |
| --- | --- |
| [Launch and release readiness](play-track/launch-and-release-readiness.md) | Play Store compliance baseline, ASO store metadata, and blocking release gates |
| [Play Console declarations pack](play-track/play-console-declarations-pack.md) | Data Safety table, location/FGS justifications, Android Auto opt-in, and IARC/Trader checklists |
| [Closed beta tracker](play-track/closed-beta-tracker.md) | 14-day / 12-tester Google Play Closed Beta rollout plan and tracker |
| [Tester feedback log](play-track/tester-feedback-log.md) | Structured closed-beta defect and UX feedback ledger |
| [Play Production Access submission](play-track/play-production-access-submission.md) | Draft Play Console Production Access questionnaire |

## Historical assessment & review context

These files preserve point-in-time engineering assessments and review records.
They are **not** active task lists or proof of current runtime behavior.

| Page | Purpose |
| --- | --- |
| [Engineering findings](findings.md) | Ten-phase assessment and consolidated 44-finding historical register |
| [Blockers pack review](components/blockers-pack-review.md) | Per-file verdicts from the retired Git Integration & Architecture Suite |
| [Site update checklist](SITE_UPDATE_CHECKLIST.md) | Historical 52-item website modernization checklist snapshot |

## Supporting repository areas

| Area | Purpose |
| --- | --- |
| [`core/`](../core/) | Pure Kotlin/JVM domain, OGC, temporal, and networking logic (`:core` Gradle module) |
| [`app/`](../app/) | Android app, Compose UI, Jetpack Glance widget, Android Auto service, assets, and flavors (`:app` Gradle module) |
| [`tools/`](../tools/README.md) | CI validators, press-kit/LLM corpus builders, Windows emulator/DHU launchers, release scripts, and Python tests |
| [`site/`](../site/) | Publishable static website deployed to `https://geosweep.app/` (see [github-pages-website.md](components/github-pages-website.md)) |
| [`library/`](../library/) | Brand suites, print assets, and historical proposals |

## Repository root & agent governance

- **Root & `.github/` community/legal files:** [README.md](../README.md) &bull; [CONTRIBUTING.md](../CONTRIBUTING.md) &bull; [CODE_OF_CONDUCT.md](../.github/CODE_OF_CONDUCT.md) &bull; [SUPPORT.md](../.github/SUPPORT.md) &bull; [PRIVACY.md](../PRIVACY.md) &bull; [SECURITY.md](../SECURITY.md) &bull; [ACCESSIBILITY.md](../.github/ACCESSIBILITY.md) &bull; [THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md) &bull; [LICENSE](../LICENSE) &bull; [NOTICE](../NOTICE) &bull; [CITATION.cff](../CITATION.cff)
- **Agent rules & maintenance skill:** [docs/AGENTS.md](AGENTS.md) &bull; [root AGENTS.md](../AGENTS.md) &bull; [`.agents/skills/geosweep-docs-maintenance/SKILL.md`](../.agents/skills/geosweep-docs-maintenance/SKILL.md)

## Ownership & review cadence

- Source code, tests, and Gradle/manifest config are authoritative for implemented behavior; [implementation-status.md](implementation-status.md) owns runtime verification state.
- Update the owning page in the same change as code/config updates; `.github/workflows/android-ci.yml` runs `python3 tools/run_checks.py` on PRs and pushes to `main`.
- Use the quarterly cadence in [operations/maintenance-runbook.md](operations/maintenance-runbook.md) (and invoke `geosweep-docs-maintenance` manually when auditing docs) to catch drift; no automated doc-rewrite schedule is configured.
- Keep `docs/` limited to maintained Markdown plus `QA_TEST_MATRIX.csv` (no source code, ZIPs, logs, build outputs, or `archive/`).
