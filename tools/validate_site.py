#!/usr/bin/env python3
"""Validate GeoSweep static website under site/ and repository Markdown links."""

from __future__ import annotations

import json
import re
import sys
import urllib.parse
import xml.etree.ElementTree as ET
import zipfile
from html.parser import HTMLParser
from pathlib import Path

REQUIRED_SITE_FILES = (
    ".nojekyll",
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
    "open/index.html",
    "open/open-intent-deeplink.js",
    "press-kit.json",
    "schemas/portable-config.v1.schema.json",
)

SITEMAP_BASE_URLS = (
    "https://geosweep.app/",
)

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

CLOUDFLARE_BEACON_SNIPPET = (
    "<!-- Cloudflare Web Analytics -->"
    "<script type='module' src='https://static.cloudflareinsights.com/beacon.min.js' "
    "data-cf-beacon='{\"token\": \"b8aab094006b4e148442457b24854258\"}'>"
    "</script><!-- End Cloudflare Web Analytics -->"
)
CLOUDFLARE_SCRIPT_ORIGIN = "https://static.cloudflareinsights.com"
CLOUDFLARE_CONNECT_ORIGIN = "https://cloudflareinsights.com"

MARKDOWN_LINK_RE = re.compile(r"!?\[[^\]]*\]\(([^)\r\n]+)\)")


class SiteHtmlParser(HTMLParser):
    """Collect title, meta description, text, href/src attributes, and JSON-LD blocks."""

    def __init__(self) -> None:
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
        elif tag_lower == "style":
            if self._skip_text_depth > 0:
                self._skip_text_depth -= 1

    def handle_data(self, data: str) -> None:
        if self.in_title:
            self.title_chunks.append(data)
        if self.in_ld_json:
            self.ld_json_chunks.append(data)
        if self.in_exec_script:
            self.exec_script_chunks.append(data)
        if self._skip_text_depth == 0:
            self.text_chunks.append(data)


def resolve_site_target(
    base_dir: Path, site_dir: Path, raw_ref: str, allow_root_relative: bool = False
) -> tuple[Path | None, str | None]:
    """Resolve a relative href/src inside site/ and verify it exists."""
    ref = raw_ref.strip()
    if not ref:
        return None, "empty reference"
    if ref.startswith("/"):
        if not allow_root_relative:
            return None, f"root-relative path not allowed: {raw_ref!r}"
        parsed = urllib.parse.urlsplit(ref)
        rel_path = urllib.parse.unquote(parsed.path).lstrip("/")
        resolved = (site_dir / (rel_path or "index.html")).resolve()
        site_resolved = site_dir.resolve()
        if not resolved.is_relative_to(site_resolved):
            return None, f"reference escapes site/ directory: {raw_ref!r}"
        if resolved.is_file():
            return resolved, None
        if resolved.is_dir() and (resolved / "index.html").is_file():
            return resolved / "index.html", None
        return None, f"target does not exist: {raw_ref!r}"
    if ref.startswith("#"):
        return None, None
    lower_ref = ref.lower()
    if any(lower_ref.startswith(scheme) for scheme in IGNORED_LINK_SCHEMES):
        return None, None

    parsed = urllib.parse.urlsplit(ref)
    rel_path = urllib.parse.unquote(parsed.path)
    if not rel_path:
        return None, f"relative reference has empty path: {raw_ref!r}"

    resolved = (base_dir / rel_path).resolve()
    site_resolved = site_dir.resolve()
    if not resolved.is_relative_to(site_resolved):
        return None, f"reference escapes site/ directory: {raw_ref!r}"

    if resolved.is_file():
        return resolved, None
    if resolved.is_dir():
        index_file = resolved / "index.html"
        if index_file.is_file():
            return index_file, None
        return None, f"directory target missing index.html: {raw_ref!r}"
    return None, f"target does not exist: {raw_ref!r}"


def check_cloudflare_analytics(
    rel_html: str, content: str, parser: SiteHtmlParser, errors: list[str]
) -> None:
    """Enforce exact Cloudflare Web Analytics beacon and CSP origins on content pages."""
    if parser.is_redirect:
        return

    snippet_count = content.count(CLOUDFLARE_BEACON_SNIPPET)
    if snippet_count != 1:
        errors.append(
            f"site/{rel_html}: expected exact Cloudflare Web Analytics snippet once, found {snippet_count}"
        )

    beacon_refs = content.count("beacon.min.js")
    if beacon_refs != 1:
        errors.append(
            f"site/{rel_html}: expected 1 beacon.min.js reference, found {beacon_refs}"
        )

    start_comments = content.count("<!-- Cloudflare Web Analytics -->")
    end_comments = content.count("<!-- End Cloudflare Web Analytics -->")
    if start_comments != 1 or end_comments != 1:
        errors.append(
            f"site/{rel_html}: expected 1 start/end Cloudflare comment pair, found {start_comments}/{end_comments}"
        )

    if parser.csp_values:
        csp = parser.csp_values[-1]
        if CLOUDFLARE_SCRIPT_ORIGIN not in csp:
            errors.append(
                f"site/{rel_html}: CSP missing {CLOUDFLARE_SCRIPT_ORIGIN}"
            )
        if CLOUDFLARE_CONNECT_ORIGIN not in csp:
            errors.append(
                f"site/{rel_html}: CSP missing {CLOUDFLARE_CONNECT_ORIGIN}"
            )


def check_cloudflare_headers(site_dir: Path, errors: list[str]) -> None:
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
    four_oh_four = site_dir / "404.html"
    if four_oh_four.exists():
        f_txt = four_oh_four.read_text(encoding="utf-8")
        if re.search(r'(?:href|src)="\./(?:assets/|styles\.css|app\.js)', f_txt):
            errors.append("404.html must use root-relative / paths instead of ./ (404_REL_ASSET)")
    if (site_dir / "CNAME").exists() and (site_dir / "_headers").exists():
        print("WARN: site/_headers is ignored by GitHub Pages; verify live headers with python tools/check_live_headers.py (AUD-01).")
    for rel in REQUIRED_SITE_FILES:
        path = site_dir / rel
        if not path.is_file():
            errors.append(f"Missing required site file: site/{rel}")


def check_html_files(site_dir: Path, errors: list[str]) -> int:
    html_files = sorted(site_dir.rglob("*.html"))
    if not html_files:
        errors.append("No HTML files found under site/")
        return 0

    for html_path in html_files:
        rel_html = html_path.relative_to(site_dir).as_posix()
        try:
            content = html_path.read_text(encoding="utf-8")
        except OSError as exc:
            errors.append(f"site/{rel_html}: failed to read ({exc})")
            continue

        lower_content = content.lower()
        for banned in BANNED_HTML_TERMS:
            if banned.lower() in lower_content:
                errors.append(
                    f"site/{rel_html}: contains banned or inaccurate term {banned!r}"
                )

        parser = SiteHtmlParser()
        try:
            parser.feed(content)
            parser.close()
        except Exception as exc:  # noqa: BLE001
            errors.append(f"site/{rel_html}: HTML parse error ({exc})")
            continue

        title_text = "".join(parser.title_chunks).strip()
        if not title_text:
            errors.append(f"site/{rel_html}: missing or empty <title>")

        if not any(desc for desc in parser.meta_descriptions):
            errors.append(
                f"site/{rel_html}: missing or empty <meta name=\"description\">"
            )

        visible_text = "".join(parser.text_chunks)
        if "GeoSweep" not in visible_text:
            errors.append(f"site/{rel_html}: missing 'GeoSweep' text")

        check_cloudflare_analytics(rel_html, content, parser, errors)

        if parser.inline_exec_scripts:
            errors.append(
                f"site/{rel_html}: found {len(parser.inline_exec_scripts)} inline executable <script> block(s) violating CSP script-src"
            )
        if parser.has_style_tag:
            errors.append(f"site/{rel_html}: inline <style> block violates zero-'unsafe-inline' CSP")
        if parser.inline_style_count:
            errors.append(f"site/{rel_html}: {parser.inline_style_count} inline style=\"...\" attribute(s) violate zero-'unsafe-inline' CSP")
        for csp in parser.csp_values:
            if "'unsafe-inline'" in csp:
                errors.append(f"site/{rel_html}: meta CSP must not contain 'unsafe-inline'")
            if rel_html != "index.html" and "unpkg.com" in csp:
                errors.append(f"site/{rel_html}: unpkg.com CSP origin should be scoped to index.html only")
        if not parser.is_redirect and rel_html != "404.html" and not rel_html.startswith("docs/") and not rel_html.startswith("open/"):
            hrefs = {val for tag, attr, val in parser.links if tag == "a" and attr == "href" and val}
            if "./legal.html" not in hrefs:
                errors.append(f"site/{rel_html}: footer missing ./legal.html disambiguation link")

        for idx, block in enumerate(parser.ld_json_blocks, start=1):
            stripped_block = block.strip()
            if not stripped_block:
                errors.append(
                    f"site/{rel_html}: empty <script type=\"application/ld+json\"> block #{idx}"
                )
                continue
            try:
                json.loads(stripped_block)
            except json.JSONDecodeError as exc:
                errors.append(
                    f"site/{rel_html}: invalid JSON-LD block #{idx} ({exc})"
                )

        allow_root_relative = rel_html == "404.html"
        for tag_name, attr_name, raw_val in parser.links:
            if raw_val is None or not raw_val.strip():
                errors.append(
                    f"site/{rel_html}: <{tag_name} {attr_name}> is empty"
                )
                continue
            _, err = resolve_site_target(
                html_path.parent, site_dir, raw_val, allow_root_relative=allow_root_relative
            )
            if err:
                errors.append(
                    f"site/{rel_html}: <{tag_name} {attr_name}=\"{raw_val}\"> -> {err}"
                )

    return len(html_files)


def check_json_configs(site_dir: Path, errors: list[str]) -> None:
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
                        errors.append(
                            f"site/site.webmanifest: icon #{idx} missing 'src' string"
                        )
                        continue
                    _, err = resolve_site_target(site_dir, site_dir, icon["src"])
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
                errors.append(
                    "site/.well-known/assetlinks.json: expected a non-empty JSON array"
                )


def check_sitemap(site_dir: Path, errors: list[str]) -> int:
    sitemap_path = site_dir / "sitemap.xml"
    if not sitemap_path.is_file():
        return 0

    try:
        tree = ET.parse(sitemap_path)
    except (OSError, ET.ParseError) as exc:
        errors.append(f"site/sitemap.xml: XML parse error ({exc})")
        return 0

    root = tree.getroot()
    locs = [
        elem for elem in root.iter()
        if elem.tag == "loc" or elem.tag.endswith("}loc")
    ]
    if not locs:
        errors.append("site/sitemap.xml: contains no <loc> entries")
        return 0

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

        rel = loc_text[len(matched_base):]
        rel = urllib.parse.unquote(urllib.parse.urlsplit(rel).path)
        if rel == "" or rel.endswith("/"):
            rel = f"{rel}index.html"

        target = (site_dir / rel).resolve()
        if not target.is_relative_to(site_dir.resolve()):
            errors.append(
                f"site/sitemap.xml: <loc>{loc_text}</loc> escapes site/"
            )
        elif not target.is_file():
            errors.append(
                f"site/sitemap.xml: <loc>{loc_text}</loc> -> missing site/{rel}"
            )

    return len(locs)


def strip_markdown_code(text: str) -> str:
    """Remove fenced code blocks and inline code spans before scanning links."""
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
            lines.append(re.sub(r"`[^`\n]+`", "", line))
        else:
            if stripped.startswith(fence_marker):
                in_fence = False
                fence_marker = ""
    return "\n".join(lines)


def validate_press_kit_zip(site_dir: Path, errors: list[str]) -> None:
    zip_path = site_dir / "press-kit.zip"
    if not zip_path.is_file():
        return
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


def check_markdown_links(repo_root: Path, errors: list[str]) -> tuple[int, int]:
    md_files: list[Path] = []
    for root_doc in ("README.md", "PRIVACY.md", "THIRD_PARTY_NOTICES.md", "SECURITY.md"):
        doc_path = repo_root / root_doc
        if doc_path.is_file():
            md_files.append(doc_path)
        else:
            errors.append(f"Missing {root_doc} at repository root")

    docs_dir = repo_root / "docs"
    if docs_dir.is_dir():
        md_files.extend(sorted(docs_dir.rglob("*.md")))

    link_count = 0
    for md_path in md_files:
        rel_md = md_path.relative_to(repo_root).as_posix()
        try:
            raw_text = md_path.read_text(encoding="utf-8")
        except OSError as exc:
            errors.append(f"{rel_md}: failed to read ({exc})")
            continue

        cleaned_text = strip_markdown_code(raw_text)
        for match in MARKDOWN_LINK_RE.finditer(cleaned_text):
            raw_target = match.group(1).strip()
            if not raw_target:
                continue
            if raw_target.startswith("<") and ">" in raw_target:
                target = raw_target[1:raw_target.index(">")].strip()
            else:
                target = raw_target.split()[0]

            lower_target = target.lower()
            if target.startswith("#") or any(
                lower_target.startswith(scheme) for scheme in IGNORED_LINK_SCHEMES
            ):
                continue

            link_count += 1
            path_part = urllib.parse.unquote(urllib.parse.urlsplit(target).path)
            if not path_part:
                continue
            resolved = (md_path.parent / path_part).resolve()
            if resolved.is_relative_to(repo_root.resolve()):
                rel_parts = resolved.relative_to(repo_root.resolve()).parts
                if "build" in rel_parts:
                    continue
            if not resolved.exists():
                errors.append(f"{rel_md}: broken Markdown link ({target})")

    return len(md_files), link_count


def check_no_duplicate_library_configs(repo_root: Path, errors: list[str]) -> None:
    lib_dir = repo_root / "library"
    if not lib_dir.is_dir():
        return
    for fname in CANONICAL_ONLY_CONFIGS:
        for dup in lib_dir.rglob(fname):
            errors.append(f"Stale duplicate config in library/: {dup.relative_to(repo_root).as_posix()}")
    for handoff in lib_dir.rglob("*.kt.txt"):
        errors.append(f"Stale standalone source handoff in library/: {handoff.relative_to(repo_root).as_posix()}")


def check_hardened_repo_hygiene(repo_root: Path, site_dir: Path, errors: list[str]) -> None:
    llms_txt = site_dir / "llms.txt"
    if llms_txt.is_file() and llms_txt.stat().st_size >= 5120:
        errors.append(f"site/llms.txt exceeds 5 KiB limit ({llms_txt.stat().st_size} bytes)")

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
        errors.append("app/src/main/res/values/strings.xml: stale 'Security Crypto' attribution found")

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


def main() -> int:
    repo_root = Path(__file__).resolve().parent.parent
    site_dir = repo_root / "site"
    errors: list[str] = []

    if not site_dir.is_dir():
        print(f"FAIL: site directory not found at {site_dir}", file=sys.stderr)
        return 1

    check_required_files(site_dir, errors)
    check_cloudflare_headers(site_dir, errors)
    validate_press_kit_zip(site_dir, errors)
    html_count = check_html_files(site_dir, errors)
    check_json_configs(site_dir, errors)
    sitemap_count = check_sitemap(site_dir, errors)
    md_count, md_link_count = check_markdown_links(repo_root, errors)
    check_no_duplicate_library_configs(repo_root, errors)
    check_hardened_repo_hygiene(repo_root, site_dir, errors)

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
