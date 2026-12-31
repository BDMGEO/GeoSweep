#!/usr/bin/env python3
"""Validate structured commit messages and emit changelog handoffs.

The module checks evidence-backed performance claims and writes the contract
consumed by the changelog manager.
"""

from __future__ import annotations

import argparse
from datetime import UTC, datetime
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys

# Evidence rows are external JSON records with format-specific fields.
from typing import Any

CONVENTIONAL_TYPES = {
    "feat",
    "fix",
    "perf",
    "refactor",
    "docs",
    "style",
    "test",
    "build",
    "ci",
    "chore",
    "revert",
}
HEADER_RE = re.compile(
    r"^(?P<type>[a-z]+)(?:\((?P<scope>[a-z0-9][a-z0-9._/-]*)\))?(?P<breaking>!)?: (?P<subject>.+)$"
)
SECTION_RE = re.compile(r"^(Fixes|Changes|Improvements|Security|Breaking Changes):$")
BULLET_RE = re.compile(r"^- (?P<heading>[^:\n]{2,60}): (?P<desc>.+)$")
TRAILER_RE = re.compile(r"^(BREAKING CHANGE|BREAKING-CHANGE|[A-Za-z][A-Za-z0-9-]*): (.+)$")
PCT_RE = re.compile(r"(?<![A-Za-z0-9_.])([+-]?\d+(?:\.\d+)?)%")
SHA_RE = re.compile(r"sha256:([0-9a-f]{8,64})")
CHANGE_ID_RE = re.compile(r"^chg_[0-9a-f]{12,40}$")
LOC_RE = re.compile(r"`([^`]+)`")
PERF_SPLIT_RE = re.compile(r"\bPerformance:\s*(.+)$", flags=re.IGNORECASE)
NA_REASON_RE = re.compile(r"^N/A(?:\s*\((.+)\))?$", flags=re.IGNORECASE)
NOISE_MARKERS = ("within noise", "noise floor", "not statistically significant")


def canonical_digest(obj: object) -> str:
    """Hash a JSON-compatible value using canonical compact serialization.

    Parameters
    ----------
    obj : object
        JSON-compatible value to serialize.

    Returns
    -------
    str
        Lowercase hexadecimal SHA-256 digest.
    """
    return hashlib.sha256(
        json.dumps(obj, sort_keys=True, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
    ).hexdigest()


def load_verified_evidence(path: Path) -> tuple[list[dict[str, Any]], str, list[str]]:
    """Read evidence rows and verify their canonical SHA-256 digest.

    Parameters
    ----------
    path : pathlib.Path
        Evidence JSON file to read.

    Returns
    -------
    tuple[list[dict[str, Any]], str, list[str]]
        Parsed result rows, computed digest, and any validation diagnostics.
        On failure, rows and digest are empty.
    """
    try:
        doc = json.loads(path.read_text(encoding="utf-8"))
    except Exception as exc:
        return [], "", [f"Failed to read evidence JSON {path}: {exc}"]
    results = doc.get("results")
    if not isinstance(results, list):
        return [], "", ["Evidence JSON missing 'results' array."]
    computed = canonical_digest(results)
    if doc.get("sha256", "") != computed:
        return (
            [],
            "",
            [
                f"Evidence SHA-256 mismatch (tampered): recorded={doc.get('sha256', '')[:12]!r}, computed={computed[:12]!r}."
            ],
        )
    return results, computed, []


def match_and_check_percentages(
    label: str,
    text: str,
    rows: list[dict[str, Any]] | None,
    ci_mode: bool,
    tol: float = 0.25,
) -> tuple[list[dict[str, Any]], list[str]]:
    """Match cited percentages to evidence rows and collect validation errors.

    Parameters
    ----------
    label : str
        Human-readable commit bullet label for diagnostics.
    text : str
        Bullet text containing any cited percentage.
    rows : list[dict[str, Any]] or None
        Verified benchmark rows, or ``None`` when evidence is unavailable.
    ci_mode : bool
        Allow percentages without local evidence when running in CI mode.
    tol : float, default=0.25
        Maximum absolute difference between cited and recorded percentage points.

    Returns
    -------
    tuple[list[dict[str, Any]], list[str]]
        Matched metric records and diagnostics for unverified or noisy claims.
    """
    errs: list[str] = []
    matched: list[dict[str, Any]] = []
    matches = list(PCT_RE.finditer(text))
    if not matches:
        return matched, errs
    if "->" not in text and "→" not in text:
        errs.append(f"{label}: cites percentage without raw 'before -> after' baseline values.")
    if rows is None:
        if not ci_mode:
            errs.append(f"{label}: cites percentage without passing --evidence <latest.json>.")
        return matched, errs
    seen_keys: set[tuple[str, str]] = set()
    for m in matches:
        pct = float(m.group(1))
        win = text[m.start() : min(len(text), m.end() + 45)].lower()
        is_noise = any(k in win for k in NOISE_MARKERS)
        cands = [r for r in rows if abs(pct - float(r.get("pct_change", 0.0))) <= tol]
        hit = next(
            (r for r in cands if r.get("location", "").split("::")[0] in text),
            cands[0] if cands else None,
        )
        if hit is None:
            avail = [f"{r['pct_change']:+.2f}% ({r['status']})" for r in rows]
            errs.append(
                f"{label}: UNVERIFIED percentage {pct:+.2f}% not in evidence (within ±{tol}pp). Available: {avail}."
            )
        elif hit.get("status") == "NOISE" and not is_noise:
            errs.append(
                f"{label}: {pct:+.2f}% ({hit.get('location')}/{hit.get('metric')}) is NOISE "
                f"(p={hit.get('p_value')}); omit or label '(..., within noise)'."
            )
        else:
            key = (str(hit["location"]), str(hit["metric"]))
            if key not in seen_keys:
                seen_keys.add(key)
                matched.append(
                    {
                        "location": str(hit["location"]),
                        "metric": str(hit["metric"]),
                        "before": float(hit["before_median"]),
                        "after": float(hit["after_median"]),
                        "unit": str(hit["unit"]),
                        "direction": str(hit["direction"]),
                        "pct_change": float(hit["pct_change"]),
                        "factor": float(hit["factor"]),
                        "statistical_status": str(hit["status"]),
                        "samples": int(hit.get("n_after", 1)),
                        "p_value": hit.get("p_value"),
                        "welch_p_value": hit.get("welch_p_value"),
                        "cliffs_delta": hit.get("cliffs_delta"),
                        "cv_before_pct": float(hit.get("cv_before_pct", 0.0)),
                        "tool": str(hit.get("tool", "generic")),
                    }
                )
    return matched, errs


def git_output(cmd: list[str]) -> str:
    """Return stripped Git command output, or an empty string on failure.

    Parameters
    ----------
    cmd : list[str]
        Git command arguments.

    Returns
    -------
    str
        Standard output with surrounding whitespace removed.
    """
    try:
        return subprocess.check_output(cmd, text=True, stderr=subprocess.DEVNULL).strip()
    except Exception:
        return ""


def generate_change_id(seed: str = "") -> str:
    """Generate a deterministic identifier from the index, HEAD, and seed.

    Parameters
    ----------
    seed : str, default=""
        Extra value incorporated into the digest.

    Returns
    -------
    str
        Lowercase ``chg_`` identifier containing twelve hexadecimal digits.
    """
    raw = f"{git_output(['git', 'write-tree'])}:{git_output(['git', 'rev-parse', 'HEAD'])}:{seed}"
    return "chg_" + hashlib.sha256(raw.encode("utf-8")).hexdigest()[:12]


def parse_and_validate_commit(
    msg: str,
    evidence_rows: list[dict[str, Any]] | None = None,
    evidence_sha: str = "",
    ci_mode: bool = False,
    max_header: int = 72,
    max_line: int = 100,
) -> tuple[dict[str, Any], list[str]]:
    """Parse a commit message into changelog entries and report violations.

    Parameters
    ----------
    msg : str
        Full commit message text.
    evidence_rows : list[dict[str, Any]] or None, default=None
        Verified benchmark rows used to check percentage claims.
    evidence_sha : str, default=""
        Canonical digest for the supplied evidence rows.
    ci_mode : bool, default=False
        Permit evidence-free percentage validation in CI mode.
    max_header : int, default=72
        Maximum permitted header length.
    max_line : int, default=100
        Maximum permitted body line length.

    Returns
    -------
    tuple[dict[str, Any], list[str]]
        Parsed commit metadata and changelog entries, followed by diagnostics.
    """
    errors: list[str] = []
    lines = msg.rstrip("\n").splitlines()
    parsed: dict[str, Any] = {
        "header": "",
        "type": "",
        "scope": "",
        "breaking": False,
        "subject": "",
        "change_id": "",
        "entries": [],
        "trailers": {},
    }
    if not lines:
        return parsed, ["Commit message is empty."]
    header = lines[0]
    parsed["header"] = header
    if header.startswith(("Merge ", 'Revert "', "fixup! ", "squash! ")):
        return parsed, []

    hm = HEADER_RE.match(header)
    if not hm:
        errors.append(f"Header violates Conventional Commits 1.0.0: {header!r}")
    else:
        parsed.update(
            {
                "type": hm.group("type"),
                "scope": hm.group("scope") or "",
                "breaking": bool(hm.group("breaking")),
                "subject": hm.group("subject"),
            }
        )
        if hm.group("type") not in CONVENTIONAL_TYPES:
            errors.append(f"Unknown commit type {hm.group('type')!r}.")
        if len(header) > max_header:
            errors.append(f"Header length {len(header)} exceeds {max_header} chars.")
        if header.endswith("."):
            errors.append("Header must not end with a trailing period.")

    if len(lines) < 3 or lines[1].strip() != "":
        return parsed, errors + ["Separate commit header and body with exactly one blank line."]

    for idx, line in enumerate(lines, 1):
        if line.startswith("#"):
            errors.append(
                f"Line {idx} starts with '#' ({line[:30]!r}); Git strips '#' on interactive amend/rebase. "
                f"Use plain 'Fixes:'/'Changes:'/'Improvements:'."
            )

    trailer_lines: list[str] = []
    body_end = len(lines)
    i = len(lines) - 1
    while i >= 2 and lines[i].strip() != "":
        if TRAILER_RE.match(lines[i]):
            trailer_lines.append(lines[i])
            i -= 1
        else:
            trailer_lines = []
            break
    if trailer_lines and i >= 1 and lines[i].strip() == "":
        body_end = i
        trailer_lines.reverse()
    else:
        trailer_lines = []

    for tl in trailer_lines:
        tm = TRAILER_RE.match(tl)
        if tm:
            parsed["trailers"].setdefault(tm.group(1), []).append(tm.group(2).strip())

    cids = parsed["trailers"].get("Change-Id", [])
    if not cids:
        errors.append(
            "Missing required 'Change-Id: chg_<12-hex>' trailer for amend/rebase-safe changelog provenance."
        )
        change_id = generate_change_id(header)
    elif not CHANGE_ID_RE.match(cids[0]):
        errors.append(
            f"Invalid Change-Id trailer {cids[0]!r}; expected 'chg_<12-40 lowercase hex>'."
        )
        change_id = cids[0]
    else:
        change_id = cids[0]
    parsed["change_id"] = change_id

    body_lines = lines[2:body_end]
    for idx, line in enumerate(body_lines, 3):
        if len(line) > max_line and "http://" not in line and "https://" not in line:
            errors.append(f"Body line {idx} exceeds {max_line} chars ({len(line)} chars).")

    sections_seen: dict[str, int] = {}
    cur_sec: str | None = None
    raw_entries: list[list[str]] = []
    cur_entry: list[str] | None = None
    for idx, raw in enumerate(body_lines, 3):
        line = raw.rstrip()
        if not line:
            continue
        sm = SECTION_RE.match(line)
        if sm:
            sec = sm.group(1)
            if sec in sections_seen:
                errors.append(f"Duplicate section '{sec}:' at line {idx}.")
            sections_seen[sec] = 0
            cur_sec, cur_entry = sec, None
            continue
        if line.startswith("- "):
            if cur_sec is None:
                errors.append(
                    f"Line {idx}: bullet appears before any Fixes:/Changes:/Improvements: section."
                )
                continue
            bm = BULLET_RE.match(line)
            if not bm:
                errors.append(
                    f"Line {idx}: bullet must match '- <Concise Heading (2-60 chars)>: <Description>'."
                )
                continue
            sections_seen[cur_sec] += 1
            cur_entry = [cur_sec, bm.group("heading").strip(), bm.group("desc").strip()]
            raw_entries.append(cur_entry)
        elif line.startswith("  ") and cur_entry is not None:
            cur_entry[2] += " " + line.strip()
        else:
            errors.append(
                f"Line {idx}: unexpected line outside section/bullet/continuation format: {line!r}"
            )

    if not sections_seen:
        errors.append(
            "Commit body must contain at least one section: Fixes:, Changes:, or Improvements:."
        )
    for sec, cnt in sections_seen.items():
        if cnt == 0:
            errors.append(f"Section '{sec}:' has no bullets; omit empty sections.")

    any_pct = False
    now_iso = datetime.now(UTC).strftime("%Y-%m-%dT%H:%M:%SZ")
    for seq, (sec, heading, full_desc) in enumerate(raw_entries, 1):
        label = f"Commit [{sec} -> {heading}]"
        if heading.endswith("."):
            errors.append(f"{label}: heading must not end with a period.")
        if len(full_desc.split()) < 6:
            errors.append(f"{label}: description too terse ({len(full_desc.split())} words).")
        if "`" not in full_desc and "/" not in full_desc:
            errors.append(f"{label}: must identify affected location(s) (e.g., `src/module.py`).")
        pm = PERF_SPLIT_RE.search(full_desc)
        if not pm:
            errors.append(
                f"{label}: missing explicit 'Performance: ...' or 'Performance: N/A (...)' clause."
            )
            desc_only, perf_clause = full_desc, "N/A (unspecified)"
        else:
            desc_only = full_desc[: pm.start()].strip()
            perf_clause = pm.group(1).strip().rstrip(".")

        matched_metrics: list[dict[str, Any]] = []
        if PCT_RE.search(full_desc):
            any_pct = True
            matched_metrics, pct_errs = match_and_check_percentages(
                label, full_desc, evidence_rows, ci_mode
            )
            errors.extend(pct_errs)

        na_m = NA_REASON_RE.match(perf_clause)
        if matched_metrics:
            has_sig = any(
                m["statistical_status"] in ("SIGNIFICANT", "DETERMINISTIC") for m in matched_metrics
            )
            perf_obj: dict[str, Any] = {
                "status": "measured" if has_sig else "within_noise",
                "evidence_sha256": evidence_sha or None,
                "metrics": matched_metrics,
            }
        else:
            na_reason = na_m.group(1).strip() if (na_m and na_m.group(1)) else perf_clause
            perf_obj = {
                "status": "na",
                "na_reason": na_reason[:200] if len(na_reason) >= 3 else "no performance impact",
                "metrics": [],
            }

        locs = list(dict.fromkeys(LOC_RE.findall(full_desc)))
        parsed["entries"].append(
            {
                "id": f"{change_id}-{seq:02d}",
                "section": sec,
                "kac_section": {
                    "Fixes": "Fixed",
                    "Changes": "Added" if parsed["type"] == "feat" else "Changed",
                    "Improvements": "Changed",
                    "Security": "Security",
                    "Breaking Changes": "Changed",
                }.get(sec, "Changed"),
                "breaking": parsed["breaking"] or sec == "Breaking Changes",
                "heading": heading,
                "description": desc_only,
                "locations": locs if locs else [parsed["scope"] or "repo"],
                "performance": perf_obj,
                "provenance": {
                    "change_id": change_id,
                    "commit_sha": None,
                    "commit_type": parsed["type"] or None,
                    "commit_scope": parsed["scope"] or None,
                    "ref": (
                        parsed["trailers"].get("Refs") or parsed["trailers"].get("Closes") or [""]
                    )[0],
                },
                "recorded_at": now_iso,
            }
        )

    pe = parsed["trailers"].get("Perf-Evidence", [])
    pd = parsed["trailers"].get("Perf-Delta", [])
    if any_pct:
        if not pe:
            errors.append(
                "Commit cites performance percentages but lacks a 'Perf-Evidence:' trailer."
            )
        else:
            sm = SHA_RE.search(pe[0])
            if not sm:
                errors.append("Perf-Evidence trailer must include 'sha256:<8-64 hex chars>'.")
            elif evidence_sha and not evidence_sha.startswith(sm.group(1)):
                errors.append(
                    f"Perf-Evidence trailer SHA mismatch: expected prefix of {evidence_sha[:12]}."
                )
        if not pd:
            errors.append(
                "Commit cites performance percentages but lacks at least one 'Perf-Delta:' trailer."
            )

    footer_breaking = ("BREAKING CHANGE" in parsed["trailers"]) or (
        "BREAKING-CHANGE" in parsed["trailers"]
    )
    if parsed["breaking"] != footer_breaking:
        errors.append(
            "Breaking change mismatch: require BOTH '!' in header AND 'BREAKING CHANGE:' trailer."
        )

    return parsed, errors


def main() -> int:
    """Validate a commit message and optionally emit the Skill 2 handoff.

    Returns
    -------
    int
        Process exit status; argparse exits for invalid command-line inputs.
    """
    p = argparse.ArgumentParser(
        description="Validate metrics-driven commits and emit Skill 2 handoff JSON."
    )
    p.add_argument("--commit-msg", type=Path, help="Commit message file path (or '-' for stdin).")
    p.add_argument(
        "--gen-change-id",
        action="store_true",
        help="Print a deterministic Change-Id for the staged index.",
    )
    p.add_argument(
        "--evidence", type=Path, help="Path to .perf-evidence/latest.json from perf_compare.py."
    )
    p.add_argument(
        "--emit-handoff",
        type=Path,
        help="Write validated commit-handoff.json contract for Skill 2.",
    )
    p.add_argument(
        "--receipt",
        type=Path,
        help="Optional changelog-receipt.json from Skill 2 to cross-check sync.",
    )
    p.add_argument("--ci-mode", action="store_true")
    p.add_argument("--max-header", type=int, default=72)
    p.add_argument("--max-line", type=int, default=100)
    args = p.parse_args()

    if args.gen_change_id:
        print(generate_change_id())
        return 0
    if not args.commit_msg:
        p.error("Provide --commit-msg <path|-> (or --gen-change-id).")

    errors: list[str] = []
    ev_rows: list[dict[str, Any]] | None = None
    ev_sha = ""
    if args.evidence and args.evidence.exists():
        ev_rows, ev_sha, ev_errs = load_verified_evidence(args.evidence)
        errors.extend(ev_errs)
    elif args.evidence:
        errors.append(f"Evidence file not found: {args.evidence}")

    msg = (
        sys.stdin.read()
        if str(args.commit_msg) == "-"
        else args.commit_msg.read_text(encoding="utf-8")
    )
    parsed, msg_errs = parse_and_validate_commit(
        msg, ev_rows, ev_sha, args.ci_mode, args.max_header, args.max_line
    )
    errors.extend(msg_errs)

    if args.receipt and args.receipt.exists():
        rec = json.loads(args.receipt.read_text(encoding="utf-8"))
        sync_trailers = parsed["trailers"].get("Changelog-Sync", [])
        if not sync_trailers:
            errors.append("Receipt supplied but commit message lacks 'Changelog-Sync:' trailer.")
        elif rec.get("changelog_sync_ref") and rec["changelog_sync_ref"] not in sync_trailers[0]:
            errors.append(
                f"Changelog-Sync trailer ({sync_trailers[0]!r}) does not match Skill 2 receipt ({rec['changelog_sync_ref']!r})."
            )
        if rec.get("change_id") and rec["change_id"] != parsed["change_id"]:
            errors.append(
                f"Receipt change_id ({rec['change_id']}) != commit Change-Id ({parsed['change_id']})."
            )

    if errors:
        print("COMMIT VALIDATION FAILED:", file=sys.stderr)
        for e in errors:
            print(f"  - {e}", file=sys.stderr)
        return 1

    if args.emit_handoff:
        handoff = {
            "schema_version": 1,
            "producer": "writing-metrics-commits",
            "created_at": datetime.now(UTC).strftime("%Y-%m-%dT%H:%M:%SZ"),
            "repo_head_sha": git_output(["git", "rev-parse", "HEAD"]),
            "staged_tree_sha": git_output(["git", "write-tree"]),
            "change_id": parsed["change_id"],
            "commit_header": parsed["header"],
            "commit_type": parsed["type"],
            "commit_scope": parsed["scope"],
            "breaking": parsed["breaking"],
            "perf_evidence_path": str(args.evidence) if args.evidence else None,
            "perf_evidence_sha256": ev_sha or None,
            "entries": parsed["entries"],
            "trailers": parsed["trailers"],
        }
        handoff["handoff_sha256"] = canonical_digest(handoff["entries"])
        args.emit_handoff.parent.mkdir(parents=True, exist_ok=True)
        args.emit_handoff.write_text(
            json.dumps(handoff, indent=2, ensure_ascii=False) + "\n", encoding="utf-8"
        )
        print(
            f"Handoff contract emitted to {args.emit_handoff} (sha256:{handoff['handoff_sha256'][:8]})."
        )

    print("COMMIT VALIDATION PASSED.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
