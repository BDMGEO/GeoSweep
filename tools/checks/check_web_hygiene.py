#!/usr/bin/env python3
"""Web asset, SRI, JSON-LD, and GeoJSON hygiene check (supplements validate_site.py).

Checks:
- `site/**/*.html`:
  - No insecure `http://` or protocol-relative `//` in resource-loading attributes
    (`src`, `srcset`, `poster`, `action`, `data-src`, `style`, `<link rel="stylesheet" href=...>`).
  - External `https://` `<script src=...>` and `<link rel="stylesheet" href=...>` must
    carry `integrity="sha384-..."` and `crossorigin="anonymous"` (except same-origin
    `https://geosweep.app/` and explicitly allowed analytics beacons such as Cloudflare Insights).
  - Valid JSON and `https://schema.org` `@context` on every `<script type="application/ld+json">`.
- `site/assets/`:
  - No forbidden raw camera/authoring formats (`.cr2`, `.nef`, `.arw`, `.dng`, `.psd`, `.mov`).
  - No oversized files (> 50 MB).
- `site/**/*.geojson` and `app/src/main/assets/**/*.geojson`:
  - Valid JSON, RFC 7946 WGS84 bounds (`-180 <= lon <= 180`, `-90 <= lat <= 90`),
    and closed polygon rings.
"""

from __future__ import annotations

import argparse
from html.parser import HTMLParser
import json
from pathlib import Path
import re
import sys
from typing import Any

CANONICAL_BASE = "https://geosweep.app"
ALLOWED_EXTERNAL_SCRIPT_PREFIXES = ("https://static.cloudflareinsights.com/",)
FORBIDDEN_ASSET_EXTS = {".cr2", ".nef", ".arw", ".dng", ".psd", ".mov"}
MAX_ASSET_BYTES = 50 * 1024 * 1024
INSECURE_RESOURCE_RE = re.compile(r"http://|(?:^|[\s,(])//[\w.-]", re.IGNORECASE)
SRI_SHA384_RE = re.compile(r"^sha384-[A-Za-z0-9+/=]{64}$")
RESOURCE_ATTRS = {"src", "srcset", "poster", "action", "data-src", "style"}


class _PageHygieneParser(HTMLParser):
    def __init__(self, rel: str) -> None:
        super().__init__(convert_charrefs=True)
        self.rel = rel
        self.errors: list[str] = []
        self._in_jsonld = False
        self._jsonld_chunks: list[str] = []

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        attr_map = {k.lower(): (v or "") for k, v in attrs}
        rel_tokens = set(attr_map.get("rel", "").lower().split())

        if tag == "script" and attr_map.get("type", "").strip().lower() == "application/ld+json":
            self._in_jsonld = True
            self._jsonld_chunks = []

        for key, value in attrs:
            key_l = key.lower()
            val = value or ""
            if key_l in RESOURCE_ATTRS and INSECURE_RESOURCE_RE.search(val):
                self.errors.append(f"{self.rel}: insecure {key_l} value on <{tag}>: {val}")
            elif (
                key_l == "href"
                and tag == "link"
                and "stylesheet" in rel_tokens
                and INSECURE_RESOURCE_RE.search(val)
            ):
                self.errors.append(f"{self.rel}: insecure stylesheet href: {val}")

        if tag == "script" and "src" in attr_map:
            url = attr_map["src"]
            self._check_external_sri(url, attr_map, "script")
        elif tag == "link" and "stylesheet" in rel_tokens and "href" in attr_map:
            url = attr_map["href"]
            self._check_external_sri(url, attr_map, "stylesheet")

    def _check_external_sri(self, url: str, attr_map: dict[str, str], kind: str) -> None:
        if not url.lower().startswith("https://"):
            return
        if url.startswith(CANONICAL_BASE + "/") or url == CANONICAL_BASE:
            return
        if kind == "script" and any(url.startswith(p) for p in ALLOWED_EXTERNAL_SCRIPT_PREFIXES):
            return
        integrity = attr_map.get("integrity", "")
        crossorigin = attr_map.get("crossorigin", "").lower()
        if not SRI_SHA384_RE.fullmatch(integrity) or crossorigin != "anonymous":
            self.errors.append(
                f"{self.rel}: external {kind} missing sha384 SRI or crossorigin='anonymous': {url}"
            )

    def handle_data(self, data: str) -> None:
        if self._in_jsonld:
            self._jsonld_chunks.append(data)

    def handle_endtag(self, tag: str) -> None:
        if tag == "script" and self._in_jsonld:
            self._in_jsonld = False
            payload = "".join(self._jsonld_chunks).strip()
            self._jsonld_chunks = []
            if not payload:
                self.errors.append(f"{self.rel}: empty application/ld+json script block")
                return
            try:
                obj = json.loads(payload)
            except json.JSONDecodeError as exc:
                self.errors.append(f"{self.rel}: invalid JSON-LD ({exc})")
                return
            items = obj if isinstance(obj, list) else [obj]
            for item in items:
                if not isinstance(item, dict):
                    self.errors.append(f"{self.rel}: JSON-LD entry must be an object")
                    continue
                ctx = item.get("@context")
                if ctx not in ("https://schema.org", "https://schema.org/"):
                    self.errors.append(
                        f"{self.rel}: expected JSON-LD @context 'https://schema.org', got {ctx!r}"
                    )


def check_html_content(html: str, rel: str) -> list[str]:
    """Validate a single HTML document string for web hygiene issues."""
    parser = _PageHygieneParser(rel)
    parser.feed(html)
    parser.close()
    return parser.errors


def check_assets_dir(assets_dir: Path, *, repo_root: Path) -> list[str]:
    """Validate site/assets/ for forbidden raw formats and oversized files."""
    errors: list[str] = []
    if not assets_dir.is_dir():
        return errors
    for path in sorted(p for p in assets_dir.rglob("*") if p.is_file()):
        rel = path.relative_to(repo_root).as_posix()
        if path.suffix.lower() in FORBIDDEN_ASSET_EXTS:
            errors.append(f"{rel}: forbidden raw asset format '{path.suffix.lower()}'")
        size = path.stat().st_size
        if size > MAX_ASSET_BYTES:
            mb = size / (1024 * 1024)
            errors.append(f"{rel}: asset exceeds 50 MB limit ({mb:.1f} MB)")
    return errors


def _validate_position(pos: Any, rel: str, errors: list[str]) -> None:
    if not isinstance(pos, list) or len(pos) < 2:
        errors.append(f"{rel}: invalid GeoJSON position {pos!r}")
        return
    lon, lat = pos[0], pos[1]
    if not isinstance(lon, (int, float)) or not isinstance(lat, (int, float)):
        errors.append(f"{rel}: non-numeric GeoJSON coordinate {pos!r}")
        return
    if not (-180.0 <= lon <= 180.0) or not (-90.0 <= lat <= 90.0):
        errors.append(f"{rel}: GeoJSON coordinate out of WGS84 bounds: [{lon}, {lat}]")


def _validate_ring(ring: Any, rel: str, errors: list[str]) -> None:
    if not isinstance(ring, list) or len(ring) < 4:
        errors.append(f"{rel}: GeoJSON polygon ring must have at least 4 positions")
        return
    for pos in ring:
        _validate_position(pos, rel, errors)
    if ring[0][:2] != ring[-1][:2]:
        errors.append(
            f"{rel}: GeoJSON polygon ring is not closed ({ring[0][:2]} != {ring[-1][:2]})"
        )


def _validate_geometry(geom: Any, rel: str, errors: list[str]) -> None:
    if geom is None:
        return
    if not isinstance(geom, dict):
        errors.append(f"{rel}: GeoJSON geometry must be an object or null")
        return
    gtype = geom.get("type")
    coords = geom.get("coordinates")
    if gtype == "Point":
        _validate_position(coords, rel, errors)
    elif gtype in ("MultiPoint", "LineString"):
        if not isinstance(coords, list):
            errors.append(f"{rel}: invalid coordinates for {gtype}")
            return
        for pos in coords:
            _validate_position(pos, rel, errors)
    elif gtype == "MultiLineString":
        if not isinstance(coords, list):
            errors.append(f"{rel}: invalid coordinates for MultiLineString")
            return
        for line in coords:
            if not isinstance(line, list):
                errors.append(f"{rel}: invalid line in MultiLineString")
                continue
            for pos in line:
                _validate_position(pos, rel, errors)
    elif gtype == "Polygon":
        if not isinstance(coords, list):
            errors.append(f"{rel}: invalid coordinates for Polygon")
            return
        for ring in coords:
            _validate_ring(ring, rel, errors)
    elif gtype == "MultiPolygon":
        if not isinstance(coords, list):
            errors.append(f"{rel}: invalid coordinates for MultiPolygon")
            return
        for poly in coords:
            if not isinstance(poly, list):
                errors.append(f"{rel}: invalid polygon in MultiPolygon")
                continue
            for ring in poly:
                _validate_ring(ring, rel, errors)
    elif gtype == "GeometryCollection":
        geometries = geom.get("geometries")
        if not isinstance(geometries, list):
            errors.append(f"{rel}: GeometryCollection missing 'geometries' array")
            return
        for sub in geometries:
            _validate_geometry(sub, rel, errors)
    else:
        errors.append(f"{rel}: unknown GeoJSON geometry type {gtype!r}")


def check_geojson_file(path: Path, *, repo_root: Path) -> list[str]:
    """Validate a single GeoJSON file for JSON syntax, WGS84 bounds, and closed rings."""
    rel = path.relative_to(repo_root).as_posix()
    errors: list[str] = []
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        return [f"{rel}: invalid GeoJSON JSON ({exc})"]

    if not isinstance(data, dict):
        return [f"{rel}: GeoJSON root must be an object"]

    dtype = data.get("type")
    if dtype == "FeatureCollection":
        features = data.get("features")
        if not isinstance(features, list):
            return [f"{rel}: FeatureCollection missing 'features' array"]
        for feat in features:
            if not isinstance(feat, dict):
                errors.append(f"{rel}: GeoJSON feature must be an object")
                continue
            _validate_geometry(feat.get("geometry"), rel, errors)
    elif dtype == "Feature":
        _validate_geometry(data.get("geometry"), rel, errors)
    else:
        _validate_geometry(data, rel, errors)
    return errors


def check_repo(repo_root: Path) -> tuple[list[str], int]:
    """Run all web hygiene checks against repo_root."""
    errors: list[str] = []
    checked = 0

    site_dir = repo_root / "site"
    if site_dir.is_dir():
        for html_file in sorted(site_dir.rglob("*.html")):
            rel = html_file.relative_to(repo_root).as_posix()
            errors.extend(check_html_content(html_file.read_text(encoding="utf-8"), rel))
            checked += 1
        errors.extend(check_assets_dir(site_dir / "assets", repo_root=repo_root))

    geojson_roots = [site_dir, repo_root / "app" / "src" / "main" / "assets"]
    for base in geojson_roots:
        if not base.is_dir():
            continue
        for gj_file in sorted(base.rglob("*.geojson")):
            errors.extend(check_geojson_file(gj_file, repo_root=repo_root))
            checked += 1

    return errors, checked


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Validate site HTML, SRI, JSON-LD, assets, and GeoJSON hygiene."
    )
    parser.add_argument(
        "--root",
        type=Path,
        default=Path.cwd(),
        help="Repository root path (default: current working directory).",
    )
    args = parser.parse_args(argv)

    repo_root = args.root.resolve()
    errors, checked = check_repo(repo_root)
    if errors:
        for err in errors:
            print(err, file=sys.stderr)
        print(
            f"FAILED: {len(errors)} web hygiene error(s) across {checked} file(s).", file=sys.stderr
        )
        return 1

    print(f"OK: Web hygiene passed ({checked} HTML/GeoJSON file(s) checked, 0 errors).")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
