#!/usr/bin/env python3
"""Unit tests for tools/checks/check_docs_hygiene.py."""

from __future__ import annotations

from pathlib import Path
import sys
import tempfile
import unittest

CHECKS_DIR = Path(__file__).resolve().parent.parent / "checks"
if str(CHECKS_DIR) not in sys.path:
    sys.path.insert(0, str(CHECKS_DIR))

from check_docs_hygiene import check_markdown_file, collect_markdown_files  # noqa: E402


class DocsHygieneTests(unittest.TestCase):
    """Check Markdown structure and repository document discovery."""

    def test_valid_document_passes(self) -> None:
        """Verify valid document passes."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            doc = root / "README.md"
            doc.write_text(
                "# Title\n\n"
                "Intro paragraph.\n\n"
                "## Section\n\n"
                "- Item one\n"
                "- Item two\n\n"
                "```bash\n"
                "echo ok\n"
                "```\n",
                encoding="utf-8",
            )
            self.assertEqual(check_markdown_file(doc, repo_root=root), [])

    def test_catches_skipped_heading_missing_lang_bad_list_and_whitespace(self) -> None:
        """Verify catches skipped heading missing lang bad list and whitespace."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            doc = root / "notes.md"
            doc.write_text(
                "# Title   \n\n### Skipped\n\n* Bad bullet\n\n```\nplain\n```\n\n",
                encoding="utf-8",
            )
            errors = check_markdown_file(doc, repo_root=root)
            joined = "\n".join(errors)
            self.assertIn("trailing whitespace", joined)
            self.assertIn("multiple trailing blank lines", joined)
            self.assertIn("skipped heading level", joined)
            self.assertIn("use '-'", joined)
            self.assertIn("missing language tag", joined)

    def test_handles_changelog_generated_header_and_skill_frontmatter(self) -> None:
        """Verify handles changelog generated header and skill frontmatter."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            changelog = root / "CHANGELOG.md"
            changelog.write_text(
                "<!-- GENERATED FROM CHANGELOG.json BY maintaining-metrics-changelog — DO NOT EDIT MANUALLY. -->\n"
                "<!-- Update CHANGELOG.json (or changelog.d/*.json) via scripts/changelog_manager.py and re-render. -->\n\n"
                "# Changelog\n\n"
                "## Unreleased\n",
                encoding="utf-8",
            )
            skill = root / "SKILL.md"
            skill.write_text(
                "---\n"
                "name: example\n"
                "description: Example skill\n"
                "---\n\n"
                "# Example Skill\n\n"
                "Body text.\n",
                encoding="utf-8",
            )
            self.assertEqual(check_markdown_file(changelog, repo_root=root), [])
            self.assertEqual(check_markdown_file(skill, repo_root=root), [])

    def test_catches_multiple_h1_and_missing_final_newline(self) -> None:
        """Verify catches multiple h1 and missing final newline."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            doc = root / "bad.md"
            doc.write_text("# First\n\n# Second", encoding="utf-8")
            errors = check_markdown_file(doc, repo_root=root)
            joined = "\n".join(errors)
            self.assertIn("missing final newline", joined)
            self.assertIn("expected exactly 1 H1", joined)

    def test_collect_ignores_generated_site_docs_and_build_dirs(self) -> None:
        """Verify collect ignores generated site docs and build dirs."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "docs").mkdir()
            (root / "docs" / "guide.md").write_text("# Guide\n", encoding="utf-8")
            (root / "site" / "docs").mkdir(parents=True)
            (root / "site" / "docs" / "mirror.md").write_text("# Mirror\n", encoding="utf-8")
            (root / "build").mkdir()
            (root / "build" / "gen.md").write_text("# Gen\n", encoding="utf-8")
            found = [p.relative_to(root).as_posix() for p in collect_markdown_files([], root)]
            self.assertEqual(found, ["docs/guide.md"])


if __name__ == "__main__":
    unittest.main()
