# Documentation agent instructions

Applies to every page under `docs/`. Machine-checkable rules (banned/stale terms, `OGC API - Tiles` / `OGC API - EDR` spaced hyphens, `QA_TEST_MATRIX.csv` parity, broken links) are enforced by `tools/checks/validate_repo_policy.py` and `tools/checks/validate_site.py`.

## Source of Truth & Layout

- [README.md](README.md) is navigation only; [implementation-status.md](implementation-status.md) owns runtime/verification state; [architecture.md](architecture.md) owns system structure; [findings.md](findings.md) is historical assessment context (not an active task list).
- Subdirectories group maintained pages by role: `components/` (subsystem reference), `guides/` (user/operator how-to & reference), `operations/` (maintainer runbooks), and `play-track/` (optional/deferred Google Play drafts). Use `kebab-case.md` for new docs outside pinned/root community files.
- Inspect source and tests before documenting behavior. Documentation alone is not proof a feature works.
- For the repeatable docs audit, move, and validation workflow, use [`.agents/skills/geosweep-docs-maintenance/SKILL.md`](../.agents/skills/geosweep-docs-maintenance/SKILL.md).

## Editorial & Honesty Rules

- Update the owning current page in the same change as behavior changes. Link canonically instead of duplicating notes across pages.
- Separate **implemented**, **build/test verified**, and **runtime verified** claims; never claim Android Auto, launcher, offline download, or credential runtime validation without an actual host/device test.
- Keep `docs/` limited to maintained Markdown plus `docs/QA_TEST_MATRIX.csv` (no source code, ZIPs, logs, build outputs, or `archive/`). Keep agent guardrail modules in `.agents/`.
- For voice, v1.0 scope boundaries, and anti-fabrication details, see [`.agents/01_TONE_LANGUAGE_AND_EDITORIAL.md`](../.agents/01_TONE_LANGUAGE_AND_EDITORIAL.md), [`.agents/03_PRODUCT_SCOPE_AND_SIDELOAD_TRUTH.md`](../.agents/03_PRODUCT_SCOPE_AND_SIDELOAD_TRUTH.md), and [`.agents/06_QA_EVIDENCE_AND_ANTI_FABRICATION.md`](../.agents/06_QA_EVIDENCE_AND_ANTI_FABRICATION.md).
