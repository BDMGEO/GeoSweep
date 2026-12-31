#!/usr/bin/env python3
"""Check GeoSweep Markdown structure and whitespace using the standard library.

Checks:
- Single H1 heading (# ) at top of document (handling CHANGELOG.md generated
  comment header and SKILL.md YAML frontmatter)
- No skipped heading levels (e.g., H1 -> H3)
- Explicit language tag on every opening fenced code block
- Consistent '-' marker for unordered list items
- No trailing whitespace (allowing two-space Markdown hard line breaks)
- Single trailing newline
"""

from __future__ import annotations

import argparse
import os
from pathlib import Path
import re
import sys

IGNORED_DIRS = {
    ".git",
    ".worktrees",
    ".gradle",
    ".emulator-user",
    ".cache",
    ".claude",
    ".kotlin",
    "all",
    "library",
    "verification-reports",
    "build",
    "__pycache__",
    "node_modules",
}

IGNORED_REL_PREFIXES = ("site/docs/",)

# Files that intentionally omit a Markdown '# ' H1 heading (e.g. HTML logo banner README or PR template).
H1_EXEMPT_RELS = {
    "README.md",
    ".github/PULL_REQUEST_TEMPLATE.md",
}

HEADING_RE = re.compile(r"^(#{1,6})\s+(.+?)\s*$")
UNORDERED_BAD_RE = re.compile(r"^\s*[*+]\s+")


def _first_heading_line(rel: str, name: str, lines: list[str]) -> int:
    """Return the expected 1-indexed line number for the document H1."""
    first_heading = 1
    if (
        rel == "CHANGELOG.md"
        and len(lines) >= 3
        and lines[0].startswith("<!-- GENERATED FROM CHANGELOG.json")
    ):
        idx = 1
        while idx <= len(lines) and (
            lines[idx - 1].startswith("<!--") or not lines[idx - 1].strip()
        ):
            idx += 1
        first_heading = idx
    elif name == "SKILL.md" and lines[:1] == ["---"] and "---" in lines[1:]:
        first_heading = lines.index("---", 1) + 2
        while first_heading <= len(lines) and not lines[first_heading - 1].strip():
            first_heading += 1
    elif lines[:1] == ["---"] and "---" in lines[1:]:
        # Generic YAML frontmatter support (e.g., templates or agent docs).
        first_heading = lines.index("---", 1) + 2
        while first_heading <= len(lines) and not lines[first_heading - 1].strip():
            first_heading += 1
    return first_heading


def check_markdown_file(path: Path, *, repo_root: Path) -> list[str]:
    """Check headings, lists, fenced blocks, and whitespace in one document.

    Parameters
    ----------
    path : Path
        UTF-8 Markdown file to inspect, with or without a byte order mark.
    repo_root : Path
        Root used for relative diagnostics and heading exemptions.

    Returns
    -------
    list[str]
        Violations in scan order, including line numbers where applicable.
    """
    errors: list[str] = []
    raw = path.read_text(encoding="utf-8-sig")
    rel = path.relative_to(repo_root).as_posix()

    if not raw.endswith("\n"):
        errors.append(f"{rel}: missing final newline")
    if raw.endswith("\n\n"):
        errors.append(f"{rel}: multiple trailing blank lines")

    lines = raw.splitlines()
    first_heading = _first_heading_line(rel, path.name, lines)

    in_fence = False
    fence_char = ""
    fence_len = 0
    h1_count = 0
    prev_level = 0

    for idx, line in enumerate(lines, start=1):
        if line.endswith((" ", "\t")) and not (
            line.endswith("  ") and not line.endswith("   ") and line.strip()
        ):
            errors.append(f"{rel}:{idx}: trailing whitespace")

        stripped = line.lstrip()
        fence_match = re.match(r"^(`{3,}|~{3,})(.*)$", stripped)
        if fence_match:
            marker = fence_match.group(1)
            rest = fence_match.group(2).strip()
            if not in_fence:
                in_fence = True
                fence_char = marker[0]
                fence_len = len(marker)
                if not rest:
                    errors.append(f"{rel}:{idx}: fenced code block missing language tag")
            elif marker[0] == fence_char and len(marker) >= fence_len and not rest:
                in_fence = False
                fence_char = ""
                fence_len = 0
            continue

        if in_fence:
            continue

        h_match = HEADING_RE.match(line)
        if h_match:
            level = len(h_match.group(1))
            if level == 1:
                h1_count += 1
                if idx != first_heading:
                    errors.append(f"{rel}:{idx}: H1 heading should be on line {first_heading}")
            if prev_level and level > prev_level + 1:
                errors.append(f"{rel}:{idx}: skipped heading level (H{prev_level} -> H{level})")
            prev_level = level
            continue

        if UNORDERED_BAD_RE.match(line):
            errors.append(f"{rel}:{idx}: use '-' instead of '*' or '+' for unordered lists")

    if in_fence:
        errors.append(f"{rel}: unclosed fenced code block")

    if h1_count != 1 and not (h1_count == 0 and rel in H1_EXEMPT_RELS):
        errors.append(f"{rel}: expected exactly 1 H1 heading, found {h1_count}")

    return errors


def _is_ignored_rel(rel: str) -> bool:
    return any(rel.startswith(prefix) for prefix in IGNORED_REL_PREFIXES)


def collect_markdown_files(paths: list[Path], repo_root: Path) -> list[Path]:
    """Collect unique Markdown paths while skipping excluded subtrees.

    Parameters
    ----------
    paths : list[Path]
        Individual files and directories. An empty list scans the repository root.
    repo_root : Path
        Base directory for relative targets and exclusion rules.

    Returns
    -------
    list[Path]
        Sorted, deduplicated paths to Markdown documents.
    """
    targets: list[Path] = []
    if not paths:
        paths = [repo_root]

    for item in paths:
        resolved = item if item.is_absolute() else (repo_root / item)
        if resolved.is_file() and resolved.suffix.lower() == ".md":
            rel = resolved.relative_to(repo_root).as_posix()
            if not _is_ignored_rel(rel):
                targets.append(resolved)
        elif resolved.is_dir():
            for folder, dirs, files in os.walk(resolved):
                folder_path = Path(folder)
                rel_folder = folder_path.relative_to(repo_root).as_posix()
                next_dirs: list[str] = []
                for d in dirs:
                    if d in IGNORED_DIRS or d.startswith("pytest-cache-files-"):
                        continue
                    candidate_rel = f"{rel_folder}/{d}/" if rel_folder != "." else f"{d}/"
                    if _is_ignored_rel(candidate_rel):
                        continue
                    next_dirs.append(d)
                dirs[:] = next_dirs
                for name in files:
                    if not name.endswith(".md"):
                        continue
                    candidate = folder_path / name
                    rel_file = candidate.relative_to(repo_root).as_posix()
                    if not _is_ignored_rel(rel_file):
                        targets.append(candidate)
    return sorted(set(targets))


def main(argv: list[str] | None = None) -> int:
    """Scan the requested Markdown targets and print a violation summary.

    Parameters
    ----------
    argv : list[str] | None
        Command-line options and paths, or None for process arguments.

    Returns
    -------
    int
        One if any document fails validation, otherwise zero, including an empty scan.
    """
    parser = argparse.ArgumentParser(
        description="Validate Markdown files against GeoSweep documentation hygiene rules."
    )
    parser.add_argument(
        "files",
        nargs="*",
        type=Path,
        help="Optional list of Markdown files or directories (default: scan repo).",
    )
    parser.add_argument(
        "--paths",
        nargs="+",
        type=Path,
        default=None,
        help="Optional list of Markdown files or directories to check.",
    )
    parser.add_argument(
        "--root",
        type=Path,
        default=Path.cwd(),
        help="Repository root path (default: current working directory).",
    )
    parser.add_argument(
        "--strict",
        action="store_true",
        help="Exit with code 1 when any violation is found (default behavior).",
    )
    args = parser.parse_args(argv)

    repo_root = args.root.resolve()
    target_paths = list(args.files) + (list(args.paths) if args.paths else [])
    md_files = collect_markdown_files(target_paths, repo_root)
    if not md_files:
        print("OK: No Markdown files to check.")
        return 0

    all_errors: list[str] = []
    for md_file in md_files:
        all_errors.extend(check_markdown_file(md_file, repo_root=repo_root))

    if all_errors:
        for err in all_errors:
            print(err, file=sys.stderr)
        print(
            f"FAILED: {len(all_errors)} documentation hygiene violation(s) across {len(md_files)} file(s).",
            file=sys.stderr,
        )
        return 1

    print(f"OK: Checked {len(md_files)} Markdown file(s) with 0 violations.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
