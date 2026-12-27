# GeoSweep documentation

This folder is the maintained documentation home for the implemented Android
app.

## Current documentation

| Page | Purpose |
| --- | --- |
| [Implementation status](implementation-status.md) | Executive summary table, feature details, verified behavior, and known gaps |
| [Architecture](architecture.md) | Current app structure, shared state, data flow, and integration constraints |
| [Layer rendering performance](performance.md) | `PerfTrace` instrumentation, proposed budgets, software-GL baseline caveat, and hardware soak protocol |
| [Development setup](development.md) | Windows/Conda setup, build, install, and smoke-test workflow |
| [Remaining manual steps](manual-steps.md) | Post-handoff steps requiring GitHub secrets, signing keys, or physical/Play-enabled devices |
| [Engineering findings](findings.md) | Consolidated findings and technical remediation context |
| [Home-screen widget](components/home-screen-widget.md) | Current Glance widget design and validation notes |
| [Location, heading, and range rings](components/location-heading-range-rings.md) | Sensor fusion and shared map overlays |
| [OGC utilities](components/ogc-utilities.md) | Wired `AntimeridianRingSplitter`, `FairUseBackoffInterceptor`, and opt-in `RotatingGeoJsonlLogger` |
| [Catalog and CI](components/catalog-and-ci.md) | Wired API 33+ Ed25519 catalog presets, release signing, and GitHub Actions CI/release workflows |
| [Blockers pack review](components/blockers-pack-review.md) | Per-file verdicts for the integrated Git Integration suite; runtime-verified safe-mode guard and release host allowlist |
| [GitHub Pages website](components/github-pages-website.md) | Static `site/` bundle, design tokens, `tools/validate_site.py`, Pages workflow, and custom-domain cutover |
| [Launch and release readiness](launch-and-release-readiness.md) | Reconciled Play Store compliance, ASO copy, QA/demo evidence gates, localization, and press-kit assets |
| [Release signing runbook](RELEASE_SIGNING_RUNBOOK.md) | Upload keystore vs Play App Signing, offline escrow, GitHub secrets, v2/v3 signing, and key reset |
| [Play Console declarations pack](PLAY_CONSOLE_DECLARATIONS_PACK.md) | Data Safety table, `ACCESS_FINE_LOCATION` and `FOREGROUND_SERVICE_LOCATION` declarations, IARC/Trader checklists |
| [QA test matrix](QA_TEST_MATRIX.csv) | 30-row phone, widget, offline, and Android Auto physical hardware test matrix (`QA-01`–`QA-28`, incl. `QA-06b`, `QA-19a`/`QA-19b`) |
| [Self-hosting OGC guide](SELF_HOSTING_OGC.md) | `WebMercatorQuad` `{z}/{y}/{x}`, `CRS84` `POINT(lon lat)`, `f=json`, HTTPS/LAN rules, and signed catalog notes |
| [Maintenance runbook](MAINTENANCE_RUNBOOK.md) | Quarterly endpoint/catalog, SDK/16 KB ABI, Play Vitals, and web/legal validation cadence |
| [Cost and scaling runbook](cost-and-scaling-runbook.md) | v1.1 roadmap boundaries and Tier 0/1/2 infrastructure cost thresholds |
| [Closed beta tracker](CLOSED_BETA_TRACKER.md) | 14-day / 12-tester Google Play Closed Beta rollout plan and tracker |
| [Tester feedback log](TESTER_FEEDBACK_LOG.md) | Structured closed-beta defect and UX feedback ledger |
| [Play Production Access submission](PLAY_PRODUCTION_ACCESS_SUBMISSION.md) | Archived/optional Play Console Production Access questionnaire (Play track inactive for v1.0) |
| [Site update checklist](SITE_UPDATE_CHECKLIST.md) | Historical 52-item website modernization checklist snapshot |
| [Android developer verification & sideloading guide](android_developer_verification_sideloading_guide.md) | Sideloading, APK verification, and developer verification reference |
| [Android Auto Developer Mode & Unknown sources](android-auto-developer-mode.md) | Phone setup, Unknown sources, Customize launcher, DHU, and troubleshooting steps |
| [Documentation maintenance](AGENTS.md) | Instructions for agents editing these pages |

## Documentation conventions

- Treat source code and tests as the authority for current behavior.
- Treat the implementation-status page as the authority for what has and has
  not been verified at runtime.
- Treat the findings register as assessment history and technical context, not
  as a current task list.
- Keep source code outside `docs/`; this folder contains maintained Markdown
  documentation. The app source tree is canonical for integrated features.
