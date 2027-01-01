---
name: promoting-develop-to-main
description: >-
  Promotes GeoSweep's develop branch (or an approved integration branch) into protected main
  under the Protect main ruleset (30951114), JSON-backed CHANGELOG.json / changelog.d pipeline,
  local and GitHub Actions CI gates (Android CI, CodeQL, quality, visual, instrumentation, a11y,
  and post-deploy live header checks), squash-only PR merge policy, post-squash develop branch
  realignment, and optional Protect release tags (30951115) signed GitHub Release tagging. Ends
  with a compact Promotion Stats Report table. Use when asked to promote develop to main, merge
  develop into main, prepare a promotion PR to main, resync develop after a squash merge, or cut
  and tag a main release.
---

# Promoting `develop` to `main`

Promote changes from `develop` into `main` under GeoSweep's GitHub rulesets, canonical JSON changelog invariants, and CI/post-deploy verification gates, finishing with a compact stats report table instead of verbose prose.

## Core Rules & Safety Gates

1. **Squash-only PRs to `main`:** `Protect main` (ID `30951114`; see `docs/operations/release-signing-runbook.md` and `AGENTS.md`) blocks direct pushes, force-pushes, and merge commits (`pull_request`-only admin bypass, linear history, `0` required approvals, stale reviews dismissed, **all review threads resolved**).
2. **Pre-PR changelog compaction:** Because `main` rejects direct post-merge commits, compact `changelog.d/*.json` (and cut any dated release entry) **on `develop` before merging** so `main` lands clean in a single squash commit.
3. **Preserve dirty worktrees & staged files:** Check `git status --porcelain` first. If staged or unstaged user edits exist, stop and ask whether to commit, stash, or exclude them â€” never sweep unrelated staged files into a changelog compaction commit and never pass `--no-verify` / `-n` (blocked by `.claude/hooks/validate-commit-gate.py`).
4. **Explicit confirmation for remote mutations:** Prepare and verify freely, then confirm before executing irreversible or public remote actions (`gh pr create`, `gh pr merge`, `git push --force-with-lease`, `git tag` push) unless the user's prompt explicitly requested that action. Run `git` and `gh` as separate commands (never chain `git ... ; gh ...` on one line) and never pass `--web`.
5. **Output discipline (no log walls):** Keep checkpoint updates to 1â€“2 sentences. Do not paste passing command logs or narrate each tool call; summarize outcomes in the final **Promotion Stats Report** table. Stop and ask the user after **two failed verification attempts**.

## Step-by-Step Workflow

### 1. Audit Working Tree, Divergence, and Changelog Coverage

```powershell
git fetch origin
git status --porcelain
git rev-list --left-right --count origin/main...develop
git diff --shortstat origin/main...develop
git log --no-merges --oneline origin/main..develop
```

- **Staged/unstaged edits present:** Stop and ask before mutating the index or branch.
- **Behind `origin/main` (left count `> 0`):** Merge or rebase `origin/main` into `develop` and resolve conflicts before continuing.
- **Unrecorded structured commits:** Preview `python .agents/skills/maintaining-metrics-changelog/scripts/changelog_manager.py --from-git origin/main..develop --dry-run` against `CHANGELOG.json` + `changelog.d/` so structured `Fixes:`/`Changes:`/`Improvements:` commits on `develop` are not silently omitted when squashed.

### 2. Compact `changelog.d/` (or Cut `X.Y.Z`) on `develop`

Follow `.agents/skills/maintaining-metrics-changelog/SKILL.md` (never hand-edit `CHANGELOG.md`):

- **Standard promotion (keep entries under `Unreleased`):**

  ```powershell
  python .agents/skills/maintaining-metrics-changelog/scripts/changelog_manager.py --compact --write
  python .agents/skills/maintaining-metrics-changelog/scripts/changelog_validate.py --check-drift
  ```

- **Release promotion (only when asked to cut a release):** Confirm `versionName` and incremented `versionCode` in `app/build.gradle.kts` first (`--release` automatically compacts `changelog.d/*.json`, reconciles `Change-Id` provenance, and renders `CHANGELOG.md`):

  ```powershell
  python .agents/skills/maintaining-metrics-changelog/scripts/changelog_manager.py --suggest-bump
  python .agents/skills/maintaining-metrics-changelog/scripts/changelog_manager.py --release 1.1.1 --summary "Concise release summary." --dry-run
  python .agents/skills/maintaining-metrics-changelog/scripts/changelog_manager.py --release 1.1.1 --summary "Concise release summary." --write
  python .agents/skills/maintaining-metrics-changelog/scripts/changelog_validate.py --check-drift
  ```

- **Hook-compliant commit (when changelog files changed):** Write `.perf-evidence/COMMIT_MSG.txt` (lines `<= 100` chars, header `<= 72` chars with no trailing period, no leading `#`, backticked file locations, `Performance: N/A (...).`, `Change-Id`, and `Changelog-Sync: skipped (...)` to prevent a recursive fragment) and commit via `-F`:

  ```text
  chore(changelog): compact changelog.d fragments for main promotion

  Changes:
  - Canonical Changelog Compaction: Fold pending `changelog.d/` fragments
    into `CHANGELOG.json` and deterministically render `CHANGELOG.md`.
    Performance: N/A (release and changelog metadata only).

  Change-Id: chg_<12-lowercase-hex>
  Changelog-Sync: skipped (compacts changelog.d fragments and renders CHANGELOG.md)
  ```

  ```powershell
  git add CHANGELOG.json CHANGELOG.md changelog.d
  git commit --cleanup=whitespace -F .perf-evidence/COMMIT_MSG.txt
  ```

### 3. Run Local Preflight Verification

Run the checks matching changed paths in `git diff --name-only origin/main...develop`:

```powershell
# Always run: site, repo policy, contrast, docs/web hygiene, LLM corpus drift, and unit tests
.\tools\automation\run-ci-local.ps1 -IncludeAndroid

# Always run: Ruff lint/format + strict Python contracts inside the isolated quality venv
# (avoids global Conda untyped third-party stub mismatches; create venv with requirements-dev.txt if absent)
if (-not (Test-Path .cache\quality\Scripts\python.exe)) { python -m venv .cache\quality ; .\.cache\quality\Scripts\python.exe -m pip install -r requirements-dev.txt }
.\.cache\quality\Scripts\ruff.exe check . ; .\.cache\quality\Scripts\ruff.exe format --check . ; .\.cache\quality\Scripts\python.exe tools/checks/check_python_contracts.py
```

- **If `app/`, `core/`, `gradle/`, or `*.gradle.kts` changed:** Also verify dependency integrity and release lints (plus 16 KB ELF alignment if native packaging or dependencies changed):

  ```powershell
  .\gradlew.bat --no-daemon --no-configuration-cache -PguardDependencies=true -I gradle/runtime-integrity.gradle :app:dependencyGuard :app:runtimeIntegrity
  git diff --exit-code -- gradle/runtime-integrity.txt
  .\gradlew.bat --no-daemon :app:lintPlayRelease :app:lintSideloadRelease
  ```

- **If `site/` or `tests/e2e/` changed (and Playwright is installed locally):** Run `npx playwright test` to pre-verify `.github/workflows/a11y-check.yml`.

### 4. Push `develop`, Open/Update PR, and Verify Full Check Matrix

Push `develop` (runs `.githooks/pre-push` -> `python tools/run_checks.py`), then check for an existing PR:

```powershell
git push origin develop
```

```powershell
gh pr list --base main --head develop --json number,title,url,reviewDecision
```

If creating a new PR, format `--body-file` using `.github/PULL_REQUEST_TEMPLATE.md` (`Summary of Change`, `Flavor & Surface Impact`, `Documentation Updated`, `Verification` separating build/test vs. runtime evidence without fabrication, and `Security, Hygiene, & Licensing Checklist`):

```powershell
gh pr create --base main --head develop --title "chore(release): promote develop to main" --body-file .perf-evidence/PR_BODY.md
```

Monitor all checks and verify zero unresolved review threads:

```powershell
gh pr checks <PR_NUMBER>
```

| Tier | Check Name (Workflow) | Gate Rule |
| :--- | :--- | :--- |
| **Required (`30951114`)** | `Validate site, docs, and repo policy` (`.github/workflows/android-ci.yml`) | Ruff, Python contracts, `tools/run_checks.py`, `site/llms-full.txt` & `site/docs` parity |
| **Required (`30951114`)** | `Unit tests (JDK 17, SDK 37.2)` (`.github/workflows/android-ci.yml`) | `:core:test`, `Play`/`Sideload` unit tests, JaCoCo `>= 80%` & `<= 1 pp` drop vs. `origin/badges` |
| **Required (`30951114`)** | `Release lint, bundle, debug APKs & 16 KB check (JDK 17, SDK 37.2)` (`.github/workflows/android-ci.yml`) | `dependencyGuard`, `runtimeIntegrity`, release lints/builds, `16 KB` ELF align, `<= 64 MiB` APK |
| **Required (`30951114`)** | `Analyze (java-kotlin)` & `Analyze (actions)` (`.github/workflows/codeql.yml`) | Zero `high_or_higher` security or `errors` alerts |
| **Optional (Android paths)** | `quality` (`.github/workflows/android-quality.yml`) | Spotless + Detekt baseline diff against PR base SHA |
| **Optional (Android paths)** | `Compose HUD screenshots and accessibility semantics` (`.github/workflows/android-visual.yml`) | HUD visual regression & semantics checks |
| **Optional (Android paths)** | `Instrumentation and accessibility smoke (API 35)` (`.github/workflows/android-instrumentation.yml`) | API 35 instrumentation & a11y smoke |
| **Optional (`site/` paths)** | `axe` (`.github/workflows/a11y-check.yml`) | Chromium Playwright + `@axe-core/playwright` WCAG 2.1 AA scan |

- **Docs/site-only path-filter note:** In `.github/workflows/android-ci.yml`, `detect-changes` sets `android=false` when only `site/`, `docs/`, `library/`, `.agents/`, or community Markdown changed (skipping `unit-tests` and `release-and-lint`; touching `CHANGELOG.json` sets `android=true`). If a pure docs/site PR stalls waiting on skipped required checks, trigger `gh workflow run android-ci.yml --ref develop` after user confirmation.
- **Never ignore red optional checks:** Investigate and report any failing optional workflow (`gh run view <RUN_ID> --log-failed`) before merging.

### 5. Squash-Merge PR & Verify Post-Deploy `main` Workflows

Once required checks pass, optional checks are accounted for, review threads are resolved, and the user confirms merging:

```powershell
gh pr merge <PR_NUMBER> --squash --subject "chore(release): promote develop to main (#<PR_NUMBER>)"
```

- Never pass `--delete-branch` so `develop` stays intact.
- Check post-merge workflows on `main` (`gh run list --branch main --limit 5`):
  - `Publish coverage badge to badges branch` (`.github/workflows/android-ci.yml` -> orphan `badges` branch)
  - `Deploy GeoSweep Site to GitHub Pages` (`.github/workflows/deploy-pages.yml`, when `site/` or validators changed)
  - `Post-Deploy Header Verification` (`.github/workflows/post-deploy-verify.yml` -> `tools/checks/check_live_headers.py` on `https://geosweep.app/` after `github-pages` deployment)

### 6. Realign `develop` With `origin/main`

Squash-merging writes one new commit on `main`, orphaning `develop`'s pre-squash commit ancestry. Verify tree identity first so no late commits on `develop` are lost, then reset `develop` to `origin/main` (after user confirmation):

```powershell
git fetch origin
git checkout develop
git diff --stat origin/main..develop
```

Only when `git diff origin/main..develop` is **completely empty**:

```powershell
git reset --hard origin/main
git push --force-with-lease origin develop
```

### 7. Optional: Tag `vX.Y.Z` for Signed Release Build

Only when explicitly requested by the user:

1. Verify release pre-conditions on `main`:
   - `app/build.gradle.kts` `versionName` equals `X.Y.Z` (tag must be `vX.Y.Z` or `.github/workflows/release.yml` fails) and `versionCode` increased.
   - `CHANGELOG.json` / `CHANGELOG.md` contains the compiled `[X.Y.Z]` release entry.
   - `gradle/runtime-integrity.txt` is clean and `site/.well-known/assetlinks.json` is present.
2. Create and push an annotated tag on `main`:

   ```powershell
   git checkout main
   git pull --ff-only origin main
   git tag -a v1.1.1 -m "GeoSweep v1.1.1"
   git push origin v1.1.1
   ```

   - `Protect release tags` (ID `30951115`) grants admin `always` bypass; GitHub prints an expected `"Bypassed rule violations"` notice.
3. Remind `BDMGEO` to approve the **`production-release`** environment gate in GitHub Actions so `.github/workflows/release.yml` signs, checks `apksigner` v2/v3 + `16 KB` ELF alignment + `assetlinks.json` SHA-256 parity, attests CycloneDX SBOMs, and publishes `geosweep-vX.Y.Z-sideload-release.apk`.

## Mandatory Final Output: Compact Promotion Stats Report

Always finish (whether stopping after preflight/PR prep or completing full merge + resync + tag) with **one compact Markdown table** and at most **3 short bullets** for next actions or blockers. Omit prose recaps of passing steps.

```markdown
### Promotion Stats Report

| Stage / Metric | Result | Details |
| :--- | :--- | :--- |
| **Promotion Target** | `develop` -> `main` | PR `#<N>` (`<url>`) â€¢ Mode: `<Preflight / PR Open / Merged / Tagged>` |
| **Branch Delta** | `<C>` commits | `<F>` files changed (`+<ins>` / `-<del>`), behind `main`: `0` |
| **Changelog Sync** | `<Pass / Skipped>` | `<K>` fragments compacted â€¢ Target: `<Unreleased / vX.Y.Z>` â€¢ Drift: `0` |
| **Local Preflight** | `<Pass / Fail>` | Python: `<T>` tests, `<D>` docs â€¢ Ruff/Contracts: `<status>` â€¢ Android: `<status>` |
| **Required CI (`30951114`)** | `<4/4 Pass / Pending>` | Policy/Site `<status>` â€¢ Unit/Cov `<pct>%` â€¢ Lint/16KB `<status>` â€¢ CodeQL `<status>` |
| **Optional PR Checks** | `<P/T Pass / N/A>` | Quality `<status>` â€¢ Visual `<status>` â€¢ Instrum `<status>` â€¢ Axe A11y `<status>` |
| **Main & Post-Deploy** | `<SHA / Pending>` | Badge `<status>` â€¢ Pages `<status>` â€¢ Live Headers `<status>` |
| **Develop Realignment** | `<Synced / Pending>` | `develop` -> `<sha>` (`origin/main` tree diff: `0`) |
| **Signed Release (`30951115`)** | `<vX.Y.Z / N/A>` | `production-release` approval: `<Pending BDMGEO / Published / Not Requested>` |
```
