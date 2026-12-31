#!/usr/bin/env python3
"""Generate a self-hosted shields-style SVG coverage badge from a JaCoCo XML report.

No external services or third-party dependencies are required. Reads the top-level
`<counter>` elements of a JaCoCo XML report (for example, produced by the root
`:jacocoMergedReport` Gradle task) and writes a self-contained SVG badge, plus
optional JSON metadata and a Markdown summary for `$GITHUB_STEP_SUMMARY`.
"""

from __future__ import annotations

import argparse
from collections.abc import Mapping, Sequence
import html
import json
from pathlib import Path
import sys
import xml.etree.ElementTree as ET


def parse_jacoco_counters(xml_path: Path) -> dict[str, tuple[int, int]]:
    """Read direct child counters from the JaCoCo report root.

    Parameters
    ----------
    xml_path : Path
        Local XML report, possibly containing nested module counters.

    Returns
    -------
    dict[str, tuple[int, int]]
        Covered and missed counts keyed by metric. The last named counter wins.

    Raises
    ------
    FileNotFoundError
        The report path does not name a regular file.
    ET.ParseError
        The XML is malformed.
    KeyError
        A named counter omits a count.
    ValueError
        A count cannot be parsed as an integer.
    """
    if not xml_path.is_file():
        raise FileNotFoundError(f"JaCoCo XML report not found: {xml_path}")
    root = ET.parse(xml_path).getroot()  # noqa: S314 - local JaCoCo build output
    counters: dict[str, tuple[int, int]] = {}
    for counter in root.findall("counter"):
        counter_type = counter.attrib.get("type")
        if not counter_type:
            continue
        covered = int(counter.attrib["covered"])
        missed = int(counter.attrib["missed"])
        counters[counter_type] = (covered, missed)
    return counters


def compute_percent(covered: int, missed: int) -> float:
    """Calculate the percentage of covered source lines.

    Parameters
    ----------
    covered : int
        Lines with at least one covered instruction.
    missed : int
        Lines with no covered instructions.

    Returns
    -------
    float
        Unrounded percentage of covered lines.

    Raises
    ------
    ValueError
        The combined line count is zero or negative.
    """
    total = covered + missed
    if total <= 0:
        raise ValueError("JaCoCo LINE counter has zero total lines.")
    return 100.0 * covered / total


def pick_badge_color(line_percent: float) -> str:
    """Select a badge color using the 60 and 80 percent thresholds.

    Parameters
    ----------
    line_percent : float
        Unrounded line coverage as a percentage.

    Returns
    -------
    str
        Hexadecimal emerald, amber, or red fill color.
    """
    if line_percent >= 80.0:
        return "#10B981"  # Emerald
    if line_percent >= 60.0:
        return "#F59E0B"  # Amber
    return "#EF4444"  # Red


def render_badge_svg(label: str, value: str, color: str) -> str:
    """Render a self-contained coverage badge with escaped text.

    Parameters
    ----------
    label : str
        Left-hand caption.
    value : str
        Right-hand coverage text.
    color : str
        Trusted SVG fill value for the measurement.

    Returns
    -------
    str
        SVG markup with an accessible title and text-dependent width.
    """
    safe_label = html.escape(label, quote=True)
    safe_value = html.escape(value, quote=True)
    aria_text = html.escape(f"{label}: {value}", quote=True)

    # Approximate Verdana 11px width with generous horizontal padding so labels never clip.
    label_width = max(56, round(len(label) * 6.8 + 16))
    value_width = max(46, round(len(value) * 6.8 + 14))
    total_width = label_width + value_width
    label_x = label_width / 2.0
    value_x = label_width + value_width / 2.0

    return f"""<svg xmlns="http://www.w3.org/2000/svg" width="{total_width}" height="20" role="img" aria-label="{aria_text}">
  <title>{aria_text}</title>
  <linearGradient id="s" x2="0" y2="100%">
    <stop offset="0" stop-color="#bbb" stop-opacity=".1"/>
    <stop offset="1" stop-opacity=".1"/>
  </linearGradient>
  <clipPath id="r">
    <rect width="{total_width}" height="20" rx="3" fill="#fff"/>
  </clipPath>
  <g clip-path="url(#r)">
    <rect width="{label_width}" height="20" fill="#0F172A"/>
    <rect x="{label_width}" width="{value_width}" height="20" fill="{color}"/>
    <rect width="{total_width}" height="20" fill="url(#s)"/>
  </g>
  <g fill="#fff" text-anchor="middle" font-family="Verdana,Geneva,DejaVu Sans,sans-serif" font-size="11">
    <text aria-hidden="true" x="{label_x:.1f}" y="15" fill="#010101" fill-opacity=".3">{safe_label}</text>
    <text x="{label_x:.1f}" y="14">{safe_label}</text>
    <text aria-hidden="true" x="{value_x:.1f}" y="15" fill="#010101" fill-opacity=".3">{safe_value}</text>
    <text x="{value_x:.1f}" y="14">{safe_value}</text>
  </g>
</svg>
"""


def build_summary_markdown(label: str, counters: Mapping[str, tuple[int, int]]) -> str:
    """Format available JaCoCo counters as a Markdown table.

    Parameters
    ----------
    label : str
        Heading label for the report.
    counters : Mapping[str, tuple[int, int]]
        Covered and missed totals indexed by JaCoCo metric name.

    Returns
    -------
    str
        Heading and table with percentages or n/a for metrics with no observations.
    """
    lines = [
        f"### Unit Test Coverage ({label})",
        "",
        "| Metric | Covered | Total | % |",
        "| :--- | ---: | ---: | ---: |",
    ]
    for key in ("LINE", "BRANCH", "INSTRUCTION", "METHOD", "CLASS"):
        if key not in counters:
            continue
        covered, missed = counters[key]
        total = covered + missed
        pct_text = f"{100.0 * covered / total:.1f}%" if total > 0 else "n/a"
        lines.append(f"| {key.title()} | {covered:,} | {total:,} | **{pct_text}** |")
    return "\n".join(lines) + "\n"


def main(argv: Sequence[str] | None = None) -> int:
    """Write the SVG badge, optional JSON metrics, and optional summary appendix.

    Parameters
    ----------
    argv : Sequence[str] | None
        CLI options, or None to read the process arguments.

    Returns
    -------
    int
        Zero after all requested files have been written.

    Raises
    ------
    ValueError
        The LINE counter is missing, malformed, or has a nonpositive total.
    FileNotFoundError
        The report does not exist.
    SystemExit
        The argument parser displays help or rejects the command line.
    """
    parser = argparse.ArgumentParser(
        description="Build a self-hosted SVG coverage badge from JaCoCo XML."
    )
    parser.add_argument("--xml", required=True, type=Path, help="Path to the JaCoCo XML report.")
    parser.add_argument("--out", required=True, type=Path, help="Output path for the SVG badge.")
    parser.add_argument(
        "--label", default="coverage", help="Left-hand badge label (default: coverage)."
    )
    parser.add_argument(
        "--json-out", type=Path, default=None, help="Optional output path for JSON metrics."
    )
    parser.add_argument(
        "--summary-out",
        type=Path,
        default=None,
        help="Optional Markdown summary file to append to.",
    )
    args = parser.parse_args(argv)

    counters = parse_jacoco_counters(args.xml)
    if "LINE" not in counters:
        raise ValueError(f"Missing top-level LINE counter in JaCoCo XML report: {args.xml}")

    line_cov, line_mis = counters["LINE"]
    line_pct = compute_percent(line_cov, line_mis)
    value_text = f"{line_pct:.1f}%"
    color = pick_badge_color(line_pct)

    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(render_badge_svg(args.label, value_text, color), encoding="utf-8")

    if args.json_out is not None:
        payload: dict[str, object] = {
            "label": args.label,
            "message": value_text,
            "color": color,
            "lineCovered": line_cov,
            "lineMissed": line_mis,
            "lineTotal": line_cov + line_mis,
            "linePercent": round(line_pct, 2),
        }
        for key, prefix in (("BRANCH", "branch"), ("INSTRUCTION", "instruction")):
            if key in counters:
                cov, mis = counters[key]
                tot = cov + mis
                payload[f"{prefix}Covered"] = cov
                payload[f"{prefix}Missed"] = mis
                payload[f"{prefix}Total"] = tot
                payload[f"{prefix}Percent"] = round(100.0 * cov / tot, 2) if tot > 0 else 0.0
        args.json_out.parent.mkdir(parents=True, exist_ok=True)
        args.json_out.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")

    if args.summary_out is not None:
        args.summary_out.parent.mkdir(parents=True, exist_ok=True)
        with args.summary_out.open("a", encoding="utf-8") as fh:
            fh.write(build_summary_markdown(args.label, counters))

    print(f"Wrote {args.out}: {args.label}={value_text} ({line_cov}/{line_cov + line_mis} lines)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
