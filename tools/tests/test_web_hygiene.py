#!/usr/bin/env python3
"""Unit tests for tools/checks/check_web_hygiene.py."""

from __future__ import annotations

import json
from pathlib import Path
import sys
import tempfile
import unittest

CHECKS_DIR = Path(__file__).resolve().parent.parent / "checks"
if str(CHECKS_DIR) not in sys.path:
    sys.path.insert(0, str(CHECKS_DIR))

from check_web_hygiene import (  # noqa: E402
    check_assets_dir,
    check_geojson_file,
    check_html_content,
)


class WebHygieneTests(unittest.TestCase):
    """Check HTML, asset, and GeoJSON web hygiene rules."""

    def test_valid_html_with_same_origin_beacon_and_jsonld_passes(self) -> None:
        """Verify valid html with same origin beacon and jsonld passes."""
        html = (
            "<!doctype html><html><head>"
            '<link rel="stylesheet" href="styles.css">'
            '<script src="https://geosweep.app/app.js"></script>'
            '<script src="https://static.cloudflareinsights.com/beacon.min.js" defer></script>'
            '<script type="application/ld+json">{"@context":"https://schema.org","@type":"SoftwareApplication","name":"GeoSweep"}</script>'
            '</head><body><a href="https://example.org/docs">Docs</a></body></html>'
        )
        self.assertEqual(check_html_content(html, "site/index.html"), [])

    def test_catches_insecure_resource_and_missing_sri(self) -> None:
        """Verify catches insecure resource and missing sri."""
        html = (
            "<html><head>"
            '<link rel="stylesheet" href="http://cdn.example.com/a.css">'
            '<script src="https://cdn.example.com/lib.js"></script>'
            '</head><body><img src="//cdn.example.com/pic.png" alt="x"></body></html>'
        )
        errors = check_html_content(html, "site/test.html")
        joined = "\n".join(errors)
        self.assertIn("insecure stylesheet href", joined)
        self.assertIn("missing sha384 SRI", joined)
        self.assertIn("insecure src value", joined)

    def test_accepts_external_script_with_valid_sri_and_crossorigin(self) -> None:
        """Verify accepts external script with valid sri and crossorigin."""
        sri = "sha384-" + ("A" * 64)
        html = f'<script src="https://cdn.example.com/lib.js" integrity="{sri}" crossorigin="anonymous"></script>'
        self.assertEqual(check_html_content(html, "site/sri.html"), [])

    def test_catches_invalid_jsonld_and_wrong_context(self) -> None:
        """Verify catches invalid jsonld and wrong context."""
        bad_json = '<script type="application/ld+json">{broken</script>'
        self.assertIn("invalid JSON-LD", "\n".join(check_html_content(bad_json, "site/a.html")))

        wrong_ctx = '<script type="application/ld+json">{"@context":"http://schema.org"}</script>'
        self.assertIn("@context", "\n".join(check_html_content(wrong_ctx, "site/b.html")))

    def test_catches_forbidden_raw_asset_extension(self) -> None:
        """Verify catches forbidden raw asset extension."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            assets = root / "site" / "assets"
            assets.mkdir(parents=True)
            (assets / "raw.dng").write_bytes(b"fake")
            (assets / "ok.png").write_bytes(b"png")
            errors = check_assets_dir(assets, repo_root=root)
            self.assertEqual(len(errors), 1)
            self.assertIn(".dng", errors[0])

    def test_geojson_validation_bounds_and_closed_ring(self) -> None:
        """Verify geojson validation bounds and closed ring."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            good = root / "good.geojson"
            good.write_text(
                json.dumps(
                    {
                        "type": "Feature",
                        "geometry": {
                            "type": "Polygon",
                            "coordinates": [
                                [[-105, 40], [-104, 40], [-104, 41], [-105, 41], [-105, 40]]
                            ],
                        },
                        "properties": {},
                    }
                ),
                encoding="utf-8",
            )
            self.assertEqual(check_geojson_file(good, repo_root=root), [])

            bad = root / "bad.geojson"
            bad.write_text(
                json.dumps(
                    {
                        "type": "Feature",
                        "geometry": {
                            "type": "Polygon",
                            "coordinates": [[[200, 40], [-104, 40], [-104, 41], [-105, 41]]],
                        },
                        "properties": {},
                    }
                ),
                encoding="utf-8",
            )
            errors = "\n".join(check_geojson_file(bad, repo_root=root))
            self.assertIn("WGS84 bounds", errors)
            self.assertIn("not closed", errors)


if __name__ == "__main__":
    unittest.main()
