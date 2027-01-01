# Skill 1 <-> Skill 2 File-Backed Handoff Contract

Both skills exchange compact, SHA-256 verified JSON files under gitignored `.perf-evidence/handoff/`. Neither skill parses free-form stdout from the other.

## 1. Forward Contract: `.perf-evidence/handoff/commit-handoff.json` (Skill 1 -> Skill 2)

Emitted by `writing-metrics-commits/scripts/commit_lint.py --emit-handoff`.

| Field | Type | Contract |
|---|---|---|
| `schema_version` | integer (`1`) | Contract version; Skill 2 rejects unknown versions |
| `producer` | string | Must equal `"writing-metrics-commits"` |
| `change_id` | string | Rebase-surviving `chg_<12-40 lowercase hex>` matching commit `Change-Id:` trailer |
| `repo_head_sha` / `staged_tree_sha` | string | Git `HEAD` and `git write-tree` snapshot at validation time |
| `perf_evidence_path` / `perf_evidence_sha256` | string \| null | Path and canonical SHA-256 of `.perf-evidence/latest.json` |
| `entries` | array | Schema-valid Draft 2020-12 changelog `entry` objects mapped from commit bullets |
| `handoff_sha256` | string | SHA-256 over compact sorted-key UTF-8 serialization of `entries` |

## 2. Return Receipt: `.perf-evidence/handoff/changelog-receipt.json` (Skill 2 -> Skill 1)

Emitted by `maintaining-metrics-changelog/scripts/changelog_manager.py --emit-receipt`.

| Field | Type | Contract |
|---|---|---|
| `schema_version` | integer (`1`) | Contract version |
| `producer` | string | Must equal `"maintaining-metrics-changelog"` |
| `change_id` | string | Must match commit `Change-Id:` trailer |
| `mode` / `mode_reason` | string | `"direct"` (primary `main` checkout) or `"fragment"` (linked worktree / feature branch) |
| `changelog_sync_ref` | string | Exact value stamped into commit `Changelog-Sync:` trailer |
| `ready_to_stage_paths` | array[string] | Files Skill 1 stages before final `git commit` (`["CHANGELOG.json", "CHANGELOG.md"]` or `["changelog.d/<id>.json"]`) |
| `persisted` | boolean | `true` only when `--write` atomically persisted the files |
