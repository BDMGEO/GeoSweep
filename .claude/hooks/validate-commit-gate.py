#!/usr/bin/env python3
"""Claude Code PreToolUse (Bash) gate for GeoSweep commit message and changelog validation."""

from __future__ import annotations

from collections.abc import Mapping
import json
from pathlib import Path
import re
import shlex
import subprocess
import sys
from typing import cast


def extract_commit_message(cmd: str, cwd: Path) -> tuple[str | None, str | None, bool]:
    """Extract a commit message and report whether it reuses the amended message.

    Parameters
    ----------
    cmd : str
        Shell command passed to the Bash hook.
    cwd : pathlib.Path
        Working directory used to resolve message files and inspect Git history.

    Returns
    -------
    tuple[str | None, str | None, bool]
        Message text, blocking diagnostic, and the amend-without-edit flag.
    """
    if re.search(r"\bgit\b.*\bcommit\b.*(--no-verify|\s-n\b)", cmd):
        return None, "Blocked: '--no-verify' / '-n' is prohibited on git commit.", False
    f_match = re.search(r"(?:-F|--file)(?:=|\s+)([^\s;&|]+)", cmd)
    if f_match:
        p = Path(f_match.group(1).strip("'\""))
        p = p if p.is_absolute() else (cwd / p)
        if not p.exists():
            return None, f"Blocked: commit message file not found: {p}", False
        return p.read_text(encoding="utf-8"), None, False
    hd_match = re.search(
        r"<<-?\s*['\"]?([A-Za-z0-9_]+)['\"]?\s*\n(.*?)\n\1\b", cmd, flags=re.DOTALL
    )
    if hd_match:
        return hd_match.group(2), None, False
    try:
        tokens = shlex.split(cmd)
    except ValueError:
        return (
            None,
            "Blocked: shell parse error; pass commit message via `-F .perf-evidence/COMMIT_MSG.txt`.",
            False,
        )
    msgs: list[str] = []
    i = 0
    while i < len(tokens):
        if tokens[i] in ("-m", "--message") and i + 1 < len(tokens):
            msgs.append(tokens[i + 1])
            i += 2
            continue
        if tokens[i].startswith("--message="):
            msgs.append(tokens[i].split("=", 1)[1])
        i += 1
    if msgs:
        return "\n\n".join(msgs), None, False
    if "--amend" in tokens and "--no-edit" in tokens:
        try:
            head_msg = subprocess.check_output(
                ["git", "log", "-1", "--format=%B"],  # noqa: S607 - Git is a required local executable
                cwd=cwd,
                text=True,
            )
            return head_msg, None, True
        except Exception:
            return (
                None,
                "Blocked: could not inspect HEAD commit message for --amend --no-edit.",
                False,
            )
    return None, "Blocked: pass commit message via `-F .perf-evidence/COMMIT_MSG.txt`.", False


def main() -> int:
    """Validate changelog writes and commit commands presented to the hook.

    Returns
    -------
    int
        Hook status: ``0`` to allow the command or ``2`` to block it.
    """
    try:
        ev: Mapping[str, object] = json.load(sys.stdin)
    except Exception:
        return 0
    tool_input = ev.get("tool_input", {})
    cmd = str(tool_input.get("command", "") if isinstance(tool_input, Mapping) else "")
    cwd = Path(cast(str, ev.get("cwd") or "."))

    # Guard 1: block raw shell overwrites of generated CHANGELOG.md
    if (
        re.search(r"(?:>|>>|\btee\b|\bsed\s+-i)\s+[^\n]*CHANGELOG\.md\b", cmd, flags=re.IGNORECASE)
        and "changelog_manager.py" not in cmd
    ):
        print(
            "BLOCKED: Do not overwrite generated CHANGELOG.md via shell redirection; use scripts/changelog_manager.py.",
            file=sys.stderr,
        )
        return 2

    # Guard 2: fast exit for non-commit shell calls
    if not re.search(r"(^|[;&|\n]\s*)git\s+.*\bcommit\b", cmd):
        return 0

    s1_lint = cwd / ".agents/skills/writing-metrics-commits/scripts/commit_lint.py"
    if not s1_lint.exists():
        return 0

    msg_text, block, is_amend_no_edit = extract_commit_message(cmd, cwd)
    if block:
        print(block, file=sys.stderr)
        return 2

    py = sys.executable or "python3"
    evidence = cwd / ".perf-evidence/latest.json"
    receipt = cwd / ".perf-evidence/handoff/changelog-receipt.json"
    skip_cl = "Changelog-Sync: skipped" in (msg_text or "")

    lint_cmd = [py, str(s1_lint), "--commit-msg", "-"]
    if is_amend_no_edit:
        lint_cmd.append("--ci-mode")
    else:
        if evidence.exists():
            lint_cmd.extend(["--evidence", str(evidence)])
        if receipt.exists() and not skip_cl:
            lint_cmd.extend(["--receipt", str(receipt)])
    p1 = subprocess.run(lint_cmd, input=msg_text, text=True, capture_output=True)
    if p1.returncode != 0:
        print("AUTOMATED COMMIT GATE BLOCKED THIS COMMIT:\n" + p1.stderr, file=sys.stderr)
        return 2

    # Guard 3: enforce CHANGELOG.json schema + CHANGELOG.md drift-free sync before commit
    s2_val = cwd / ".agents/skills/maintaining-metrics-changelog/scripts/changelog_validate.py"
    if s2_val.exists() and (cwd / "CHANGELOG.json").exists():
        v_cmd = [
            py,
            str(s2_val),
            "--json-path",
            str(cwd / "CHANGELOG.json"),
            "--md-path",
            str(cwd / "CHANGELOG.md"),
            "--check-drift",
        ]
        if (cwd / "changelog.d").exists():
            v_cmd.extend(["--fragments-dir", str(cwd / "changelog.d")])
        if not is_amend_no_edit and not skip_cl and evidence.exists():
            v_cmd.extend(["--evidence", str(evidence)])
            if receipt.exists():
                v_cmd.extend(["--receipt", str(receipt)])
        p2 = subprocess.run(v_cmd, cwd=cwd, text=True, capture_output=True)
        if p2.returncode != 0:
            print(
                "AUTOMATED CHANGELOG/DRIFT GATE BLOCKED THIS COMMIT:\n" + p2.stderr, file=sys.stderr
            )
            return 2
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
