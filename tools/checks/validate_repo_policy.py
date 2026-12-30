#!/usr/bin/env python3
"""Validate GeoSweep editorial, QA-matrix, catalog, and agent-doc integrity rules.

Replaces repetitive prose checklists in AGENTS.md and .agents/01..06 with
deterministic checks runnable locally and in CI.
"""

from __future__ import annotations

import csv
import re
import sys
from pathlib import Path

PUBLIC_DOC_FILES = (
    "README.md",
    "PRIVACY.md",
    "SECURITY.md",
    "CONTRIBUTING.md",
    "THIRD_PARTY_NOTICES.md",
)

# Historical snapshot / audit registers are allowed to quote retired terms.
EXCLUDED_DOCS = {
    "docs/AGENTS.md",
    "docs/findings.md",
    "docs/SITE_UPDATE_CHECKLIST.md",
}

BANNED_PUBLIC_DOC_PATTERNS: tuple[tuple[str, re.Pattern[str]], ...] = (
    ("EncryptedSharedPreferences", re.compile(r"\bEncryptedSharedPreferences\b")),
    ("f=covjson", re.compile(r"f=covjson", re.IGNORECASE)),
    ("MapLibre 11.5.2", re.compile(r"MapLibre\s+11\.5\.2", re.IGNORECASE)),
    ("Car App 1.4.0", re.compile(r"Car\s+App\s+1\.4\.0", re.IGNORECASE)),
    ("v0.1.0-draft", re.compile(r"v?0\.1\.0-draft", re.IGNORECASE)),
    ("license undecided", re.compile(r"license\s+undecided", re.IGNORECASE)),
    ("OLED flagships", re.compile(r"OLED\s+flagships", re.IGNORECASE)),
    ("bdmgeo.github.io", re.compile(r"bdmgeo\.github\.io", re.IGNORECASE)),
    ("targetSdk 35", re.compile(r"targetSdk\s*=?\s*35\b")),
    ("OGC API Tiles (missing spaced hyphen)", re.compile(r"OGC\s+API(?:\s+|-)(?:Tiles|EDR)\b")),
    ("single-module claim (repo has :core and :app)", re.compile(r"\bsingle[- ]module\b|\bSingle\s+`:app`", re.IGNORECASE)),
)

AGENT_DOC_PATH_RE = re.compile(
    r"`((?:\.agents|\.github/workflows|docs|tools)/[A-Za-z0-9_./-]+\.(?:md|yml|yaml|py|csv|ps1))`"
)

UTF8_BOM = b"\xef\xbb\xbf"


def strip_fenced_and_inline_code_for_terms(text: str) -> str:
    """Keep inline code for exact technical tokens, strip fenced code blocks."""
    return re.sub(r"```.*?```", "", text, flags=re.S)


def check_public_doc_terms(repo_root: Path, errors: list[str]) -> int:
    targets: list[Path] = []
    for rel in PUBLIC_DOC_FILES:
        path = repo_root / rel
        if path.is_file():
            targets.append(path)
    docs_dir = repo_root / "docs"
    if docs_dir.is_dir():
        for path in sorted(docs_dir.rglob("*.md")):
            rel = path.relative_to(repo_root).as_posix()
            if rel not in EXCLUDED_DOCS:
                targets.append(path)
    site_docs = repo_root / "site" / "docs"
    if site_docs.is_dir():
        targets.extend(sorted(site_docs.rglob("*.md")))

    for path in targets:
        rel = path.relative_to(repo_root).as_posix()
        text = strip_fenced_and_inline_code_for_terms(path.read_text(encoding="utf-8"))
        for label, pattern in BANNED_PUBLIC_DOC_PATTERNS:
            for match in pattern.finditer(text):
                matched = match.group(0)
                line = text[: match.start()].count("\n") + 1
                errors.append(f"{rel}:{line}: banned/stale pattern '{label}' matched '{matched}'")
    return len(targets)


def check_qa_matrix_parity(repo_root: Path, errors: list[str]) -> int:
    matrix_path = repo_root / "docs" / "QA_TEST_MATRIX.csv"
    if not matrix_path.is_file():
        errors.append("docs/QA_TEST_MATRIX.csv is missing")
        return 0
    rows_by_id: dict[str, dict[str, str]] = {}
    with matrix_path.open("r", encoding="utf-8", newline="") as handle:
        for row in csv.DictReader(handle):
            rows_by_id[row["Test ID"].strip()] = row

    required_checks = [
        ("QA-05", "API 30+", "Android Auto minimum must stay API 30+"),
        ("QA-07", ">= 10 min", "STALE threshold must stay >= 10 min"),
        ("QA-16", "Android Keystore AES-GCM", "Credential storage must stay Android Keystore AES-GCM"),
        ("QA-19a", "ENFORCE_CAR_PARK_GATE=true", "play flavor must enforce park gate"),
        ("QA-19b", "ENFORCE_CAR_PARK_GATE=false", "sideload flavor must keep playback unlocked"),
    ]
    for test_id, row in rows_by_id.items():
        combined = " ".join(str(v) for v in row.values() if v is not None)
        if "EncryptedSharedPreferences" in combined:
            errors.append(f"docs/QA_TEST_MATRIX.csv:{test_id}: must not reference EncryptedSharedPreferences")
        if re.search(r">\s*25\s*min", combined):
            errors.append(f"docs/QA_TEST_MATRIX.csv:{test_id}: legacy > 25 min stale threshold detected")
    for test_id, needle, message in required_checks:
        row = rows_by_id.get(test_id)
        if not row:
            errors.append(f"docs/QA_TEST_MATRIX.csv: missing required row {test_id}")
            continue
        combined = " ".join(str(v) for v in row.values() if v is not None)
        if needle not in combined:
            errors.append(f"docs/QA_TEST_MATRIX.csv:{test_id}: {message} (expected '{needle}')")
    return len(rows_by_id)


def check_catalog_no_bom(repo_root: Path, errors: list[str]) -> None:
    catalog_path = repo_root / "app" / "src" / "main" / "assets" / "default_ogc_catalog.json"
    if not catalog_path.is_file():
        errors.append("app/src/main/assets/default_ogc_catalog.json is missing")
        return
    raw = catalog_path.read_bytes()
    if raw.startswith(UTF8_BOM):
        errors.append("app/src/main/assets/default_ogc_catalog.json must be UTF-8 without BOM")


def check_agent_doc_references(repo_root: Path, errors: list[str]) -> int:
    agent_files: list[Path] = []
    for rel in ("AGENTS.md", "docs/AGENTS.md"):
        p = repo_root / rel
        if p.is_file():
            agent_files.append(p)
    agents_dir = repo_root / ".agents"
    if agents_dir.is_dir():
        agent_files.extend(sorted(agents_dir.rglob("*.md")))

    checked_refs = 0
    for path in agent_files:
        rel = path.relative_to(repo_root).as_posix()
        text = path.read_text(encoding="utf-8")
        for match in AGENT_DOC_PATH_RE.finditer(text):
            ref = match.group(1)
            checked_refs += 1
            if not (repo_root / ref).exists():
                line = text[: match.start()].count("\n") + 1
                errors.append(f"{rel}:{line}: referenced path does not exist: {ref}")
    return checked_refs


def validate_repo(repo_root: Path) -> tuple[list[str], dict[str, int]]:
    errors: list[str] = []
    public_docs = check_public_doc_terms(repo_root, errors)
    qa_rows = check_qa_matrix_parity(repo_root, errors)
    check_catalog_no_bom(repo_root, errors)
    agent_refs = check_agent_doc_references(repo_root, errors)
    stats = {
        "public_docs": public_docs,
        "qa_rows": qa_rows,
        "agent_refs": agent_refs,
        "errors": len(errors),
    }
    return errors, stats


def main() -> int:
    repo_root = Path(__file__).resolve().parent.parent.parent
    errors, stats = validate_repo(repo_root)
    print(
        "Repo policy summary: "
        f"public_docs={stats['public_docs']}, "
        f"qa_rows={stats['qa_rows']}, "
        f"agent_refs={stats['agent_refs']}, "
        f"errors={stats['errors']}"
    )
    if errors:
        for err in errors:
            print(f"ERROR: {err}")
        return 1
    print("PASS: All repo policy checks succeeded.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
