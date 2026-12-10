# Documentation agent instructions

These instructions apply to every page under `docs/`.

## Start with the documentation map

- Use [README.md](README.md) as the index; keep it focused on navigation.
- Use [implementation-status.md](implementation-status.md) for current
  completion state, verification evidence, and known gaps.
- Use [architecture.md](architecture.md) for current system structure,
  shared-state behavior, and integration constraints.
- Use [development.md](development.md) for setup and build instructions.
- Use [findings.md](findings.md) for the consolidated engineering assessment
  and remediation rationale. Its historical finding titles are not an active
  task list or proof of current behavior.
- Use `components/` for focused implementation guides that are too detailed
  for the architecture overview.

Before documenting behavior, inspect the relevant source and tests.
Documentation alone is not proof that a feature works.

## Keep pages trustworthy

- Update the relevant current page in the same change as behavior or
  architecture changes. Update the implementation summary table when feature
  status or verification changes.
- Separate **implemented**, **build/test verified**, and **runtime verified**
  claims. Say exactly what was exercised and on which target; do not infer
  device/host behavior from compilation.
- Record known gaps and observed failures plainly. Do not describe a requested
  feature as implemented merely because it appears in a historical finding.
- Link to source files using relative Markdown links. Prefer one canonical
  explanation and link to it instead of duplicating detailed implementation
  notes across pages.
- Keep setup commands aligned with the Gradle files, wrapper, and checked-in
  VS Code tasks. Avoid machine-specific assumptions unless clearly labeled.
- Use concise headings, tables for compact status/comparison data, and
  descriptive filenames. Do not add a page for a short note that belongs in an
  existing guide.

## Keep the folder focused

- `docs/` contains maintained Markdown documentation only. Keep source code,
  ZIPs, logs, and build outputs outside this folder.
- Do not create an `archive/` directory or add completed prompts and obsolete
  integration instructions. Keep lasting implementation details in the
  architecture, status, or component guides.
- Keep original finding context in `findings.md`; put the current interpretation
  and verification on the page that owns the behavior, linking between them
  where useful.

## Validation

- For documentation-only edits, check changed Markdown links, headings, and
  consistency with the current docs index; a build is not required.
- When a documented implementation changes, run the smallest relevant test or
  build command and report its result in the current status page if the
  validation state changed.
- Do not claim Android Auto, launcher, offline download, or credential runtime
  validation without an actual host/device test.

## Brand, Editorial & Scope Guardrails

When writing or updating pages under `docs/`, also follow the repository-level rules in:
- [`.agents/01_TONE_LANGUAGE_AND_EDITORIAL.md`](../.agents/01_TONE_LANGUAGE_AND_EDITORIAL.md) — calm instrument-grade voice, Oxford commas, `OGC API - Tiles` / `OGC API - EDR`, PolyForm Noncommercial 1.0.0 (`open-standards, source-available`), and banned-word blocklist.
- [`.agents/03_PRODUCT_SCOPE_AND_SIDELOAD_TRUTH.md`](../.agents/03_PRODUCT_SCOPE_AND_SIDELOAD_TRUTH.md) — canonical v1.0 stack (`app.geosweep`, `targetSdk 36`, MapLibre `11.8.0`, Car App `1.7.0+`, `STALE >= 10 min`), GitHub Releases sideload track, and v1.1+ feature quarantine.
- [`.agents/06_QA_EVIDENCE_AND_ANTI_FABRICATION.md`](../.agents/06_QA_EVIDENCE_AND_ANTI_FABRICATION.md) — anti-fabrication and evidence discipline aligned with `implementation-status.md`.

*(Keep all agent guardrail modules inside `.agents/` at the repository root—do not move prompts, ZIPs, or agent specs into `docs/`.)*
