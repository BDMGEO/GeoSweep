#!/usr/bin/env python3
"""Claude Code PreToolUse (Write|Edit) gate: blocks direct manual edits to generated CHANGELOG.md."""
from __future__ import annotations

import json
from pathlib import Path
import sys


def main() -> int:
    try:
        ev = json.load(sys.stdin)
    except Exception:
        return 0
    fp = str(ev.get("tool_input", {}).get("file_path", "")).replace("\\", "/")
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
