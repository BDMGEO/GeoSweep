# GeoSweep documentation

This folder is the maintained documentation home for the implemented Android
app.

## Current documentation

| Page | Purpose |
| --- | --- |
| [Implementation status](implementation-status.md) | Executive summary table, feature details, verified behavior, and known gaps |
| [Architecture](architecture.md) | Current app structure, shared state, data flow, and integration constraints |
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
| [Documentation maintenance](AGENTS.md) | Instructions for agents editing these pages |

## Documentation conventions

- Treat source code and tests as the authority for current behavior.
- Treat the implementation-status page as the authority for what has and has
  not been verified at runtime.
- Treat the findings register as assessment history and technical context, not
  as a current task list.
- Keep source code outside `docs/`; this folder contains maintained Markdown
  documentation. The app source tree is canonical for integrated features.
