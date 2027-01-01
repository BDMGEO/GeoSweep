#!/usr/bin/env python3
"""Per-file coverage ratchet check for GeoSweep JaCoCo XML reports.

Modes:
  --update <baseline.json>  Record current per-file line coverage and list of 100%-covered files.
  --check  <baseline.json>  Fail if any previously 100% file drops below 100% or global line/branch drops.
"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import sys
from typing import Any
import xml.etree.ElementTree as ET


def load_report(path: Path) -> tuple[dict[str, tuple[int, int]], dict[str, tuple[int, int]]]:
    """Read per-file coverage from a local JaCoCo report.

    Parameters
    ----------
    path : Path
        Local JaCoCo XML report.

    Returns
    -------
    tuple
        Per-file line and branch counts.
    """
    lines: dict[str, list[int]] = {}
    branches: dict[str, list[int]] = {}
    for pkg in ET.parse(path).iter("package"):  # noqa: S314 - local JaCoCo build output
        pname = pkg.get("name", "")
        for sf in pkg.findall("sourcefile"):
            key = f"{pname}/{sf.get('name', '')}"
            lc, lt = lines.setdefault(key, [0, 0])
            bc, bt = branches.setdefault(key, [0, 0])
            for ln in sf.findall("line"):
                lt += 1
                if int(ln.attrib["ci"]) > 0:
                    lc += 1
                cb = int(ln.attrib.get("cb", "0"))
                mb = int(ln.attrib.get("mb", "0"))
                bt += cb + mb
                bc += cb
            lines[key] = [lc, lt]
            branches[key] = [bc, bt]
    return {k: (v[0], v[1]) for k, v in lines.items() if v[1] > 0}, {
        k: (v[0], v[1]) for k, v in branches.items()
    }


def merge_module_reports(
    prefix: str, paths: list[Path]
) -> tuple[dict[str, tuple[int, int]], dict[str, tuple[int, int]]]:
    """Merge per-line coverage across a module?s flavor reports.

    Parameters
    ----------
    prefix : str
        Module identifier.
    paths : list[Path]
        Local JaCoCo XML reports.

    Returns
    -------
    tuple
        Per-file line and branch counts.
    """
    line_hits: dict[tuple[str, int], bool] = {}
    branch_hits: dict[tuple[str, int], tuple[int, int]] = {}
    for p in paths:
        for pkg in ET.parse(p).iter("package"):  # noqa: S314 - local JaCoCo build output
            pname = pkg.get("name", "")
            for sf in pkg.findall("sourcefile"):
                fkey = f"{prefix}:{pname}/{sf.get('name', '')}"
                for ln in sf.findall("line"):
                    nr = int(ln.attrib["nr"])
                    k = (fkey, nr)
                    line_hits[k] = line_hits.get(k, False) or (int(ln.attrib["ci"]) > 0)
                    cb = int(ln.attrib.get("cb", "0"))
                    mb = int(ln.attrib.get("mb", "0"))
                    if cb + mb > 0:
                        pcb, ptot = branch_hits.get(k, (0, cb + mb))
                        branch_hits[k] = (max(pcb, cb), max(ptot, cb + mb))

    files_l: dict[str, list[int]] = {}
    for (fkey, _), hit in line_hits.items():
        c, t = files_l.setdefault(fkey, [0, 0])
        files_l[fkey] = [c + (1 if hit else 0), t + 1]

    files_b: dict[str, list[int]] = {}
    for (fkey, _), (cb, tot) in branch_hits.items():
        c, t = files_b.setdefault(fkey, [0, 0])
        files_b[fkey] = [c + cb, t + tot]

    return {k: (v[0], v[1]) for k, v in files_l.items()}, {
        k: (v[0], v[1]) for k, v in files_b.items()
    }


def snapshot() -> dict[str, Any]:
    """Collect coverage metrics from the local build reports.

    Returns
    -------
    dict
        Combined coverage metrics and per-file counts.
    """
    core_l, core_b = merge_module_reports(
        "core", [Path("core/build/reports/jacoco/test/jacocoTestReport.xml")]
    )
    app_l, app_b = merge_module_reports(
        "app",
        [
            Path("app/build/reports/jacoco/jacocoPlayDebugReport/jacocoPlayDebugReport.xml"),
            Path(
                "app/build/reports/jacoco/jacocoSideloadDebugReport/jacocoSideloadDebugReport.xml"
            ),
        ],
    )
    all_l = {**core_l, **app_l}
    all_b = {**core_b, **app_b}
    lc = sum(c for c, _ in all_l.values())
    lt = sum(t for _, t in all_l.values())
    bc = sum(c for c, _ in all_b.values())
    bt = sum(t for _, t in all_b.values())
    locked = sorted(k for k, (c, t) in all_l.items() if t > 0 and c == t)
    return {
        "lineCovered": lc,
        "lineTotal": lt,
        "linePercent": round(100.0 * lc / lt, 4) if lt else 0.0,
        "branchCovered": bc,
        "branchTotal": bt,
        "branchPercent": round(100.0 * bc / bt, 4) if bt else 0.0,
        "locked100Files": locked,
        "files": {k: {"covered": c, "total": t} for k, (c, t) in sorted(all_l.items())},
    }


def main() -> int:
    """Update a baseline or check it for coverage regressions.

    Returns
    -------
    int
        Zero when successful, otherwise one.
    """
    parser = argparse.ArgumentParser()
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--update", type=Path)
    group.add_argument("--check", type=Path)
    args = parser.parse_args()

    current = snapshot()
    if args.update:
        args.update.parent.mkdir(parents=True, exist_ok=True)
        args.update.write_text(json.dumps(current, indent=2) + "\n", encoding="utf-8")
        print(
            f"Updated ratchet {args.update}: "
            f"{current['linePercent']:.2f}% lines, {current['branchPercent']:.2f}% branches, "
            f"{len(current['locked100Files'])} files locked at 100%."
        )
        return 0

    baseline = json.loads(args.check.read_text(encoding="utf-8"))
    errors: list[str] = []
    for fkey in baseline.get("locked100Files", []):
        cur = current["files"].get(fkey)
        if cur is None:
            continue  # File deleted or renamed
        if cur["covered"] < cur["total"]:
            errors.append(f"Locked 100% file regressed: {fkey} ({cur['covered']}/{cur['total']})")

    if current["linePercent"] + 1e-6 < baseline["linePercent"]:
        errors.append(
            f"Combined line coverage dropped: {baseline['linePercent']:.2f}% -> {current['linePercent']:.2f}%"
        )
    if current["branchPercent"] + 1e-6 < baseline["branchPercent"]:
        errors.append(
            f"Combined branch coverage dropped: {baseline['branchPercent']:.2f}% -> {current['branchPercent']:.2f}%"
        )

    if errors:
        for err in errors:
            print(f"RATCHET FAIL: {err}", file=sys.stderr)
        return 1

    print(
        f"RATCHET OK: {current['linePercent']:.2f}% lines, {current['branchPercent']:.2f}% branches, "
        f"{len(current['locked100Files'])} files at 100%."
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
