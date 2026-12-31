#!/usr/bin/env python3
"""Check newly added files against a maximum size threshold relative to a git base ref."""

from __future__ import annotations

import argparse
from pathlib import Path
import shutil
import subprocess
import sys

DEFAULT_MAX_KIB = 2048


def _git(*args: str) -> bytes:
    git_exe = shutil.which("git")
    if git_exe is None:
        raise FileNotFoundError("git executable not found on PATH")
    return subprocess.check_output([git_exe, *args])


def check_added_files(
    base_ref: str, *, max_kib: int = DEFAULT_MAX_KIB, repo_root: Path | None = None
) -> list[str]:
    """Return violations for files added between base_ref and HEAD exceeding max_kib."""
    root = (repo_root or Path.cwd()).resolve()
    raw = _git("diff", "--diff-filter=A", "--name-only", "-z", base_ref, "HEAD")
    added = [entry.decode("utf-8", errors="surrogateescape") for entry in raw.split(b"\0") if entry]
    max_bytes = max_kib * 1024
    issues: list[str] = []
    for rel in added:
        path = root / rel
        if not path.is_file():
            continue
        size = path.stat().st_size
        if size > max_bytes:
            kib = size / 1024
            issues.append(f"{rel}: added file is {kib:.1f} KiB (limit: {max_kib} KiB)")
    return issues


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Fail if any file added since <base> exceeds the max size limit."
    )
    parser.add_argument("base", help="Base git ref (commit SHA, branch, or tag).")
    parser.add_argument(
        "--max-kib",
        type=int,
        default=DEFAULT_MAX_KIB,
        help=f"Maximum allowed size in KiB for added files (default: {DEFAULT_MAX_KIB}).",
    )
    args = parser.parse_args(argv)

    issues = check_added_files(args.base, max_kib=args.max_kib)
    if issues:
        for issue in issues:
            print(issue, file=sys.stderr)
        print(f"FAILED: {len(issues)} added file(s) exceed {args.max_kib} KiB.", file=sys.stderr)
        return 1

    print(f"OK: All added files since {args.base} are within {args.max_kib} KiB.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
