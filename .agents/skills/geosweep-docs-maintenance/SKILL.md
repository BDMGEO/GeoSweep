---
name: geosweep-docs-maintenance
description: Maintain and audit GeoSweep repository documentation under the root directory and docs/ while preserving source-of-truth boundaries, PolyForm Noncommercial 1.0.0 licensing terms, sideload-only v1.0 scope, and anti-fabrication rules. Use when adding, moving, renaming, consolidating, or auditing Markdown docs, QA matrix references, or agent documentation instructions in GeoSweep.
---

# GeoSweep Documentation Maintenance

Keep GeoSweep's root Markdown files and `docs/` hierarchy accurate, non-duplicated, and aligned with checked-in code and evidence. Do not duplicate prose guardrails from root `AGENTS.md`, `docs/AGENTS.md`, or `.agents/01..06_*.md`—consult and link them directly.

## Workflow

1. **Check rules and git state first.**
   - Read root `AGENTS.md`, `docs/AGENTS.md`, and the relevant specialist module(s):
     - Editorial voice & license framing: `.agents/01_TONE_LANGUAGE_AND_EDITORIAL.md`
     - v1.0 scope & sideload-only track: `.agents/03_PRODUCT_SCOPE_AND_SIDELOAD_TRUTH.md`
     - Evidence & anti-fabrication: `.agents/06_QA_EVIDENCE_AND_ANTI_FABRICATION.md`
   - Run `git status` and preserve any existing user changes.

2. **Find the canonical document before editing.**
   - **Navigation only:** `docs/README.md` (index by audience/purpose; never duplicate deep technical details here).
   - **Runtime & verification truth:** `docs/implementation-status.md`.
   - **System structure & shared services:** `docs/architecture.md`.
   - **Historical assessments (not active task lists):** `docs/findings.md`, `docs/SITE_UPDATE_CHECKLIST.md`, `docs/components/blockers-pack-review.md`.
   - **Contributor setup & tooling:** `docs/development.md`, `START-EMULATOR.md` (repo root).
   - **Subsystem deep dives:** `docs/components/*.md` (including `github-pages-website.md` for `site/` and local web preview).
   - **User/operator how-to & reference guides:** `docs/guides/*.md`.
   - **Maintainer runbooks:** `docs/operations/*.md`.
   - **Optional/deferred Google Play track packs:** `docs/play-track/*.md` (keep clearly separated from active sideload-only v1.0 distribution; do not create `docs/archive/`).
   - **Performance & manual/hardware gates:** `docs/performance.md`, `docs/manual-steps.md`, `docs/QA_TEST_MATRIX.csv`.
   - **Root community/legal files:** `README.md`, `CONTRIBUTING.md`, `PRIVACY.md`, `SECURITY.md`, `THIRD_PARTY_NOTICES.md`, `LICENSE`, `NOTICE`, `CITATION.cff`.

3. **Verify claims against code, tests, config, and evidence.**
   - Check `app/build.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`, `app/src/main/AndroidManifest.xml`, `site/_headers`, and relevant `:core`/`:app` source and tests before stating versions, SDK levels, permissions, size caps, or feature behavior.
   - Distinguish **implemented**, **build/test verified**, and **runtime verified**. Never infer runtime verification from code, unit tests, or older prose.
   - Never fabricate SHA-256 fingerprints, logs, `apksigner`/`readelf` outputs, screenshots, or hardware test results. Mark external/hardware gaps `[!] Blocked on External Asset`.

4. **Update canonically and preserve boundaries.**
   - Update the owning document in the same change as behavior or configuration changes. Replace duplicated facts with links to the canonical page.
   - Preserve GeoSweep's non-negotiables: brand **GeoSweep**, package `app.geosweep`, **PolyForm Noncommercial 1.0.0** described as **"open-standards, source-available"** (never `"open source"`), no v1.1+ features presented as shipping v1.0, and sideload-only v1.0 defaults unless the owner changes the track.
   - Do not delete uncertain content or rewrite historical snapshots as current fact; label historical or draft-baseline context explicitly.
   - Keep `docs/` restricted to maintained Markdown plus `docs/QA_TEST_MATRIX.csv` (no logs, source code, ZIPs, build outputs, or `archive/`). Use `kebab-case.md` for new docs outside pinned/root community files.

5. **After any move, rename, or consolidation.**
   - Use `git mv` when moving tracked files.
   - Update internal links, anchors, `docs/README.md`, `README.md`, `AGENTS.md`, `docs/AGENTS.md`, `.github/`, `tools/`, and `.vscode/` references.
   - Search the whole repo (excluding generated `site/llms-full.txt` and historical registers as appropriate) for the old filename and check whether `site/` or external URLs reference it. Disclose any unverified external-link risks.
   - Preserve executable examples and platform-specific (Windows/PowerShell/Conda) commands verbatim unless source reality changed.

6. **Run applicable validation gates.**
   - Always run for docs or agent-doc changes:
     ```powershell
     python tools/checks/validate_repo_policy.py
     python tools/checks/validate_site.py
     ```
   - When touching `site/`, `tools/`, or `.github/workflows/deploy-pages.yml`, also run:
     ```powershell
     python tools/checks/check_contrast.py
     python -m unittest discover -s tools -p "test_*.py"
     ```
     (Or run `python tools/run_checks.py` for all four in one command. Run `python tools/builders/build_llms_corpus.py` if you edited `site/docs/*.html` or `site/*.html` corpus inputs.)
   - Stop and ask the owner after **two failed verification attempts**.

7. **Review the diff and report honestly.**
   - Inspect `git status` and `git diff --stat` / targeted diffs for unintended edits, broken anchors, or leaked secrets.
   - Report: documents edited/moved/consolidated, exact commands run and pass/fail summaries, any uncertain claims left as-is, external/hardware blockers, and external-link risks.

## Practical Review Cadence (No Auto-Schedule Assumed)

Creating this skill does not schedule or automatically trigger maintenance. Maintain docs through existing repo touchpoints:
- **Per PR / feature change:** Update the owning doc and run `validate_repo_policy.py` + `validate_site.py` (enforced on PRs by `.github/workflows/android-ci.yml`).
- **Per release or upstream feed change:** Re-check `docs/operations/maintenance-runbook.md`, `docs/implementation-status.md`, and root version references against `app/build.gradle.kts`.
- **Quarterly / owner-initiated audit:** Invoke this skill explicitly when auditing drift across `docs/`, root Markdown, and `docs/play-track/` drafts.
