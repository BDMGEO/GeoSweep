---
name: background-branch-work
description: Carry out a requested coding task independently on a new Git branch and worktree, coordinating agents, committing progress frequently, and pushing the branch for review. Use when asked to do feature work in the background or on a separate branch.
---

# Background branch work

Use this workflow to carry out the user's requested coding task in an isolated branch while keeping the primary checkout available for other work.

## Start isolated work

- Read the repository's agent instructions and inspect the current Git status before making changes.
- Create a new feature branch in a dedicated Git worktree. Do not edit the default branch or reuse an unrelated branch. Choose a clear branch name based on the task.
- Keep all task changes in the worktree. Preserve pre-existing user changes in every checkout; do not reset, discard, or include them in commits.
- If creating the worktree fails or the intended branch already exists, inspect the repository state and choose a safe distinct branch/worktree. Do not silently fall back to editing the primary checkout.

## Coordinate implementation

- Use a team of agents when delegation is available. Divide the work into independent, bounded tasks and provide each agent the branch/worktree context and repository constraints.
- Avoid overlapping assignments to shared files. Keep integration ownership with the lead agent, review delegated changes, and resolve conflicts in the feature worktree.
- If delegation is unavailable, proceed directly and report that limitation.
- Implement the requested scope using existing project architecture. Add or update focused regression coverage where appropriate and run relevant checks before reporting results.

## Commit and publish progress

- Commit frequently as small, coherent milestones become reviewable. Use clear messages that describe the change, such as `Add playback state handling` or `Cover feature selection`.
- Before each commit, inspect the staged diff and stage only files belonging to this task. Never commit unrelated user changes.
- Push the feature branch to its configured remote after reviewable progress is committed, and push later commits as work continues. Do not merge or deploy unless the user separately asks.
- If no remote is configured or a push fails, preserve the local branch and report the exact blocker rather than changing remotes or credentials without authorization.

## Finish with a handoff

- Review the complete branch diff and verify the final branch, worktree, commit history, push status, and check results.
- Report the worktree path and branch name, summarize the changes, list the commits and checks, and identify any unfinished work or blockers.
