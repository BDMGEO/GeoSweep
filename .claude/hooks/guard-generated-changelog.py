#!/usr/bin/env python3
"""Claude Code PreToolUse (Write|Edit) gate: blocks direct manual edits to generated CHANGELOG.md."""

from __future__ import annotations

from collections.abc import Mapping
import json
from pathlib import Path
import sys

HookEvent = Mapping[str, object]


def main() -> int:
    """Block direct edits to the generated changelog file.

    Returns
    -------
    int
        Hook status: ``0`` to allow the tool call or ``2`` to block it.
    """
    try:
        ev: HookEvent = json.load(sys.stdin)
    except Exception:
        return 0
    tool_input = ev.get("tool_input", {})
    fp = str(tool_input.get("file_path", "") if isinstance(tool_input, Mapping) else "").replace(
        "\\", "/"
    )
    if fp and Path(fp).name.lower() == "changelog.md":
        print(
            "BLOCKED BY GENERATED-FILE GATE: CHANGELOG.md is deterministically generated from CHANGELOG.json.\n"
            "Do NOT edit CHANGELOG.md directly with Write/Edit.\n"
            "Use maintaining-metrics-changelog (scripts/changelog_manager.py --from-handoff ... --write or --render --write).",
            file=sys.stderr,
        )
        return 2
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
