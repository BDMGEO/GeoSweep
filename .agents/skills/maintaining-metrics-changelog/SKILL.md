---
name: maintaining-metrics-changelog
description: >-
  Manages the official JSON-backed CHANGELOG.json (validated against JSON Schema Draft 2020-12),
  deterministically renders CHANGELOG.md, auto-routes solo work between direct CHANGELOG.json writes
  on main and lock-free changelog.d/ fragments in linked git worktrees or feature branches, compacts
  fragments, checks byte-for-byte Markdown drift, reconciles commit SHAs via Change-Id trailers after
  amend/rebase, suggests SemVer bumps, and cuts dated releases. Consumes commit-handoff.json from
  writing-metrics-commits and returns changelog-receipt.json. Triggers on: "update changelog",
  "render CHANGELOG.md", "check changelog drift", "compact fragments", "reconcile changelog",
  "cut release", "suggest next version", "backfill changelog". NOT for: inspecting staged diffs,
  running worktree benchmarks, drafting commit messages, or executing git commit
  (use writing-metrics-commits).
license: MIT
compatibility: Requires git and Python 3.10+ (standard library only; uses jsonschema automatically if installed).
metadata:
  author: solo-dev
  version: "2.0.0"
  architecture: json-backed-solo-cooperative
allowed-tools: Read Glob Grep Bash(git rev-parse:*) Bash(git branch:*) Bash(git log:*) Bash(git describe:*) Bash(python3 .agents/skills/maintaining-metrics-changelog/scripts/*:*)
---

# Maintaining the Official JSON-Backed Metrics Changelog

Maintain **`CHANGELOG.json`** as the sole canonical changelog source of truth and deterministically render **`CHANGELOG.md`** from it.

## Core Invariants

1. **Never edit `CHANGELOG.md` manually**: `CHANGELOG.md` is a pure derived build artifact. All writes pass through `scripts/changelog_manager.py`, which performs sidecar-locked atomic JSON updates and deterministic rendering.
2. **Zero-ceremony solo auto-routing**: Keep `--mode auto` as the default. On a primary checkout of `main`/`master`/`trunk`, update `CHANGELOG.json` and render `CHANGELOG.md` directly. Inside any linked Git worktree or feature branch, write a lock-free `changelog.d/YYYYMMDD-<change_id8>-<slug>.json` fragment so parallel solo agents never cause merge conflicts.
3. **Strict schema and evidence verification**: Every write must pass `scripts/changelog_validate.py --check-drift` (Draft 2020-12 rules, I-JSON duplicate-key/`NaN` checks, `pct_change` arithmetic verification, statistical `p < 0.05` / `contains` gates, calendar ISO dates, and byte-for-byte Markdown parity).
4. **Never tag or push implicitly**: Release compilation updates `CHANGELOG.json` and `CHANGELOG.md` only; provide `git tag` commands for explicit solo confirmation.

## Workflows

### A. Ingest a Handoff From `writing-metrics-commits` (Default Commit Sync)

1. Persist using `--mode auto` and emit a receipt back to Skill 1:

   ```bash
   python3 .agents/skills/maintaining-metrics-changelog/scripts/changelog_manager.py \
     --from-handoff .perf-evidence/handoff/commit-handoff.json \
     --mode auto \
     --write \
     --emit-receipt .perf-evidence/handoff/changelog-receipt.json
   ```

2. Validate the resulting state (scoping evidence verification via `--receipt` so older unreleased commits on `main` are preserved cleanly while the active commit's digest is strictly verified):

   ```bash
   python3 .agents/skills/maintaining-metrics-changelog/scripts/changelog_validate.py \
     --json-path CHANGELOG.json \
     --md-path CHANGELOG.md \
     --fragments-dir changelog.d \
     --evidence .perf-evidence/latest.json \
     --receipt .perf-evidence/handoff/changelog-receipt.json \
     --check-drift
   ```

   Omit `--evidence` if the handoff had `perf_evidence_sha256: null`.

3. Return `changelog_sync_ref` and `ready_to_stage_paths` from `.perf-evidence/handoff/changelog-receipt.json` so Skill 1 finishes the atomic commit.

### B. Compact Worktree Fragments After Merging to `main`

1. After merging one or more solo feature/worktree branches into `main`, fold `changelog.d/*.json` into `CHANGELOG.json` and re-render `CHANGELOG.md`:

   ```bash
   python3 .agents/skills/maintaining-metrics-changelog/scripts/changelog_manager.py --compact --write
   python3 .agents/skills/maintaining-metrics-changelog/scripts/changelog_validate.py --check-drift
   ```

### C. Reconcile Commit SHAs After `git commit --amend` or Rebase

1. Whenever local history is rewritten, refresh `provenance.commit_sha` pointers by matching rebase-surviving `Change-Id` trailers in `git log`:

   ```bash
   python3 .agents/skills/maintaining-metrics-changelog/scripts/changelog_manager.py --reconcile --write
   ```

### D. Suggest Next Version and Cut a Dated Release

1. Inspect the recommended SemVer bump (`major` / `minor` / `patch`; breaking changes under `0.x` cap to `minor`):

   ```bash
   python3 .agents/skills/maintaining-metrics-changelog/scripts/changelog_manager.py --suggest-bump
   ```

2. Preview the compiled release (dry-run default), then write once confirmed:

   ```bash
   python3 .agents/skills/maintaining-metrics-changelog/scripts/changelog_manager.py \
     --release auto --summary "Concise release summary." --dry-run
   python3 .agents/skills/maintaining-metrics-changelog/scripts/changelog_manager.py \
     --release auto --summary "Concise release summary." --write
   python3 .agents/skills/maintaining-metrics-changelog/scripts/changelog_validate.py --check-drift
   ```

   Pass `--profile kac2` only if you want Keep a Changelog 2.0.0 section headings (`Added`/`Changed`/`Fixed`/`Security`) instead of the default `Fixes`/`Changes`/`Improvements` (`fci`) profile.

### E. Backfill From Git History or Check Drift Only

- Backfill structured commits since the last tag (historical commits without `.perf-evidence/latest.json` on disk are stored as `performance.status: "na"` carrying the original performance summary in `na_reason` so unverified statistics are never fabricated):

  ```bash
  python3 .agents/skills/maintaining-metrics-changelog/scripts/changelog_manager.py \
    --from-git "$(git describe --tags --abbrev=0)..HEAD" --dry-run
  ```

- Re-render or verify drift read-only:

  ```bash
  python3 .agents/skills/maintaining-metrics-changelog/scripts/changelog_manager.py --check-drift
  python3 .agents/skills/maintaining-metrics-changelog/scripts/changelog_manager.py --render --write
  ```

## Worked Example Output (`CHANGELOG.md`, Default `fci` Profile)

```markdown
## [0.1.0] - 2026-12-20

### Fixes

- **Empty Payload Guard**: Reject zero-length frames in `src/frame.py` before slicing header bytes, preventing unhandled IndexError crashes. Performance: N/A (guard clause outside hot loop). (`9999888`)

### Improvements

- **Schema Token LRU Cache**: Replace per-call regex compilation in `src/schema.py` with a bounded LRU cache keyed by schema hash. Performance: `src/schema.py` p50_latency 48.2 -> 31.5 ms (-34.65%, 1.53x faster, n=10, p=0.000181). (`9999888`)
```

## Error Handling

- **Drift failure (`DRIFT CHECK FAILED`)**: Another tool or manual edit modified `CHANGELOG.md` out of band. Inspect `git diff CHANGELOG.md`, preserve any intended change inside `CHANGELOG.json`, and run `--render --write`.
- **Schema validation failure**: Consult `schemas/changelog.schema.json` or `schemas/fragment.schema.json` directly for exact field constraints, fix the JSON source, re-render, and re-validate.
- **Lock timeout on `.perf-evidence/locks/CHANGELOG.json.lock`**: Another process is actively updating `CHANGELOG.json`; wait for it to finish rather than deleting the lockfile.
