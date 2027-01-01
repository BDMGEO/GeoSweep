#!/usr/bin/env python3
"""Validate changelog JSON, evidence records, and rendered Markdown.

The module enforces I-JSON parsing, metric arithmetic, schema constraints, and
deterministic Markdown drift checks.
"""

from __future__ import annotations

import argparse
import datetime as dt
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys

# Changelog and evidence structures come from external JSON schema documents.
from typing import Any, NoReturn

SEMVER_RE = re.compile(
    r"^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)"
    r"(?:-((?:0|[1-9]\d*|\d*[a-zA-Z-][0-9a-zA-Z-]*)"
    r"(?:\.(?:0|[1-9]\d*|\d*[a-zA-Z-][0-9a-zA-Z-]*))*))?"
    r"(?:\+([0-9a-zA-Z-]+(?:\.[0-9a-zA-Z-]+)*))?$"
)
CHANGE_ID_RE = re.compile(r"^chg_[0-9a-f]{12,40}$")
ENTRY_ID_RE = re.compile(r"^chg_[0-9a-f]{12,40}-[0-9]{2,3}$")
HEADING_RE = re.compile(r"^[^:\n]+[^:.\n]$")
HEX_SHA_RE = re.compile(r"^[0-9a-f]{8,64}$")
ALLOWED_SECTIONS = {"Fixes", "Changes", "Improvements", "Security", "Breaking Changes"}
ALLOWED_KAC = {"Added", "Changed", "Deprecated", "Removed", "Fixed", "Security"}


def _reject_dup_keys(pairs: list[tuple[str, Any]]) -> dict[str, Any]:
    """Build a JSON object while rejecting repeated keys.

    Parameters
    ----------
    pairs : list[tuple[str, Any]]
        Key and value pairs supplied by the JSON decoder.

    Returns
    -------
    dict[str, Any]
        Object assembled from unique keys.

    Raises
    ------
    ValueError
        If a key occurs more than once.
    """
    out: dict[str, Any] = {}
    for k, v in pairs:
        if k in out:
            raise ValueError(f"Duplicate JSON key {k!r} violates I-JSON (RFC 7493).")
        out[k] = v
    return out


def _reject_non_finite(val: str) -> NoReturn:
    """Reject a non-finite constant during JSON decoding.

    Parameters
    ----------
    val : str
        Non-finite token reported by the JSON decoder.

    Raises
    ------
    ValueError
        Always, because I-JSON does not permit non-finite numbers.
    """
    raise ValueError(f"Non-finite JSON constant {val!r} violates I-JSON (RFC 7493).")


def load_strict_json(path: Path) -> Any:  # noqa: ANN401 - decoded JSON shape depends on its schema
    """Load UTF-8 JSON while enforcing unique keys and finite numbers.

    Parameters
    ----------
    path : pathlib.Path
        File to decode.

    Returns
    -------
    Any
        Decoded JSON value.

    Raises
    ------
    OSError
        If the file cannot be read.
    UnicodeDecodeError
        If the file is not valid UTF-8.
    json.JSONDecodeError
        If the file is malformed JSON.
    ValueError
        If the document repeats a key or contains a non-finite number.
    """
    return json.loads(
        path.read_text(encoding="utf-8"),
        object_pairs_hook=_reject_dup_keys,
        parse_constant=_reject_non_finite,
    )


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


def parse_semver_key(v: str) -> tuple[int, int, int, int, str]:
    """Convert a SemVer string into sortable version components.

    Parameters
    ----------
    v : str
        Semantic version to parse.

    Returns
    -------
    tuple[int, int, int, int, str]
        Major, minor, patch, release marker, and prerelease identifier.

    Raises
    ------
    AssertionError
        If ``v`` does not match the module's SemVer expression.
    """
    m = SEMVER_RE.match(v)
    assert m is not None  # noqa: S101 - caller checks the same SemVer expression first
    pre = m.group(4)
    return (int(m.group(1)), int(m.group(2)), int(m.group(3)), 0 if pre else 1, pre or "")


def validate_entry(
    entry: dict[str, Any],
    label: str,
    ev_rows: list[dict[str, Any]] | None,
    ev_sha: str,
    verify_evidence: bool,
) -> list[str]:
    """Validate one changelog entry and optionally match its evidence.

    Parameters
    ----------
    entry : dict[str, Any]
        Entry object to validate.
    label : str
        Context label included in diagnostics.
    ev_rows : list[dict[str, Any]] or None
        Signed evidence rows available for metric matching.
    ev_sha : str
        Canonical digest of the evidence rows.
    verify_evidence : bool
        Whether metric records must match the evidence rows and digest.

    Returns
    -------
    list[str]
        Validation diagnostics; an empty list indicates no detected errors.
    """
    errs: list[str] = []
    req = {
        "id",
        "section",
        "kac_section",
        "breaking",
        "heading",
        "description",
        "locations",
        "performance",
        "provenance",
        "recorded_at",
    }
    missing = req - set(entry.keys())
    extra = set(entry.keys()) - req
    if missing:
        errs.append(f"{label}: missing required keys {sorted(missing)}.")
    if extra:
        errs.append(f"{label}: disallowed extra keys {sorted(extra)}.")
    if not isinstance(entry.get("id"), str) or not ENTRY_ID_RE.match(entry["id"]):
        errs.append(f"{label}: invalid entry id {entry.get('id')!r}.")
    if entry.get("section") not in ALLOWED_SECTIONS:
        errs.append(f"{label}: invalid section {entry.get('section')!r}.")
    if entry.get("kac_section") not in ALLOWED_KAC:
        errs.append(f"{label}: invalid kac_section {entry.get('kac_section')!r}.")
    if not isinstance(entry.get("breaking"), bool):
        errs.append(f"{label}: 'breaking' must be boolean.")
    hdg = entry.get("heading", "")
    if not isinstance(hdg, str) or not (2 <= len(hdg) <= 60) or not HEADING_RE.match(hdg):
        errs.append(f"{label}: heading {hdg!r} must be 2-60 chars with no ':' or trailing '.'.")
    desc = entry.get("description", "")
    if not isinstance(desc, str) or len(desc) < 15:
        errs.append(f"{label}: description must be >= 15 chars.")
    locs = entry.get("locations", [])
    if not isinstance(locs, list) or not locs or len(locs) != len(set(locs)):
        errs.append(f"{label}: locations must be a non-empty list of unique strings.")

    prov = entry.get("provenance", {})
    if not isinstance(prov, dict) or not CHANGE_ID_RE.match(str(prov.get("change_id", ""))):
        errs.append(f"{label}: provenance.change_id invalid.")

    perf = entry.get("performance", {})
    if not isinstance(perf, dict) or perf.get("status") not in ("measured", "within_noise", "na"):
        return errs + [f"{label}: invalid performance.status."]

    metrics = perf.get("metrics", [])
    if perf["status"] == "na":
        if not perf.get("na_reason") or len(str(perf["na_reason"])) < 3:
            errs.append(f"{label}: status='na' requires non-empty na_reason.")
        if metrics:
            errs.append(f"{label}: status='na' must not contain metrics.")
    else:
        if not isinstance(metrics, list) or not metrics:
            errs.append(f"{label}: status={perf['status']!r} requires at least one metric record.")
        if not HEX_SHA_RE.match(str(perf.get("evidence_sha256", ""))):
            errs.append(f"{label}: status={perf['status']!r} requires valid evidence_sha256.")
        if perf["status"] == "measured" and not any(
            m.get("statistical_status") in ("SIGNIFICANT", "DETERMINISTIC") for m in metrics
        ):
            errs.append(
                f"{label}: status='measured' contains ONLY NOISE metrics; reclassify as 'within_noise' or omit."
            )
        for m in metrics:
            b, a, pct = float(m["before"]), float(m["after"]), float(m["pct_change"])
            if b != 0:
                calc_pct = ((a - b) / b) * 100.0
                if abs(pct - calc_pct) > 0.05:
                    errs.append(
                        f"{label} [{m['metric']}]: pct_change {pct:+.2f}% != calculated {calc_pct:+.2f}% from {b} -> {a}."
                    )
            if m.get("statistical_status") == "SIGNIFICANT" and (
                m.get("p_value") is None
                or float(m["p_value"]) >= 0.05
                or int(m.get("samples", 0)) < 3
            ):
                errs.append(
                    f"{label} [{m['metric']}]: SIGNIFICANT metric requires p_value < 0.05 and samples >= 3."
                )
            if verify_evidence and ev_rows is not None:
                if ev_sha and not ev_sha.startswith(str(perf.get("evidence_sha256", ""))[:8]):
                    errs.append(
                        f"{label}: evidence_sha256 does not match signed latest.json ({ev_sha[:12]})."
                    )
                hit = next(
                    (
                        r
                        for r in ev_rows
                        if r["location"] == m["location"]
                        and r["metric"] == m["metric"]
                        and abs(float(r["pct_change"]) - pct) <= 0.05
                    ),
                    None,
                )
                if hit is None:
                    errs.append(
                        f"{label} [{m['location']}/{m['metric']}]: metric not found in signed evidence ledger."
                    )
    return errs


def optional_jsonschema_check(doc: dict[str, Any], schema_path: Path) -> list[str]:
    """Validate a document with jsonschema when the dependency is installed.

    Parameters
    ----------
    doc : dict[str, Any]
        Decoded document to validate.
    schema_path : pathlib.Path
        Draft 2020-12 schema path.

    Returns
    -------
    list[str]
        Schema diagnostics, or an empty list when the schema file or optional
        ``jsonschema`` package is unavailable.

    Raises
    ------
    json.JSONDecodeError
        If the schema file contains malformed JSON.
    """
    if not schema_path.exists():
        return []
    try:
        from jsonschema import Draft202012Validator, FormatChecker
    except ImportError:
        return []
    schema = json.loads(schema_path.read_text(encoding="utf-8"))
    validator = Draft202012Validator(schema, format_checker=FormatChecker())
    return [
        f"jsonschema [{'/'.join(str(p) for p in e.path) or 'root'}]: {e.message}"
        for e in validator.iter_errors(doc)
    ]


def main() -> int:
    """Validate changelog data, evidence references, and rendered Markdown.

    Returns
    -------
    int
        ``0`` when validation passes, otherwise ``1``.
    """
    p = argparse.ArgumentParser(
        description="Validate CHANGELOG.json, fragments, evidence digests, and Markdown drift."
    )
    p.add_argument("--json-path", type=Path, default=Path("CHANGELOG.json"))
    p.add_argument("--md-path", type=Path, default=Path("CHANGELOG.md"))
    p.add_argument("--fragments-dir", type=Path, default=Path("changelog.d"))
    p.add_argument("--evidence", type=Path)
    p.add_argument(
        "--change-id", help="Scope strict evidence ledger matching to entries with this Change-Id."
    )
    p.add_argument(
        "--receipt", type=Path, help="Optional changelog-receipt.json to extract active change_id."
    )
    p.add_argument("--check-drift", action="store_true")
    p.add_argument("--profile", choices=("fci", "kac2"), default=None)
    args = p.parse_args()

    errors: list[str] = []
    target_cid = args.change_id
    if not target_cid and args.receipt and args.receipt.exists():
        try:
            target_cid = load_strict_json(args.receipt).get("change_id")
        except Exception as exc:
            errors.append(f"Invalid receipt JSON {args.receipt}: {exc}")

    ev_rows: list[dict[str, Any]] | None = None
    ev_sha = ""
    if args.evidence:
        if not args.evidence.exists():
            errors.append(f"Evidence file not found: {args.evidence}")
        else:
            try:
                ev_doc = load_strict_json(args.evidence)
                ev_rows = ev_doc.get("results", [])
                ev_sha = canonical_digest(ev_rows)
                if ev_doc.get("sha256") != ev_sha:
                    errors.append("Evidence ledger SHA-256 mismatch (tampered).")
            except Exception as exc:
                errors.append(f"Invalid evidence JSON: {exc}")

    schema_dir = Path(__file__).resolve().parent.parent / "schemas"
    if args.json_path.exists():
        try:
            doc = load_strict_json(args.json_path)
        except Exception as exc:
            print(
                f"CHANGELOG VALIDATION FAILED:\n  - Failed to parse {args.json_path}: {exc}",
                file=sys.stderr,
            )
            return 1
        errors.extend(optional_jsonschema_check(doc, schema_dir / "changelog.schema.json"))
        if doc.get("schema_version") != "1.0.0":
            errors.append(f"Unsupported schema_version: {doc.get('schema_version')!r}.")
        seen_ids: set[str] = set()
        unrel_entries = doc.get("unreleased", {}).get("entries", [])
        measured_unrel_count = sum(
            1
            for e in unrel_entries
            if e.get("performance", {}).get("status") in ("measured", "within_noise")
        )
        for idx, e in enumerate(unrel_entries, 1):
            if e.get("id") in seen_ids:
                errors.append(f"Duplicate entry id {e.get('id')!r}.")
            seen_ids.add(str(e.get("id")))
            e_cid = e.get("provenance", {}).get("change_id")
            e_sha = str(e.get("performance", {}).get("evidence_sha256") or "")
            verify_ev = bool(ev_rows) and (
                (target_cid is not None and e_cid == target_cid)
                or (
                    target_cid is None
                    and (
                        measured_unrel_count <= 1 or (bool(e_sha) and ev_sha.startswith(e_sha[:8]))
                    )
                )
            )
            errors.extend(
                validate_entry(e, f"unreleased[{idx}]", ev_rows, ev_sha, verify_evidence=verify_ev)
            )

        today = dt.date.today()
        prev_ver: tuple[int, int, int, int, str] | None = None
        seen_vers: set[str] = set()
        for r_idx, rel in enumerate(doc.get("releases", []), 1):
            ver = rel.get("version", "")
            if ver in seen_vers:
                errors.append(f"Duplicate release version {ver!r}.")
            seen_vers.add(ver)
            if not SEMVER_RE.match(ver):
                errors.append(f"Release #{r_idx}: invalid SemVer {ver!r}.")
            else:
                vt = parse_semver_key(ver)
                if prev_ver is not None and vt >= prev_ver:
                    errors.append(f"Release {ver} is not in strictly descending SemVer order.")
                prev_ver = vt
            d_str = rel.get("date", "")
            try:
                d_val = dt.date.fromisoformat(d_str)
                if d_val > today:
                    errors.append(f"Release {ver}: date {d_str} is in the future.")
            except ValueError:
                errors.append(f"Release {ver}: invalid calendar ISO date {d_str!r}.")
            for e_idx, e in enumerate(rel.get("entries", []), 1):
                if e.get("id") in seen_ids:
                    errors.append(f"Duplicate entry id {e.get('id')!r} in release {ver}.")
                seen_ids.add(str(e.get("id")))
                errors.extend(
                    validate_entry(e, f"release[{ver}][{e_idx}]", None, "", verify_evidence=False)
                )

    if args.fragments_dir and args.fragments_dir.exists():
        frag_files = sorted(args.fragments_dir.glob("*.json"))
        for fp in frag_files:
            try:
                fdoc = load_strict_json(fp)
            except Exception as exc:
                errors.append(f"Invalid fragment JSON {fp.name}: {exc}")
                continue
            errors.extend(optional_jsonschema_check(fdoc, schema_dir / "fragment.schema.json"))
            for idx, e in enumerate(fdoc.get("entries", []), 1):
                f_cid = e.get("provenance", {}).get("change_id")
                f_sha = str(e.get("performance", {}).get("evidence_sha256") or "")
                verify_ev = bool(ev_rows) and (
                    (target_cid is not None and f_cid == target_cid)
                    or (
                        target_cid is None
                        and (len(frag_files) == 1 or (bool(f_sha) and ev_sha.startswith(f_sha[:8])))
                    )
                )
                errors.extend(
                    validate_entry(
                        e, f"{fp.name}[{idx}]", ev_rows, ev_sha, verify_evidence=verify_ev
                    )
                )

    if args.check_drift and args.json_path.exists():
        mgr = Path(__file__).resolve().parent / "changelog_manager.py"
        cmd = [
            sys.executable or "python3",
            str(mgr),
            "--json-path",
            str(args.json_path),
            "--md-path",
            str(args.md_path),
            "--check-drift",
        ]
        if args.profile:
            cmd.extend(["--profile", args.profile])
        proc = subprocess.run(cmd, text=True, capture_output=True)
        if proc.returncode != 0:
            errors.append(proc.stderr.strip() or "CHANGELOG.md drifted from CHANGELOG.json.")

    if errors:
        print("CHANGELOG VALIDATION FAILED:", file=sys.stderr)
        for err in errors:
            print(f"  - {err}", file=sys.stderr)
        return 1
    print("CHANGELOG VALIDATION PASSED.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
