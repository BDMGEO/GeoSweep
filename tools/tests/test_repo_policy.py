#!/usr/bin/env python3
"""Mutation / negative tests proving validate_repo_policy.py catches drift."""

from __future__ import annotations

from pathlib import Path
import sys
import tempfile
import unittest

CHECKS_DIR = Path(__file__).resolve().parent.parent / "checks"
if str(CHECKS_DIR) not in sys.path:
    sys.path.insert(0, str(CHECKS_DIR))

from validate_repo_policy import (  # noqa: E402
    UTF8_BOM,
    check_agent_doc_references,
    check_catalog_no_bom,
    check_public_doc_terms,
    check_qa_matrix_parity,
)


class RepoPolicyValidatorTests(unittest.TestCase):
    """Check public policy terms, QA matrix parity, and agent links."""

    def test_catches_stale_public_doc_terms_and_bad_ogc_hyphens(self) -> None:
        """Verify catches stale public doc terms and bad ogc hyphens."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "README.md").write_text(
                "Uses EncryptedSharedPreferences, MapLibre 11.5.2, and OGC API-Tiles.\n",
                encoding="utf-8",
            )
            errors: list[str] = []
            check_public_doc_terms(root, errors)
            joined = "\n".join(errors)
            self.assertIn("EncryptedSharedPreferences", joined)
            self.assertIn("MapLibre 11.5.2", joined)
            self.assertIn("OGC API Tiles", joined)

    def test_allows_correct_ogc_spaced_hyphen_and_excludes_findings_register(self) -> None:
        """Verify allows correct ogc spaced hyphen and excludes findings register."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "README.md").write_text(
                "Supports OGC API - Tiles and OGC API - EDR.\n",
                encoding="utf-8",
            )
            docs_dir = root / "docs"
            docs_dir.mkdir()
            (docs_dir / "findings.md").write_text(
                "Historical note: replaced EncryptedSharedPreferences.\n",
                encoding="utf-8",
            )
            errors: list[str] = []
            check_public_doc_terms(root, errors)
            self.assertEqual(errors, [])

    def test_catches_qa_matrix_drift(self) -> None:
        """Verify catches qa matrix drift."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            docs_dir = root / "docs"
            docs_dir.mkdir()
            (docs_dir / "QA_TEST_MATRIX.csv").write_text(
                "Test ID,Surface,Category,Test Scenario,Expected Result,Target Hardware,Emulator Status,Physical Hardware Status\n"
                "QA-05,Phone,Layout,Check,API 29,Pixel,PASS,PENDING\n"
                "QA-07,Phone,Playback,Check,> 25 min stale,Pixel,PASS,PENDING\n"
                "QA-16,Phone,Auth,Check,EncryptedSharedPreferences,Pixel,PASS,PENDING\n"
                "QA-19a,Auto,Gate,Check,missing flag,DHU,PASS,PENDING\n"
                "QA-19b,Auto,Gate,Check,missing flag,DHU,PASS,PENDING\n",
                encoding="utf-8",
            )
            errors: list[str] = []
            check_qa_matrix_parity(root, errors)
            self.assertGreaterEqual(len(errors), 6)

    def test_catches_utf8_bom_in_default_ogc_catalog(self) -> None:
        """Verify catches utf8 bom in default ogc catalog."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            assets = root / "app" / "src" / "main" / "assets"
            assets.mkdir(parents=True)
            (assets / "default_ogc_catalog.json").write_bytes(UTF8_BOM + b"{}")
            errors: list[str] = []
            check_catalog_no_bom(root, errors)
            self.assertEqual(len(errors), 1)
            self.assertIn("BOM", errors[0])

    def test_catches_broken_workflow_reference_in_agents_md(self) -> None:
        """Verify catches broken workflow reference in agents md."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "AGENTS.md").write_text(
                "Check `.github/workflows/site-ci.yml` before deploying.\n",
                encoding="utf-8",
            )
            errors: list[str] = []
            check_agent_doc_references(root, errors)
            self.assertEqual(len(errors), 1)
            self.assertIn("site-ci.yml", errors[0])


if __name__ == "__main__":
    unittest.main()
