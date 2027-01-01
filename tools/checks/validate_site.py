#!/usr/bin/env python3
"""Validate GeoSweep static website under site/ and repository Markdown links."""

from __future__ import annotations

import hashlib
from html.parser import HTMLParser
import json
import os
from pathlib import Path
import re
import sys
from typing import TypedDict, cast
import urllib.parse
import xml.etree.ElementTree as ET
import zipfile

REQUIRED_SITE_FILES = (
    ".nojekyll",
    "docs/ci-cd.html",
    "docs/ci-cd.md",
    "docs/coverage-and-testing.html",
    "docs/coverage-and-testing.md",
    "index.html",
    "features.html",
    "compare.html",
    "catalog.html",
    "status.html",
    "changelog.html",
    "changelog.xml",
    "beta.html",
    "press-kit.html",
    "print-media.html",
    "print-media.css",
    "support.html",
    "about.html",
    "security.html",
    "legal.html",
    "privacy.html",
    "terms.html",
    "notices.html",
    "404.html",
    "styles.css",
    "app.js",
    "hero-map.js",
    "status.js",
    "sw.js",
    "print-media.js",
    "redirect.js",
    "privacy/index.html",
    "terms/index.html",
    "open/index.html",
    "app/index.html",
    "app/main.js",
    "app/custom-services.js",
    "app/credential-vault.js",
    "app/custom-tiles.js",
    "app/deep-links.js",
    "app/discovery.js",
    "app/heading-fusion.js",
    "app/drive-tracks.js",
    "app/track-store.js",
    "app/location-panel.js",
    "app/preferences.js",
    "app/diagnostics.js",
    "app/manifest.webmanifest",
    "app/sw.js",
    "app/offline.js",
    "app/offline-panel.js",
    "app/region-store.js",
    "app/region-plan.js",
    "app/catalog.js",
    "app/catalog-repo.js",
    "app/coverage.js",
    "app/coverage-units.js",
    "app/bounded-json.js",
    "app/identify.js",
    "app/nws.js",
    "app/boundary.js",
    "app/data/us-identify-boundary.bin.gz",
    "app/portable-config.js",
    "app/hud.css",
    "app/controls.css",
    "app/sheets.css",
    "app/health.css",
    "app/offline-view.css",
    "app/radar.js",
    "app/playback.js",
    "app/safe-mode.js",
    "app/palette.js",
    "app/rings.js",
    "app/tiles.js",
    "app/vendor/maplibre-gl.mjs",
    "app/vendor/maplibre-gl-worker.mjs",
    "app/vendor/maplibre-gl.css",
    "app/vendor/LICENSE.txt",
    "open/open-intent-deeplink.js",
    "assets/icons.svg",
    "og-docs-1200x630.png",
    "site.webmanifest",
    "robots.txt",
    "sitemap.xml",
    "CNAME",
    "_headers",
    ".well-known/assetlinks.json",
    ".well-known/security.txt",
    "favicon.ico",
    "favicon-32x32.png",
    "apple-touch-icon-180x180.png",
    "icon-192x192.png",
    "icon-512x512.png",
    "icon-512x512-maskable.png",
    "og-image-1200x630.png",
    "press-kit.zip",
    "assets/geosweep-lockup-horizontal-dark.svg",
    "assets/geosweep-lockup-horizontal-light.svg",
    "assets/geosweep-lockup-horizontal-mono-dark.svg",
    "assets/geosweep-lockup-horizontal-mono-white.svg",
    "assets/geosweep-lockup-stacked-dark.svg",
    "assets/geosweep-lockup-stacked-light.svg",
    "assets/geosweep-supercell-v2-icon-512x512.svg",
    "assets/geosweep-supercell-v2-animated-256x256.gif",
    "assets/geosweep-supercell-v2-animated-512x512.webp",
    "assets/geosweep-qr-code.svg",
    "assets/geosweep-brand-clearspace-guide.png",
    "assets/github-social-preview-1280x640.png",
    "assets/social-header-banner-1500x500.png",
    "docs/index.html",
    "docs/index.md",
    "docs/ogc-setup.html",
    "docs/ogc-setup.md",
    "docs/edr-telemetry.html",
    "docs/edr-telemetry.md",
    "docs/radar-playback.html",
    "docs/radar-playback.md",
    "docs/android-auto-and-offline.html",
    "docs/android-auto-and-offline.md",
    "docs/widget-and-hud.html",
    "docs/widget-and-hud.md",
    "docs/self-hosting.html",
    "docs/self-hosting.md",
    "docs/diagnostics-and-recovery.html",
    "docs/diagnostics-and-recovery.md",
    "docs/portable-config.html",
    "docs/portable-config.md",
    "docs/science-and-accuracy.html",
    "docs/science-and-accuracy.md",
    "llms.txt",
    "llms-full.txt",
    "press-kit.json",
    "schemas/portable-config.v1.schema.json",
)

SITEMAP_BASE_URLS = ("https://geosweep.app/",)

IGNORED_LINK_SCHEMES = (
    "http://",
    "https://",
    "mailto:",
    "tel:",
    "data:",
)

BANNED_HTML_TERMS = (
    "EncryptedSharedPreferences",
    "f=covjson",
    "AI-Powered",
    "Revolutionary",
    "Download Now",
    "bdmgeo.github.io",
    "com.geoauto.app",
    "MapLibre 11.5.2",
    "Car App 1.4.0",
    "v0.1.0-draft",
    "license undecided",
    "REPLACE_WITH_PLAY_APP_SIGNING",
    "REPLACE_WITH_LOCAL_RELEASE_JKS",
    "white-to-magenta",
)

CANONICAL_ONLY_CONFIGS = (
    "network_security_config.xml",
    "default_ogc_catalog.json",
    "assetlinks.json",
    "AndroidManifest.xml",
    "backup_rules.xml",
    "data_extraction_rules.xml",
    "automotive_app_desc.xml",
    "proguard-rules.pro",
    "site.webmanifest",
    "404.html",
)

BANNED_HTML_TERMS_LOWER = tuple((term, term.lower()) for term in BANNED_HTML_TERMS)
CANONICAL_ONLY_CONFIGS_SET = frozenset(CANONICAL_ONLY_CONFIGS)
INLINE_CODE_RE = re.compile(r"`[^`\n]+`")
REL_ASSET_404_RE = re.compile(r'(?:href|src)="\./(?:assets/|styles\.css|app\.js)')

CLOUDFLARE_BEACON_SNIPPET = (
    "<!-- Cloudflare Web Analytics -->"
    "<script type='module' src='https://static.cloudflareinsights.com/beacon.min.js' "
    'data-cf-beacon=\'{"token": "b8aab094006b4e148442457b24854258"}\'>'
    "</script><!-- End Cloudflare Web Analytics -->"
)
CLOUDFLARE_SCRIPT_ORIGIN = "https://static.cloudflareinsights.com"
CLOUDFLARE_CONNECT_ORIGIN = "https://cloudflareinsights.com"

MARKDOWN_LINK_RE = re.compile(r"!?\[[^\]]*\]\(([^)\r\n]+)\)")
MARKDOWN_HEADING_RE = re.compile(r"^#{1,6}\s+(.*?)\s*#*\s*$")
MARKDOWN_INLINE_LINK_RE = re.compile(r"!?\[([^\]]*)\]\([^)]*\)")
HEADING_STRIP_RE = re.compile(r"[^\w\s-]", re.UNICODE)


class _FileStamp(TypedDict):
    mtime_ns: int
    size: int


class _HtmlEntry(_FileStamp):
    links: list[tuple[str, str, str | None]]


class _SiteCache(TypedDict, total=False):
    validator_sig: list[int]
    html: dict[str, _HtmlEntry]
    press_kit_zip: _FileStamp


class SiteHtmlParser(HTMLParser):
    """Collect page metadata, visible text, scripts, and links for policy checks.

    Attributes
    ----------
    in_title : bool
        Whether the title element is open.
    title_chunks : list[str]
        Text from title elements.
    meta_descriptions : list[str]
        Trimmed description metadata.
    text_chunks : list[str]
        Text outside script and style elements.
    links : list[tuple[str, str, str or None]]
        Tag, attribute name, and raw href or src value.
    in_ld_json : bool
        Whether a structured data script is open.
    ld_json_chunks : list[str]
        Pending JSON-LD text fragments.
    ld_json_blocks : list[str]
        Completed JSON-LD payloads.
    in_exec_script : bool
        Whether a non-JSON-LD script is open.
    exec_script_chunks : list[str]
        Pending executable script text.
    inline_exec_scripts : list[str]
        Nonempty inline script bodies.
    is_redirect : bool
        Whether the page contains a refresh directive.
    csp_values : list[str]
        Content security policies in source order.
    has_style_tag : bool
        Whether any style element was seen.
    inline_style_count : int
        Number of elements with a style attribute.
    """

    def __init__(self) -> None:
        """Initialize an empty page scan with character reference conversion enabled."""
        super().__init__(convert_charrefs=True)
        self.in_title = False
        self.title_chunks: list[str] = []
        self.meta_descriptions: list[str] = []
        self.text_chunks: list[str] = []
        self.links: list[tuple[str, str, str | None]] = []
        self.in_ld_json = False
        self.ld_json_chunks: list[str] = []
        self.ld_json_blocks: list[str] = []
        self.in_exec_script = False
        self.exec_script_chunks: list[str] = []
        self.inline_exec_scripts: list[str] = []
        self.is_redirect = False
        self.csp_values: list[str] = []
        self.has_style_tag = False
        self.inline_style_count = 0
        self._skip_text_depth = 0

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        """Record metadata and links and enter script, style, or title contexts.

        Parameters
        ----------
        tag : str
            HTML element name.
        attrs : list[tuple[str, str | None]]
            Attribute names and optional raw values.
        """
        tag_lower = tag.lower()
        attr_map = {k.lower(): v for k, v in attrs}

        if tag_lower == "title":
            self.in_title = True
        elif tag_lower == "meta":
            name = (attr_map.get("name") or "").strip().lower()
            http_equiv = (attr_map.get("http-equiv") or "").strip().lower()
            if name == "description":
                self.meta_descriptions.append((attr_map.get("content") or "").strip())
            if http_equiv == "refresh":
                self.is_redirect = True
            elif http_equiv == "content-security-policy":
                self.csp_values.append((attr_map.get("content") or "").strip())
        elif tag_lower == "script":
            self._skip_text_depth += 1
            script_type = (attr_map.get("type") or "").strip().lower()
            if script_type == "application/ld+json":
                self.in_ld_json = True
                self.ld_json_chunks = []
            else:
                self.in_exec_script = True
                self.exec_script_chunks = []
        elif tag_lower == "style":
            self.has_style_tag = True
            self._skip_text_depth += 1

        if "style" in attr_map:
            self.inline_style_count += 1

        for attr_name in ("href", "src"):
            if attr_name in attr_map:
                self.links.append((tag_lower, attr_name, attr_map[attr_name]))

    def handle_endtag(self, tag: str) -> None:
        """Close a title or style context or commit a complete script body.

        Parameters
        ----------
        tag : str
            Name of the closed HTML element.
        """
        tag_lower = tag.lower()
        if tag_lower == "title":
            self.in_title = False
        elif tag_lower == "script":
            if self._skip_text_depth > 0:
                self._skip_text_depth -= 1
            if self.in_ld_json:
                self.ld_json_blocks.append("".join(self.ld_json_chunks))
                self.ld_json_chunks = []
                self.in_ld_json = False
            if self.in_exec_script:
                inline_body = "".join(self.exec_script_chunks).strip()
                if inline_body:
                    self.inline_exec_scripts.append(inline_body)
                self.exec_script_chunks = []
                self.in_exec_script = False
        elif tag_lower == "style" and self._skip_text_depth > 0:
            self._skip_text_depth -= 1

    def handle_data(self, data: str) -> None:
        """Append text to the active metadata, script, and visible text buffers.

        Parameters
        ----------
        data : str
            Character data emitted by the HTML parser.
        """
        if self.in_title:
            self.title_chunks.append(data)
        if self.in_ld_json:
            self.ld_json_chunks.append(data)
        if self.in_exec_script:
            self.exec_script_chunks.append(data)
        if self._skip_text_depth == 0:
            self.text_chunks.append(data)


def _entry_is_file(path: Path, cache: dict[Path, dict[str, bool]] | None) -> bool | None:
    """Classify a filesystem entry, optionally caching its parent directory.

    Parameters
    ----------
    path : Path
        Candidate file or directory.
    cache : dict[Path, dict[str, bool]] | None
        Mutable directory listings, or None for direct filesystem checks.

    Returns
    -------
    bool or None
        True for a file, False for a directory, or None for an unavailable entry.
    """
    if cache is None:
        return True if path.is_file() else False if path.is_dir() else None
    parent = path.parent
    if parent not in cache:
        try:
            with os.scandir(parent) as entries:
                cache[parent] = {
                    entry.name: entry.is_file()
                    for entry in entries
                    if entry.is_file() or entry.is_dir()
                }
        except OSError:
            return None
    return cache[parent].get(path.name)


def _resolve_path(base: Path, relative: str) -> Path:
    # Resolve before traversing ".." even on Windows, which normalizes it lexically.
    """Resolve symlinks before following each parent traversal.

    Parameters
    ----------
    base : Path
        Directory containing the referencing document.
    relative : str
        Decoded path from the link.

    Returns
    -------
    Path
        Resolved filesystem location, which may be outside the starting directory.
    """
    target = base
    for part in Path(relative).parts:
        target = target.resolve().parent if part == ".." else target / part
    return target.resolve()


def resolve_site_target(
    base_dir: Path,
    site_dir: Path,
    raw_ref: str,
    allow_root_relative: bool = False,
    site_resolved: Path | None = None,
    resolve_cache: dict[tuple[Path, str, bool], tuple[Path | None, str | None]] | None = None,
    dir_entries_cache: dict[Path, dict[str, bool]] | None = None,
) -> tuple[Path | None, str | None]:
    """Resolve a local site reference and check directory indexes and containment.

    Parameters
    ----------
    base_dir : Path
        Directory containing the referring HTML or manifest.
    site_dir : Path
        Directory containing the published site.
    raw_ref : str
        Unmodified href or src attribute.
    allow_root_relative : bool
        Permit leading slashes and resolve them against the site root.
    site_resolved : Path | None
        Resolved site root for containment checks, computed on demand if omitted.
    resolve_cache : dict[tuple[Path, str, bool], tuple[Path | None, str | None]] | None
        Optional shared cache of classified targets keyed by base, reference, and root
        policy.
    dir_entries_cache : dict[Path, dict[str, bool]] | None
        Optional directory listing cache updated as paths are visited.

    Returns
    -------
    tuple[Path or None, str or None]
        Resolved file and diagnostic. Ignored fragments and external URLs yield two None
        values. Invalid targets yield only a diagnostic.
    """
    ref = raw_ref.strip()
    if not ref:
        return None, "empty reference"
    if ref.startswith("#"):
        return None, None
    lower_ref = ref.lower()
    if any(lower_ref.startswith(scheme) for scheme in IGNORED_LINK_SCHEMES):
        return None, None

    cache_key = (base_dir, ref, allow_root_relative)
    if resolve_cache is not None and cache_key in resolve_cache:
        return resolve_cache[cache_key]

    if site_resolved is None:
        site_resolved = site_dir.resolve()

    def _classify(base: Path, relative: str) -> tuple[Path | None, str | None]:
        target = _resolve_path(base, relative)
        if not target.is_relative_to(site_resolved):
            return None, f"reference escapes site/ directory: {raw_ref!r}"
        # Preserve the supplied spelling for the directory cache on Windows.
        name = Path(relative).name
        candidate = (
            target.with_name(name)
            if name and name != ".." and name.casefold() == target.name.casefold()
            else target
        )
        is_file = _entry_is_file(candidate, dir_entries_cache)
        if is_file:
            return target, None
        if is_file is False:
            index = target / "index.html"
            if not index.resolve().is_relative_to(site_resolved):
                return None, f"reference escapes site/ directory: {raw_ref!r}"
            if _entry_is_file(index, dir_entries_cache):
                return index, None
            if not (allow_root_relative and ref.startswith("/")):
                return None, f"directory target missing index.html: {raw_ref!r}"
        return None, f"target does not exist: {raw_ref!r}"

    result: tuple[Path | None, str | None]
    if ref.startswith("/"):
        if not allow_root_relative:
            result = (None, f"root-relative path not allowed: {raw_ref!r}")
        else:
            parsed = urllib.parse.urlsplit(ref)
            rel_path = urllib.parse.unquote(parsed.path).lstrip("/")
            result = _classify(site_resolved, rel_path or "index.html")
    else:
        parsed = urllib.parse.urlsplit(ref)
        rel_path = urllib.parse.unquote(parsed.path)
        if not rel_path:
            result = (None, f"relative reference has empty path: {raw_ref!r}")
        else:
            result = _classify(base_dir, rel_path)

    if resolve_cache is not None:
        resolve_cache[cache_key] = result
    return result


def check_cloudflare_analytics(
    rel_html: str, content: str, parser: SiteHtmlParser, errors: list[str]
) -> None:
    """Check beacon counts and required CSP origins on non-redirect pages.

    Parameters
    ----------
    rel_html : str
        Page path relative to the site root.
    content : str
        Original HTML including beacon comments.
    parser : SiteHtmlParser
        Parsed redirect and policy metadata.
    errors : list[str]
        Mutable diagnostic list extended with each violation.
    """
    if parser.is_redirect:
        return

    snippet_count = content.count(CLOUDFLARE_BEACON_SNIPPET)
    if snippet_count != 1:
        errors.append(
            f"site/{rel_html}: expected exact Cloudflare Web Analytics snippet once, found {snippet_count}"
        )

    beacon_refs = content.count("beacon.min.js")
    if beacon_refs != 1:
        errors.append(f"site/{rel_html}: expected 1 beacon.min.js reference, found {beacon_refs}")

    start_comments = content.count("<!-- Cloudflare Web Analytics -->")
    end_comments = content.count("<!-- End Cloudflare Web Analytics -->")
    if start_comments != 1 or end_comments != 1:
        errors.append(
            f"site/{rel_html}: expected 1 start/end Cloudflare comment pair, found {start_comments}/{end_comments}"
        )

    if parser.csp_values:
        csp = parser.csp_values[-1]
        if CLOUDFLARE_SCRIPT_ORIGIN not in csp:
            errors.append(f"site/{rel_html}: CSP missing {CLOUDFLARE_SCRIPT_ORIGIN}")
        if CLOUDFLARE_CONNECT_ORIGIN not in csp:
            errors.append(f"site/{rel_html}: CSP missing {CLOUDFLARE_CONNECT_ORIGIN}")


def check_cloudflare_headers(site_dir: Path, errors: list[str]) -> None:
    """Check an existing headers file for required origins and unsafe inline access.

    Parameters
    ----------
    site_dir : Path
        Directory containing the published site.
    errors : list[str]
        Mutable diagnostic list extended with each violation.
    """
    headers_path = site_dir / "_headers"
    if not headers_path.is_file():
        return
    try:
        headers_text = headers_path.read_text(encoding="utf-8")
    except OSError as exc:
        errors.append(f"site/_headers: failed to read ({exc})")
        return
    if CLOUDFLARE_SCRIPT_ORIGIN not in headers_text:
        errors.append(f"site/_headers: CSP missing {CLOUDFLARE_SCRIPT_ORIGIN}")
    if CLOUDFLARE_CONNECT_ORIGIN not in headers_text:
        errors.append(f"site/_headers: CSP missing {CLOUDFLARE_CONNECT_ORIGIN}")
    if "'unsafe-inline'" in headers_text:
        errors.append("site/_headers: CSP must not contain 'unsafe-inline'")


def check_required_files(site_dir: Path, errors: list[str]) -> None:
    """Check site inventory and root-relative error-page assets and warn about hosting.

    Parameters
    ----------
    site_dir : Path
        Directory containing the published site.
    errors : list[str]
        Mutable diagnostic list extended with each violation.
    """
    four_oh_four = site_dir / "404.html"
    if four_oh_four.exists():
        f_txt = four_oh_four.read_text(encoding="utf-8")
        if REL_ASSET_404_RE.search(f_txt):
            errors.append("404.html must use root-relative / paths instead of ./ (404_REL_ASSET)")
    if (site_dir / "CNAME").exists() and (site_dir / "_headers").exists():
        print(
            "WARN: site/_headers is ignored by GitHub Pages; verify live headers with python tools/checks/check_live_headers.py (AUD-01)."
        )
    for rel in REQUIRED_SITE_FILES:
        path = site_dir / rel
        if not path.is_file():
            errors.append(f"Missing required site file: site/{rel}")


def check_html_files(
    site_dir: Path,
    errors: list[str],
    site_resolved: Path | None = None,
    resolve_cache: dict[tuple[Path, str, bool], tuple[Path | None, str | None]] | None = None,
    dir_entries_cache: dict[Path, dict[str, bool]] | None = None,
    incremental_cache: _SiteCache | None = None,
) -> int:
    """Validate HTML content, metadata, script policy, and local references.

    Parameters
    ----------
    site_dir : Path
        Directory containing the published site.
    errors : list[str]
        Mutable diagnostic list extended with each violation.
    site_resolved : Path | None
        Resolved site root for containment checks, computed on demand if omitted.
    resolve_cache : dict[tuple[Path, str, bool], tuple[Path | None, str | None]] | None
        Optional shared cache of classified targets keyed by base, reference, and root
        policy.
    dir_entries_cache : dict[Path, dict[str, bool]] | None
        Optional directory listing cache updated as paths are visited.
    incremental_cache : _SiteCache | None
        Mutable cache of successful checks, or None to force a fresh scan.

    Returns
    -------
    int
        Number of HTML files discovered, including cached and unreadable pages.
    """
    html_files = sorted(site_dir.rglob("*.html"))
    if not html_files:
        errors.append("No HTML files found under site/")
        return 0

    if site_resolved is None:
        site_resolved = site_dir.resolve()
    if resolve_cache is None:
        resolve_cache = {}
    if dir_entries_cache is None:
        dir_entries_cache = {}
    cached_html = (
        incremental_cache.setdefault("html", {}) if incremental_cache is not None else None
    )

    for html_path in html_files:
        rel_html = html_path.relative_to(site_dir).as_posix()
        file_stat = None
        if cached_html is not None:
            try:
                file_stat = html_path.stat()
            except OSError:
                file_stat = None
            cached_entry = cached_html.get(rel_html)
            if (
                file_stat is not None
                and isinstance(cached_entry, dict)
                and cached_entry.get("mtime_ns") == file_stat.st_mtime_ns
                and cached_entry.get("size") == file_stat.st_size
            ):
                allow_root_relative = rel_html == "404.html"
                for tag_name, attr_name, raw_val in cached_entry.get("links", ()):
                    if raw_val is None or not raw_val.strip():
                        errors.append(f"site/{rel_html}: <{tag_name} {attr_name}> is empty")
                        continue
                    _, err = resolve_site_target(
                        html_path.parent,
                        site_dir,
                        raw_val,
                        allow_root_relative=allow_root_relative,
                        site_resolved=site_resolved,
                        resolve_cache=resolve_cache,
                        dir_entries_cache=dir_entries_cache,
                    )
                    if err:
                        errors.append(
                            f'site/{rel_html}: <{tag_name} {attr_name}="{raw_val}"> -> {err}'
                        )
                continue

        file_error_start = len(errors)
        try:
            content = html_path.read_text(encoding="utf-8")
        except OSError as exc:
            errors.append(f"site/{rel_html}: failed to read ({exc})")
            continue

        lower_content = content.lower()
        for banned, banned_lower in BANNED_HTML_TERMS_LOWER:
            if banned_lower in lower_content:
                errors.append(f"site/{rel_html}: contains banned or inaccurate term {banned!r}")

        parser = SiteHtmlParser()
        try:
            parser.feed(content)
            parser.close()
        except Exception as exc:
            errors.append(f"site/{rel_html}: HTML parse error ({exc})")
            continue

        title_text = "".join(parser.title_chunks).strip()
        if not title_text:
            errors.append(f"site/{rel_html}: missing or empty <title>")

        if not any(desc for desc in parser.meta_descriptions):
            errors.append(f'site/{rel_html}: missing or empty <meta name="description">')

        visible_text = "".join(parser.text_chunks)
        if "GeoSweep" not in visible_text:
            errors.append(f"site/{rel_html}: missing 'GeoSweep' text")

        check_cloudflare_analytics(rel_html, content, parser, errors)

        if parser.inline_exec_scripts:
            errors.append(
                f"site/{rel_html}: found {len(parser.inline_exec_scripts)} inline executable <script> block(s) violating CSP script-src"
            )
        if parser.has_style_tag:
            errors.append(
                f"site/{rel_html}: inline <style> block violates zero-'unsafe-inline' CSP"
            )
        if parser.inline_style_count:
            errors.append(
                f"site/{rel_html}: {parser.inline_style_count} inline style=\"...\" attribute(s) violate zero-'unsafe-inline' CSP"
            )
        for csp in parser.csp_values:
            if "'unsafe-inline'" in csp:
                errors.append(f"site/{rel_html}: meta CSP must not contain 'unsafe-inline'")
            if rel_html != "index.html" and "unpkg.com" in csp:
                errors.append(
                    f"site/{rel_html}: unpkg.com CSP origin should be scoped to index.html only"
                )
        if (
            not parser.is_redirect
            and rel_html != "404.html"
            and not rel_html.startswith("docs/")
            and not rel_html.startswith("open/")
        ):
            hrefs = {
                val for tag, attr, val in parser.links if tag == "a" and attr == "href" and val
            }
            prefix = "../" * rel_html.count("/") or "./"
            if f"{prefix}legal.html" not in hrefs:
                errors.append(
                    f"site/{rel_html}: footer missing {prefix}legal.html disambiguation link"
                )

        for idx, block in enumerate(parser.ld_json_blocks, start=1):
            stripped_block = block.strip()
            if not stripped_block:
                errors.append(
                    f'site/{rel_html}: empty <script type="application/ld+json"> block #{idx}'
                )
                continue
            try:
                json.loads(stripped_block)
            except json.JSONDecodeError as exc:
                errors.append(f"site/{rel_html}: invalid JSON-LD block #{idx} ({exc})")

        allow_root_relative = rel_html == "404.html"
        for tag_name, attr_name, raw_val in parser.links:
            if raw_val is None or not raw_val.strip():
                errors.append(f"site/{rel_html}: <{tag_name} {attr_name}> is empty")
                continue
            _, err = resolve_site_target(
                html_path.parent,
                site_dir,
                raw_val,
                allow_root_relative=allow_root_relative,
                site_resolved=site_resolved,
                resolve_cache=resolve_cache,
                dir_entries_cache=dir_entries_cache,
            )
            if err:
                errors.append(f'site/{rel_html}: <{tag_name} {attr_name}="{raw_val}"> -> {err}')

        if cached_html is not None and file_stat is not None:
            if len(errors) == file_error_start:
                cached_html[rel_html] = {
                    "mtime_ns": file_stat.st_mtime_ns,
                    "size": file_stat.st_size,
                    "links": parser.links,
                }
            else:
                cached_html.pop(rel_html, None)

    return len(html_files)


def check_json_configs(
    site_dir: Path,
    errors: list[str],
    site_resolved: Path | None = None,
    resolve_cache: dict[tuple[Path, str, bool], tuple[Path | None, str | None]] | None = None,
    dir_entries_cache: dict[Path, dict[str, bool]] | None = None,
) -> None:
    """Check web manifest icon targets and the Android asset links array.

    Parameters
    ----------
    site_dir : Path
        Directory containing the published site.
    errors : list[str]
        Mutable diagnostic list extended with each violation.
    site_resolved : Path | None
        Resolved site root for containment checks, computed on demand if omitted.
    resolve_cache : dict[tuple[Path, str, bool], tuple[Path | None, str | None]] | None
        Optional shared cache of classified targets keyed by base, reference, and root
        policy.
    dir_entries_cache : dict[Path, dict[str, bool]] | None
        Optional directory listing cache updated as paths are visited.
    """
    manifest_path = site_dir / "site.webmanifest"
    if manifest_path.is_file():
        try:
            manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError) as exc:
            errors.append(f"site/site.webmanifest: invalid JSON ({exc})")
        else:
            icons = manifest.get("icons")
            if not isinstance(icons, list) or not icons:
                errors.append("site/site.webmanifest: missing non-empty 'icons' array")
            else:
                for idx, icon in enumerate(icons):
                    if not isinstance(icon, dict) or not isinstance(icon.get("src"), str):
                        errors.append(f"site/site.webmanifest: icon #{idx} missing 'src' string")
                        continue
                    _, err = resolve_site_target(
                        site_dir,
                        site_dir,
                        icon["src"],
                        site_resolved=site_resolved,
                        resolve_cache=resolve_cache,
                        dir_entries_cache=dir_entries_cache,
                    )
                    if err:
                        errors.append(
                            f"site/site.webmanifest: icon #{idx} src={icon['src']!r} -> {err}"
                        )

    assetlinks_path = site_dir / ".well-known" / "assetlinks.json"
    if assetlinks_path.is_file():
        try:
            assetlinks = json.loads(assetlinks_path.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError) as exc:
            errors.append(f"site/.well-known/assetlinks.json: invalid JSON ({exc})")
        else:
            if not isinstance(assetlinks, list) or not assetlinks:
                errors.append("site/.well-known/assetlinks.json: expected a non-empty JSON array")


def check_sitemap(
    site_dir: Path,
    errors: list[str],
    site_resolved: Path | None = None,
) -> int:
    """Check canonical sitemap locations against files under the site root.

    Parameters
    ----------
    site_dir : Path
        Directory containing the published site.
    errors : list[str]
        Mutable diagnostic list extended with each violation.
    site_resolved : Path | None
        Resolved site root for containment checks, computed on demand if omitted.

    Returns
    -------
    int
        Number of location elements, or zero for an absent or unreadable sitemap.
    """
    sitemap_path = site_dir / "sitemap.xml"
    if not sitemap_path.is_file():
        return 0

    try:
        tree = ET.parse(sitemap_path)  # noqa: S314 - local repository sitemap
    except (OSError, ET.ParseError) as exc:
        errors.append(f"site/sitemap.xml: XML parse error ({exc})")
        return 0

    root = tree.getroot()
    locs = root.findall(".//{*}loc")
    if not locs:
        errors.append("site/sitemap.xml: contains no <loc> entries")
        return 0

    if site_resolved is None:
        site_resolved = site_dir.resolve()
    target_cache: dict[str, tuple[bool, bool]] = {}

    for loc_elem in locs:
        loc_text = (loc_elem.text or "").strip()
        if not loc_text:
            errors.append("site/sitemap.xml: empty <loc> entry")
            continue

        matched_base = next(
            (base for base in SITEMAP_BASE_URLS if loc_text.startswith(base)),
            None,
        )
        if matched_base is None:
            errors.append(
                f"site/sitemap.xml: <loc>{loc_text}</loc> does not start with an expected base URL"
            )
            continue

        rel = loc_text[len(matched_base) :]
        rel = urllib.parse.unquote(urllib.parse.urlsplit(rel).path)
        if rel == "" or rel.endswith("/"):
            rel = f"{rel}index.html"

        cached = target_cache.get(rel)
        if cached is None:
            target = (site_dir / rel).resolve()
            cached = (target.is_relative_to(site_resolved), target.is_file())
            target_cache[rel] = cached
        in_site, is_file = cached
        if not in_site:
            errors.append(f"site/sitemap.xml: <loc>{loc_text}</loc> escapes site/")
        elif not is_file:
            errors.append(f"site/sitemap.xml: <loc>{loc_text}</loc> -> missing site/{rel}")

    return len(locs)


def strip_markdown_code(text: str) -> str:
    """Remove fenced blocks and inline code spans before scanning links.

    Parameters
    ----------
    text : str
        Markdown document with possible backtick or tilde fences.

    Returns
    -------
    str
        Remaining lines joined by newline characters.
    """
    lines: list[str] = []
    in_fence = False
    fence_marker = ""
    for line in text.splitlines():
        stripped = line.lstrip()
        if not in_fence:
            if stripped.startswith("```") or stripped.startswith("~~~"):
                in_fence = True
                fence_marker = stripped[:3]
                continue
            lines.append(INLINE_CODE_RE.sub("", line))
        else:
            if stripped.startswith(fence_marker):
                in_fence = False
                fence_marker = ""
    return "\n".join(lines)


def validate_press_kit_manifest(site_dir: Path, errors: list[str]) -> None:
    """Compare the recorded size and SHA-256 with the archive when both files exist.

    Parameters
    ----------
    site_dir : Path
        Directory containing the published site.
    errors : list[str]
        Mutable diagnostic list extended with each violation.
    """
    zip_path = site_dir / "press-kit.zip"
    manifest_path = site_dir / "press-kit.json"
    if not zip_path.is_file() or not manifest_path.is_file():
        return
    try:
        manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        errors.append(f"site/press-kit.json: invalid JSON ({exc})")
        return
    if not isinstance(manifest, dict):
        errors.append("site/press-kit.json: expected a JSON object")
        return
    try:
        with zip_path.open("rb") as archive:
            actual_size = os.fstat(archive.fileno()).st_size
            actual_sha = hashlib.file_digest(archive, "sha256").hexdigest()
    except OSError as exc:
        errors.append(f"site/press-kit.zip: failed to read for manifest check ({exc})")
        return
    if manifest.get("sizeBytes") != actual_size:
        errors.append(
            f"site/press-kit.json: sizeBytes mismatch (manifest={manifest.get('sizeBytes')}, actual={actual_size})"
        )
    manifest_sha = str(manifest.get("sha256", "")).lower()
    if manifest_sha != actual_sha:
        errors.append(
            f"site/press-kit.json: sha256 mismatch (manifest={manifest_sha!r}, actual={actual_sha!r})"
        )


def validate_press_kit_zip(
    site_dir: Path,
    errors: list[str],
    incremental_cache: _SiteCache | None = None,
) -> None:
    """Check ZIP integrity and required press assets unless a valid stamp matches.

    Parameters
    ----------
    site_dir : Path
        Directory containing the published site.
    errors : list[str]
        Mutable diagnostic list extended with each violation.
    incremental_cache : _SiteCache | None
        Mutable cache of successful checks, or None to force a fresh scan.
    """
    zip_path = site_dir / "press-kit.zip"
    if not zip_path.is_file():
        return
    zip_stat = None
    if incremental_cache is not None:
        try:
            zip_stat = zip_path.stat()
        except OSError:
            zip_stat = None
        cached_zip = incremental_cache.get("press_kit_zip")
        if (
            zip_stat is not None
            and isinstance(cached_zip, dict)
            and cached_zip.get("mtime_ns") == zip_stat.st_mtime_ns
            and cached_zip.get("size") == zip_stat.st_size
        ):
            return
    error_start = len(errors)
    try:
        with zipfile.ZipFile(zip_path, "r") as zf:
            bad_entry = zf.testzip()
            if bad_entry is not None:
                errors.append(f"site/press-kit.zip: corrupt entry {bad_entry!r}")
                return
            names = set(zf.namelist())
    except (OSError, zipfile.BadZipFile) as exc:
        errors.append(f"site/press-kit.zip: invalid archive ({exc})")
        return

    if not names:
        errors.append("site/press-kit.zip: archive is empty")
        return

    expected_entries = (
        "docs/FACT_SHEET.md",
        "docs/BRAND_CLEARSPACE_AND_CMYK_PRINT_SPEC.md",
        "docs/geosweep-brand-clearspace-guide.png",
        "screenshots/README.txt",
    )
    for entry in expected_entries:
        if entry not in names:
            errors.append(f"site/press-kit.zip: missing required entry {entry!r}")

    for prefix in ("logos/", "animated/", "social-and-qr/"):
        if not any(name.startswith(prefix) for name in names):
            errors.append(f"site/press-kit.zip: missing entries under {prefix!r}")

    if incremental_cache is not None and zip_stat is not None:
        if len(errors) == error_start:
            incremental_cache["press_kit_zip"] = {
                "mtime_ns": zip_stat.st_mtime_ns,
                "size": zip_stat.st_size,
            }
        else:
            incremental_cache.pop("press_kit_zip", None)


def extract_markdown_anchors(text: str) -> set[str]:
    """Build heading slugs and suffix duplicate headings in document order.

    Parameters
    ----------
    text : str
        Markdown source including any fenced code examples.

    Returns
    -------
    set[str]
        Heading anchors outside code fences, with numeric suffixes on duplicates.
    """
    anchors: set[str] = set()
    seen: dict[str, int] = {}
    in_fence = False
    fence_marker = ""
    for line in text.splitlines():
        stripped = line.lstrip()
        if not in_fence:
            if stripped.startswith("```") or stripped.startswith("~~~"):
                in_fence = True
                fence_marker = stripped[:3]
                continue
        else:
            if stripped.startswith(fence_marker):
                in_fence = False
                fence_marker = ""
            continue

        match = MARKDOWN_HEADING_RE.match(stripped)
        if not match:
            continue
        heading = MARKDOWN_INLINE_LINK_RE.sub(r"\1", match.group(1))
        heading = heading.replace("`", "")
        slug = HEADING_STRIP_RE.sub("", heading.lower()).replace(" ", "-")
        count = seen.get(slug, 0)
        seen[slug] = count + 1
        anchors.add(slug if count == 0 else f"{slug}-{count}")
    return anchors


def check_markdown_links(
    repo_root: Path,
    errors: list[str],
    repo_resolved: Path | None = None,
    dir_entries_cache: dict[Path, dict[str, bool]] | None = None,
) -> tuple[int, int]:
    """Check local Markdown paths and heading fragments outside code spans.

    Parameters
    ----------
    repo_root : Path
        Repository root containing the source files.
    errors : list[str]
        Mutable diagnostic list extended with each violation.
    repo_resolved : Path | None
        Resolved repository directory used to identify generated build paths.
    dir_entries_cache : dict[Path, dict[str, bool]] | None
        Optional directory listing cache updated as paths are visited.

    Returns
    -------
    tuple[int, int]
        Number of documents selected and local links or anchors encountered.
    """
    md_files: list[Path] = []
    for root_doc in ("README.md", "PRIVACY.md", "THIRD_PARTY_NOTICES.md", "SECURITY.md"):
        doc_path = repo_root / root_doc
        if doc_path.is_file():
            md_files.append(doc_path)
        else:
            errors.append(f"Missing {root_doc} at repository root")

    for optional_root_doc in ("CONTRIBUTING.md", "START-EMULATOR.md", "AGENTS.md"):
        doc_path = repo_root / optional_root_doc
        if doc_path.is_file():
            md_files.append(doc_path)

    docs_dir = repo_root / "docs"
    if docs_dir.is_dir():
        md_files.extend(sorted(docs_dir.rglob("*.md")))

    agents_dir = repo_root / ".agents"
    if agents_dir.is_dir():
        md_files.extend(sorted(agents_dir.rglob("*.md")))

    if repo_resolved is None:
        repo_resolved = repo_root.resolve()
    if dir_entries_cache is None:
        dir_entries_cache = {}
    resolve_cache: dict[tuple[Path, str], tuple[bool, bool, Path]] = {}
    anchors_cache: dict[Path, set[str]] = {}

    def _get_anchors(target_md: Path) -> set[str]:
        if target_md not in anchors_cache:
            try:
                anchors_cache[target_md] = extract_markdown_anchors(
                    target_md.read_text(encoding="utf-8")
                )
            except OSError:
                anchors_cache[target_md] = set()
        return anchors_cache[target_md]

    link_count = 0
    for md_path in md_files:
        rel_md = md_path.relative_to(repo_root).as_posix()
        try:
            raw_text = md_path.read_text(encoding="utf-8")
        except OSError as exc:
            errors.append(f"{rel_md}: failed to read ({exc})")
            continue

        cleaned_text = strip_markdown_code(raw_text)
        md_parent = md_path.parent
        for match in MARKDOWN_LINK_RE.finditer(cleaned_text):
            raw_target = match.group(1).strip()
            if not raw_target:
                continue
            if raw_target.startswith("<") and ">" in raw_target:
                target = raw_target[1 : raw_target.index(">")].strip()
            else:
                target = raw_target.split()[0]

            lower_target = target.lower()
            if any(lower_target.startswith(scheme) for scheme in IGNORED_LINK_SCHEMES):
                continue

            parts = urllib.parse.urlsplit(target)
            path_part = urllib.parse.unquote(parts.path)
            fragment = urllib.parse.unquote(parts.fragment).lower()

            if not path_part:
                if fragment:
                    link_count += 1
                    if fragment not in _get_anchors(md_path.resolve()):
                        errors.append(f"{rel_md}: broken Markdown anchor ({target})")
                continue

            link_count += 1
            cache_key = (md_parent, path_part)
            cached = resolve_cache.get(cache_key)
            if cached is None:
                resolved = _resolve_path(md_parent, path_part)
                skip_build = False
                if resolved.is_relative_to(repo_resolved):
                    skip_build = "build" in resolved.relative_to(repo_resolved).parts
                cached = (
                    skip_build,
                    skip_build or _entry_is_file(resolved, dir_entries_cache) is not None,
                    resolved,
                )
                resolve_cache[cache_key] = cached
            skip_build, exists, resolved = cached
            if skip_build:
                continue
            if not exists:
                errors.append(f"{rel_md}: broken Markdown link ({target})")
            elif (
                fragment
                and resolved.suffix.lower() == ".md"
                and resolved.is_file()
                and fragment not in _get_anchors(resolved)
            ):
                errors.append(f"{rel_md}: broken Markdown anchor ({target})")

    return len(md_files), link_count


def check_no_duplicate_library_configs(repo_root: Path, errors: list[str]) -> None:
    """Report duplicated canonical configuration and Kotlin text handoffs.

    Parameters
    ----------
    repo_root : Path
        Repository root containing the source files.
    errors : list[str]
        Mutable diagnostic list extended with each violation.
    """
    lib_dir = repo_root / "library"
    if not lib_dir.is_dir():
        return
    dup_configs: list[str] = []
    handoffs: list[str] = []
    for dirpath, _dirnames, filenames in os.walk(lib_dir):
        for fname in filenames:
            if fname in CANONICAL_ONLY_CONFIGS_SET:
                rel = (Path(dirpath) / fname).relative_to(repo_root).as_posix()
                dup_configs.append(rel)
            if fname.endswith(".kt.txt"):
                rel = (Path(dirpath) / fname).relative_to(repo_root).as_posix()
                handoffs.append(rel)
    for rel in sorted(dup_configs):
        errors.append(f"Stale duplicate config in library/: {rel}")
    for rel in sorted(handoffs):
        errors.append(f"Stale standalone source handoff in library/: {rel}")


def check_hardened_repo_hygiene(repo_root: Path, site_dir: Path, errors: list[str]) -> None:
    """Check corpus size, DOM usage, Android attribution, and catalog encoding.

    Parameters
    ----------
    repo_root : Path
        Repository root containing the source files.
    site_dir : Path
        Directory containing the published site.
    errors : list[str]
        Mutable diagnostic list extended with each violation.
    """
    llms_txt = site_dir / "llms.txt"
    if llms_txt.is_file():
        llms_size = llms_txt.stat().st_size
        if llms_size >= 5120:
            errors.append(f"site/llms.txt exceeds 5 KiB limit ({llms_size} bytes)")

    for js_name in ("app.js", "status.js"):
        js_path = site_dir / js_name
        if js_path.is_file():
            js_text = js_path.read_text(encoding="utf-8")
            js_no_comments = re.sub(r"/\*.*?\*/", "", js_text, flags=re.DOTALL)
            js_no_comments = re.sub(r"//[^\n]*", "", js_no_comments)
            if re.search(r"\binnerHTML\b", js_no_comments):
                errors.append(f"site/{js_name}: innerHTML usage violates strict DOM hygiene")

    strings_xml = repo_root / "app" / "src" / "main" / "res" / "values" / "strings.xml"
    if strings_xml.is_file() and "Security Crypto" in strings_xml.read_text(encoding="utf-8"):
        errors.append(
            "app/src/main/res/values/strings.xml: stale 'Security Crypto' attribution found"
        )

    catalog_json = repo_root / "app" / "src" / "main" / "assets" / "default_ogc_catalog.json"
    if catalog_json.is_file():
        raw = catalog_json.read_bytes()
        if raw.startswith(b"\xef\xbb\xbf"):
            errors.append("default_ogc_catalog.json contains forbidden UTF-8 BOM")
        else:
            try:
                json.loads(raw.decode("utf-8"))
            except json.JSONDecodeError as exc:
                errors.append(f"default_ogc_catalog.json: invalid JSON ({exc})")


def _load_incremental_cache(cache_path: Path, script_path: Path) -> _SiteCache:
    """Reuse cached checks only when the validator size and modification time match.

    Parameters
    ----------
    cache_path : Path
        JSON cache file to inspect.
    script_path : Path
        Validator script used to invalidate stale entries.

    Returns
    -------
    _SiteCache
        Matching cache, newly initialized state, or an empty mapping if stat fails.
    """
    try:
        st = script_path.stat()
        sig = [st.st_mtime_ns, st.st_size]
    except OSError:
        return {}
    if cache_path.is_file():
        try:
            data = json.loads(cache_path.read_text(encoding="utf-8"))
            if isinstance(data, dict) and data.get("validator_sig") == sig:
                return cast(_SiteCache, data)
        except (OSError, json.JSONDecodeError):
            pass
    return {"validator_sig": sig, "html": {}}


def _save_incremental_cache(cache_path: Path, data: _SiteCache) -> None:
    """Persist successful checks when the cache directory is writable.

    Parameters
    ----------
    cache_path : Path
        Output JSON location.
    data : _SiteCache
        Validator signature and successful HTML and archive checks.
    """
    try:
        cache_path.parent.mkdir(parents=True, exist_ok=True)
        cache_path.write_text(json.dumps(data), encoding="utf-8")
    except OSError:
        pass


def check_current_sources(site_dir: Path, errors: list[str]) -> None:
    # Keep historical release notes and v1.0.1 privacy disclosures intact.
    """Find retired request origins and obsolete product claims on current pages.

    Parameters
    ----------
    site_dir : Path
        Directory containing the published site.
    errors : list[str]
        Mutable diagnostic list extended with each violation.
    """
    retired = re.compile(
        r"(?:tiles\.versatiles\.org|api\.open-meteo\.com|edr\.geosweep\.app)", re.I
    )
    for rel in ("hero-map.js", "status.js", "_headers"):
        path = site_dir / rel
        if path.is_file() and retired.search(path.read_text(encoding="utf-8")):
            errors.append(f"{rel}: retired provider in an active web request or CSP")
    for path in site_dir.rglob("*.html"):
        page = path.read_text(encoding="utf-8")
        for meta in re.findall(r"<meta[^>]+Content-Security-Policy[^>]+>", page, re.I):
            if retired.search(meta):
                errors.append(f"{path.name}: retired CSP origin")
        if path.name in {
            "features.html",
            "index.html",
            "science-and-accuracy.html",
            "widget-and-hud.html",
        } and re.search(
            r"11\.8\.0|2\.9\.1|SatCORPS|WGS84 geodesic (?:range )?rings|2 km, 5 km, and 10 km",
            page,
            re.I,
        ):
            errors.append(f"{path.name}: stale version, feed, or range-ring claim")


def main() -> int:
    """Run site and Markdown validation and print counts and diagnostics.

    Returns
    -------
    int
        One for a missing site or validation errors, otherwise zero. Local runs refresh
        the cache unless --full is supplied.
    """
    repo_root = Path(__file__).resolve().parent.parent.parent
    site_dir = repo_root / "site"
    errors: list[str] = []

    if not site_dir.is_dir():
        print(f"FAIL: site directory not found at {site_dir}", file=sys.stderr)
        return 1

    use_cache = (
        "--full" not in sys.argv[1:]
        and not os.environ.get("CI")
        and not os.environ.get("GITHUB_ACTIONS")
    )
    cache_path = repo_root / ".cache" / "validate_site.json"
    incremental_cache = (
        _load_incremental_cache(cache_path, Path(__file__).resolve()) if use_cache else None
    )

    site_resolved = site_dir.resolve()
    resolve_cache: dict[tuple[Path, str, bool], tuple[Path | None, str | None]] = {}
    dir_entries_cache: dict[Path, dict[str, bool]] = {}

    check_required_files(site_dir, errors)
    check_current_sources(site_dir, errors)
    check_cloudflare_headers(site_dir, errors)
    validate_press_kit_zip(site_dir, errors, incremental_cache=incremental_cache)
    validate_press_kit_manifest(site_dir, errors)
    html_count = check_html_files(
        site_dir,
        errors,
        site_resolved=site_resolved,
        resolve_cache=resolve_cache,
        dir_entries_cache=dir_entries_cache,
        incremental_cache=incremental_cache,
    )
    check_json_configs(
        site_dir,
        errors,
        site_resolved=site_resolved,
        resolve_cache=resolve_cache,
        dir_entries_cache=dir_entries_cache,
    )
    sitemap_count = check_sitemap(site_dir, errors, site_resolved=site_resolved)
    md_count, md_link_count = check_markdown_links(
        repo_root,
        errors,
        repo_resolved=repo_root,
        dir_entries_cache=dir_entries_cache,
    )
    check_no_duplicate_library_configs(repo_root, errors)
    check_hardened_repo_hygiene(repo_root, site_dir, errors)

    if incremental_cache is not None:
        _save_incremental_cache(cache_path, incremental_cache)

    print(
        "Validation summary: "
        f"required_files={len(REQUIRED_SITE_FILES)}, "
        f"html_files={html_count}, "
        f"sitemap_urls={sitemap_count}, "
        f"markdown_files={md_count}, "
        f"markdown_relative_links={md_link_count}, "
        f"errors={len(errors)}"
    )

    if errors:
        for err in errors:
            print(f"ERROR: {err}", file=sys.stderr)
        return 1

    print("PASS: All site and Markdown validation checks succeeded.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
