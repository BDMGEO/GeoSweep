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
    """Run Git in the current directory and capture raw output.

    Parameters
    ----------
    *args : str
        Git subcommand and arguments in execution order.

    Returns
    -------
    bytes
        Unmodified standard output, including any NUL separators.

    Raises
    ------
    FileNotFoundError
        Git is unavailable on PATH.
    subprocess.CalledProcessError
        Git exits unsuccessfully.
    """
    git_exe = shutil.which("git")
    if git_exe is None:
        raise FileNotFoundError("git executable not found on PATH")
    return subprocess.check_output([git_exe, *args])


def check_added_files(
    base_ref: str, *, max_kib: int = DEFAULT_MAX_KIB, repo_root: Path | None = None
) -> list[str]:
    """Report oversized working files added between a base revision and HEAD.

    Parameters
    ----------
    base_ref : str
        Git revision to compare against HEAD.
    max_kib : int
        Maximum permitted size in kibibytes, inclusive.
    repo_root : Path | None
        Directory used to stat files, defaulting to the current directory.

    Returns
    -------
    list[str]
        One diagnostic per oversized regular file still present on disk.
    """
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
    """Print size violations for newly added files.

    Parameters
    ----------
    argv : list[str] | None
        Base revision and optional size limit, or None for process arguments.

    Returns
    -------
    int
        One for oversized files, otherwise zero.
    """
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
