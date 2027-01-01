---
name: writing-metrics-commits
description: >-
  Inspects staged git diffs, benchmarks HEAD vs. the staged index in isolated detached git worktrees,
  drafts Conventional Commits 1.0.0 messages with Fixes, Changes, and Improvements sections
  ('Heading: detailed description' + statistically verified per-location performance % deltas and
  rebase-surviving Change-Id trailers), emits a SHA-256 commit-handoff.json for
  maintaining-metrics-changelog, and executes the final atomic git commit. Use when asked to write a
  commit message, commit staged changes, benchmark staged code before committing, or commit code with
  a changelog update. Triggers on: "commit this", "write commit message", "commit staged changes",
  "benchmark and commit". NOT for: editing or validating CHANGELOG.json, rendering or checking drift
  on CHANGELOG.md, compacting changelog.d fragments, reconciling commit SHAs, backfilling from git log,
  or cutting releases (use maintaining-metrics-changelog).
license: MIT
compatibility: Requires git and Python 3.10+ (standard library only). Optional benchmark CLIs (hyperfine, pytest-benchmark, cargo, vitest, go).
metadata:
  author: solo-dev
  version: "2.0.0"
  architecture: json-backed-solo-cooperative
allowed-tools: Read Write Glob Grep Bash(git status:*) Bash(git diff:*) Bash(git rev-parse:*) Bash(git symbolic-ref:*) Bash(git write-tree:*) Bash(git commit-tree:*) Bash(git worktree:*) Bash(git add:*) Bash(git commit:*) Bash(python3 .agents/skills/writing-metrics-commits/scripts/*:*)
---

# Writing Metrics-Driven Commits

Author authoritative, statistically verified Conventional Commits 1.0.0 messages for a solo developer and hand off structured entries cleanly to `maintaining-metrics-changelog`.

## Core Invariants

1. **Git commits are authoritative for commit messages**: Never edit `CHANGELOG.json` or `CHANGELOG.md` directly from this skill; emit `commit-handoff.json` and delegate changelog persistence to `maintaining-metrics-changelog`.
2. **No fabricated or noisy performance claims**: Every percentage delta must come from `.perf-evidence/latest.json` produced by `scripts/perf_compare.py`. Omit `NOISE` metrics or explicitly label them `(..., within noise)`. Never estimate, recall from memory, or extrapolate metrics.
3. **Partial-staging accuracy**: Inspect only `git diff --cached`. When benchmarking, compare `HEAD` against an ephemeral commit built from `git write-tree` in detached temporary worktrees so unstaged working-tree edits never contaminate measurements.
4. **Amend/rebase-safe formatting**: Never start commit body lines with `#` (Git strips `#` during interactive amend/rebase). Always include a `Change-Id: chg_<12-hex>` trailer and commit with `--cleanup=whitespace -F`.

## Step-by-Step Workflow

1. **Verify worktree context and staged diff**: Run read-only checks first to confirm exact checkout root, branch, and staged intent:

   ```bash
   git rev-parse --show-toplevel
   git symbolic-ref -q --short HEAD || git rev-parse --short HEAD
   git status --short
   git diff --cached --stat
   ```

   If nothing is staged, stop and ask which paths to stage (never run blind `git add -A` when unrelated edits exist). If staged changes mix unrelated intents (e.g., a bugfix plus an unrelated refactor), split into atomic commits first.

2. **Decide whether benchmarking is required**: Benchmark hot-path code, algorithms, parsers, database queries, bundle/binary artifacts, memory/allocation paths, or any commit claiming speed, latency, throughput, size, or memory impact. Declare `Performance: N/A (<concise reason>).` on bullets for docs, comments, guard clauses outside hot loops, tests, CI config, or pure refactors with no runtime claim.

3. **Run isolated `HEAD` vs. staged-index benchmarks (when required)**: Snapshot the exact staged tree without touching the working tree, run identical benchmark commands on the same quiesced machine, and always remove detached worktrees afterward:

   ```bash
   BASE_SHA=$(git rev-parse HEAD)
   STAGED_SHA=$(git commit-tree "$(git write-tree)" -p "$BASE_SHA" -m "ephemeral-bench")
   WT_DIR=$(mktemp -d)
   git worktree add --detach "$WT_DIR/base" "$BASE_SHA"
   git worktree add --detach "$WT_DIR/staged" "$STAGED_SHA"
   # Run benchmark suite in "$WT_DIR/base" -> .perf-evidence/raw/before.*
   # Run identical command in "$WT_DIR/staged" -> .perf-evidence/raw/after.*
   git worktree remove --force "$WT_DIR/base"
   git worktree remove --force "$WT_DIR/staged"
   rmdir "$WT_DIR"
   ```

   Feed raw outputs into `scripts/perf_compare.py` (formats: `hyperfine`, `pytest`, `criterion`, `vitest5`, `go-bench`, `generic`):

   ```bash
   python3 .agents/skills/writing-metrics-commits/scripts/perf_compare.py \
     --format pytest \
     --before .perf-evidence/raw/before.json \
     --after .perf-evidence/raw/after.json \
     --location src/parser/schema.py \
     --out .perf-evidence/latest.json
   ```

   Use `--append` when measuring multiple locations in one commit. Inspect the printed status (`SIGNIFICANT`, `DETERMINISTIC`, or `NOISE`) and SHA-256 prefix before drafting prose.

4. **Mint a deterministic `Change-Id` and draft `.perf-evidence/COMMIT_MSG.txt`**: Generate the rebase-surviving identifier via `python3 .agents/skills/writing-metrics-commits/scripts/commit_lint.py --gen-change-id`, then draft the message following the Commit Format Contract below.

5. **Validate the commit message and emit the signed handoff**:

   ```bash
   python3 .agents/skills/writing-metrics-commits/scripts/commit_lint.py \
     --commit-msg .perf-evidence/COMMIT_MSG.txt \
     --evidence .perf-evidence/latest.json \
     --emit-handoff .perf-evidence/handoff/commit-handoff.json
   ```

   Omit `--evidence` only when all bullets declare `Performance: N/A (...)`. Fix every reported error before proceeding.

6. **Hand off to `maintaining-metrics-changelog` (for user-visible or notable changes)**: Follow [the handoff contract](references/handoff-contract.md) and invoke `maintaining-metrics-changelog` to consume `.perf-evidence/handoff/commit-handoff.json` with `--mode auto --write --emit-receipt .perf-evidence/handoff/changelog-receipt.json`. Update the `Changelog-Sync:` trailer in `.perf-evidence/COMMIT_MSG.txt` with `changelog_sync_ref` from the returned receipt and stage every path listed in `ready_to_stage_paths` (`CHANGELOG.json` and `CHANGELOG.md` on `main`, or `changelog.d/<fragment>.json` in linked worktrees/branches). Skip this step only for purely internal non-notable commits (`test`, `ci`, `style`, `chore`), stamping `Changelog-Sync: skipped (<reason>)`.

7. **Re-verify receipt alignment and commit atomically**:

   ```bash
   python3 .agents/skills/writing-metrics-commits/scripts/commit_lint.py \
     --commit-msg .perf-evidence/COMMIT_MSG.txt \
     --evidence .perf-evidence/latest.json \
     --receipt .perf-evidence/handoff/changelog-receipt.json
   git commit --cleanup=whitespace -F .perf-evidence/COMMIT_MSG.txt
   ```

   Never pass `--no-verify` or `-n`. Verify the final commit with `git log -1 --stat`.

## Commit Format Contract

| Element | Required Shape |
|---|---|
| **Header** | `type(scope)!: imperative subject` (<= 72 chars, no trailing period, type in `feat|fix|perf|refactor|docs|style|test|build|ci|chore|revert`). Breaking changes require both `!` in header and a `BREAKING CHANGE:` trailer. |
| **Sections** | Separated from header by one blank line; body lines wrapped at <= 100 chars (URLs exempt). Include only non-empty plain labels from `Fixes:`, `Changes:`, `Improvements:` (plus `Security:` or `Breaking Changes:` when applicable). Never use `###`. |
| **Bullets** | `- <Concise Heading (2-60 chars, no trailing period)>: <Detailed description naming affected location(s) in backticks>. Performance: <raw before -> after unit (% delta, factor, n, p-value) OR N/A (reason)>.` |
| **Trailers** | Preceded by one blank line: `Change-Id: chg_<12-hex>` (always), `Perf-Delta: <location> | <metric> | <before> -> <after> <unit> (<pct>%)` and `Perf-Evidence: <tool> (n=<samples>, sha256:<8-hex>)` (whenever any `%` is cited), and `Changelog-Sync: <ref or skipped (reason)>`. |

## Worked Example

Input: Staged edits to `src/frame.py` (guard fix) and `src/schema.py` (LRU cache benchmarked at `48.2 -> 31.5 ms`, `-34.65%`, `n=10`, `p=0.000181`, `sha256:c04d5a9c`).

Expected `.perf-evidence/COMMIT_MSG.txt`:

```text
perf(parser): cache schema tokens and guard empty frames

Fixes:
- Empty Payload Guard: Reject zero-length frames in `src/frame.py` before
  slicing header bytes, preventing unhandled IndexError crashes.
  Performance: N/A (guard clause outside hot loop).

Improvements:
- Schema Token LRU Cache: Replace per-call regex compilation in
  `src/schema.py` with a bounded LRU cache keyed by schema hash.
  Performance: p50 latency 48.2 -> 31.5 ms (-34.65%, 1.53x faster, n=10,
  p=0.000181).

Change-Id: chg_8f2a1d94c7e1
Perf-Delta: src/schema.py | p50_latency | 48.2 -> 31.5 ms (-34.65%)
Perf-Evidence: pytest-benchmark (n=10, sha256:c04d5a9c)
Changelog-Sync: CHANGELOG.json#unreleased -> CHANGELOG.md
```

## Error Handling

- **Noisy benchmark (`NOISE` verdict)**: Re-run on a quiesced machine with more repetitions (`--runs 20`) or omit the metric from performance wins. Never relabel `NOISE` as `SIGNIFICANT`.
- **PreToolUse hook exits 2**: Read the stderr diagnostic, fix `.perf-evidence/COMMIT_MSG.txt` or re-render `CHANGELOG.md` via `maintaining-metrics-changelog`, and retry—never bypass hooks.
- **Amending a commit later**: Keep the existing `Change-Id:` trailer intact, then run `maintaining-metrics-changelog` (`--reconcile --write`) so `CHANGELOG.json` refreshes `provenance.commit_sha`.
