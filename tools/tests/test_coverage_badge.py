"""Check JaCoCo report parsing and coverage badge output."""

from __future__ import annotations

import importlib.util
import json
from pathlib import Path
import tempfile
import unittest
import xml.etree.ElementTree as ET

REPO_ROOT = Path(__file__).resolve().parents[2]
SCRIPT_PATH = REPO_ROOT / "tools" / "builders" / "build_coverage_badge.py"

SPEC = importlib.util.spec_from_file_location("build_coverage_badge", SCRIPT_PATH)
assert SPEC is not None and SPEC.loader is not None
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)


def _sample_xml(line_covered: int, line_missed: int) -> str:
    """Return a small JaCoCo fixture with top-level and nested counters.

    Parameters
    ----------
    line_covered : int
        Number of covered lines in the top-level report.
    line_missed : int
        Number of missed lines in the top-level report.

    Returns
    -------
    str
        JaCoCo XML document used by coverage badge tests.
    """
    return f"""<?xml version="1.0" encoding="UTF-8"?>
<report name="merged">
  <package name="com/example">
    <counter type="LINE" missed="999" covered="1"/>
  </package>
  <counter type="INSTRUCTION" missed="20" covered="80"/>
  <counter type="BRANCH" missed="15" covered="35"/>
  <counter type="LINE" missed="{line_missed}" covered="{line_covered}"/>
  <counter type="METHOD" missed="2" covered="8"/>
  <counter type="CLASS" missed="0" covered="5"/>
</report>
"""


class CoverageBadgeTest(unittest.TestCase):
    """Check coverage totals, badge rendering, and invalid input handling."""

    def test_reads_top_level_counters_only_and_writes_valid_svg_json_summary(self) -> None:
        """Verify reads top level counters only and writes valid svg json summary."""
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            xml_path = tmp_path / "report.xml"
            svg_path = tmp_path / "out" / "coverage.svg"
            json_path = tmp_path / "out" / "coverage.json"
            summary_path = tmp_path / "summary.md"
            xml_path.write_text(_sample_xml(837, 163), encoding="utf-8")

            rc = MODULE.main(
                [
                    "--xml",
                    str(xml_path),
                    "--out",
                    str(svg_path),
                    "--json-out",
                    str(json_path),
                    "--summary-out",
                    str(summary_path),
                ]
            )
            self.assertEqual(0, rc)

            svg_text = svg_path.read_text(encoding="utf-8")
            root = ET.fromstring(svg_text)  # noqa: S314 - test fixture is generated locally
            self.assertEqual("coverage: 83.7%", root.attrib["aria-label"])
            self.assertIn("#10B981", svg_text)
            self.assertIn("83.7%", svg_text)

            payload = json.loads(json_path.read_text(encoding="utf-8"))
            self.assertEqual(837, payload["lineCovered"])
            self.assertEqual(163, payload["lineMissed"])
            self.assertEqual(83.7, payload["linePercent"])
            self.assertEqual(70.0, payload["branchPercent"])
            self.assertEqual(80.0, payload["instructionPercent"])

            summary = summary_path.read_text(encoding="utf-8")
            self.assertIn("| Line | 837 | 1,000 | **83.7%** |", summary)
            self.assertIn("| Branch | 35 | 50 | **70.0%** |", summary)

    def test_color_thresholds(self) -> None:
        """Verify color thresholds."""
        self.assertEqual("#10B981", MODULE.pick_badge_color(80.0))
        self.assertEqual("#10B981", MODULE.pick_badge_color(97.1))
        self.assertEqual("#F59E0B", MODULE.pick_badge_color(79.9))
        self.assertEqual("#F59E0B", MODULE.pick_badge_color(60.0))
        self.assertEqual("#EF4444", MODULE.pick_badge_color(59.9))
        self.assertEqual("#EF4444", MODULE.pick_badge_color(0.0))

    def test_missing_or_empty_line_counter_raises(self) -> None:
        """Verify missing or empty line counter raises."""
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            missing_xml = tmp_path / "missing.xml"
            missing_xml.write_text('<report name="empty"></report>', encoding="utf-8")
            with self.assertRaises(ValueError):
                MODULE.main(["--xml", str(missing_xml), "--out", str(tmp_path / "a.svg")])

            zero_xml = tmp_path / "zero.xml"
            zero_xml.write_text(_sample_xml(0, 0), encoding="utf-8")
            with self.assertRaises(ValueError):
                MODULE.main(["--xml", str(zero_xml), "--out", str(tmp_path / "b.svg")])

            with self.assertRaises(FileNotFoundError):
                MODULE.main(["--xml", str(tmp_path / "nope.xml"), "--out", str(tmp_path / "c.svg")])

    def test_escapes_xml_special_characters_in_label(self) -> None:
        """Verify escapes xml special characters in label."""
        svg = MODULE.render_badge_svg("a<b&c", "90.0%", "#10B981")
        root = ET.fromstring(svg)  # noqa: S314 - test fixture is generated locally
        self.assertEqual("a<b&c: 90.0%", root.attrib["aria-label"])


if __name__ == "__main__":
    unittest.main()
