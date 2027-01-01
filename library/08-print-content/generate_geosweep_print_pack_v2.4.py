#!/usr/bin/env python3
"""Generate GeoSweep print layouts, previews, web assets, and distribution archives.

Generates the complete, flashy, press-ready print & web-downloadable collateral
suite for GeoSweep (Android Mobile HUD, Jetpack Glance Widgets, Android Auto).

Outputs (configurable via --formats pdf,svg,png,web):
  1. Print-Quality PDFs (300 DPI Vector, 0.125" bleed & crop marks):
     - GeoSweep_Postcard_6x4_PrintReady_v2.pdf         (2 pages: Front + Back)
     - GeoSweep_SlickSheet_OnePager_8.5x11_v2.pdf      (2 pages: Executive + Tech Spec)
     - GeoSweep_ContactCards_3.5x2_PrintReady_v2.pdf   (4 pages: Night F/B + Day F/B)
     - GeoSweep_ContactCards_10Up_LetterSheet_v2.pdf   (2 pages: Duplex 10-Up Sheet)
     - GeoSweep_Print_Brand_Guide_and_Specs_v2.pdf     (2 pages: Brand, CUD & Print Specs)
  2. Standalone Vector SVGs (editable / web-ready):
     - svg/GeoSweep_Emblem_Supercell_v2.svg
     - svg/GeoSweep_HUD_Radar_Instrument_v2.svg
     - svg/GeoSweep_Postcard_Front_v2.svg
     - svg/GeoSweep_Postcard_Back_v2.svg
     - svg/GeoSweep_ContactCard_Night_Front_v2.svg
     - svg/GeoSweep_ContactCard_Night_Back_v2.svg
     - svg/GeoSweep_ContactCard_Day_Front_v2.svg
  3. High-Resolution 300 DPI PNGs (rendered via pdftoppm):
     - png/GeoSweep_Postcard_Front_300dpi_v2.png & Back
     - png/GeoSweep_SlickSheet_Page1_Executive_300dpi_v2.png & Page2_TechSpec
     - png/GeoSweep_ContactCard_Night_Front_300dpi_v2.png & Back
     - png/GeoSweep_ContactCard_Day_Front_300dpi_v2.png & Back
     - png/GeoSweep_BrandGuide_Page1_Colors_300dpi_v2.png & Page2_PrintSpecs
  4. Website Integration & Standalone Page:
     - print-media.html                   (Complete standalone geosweep.app/print-media.html page)
     - print-media-manifest.json          (SHA-256, byte sizes, dimensions, alt text)
     - website_print_media_section.html   (Drop-in section snippet for press-kit.html)
     - WEBSITE_PRINT_MEDIA_MARKETING_COPY.md

Requirements:
  pip install weasyprint reportlab
  System binary (for PNG export): pdftoppm (poppler-utils)

Usage:
  python3 generate_geosweep_print_pack_v2.4.py
  python3 generate_geosweep_print_pack_v2.4.py --config print_pack_v2.4_config.json --out-dir ./output
  python3 generate_geosweep_print_pack_v2.4.py --no-crop-marks --formats pdf,svg,png,web
"""

from __future__ import annotations

import argparse
import base64
from collections.abc import Mapping, Sequence
from datetime import UTC, datetime
import hashlib
import html
from io import BytesIO
import json
import os
from pathlib import Path
import shutil
import subprocess
from typing import NotRequired, Protocol, TypedDict, cast
import zipfile

from PIL import Image
from reportlab.graphics.barcode import qr as rl_qr
import weasyprint

# ---------------------------------------------------------------------------
# Brand Tokens (Calibrated Screen HEX & Press CMYK)
# ---------------------------------------------------------------------------
BRAND_SWATCHES = [
    (
        "SweepNavy950",
        "#090F1A",
        "C85 M70 Y50 K75",
        "Primary Night HUD canvas & dark print background (280% TAC)",
        "#F8FAFC",
    ),
    (
        "SweepSlate900",
        "#0F172A",
        "C88 M74 Y46 K65",
        "Elevated HUD glass cards & daylight primary text",
        "#F8FAFC",
    ),
    (
        "SweepSlate800",
        "#1E293B",
        "C82 M65 Y40 K50",
        "Secondary dark containers & telemetry panels",
        "#F8FAFC",
    ),
    (
        "SweepBorder700",
        "#334155",
        "C72 M54 Y36 K30",
        "1 pt structural hairlines & glass card edges",
        "#F8FAFC",
    ),
    (
        "SweepCyan400",
        "#38BDF8",
        "C68 M10 Y0 K0",
        "Radar sweep beam, WGS84 rings, & dark-mode glow",
        "#090F1A",
    ),
    (
        "SweepBlue600",
        "#0284C7",
        "C88 M35 Y0 K0",
        "Primary action fills, heading chevron, & GPS puck",
        "#FFFFFF",
    ),
    (
        "DayActionBlue",
        "#0369A1",
        "C92 M45 Y5 K10",
        "WCAG AA daylight links, labels, & light badges",
        "#FFFFFF",
    ),
    (
        "StatusLiveGreen",
        "#10B981",
        "C76 M0 Y58 K0",
        "LIVE telemetry indicator & zero-tracker badges",
        "#090F1A",
    ),
    (
        "StatusWarnAmber",
        "#F59E0B",
        "C0 M42 Y96 K0",
        "STALE >=10m badge, HTTP 429 backoff, & Safe-Mode",
        "#090F1A",
    ),
    (
        "Radar Green",
        "#16A34A",
        "C82 M10 Y90 K2",
        "Classic NEXRAD reflectivity (light-moderate dBZ)",
        "#FFFFFF",
    ),
    (
        "Radar Yellow",
        "#FACC15",
        "C2 M16 Y95 K0",
        "Classic NEXRAD reflectivity (moderate-heavy dBZ)",
        "#090F1A",
    ),
    (
        "Radar Orange",
        "#F97316",
        "C0 M66 Y95 K0",
        "Classic NEXRAD reflectivity (heavy dBZ)",
        "#090F1A",
    ),
    (
        "Supercell Red",
        "#EF4444",
        "C0 M84 Y76 K0",
        "Classic NEXRAD supercell core (severe dBZ)",
        "#FFFFFF",
    ),
]

CUD_SWATCHES = [
    ("CUD Light", "#38BDF8", "Sky Blue"),
    ("CUD Mod", "#0072B2", "Deep Blue"),
    ("CUD Mod-Hvy", "#F0E442", "Yellow"),
    ("CUD Heavy", "#E69F00", "Amber"),
    ("CUD Severe", "#CC79A7", "Magenta"),
    ("CUD Extreme", "#E11D48", "Crimson"),
]


# ReportLab populates this matrix dynamically. Its public stubs omit widget.qr.
class _QrMatrix(Protocol):
    modules: Sequence[Sequence[bool]]

    def make(self) -> None:
        """Populate the encoded module matrix."""
        ...


class _QrWidget(Protocol):
    qr: _QrMatrix


class _ZipPart(TypedDict):
    items: list[zipfile.ZipInfo]
    sz: int


class _Asset(TypedDict):
    filename: str
    path: str
    format: str
    title: str
    dimensions: str
    sizeBytes: int
    sizeHuman: str
    sha256: str
    alt: str


class _Manifest(TypedDict):
    product: str
    version: str
    packVersion: str
    updatedUtc: str
    license: str
    assetCount: int
    assets: list[_Asset]
    units: NotRequired[str]


class _Postcard(TypedDict):
    eyebrow: str
    headline: str
    subheadline: str
    proof_pills: list[str]
    back_heading: str
    back_bullets: list[str]
    cta_title: str
    cta_subtitle: str
    qr_url: str
    return_address: list[str]


class _SlickSheet(TypedDict):
    eyebrow: str
    headline: str
    lead: str
    metrics: list[dict[str, str]]
    surfaces: list[dict[str, str]]
    specs_table: list[list[str]]
    audiences: list[dict[str, str]]
    qr_url: str


class _PrintOptions(TypedDict, total=False):
    include_crop_marks: bool
    bleed_in: float
    png_dpi: int
    large_format_png_dpi: int
    pullup_png_dpi: int
    units: str


class _Theme(TypedDict):
    id: str
    slug: str
    title: str
    subtitle: str
    mode: str
    accent: str
    artwork: str
    back_kicker: str
    back_heading: str
    card_pills: list[str]
    clean_crop: list[float]


class _ConferencePoster(TypedDict):
    width_in: float
    height_in: float
    bleed_in: float
    eyebrow: str
    headline: str
    lead: str
    cta_title: str
    cta_subtitle: str
    qr_url: str
    qr_caption: str


class _TabletopBanner(TypedDict):
    width_in: float
    height_in: float
    bleed_in: float
    eyebrow: str
    headline: str
    subheadline: str
    proof_pills: list[str]
    cta_title: str
    cta_subtitle: str
    qr_url: str


class _PullupBanner(TypedDict):
    width_in: float
    height_in: float
    bleed_in: float
    bottom_safe_in: float
    eyebrow: str
    headline: str
    lead: str
    cta_title: str
    cta_subtitle: str
    qr_url: str


class _QrStandee(TypedDict):
    width_in: float
    height_in: float
    bleed_in: float
    kicker: str
    headline: str
    subcopy: str
    qr_url: str
    pills: list[str]


class _TableRunner(TypedDict):
    width_in: float
    height_in: float
    bleed_in: float
    tagline: str
    pills: list[str]


class _TrifoldBrochure(TypedDict):
    width_in: float
    height_in: float
    bleed_in: float
    cover_eyebrow: str
    cover_headline: str
    cover_sub: str
    qr_url: str


class _Sticker(TypedDict):
    size_in: float
    bleed_in: float
    label: str


class _Config(TypedDict):
    schema_version: str
    brand: dict[str, str]
    contact_card: dict[str, str]
    postcard: _Postcard
    slick_sheet: _SlickSheet
    website_integration: dict[str, str]
    print_options: _PrintOptions
    graphic_themes: list[_Theme]
    conference_poster: _ConferencePoster
    tabletop_banner: _TabletopBanner
    pullup_banner: _PullupBanner
    qr_standee: _QrStandee
    table_runner: _TableRunner
    trifold_brochure: _TrifoldBrochure
    sticker: _Sticker


def esc(text: object) -> str:
    """Escape a value for safe inclusion in HTML text or attributes.

    Parameters
    ----------
    text : object
        Text to escape for HTML, including quotation marks.

    Returns
    -------
    str
        Escaped string suitable for quoted HTML attribute values or text.
    """
    return html.escape(str(text), quote=True)


def make_qr_svg(
    data: str, size_px: int | str = 120, fg: str = "#090F1A", bg: str = "#FFFFFF"
) -> str:
    """Render a QR code as a crisp standalone SVG document.

    Parameters
    ----------
    data : str
        Text encoded in the QR modules at error correction level M.
    size_px : int | str
        Displayed square size in pixels or a literal CSS length.
    fg : str
        SVG fill color for dark QR modules.
    bg : str
        SVG background fill behind the modules and quiet zone.

    Returns
    -------
    str
        Standalone SVG markup with a one-module quiet zone.
    """
    widget = cast(_QrWidget, rl_qr.QrCodeWidget(data, barLevel="M"))
    widget.qr.make()
    matrix = widget.qr.modules
    n = len(matrix)
    quiet = 1
    total = n + quiet * 2
    dim = f"{size_px}px" if isinstance(size_px, int) else str(size_px)
    rects = [
        f'<rect x="{c + quiet}" y="{r + quiet}" width="1" height="1" fill="{fg}"/>'
        for r, row in enumerate(matrix)
        for c, val in enumerate(row)
        if val
    ]
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {total} {total}" '
        f'width="{dim}" height="{dim}" preserveAspectRatio="xMidYMid meet" '
        f'style="display:block;margin:0 auto;width:{dim};height:{dim};" shape-rendering="crispEdges">'
        f'<rect width="{total}" height="{total}" fill="{bg}"/>'
        f"{''.join(rects)}</svg>"
    )


def make_qr_group_svg(
    data: str, x: float, y: float, size: float, fg: str = "#090F1A", bg: str = "#FFFFFF"
) -> str:
    """Render a QR code as an embeddable SVG group.

    Parameters
    ----------
    data : str
        Text encoded in the QR modules at error correction level M.
    x : float
        Left edge of the QR group in parent SVG units.
    y : float
        Top edge of the QR group in parent SVG units.
    size : float
        Side length of the entire QR group including its quiet zone.
    fg : str
        SVG fill color for dark QR modules.
    bg : str
        SVG background fill behind the modules and quiet zone.

    Returns
    -------
    str
        Translated and scaled SVG group with a two-module quiet zone.
    """
    widget = cast(_QrWidget, rl_qr.QrCodeWidget(data, barLevel="M"))
    widget.qr.make()
    matrix = widget.qr.modules
    n = len(matrix)
    quiet = 2
    total = n + quiet * 2
    scale = size / total
    rects = [
        f'<rect x="{c + quiet}" y="{r + quiet}" width="1" height="1" fill="{fg}"/>'
        for r, row in enumerate(matrix)
        for c, val in enumerate(row)
        if val
    ]
    return (
        f'<g transform="translate({x:.2f},{y:.2f}) scale({scale:.5f})" shape-rendering="crispEdges">'
        f'<rect width="{total}" height="{total}" fill="{bg}" rx="1.5"/>'
        f"{''.join(rects)}</g>"
    )


def supercell_emblem_svg(size_px: int = 64, uid: str = "gs", rounded: bool = True) -> str:
    """Render the official GeoSweep Supercell v2 emblem as SVG.

    Parameters
    ----------
    size_px : int
        Width and height of the emblem in pixels.
    uid : str
        Prefix for element identifiers to avoid collisions in a shared document.
    rounded : bool
        Clip the background to rounded corners when enabled.

    Returns
    -------
    str
        Square emblem SVG with gradients and a clipped radar illustration.
    """
    rx = "112" if rounded else "0"
    return f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512" width="{size_px}" height="{size_px}" aria-hidden="true">
  <defs>
    <radialGradient id="{uid}_bg" cx="50%" cy="50%" r="70%">
      <stop offset="0%" stop-color="#162A4A"/>
      <stop offset="100%" stop-color="#090F1A"/>
    </radialGradient>
    <linearGradient id="{uid}_sw" gradientUnits="userSpaceOnUse" x1="380" y1="200" x2="256" y2="95">
      <stop offset="0%" stop-color="#38BDF8" stop-opacity="0.62"/>
      <stop offset="55%" stop-color="#38BDF8" stop-opacity="0.22"/>
      <stop offset="100%" stop-color="#38BDF8" stop-opacity="0"/>
    </linearGradient>
    <clipPath id="{uid}_cl"><circle cx="256" cy="256" r="189.44"/></clipPath>
  </defs>
  <rect width="512" height="512" rx="{rx}" fill="url(#{uid}_bg)"/>
  <g clip-path="url(#{uid}_cl)">
    <path d="M 80,318 C 66,258 104,198 164,196 C 216,194 278,236 318,292 C 344,328 326,386 276,396 C 228,406 184,386 154,360 C 138,346 126,356 108,354 C 90,352 84,334 80,318 Z" fill="#4ADE80" fill-opacity="0.82"/>
    <path d="M 92,312 C 80,262 114,212 166,210 C 212,208 266,246 298,294 C 318,324 302,370 262,378 C 222,386 184,366 156,344 C 142,332 130,342 114,340 C 98,338 96,326 92,312 Z" fill="#16A34A" fill-opacity="0.94"/>
    <path d="M 102,306 C 94,268 124,226 168,224 C 208,222 252,256 276,296 C 290,320 278,352 246,358 C 214,364 182,346 158,328 C 144,318 134,328 120,326 C 108,324 106,316 102,306 Z" fill="#FACC15" fill-opacity="0.96"/>
    <path d="M 110,302 C 104,272 132,238 170,236 C 204,234 240,264 260,296 C 270,314 260,338 234,342 C 208,346 180,332 158,316 C 146,308 136,316 124,314 C 114,312 112,308 110,302 Z" fill="#F97316" fill-opacity="0.98"/>
    <path d="M 118,298 C 114,276 138,248 170,248 C 198,248 228,272 244,296 C 252,310 244,328 222,330 C 200,332 178,320 158,308 C 146,300 138,308 128,306 C 122,304 120,302 118,298 Z" fill="#EF4444"/>
    <path d="M 128,294 C 126,278 144,258 170,258 C 192,258 214,276 226,294 C 232,304 226,316 208,318 C 190,320 172,310 156,300 C 146,294 138,300 132,298 Z" fill="#B91C1C"/>
  </g>
  <path d="M 256,256 L 256,66.56 A 189.44,189.44 0 0,1 431.65,185.03 Z" fill="url(#{uid}_sw)"/>
  <circle cx="256" cy="256" r="189.44" fill="none" stroke="#38BDF8" stroke-width="10" stroke-opacity="0.58" stroke-dasharray="32 22"/>
  <circle cx="256" cy="256" r="127" fill="none" stroke="#38BDF8" stroke-width="10" stroke-opacity="0.82"/>
  <circle cx="256" cy="256" r="68" fill="none" stroke="#38BDF8" stroke-width="10"/>
  <line x1="256" y1="256" x2="431.65" y2="185.03" stroke="#7DD3FC" stroke-width="10" stroke-linecap="round"/>
  <polygon points="256,162 292,222 256,208 220,222" fill="#0284C7" stroke="#FFFFFF" stroke-width="10" stroke-linejoin="round"/>
  <circle cx="256" cy="256" r="28" fill="#0284C7" stroke="#FFFFFF" stroke-width="12"/>
</svg>"""


def radar_hud_v2_svg(
    width: int = 235, height: int = 216, uid: str = "hud2", units: str = "imperial"
) -> str:
    """Render a compact GeoSweep radar HUD preview as SVG.

    Parameters
    ----------
    width : int
        SVG viewport width in pixels.
    height : int
        SVG viewport height in pixels.
    uid : str
        Prefix for element identifiers to avoid collisions in a shared document.
    units : str
        Range label system, either imperial or metric.

    Returns
    -------
    str
        Radar illustration with distance labels in the selected unit system.
    """
    r1, r2, r3 = ("2 km", "5 km", "10 km") if units == "metric" else ("1 mi", "2.5 mi", "5 mi")
    return f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 280 258" width="{width}" height="{height}" aria-hidden="true">
  <defs>
    <radialGradient id="{uid}_map" cx="50%" cy="46%" r="68%">
      <stop offset="0%" stop-color="#172E52"/>
      <stop offset="65%" stop-color="#0C172B"/>
      <stop offset="100%" stop-color="#070C15"/>
    </radialGradient>
    <linearGradient id="{uid}_beam" x1="140" y1="120" x2="228" y2="68" gradientUnits="userSpaceOnUse">
      <stop offset="0%" stop-color="#38BDF8" stop-opacity="0.46"/>
      <stop offset="60%" stop-color="#38BDF8" stop-opacity="0.14"/>
      <stop offset="100%" stop-color="#38BDF8" stop-opacity="0"/>
    </linearGradient>
    <linearGradient id="{uid}_border" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#38BDF8" stop-opacity="0.75"/>
      <stop offset="50%" stop-color="#334155" stop-opacity="0.8"/>
      <stop offset="100%" stop-color="#10B981" stop-opacity="0.65"/>
    </linearGradient>
    <clipPath id="{uid}_frame"><rect x="2" y="2" width="276" height="254" rx="18"/></clipPath>
  </defs>
  <g clip-path="url(#{uid}_frame)">
    <rect x="2" y="2" width="276" height="254" rx="18" fill="url(#{uid}_map)"/>
    <g stroke="#1E293B" stroke-width="0.9" opacity="0.9">
      <line x1="0" y1="50" x2="280" y2="50"/><line x1="0" y1="100" x2="280" y2="100"/>
      <line x1="0" y1="150" x2="280" y2="150"/><line x1="0" y1="200" x2="280" y2="200"/>
      <line x1="56" y1="0" x2="56" y2="258"/><line x1="112" y1="0" x2="112" y2="258"/>
      <line x1="168" y1="0" x2="168" y2="258"/><line x1="224" y1="0" x2="224" y2="258"/>
    </g>
    <path d="M 8,195 Q 92,158 140,120 T 272,44" fill="none" stroke="#334155" stroke-width="2.2" opacity="0.72"/>
    <path d="M 46,8 Q 102,90 140,120 T 232,248" fill="none" stroke="#334155" stroke-width="1.4" opacity="0.55"/>
    <g opacity="0.92" transform="translate(26, 20) scale(0.40)">
      <path d="M 80,318 C 66,258 104,198 164,196 C 216,194 278,236 318,292 C 344,328 326,386 276,396 C 228,406 184,386 154,360 C 138,346 126,356 108,354 C 90,352 84,334 80,318 Z" fill="#4ADE80" fill-opacity="0.72"/>
      <path d="M 92,312 C 80,262 114,212 166,210 C 212,208 266,246 298,294 C 318,324 302,370 262,378 C 222,386 184,366 156,344 C 142,332 130,342 114,340 C 98,338 96,326 92,312 Z" fill="#16A34A" fill-opacity="0.90"/>
      <path d="M 102,306 C 94,268 124,226 168,224 C 208,222 252,256 276,296 C 290,320 278,352 246,358 C 214,364 182,346 158,328 C 144,318 134,328 120,326 C 108,324 106,316 102,306 Z" fill="#FACC15" fill-opacity="0.96"/>
      <path d="M 110,302 C 104,272 132,238 170,236 C 204,234 240,264 260,296 C 270,314 260,338 234,342 C 208,346 180,332 158,316 C 146,308 136,316 124,314 C 114,312 112,308 110,302 Z" fill="#F97316" fill-opacity="0.98"/>
      <path d="M 118,298 C 114,276 138,248 170,248 C 198,248 228,272 244,296 C 252,310 244,328 222,330 C 200,332 178,320 158,308 C 146,300 138,308 128,306 C 122,304 120,302 118,298 Z" fill="#EF4444"/>
      <path d="M 128,294 C 126,278 144,258 170,258 C 192,258 214,276 226,294 C 232,304 226,316 208,318 C 190,320 172,310 156,300 C 146,294 138,300 132,298 Z" fill="#B91C1C"/>
    </g>
    <path d="M 140,120 L 140,30 A 90,90 0 0,1 224,87 Z" fill="url(#{uid}_beam)"/>
    <line x1="140" y1="120" x2="224" y2="87" stroke="#7DD3FC" stroke-width="1.8" stroke-linecap="round"/>
    <circle cx="140" cy="120" r="90" fill="none" stroke="#38BDF8" stroke-width="1.25" stroke-opacity="0.58" stroke-dasharray="2.5 3.5"/>
    <circle cx="140" cy="120" r="60" fill="none" stroke="#38BDF8" stroke-width="1.35" stroke-opacity="0.78" stroke-dasharray="7 4"/>
    <circle cx="140" cy="120" r="30" fill="none" stroke="#38BDF8" stroke-width="1.5" stroke-opacity="0.96"/>
    <rect x="142" y="87" width="24" height="10" rx="3" fill="#090F1A" fill-opacity="0.82"/>
    <text x="144" y="94.8" fill="#E0F2FE" font-family="JetBrains Mono, Consolas, monospace" font-size="7.2" font-weight="bold">{r1}</text>
    <rect x="142" y="57" width="32" height="10" rx="3" fill="#090F1A" fill-opacity="0.82"/>
    <text x="144" y="64.8" fill="#E0F2FE" font-family="JetBrains Mono, Consolas, monospace" font-size="7.2" font-weight="bold">{r2}</text>
    <rect x="142" y="28" width="26" height="10" rx="3" fill="#090F1A" fill-opacity="0.82"/>
    <text x="144" y="35.8" fill="#E0F2FE" font-family="JetBrains Mono, Consolas, monospace" font-size="7.2" font-weight="bold">{r3}</text>
    <polygon points="140,101 148,115 140,111.5 132,115" fill="#0284C7" stroke="#FFFFFF" stroke-width="1.6" stroke-linejoin="round"/>
    <circle cx="140" cy="120" r="6" fill="#0284C7" stroke="#FFFFFF" stroke-width="2.2"/>
    <rect x="81" y="10" width="118" height="21" rx="10.5" fill="#0F172A" fill-opacity="0.92" stroke="#38BDF8" stroke-opacity="0.45" stroke-width="1"/>
    <circle cx="94" cy="20.5" r="3.6" fill="#10B981"/>
    <text x="103" y="23.5" fill="#F8FAFC" font-family="JetBrains Mono, Consolas, monospace" font-size="8.2" font-weight="bold">LIVE 19:55 UTC</text>
    <rect x="10" y="72" width="24" height="48" rx="7" fill="#0F172A" fill-opacity="0.92" stroke="#334155" stroke-width="1"/>
    <text x="22" y="90" text-anchor="middle" fill="#F8FAFC" font-family="sans-serif" font-size="13" font-weight="bold">+</text>
    <line x1="14" y1="96" x2="30" y2="96" stroke="#334155" stroke-width="1"/>
    <text x="22" y="113" text-anchor="middle" fill="#F8FAFC" font-family="sans-serif" font-size="14" font-weight="bold">−</text>
    <rect x="10" y="127" width="24" height="24" rx="7" fill="#0F172A" fill-opacity="0.92" stroke="#38BDF8" stroke-opacity="0.55" stroke-width="1"/>
    <circle cx="22" cy="139" r="4.5" fill="none" stroke="#38BDF8" stroke-width="1.6"/>
    <circle cx="22" cy="139" r="1.4" fill="#38BDF8"/>
    <rect x="246" y="72" width="24" height="48" rx="7" fill="#0F172A" fill-opacity="0.92" stroke="#334155" stroke-width="1"/>
    <polygon points="258,79 265,83.5 258,88 251,83.5" fill="none" stroke="#38BDF8" stroke-width="1.3"/>
    <line x1="250" y1="96" x2="266" y2="96" stroke="#334155" stroke-width="1"/>
    <circle cx="258" cy="108" r="5" fill="none" stroke="#38BDF8" stroke-width="1.3"/>
    <circle cx="258" cy="108" r="2" fill="none" stroke="#38BDF8" stroke-width="1"/>
    <rect x="246" y="127" width="24" height="24" rx="7" fill="#0F172A" fill-opacity="0.92" stroke="#38BDF8" stroke-opacity="0.55" stroke-width="1"/>
    <circle cx="258" cy="139" r="3.5" fill="none" stroke="#38BDF8" stroke-width="1.4"/>
    <line x1="258" y1="133" x2="258" y2="145" stroke="#38BDF8" stroke-width="1.1"/>
    <line x1="252" y1="139" x2="264" y2="139" stroke="#38BDF8" stroke-width="1.1"/>
    <rect x="10" y="206" width="260" height="42" rx="12" fill="#0F172A" fill-opacity="0.95" stroke="#334155" stroke-width="1"/>
    <circle cx="29" cy="227" r="11" fill="#0284C7"/>
    <polygon points="26.5,222 33.5,227 26.5,232" fill="#FFFFFF"/>
    <rect x="48" y="220" width="176" height="4.5" rx="2.25" fill="#334155"/>
    <rect x="48" y="220" width="146" height="4.5" rx="2.25" fill="#38BDF8"/>
    <circle cx="194" cy="222.25" r="5.5" fill="#38BDF8" stroke="#FFFFFF" stroke-width="1.6"/>
    <text x="48" y="238" fill="#94A3B8" font-family="JetBrains Mono, Consolas, monospace" font-size="6.8">-6h</text>
    <text x="104" y="238" fill="#94A3B8" font-family="JetBrains Mono, Consolas, monospace" font-size="6.8">-3h</text>
    <text x="158" y="238" fill="#94A3B8" font-family="JetBrains Mono, Consolas, monospace" font-size="6.8">-1h</text>
    <text x="206" y="238" fill="#F8FAFC" font-family="JetBrains Mono, Consolas, monospace" font-size="6.8" font-weight="bold">Now</text>
    <rect x="234" y="211" width="26" height="13" rx="4" fill="#1E293B" stroke="#38BDF8" stroke-opacity="0.5" stroke-width="0.8"/>
    <text x="247" y="220" text-anchor="middle" fill="#38BDF8" font-family="JetBrains Mono, Consolas, monospace" font-size="7" font-weight="bold">1x</text>
    <circle cx="247" cy="235" r="4.2" fill="none" stroke="#94A3B8" stroke-width="1.3" stroke-dasharray="2 1.2"/>
    <circle cx="247" cy="235" r="1.5" fill="#94A3B8"/>
  </g>
  <rect x="2" y="2" width="276" height="254" rx="18" fill="none" stroke="url(#{uid}_border)" stroke-width="1.6"/>
</svg>"""


BASE_CSS = """
  * { box-sizing: border-box; margin: 0; padding: 0; }
  html, body {
    margin: 0; padding: 0;
    font-family: 'Inter', 'Roboto', 'Google Sans', 'Segoe UI', Arial, sans-serif;
    -webkit-print-color-adjust: exact;
    print-color-adjust: exact;
    font-variant-numeric: tabular-nums;
  }
  .mono {
    font-family: 'JetBrains Mono', 'Consolas', monospace;
    font-variant-numeric: tabular-nums;
  }
  .page-break { break-after: page; page-break-after: always; }
  .page-break:last-child { break-after: auto; page-break-after: auto; }
"""


# ---------------------------------------------------------------------------
# 1. Postcard v2 (6" x 4" + 0.125" bleed, exact 2 pages)
# ---------------------------------------------------------------------------
def build_postcard_v2_html(cfg: _Config, crop_marks: bool) -> str:
    """Build the two-sided postcard HTML document.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.
    crop_marks : bool
        Include printer crop marks in the page style when enabled.

    Returns
    -------
    str
        HTML for the illustrated front and mailing side with QR code.
    """
    b = cfg["brand"]
    p = cfg["postcard"]
    bleed = cfg["print_options"]["bleed_in"]
    marks_css = "marks: crop;" if crop_marks else ""
    qr_svg = make_qr_svg(p["qr_url"], size_px="0.76in")
    emblem = supercell_emblem_svg(size_px=34, uid="pc2_f")
    hud_svg = radar_hud_v2_svg(width=208, height=192, uid="pc2_hud")

    pills_html = "".join(f'<span class="pill">{esc(x)}</span>' for x in p["proof_pills"])
    bullets_html = "".join(f"<li>{esc(x)}</li>" for x in p["back_bullets"])
    ret_html = "<br/>".join(esc(x) for x in p["return_address"])

    return f"""<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"/><style>
  @page {{ size: 6in 4in; bleed: {bleed}in; margin: 0; {marks_css} }}
  {BASE_CSS}
  .pc-page {{ width: 6in; height: 4in; position: relative; overflow: hidden; }}
  .pc-front {{
    background-color: #090F1A;
    background-image:
      radial-gradient(circle at 78% 46%, rgba(56, 189, 248, 0.24) 0%, rgba(15, 23, 42, 0.0) 56%),
      radial-gradient(circle at 12% 88%, rgba(16, 185, 129, 0.14) 0%, rgba(9, 15, 26, 0.0) 48%),
      linear-gradient(135deg, #090F1A 0%, #0F172A 55%, #091326 100%);
    color: #F8FAFC; padding: 0.24in 0.28in 0.20in 0.28in;
  }}
  .top-glow-bar {{ position: absolute; top: 0; left: 0; right: 0; height: 0.06in; background: linear-gradient(90deg, #0284C7 0%, #38BDF8 48%, #10B981 100%); }}
  .grid-overlay {{
    position: absolute; top: 0; left: 0; width: 100%; height: 100%;
    background-image: linear-gradient(rgba(56, 189, 248, 0.05) 1px, transparent 1px), linear-gradient(90deg, rgba(56, 189, 248, 0.05) 1px, transparent 1px);
    background-size: 0.35in 0.35in;
  }}
  .front-table {{ position: relative; width: 100%; height: 3.16in; border-collapse: collapse; margin-top: 0.04in; }}
  .front-table td {{ vertical-align: middle; }}
  .front-left {{ width: 57%; padding-right: 0.16in; }}
  .front-right {{ width: 43%; text-align: right; }}
  .brand-row {{ display: flex; align-items: center; gap: 0.10in; margin-bottom: 0.10in; }}
  .brand-name {{ font-size: 16.5pt; font-weight: 700; letter-spacing: -0.02em; color: #FFFFFF; }}
  .brand-badge {{ font-size: 6.8pt; font-weight: 700; color: #38BDF8; background: rgba(56, 189, 248, 0.15); border: 0.75pt solid rgba(56, 189, 248, 0.45); padding: 1.5pt 6pt; border-radius: 99px; margin-left: 5pt; }}
  .eyebrow {{ font-size: 6.4pt; font-weight: 700; letter-spacing: 0.10em; color: #38BDF8; margin-bottom: 5pt; }}
  .front-h1 {{ font-size: 18pt; line-height: 1.12; font-weight: 700; letter-spacing: -0.025em; color: #FFFFFF; margin-bottom: 7pt; }}
  .front-sub {{ font-size: 8.1pt; line-height: 1.40; color: #CBD5E1; margin-bottom: 9pt; }}
  .pills {{ display: flex; flex-wrap: wrap; gap: 4.5pt; }}
  .pill {{ font-size: 6.8pt; font-weight: 700; color: #E0F2FE; background: rgba(15, 23, 42, 0.88); border: 0.75pt solid rgba(56, 189, 248, 0.42); padding: 2.5pt 7pt; border-radius: 99px; }}
  .front-foot {{ position: absolute; left: 0.28in; right: 0.28in; bottom: 0.16in; border-top: 0.6pt solid rgba(56, 189, 248, 0.25); padding-top: 5pt; display: flex; justify-content: space-between; align-items: center; font-size: 7.2pt; color: #94A3B8; }}
  .live-dot {{ display: inline-block; width: 6pt; height: 6pt; border-radius: 50%; background: #10B981; margin-right: 4pt; vertical-align: middle; }}
  .front-url {{ color: #38BDF8; font-weight: 700; font-size: 8.4pt; }}

  .pc-back {{ background: #FFFFFF; color: #0F172A; padding: 0.22in 0.24in; }}
  .back-accent {{ position: absolute; top: 0; left: 0; right: 0; height: 0.045in; background: linear-gradient(90deg, #0369A1 0%, #0284C7 60%, #10B981 100%); }}
  .back-table {{ width: 100%; height: 3.52in; border-collapse: collapse; margin-top: 0.03in; }}
  .back-table td {{ vertical-align: top; }}
  .back-left {{ width: 55%; padding-right: 0.14in; border-right: 0.75pt solid #CBD5E1; }}
  .back-right {{ width: 45%; padding-left: 0.15in; }}
  .back-kicker {{ font-size: 6.4pt; font-weight: 700; letter-spacing: 0.09em; text-transform: uppercase; color: #0369A1; margin-bottom: 3pt; }}
  .back-h2 {{ font-size: 10.6pt; line-height: 1.18; font-weight: 700; color: #0F172A; margin-bottom: 6pt; }}
  .back-list {{ list-style: none; }}
  .back-list li {{ font-size: 6.75pt; line-height: 1.34; color: #334155; padding-left: 8.5pt; position: relative; margin-bottom: 4.5pt; }}
  .back-list li::before {{ content: "▸"; position: absolute; left: 0; color: #0284C7; font-weight: 700; }}
  .back-disclaimer {{ margin-top: 6pt; padding-top: 4pt; border-top: 0.5pt solid #E2E8F0; font-size: 5.5pt; line-height: 1.28; color: #64748B; }}
  .mail-top {{ display: flex; justify-content: space-between; align-items: flex-start; margin-bottom: 0.12in; }}
  .ret-addr {{ font-size: 6.4pt; line-height: 1.35; color: #475569; }}
  .stamp-box {{ width: 0.68in; height: 0.76in; border: 0.75pt dashed #94A3B8; border-radius: 3pt; display: flex; flex-direction: column; align-items: center; justify-content: center; text-align: center; font-size: 5.6pt; line-height: 1.35; color: #64748B; text-transform: uppercase; letter-spacing: 0.06em; }}
  .qr-card-wrap {{ background: #0F172A; border-radius: 6pt; overflow: hidden; margin-bottom: 0.14in; border: 0.75pt solid #334155; }}
  .qr-card {{ width: 100%; border-collapse: collapse; color: #F8FAFC; }}
  .qr-card td {{ vertical-align: middle; padding: 0.08in; }}
  .qr-card td.qr-td {{ width: 1.00in; text-align: center; padding: 0.08in 0.05in 0.08in 0.08in; }}
  .qr-plate {{ width: 0.84in; height: 0.84in; margin: 0 auto; background: #FFFFFF; padding: 0.04in; border-radius: 4pt; }}
  .qr-copy h4 {{ font-size: 7.8pt; font-weight: 700; color: #FFFFFF; margin-bottom: 2pt; }}
  .qr-copy p {{ font-size: 6.1pt; line-height: 1.3; color: #CBD5E1; }}
  .qr-url {{ font-size: 6.4pt; font-weight: 700; color: #38BDF8; margin-top: 3pt; }}
  .addr-line {{ border-bottom: 0.75pt solid #CBD5E1; height: 0.24in; }}
</style></head><body>

<div class="pc-page pc-front page-break">
  <div class="top-glow-bar"></div>
  <div class="grid-overlay"></div>
  <table class="front-table"><tr>
    <td class="front-left">
      <div class="brand-row">{emblem}<div><span class="brand-name">{esc(b["name"])}</span><span class="brand-badge mono">{esc(b["version"])}</span></div></div>
      <div class="eyebrow mono">{esc(p["eyebrow"])}</div>
      <div class="front-h1">{esc(p["headline"])}</div>
      <div class="front-sub">{esc(p["subheadline"])}</div>
      <div class="pills">{pills_html}</div>
    </td>
    <td class="front-right">{hud_svg}</td>
  </tr></table>
  <div class="front-foot">
    <span><span class="live-dot"></span>Zero Ad SDKs &bull; Open OGC Standards &bull; Local-First GPS</span>
    <span class="front-url mono">{esc(b["website_display"])}</span>
  </div>
</div>

<div class="pc-page pc-back page-break">
  <div class="back-accent"></div>
  <table class="back-table"><tr>
    <td class="back-left">
      <div class="back-kicker">GeoSweep &bull; Open Geospatial Radar</div>
      <div class="back-h2">{esc(p["back_heading"])}</div>
      <ul class="back-list">{bullets_html}</ul>
      <div class="back-disclaimer">
        Situational awareness tool only; not a substitute for official NOAA/NWS warnings or life-safety alerts. {esc(b["attribution"])}.
      </div>
    </td>
    <td class="back-right">
      <div class="mail-top">
        <div class="ret-addr">{ret_html}</div>
        <div class="stamp-box"><div>Place</div><div>Stamp</div><div>Here</div></div>
      </div>
      <div class="qr-card-wrap"><table class="qr-card"><tr>
        <td class="qr-td"><div class="qr-plate">{qr_svg}</div></td>
        <td class="qr-copy">
          <h4>{esc(p["cta_title"])}</h4>
          <p>{esc(p["cta_subtitle"])}</p>
          <div class="qr-url mono">{esc(b["website_display"])}/beta.html</div>
        </td>
      </tr></table></div>
      <div class="addr-line"></div>
      <div class="addr-line"></div>
      <div class="addr-line"></div>
    </td>
  </tr></table>
</div>
</body></html>"""


# ---------------------------------------------------------------------------
# 2. Slick Sheet / One-Pager v2 (8.5" x 11" US Letter, exact 2 pages)
# ---------------------------------------------------------------------------
def build_slick_sheet_v2_html(cfg: _Config, crop_marks: bool) -> str:
    """Build the two-page product and technical slick sheet HTML document.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.
    crop_marks : bool
        Include printer crop marks in the page style when enabled.

    Returns
    -------
    str
        HTML for the executive overview and technical specification pages.
    """
    b = cfg["brand"]
    s = cfg["slick_sheet"]
    bleed = cfg["print_options"]["bleed_in"]
    marks_css = "marks: crop;" if crop_marks else ""
    emblem_lg = supercell_emblem_svg(size_px=46, uid="ss2_h")
    emblem_sm = supercell_emblem_svg(size_px=28, uid="ss2_p2")
    hud_svg = radar_hud_v2_svg(width=232, height=214, uid="ss2_hud")
    qr_svg = make_qr_svg(s["qr_url"], size_px="0.92in")

    metrics_html = "".join(
        f'<div class="metric-card"><div class="metric-val mono">{esc(m["value"])}</div><div class="metric-lbl">{esc(m["label"])}</div></div>'
        for m in s["metrics"]
    )
    surfaces_html = "".join(
        f'<div class="bento-card"><div class="bento-badge mono">{esc(sf["badge"])}</div><h3>{esc(sf["name"])}</h3><p>{esc(sf["desc"])}</p></div>'
        for sf in s["surfaces"]
    )
    audiences_html = "".join(
        f'<div class="aud-card"><h4>{esc(a["title"])}</h4><p>{esc(a["body"])}</p></div>'
        for a in s["audiences"]
    )
    specs_rows = "".join(
        f'<tr><td class="spec-k">{esc(k)}</td><td class="spec-v">{esc(v)}</td></tr>'
        for k, v in s["specs_table"]
    )

    return f"""<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"/><style>
  @page {{ size: 8.5in 11in; bleed: {bleed}in; margin: 0; {marks_css} }}
  {BASE_CSS}
  .ss-page {{ width: 8.5in; height: 11in; position: relative; overflow: hidden; background: #FFFFFF; color: #0F172A; }}
  .hero {{
    position: relative; background-color: #090F1A;
    background-image: radial-gradient(circle at 80% 42%, rgba(56, 189, 248, 0.25) 0%, rgba(15, 23, 42, 0) 56%), linear-gradient(135deg, #090F1A 0%, #0F172A 60%, #0B1930 100%);
    color: #F8FAFC; padding: 0.38in 0.52in 0.34in 0.52in; border-bottom: 3pt solid #38BDF8;
    display: flex; justify-content: space-between; align-items: center; gap: 0.26in;
  }}
  .hero-grid-bg {{ position: absolute; top: 0; left: 0; width: 100%; height: 100%; background-image: linear-gradient(rgba(56, 189, 248, 0.045) 1px, transparent 1px), linear-gradient(90deg, rgba(56, 189, 248, 0.045) 1px, transparent 1px); background-size: 0.38in 0.38in; }}
  .hero-left {{ position: relative; flex: 1.24; }}
  .hero-right {{ position: relative; flex: 0.86; display: flex; justify-content: flex-end; }}
  .hero-brand {{ display: flex; align-items: center; gap: 0.13in; margin-bottom: 0.12in; }}
  .hero-name {{ font-size: 20pt; font-weight: 700; letter-spacing: -0.02em; }}
  .hero-eyebrow {{ font-size: 7.2pt; font-weight: 700; letter-spacing: 0.11em; color: #38BDF8; margin-top: 2pt; }}
  .hero-h1 {{ font-size: 21pt; line-height: 1.13; font-weight: 700; letter-spacing: -0.025em; color: #FFFFFF; margin-bottom: 0.10in; }}
  .hero-lead {{ font-size: 9.2pt; line-height: 1.45; color: #CBD5E1; }}
  .body-pad {{ padding: 0.26in 0.52in 0.18in 0.52in; display: flex; flex-direction: column; gap: 0.18in; }}
  .metrics-row {{ display: flex; gap: 0.13in; }}
  .metric-card {{ flex: 1; background: #0F172A; color: #F8FAFC; border: 1pt solid #334155; border-top: 2.5pt solid #38BDF8; border-radius: 8pt; padding: 0.10in 0.10in; text-align: center; }}
  .metric-val {{ font-size: 13.5pt; font-weight: 700; color: #38BDF8; }}
  .metric-lbl {{ font-size: 7.4pt; color: #CBD5E1; margin-top: 2pt; font-weight: 600; }}
  .sec-head {{ font-size: 8.0pt; font-weight: 700; letter-spacing: 0.10em; text-transform: uppercase; color: #0369A1; margin-bottom: 0.08in; }}
  .bento-3 {{ display: flex; gap: 0.13in; }}
  .bento-card {{ flex: 1; background: linear-gradient(160deg, #0F172A 0%, #16233A 100%); color: #F8FAFC; border: 1pt solid #334155; border-radius: 9pt; padding: 0.14in 0.14in; }}
  .bento-badge {{ display: inline-block; font-size: 6.6pt; font-weight: 700; color: #38BDF8; background: rgba(56, 189, 248, 0.14); border: 0.6pt solid rgba(56, 189, 248, 0.38); padding: 2pt 6pt; border-radius: 99px; margin-bottom: 6pt; }}
  .bento-card h3 {{ font-size: 10.4pt; font-weight: 700; margin-bottom: 5pt; color: #FFFFFF; }}
  .bento-card p {{ font-size: 7.9pt; line-height: 1.40; color: #CBD5E1; }}
  .aud-3 {{ display: flex; gap: 0.13in; }}
  .aud-card {{ flex: 1; background: #F8FAFC; border: 0.8pt solid #CBD5E1; border-left: 3.5pt solid #10B981; border-radius: 7pt; padding: 0.11in 0.12in; }}
  .aud-card h4 {{ font-size: 9.0pt; font-weight: 700; color: #0F172A; margin-bottom: 4pt; }}
  .aud-card p {{ font-size: 7.8pt; line-height: 1.38; color: #475569; }}
  .trust-strip {{ background: linear-gradient(90deg, #090F1A 0%, #0F1E36 100%); color: #F8FAFC; border: 1pt solid #334155; border-radius: 8pt; padding: 0.12in 0.18in; display: flex; justify-content: space-between; align-items: center; }}
  .trust-left {{ display: flex; align-items: center; gap: 0.09in; font-size: 8.4pt; font-weight: 600; }}
  .live-dot {{ width: 8pt; height: 8pt; border-radius: 50%; background: #10B981; display: inline-block; }}
  .trust-right {{ font-size: 8.5pt; color: #38BDF8; font-weight: 700; }}
  .page-footer {{ position: absolute; left: 0.52in; right: 0.52in; bottom: 0.22in; border-top: 0.75pt solid #E2E8F0; padding-top: 8pt; display: flex; justify-content: space-between; font-size: 7.3pt; color: #64748B; }}
  .p2-header {{ background: linear-gradient(90deg, #090F1A 0%, #0F172A 70%, #162A4A 100%); color: #F8FAFC; padding: 0.24in 0.52in; border-bottom: 2.5pt solid #38BDF8; display: flex; justify-content: space-between; align-items: center; }}
  .p2-h-left {{ display: flex; align-items: center; gap: 0.12in; }}
  .p2-h-title {{ font-size: 13.5pt; font-weight: 700; }}
  .p2-h-sub {{ font-size: 7.8pt; color: #94A3B8; }}
  .spec-table {{ width: 100%; border-collapse: collapse; font-size: 8.1pt; }}
  .spec-table tr:nth-child(odd) {{ background: #F8FAFC; }}
  .spec-table td {{ padding: 6.2pt 9pt; border-bottom: 0.6pt solid #E2E8F0; vertical-align: top; }}
  .spec-k {{ width: 25%; font-weight: 700; color: #0F172A; }}
  .spec-v {{ color: #334155; line-height: 1.36; }}
  .two-col {{ display: flex; gap: 0.16in; }}
  .col-half {{ flex: 1; }}
  .code-box {{ background: #090F1A; color: #E2E8F0; border: 1pt solid #334155; border-top: 2pt solid #38BDF8; border-radius: 7pt; padding: 0.12in 0.14in; font-size: 7.2pt; line-height: 1.48; }}
  .code-lbl {{ color: #38BDF8; font-weight: 700; font-size: 6.8pt; text-transform: uppercase; letter-spacing: 0.08em; margin-bottom: 3pt; }}
  .compare-table {{ width: 100%; border-collapse: collapse; font-size: 7.7pt; }}
  .compare-table th {{ background: #0F172A; color: #F8FAFC; text-align: left; padding: 5.5pt 8pt; }}
  .compare-table td {{ padding: 5.2pt 8pt; border-bottom: 0.6pt solid #E2E8F0; color: #334155; }}
  .compare-table tr:nth-child(even) {{ background: #F8FAFC; }}
  .ok {{ color: #059669; font-weight: 700; }}
  .cta-banner {{ background: linear-gradient(120deg, #090F1A 0%, #0F1E36 100%); color: #F8FAFC; border: 1pt solid #38BDF8; border-radius: 9pt; padding: 0.14in 0.18in; display: flex; justify-content: space-between; align-items: center; gap: 0.20in; }}
  .cta-banner h3 {{ font-size: 11.5pt; color: #FFFFFF; margin-bottom: 4pt; }}
  .cta-banner p {{ font-size: 8.0pt; color: #CBD5E1; line-height: 1.40; }}
  .cta-meta {{ margin-top: 6pt; font-size: 7.8pt; color: #38BDF8; font-weight: 700; }}
  .qr-wrap {{ width: 1.02in; height: 1.02in; flex-shrink: 0; background: #FFFFFF; padding: 0.05in; border-radius: 6pt; }}
</style></head><body>

<div class="ss-page page-break">
  <div class="hero">
    <div class="hero-grid-bg"></div>
    <div class="hero-left">
      <div class="hero-brand">{emblem_lg}<div><div class="hero-name">{esc(b["name"])}</div><div class="hero-eyebrow mono">{esc(s["eyebrow"])}</div></div></div>
      <div class="hero-h1">{esc(s["headline"])}</div>
      <div class="hero-lead">{esc(s["lead"])}</div>
    </div>
    <div class="hero-right">{hud_svg}</div>
  </div>
  <div class="body-pad">
    <div class="metrics-row">{metrics_html}</div>
    <div><div class="sec-head">Three Unified Surfaces</div><div class="bento-3">{surfaces_html}</div></div>
    <div><div class="sec-head">Built For Operational Clarity</div><div class="aud-3">{audiences_html}</div></div>
    <div class="trust-strip">
      <div class="trust-left"><span class="live-dot"></span><span>Zero Ad SDKs &bull; Zero Analytics &bull; On-Device GPS &bull; Android Keystore AES-GCM</span></div>
      <div class="trust-right mono">{esc(b["website_display"])}</div>
    </div>
  </div>
  <div class="page-footer">
    <span><strong>{esc(b["name"])}</strong> {esc(b["version"])} ({esc(b["app_id"])}) &bull; {esc(b["license"])}</span>
    <span class="mono">{esc(b["support_email"])} &bull; Page 1 of 2</span>
  </div>
</div>

<div class="ss-page page-break">
  <div class="p2-header">
    <div class="p2-h-left">{emblem_sm}<div><div class="p2-h-title">{esc(b["name"])} Technical &amp; Operator Specifications</div><div class="p2-h-sub">Open Standards Architecture, Starter Feeds, &amp; Privacy Guarantees</div></div></div>
    <div class="mono" style="font-size:8.5pt;color:#38BDF8;font-weight:700;">{esc(b["version"])}</div>
  </div>
  <div class="body-pad">
    <div><div class="sec-head">Architecture &amp; Capabilities Summary</div><table class="spec-table">{specs_rows}</table></div>
    <div class="two-col">
      <div class="col-half">
        <div class="sec-head">Open OGC Endpoint Patterns</div>
        <div class="code-box mono">
          <div class="code-lbl">OGC API - Tiles (WebMercatorQuad)</div>
          GET /collections/{{id}}/tiles/WebMercatorQuad/{{z}}/{{y}}/{{x}}<br/><br/>
          <div class="code-lbl">OGC API - EDR Point Identify (CRS84)</div>
          GET /collections/{{id}}/position?coords=POINT(lon%20lat)&amp;f=json<br/><br/>
          <div class="code-lbl">Signed Catalog &amp; Portable Config</div>
          Ed25519 signature verification + sanitized QR / JSON import (zero plaintext credential export)
        </div>
      </div>
      <div class="col-half">
        <div class="sec-head">How GeoSweep Compares</div>
        <table class="compare-table">
          <thead><tr><th>Capability</th><th>GeoSweep</th><th>Consumer Apps</th></tr></thead>
          <tbody>
            <tr><td>Ad &amp; Tracker SDKs</td><td class="ok">Zero (0)</td><td>Multiple</td></tr>
            <tr><td>Custom OGC / Self-Hosted</td><td class="ok">Native</td><td>Locked-in</td></tr>
            <tr><td>Android Auto Coexistence</td><td class="ok">Passive WEATHER</td><td>Limited / None</td></tr>
            <tr><td>Offline Vector Basemaps</td><td class="ok">Persistent</td><td>Cache-only</td></tr>
            <tr><td>Colorblind CUD Palette</td><td class="ok">Built-in</td><td>Rare</td></tr>
          </tbody>
        </table>
      </div>
    </div>
    <div class="cta-banner">
      <div>
        <h3>Evaluate GeoSweep Today</h3>
        <p>Explore full operator documentation, live OGC starter feed directories, self-hosting recipes for <span class="mono">pygeoapi</span> over Tailscale, and signed GitHub Releases APK downloads.</p>
        <div class="cta-meta mono">Web: {esc(b["website_display"])} &nbsp;&bull;&nbsp; Email: {esc(b["support_email"])} &nbsp;&bull;&nbsp; Code: {esc(b["github_url"].replace("https://", ""))}</div>
      </div>
      <div class="qr-wrap">{qr_svg}</div>
    </div>
  </div>
  <div class="page-footer">
    <span>Situational awareness only; not for life-safety or aviation navigation. &copy; 2026 GeoSweep</span>
    <span class="mono">{esc(b["website_display"])} &bull; Page 2 of 2</span>
  </div>
</div>
</body></html>"""


# ---------------------------------------------------------------------------
# 3. Contact Cards v2 (3.5" x 2" + 0.125" bleed, exact 4 pages)
# ---------------------------------------------------------------------------
CARD_CSS_V2 = """
  .card { width: 3.5in; height: 2.0in; position: relative; overflow: hidden; }
  .card-night-front {
    background-color: #090F1A;
    background-image: radial-gradient(circle at 86% 24%, rgba(56, 189, 248, 0.24) 0%, rgba(9, 15, 26, 0) 58%), linear-gradient(135deg, #090F1A 0%, #0F172A 65%, #0C1B33 100%);
    color: #F8FAFC;
  }
  .card-grid-bg { position: absolute; top: 0; left: 0; width: 100%; height: 100%; background-image: linear-gradient(rgba(56, 189, 248, 0.05) 1px, transparent 1px), linear-gradient(90deg, rgba(56, 189, 248, 0.05) 1px, transparent 1px); background-size: 0.28in 0.28in; }
  .rail-night { position: absolute; top: 0; bottom: 0; left: 0; width: 0.075in; background: linear-gradient(180deg, #38BDF8 0%, #0284C7 58%, #10B981 100%); }
  .nf-header { position: absolute; top: 0.18in; left: 0.25in; right: 0.20in; display: flex; align-items: center; gap: 0.10in; }
  .nf-brand { font-size: 13pt; font-weight: 700; letter-spacing: -0.02em; color: #FFFFFF; }
  .nf-app { font-size: 6.4pt; color: #38BDF8; font-weight: 600; }
  .nf-person { position: absolute; top: 0.78in; left: 0.25in; right: 0.20in; }
  .nf-name { font-size: 11.2pt; font-weight: 700; color: #FFFFFF; }
  .nf-role { font-size: 7.5pt; color: #94A3B8; margin-top: 1.5pt; }
  .nf-foot { position: absolute; bottom: 0.16in; left: 0.25in; right: 0.20in; border-top: 0.5pt solid rgba(56, 189, 248, 0.28); padding-top: 5pt; font-size: 6.6pt; line-height: 1.48; color: #CBD5E1; }
  .lbl-c { color: #38BDF8; font-weight: 700; margin-right: 3pt; }

  .card-night-back { background-color: #0F172A; background-image: radial-gradient(circle at 18% 82%, rgba(56, 189, 248, 0.18) 0%, rgba(15, 23, 42, 0) 60%); color: #F8FAFC; }
  .top-bar-card { position: absolute; top: 0; left: 0; right: 0; height: 0.045in; background: linear-gradient(90deg, #0284C7 0%, #38BDF8 55%, #10B981 100%); }
  .nb-left { position: absolute; top: 0.20in; bottom: 0.18in; left: 0.22in; width: 2.02in; }
  .nb-brand-row { display: flex; align-items: center; gap: 0.08in; margin-bottom: 6pt; }
  .nb-brand { font-size: 12pt; font-weight: 700; color: #FFFFFF; }
  .nb-tag { font-size: 7.3pt; line-height: 1.35; color: #CBD5E1; margin-bottom: 8pt; }
  .nb-pills { display: flex; flex-wrap: wrap; gap: 3.5pt; margin-bottom: 8pt; }
  .nb-pills span { font-size: 5.8pt; font-weight: 700; color: #38BDF8; background: rgba(56, 189, 248, 0.13); border: 0.5pt solid rgba(56, 189, 248, 0.4); padding: 1.5pt 5pt; border-radius: 99px; }
  .nb-url { position: absolute; bottom: 0; left: 0; font-size: 7.0pt; font-weight: 700; color: #10B981; }
  .nb-right { position: absolute; top: 0.16in; bottom: 0.16in; right: 0.16in; width: 1.06in; display: flex; flex-direction: column; align-items: center; justify-content: center; text-align: center; }
  .qr-plate-sm { width: 0.88in; height: 0.88in; background: #FFFFFF; padding: 0.04in; border-radius: 5pt; }
  .qr-cap { font-size: 5.3pt; color: #CBD5E1; margin-top: 5pt; white-space: nowrap; }

  .card-day-front { background: #FFFFFF; color: #0F172A; }
  .rail-day { position: absolute; top: 0; bottom: 0; left: 0; width: 0.075in; background: linear-gradient(180deg, #0369A1 0%, #0284C7 58%, #10B981 100%); }
  .df-brand { font-size: 13pt; font-weight: 700; letter-spacing: -0.02em; color: #0F172A; }
  .df-app { font-size: 6.4pt; color: #0369A1; font-weight: 700; }
  .df-name { font-size: 11.2pt; font-weight: 700; color: #0F172A; }
  .df-role { font-size: 7.5pt; color: #475569; margin-top: 1.5pt; }
  .df-foot { position: absolute; bottom: 0.16in; left: 0.25in; right: 0.20in; border-top: 0.6pt solid #CBD5E1; padding-top: 5pt; font-size: 6.6pt; line-height: 1.48; color: #334155; }
  .lbl-d { color: #0369A1; font-weight: 700; margin-right: 3pt; }
"""


def _card_pair_html(cfg: _Config, theme: str, uid: str) -> tuple[str, str]:
    """Build the front and back HTML fragments for one contact card theme.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.
    theme : str
        Night or daylight color variant for the card pair.
    uid : str
        Prefix for element identifiers to avoid collisions in a shared document.

    Returns
    -------
    tuple[str, str]
        Front and back card fragments in print order.
    """
    b = cfg["brand"]
    c = cfg["contact_card"]
    qr_svg = make_qr_svg(c["qr_url"], size_px="0.80in")
    emb_f = supercell_emblem_svg(size_px=32, uid=f"{uid}_f")
    emb_b = supercell_emblem_svg(size_px=28, uid=f"{uid}_b")

    if theme == "night":
        front = f"""<div class="card card-night-front page-break">
  <div class="card-grid-bg"></div><div class="rail-night"></div>
  <div class="nf-header">{emb_f}<div><div class="nf-brand">{esc(b["name"])}</div><div class="nf-app mono">{esc(b["app_id"])} &bull; {esc(b["version"])}</div></div></div>
  <div class="nf-person"><div class="nf-name">{esc(c["name"])}</div><div class="nf-role">{esc(c["title"])}</div></div>
  <div class="nf-foot mono"><div><span class="lbl-c">E</span>{esc(c["email"])}</div><div><span class="lbl-c">W</span>{esc(c["website"])} &nbsp;&bull;&nbsp; {esc(c["location"])}</div></div>
</div>"""
        back = f"""<div class="card card-night-back page-break">
  <div class="top-bar-card"></div>
  <div class="nb-left">
    <div class="nb-brand-row">{emb_b}<span class="nb-brand">{esc(b["name"])}</span></div>
    <div class="nb-tag">{esc(b["short_tagline"])}</div>
    <div class="nb-pills"><span>Phone</span><span>Widget</span><span>Android Auto</span></div>
    <div class="nb-url mono">{esc(c["website"])}</div>
  </div>
  <div class="nb-right"><div class="qr-plate-sm">{qr_svg}</div><div class="qr-cap mono">{esc(c["qr_label"])}</div></div>
</div>"""
    else:
        front = f"""<div class="card card-day-front page-break">
  <div class="rail-day"></div>
  <div class="nf-header">{emb_f}<div><div class="df-brand">{esc(b["name"])}</div><div class="df-app mono">{esc(b["app_id"])} &bull; {esc(b["version"])}</div></div></div>
  <div class="nf-person"><div class="df-name">{esc(c["name"])}</div><div class="df-role">{esc(c["title"])}</div></div>
  <div class="df-foot mono"><div><span class="lbl-d">E</span>{esc(c["email"])}</div><div><span class="lbl-d">W</span>{esc(c["website"])} &nbsp;&bull;&nbsp; {esc(c["location"])}</div></div>
</div>"""
        back = f"""<div class="card card-night-back page-break">
  <div class="top-bar-card"></div>
  <div class="nb-left">
    <div class="nb-brand-row">{emb_b}<span class="nb-brand">{esc(b["name"])}</span></div>
    <div class="nb-tag">{esc(b["short_tagline"])}</div>
    <div class="nb-pills"><span>Zero Ad SDKs</span><span>OGC Open Standards</span></div>
    <div class="nb-url mono">{esc(c["github"])}</div>
  </div>
  <div class="nb-right"><div class="qr-plate-sm">{qr_svg}</div><div class="qr-cap mono">{esc(c["qr_label"])}</div></div>
</div>"""
    return front, back


def build_contact_cards_v2_html(cfg: _Config, crop_marks: bool) -> str:
    """Build the four-page Night and Day contact card HTML document.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.
    crop_marks : bool
        Include printer crop marks in the page style when enabled.

    Returns
    -------
    str
        Four HTML pages ordered by theme and card side.
    """
    bleed = cfg["print_options"]["bleed_in"]
    marks_css = "marks: crop;" if crop_marks else ""
    nf, nb = _card_pair_html(cfg, "night", "cc2_n")
    df, db = _card_pair_html(cfg, "day", "cc2_d")
    return f"""<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"/><style>
  @page {{ size: 3.5in 2.0in; bleed: {bleed}in; margin: 0; {marks_css} }}
  {BASE_CSS} {CARD_CSS_V2}
</style></head><body>{nf}{nb}{df}{db}</body></html>"""


def build_contact_cards_10up_v2_html(cfg: _Config) -> str:
    """Build the duplex US Letter sheet with ten contact cards per side.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.

    Returns
    -------
    str
        Letter-size front and back layouts with cutting guides.
    """
    nf, nb = _card_pair_html(cfg, "night", "u10_2")
    nf_slot = nf.replace(" page-break", "")
    nb_slot = nb.replace(" page-break", "")
    rows_f = "".join(
        f'<tr><td class="slot">{nf_slot}</td><td class="slot">{nf_slot}</td></tr>' for _ in range(5)
    )
    rows_b = "".join(
        f'<tr><td class="slot">{nb_slot}</td><td class="slot">{nb_slot}</td></tr>' for _ in range(5)
    )
    return f"""<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"/><style>
  @page {{ size: 8.5in 11in; margin: 0.45in 0.75in; }}
  {BASE_CSS} {CARD_CSS_V2}
  .grid-10 {{ border-collapse: collapse; width: 7.0in; }}
  .slot {{ width: 3.5in; height: 2.0in; padding: 0; border: 0.35pt dashed #94A3B8; }}
</style></head><body>
<div class="page-break"><table class="grid-10">{rows_f}</table></div>
<div class="page-break"><table class="grid-10">{rows_b}</table></div>
</body></html>"""


# ---------------------------------------------------------------------------
# 4. Print Brand Guide & Production Specs v2 (US Letter, exact 2 pages)
# ---------------------------------------------------------------------------
def build_brand_guide_v2_html(cfg: _Config) -> str:
    """Build the two-page brand and commercial print guide HTML document.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.

    Returns
    -------
    str
        Printable brand swatches, clear-space guidance, and production specifications.
    """
    b = cfg["brand"]
    emb_d = supercell_emblem_svg(size_px=58, uid="bg2_d")
    emb_l = supercell_emblem_svg(size_px=58, uid="bg2_l")

    swatch_cards = "".join(
        f'<div class="swatch"><div class="sw-chip" style="background:{hx};color:{fg};">{esc(hx)}</div>'
        f'<div class="sw-meta"><div class="sw-name">{esc(name)}</div><div class="sw-cmyk mono">{esc(cmyk)}</div><div class="sw-use">{esc(usage)}</div></div></div>'
        for name, hx, cmyk, usage, fg in BRAND_SWATCHES
    )
    cud_bar = "".join(
        f'<div class="cud-stop"><div class="cud-dot" style="background:{hx};"></div>'
        f'<div class="mono" style="font-size:6.4pt;font-weight:700;">{esc(hx)}</div><div style="font-size:6pt;color:#475569;">{esc(lbl)}</div></div>'
        for lbl, hx, _ in CUD_SWATCHES
    )

    return f"""<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"/><style>
  @page {{ size: 8.5in 11in; margin: 0; }}
  {BASE_CSS}
  .bg-page {{ width: 8.5in; height: 11in; position: relative; overflow: hidden; background: #FFFFFF; color: #0F172A; }}
  .top-band {{ background: linear-gradient(120deg, #090F1A 0%, #0F172A 68%, #162A4A 100%); color: #F8FAFC; padding: 0.30in 0.52in; border-bottom: 3pt solid #38BDF8; display: flex; justify-content: space-between; align-items: center; }}
  .top-band h1 {{ font-size: 15.5pt; font-weight: 700; }}
  .top-band p {{ font-size: 8.1pt; color: #94A3B8; margin-top: 2pt; }}
  .content {{ padding: 0.22in 0.52in; display: flex; flex-direction: column; gap: 0.14in; }}
  .sec-h {{ font-size: 8.0pt; font-weight: 700; letter-spacing: 0.09em; text-transform: uppercase; color: #0369A1; border-bottom: 1pt solid #E2E8F0; padding-bottom: 3pt; margin-bottom: 7pt; }}
  .emblem-row {{ display: flex; gap: 0.16in; }}
  .emblem-box {{ flex: 1; border-radius: 8pt; padding: 0.12in; }}
  .emblem-tbl {{ width: 100%; border-collapse: collapse; }}
  .emblem-tbl td {{ vertical-align: middle; }}
  .emblem-tbl td.emb-td {{ width: 1.08in; padding-right: 0.12in; }}
  .eb-dark {{ background: #090F1A; color: #F8FAFC; border: 1pt solid #334155; }}
  .eb-light {{ background: #F8FAFC; color: #0F172A; border: 1pt solid #CBD5E1; }}
  .cs-frame {{ display: inline-block; width: 0.96in; height: 0.96in; padding: 10pt; border: 1pt dashed #38BDF8; border-radius: 6pt; line-height: 0; text-align: center; }}
  .eb-notes h4 {{ font-size: 9.0pt; margin-bottom: 3pt; }}
  .eb-notes p {{ font-size: 7.3pt; line-height: 1.38; opacity: 0.88; }}
  .swatch-grid {{ display: flex; flex-wrap: wrap; gap: 6pt; }}
  .swatch {{ width: 32.1%; border: 0.7pt solid #CBD5E1; border-radius: 6pt; overflow: hidden; }}
  .sw-chip {{ height: 21pt; display: flex; align-items: center; padding: 0 7pt; font-size: 7.2pt; font-weight: 700; font-family: 'JetBrains Mono', Consolas, monospace; }}
  .sw-meta {{ padding: 4.5pt 6.5pt; }}
  .sw-name {{ font-size: 7.5pt; font-weight: 700; color: #0F172A; }}
  .sw-cmyk {{ font-size: 6.3pt; color: #0369A1; margin: 1pt 0; }}
  .sw-use {{ font-size: 6.1pt; color: #475569; line-height: 1.26; }}
  .cud-strip {{ display: flex; gap: 8pt; background: #F8FAFC; border: 0.75pt solid #CBD5E1; border-radius: 7pt; padding: 7pt 10pt; align-items: center; }}
  .cud-stop {{ flex: 1; text-align: center; }}
  .cud-dot {{ height: 12pt; border-radius: 3pt; margin-bottom: 3pt; }}
  .spec-tbl {{ width: 100%; border-collapse: collapse; font-size: 6.7pt; }}
  .spec-tbl th {{ background: #0F172A; color: #FFFFFF; text-align: left; padding: 4pt 6pt; }}
  .spec-tbl td {{ padding: 3.4pt 6pt; border-bottom: 0.5pt solid #E2E8F0; color: #334155; vertical-align: top; }}
  .spec-tbl tr:nth-child(even) {{ background: #F8FAFC; }}
  .two-col {{ display: flex; gap: 0.16in; }}
  .half {{ flex: 1; }}
  .rule-card {{ background: #F8FAFC; border: 0.75pt solid #CBD5E1; border-radius: 7pt; padding: 0.11in 0.13in; }}
  .rule-card h4 {{ font-size: 8.8pt; color: #0F172A; margin-bottom: 4pt; }}
  .rule-card ul {{ list-style: none; }}
  .rule-card li {{ font-size: 7.4pt; line-height: 1.38; color: #334155; margin-bottom: 3.5pt; }}
  .cmd-box {{ background: #090F1A; color: #38BDF8; border-radius: 7pt; border: 1pt solid #334155; padding: 0.11in 0.14in; font-size: 7.2pt; line-height: 1.52; }}
  .footer {{ position: absolute; left: 0.52in; right: 0.52in; bottom: 0.22in; border-top: 0.75pt solid #E2E8F0; padding-top: 7pt; display: flex; justify-content: space-between; font-size: 7.3pt; color: #64748B; }}
</style></head><body>

<div class="bg-page page-break">
  <div class="top-band">
    <div><h1>{esc(b["name"])} Print Brand Guide &amp; Color Calibration (v2.4)</h1><p>Supercell v2 Emblem Rules, HEX/CMYK Press Swatches, &amp; Colorblind-Safe (CUD) Reference</p></div>
    <div class="mono" style="font-size:8.5pt;color:#38BDF8;font-weight:700;">{esc(b["version"])}</div>
  </div>
  <div class="content">
    <div>
      <div class="sec-h">1. Supercell v2 Emblem &amp; Clear-Space Rules</div>
      <div class="emblem-row">
        <div class="emblem-box eb-dark"><table class="emblem-tbl"><tr><td class="emb-td"><div class="cs-frame">{emb_d}</div></td><td class="eb-notes"><h4>Dark HUD Surface</h4><p>Maintain <strong>&ge; 0.25&times; emblem diameter</strong> clear space on all sides. Use full-color 6-band Supercell v2 emblem on SweepNavy950 (#090F1A) or SweepSlate900 (#0F172A).</p></td></tr></table></div>
        <div class="emblem-box eb-light"><table class="emblem-tbl"><tr><td class="emb-td"><div class="cs-frame">{emb_l}</div></td><td class="eb-notes"><h4>Daylight Paper Surface</h4><p>Present inside its rounded navy tile (rx = 22%) for crisp separation on white stock. Never stretch aspect ratios, crop rings, or add drop shadows to monochrome icons.</p></td></tr></table></div>
      </div>
    </div>
    <div><div class="sec-h">2. Calibrated Screen (HEX) &amp; Press (CMYK) Swatch System</div><div class="swatch-grid">{swatch_cards}</div></div>
    <div><div class="sec-h">3. Colorblind-Safe (Okabe-Ito CUD) Reflectivity Ramp</div><div class="cud-strip">{cud_bar}</div></div>
  </div>
  <div class="footer"><span><strong>{esc(b["name"])}</strong> Brand Identity &amp; Print Reference &bull; {esc(b["website_display"])}</span><span class="mono">Page 1 of 2</span></div>
</div>

<div class="bg-page page-break">
  <div class="top-band">
    <div><h1>Commercial Print Specs, Editorial Rules &amp; Multi-Format CLI</h1><p>Trim, Bleed, Safe Area, Paper Stock, Website Integration, &amp; Python Regeneration</p></div>
    <div class="mono" style="font-size:8.5pt;color:#38BDF8;font-weight:700;">PDF + SVG + 300 DPI PNG</div>
  </div>
  <div class="content">
    <div>
      <div class="sec-h">4. Commercial Print Specifications (Trim, Bleed &amp; Stock)</div>
      <table class="spec-tbl">
        <thead><tr><th>Deliverable</th><th>Trim Size</th><th>With 0.125" Bleed</th><th>Safe Area</th><th>Recommended Stock &amp; Finish</th></tr></thead>
        <tbody>
          <tr><td><strong>Postcard v2</strong><br/>(Front &amp; Back)</td><td class="mono">6.0" &times; 4.0"</td><td class="mono">6.25" &times; 4.25"</td><td class="mono">5.75" &times; 3.75"</td><td>16 pt C1S (Coated 1 Side): Silk/Matte laminate on Night HUD front; uncoated writable back for USPS postage.</td></tr>
          <tr><td><strong>Slick Sheet v2</strong><br/>(2-Page Letter)</td><td class="mono">8.5" &times; 11.0"</td><td class="mono">8.75" &times; 11.25"</td><td class="mono">8.0" &times; 10.5"</td><td>100 lb Silk/Matte Text or 80 lb Matte Cover for rich dark-navy ink coverage with zero booth glare.</td></tr>
          <tr><td><strong>Contact Cards v2</strong><br/>(Night &amp; Day)</td><td class="mono">3.5" &times; 2.0"</td><td class="mono">3.75" &times; 2.25"</td><td class="mono">3.25" &times; 1.75"</td><td>16 pt or 18 pt Soft-Touch Matte Cover (or 32 pt Triple-Layer with Cyan seam) for crisp dark solids.</td></tr>
          <tr><td><strong>10-Up Office Sheet</strong><br/>(Duplex Letter)</td><td class="mono">8.5" &times; 11.0"</td><td class="mono">No bleed (cut marks)</td><td class="mono">0.45" / 0.75"</td><td>80–110 lb White Cardstock, 100% Actual Size, duplex Flip on Long Edge.</td></tr>
          <tr><td><strong>Tri-Fold Brochure</strong><br/>(6-Panel Letter)</td><td class="mono">11.0" &times; 8.5"</td><td class="mono">11.25" &times; 8.75"</td><td class="mono">10.5" &times; 8.0"</td><td>100 lb Gloss/Matte Text; standard letter C-fold (3.67" panels).</td></tr>
          <tr><td><strong>QR Counter Standee</strong><br/>(5" &times; 7" Tent)</td><td class="mono">5.0" &times; 7.0"</td><td class="mono">5.25" &times; 7.25"</td><td class="mono">4.5" &times; 6.5"</td><td>16 pt Matte Cover or acrylic 5"&times;7" booth frame (Night &amp; Daylight faces).</td></tr>
          <tr><td><strong>Die-Cut Sticker</strong><br/>(3" &times; 3" + 6-Up)</td><td class="mono">3.0" &times; 3.0"</td><td class="mono">3.25" &times; 3.25"</td><td class="mono">2.65" &times; 2.65"</td><td>Weatherproof matte vinyl with spot <code>CutContour</code> rounded-square die-line.</td></tr>
          <tr><td><strong>Conference Posters</strong><br/>(Night &amp; Daylight)</td><td class="mono">18.0" &times; 24.0"</td><td class="mono">18.25" &times; 24.25"</td><td class="mono">17.0" &times; 23.0"</td><td>100 lb Matte Poster or 10 mil Satin Photo; mount on 3/16" foam core.</td></tr>
          <tr><td><strong>Tabletop Banner</strong><br/>(16:9 Widescreen)</td><td class="mono">32.0" &times; 18.0"</td><td class="mono">32.25" &times; 18.25"</td><td class="mono">30.5" &times; 16.5"</td><td>13 oz Matte Curl-Free Vinyl or Tension Fabric; scales to 48"&times;27".</td></tr>
          <tr><td><strong>Pull-Up Standee</strong><br/>(33.5" &times; 80")</td><td class="mono">33.5" &times; 80.0"</td><td class="mono">33.75" &times; 80.25"</td><td class="mono">6" bottom leader</td><td>13 oz No-Curl Grey-Back Vinyl; bottom 6" reserved for retractable roller.</td></tr>
          <tr><td><strong>Table Runner</strong><br/>(30" &times; 24" Front)</td><td class="mono">30.0" &times; 24.0"</td><td class="mono">30.25" &times; 24.25"</td><td class="mono">28.0" &times; 22.0"</td><td>Polyester twill dye-sublimation drape for 6 ft or 8 ft conference tables.</td></tr>
        </tbody>
      </table>
    </div>
    <div class="two-col">
      <div class="half"><div class="sec-h">5. Typography &amp; Accessibility</div><div class="rule-card"><h4>Instrument-Grade Type System</h4><ul><li><strong>Primary Sans:</strong> Inter / Roboto / Google Sans for crisp legibility at print &amp; mobile sizes.</li><li><strong>Telemetry Mono:</strong> JetBrains Mono / Liberation Mono with <strong>tabular numerals (tnum)</strong>.</li><li><strong>Contrast Floor:</strong> &ge; 4.5:1 body copy and &ge; 3:1 headings/UI borders across Night &amp; Daylight themes.</li><li><strong>QR Quiet Plate:</strong> Minimum 0.8" &times; 0.8" on pure white (#FFFFFF) with 2-module quiet zone.</li></ul></div></div>
      <div class="half"><div class="sec-h">6. Editorial &amp; Policy Guardrails</div><div class="rule-card"><h4>Voice &amp; Naming Standards</h4><ul><li><strong>Brand Name:</strong> Always <strong>GeoSweep</strong> (exact camel-case); source-available under PolyForm Noncommercial 1.0.0.</li><li><strong>OGC Standards:</strong> Always use spaced hyphens: <strong>OGC API - Tiles</strong> and <strong>OGC API - EDR</strong>.</li><li><strong>Oxford Commas:</strong> Required in all lists (<em>1 mi, 2.5 mi, and 5 mi</em>; <em>phone, widget, and Android Auto</em>).</li><li><strong>Zero Hype:</strong> Never use banned superlatives (<em>#1, Best, Free, Revolutionary, AI-Powered</em>).</li></ul></div></div>
    </div>
    <div>
      <div class="sec-h">7. Regenerating PDFs, SVGs, 300 DPI PNGs &amp; Standalone Web Page</div>
      <div class="cmd-box mono">
        # Install dependencies once (plus poppler-utils for pdftoppm PNG export)<br/>
        pip install weasyprint reportlab<br/><br/>
        # Regenerate all PDFs, SVGs, 300 DPI PNGs, SHA-256 manifest, and print-media.html<br/>
        python3 generate_geosweep_print_pack_v2.4.py --config print_pack_v2.4_config.json --out-dir ./output<br/><br/>
        # Export digital/web PDFs without printer crop marks<br/>
        python3 generate_geosweep_print_pack_v2.4.py --no-crop-marks --formats pdf,svg,png,web
      </div>
    </div>
  </div>
  <div class="footer"><span><strong>{esc(b["name"])}</strong> {esc(b["version"])} &bull; {esc(b["support_email"])}</span><span class="mono">Page 2 of 2</span></div>
</div>
</body></html>"""


# ---------------------------------------------------------------------------
# 5. Standalone Vector SVG Generators
# ---------------------------------------------------------------------------
def build_standalone_svgs(cfg: _Config, svg_dir: Path) -> list[Path]:
    """Write the standalone emblem, HUD, postcard, and contact card SVG assets.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.
    svg_dir : Path
        Directory for generated vector files.

    Returns
    -------
    list[Path]
        Paths of the standalone illustrations and print layouts written to disk.
    """
    svg_dir.mkdir(parents=True, exist_ok=True)
    b = cfg["brand"]
    c = cfg["contact_card"]
    p = cfg["postcard"]
    written: list[Path] = []

    def write_svg(name: str, content: str) -> None:
        """Save a standalone SVG and record its path for the catalog.

        Parameters
        ----------
        name : str
            Filename relative to the SVG output directory.
        content : str
            Complete SVG text to write as UTF-8.
        """
        path = svg_dir / name
        path.write_text(content, encoding="utf-8")
        written.append(path)
        print(f"Generated SVG: {path} ({path.stat().st_size:,} bytes)")

    write_svg("GeoSweep_Emblem_Supercell_v2.svg", supercell_emblem_svg(512, "emb_svg", True))
    write_svg("GeoSweep_HUD_Radar_Instrument_v2.svg", radar_hud_v2_svg(560, 516, "hud_svg"))

    emb_inner = supercell_emblem_svg(112, "ccnf_e", True).replace("<svg ", '<svg x="74" y="54" ')
    write_svg(
        "GeoSweep_ContactCard_Night_Front_v2.svg",
        f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1050 600" width="1050" height="600">
  <defs>
    <radialGradient id="nf_glow" cx="85%" cy="22%" r="60%"><stop offset="0%" stop-color="#38BDF8" stop-opacity="0.26"/><stop offset="100%" stop-color="#090F1A" stop-opacity="0"/></radialGradient>
    <linearGradient id="nf_rail" x1="0" y1="0" x2="0" y2="1"><stop offset="0%" stop-color="#38BDF8"/><stop offset="58%" stop-color="#0284C7"/><stop offset="100%" stop-color="#10B981"/></linearGradient>
  </defs>
  <rect width="1050" height="600" fill="#090F1A"/><rect width="1050" height="600" fill="url(#nf_glow)"/><rect width="24" height="600" fill="url(#nf_rail)"/>
  {emb_inner}
  <text x="214" y="106" fill="#FFFFFF" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="52" font-weight="700">{esc(b["name"])}</text>
  <text x="216" y="142" fill="#38BDF8" font-family="JetBrains Mono, Consolas, monospace" font-size="24" font-weight="700">{esc(b["app_id"])} • {esc(b["version"])}</text>
  <text x="76" y="295" fill="#FFFFFF" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="44" font-weight="700">{esc(c["name"])}</text>
  <text x="76" y="340" fill="#94A3B8" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="29">{esc(c["title"])}</text>
  <line x1="76" y1="436" x2="974" y2="436" stroke="#38BDF8" stroke-opacity="0.32" stroke-width="2"/>
  <text x="76" y="486" fill="#CBD5E1" font-family="JetBrains Mono, Consolas, monospace" font-size="26"><tspan fill="#38BDF8" font-weight="700">E </tspan>{esc(c["email"])}</text>
  <text x="76" y="534" fill="#CBD5E1" font-family="JetBrains Mono, Consolas, monospace" font-size="26"><tspan fill="#38BDF8" font-weight="700">W </tspan>{esc(c["website"])}  •  {esc(c["location"])}</text>
</svg>""",
    )

    emb_b = supercell_emblem_svg(96, "ccnb_e", True).replace("<svg ", '<svg x="66" y="64" ')
    qr_g = make_qr_group_svg(c["qr_url"], x=708, y=106, size=256)
    write_svg(
        "GeoSweep_ContactCard_Night_Back_v2.svg",
        f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1050 600" width="1050" height="600">
  <defs><linearGradient id="nb_bar" x1="0" y1="0" x2="1" y2="0"><stop offset="0%" stop-color="#0284C7"/><stop offset="55%" stop-color="#38BDF8"/><stop offset="100%" stop-color="#10B981"/></linearGradient></defs>
  <rect width="1050" height="600" fill="#0F172A"/><rect width="1050" height="16" fill="url(#nb_bar)"/>
  {emb_b}
  <text x="184" y="128" fill="#FFFFFF" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="48" font-weight="700">{esc(b["name"])}</text>
  <text x="66" y="226" fill="#CBD5E1" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="30">{esc(b["short_tagline"])}</text>
  <rect x="66" y="274" width="136" height="44" rx="22" fill="#1E293B" stroke="#38BDF8" stroke-opacity="0.45" stroke-width="2"/>
  <text x="134" y="304" text-anchor="middle" fill="#38BDF8" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="22" font-weight="700">Phone</text>
  <rect x="218" y="274" width="146" height="44" rx="22" fill="#1E293B" stroke="#38BDF8" stroke-opacity="0.45" stroke-width="2"/>
  <text x="291" y="304" text-anchor="middle" fill="#38BDF8" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="22" font-weight="700">Widget</text>
  <rect x="380" y="274" width="218" height="44" rx="22" fill="#1E293B" stroke="#38BDF8" stroke-opacity="0.45" stroke-width="2"/>
  <text x="489" y="304" text-anchor="middle" fill="#38BDF8" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="22" font-weight="700">Android Auto</text>
  <text x="66" y="528" fill="#10B981" font-family="JetBrains Mono, Consolas, monospace" font-size="30" font-weight="700">{esc(c["website"])}</text>
  <rect x="694" y="92" width="284" height="284" rx="18" fill="#FFFFFF"/>{qr_g}
  <text x="836" y="424" text-anchor="middle" fill="#94A3B8" font-family="JetBrains Mono, Consolas, monospace" font-size="22">{esc(c["qr_label"])}</text>
</svg>""",
    )

    emb_d = supercell_emblem_svg(112, "ccdf_e", True).replace("<svg ", '<svg x="74" y="54" ')
    write_svg(
        "GeoSweep_ContactCard_Day_Front_v2.svg",
        f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1050 600" width="1050" height="600">
  <defs><linearGradient id="df_rail" x1="0" y1="0" x2="0" y2="1"><stop offset="0%" stop-color="#0369A1"/><stop offset="58%" stop-color="#0284C7"/><stop offset="100%" stop-color="#10B981"/></linearGradient></defs>
  <rect width="1050" height="600" fill="#FFFFFF"/><rect width="24" height="600" fill="url(#df_rail)"/>
  {emb_d}
  <text x="214" y="106" fill="#0F172A" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="52" font-weight="700">{esc(b["name"])}</text>
  <text x="216" y="142" fill="#0369A1" font-family="JetBrains Mono, Consolas, monospace" font-size="24" font-weight="700">{esc(b["app_id"])} • {esc(b["version"])}</text>
  <text x="76" y="295" fill="#0F172A" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="44" font-weight="700">{esc(c["name"])}</text>
  <text x="76" y="340" fill="#475569" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="29">{esc(c["title"])}</text>
  <line x1="76" y1="436" x2="974" y2="436" stroke="#CBD5E1" stroke-width="2"/>
  <text x="76" y="486" fill="#334155" font-family="JetBrains Mono, Consolas, monospace" font-size="26"><tspan fill="#0369A1" font-weight="700">E </tspan>{esc(c["email"])}</text>
  <text x="76" y="534" fill="#334155" font-family="JetBrains Mono, Consolas, monospace" font-size="26"><tspan fill="#0369A1" font-weight="700">W </tspan>{esc(c["website"])}  •  {esc(c["location"])}</text>
</svg>""",
    )

    emb_p = supercell_emblem_svg(84, "pcf_e", True).replace("<svg ", '<svg x="64" y="64" ')
    hud_p = radar_hud_v2_svg(480, 442, "pcf_h").replace("<svg ", '<svg x="660" y="148" ')
    write_svg(
        "GeoSweep_Postcard_Front_v2.svg",
        f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1200 800" width="1200" height="800">
  <defs>
    <radialGradient id="pc_glow" cx="76%" cy="46%" r="58%"><stop offset="0%" stop-color="#38BDF8" stop-opacity="0.25"/><stop offset="100%" stop-color="#090F1A" stop-opacity="0"/></radialGradient>
    <linearGradient id="pc_bar" x1="0" y1="0" x2="1" y2="0"><stop offset="0%" stop-color="#0284C7"/><stop offset="50%" stop-color="#38BDF8"/><stop offset="100%" stop-color="#10B981"/></linearGradient>
  </defs>
  <rect width="1200" height="800" fill="#090F1A"/><rect width="1200" height="800" fill="url(#pc_glow)"/><rect width="1200" height="14" fill="url(#pc_bar)"/>
  {emb_p}
  <text x="168" y="114" fill="#FFFFFF" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="44" font-weight="700">{esc(b["name"])}</text>
  <text x="392" y="110" fill="#38BDF8" font-family="JetBrains Mono, Consolas, monospace" font-size="20" font-weight="700">{esc(b["version"])}</text>
  <text x="64" y="204" fill="#38BDF8" font-family="JetBrains Mono, Consolas, monospace" font-size="17" font-weight="700" letter-spacing="2">{esc(p["eyebrow"])}</text>
  <text x="64" y="274" fill="#FFFFFF" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="48" font-weight="700">Live weather radar and</text>
  <text x="64" y="330" fill="#FFFFFF" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="48" font-weight="700">storm distance rings.</text>
  <text x="64" y="394" fill="#CBD5E1" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="22">Track approaching storms with 6-hour playback,</text>
  <text x="64" y="426" fill="#CBD5E1" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="22">true 1 mi, 2.5 mi, and 5 mi geodesic rings, and</text>
  <text x="64" y="458" fill="#CBD5E1" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="22">zero ad trackers—built on open OGC standards.</text>
  <rect x="64" y="510" width="168" height="44" rx="22" fill="#0F172A" stroke="#38BDF8" stroke-opacity="0.5" stroke-width="1.8"/>
  <text x="148" y="539" text-anchor="middle" fill="#E0F2FE" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="18" font-weight="700">Zero Ad SDKs</text>
  <rect x="246" y="510" width="194" height="44" rx="22" fill="#0F172A" stroke="#38BDF8" stroke-opacity="0.5" stroke-width="1.8"/>
  <text x="343" y="539" text-anchor="middle" fill="#E0F2FE" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="18" font-weight="700">6-Hour Playback</text>
  <rect x="64" y="568" width="234" height="44" rx="22" fill="#0F172A" stroke="#38BDF8" stroke-opacity="0.5" stroke-width="1.8"/>
  <text x="181" y="597" text-anchor="middle" fill="#E0F2FE" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="18" font-weight="700">OGC Open Standards</text>
  {hud_p}
  <line x1="64" y1="714" x2="1136" y2="714" stroke="#38BDF8" stroke-opacity="0.28" stroke-width="1.5"/>
  <circle cx="74" cy="752" r="7" fill="#10B981"/>
  <text x="92" y="759" fill="#94A3B8" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="20">Zero Ad SDKs • Open OGC Standards • Local-First GPS</text>
  <text x="1136" y="759" text-anchor="end" fill="#38BDF8" font-family="JetBrains Mono, Consolas, monospace" font-size="24" font-weight="700">{esc(b["website_display"])}</text>
</svg>""",
    )

    qr_pb = make_qr_group_svg(p["qr_url"], x=712, y=282, size=146)
    write_svg(
        "GeoSweep_Postcard_Back_v2.svg",
        f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1200 800" width="1200" height="800">
  <defs><linearGradient id="pb_bar" x1="0" y1="0" x2="1" y2="0"><stop offset="0%" stop-color="#0369A1"/><stop offset="60%" stop-color="#0284C7"/><stop offset="100%" stop-color="#10B981"/></linearGradient></defs>
  <rect width="1200" height="800" fill="#FFFFFF"/><rect width="1200" height="12" fill="url(#pb_bar)"/>
  <line x1="650" y1="56" x2="650" y2="744" stroke="#CBD5E1" stroke-width="2"/>
  <text x="56" y="88" fill="#0369A1" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="16" font-weight="700" letter-spacing="2">GEOSWEEP • OPEN GEOSPATIAL RADAR</text>
  <text x="56" y="132" fill="#0F172A" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="28" font-weight="700">Built for Storm Trackers, Commuters,</text>
  <text x="56" y="166" fill="#0F172A" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="28" font-weight="700">and GIS Operators</text>
  <text x="56" y="232" fill="#334155" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="19"><tspan fill="#0284C7" font-weight="700">▸ </tspan>Phone HUD, Glance Widgets (Responsive), &amp; Android Auto</text>
  <text x="56" y="286" fill="#334155" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="19"><tspan fill="#0284C7" font-weight="700">▸ </tspan>Stream NOAA NEXRAD, GOES-East IR, &amp; custom OGC</text>
  <text x="56" y="340" fill="#334155" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="19"><tspan fill="#0284C7" font-weight="700">▸ </tspan>Persistent offline basemaps &amp; Colorblind-Safe (CUD)</text>
  <text x="56" y="394" fill="#334155" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="19"><tspan fill="#0284C7" font-weight="700">▸ </tspan>Zero ad SDKs, Keystore AES-GCM, &amp; local .geojsonl</text>
  <line x1="56" y1="670" x2="612" y2="670" stroke="#E2E8F0" stroke-width="1.5"/>
  <text x="56" y="704" fill="#64748B" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="14">Situational awareness only; not for official NOAA/NWS warnings.</text>
  <text x="56" y="726" fill="#64748B" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="14">{esc(b["attribution"])}</text>
  <text x="692" y="92" fill="#475569" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="17">{esc(p["return_address"][0])}</text>
  <text x="692" y="118" fill="#475569" font-family="JetBrains Mono, Consolas, monospace" font-size="16">{esc(p["return_address"][1])}</text>
  <text x="692" y="144" fill="#475569" font-family="JetBrains Mono, Consolas, monospace" font-size="16">{esc(p["return_address"][2])}</text>
  <rect x="996" y="64" width="144" height="160" rx="8" fill="none" stroke="#94A3B8" stroke-width="2" stroke-dasharray="8 6"/>
  <text x="1068" y="140" text-anchor="middle" fill="#64748B" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="14">PLACE</text>
  <text x="1068" y="160" text-anchor="middle" fill="#64748B" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="14">STAMP HERE</text>
  <rect x="692" y="264" width="448" height="184" rx="14" fill="#0F172A"/>
  <rect x="706" y="276" width="158" height="158" rx="8" fill="#FFFFFF"/>{qr_pb}
  <text x="884" y="318" fill="#FFFFFF" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="20" font-weight="700">{esc(p["cta_title"])}</text>
  <text x="884" y="348" fill="#CBD5E1" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="15">Scan for docs, OGC feeds,</text>
  <text x="884" y="370" fill="#CBD5E1" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="15">&amp; Android beta options.</text>
  <text x="884" y="410" fill="#38BDF8" font-family="JetBrains Mono, Consolas, monospace" font-size="16" font-weight="700">geosweep.app/beta.html</text>
  <line x1="692" y1="554" x2="1140" y2="554" stroke="#CBD5E1" stroke-width="2"/>
  <line x1="692" y1="628" x2="1140" y2="628" stroke="#CBD5E1" stroke-width="2"/>
  <line x1="692" y1="702" x2="1140" y2="702" stroke="#CBD5E1" stroke-width="2"/>
</svg>""",
    )
    return written


# ---------------------------------------------------------------------------
# 6. High-Resolution 300 DPI PNG Renderer (via pdftoppm)
# ---------------------------------------------------------------------------
def render_pngs_from_pdfs(
    pdf_paths: Mapping[str, Path], png_dir: Path, dpi: int = 300
) -> list[Path]:
    """Render selected PDF pages as PNG files with pdftoppm.

    Parameters
    ----------
    pdf_paths : Mapping[str, Path]
        Source PDF paths indexed by layout identifier.
    png_dir : Path
        Directory for rasterized page previews.
    dpi : int
        Output resolution in dots per inch.

    Returns
    -------
    list[Path]
        Renamed page images in layout order, or an empty list without pdftoppm.

    Raises
    ------
    subprocess.CalledProcessError
        The selected converter exits unsuccessfully.
    """
    pdftoppm = shutil.which("pdftoppm")
    if not pdftoppm:
        print("WARNING: pdftoppm not found on PATH; skipping PNG generation.")
        return []
    png_dir.mkdir(parents=True, exist_ok=True)
    generated: list[Path] = []
    mapping = {
        "postcard": ("GeoSweep_Postcard", ["Front", "Back"]),
        "slicksheet": ("GeoSweep_SlickSheet", ["Page1_Executive", "Page2_TechSpec"]),
        "cards": ("GeoSweep_ContactCard", ["Night_Front", "Night_Back", "Day_Front", "Day_Back"]),
        "brandguide": ("GeoSweep_BrandGuide", ["Page1_Colors", "Page2_PrintSpecs"]),
    }
    for key, (prefix, labels) in mapping.items():
        pdf = pdf_paths.get(key)
        if not pdf or not pdf.exists():
            continue
        tmp_prefix = png_dir / f"_tmp_{key}"
        subprocess.run([pdftoppm, "-png", "-r", str(dpi), str(pdf), str(tmp_prefix)], check=True)
        for idx, raw in enumerate(sorted(png_dir.glob(f"_tmp_{key}-*.png"))):
            lbl = labels[idx] if idx < len(labels) else f"Page{idx + 1}"
            target = png_dir / f"{prefix}_{lbl}_{dpi}dpi_v2.png"
            raw.replace(target)
            generated.append(target)
            print(f"Generated PNG: {target} ({target.stat().st_size:,} bytes)")
    return generated


# ---------------------------------------------------------------------------
# 7. Complete Standalone Web Page (site/print-media.html) + Manifest + Copy
# ---------------------------------------------------------------------------
def build_standalone_print_media_page(cfg: _Config, manifest: _Manifest) -> str:
    """Build the self-contained print media catalog HTML page.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.
    manifest : _Manifest
        Asset records, publication metadata, and file counts for this build.

    Returns
    -------
    str
        HTML catalog with download links and metadata for the supplied manifest.
    """
    b = cfg["brand"]
    c = cfg["contact_card"]
    w = cfg["website_integration"]
    base_url = w["base_download_path"]
    canonical = w.get("canonical_url", "https://geosweep.app/print-media.html")
    cf_token = w.get("cloudflare_beacon_token", "b8aab094006b4e148442457b24854258")

    nav_emblem = supercell_emblem_svg(32, "navMark", True)
    card_emblem = supercell_emblem_svg(44, "cardMark", True)
    hud_preview = radar_hud_v2_svg(215, 198, "webHud")

    # Click-to-copy calibrated swatches
    swatch_items = "".join(
        f'<button type="button" class="swatch-btn" data-copy="{esc(hx)} / {esc(cmyk)}" title="Copy {esc(name)} HEX and CMYK">'
        f'<span class="swatch-bar" style="background:{hx};color:{fg};">{esc(hx)}</span>'
        f'<span class="swatch-info"><strong>{esc(name)}</strong><span class="tnum sw-cmyk">{esc(cmyk)}</span></span>'
        f"</button>"
        for name, hx, cmyk, _, fg in BRAND_SWATCHES
    )
    cud_items = "".join(
        f'<button type="button" class="cud-chip" data-copy="{esc(hx)}" title="Copy {esc(lbl)} ({esc(hx)})">'
        f'<span class="cud-swatch" style="background:{hx};"></span>'
        f'<span class="tnum"><strong>{esc(hx)}</strong></span>'
        f'<span class="cud-lbl">{esc(lbl)}</span></button>'
        for lbl, hx, _ in CUD_SWATCHES
    )

    # Full manifest rows with copyable SHA-256
    manifest_rows = "".join(
        f'<tr data-fmt="{esc(a["format"].lower())}">'
        f'<td><a class="file-link" href="{esc(a["path"])}" download>{esc(a["filename"])}</a>'
        f'<div class="file-sub">{esc(a["title"])}</div></td>'
        f'<td><span class="fmt-badge fmt-{esc(a["format"].lower())} tnum">{esc(a["format"])}</span></td>'
        f'<td class="tnum">{esc(a["dimensions"])}</td>'
        f'<td class="tnum">{esc(a["sizeHuman"])}</td>'
        f'<td class="tnum sha-cell"><code>{esc(a["sha256"][:16])}&hellip;</code> '
        f'<button type="button" class="copy-mini-btn" data-copy="{esc(a["sha256"])}" aria-label="Copy SHA-256 for {esc(a["filename"])}">Copy SHA-256</button></td>'
        f"</tr>"
        for a in manifest["assets"]
    )

    return f"""<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>Print Media Pack &amp; Brand Collateral — GeoSweep</title>
  <meta name="description" content="Download GeoSweep press-ready 6x4 postcards, 2-page OGC slick sheets, Night HUD and Daylight contact cards, and calibrated HEX/CMYK brand guides as 300 DPI PDFs, vector SVGs, and PNGs." />
  <link rel="canonical" href="{esc(canonical)}" />
  <meta name="theme-color" content="#090F1A" />
  <meta http-equiv="Content-Security-Policy" content="default-src 'self'; script-src 'self' 'unsafe-inline' https://static.cloudflareinsights.com; style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'self' https://cloudflareinsights.com; font-src 'self' data:;" />
  <link rel="icon" href="./favicon.ico" sizes="any" />
  <link rel="icon" type="image/png" sizes="32x32" href="./favicon-32x32.png" />
  <link rel="apple-touch-icon" href="./apple-touch-icon-180x180.png" />
  <link rel="manifest" href="./site.webmanifest" />
  <meta property="og:type" content="website" />
  <meta property="og:site_name" content="GeoSweep" />
  <meta property="og:title" content="GeoSweep Print Media Pack &amp; Brand Collateral" />
  <meta property="og:description" content="Press-calibrated postcards, two-page OGC slick sheets, contact cards, and brand identity guides as 300 DPI PDFs, vector SVGs, and PNGs." />
  <meta property="og:url" content="{esc(canonical)}" />
  <meta property="og:image" content="https://geosweep.app/og-image-1200x630.png" />
  <meta property="og:image:width" content="1200" />
  <meta property="og:image:height" content="630" />
  <meta property="og:image:alt" content="GeoSweep supercell radar sweep emblem next to the GeoSweep title and print-ready brand collateral overview." />
  <meta name="twitter:card" content="summary_large_image" />
  <meta name="twitter:title" content="GeoSweep Print Media Pack &amp; Brand Collateral" />
  <meta name="twitter:description" content="Download 300 DPI PDFs, vector SVGs, and PNGs for GeoSweep postcards, slick sheets, contact cards, and brand guides." />
  <meta name="twitter:image" content="https://geosweep.app/og-image-1200x630.png" />
  <link rel="stylesheet" href="./styles.css" />
  <script type="application/ld+json">
  {{
    "@context": "https://schema.org",
    "@type": "WebPage",
    "name": "GeoSweep Print Media Pack & Brand Collateral",
    "url": "{esc(canonical)}",
    "description": "Press-calibrated postcards, two-page product slick sheets, Night HUD and Daylight contact cards, and brand identity guides for GeoSweep.",
    "isPartOf": {{ "@type": "WebSite", "name": "GeoSweep", "url": "https://geosweep.app/" }}
  }}
  </script>
  <script type="application/ld+json">
  {{
    "@context": "https://schema.org",
    "@type": "BreadcrumbList",
    "itemListElement": [
      {{ "@type": "ListItem", "position": 1, "name": "Home", "item": "https://geosweep.app/" }},
      {{ "@type": "ListItem", "position": 2, "name": "Press Kit", "item": "https://geosweep.app/press-kit.html" }},
      {{ "@type": "ListItem", "position": 3, "name": "Print Media Pack", "item": "{esc(canonical)}" }}
    ]
  }}
  </script>
  <style>
    /* Self-contained GeoSweep Night HUD + Daylight tokens & Print Media layout
       (mirrors site/styles.css so page works identically inside site/ or standalone) */
    :root {{
      --bg-canvas: #090F1A;
      --bg-surface: #0F172A;
      --bg-card: rgba(15, 23, 42, 0.78);
      --bg-card-strong: #0F172A;
      --bg-elevated: #1E293B;
      --border: #334155;
      --border-soft: rgba(51, 65, 85, 0.72);
      --text-primary: #F8FAFC;
      --text-secondary: #CBD5E1;
      --text-muted: #94A3B8;
      --accent-sweep: #38BDF8;
      --accent-blue: #0284C7;
      --accent-blue-hover: #0369A1;
      --live-green: #10B981;
      --live-text: #34D399;
      --warn-amber: #F59E0B;
      --radius-sm: 8px;
      --radius-md: 14px;
      --radius-lg: 18px;
      --font-sans: 'Inter', 'Google Sans', system-ui, -apple-system, 'Segoe UI', Roboto, sans-serif;
      --font-mono: 'JetBrains Mono', ui-monospace, 'SFMono-Regular', Menlo, Consolas, monospace;
    }}
    [data-theme="day"] {{
      --bg-canvas: #F8FAFC;
      --bg-surface: #FFFFFF;
      --bg-card: #FFFFFF;
      --bg-card-strong: #FFFFFF;
      --bg-elevated: #F1F5F9;
      --border: #CBD5E1;
      --border-soft: #E2E8F0;
      --text-primary: #0F172A;
      --text-secondary: #334155;
      --text-muted: #475569;
      --accent-sweep: #0369A1;
      --accent-blue: #0369A1;
      --accent-blue-hover: #075985;
      --live-green: #047857;
      --live-text: #047857;
      --warn-amber: #B45309;
    }}
    *, *::before, *::after {{ box-sizing: border-box; }}
    html {{ scroll-behavior: smooth; }}
    body {{
      margin: 0;
      font-family: var(--font-sans);
      background: var(--bg-canvas);
      color: var(--text-primary);
      line-height: 1.6;
      -webkit-font-smoothing: antialiased;
    }}
    .tnum, code, pre {{ font-family: var(--font-mono); font-variant-numeric: tabular-nums; }}
    a {{ color: var(--accent-sweep); text-decoration: none; }}
    a:hover {{ text-decoration: underline; }}
    a:focus-visible, button:focus-visible {{ outline: 2px solid var(--accent-sweep); outline-offset: 2px; border-radius: 6px; }}
    .skip-link {{
      position: absolute; left: -9999px; top: 8px; z-index: 999;
      background: var(--accent-blue); color: #FFFFFF; padding: 10px 16px; border-radius: 8px; font-weight: 700;
    }}
    .skip-link:focus {{ left: 16px; }}
    .container {{ width: min(1140px, 92vw); margin: 0 auto; }}

    /* Sticky Glass Navbar */
    .site-header {{
      position: sticky; top: 0; z-index: 100;
      background: rgba(9, 15, 26, 0.84);
      backdrop-filter: blur(14px);
      border-bottom: 1px solid var(--border-soft);
    }}
    [data-theme="day"] .site-header {{ background: rgba(248, 250, 252, 0.90); }}
    .nav-inner {{ display: flex; align-items: center; justify-content: space-between; min-height: 68px; gap: 16px; }}
    .brand-link {{ display: inline-flex; align-items: center; gap: 10px; font-weight: 700; font-size: 1.1rem; color: var(--text-primary); text-decoration: none; }}
    .brand-link:hover {{ text-decoration: none; }}
    .nav-links {{ display: flex; align-items: center; gap: 18px; font-size: 0.92rem; }}
    .nav-links a {{ color: var(--text-secondary); font-weight: 500; padding: 6px 2px; }}
    .nav-links a:hover, .nav-links a[aria-current="page"] {{ color: var(--accent-sweep); text-decoration: none; }}
    .nav-controls {{ display: flex; align-items: center; gap: 10px; }}
    .icon-btn {{
      display: inline-flex; align-items: center; justify-content: center; gap: 6px;
      background: var(--bg-elevated); color: var(--text-primary);
      border: 1px solid var(--border); border-radius: 99px;
      padding: 7px 12px; font-size: 0.82rem; font-weight: 600; cursor: pointer;
    }}
    .icon-btn:hover {{ border-color: var(--accent-sweep); }}
    .mobile-menu-btn {{ display: none; }}
    .btn {{
      display: inline-flex; align-items: center; justify-content: center; gap: 8px;
      padding: 10px 18px; border-radius: 10px; font-weight: 600; font-size: 0.9rem;
      border: 1px solid transparent; cursor: pointer; text-decoration: none; transition: transform 0.14s ease, border-color 0.14s ease;
    }}
    .btn:hover {{ text-decoration: none; transform: translateY(-1px); }}
    .btn-primary {{ background: var(--accent-blue); color: #FFFFFF; }}
    .btn-primary:hover {{ background: var(--accent-blue-hover); }}
    .btn-secondary {{ background: var(--bg-elevated); color: var(--text-primary); border-color: var(--border); }}
    .btn-secondary:hover {{ border-color: var(--accent-sweep); }}
    .btn-sm {{ padding: 7px 12px; font-size: 0.80rem; border-radius: 8px; }}

    /* Breadcrumbs & Hero */
    .breadcrumbs {{ display: flex; align-items: center; gap: 8px; font-size: 0.82rem; color: var(--text-muted); padding: 22px 0 6px; }}
    .pm-hero {{
      position: relative; padding: 26px 0 44px;
      background: radial-gradient(circle at 82% 24%, rgba(56, 189, 248, 0.15) 0%, transparent 52%);
      border-bottom: 1px solid var(--border-soft);
    }}
    [data-theme="day"] .pm-hero {{ background: radial-gradient(circle at 82% 24%, rgba(3, 105, 161, 0.08) 0%, transparent 52%); }}
    .hero-split {{ display: grid; grid-template-columns: 1.25fr 0.85fr; gap: 36px; align-items: center; }}
    .eyebrow {{
      display: inline-flex; align-items: center; gap: 8px;
      font-size: 0.76rem; font-weight: 700; letter-spacing: 0.10em; text-transform: uppercase;
      color: var(--accent-sweep); margin-bottom: 12px;
    }}
    .live-dot {{ width: 8px; height: 8px; border-radius: 50%; background: var(--live-green); display: inline-block; }}
    .pm-hero h1 {{ font-size: clamp(1.95rem, 3.6vw, 2.85rem); line-height: 1.12; letter-spacing: -0.025em; margin: 0 0 14px; }}
    .hero-lead {{ font-size: 1.03rem; color: var(--text-secondary); max-width: 60ch; margin: 0 0 22px; }}
    .hero-actions {{ display: flex; flex-wrap: wrap; gap: 12px; margin-bottom: 24px; }}
    .metric-strip {{ display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; }}
    .metric-box {{
      background: var(--bg-card); border: 1px solid var(--border-soft); border-top: 2px solid var(--accent-sweep);
      border-radius: var(--radius-sm); padding: 12px 10px; text-align: center;
    }}
    .metric-val {{ font-size: 1.18rem; font-weight: 700; color: var(--accent-sweep); }}
    .metric-lbl {{ font-size: 0.74rem; color: var(--text-muted); margin-top: 2px; font-weight: 600; }}
    .hero-visual-card {{
      background: linear-gradient(155deg, rgba(15, 23, 42, 0.92), rgba(9, 15, 26, 0.96));
      border: 1px solid var(--border); border-radius: var(--radius-lg); padding: 20px;
      display: flex; flex-direction: column; align-items: center; gap: 14px;
      box-shadow: 0 20px 50px rgba(0, 0, 0, 0.35);
    }}
    .hero-visual-meta {{
      width: 100%; display: flex; justify-content: space-between; align-items: center;
      font-size: 0.76rem; color: #CBD5E1; border-top: 1px solid #1E293B; padding-top: 10px;
    }}

    /* Sections */
    .section {{ padding: 52px 0; border-bottom: 1px solid var(--border-soft); }}
    .section-head {{ margin-bottom: 24px; max-width: 68ch; }}
    .section-head h2 {{ font-size: 1.65rem; letter-spacing: -0.02em; margin: 4px 0 8px; }}
    .section-head p {{ color: var(--text-secondary); margin: 0; }}

    /* Filter Bar */
    .filter-bar {{ display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 12px; margin-bottom: 22px; }}
    .filter-pills {{ display: flex; flex-wrap: wrap; gap: 8px; }}
    .filter-btn {{
      background: var(--bg-elevated); color: var(--text-secondary);
      border: 1px solid var(--border); border-radius: 99px;
      padding: 7px 14px; font-size: 0.82rem; font-weight: 600; cursor: pointer;
    }}
    .filter-btn[aria-pressed="true"] {{ background: var(--accent-blue); color: #FFFFFF; border-color: var(--accent-blue); }}
    .live-status {{ font-size: 0.82rem; color: var(--text-muted); }}

    /* Deliverable Cards */
    .deliverable-grid {{ display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 20px; }}
    .deliv-card {{
      background: var(--bg-card); border: 1px solid var(--border); border-radius: var(--radius-md);
      padding: 22px; display: flex; flex-direction: column; justify-content: space-between; gap: 14px;
    }}
    .deliv-top {{ display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 8px; }}
    .spec-pill {{
      font-size: 0.74rem; font-weight: 700; padding: 3px 10px; border-radius: 99px;
      background: rgba(56, 189, 248, 0.14); color: var(--accent-sweep); border: 1px solid rgba(56, 189, 248, 0.35);
    }}
    [data-theme="day"] .spec-pill {{ background: #E0F2FE; color: #0369A1; border-color: #BAE6FD; }}
    .fmt-list {{ font-size: 0.74rem; color: var(--live-text); font-weight: 700; }}
    .deliv-card h3 {{ font-size: 1.18rem; margin: 0; }}
    .deliv-card p {{ font-size: 0.90rem; color: var(--text-secondary); margin: 0; }}
    .stock-note {{
      font-size: 0.80rem; color: var(--text-muted); background: var(--bg-elevated);
      border-left: 3px solid var(--accent-sweep); padding: 8px 12px; border-radius: 6px;
    }}
    .deliv-actions {{ display: flex; flex-wrap: wrap; gap: 8px; margin-top: 4px; }}

    /* Personalized Contact Preview Strip */
    .contact-highlight {{
      margin-top: 22px; background: var(--bg-card); border: 1px solid var(--border);
      border-radius: var(--radius-md); padding: 18px 22px;
      display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 16px;
    }}
    .contact-id {{ display: flex; align-items: center; gap: 14px; }}
    .contact-id h3 {{ margin: 0; font-size: 1.02rem; }}
    .contact-id p {{ margin: 2px 0 0; font-size: 0.84rem; color: var(--text-secondary); }}

    /* Swatches */
    .swatch-grid {{ display: grid; grid-template-columns: repeat(auto-fill, minmax(190px, 1fr)); gap: 12px; margin-bottom: 22px; }}
    .swatch-btn {{
      text-align: left; background: var(--bg-card); border: 1px solid var(--border);
      border-radius: 10px; overflow: hidden; padding: 0; cursor: pointer; color: var(--text-primary);
    }}
    .swatch-btn:hover {{ border-color: var(--accent-sweep); }}
    .swatch-bar {{ display: flex; align-items: center; height: 38px; padding: 0 12px; font-family: var(--font-mono); font-size: 0.80rem; font-weight: 700; }}
    .swatch-info {{ display: flex; flex-direction: column; gap: 2px; padding: 9px 12px; font-size: 0.80rem; }}
    .sw-cmyk {{ font-size: 0.72rem; color: var(--text-muted); }}
    .cud-grid {{ display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); gap: 10px; }}
    .cud-chip {{
      background: var(--bg-card); border: 1px solid var(--border); border-radius: 8px;
      padding: 8px; display: flex; flex-direction: column; align-items: center; gap: 4px; cursor: pointer; color: var(--text-primary); font-size: 0.74rem;
    }}
    .cud-swatch {{ width: 100%; height: 18px; border-radius: 4px; }}
    .cud-lbl {{ color: var(--text-muted); font-size: 0.70rem; }}

    /* Tables */
    .table-wrap {{ overflow-x: auto; border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-card); }}
    table {{ width: 100%; border-collapse: collapse; font-size: 0.86rem; min-width: 640px; }}
    th {{ text-align: left; background: var(--bg-elevated); color: var(--text-primary); padding: 12px 14px; font-size: 0.78rem; text-transform: uppercase; letter-spacing: 0.06em; border-bottom: 1px solid var(--border); }}
    td {{ padding: 11px 14px; border-bottom: 1px solid var(--border-soft); color: var(--text-secondary); vertical-align: middle; }}
    tr:last-child td {{ border-bottom: 0; }}
    .file-link {{ font-weight: 600; color: var(--accent-sweep); }}
    .file-sub {{ font-size: 0.76rem; color: var(--text-muted); margin-top: 2px; }}
    .fmt-badge {{ display: inline-block; padding: 2px 8px; border-radius: 99px; font-size: 0.72rem; font-weight: 700; }}
    .fmt-pdf {{ background: rgba(239, 68, 68, 0.16); color: #FCA5A5; }}
    .fmt-svg {{ background: rgba(56, 189, 248, 0.16); color: #7DD3FC; }}
    .fmt-png {{ background: rgba(16, 185, 129, 0.16); color: #6EE7B7; }}
    [data-theme="day"] .fmt-pdf {{ background: #FEE2E2; color: #991B1B; }}
    [data-theme="day"] .fmt-svg {{ background: #E0F2FE; color: #075985; }}
    [data-theme="day"] .fmt-png {{ background: #D1FAE5; color: #065F46; }}
    .sha-cell {{ white-space: nowrap; }}
    .copy-mini-btn {{
      margin-left: 6px; padding: 3px 8px; border-radius: 6px; font-size: 0.72rem; font-weight: 600;
      background: var(--bg-elevated); color: var(--text-primary); border: 1px solid var(--border); cursor: pointer;
    }}
    .copy-mini-btn:hover {{ border-color: var(--accent-sweep); }}

    /* CLI Block */
    .code-card {{
      background: #090F1A; color: #E2E8F0; border: 1px solid #334155; border-top: 3px solid #38BDF8;
      border-radius: var(--radius-md); padding: 18px 20px; position: relative; overflow-x: auto;
    }}
    .code-card pre {{ margin: 0; font-size: 0.82rem; line-height: 1.6; }}
    .code-copy-btn {{
      position: absolute; top: 12px; right: 12px;
      background: #1E293B; color: #38BDF8; border: 1px solid #334155; border-radius: 8px;
      padding: 6px 12px; font-size: 0.76rem; font-weight: 700; cursor: pointer;
    }}

    /* Categorized 4-Column GeoSweep Footer */
    .site-footer {{ border-top: 1px solid var(--border-soft); padding: 44px 0 32px; color: var(--text-secondary); font-size: 0.88rem; }}
    .footer-grid {{ display: grid; grid-template-columns: 1.5fr repeat(3, minmax(0, 1fr)); gap: 32px 24px; }}
    .footer-brand .brand-link {{ padding: 0; font-size: 1.05rem; }}
    .footer-brand p {{ margin: 8px 0 12px; max-width: 34ch; font-size: 0.86rem; color: var(--text-secondary); }}
    .footer-meta-links {{ display: inline-flex; align-items: center; gap: 8px; font-size: 0.84rem; }}
    .footer-col h3 {{ margin: 0 0 10px; font-size: 0.74rem; font-weight: 700; letter-spacing: 0.06em; text-transform: uppercase; color: var(--text-primary); }}
    .footer-col ul {{ list-style: none; margin: 0; padding: 0; display: grid; gap: 6px; }}
    .footer-col a {{ color: var(--text-secondary); display: inline-block; padding: 3px 0; }}
    .footer-col a:hover, .footer-col a[aria-current="page"] {{ color: var(--accent-sweep); }}
    .footer-bottom {{ margin-top: 32px; padding-top: 18px; border-top: 1px solid var(--border-soft); font-size: 0.82rem; color: var(--text-muted); display: flex; justify-content: space-between; flex-wrap: wrap; gap: 8px; }}

    @media (max-width: 880px) {{
      .hero-split, .deliverable-grid {{ grid-template-columns: 1fr; }}
      .metric-strip {{ grid-template-columns: repeat(2, minmax(0, 1fr)); }}
      .cud-grid {{ grid-template-columns: repeat(3, minmax(0, 1fr)); }}
      .nav-links {{ display: none; position: absolute; top: 68px; left: 0; right: 0; background: var(--bg-surface); border-bottom: 1px solid var(--border); flex-direction: column; padding: 16px 24px; align-items: flex-start; }}
      .nav-links.open {{ display: flex; }}
      .mobile-menu-btn {{ display: inline-flex; }}
      .footer-grid {{ grid-template-columns: repeat(3, minmax(0, 1fr)); }}
      .footer-brand {{ grid-column: 1 / -1; padding-bottom: 16px; border-bottom: 1px solid var(--border-soft); }}
    }}
    @media (max-width: 600px) {{
      .footer-grid {{ grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 24px 16px; }}
      .footer-col a {{ min-height: 36px; display: inline-flex; align-items: center; }}
    }}
    @media (prefers-reduced-motion: reduce) {{ html {{ scroll-behavior: auto; }} .btn {{ transition: none; }} }}
    @media (prefers-reduced-transparency: reduce) {{ .site-header, .deliv-card {{ backdrop-filter: none; background: var(--bg-card-strong); }} }}
    @media (forced-colors: active) {{ .deliv-card, .btn, .swatch-btn, .filter-btn {{ border: 1px solid CanvasText; }} }}
    @media print {{ .site-header, .site-footer, .filter-bar, .code-copy-btn, .copy-mini-btn {{ display: none !important; }} body {{ background: #FFFFFF !important; color: #000000 !important; }} }}
  </style>
</head>
<body>
  <a class="skip-link" href="#main-content">Skip to main content</a>

  <header class="site-header">
    <div class="container nav-inner">
      <a class="brand-link" href="./">{nav_emblem}<span>GeoSweep</span></a>
      <nav id="primary-nav" class="nav-links" aria-label="Primary">
        <a href="./features.html">Features</a>
        <a href="./catalog.html">Public Feeds</a>
        <a href="./compare.html">Compare</a>
        <a href="./docs/index.html">Docs</a>
        <a href="./press-kit.html">Press Kit</a>
        <a href="./print-media.html" aria-current="page">Print Media</a>
      </nav>
      <div class="nav-controls">
        <button id="theme-toggle" type="button" class="icon-btn" aria-label="Toggle Daylight and Night HUD theme">Day / Night</button>
        <a class="btn btn-primary btn-sm" href="./beta.html">Install APK</a>
        <button id="mobile-menu-toggle" type="button" class="icon-btn mobile-menu-btn" aria-expanded="false" aria-controls="primary-nav">Menu</button>
      </div>
    </div>
  </header>

  <main id="main-content">
    <div class="container">
      <nav class="breadcrumbs" aria-label="Breadcrumb">
        <a href="./">Home</a>
        <span aria-hidden="true">/</span>
        <a href="./press-kit.html">Press Kit</a>
        <span aria-hidden="true">/</span>
        <span aria-current="page">Print Media Pack</span>
      </nav>
    </div>

    <!-- HERO -->
    <section class="pm-hero">
      <div class="container hero-split">
        <div>
          <div class="eyebrow tnum"><span class="live-dot" aria-hidden="true"></span>{esc(w["section_eyebrow"])} &bull; {esc(b["version"])}</div>
          <h1>{esc(w["section_title"])}</h1>
          <p class="hero-lead">{esc(w["section_lead"])}</p>
          <div class="hero-actions">
            <a class="btn btn-primary" href="{esc(base_url)}GeoSweep_Print_Media_Pack_v2.zip" download>Download Complete Pack (.zip)</a>
            <a class="btn btn-secondary" href="#deliverables">Browse Deliverables</a>
            <a class="btn btn-secondary" href="./press-kit.html">Digital Press Kit</a>
          </div>
          <div class="metric-strip">
            <div class="metric-box"><div class="metric-val tnum">5</div><div class="metric-lbl">Press-Ready PDFs</div></div>
            <div class="metric-box"><div class="metric-val tnum">7</div><div class="metric-lbl">Vector SVGs</div></div>
            <div class="metric-box"><div class="metric-val tnum">10</div><div class="metric-lbl">300 DPI PNGs</div></div>
            <div class="metric-box"><div class="metric-val tnum">0.125&Prime;</div><div class="metric-lbl">Full Press Bleed</div></div>
          </div>
        </div>
        <aside class="hero-visual-card" aria-label="GeoSweep Night HUD Print Preview">
          {hud_preview}
          <div class="hero-visual-meta tnum">
            <span>Supercell v2 &bull; HEX + CMYK</span>
            <span style="color:#10B981;font-weight:700;">SHA-256 Verified</span>
          </div>
        </aside>
      </div>
    </section>

    <!-- DELIVERABLES SHOWCASE -->
    <section id="deliverables" class="section">
      <div class="container">
        <div class="section-head">
          <div class="eyebrow tnum">Press-Ready &amp; Office-Ready Collateral</div>
          <h2>Download Individual Deliverables</h2>
          <p>Every PDF is built to commercial US press dimensions with 0.125&Prime; bleed and crop marks, paired with editable vector SVGs and 300 DPI PNG renders.</p>
        </div>

        <div class="deliverable-grid">
          <article class="deliv-card">
            <div>
              <div class="deliv-top">
                <span class="spec-pill tnum">6&Prime; &times; 4&Prime; + 0.125&Prime; Bleed</span>
                <span class="fmt-list tnum">PDF &bull; SVG &bull; 300 DPI PNG</span>
              </div>
              <h3 style="margin-top:10px;">Storm Radar Postcard</h3>
              <p style="margin-top:6px;">Full-bleed Night HUD radar front showcasing 1 mi, 2.5 mi, and 5 mi geodesic rings, paired with a USPS First-Class mailable Daylight back and scannable GitHub Releases QR code.</p>
            </div>
            <div class="stock-note"><strong>Recommended Stock:</strong> 16 pt C1S (matte/silk laminated front, uncoated writable back for postage).</div>
            <div class="deliv-actions">
              <a class="btn btn-primary btn-sm" href="{esc(base_url)}GeoSweep_Postcard_6x4_PrintReady_v2.pdf" download>Download Print PDF</a>
              <a class="btn btn-secondary btn-sm" href="{esc(base_url)}svg/GeoSweep_Postcard_Front_v2.svg" download>Front SVG</a>
              <a class="btn btn-secondary btn-sm" href="{esc(base_url)}svg/GeoSweep_Postcard_Back_v2.svg" download>Back SVG</a>
              <a class="btn btn-secondary btn-sm" href="{esc(base_url)}png/GeoSweep_Postcard_Front_300dpi_v2.png" download>300 DPI PNG</a>
            </div>
          </article>

          <article class="deliv-card">
            <div>
              <div class="deliv-top">
                <span class="spec-pill tnum">8.5&Prime; &times; 11&Prime; US Letter (2 Pages)</span>
                <span class="fmt-list tnum">PDF &bull; 300 DPI PNG</span>
              </div>
              <h3 style="margin-top:10px;">Product Slick Sheet &amp; Technical Spec</h3>
              <p style="margin-top:6px;">Page 1 delivers an executive overview of Android Mobile HUD, Jetpack Glance Widgets, and Android Auto coexistence; Page 2 details OGC API - Tiles, OGC API - EDR, offline quotas, and security guarantees.</p>
            </div>
            <div class="stock-note"><strong>Recommended Stock:</strong> 100 lb Silk/Matte Text or 80 lb Matte Cover for rich navy ink coverage without glare.</div>
            <div class="deliv-actions">
              <a class="btn btn-primary btn-sm" href="{esc(base_url)}GeoSweep_SlickSheet_OnePager_8.5x11_v2.pdf" download>Download 2-Page PDF</a>
              <a class="btn btn-secondary btn-sm" href="{esc(base_url)}png/GeoSweep_SlickSheet_Page1_Executive_300dpi_v2.png" download>Page 1 PNG</a>
              <a class="btn btn-secondary btn-sm" href="{esc(base_url)}png/GeoSweep_SlickSheet_Page2_TechSpec_300dpi_v2.png" download>Page 2 PNG</a>
            </div>
          </article>

          <article class="deliv-card">
            <div>
              <div class="deliv-top">
                <span class="spec-pill tnum">3.5&Prime; &times; 2.0&Prime; + 10-Up Sheet</span>
                <span class="fmt-list tnum">Night &amp; Day &bull; PDF &bull; SVG &bull; PNG</span>
              </div>
              <h3 style="margin-top:10px;">Contact &amp; Community Cards</h3>
              <p style="margin-top:6px;">Press-ready Night HUD and Daylight Crisp editions featuring scannable QR codes on white quiet plates, plus a duplex-aligned 10-up US Letter sheet with hairline cut marks.</p>
            </div>
            <div class="stock-note"><strong>Recommended Stock:</strong> 16–18 pt Soft-Touch Matte Cover (or 80–110 lb cardstock printed at 100% Actual Size for 10-up).</div>
            <div class="deliv-actions">
              <a class="btn btn-primary btn-sm" href="{esc(base_url)}GeoSweep_ContactCards_3.5x2_PrintReady_v2.pdf" download>Press PDF (4 pp)</a>
              <a class="btn btn-secondary btn-sm" href="{esc(base_url)}GeoSweep_ContactCards_10Up_LetterSheet_v2.pdf" download>10-Up Sheet PDF</a>
              <a class="btn btn-secondary btn-sm" href="{esc(base_url)}svg/GeoSweep_ContactCard_Night_Front_v2.svg" download>Night SVG</a>
              <a class="btn btn-secondary btn-sm" href="{esc(base_url)}svg/GeoSweep_ContactCard_Day_Front_v2.svg" download>Day SVG</a>
            </div>
          </article>

          <article class="deliv-card">
            <div>
              <div class="deliv-top">
                <span class="spec-pill tnum">Brand Identity &amp; Color Calibration</span>
                <span class="fmt-list tnum">PDF &bull; SVG Emblem &bull; JSON</span>
              </div>
              <h3 style="margin-top:10px;">Print Brand Guide &amp; Specifications</h3>
              <p style="margin-top:6px;">Official 6-band Supercell v2 emblem clear-space rules (&ge; 0.25&times;), 13 calibrated HEX and CMYK swatches, Okabe-Ito Colorblind-Safe (CUD) ramp, paper stocks, and editorial guardrails.</p>
            </div>
            <div class="stock-note"><strong>Includes:</strong> Standalone <code>GeoSweep_Emblem_Supercell_v2.svg</code> and <code>GeoSweep_HUD_Radar_Instrument_v2.svg</code>.</div>
            <div class="deliv-actions">
              <a class="btn btn-primary btn-sm" href="{esc(base_url)}GeoSweep_Print_Brand_Guide_and_Specs_v2.pdf" download>Brand Guide PDF</a>
              <a class="btn btn-secondary btn-sm" href="{esc(base_url)}svg/GeoSweep_Emblem_Supercell_v2.svg" download>Emblem SVG</a>
              <a class="btn btn-secondary btn-sm" href="{esc(base_url)}svg/GeoSweep_HUD_Radar_Instrument_v2.svg" download>HUD SVG</a>
            </div>
          </article>
        </div>

        <div class="contact-highlight">
          <div class="contact-id">
            {card_emblem}
            <div>
              <h3>Active Contact Card Edition: {esc(c["name"])}</h3>
              <p>{esc(c["title"])} &bull; {esc(c["organization"])} &bull; <span class="tnum">{esc(c["email"])}</span> &bull; {esc(c["location"])}</p>
            </div>
          </div>
          <a class="btn btn-secondary btn-sm" href="#regenerate">Customize &amp; Regenerate via Python &rarr;</a>
        </div>
      </div>
    </section>

    <!-- CALIBRATED BRAND PALETTE -->
    <section id="palette" class="section">
      <div class="container">
        <div class="section-head">
          <div class="eyebrow tnum">Calibrated Screen (HEX) &amp; Press (CMYK)</div>
          <h2>Brand Color Palette &amp; Colorblind-Safe Ramp</h2>
          <p>Click any swatch below to copy its exact HEX and CMYK press breakdown to your clipboard.</p>
        </div>

        <div class="swatch-grid">{swatch_items}</div>

        <h3 style="font-size:0.92rem;text-transform:uppercase;letter-spacing:0.08em;color:var(--accent-sweep);margin:0 0 10px;">Colorblind-Safe (Okabe-Ito CUD) Reflectivity Ramp</h3>
        <div class="cud-grid">{cud_items}</div>
        <div id="copy-toast" class="live-status tnum" role="status" aria-live="polite" style="margin-top:12px;min-height:1.2em;"></div>
      </div>
    </section>

    <!-- COMMERCIAL PRINT SPECIFICATIONS -->
    <section id="print-specs" class="section">
      <div class="container">
        <div class="section-head">
          <div class="eyebrow tnum">Pre-Press Verification</div>
          <h2>Commercial Print Specifications</h2>
          <p>Trim, bleed, safe-area margins, and paper finishes for commercial offset/digital printers and office duplex printing.</p>
        </div>
        <div class="table-wrap">
          <table>
            <thead>
              <tr><th>Deliverable</th><th>Trim Size</th><th>With 0.125&Prime; Bleed</th><th>Safe Area</th><th>Recommended Stock &amp; Finish</th></tr>
            </thead>
            <tbody>
              <tr><td><strong>Postcard v2 (Front &amp; Back)</strong></td><td class="tnum">6.0&Prime; &times; 4.0&Prime;</td><td class="tnum">6.25&Prime; &times; 4.25&Prime;</td><td class="tnum">5.75&Prime; &times; 3.75&Prime;</td><td>16 pt C1S (Silk/Matte laminate front; uncoated writable back for USPS postage).</td></tr>
              <tr><td><strong>Slick Sheet v2 (2-Page Letter)</strong></td><td class="tnum">8.5&Prime; &times; 11.0&Prime;</td><td class="tnum">8.75&Prime; &times; 11.25&Prime;</td><td class="tnum">8.0&Prime; &times; 10.5&Prime;</td><td>100 lb Silk/Matte Text or 80 lb Matte Cover for glare-free booth lighting.</td></tr>
              <tr><td><strong>Contact Cards v2 (Night &amp; Day)</strong></td><td class="tnum">3.5&Prime; &times; 2.0&Prime;</td><td class="tnum">3.75&Prime; &times; 2.25&Prime;</td><td class="tnum">3.25&Prime; &times; 1.75&Prime;</td><td>16 pt or 18 pt Soft-Touch Matte Cover (or 32 pt Triple-Layer with Cyan seam).</td></tr>
              <tr><td><strong>10-Up Office Sheet (Duplex)</strong></td><td class="tnum">8.5&Prime; &times; 11.0&Prime;</td><td class="tnum">No bleed (cut marks)</td><td class="tnum">0.45&Prime; / 0.75&Prime;</td><td>80–110 lb White Cardstock, 100% Actual Size, Flip on Long Edge duplexing.</td></tr>
            </tbody>
          </table>
        </div>
      </div>
    </section>

    <!-- COMPLETE ASSET MANIFEST -->
    <section id="manifest" class="section">
      <div class="container">
        <div class="section-head">
          <div class="eyebrow tnum">Integrity &amp; Direct Downloads</div>
          <h2>Complete Asset Manifest ({manifest["assetCount"]} Files)</h2>
          <p>Filter by format or verify file integrity against <a href="{esc(base_url)}print-media-manifest.json" download><code>print-media-manifest.json</code></a> (updated <span class="tnum">{esc(manifest["updatedUtc"])}</span>).</p>
        </div>

        <div class="filter-bar">
          <div class="filter-pills" role="group" aria-label="Filter downloadable assets by format">
            <button type="button" class="filter-btn" data-filter="all" aria-pressed="true">All Formats ({manifest["assetCount"]})</button>
            <button type="button" class="filter-btn" data-filter="pdf" aria-pressed="false">Print PDFs (5)</button>
            <button type="button" class="filter-btn" data-filter="svg" aria-pressed="false">Vector SVGs (7)</button>
            <button type="button" class="filter-btn" data-filter="png" aria-pressed="false">300 DPI PNGs (10)</button>
          </div>
          <div id="filter-status" class="live-status tnum" aria-live="polite">Showing all {manifest["assetCount"]} verified assets.</div>
        </div>

        <div class="table-wrap">
          <table id="manifest-table">
            <thead>
              <tr><th>File &amp; Deliverable</th><th>Format</th><th>Dimensions</th><th>Size</th><th>SHA-256 Checksum</th></tr>
            </thead>
            <tbody>{manifest_rows}</tbody>
          </table>
        </div>
      </div>
    </section>

    <!-- PYTHON REGENERATION -->
    <section id="regenerate" class="section" style="border-bottom:0;">
      <div class="container">
        <div class="section-head">
          <div class="eyebrow tnum">Reproducible Build Pipeline</div>
          <h2>Regenerate Collateral After Future App Updates</h2>
          <p>All copy, contact details, version numbers, and QR destinations live in <a href="{esc(base_url)}print_pack_v2.4_config.json" download><code>print_pack_v2.4_config.json</code></a>. Edit the JSON and run <a href="{esc(base_url)}generate_geosweep_print_pack_v2.4.py" download><code>generate_geosweep_print_pack_v2.4.py</code></a> to rebuild every PDF, SVG, 300 DPI PNG, manifest, and this standalone page.</p>
        </div>

        <div class="code-card">
          <button type="button" class="code-copy-btn" data-copy="pip install weasyprint reportlab&#10;python3 generate_geosweep_print_pack_v2.4.py --config print_pack_v2.4_config.json --out-dir ./output">Copy CLI</button>
          <pre class="tnum"># 1. Install Python dependencies (plus poppler-utils for pdftoppm PNG export)
pip install weasyprint reportlab

# 2. Regenerate all PDFs, SVGs, 300 DPI PNGs, SHA-256 manifest, and print-media.html
python3 generate_geosweep_print_pack_v2.4.py --config print_pack_v2.4_config.json --out-dir ./output

# 3. Optional: export web/digital PDFs without printer crop marks
python3 generate_geosweep_print_pack_v2.4.py --no-crop-marks --formats pdf,svg,png,web</pre>
        </div>
      </div>
    </section>
  </main>

  <footer class="site-footer">
    <div class="container">
      <div class="footer-grid">
        <div class="footer-brand">
          <a class="brand-link" href="./">GeoSweep</a>
          <p>Open-standards radar, satellite cloud, and OGC telemetry for Android, widgets, and Android Auto.</p>
          <div class="footer-meta-links">
            <a href="{esc(b["github_url"])}">GitHub</a>
            <span aria-hidden="true">&bull;</span>
            <a href="mailto:{esc(b["support_email"])}">{esc(b["support_email"])}</a>
          </div>
        </div>
        <div class="footer-col">
          <h3>Product</h3>
          <ul>
            <li><a href="./features.html">Features</a></li>
            <li><a href="./catalog.html">Public Feeds</a></li>
            <li><a href="./compare.html">Compare</a></li>
            <li><a href="./beta.html">Install APK</a></li>
            <li><a href="./changelog.html">Changelog</a></li>
          </ul>
        </div>
        <div class="footer-col">
          <h3>Resources</h3>
          <ul>
            <li><a href="./docs/index.html">Docs</a></li>
            <li><a href="./press-kit.html">Press Kit</a></li>
            <li><a href="./print-media.html" aria-current="page">Print Media</a></li>
            <li><a href="./support.html">Support</a></li>
            <li><a href="./about.html">About</a></li>
          </ul>
        </div>
        <div class="footer-col">
          <h3>Legal &amp; Trust</h3>
          <ul>
            <li><a href="./privacy.html">Privacy Policy</a></li>
            <li><a href="./terms.html">Terms &amp; Safety</a></li>
            <li><a href="./security.html">Security</a></li>
            <li><a href="./notices.html">Open-Source Notices</a></li>
          </ul>
        </div>
      </div>
      <div class="footer-bottom">
        <span>&copy; 2026 GeoSweep &bull; Built on MapLibre Native &amp; Open OGC Standards</span>
        <span class="tnum">{esc(b["license"])}</span>
      </div>
    </div>
  </footer>

  <script src="./app.js" defer></script>
  <script>
    (function () {{
      "use strict";
      var root = document.documentElement;
      var saved = null;
      try {{ saved = localStorage.getItem("geosweep-theme"); }} catch (e) {{}}
      if (saved === "day") root.setAttribute("data-theme", "day");

      var themeBtn = document.getElementById("theme-toggle");
      if (themeBtn && !themeBtn.dataset.bound) {{
        themeBtn.dataset.bound = "1";
        themeBtn.addEventListener("click", function () {{
          var isDay = root.getAttribute("data-theme") === "day";
          if (isDay) {{
            root.removeAttribute("data-theme");
            try {{ localStorage.setItem("geosweep-theme", "night"); }} catch (e) {{}}
          }} else {{
            root.setAttribute("data-theme", "day");
            try {{ localStorage.setItem("geosweep-theme", "day"); }} catch (e) {{}}
          }}
        }});
      }}

      var menuBtn = document.getElementById("mobile-menu-toggle");
      var nav = document.getElementById("primary-nav");
      if (menuBtn && nav) {{
        menuBtn.addEventListener("click", function () {{
          var open = nav.classList.toggle("open");
          menuBtn.setAttribute("aria-expanded", open ? "true" : "false");
        }});
      }}

      var filterBtns = document.querySelectorAll(".filter-btn");
      var rows = document.querySelectorAll("#manifest-table tbody tr");
      var filterStatus = document.getElementById("filter-status");
      filterBtns.forEach(function (btn) {{
        btn.addEventListener("click", function () {{
          var target = btn.getAttribute("data-filter");
          filterBtns.forEach(function (b) {{ b.setAttribute("aria-pressed", b === btn ? "true" : "false"); }});
          var visible = 0;
          rows.forEach(function (row) {{
            var show = target === "all" || row.getAttribute("data-fmt") === target;
            row.style.display = show ? "" : "none";
            if (show) visible += 1;
          }});
          if (filterStatus) {{
            filterStatus.textContent = "Showing " + visible + " " + (target === "all" ? "verified assets." : target.toUpperCase() + " assets.");
          }}
        }});
      }});

      var toast = document.getElementById("copy-toast");
      document.querySelectorAll("[data-copy]").forEach(function (el) {{
        el.addEventListener("click", function () {{
          var val = el.getAttribute("data-copy");
          if (navigator.clipboard && navigator.clipboard.writeText) {{
            navigator.clipboard.writeText(val).catch(function () {{}});
          }}
          var orig = el.textContent;
          if (el.classList.contains("copy-mini-btn") || el.classList.contains("code-copy-btn")) {{
            el.textContent = "Copied";
            setTimeout(function () {{ el.textContent = orig; }}, 1400);
          }}
          if (toast) {{
            toast.textContent = "Copied to clipboard: " + (val.length > 48 ? val.slice(0, 48) + "…" : val);
          }}
        }});
      }});
    }})();
  </script>
  <!-- Cloudflare Web Analytics -->
  <script defer src="https://static.cloudflareinsights.com/beacon.min.js" data-cf-beacon='{{"token": "{esc(cf_token)}"}}'></script>
</body>
</html>
"""


def file_metadata(path: Path) -> tuple[int, str]:
    """Read the file size and SHA-256 digest from the same open stream.

    Parameters
    ----------
    path : Path
        Local asset to measure and hash.

    Returns
    -------
    tuple[int, str]
        Byte count and lowercase hexadecimal SHA-256 digest.

    Raises
    ------
    OSError
        The file cannot be opened, inspected, or read.
    """
    with path.open("rb") as stream:
        size = os.fstat(stream.fileno()).st_size
        return size, hashlib.file_digest(stream, "sha256").hexdigest()


def build_web_integration_assets(
    cfg: _Config,
    out_dir: Path,
    pdf_paths: Mapping[str, Path],
    svg_paths: Sequence[Path],
    png_paths: Sequence[Path],
) -> None:
    """Write the web catalog manifest and standalone page for generated assets.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.
    out_dir : Path
        Destination directory for this build.
    pdf_paths : Mapping[str, Path]
        Source PDF paths indexed by layout identifier.
    svg_paths : Sequence[Path]
        Generated vector assets in catalog order.
    png_paths : Sequence[Path]
        Raster preview files in catalog order.
    """
    b = cfg["brand"]
    w = cfg["website_integration"]
    base_url = w["base_download_path"]

    def file_entry(path: Path, rel_group: str, fmt: str, title: str, dims: str, alt: str) -> _Asset:
        """Build an asset entry from file metadata and display labels.

        Parameters
        ----------
        path : Path
            Local asset to measure and hash.
        rel_group : str
            Asset subdirectory appended to the download base URL.
        fmt : str
            File format label displayed by the catalog.
        title : str
            Human-readable asset name.
        dims : str
            Print dimensions or preview resolution for the listing.
        alt : str
            Asset description truncated to 140 characters.

        Returns
        -------
        _Asset
            Download URL, descriptive fields, file size, and SHA-256 digest.
        """
        size_bytes, digest = file_metadata(path)
        return {
            "filename": path.name,
            "path": f"{base_url}{rel_group}{path.name}",
            "format": fmt,
            "title": title,
            "dimensions": dims,
            "sizeBytes": size_bytes,
            "sizeHuman": f"{size_bytes / 1024:.1f} KB"
            if size_bytes < 1024 * 1024
            else f"{size_bytes / (1024 * 1024):.2f} MB",
            "sha256": digest,
            "alt": alt[:140],
        }

    entries: list[_Asset] = []
    pdf_meta = {
        "postcard": (
            '6" × 4" Postcard (Print-Ready)',
            '6.25" × 4.25" (w/ 0.125" bleed)',
            "GeoSweep Night HUD postcard front and USPS-mailable back with QR code.",
        ),
        "slicksheet": (
            "Product Slick Sheet / One-Pager",
            '8.5" × 11" US Letter (2 pages)',
            "GeoSweep two-page product one-pager and technical OGC specification sheet.",
        ),
        "cards": (
            "Contact Cards (Night & Day Editions)",
            '3.5" × 2.0" (w/ 0.125" bleed)',
            "GeoSweep Night HUD and Daylight business contact cards with scannable QR codes.",
        ),
        "cards10up": (
            "Contact Cards 10-Up Office Sheet",
            '8.5" × 11" US Letter (Duplex)',
            "GeoSweep 10-up duplex letter sheet of contact cards with hairline cut marks.",
        ),
        "brandguide": (
            "Print Brand Guide & Color Specs",
            '8.5" × 11" US Letter (2 pages)',
            "GeoSweep Supercell v2 clear-space rules, HEX/CMYK swatches, and CUD palette.",
        ),
    }
    for k, path in pdf_paths.items():
        if path.exists():
            title, dims, alt = pdf_meta[k]
            entries.append(file_entry(path, "pdf/", "PDF", title, dims, alt))
    for path in svg_paths:
        entries.append(
            file_entry(
                path,
                "svg/",
                "SVG",
                path.stem.replace("_", " "),
                "Scalable Vector",
                f"GeoSweep scalable vector graphic: {path.stem.replace('_', ' ')}.",
            )
        )
    for path in png_paths:
        entries.append(
            file_entry(
                path,
                "png/",
                "PNG",
                path.stem.replace("_", " "),
                f"{cfg['print_options']['png_dpi']} DPI",
                f"GeoSweep high-resolution preview: {path.stem.replace('_', ' ')}.",
            )
        )

    manifest: _Manifest = {
        "product": b["name"],
        "version": b["version"],
        "packVersion": cfg["schema_version"],
        "updatedUtc": datetime.now(UTC).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "license": b["license"],
        "assetCount": len(entries),
        "assets": entries,
    }
    manifest_path = out_dir / "print-media-manifest.json"
    manifest_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    print(f"Generated Manifest: {manifest_path}")

    # Complete Standalone Page: print-media.html
    standalone_html = build_standalone_print_media_page(cfg, manifest)
    page_path = out_dir / "print-media.html"
    page_path.write_text(standalone_html, encoding="utf-8")
    print(f"Generated Standalone Page: {page_path} ({page_path.stat().st_size:,} bytes)")


def render_pdf(html_str: str, output_path: Path) -> Path:
    """Render an HTML document to a PDF file.

    Parameters
    ----------
    html_str : str
        Complete HTML source with print styles and embedded artwork.
    output_path : Path
        Destination PDF, including any parent directories to create.

    Returns
    -------
    Path
        Path of the PDF written by WeasyPrint.
    """
    output_path.parent.mkdir(parents=True, exist_ok=True)
    weasyprint.HTML(string=html_str).write_pdf(str(output_path))
    print(f"Generated PDF: {output_path} ({output_path.stat().st_size:,} bytes)")
    return output_path


def main() -> None:
    """Parse legacy generator options and write the requested print assets."""
    parser = argparse.ArgumentParser(
        description="Generate GeoSweep Print Media Pack v2.1 (PDF, SVG, PNG, Standalone Web Page)."
    )
    parser.add_argument(
        "--config", default="print_pack_v2.4_config.json", help="Path to JSON configuration file."
    )
    parser.add_argument("--out-dir", default=".", help="Output directory for generated assets.")
    parser.add_argument(
        "--no-crop-marks", action="store_true", help="Omit printer crop marks on PDFs."
    )
    parser.add_argument(
        "--formats", default="pdf,svg,png,web", help="Comma-separated formats: pdf,svg,png,web"
    )
    parser.add_argument(
        "--dpi", type=int, default=None, help="Override PNG export DPI (default from config: 300)."
    )
    args = parser.parse_args()

    cfg: _Config = json.loads(Path(args.config).read_text(encoding="utf-8"))
    crop_marks = (
        False
        if args.no_crop_marks
        else bool(cfg.get("print_options", {}).get("include_crop_marks", True))
    )
    dpi = args.dpi or int(cfg.get("print_options", {}).get("png_dpi", 300))
    formats = {f.strip().lower() for f in args.formats.split(",") if f.strip()}
    out_dir = Path(args.out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)

    pdf_paths: dict[str, Path] = {}
    svg_paths: list[Path] = []
    png_paths: list[Path] = []

    if "pdf" in formats or "png" in formats:
        pdf_dir = out_dir / "pdf"
        pdf_paths["postcard"] = render_pdf(
            build_postcard_v2_html(cfg, crop_marks),
            pdf_dir / "GeoSweep_Postcard_6x4_PrintReady_v2.pdf",
        )
        pdf_paths["slicksheet"] = render_pdf(
            build_slick_sheet_v2_html(cfg, crop_marks),
            pdf_dir / "GeoSweep_SlickSheet_OnePager_8.5x11_v2.pdf",
        )
        pdf_paths["cards"] = render_pdf(
            build_contact_cards_v2_html(cfg, crop_marks),
            pdf_dir / "GeoSweep_ContactCards_3.5x2_PrintReady_v2.pdf",
        )
        pdf_paths["cards10up"] = render_pdf(
            build_contact_cards_10up_v2_html(cfg),
            pdf_dir / "GeoSweep_ContactCards_10Up_LetterSheet_v2.pdf",
        )
        pdf_paths["brandguide"] = render_pdf(
            build_brand_guide_v2_html(cfg), pdf_dir / "GeoSweep_Print_Brand_Guide_and_Specs_v2.pdf"
        )

    if "svg" in formats:
        svg_paths = build_standalone_svgs(cfg, out_dir / "svg")

    if "png" in formats:
        png_paths = render_pngs_from_pdfs(pdf_paths, out_dir / "png", dpi=dpi)

    if "web" in formats:
        build_web_integration_assets(cfg, out_dir, pdf_paths, svg_paths, png_paths)


# ---------------------------------------------------------------------------
# V2.4 COMPLETE PRINT MEDIA, BOOTH, SWAG & STRICT-CSP SITE CATALOG SUITE
# ---------------------------------------------------------------------------


def _apply_units(text: str, units: str) -> str:
    """Replace imperial distance labels with metric equivalents when requested.

    Parameters
    ----------
    text : str
        Original HTML or copy containing imperial distance labels.
    units : str
        Range label system, either imperial or metric.

    Returns
    -------
    str
        Copy with recognized distance phrases replaced for metric output.
    """
    if units != "metric":
        return text
    return (
        text.replace("1 mi, 2.5 mi, and 5 mi", "2 km, 5 km, and 10 km")
        .replace("1 / 2.5 / 5 mi", "2 / 5 / 10 km")
        .replace("1 / 2.5 / 5 mi Rings", "2 / 5 / 10 km Rings")
    )


def _proof_overlay_css(proof_guides: bool, safe_in: float = 0.25) -> str:
    """Build CSS for optional trim and safe-area proof guides.

    Parameters
    ----------
    proof_guides : bool
        Overlay trim and safe-area guides on proofs when enabled.
    safe_in : float
        Inset of the safe-area guide in inches.

    Returns
    -------
    str
        Guide positioning rules, or an empty string for production output.
    """
    if not proof_guides:
        return ""
    return f"""
  .proof-trim {{
    position: absolute; top: 0; left: 0; right: 0; bottom: 0;
    border: 0.75pt solid #EC4899; pointer-events: none; z-index: 9999;
  }}
  .proof-safe {{
    position: absolute; top: {safe_in}in; left: {safe_in}in; right: {safe_in}in; bottom: {safe_in}in;
    border: 0.75pt dashed #06B6D4; pointer-events: none; z-index: 9999;
  }}
"""


def _proof_overlay_html(proof_guides: bool) -> str:
    """Build HTML markup for optional trim and safe-area proof guides.

    Parameters
    ----------
    proof_guides : bool
        Overlay trim and safe-area guides on proofs when enabled.

    Returns
    -------
    str
        Trim and safe-area elements, or an empty string for production output.
    """
    return '<div class="proof-trim"></div><div class="proof-safe"></div>' if proof_guides else ""


def _artwork_data_uri(
    rel_path: str,
    base_dir: Path,
    max_px: int = 2400,
    quality: int = 88,
    crop_box: Sequence[float] | None = None,
) -> str:
    """Load, crop, resize, and encode artwork as a JPEG data URI.

    Parameters
    ----------
    rel_path : str
        Artwork filename or relative source path.
    base_dir : Path
        Directory used to locate the configured source artwork.
    max_px : int
        Maximum dimension of the requested JPEG in pixels.
    quality : int
        JPEG encoder quality setting.
    crop_box : Sequence[float] | None
        Optional left, top, right, and bottom fractions of image dimensions.

    Returns
    -------
    str
        Base64 JPEG URI for the first existing source or a generated fallback.
    """
    candidates = [base_dir / rel_path, Path(rel_path), Path("artwork") / Path(rel_path).name]
    for p in candidates:
        if p.exists():
            with Image.open(p) as source:
                converted = source.convert("RGB")
                if crop_box and len(crop_box) == 4:
                    w, h = converted.size
                    x0 = max(0, int(round(crop_box[0] * w)))
                    y0 = max(0, int(round(crop_box[1] * h)))
                    x1 = min(w, int(round(crop_box[2] * w)))
                    y1 = min(h, int(round(crop_box[3] * h)))
                    if x1 > x0 and y1 > y0:
                        converted = converted.crop((x0, y0, x1, y1))
                if max(converted.size) > max_px:
                    converted.thumbnail((max_px, max_px), Image.Resampling.LANCZOS)
                buf = BytesIO()
                converted.save(buf, format="JPEG", quality=quality, optimize=True)
                b64 = base64.b64encode(buf.getvalue()).decode("ascii")
                return f"data:image/jpeg;base64,{b64}"
    return _fallback_artwork_data_uri(rel_path, max_px=max_px, quality=quality)


def _fallback_artwork_data_uri(rel_path: str, max_px: int = 1875, quality: int = 88) -> str:
    """Create a GeoSweep HUD fallback image as a JPEG data URI.

    Parameters
    ----------
    rel_path : str
        Artwork filename or relative source path.
    max_px : int
        Maximum dimension of the requested JPEG in pixels.
    quality : int
        JPEG encoder quality setting.

    Returns
    -------
    str
        Base64 JPEG URI for the generated placeholder artwork.
    """
    from PIL import ImageDraw

    w = min(max_px, 1875)
    h = int(round(w * 2 / 3))
    key = Path(rel_path).name.lower()
    if "daylight" in key or "03_" in key:
        bg, grid_col, ring_col, accent, puck = "#F8FAFC", "#E2E8F0", "#94A3B8", "#0369A1", "#0369A1"
        bands = [
            (-0.08, 0.03, 0.08, 0.07, "#56B4E9"),
            (-0.07, 0.03, 0.055, 0.05, "#009E73"),
            (-0.065, 0.025, 0.035, 0.032, "#E69F00"),
            (-0.06, 0.02, 0.02, 0.018, "#D55E00"),
        ]
    elif "swiss" in key or "02_" in key:
        bg, grid_col, ring_col, accent, puck = "#0B1324", "#1E293B", "#38BDF8", "#38BDF8", "#0284C7"
        bands = [
            (-0.07, -0.03, 0.07, 0.065, "#0284C7"),
            (-0.065, -0.025, 0.045, 0.042, "#10B981"),
            (-0.06, -0.02, 0.025, 0.022, "#38BDF8"),
        ]
    elif "automotive" in key or "04_" in key:
        bg, grid_col, ring_col, accent, puck = "#090F1A", "#1E293B", "#1E40AF", "#10B981", "#0284C7"
        bands = [
            (-0.075, 0.02, 0.08, 0.07, "#10B981"),
            (-0.068, 0.018, 0.05, 0.045, "#38BDF8"),
            (-0.06, 0.015, 0.028, 0.025, "#F59E0B"),
        ]
    else:
        bg, grid_col, ring_col, accent, puck = "#090F1A", None, "#1E3A5F", "#38BDF8", "#0284C7"
        bands = [
            (-0.08, 0.03, 0.08, 0.075, "#16A34A"),
            (-0.075, 0.028, 0.056, 0.052, "#FACC15"),
            (-0.07, 0.025, 0.038, 0.035, "#F97316"),
            (-0.065, 0.022, 0.022, 0.02, "#EF4444"),
        ]

    im = Image.new("RGB", (w, h), bg)
    draw = ImageDraw.Draw(im)
    if grid_col:
        step = max(24, w // 24)
        for gx in range(0, w, step):
            draw.line((gx, 0, gx, h), fill=grid_col, width=2)
        for gy in range(0, h, step):
            draw.line((0, gy, w, gy), fill=grid_col, width=2)

    cx, cy = int(w * 0.68), int(h * 0.52)
    for frac in (0.11, 0.21, 0.32):
        r = int(min(w, h) * frac)
        draw.ellipse((cx - r, cy - r, cx + r, cy + r), outline=ring_col, width=max(2, w // 450))
    for dx, dy, rx, ry, col in bands:
        bx, by, brx, bry = cx + int(w * dx), cy + int(h * dy), int(w * rx), int(h * ry)
        draw.ellipse((bx - brx, by - bry, bx + brx, by + bry), fill=col)
    r_max = int(min(w, h) * 0.32)
    draw.line(
        (cx, cy, cx + int(r_max * 0.91), cy - int(r_max * 0.41)),
        fill=accent,
        width=max(3, w // 320),
    )
    pr = max(8, w // 110)
    draw.ellipse(
        (cx - pr, cy - pr, cx + pr, cy + pr), fill=puck, outline="#FFFFFF", width=max(2, w // 400)
    )

    buf = BytesIO()
    im.save(buf, format="JPEG", quality=quality, optimize=True)
    b64 = base64.b64encode(buf.getvalue()).decode("ascii")
    return f"data:image/jpeg;base64,{b64}"


def build_graphic_postcard_html(
    cfg: _Config, theme: _Theme, crop_marks: bool, base_dir: Path, proof_guides: bool = False
) -> str:
    """Build the artwork-based postcard HTML document.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.
    theme : _Theme
        Artwork, accent, and copy for the selected postcard variant.
    crop_marks : bool
        Include printer crop marks in the page style when enabled.
    base_dir : Path
        Directory used to locate the configured source artwork.
    proof_guides : bool
        Overlay trim and safe-area guides on proofs when enabled.

    Returns
    -------
    str
        Printable front artwork and reverse copy for the chosen theme.
    """
    b = cfg["brand"]
    p = cfg["postcard"]
    bleed = cfg["print_options"]["bleed_in"]
    marks_css = "marks: crop;" if crop_marks else ""
    img_uri = _artwork_data_uri(theme["artwork"], base_dir, max_px=2000, quality=88)
    qr_svg = make_qr_svg(p["qr_url"], size_px="0.76in")
    bullets_html = "".join(f"<li>{esc(x)}</li>" for x in p["back_bullets"])
    ret_html = "<br/>".join(esc(x) for x in p["return_address"])
    accent = theme.get("accent", "#38BDF8")

    return f"""<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"/><style>
  @page {{ size: 6in 4in; bleed: {bleed}in; margin: 0; {marks_css} }}
  {BASE_CSS} {_proof_overlay_css(proof_guides, 0.125)}
  .pc-art-front {{ width: 6in; height: 4in; position: relative; background: #090F1A; overflow: visible; }}
  .full-bleed-img {{ position: absolute; top: -{bleed}in; left: -{bleed}in; width: {6.0 + 2 * bleed:.3f}in; height: {4.0 + 2 * bleed:.3f}in; object-fit: cover; display: block; }}
  .pc-back {{ width: 6in; height: 4in; position: relative; overflow: hidden; background: #FFFFFF; color: #0F172A; padding: 0.22in 0.24in; }}
  .back-accent {{ position: absolute; top: 0; left: 0; right: 0; height: 0.055in; background: linear-gradient(90deg, {accent} 0%, #0284C7 55%, #10B981 100%); }}
  .back-table {{ width: 100%; height: 3.50in; border-collapse: collapse; margin-top: 0.04in; }}
  .back-table td {{ vertical-align: top; }}
  .back-left {{ width: 55%; padding-right: 0.14in; border-right: 0.75pt solid #CBD5E1; }}
  .back-right {{ width: 45%; padding-left: 0.15in; }}
  .back-kicker {{ font-size: 6.4pt; font-weight: 700; letter-spacing: 0.09em; text-transform: uppercase; color: #0369A1; margin-bottom: 3pt; }}
  .back-h2 {{ font-size: 10.4pt; line-height: 1.18; font-weight: 700; color: #0F172A; margin-bottom: 6pt; }}
  .back-list {{ list-style: none; }}
  .back-list li {{ font-size: 6.7pt; line-height: 1.34; color: #334155; padding-left: 8.5pt; position: relative; margin-bottom: 4.5pt; }}
  .back-list li::before {{ content: "▸"; position: absolute; left: 0; color: {accent}; font-weight: 700; }}
  .back-disclaimer {{ margin-top: 6pt; padding-top: 4pt; border-top: 0.5pt solid #E2E8F0; font-size: 5.5pt; line-height: 1.28; color: #64748B; }}
  .mail-top {{ display: flex; justify-content: space-between; align-items: flex-start; margin-bottom: 0.11in; }}
  .ret-addr {{ font-size: 6.3pt; line-height: 1.35; color: #475569; }}
  .stamp-box {{ width: 0.68in; height: 0.76in; border: 0.75pt dashed #94A3B8; border-radius: 3pt; display: flex; flex-direction: column; align-items: center; justify-content: center; text-align: center; font-size: 5.6pt; line-height: 1.35; color: #64748B; text-transform: uppercase; letter-spacing: 0.06em; }}
  .qr-card {{ display: flex; align-items: center; gap: 0.10in; background: #0F172A; color: #F8FAFC; border-radius: 6pt; padding: 0.09in; margin-bottom: 0.13in; border: 0.75pt solid #334155; }}
  .qr-plate {{ width: 0.84in; height: 0.84in; flex-shrink: 0; background: #FFFFFF; padding: 0.04in; border-radius: 4pt; }}
  .qr-copy {{ flex: 1; }}
  .qr-copy h4 {{ font-size: 7.8pt; font-weight: 700; color: #FFFFFF; margin-bottom: 2pt; }}
  .qr-copy p {{ font-size: 6.1pt; line-height: 1.3; color: #CBD5E1; }}
  .qr-url {{ font-size: 6.4pt; font-weight: 700; color: #38BDF8; margin-top: 3pt; }}
  .addr-line {{ border-bottom: 0.75pt solid #CBD5E1; height: 0.24in; }}
</style></head><body>
<div class="pc-art-front page-break"><img class="full-bleed-img" src="{img_uri}" alt="{esc(theme["title"])}" />{_proof_overlay_html(proof_guides)}</div>
<div class="pc-back page-break">
  <div class="back-accent"></div>
  <table class="back-table"><tr>
    <td class="back-left">
      <div class="back-kicker">{esc(theme["back_kicker"])}</div>
      <div class="back-h2">{esc(theme["back_heading"])}</div>
      <ul class="back-list">{bullets_html}</ul>
      <div class="back-disclaimer">Situational awareness tool only; not a substitute for official NOAA/NWS warnings or life-safety alerts. {esc(b["attribution"])}.</div>
    </td>
    <td class="back-right">
      <div class="mail-top"><div class="ret-addr">{ret_html}</div><div class="stamp-box"><div>Place</div><div>Stamp</div><div>Here</div></div></div>
      <div class="qr-card"><div class="qr-plate">{qr_svg}</div><div class="qr-copy"><h4>{esc(p["cta_title"])}</h4><p>{esc(p["cta_subtitle"])}</p><div class="qr-url mono">{esc(b["website_display"])}/beta.html</div></div></div>
      <div class="addr-line"></div><div class="addr-line"></div><div class="addr-line"></div>
    </td>
  </tr></table>{_proof_overlay_html(proof_guides)}
</div></body></html>"""


def build_graphic_contact_cards_html(
    cfg: _Config, crop_marks: bool, base_dir: Path, proof_guides: bool = False
) -> str:
    """Build artwork-based front and back contact card pages.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.
    crop_marks : bool
        Include printer crop marks in the page style when enabled.
    base_dir : Path
        Directory used to locate the configured source artwork.
    proof_guides : bool
        Overlay trim and safe-area guides on proofs when enabled.

    Returns
    -------
    str
        Contact card pages for the configured graphic themes.
    """
    b = cfg["brand"]
    c = cfg["contact_card"]
    bleed = cfg["print_options"]["bleed_in"]
    marks_css = "marks: crop;" if crop_marks else ""
    qr_svg = make_qr_svg(c["qr_url"], size_px="0.80in")
    pages: list[str] = []
    for idx, theme in enumerate(cfg.get("graphic_themes", [])):
        img_uri = _artwork_data_uri(
            theme["artwork"], base_dir, max_px=1300, quality=88, crop_box=theme.get("clean_crop")
        )
        emb = supercell_emblem_svg(size_px=30, uid=f"gcc_{idx}")
        is_light = theme.get("mode") == "light"
        panel_bg = "rgba(255, 255, 255, 0.94)" if is_light else "rgba(9, 15, 26, 0.91)"
        panel_border = "rgba(3, 105, 161, 0.55)" if is_light else "rgba(56, 189, 248, 0.52)"
        txt_main = "#0F172A" if is_light else "#FFFFFF"
        txt_sub = "#334155" if is_light else "#E2E8F0"
        lbl_col = "#0369A1" if is_light else "#38BDF8"
        pills = "".join(f"<span>{esc(pl)}</span>" for pl in theme.get("card_pills", []))
        pages.append(f"""<div class="gcard page-break">
  <img class="gcard-bg" src="{img_uri}" alt="" />
  <div class="gcard-panel" style="background:{panel_bg};border-color:{panel_border};color:{txt_main};">
    <div class="gp-head">{emb}<div><div class="gp-brand" style="color:{txt_main};">{esc(b["name"])}</div><div class="gp-app mono" style="color:{lbl_col};">{esc(b["app_id"])} &bull; {esc(b["version"])}</div></div></div>
    <div class="gp-name" style="color:{txt_main};">{esc(c["name"])}</div>
    <div class="gp-role" style="color:{txt_sub};">{esc(c["title"])}</div>
    <div class="gp-foot mono" style="color:{txt_sub};border-color:{panel_border};">
      <div><span style="color:{lbl_col};font-weight:700;">E </span>{esc(c["email"])}</div>
      <div><span style="color:{lbl_col};font-weight:700;">W </span>{esc(c["website"])} &bull; {esc(c["location"])}</div>
    </div>
  </div>{_proof_overlay_html(proof_guides)}
</div>""")
        pages.append(f"""<div class="gcard page-break">
  <img class="gcard-bg" src="{img_uri}" alt="" />
  <div class="gback-scrim"></div>
  <div class="gback-layout">
    <div class="gback-left">
      <div class="gb-title">{esc(theme["title"])}</div>
      <div class="gb-sub">{esc(b["short_tagline"])}</div>
      <div class="gb-pills">{pills}</div>
      <div class="gb-url mono">{esc(c["website"])}</div>
    </div>
    <div class="gback-qr"><div class="qr-plate-xs">{qr_svg}</div><div class="qr-cap-xs mono">{esc(c["qr_label"])}</div></div>
  </div>{_proof_overlay_html(proof_guides)}
</div>""")
    return f"""<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"/><style>
  @page {{ size: 3.5in 2.0in; bleed: {bleed}in; margin: 0; {marks_css} }}
  {BASE_CSS} {_proof_overlay_css(proof_guides, 0.125)}
  .gcard {{ width: 3.5in; height: 2.0in; position: relative; overflow: visible; background: #090F1A; }}
  .gcard-bg {{ position: absolute; top: -{bleed}in; left: -{bleed}in; width: {3.5 + 2 * bleed:.3f}in; height: {2.0 + 2 * bleed:.3f}in; object-fit: cover; display: block; }}
  .gcard-panel {{ position: absolute; top: 0.14in; left: 0.16in; bottom: 0.14in; width: 2.52in; border: 0.85pt solid; border-radius: 8pt; padding: 0.13in 0.15in; }}
  .gp-head {{ display: flex; align-items: center; gap: 0.08in; margin-bottom: 0.08in; }}
  .gp-brand {{ font-size: 11.5pt; font-weight: 700; letter-spacing: -0.02em; }}
  .gp-app {{ font-size: 5.8pt; font-weight: 700; }}
  .gp-name {{ font-size: 10.6pt; font-weight: 700; margin-top: 2pt; }}
  .gp-role {{ font-size: 7.0pt; margin-top: 1pt; }}
  .gp-foot {{ position: absolute; left: 0.15in; right: 0.15in; bottom: 0.11in; border-top: 0.5pt solid; padding-top: 4pt; font-size: 6.1pt; line-height: 1.45; }}
  .gback-scrim {{ position: absolute; top: -{bleed}in; left: -{bleed}in; width: {3.5 + 2 * bleed:.3f}in; height: {2.0 + 2 * bleed:.3f}in; background: linear-gradient(90deg, rgba(9, 15, 26, 0.93) 0%, rgba(9, 15, 26, 0.86) 62%, rgba(9, 15, 26, 0.92) 100%); }}
  .gback-layout {{ position: relative; width: 3.5in; height: 2.0in; padding: 0.18in 0.18in 0.16in 0.20in; display: flex; align-items: center; justify-content: space-between; gap: 0.14in; }}
  .gback-left {{ flex: 1; height: 100%; display: flex; flex-direction: column; justify-content: space-between; color: #FFFFFF; }}
  .gb-title {{ font-size: 10.0pt; font-weight: 700; color: #FFFFFF; margin-bottom: 3pt; }}
  .gb-sub {{ font-size: 7.0pt; line-height: 1.35; color: #E2E8F0; margin-bottom: 6pt; }}
  .gb-pills {{ display: flex; flex-wrap: wrap; gap: 3pt; }}
  .gb-pills span {{ font-size: 5.6pt; font-weight: 700; color: #7DD3FC; background: rgba(15, 23, 42, 0.95); border: 0.6pt solid rgba(56, 189, 248, 0.55); padding: 1.5pt 5.5pt; border-radius: 99px; }}
  .gb-url {{ font-size: 7.2pt; font-weight: 700; color: #34D399; }}
  .gback-qr {{ width: 1.06in; flex-shrink: 0; display: flex; flex-direction: column; align-items: center; justify-content: center; text-align: center; }}
  .qr-plate-xs {{ width: 0.88in; height: 0.88in; background: #FFFFFF; padding: 0.04in; border-radius: 5pt; }}
  .qr-cap-xs {{ font-size: 5.3pt; color: #F1F5F9; margin-top: 5pt; white-space: nowrap; }}
</style></head><body>{"".join(pages)}</body></html>"""


def build_graphic_slick_sheet_html(
    cfg: _Config, crop_marks: bool, base_dir: Path, proof_guides: bool = False
) -> str:
    """Build the artwork-based two-page product slick sheet.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.
    crop_marks : bool
        Include printer crop marks in the page style when enabled.
    base_dir : Path
        Directory used to locate the configured source artwork.
    proof_guides : bool
        Overlay trim and safe-area guides on proofs when enabled.

    Returns
    -------
    str
        Two-page HTML layout with artwork, product details, and technical copy.
    """
    b = cfg["brand"]
    s = cfg["slick_sheet"]
    bleed = cfg["print_options"]["bleed_in"]
    marks_css = "marks: crop;" if crop_marks else ""
    themes = cfg.get("graphic_themes", [])
    art_hero = (
        _artwork_data_uri(
            themes[0]["artwork"],
            base_dir,
            max_px=1900,
            quality=88,
            crop_box=themes[0].get("clean_crop"),
        )
        if len(themes) > 0
        else ""
    )
    art_swiss = (
        _artwork_data_uri(
            themes[1]["artwork"],
            base_dir,
            max_px=1600,
            quality=86,
            crop_box=themes[1].get("clean_crop"),
        )
        if len(themes) > 1
        else ""
    )
    art_day = (
        _artwork_data_uri(
            themes[2]["artwork"],
            base_dir,
            max_px=1200,
            quality=85,
            crop_box=themes[2].get("clean_crop"),
        )
        if len(themes) > 2
        else ""
    )
    art_auto = (
        _artwork_data_uri(
            themes[3]["artwork"],
            base_dir,
            max_px=1600,
            quality=86,
            crop_box=themes[3].get("clean_crop"),
        )
        if len(themes) > 3
        else ""
    )
    emb_lg = supercell_emblem_svg(size_px=44, uid="gss_h")
    emb_sm = supercell_emblem_svg(size_px=28, uid="gss_p2")
    qr_svg = make_qr_svg(s["qr_url"], size_px="0.94in")
    metrics_html = "".join(
        f'<div class="gm-card"><div class="gm-val mono">{esc(m["value"])}</div><div class="gm-lbl">{esc(m["label"])}</div></div>'
        for m in s["metrics"]
    )
    surfaces_html = "".join(
        f'<div class="gb-card"><div class="gb-badge mono">{esc(sf["badge"])}</div><h3>{esc(sf["name"])}</h3><p>{esc(sf["desc"])}</p></div>'
        for sf in s["surfaces"]
    )
    specs_rows = "".join(
        f'<tr><td class="gs-k">{esc(k)}</td><td class="gs-v">{esc(v)}</td></tr>'
        for k, v in s["specs_table"]
    )
    return f"""<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"/><style>
  @page {{ size: 8.5in 11in; bleed: {bleed}in; margin: 0; {marks_css} }}
  {BASE_CSS} {_proof_overlay_css(proof_guides, 0.25)}
  .gpage {{ width: 8.5in; height: 11in; position: relative; overflow: hidden; background: #090F1A; color: #F8FAFC; }}
  .ghero {{ position: relative; height: 3.35in; overflow: hidden; border-bottom: 2.5pt solid #38BDF8; }}
  .ghero-img {{ position: absolute; top: 0; left: 0; width: 100%; height: 100%; object-fit: cover; object-position: right center; }}
  .ghero-scrim {{ position: absolute; top: 0; left: 0; width: 100%; height: 100%; background: linear-gradient(90deg, #090F1A 0%, rgba(9, 15, 26, 0.96) 44%, rgba(9, 15, 26, 0.62) 68%, rgba(9, 15, 26, 0.16) 100%); }}
  .ghero-inner {{ position: relative; padding: 0.40in 0.52in; width: 5.55in; }}
  .ghero-brand {{ display: flex; align-items: center; gap: 0.12in; margin-bottom: 0.14in; }}
  .ghero-name {{ font-size: 20pt; font-weight: 700; color: #FFFFFF; }}
  .ghero-eye {{ font-size: 7.2pt; font-weight: 700; letter-spacing: 0.11em; color: #38BDF8; }}
  .ghero-h1 {{ font-size: 21pt; line-height: 1.12; font-weight: 700; color: #FFFFFF; margin-bottom: 0.10in; }}
  .ghero-lead {{ font-size: 9.0pt; line-height: 1.44; color: #E2E8F0; }}
  .gbody {{ padding: 0.24in 0.52in; display: flex; flex-direction: column; gap: 0.18in; }}
  .gm-row {{ display: flex; gap: 0.12in; }}
  .gm-card {{ flex: 1; background: #0F172A; border: 1pt solid #334155; border-top: 2.5pt solid #38BDF8; border-radius: 8pt; padding: 0.10in; text-align: center; }}
  .gm-val {{ font-size: 13.5pt; font-weight: 700; color: #38BDF8; }}
  .gm-lbl {{ font-size: 7.4pt; color: #CBD5E1; margin-top: 2pt; font-weight: 600; }}
  .gsec {{ font-size: 8.0pt; font-weight: 700; letter-spacing: 0.10em; text-transform: uppercase; color: #38BDF8; margin-bottom: 0.08in; }}
  .gb-3 {{ display: flex; gap: 0.12in; }}
  .gb-card {{ flex: 1; background: #0F172A; border: 1pt solid #334155; border-radius: 9pt; padding: 0.13in; }}
  .gb-badge {{ display: inline-block; font-size: 6.5pt; font-weight: 700; color: #38BDF8; background: rgba(56, 189, 248, 0.15); border: 0.6pt solid rgba(56, 189, 248, 0.4); padding: 2pt 6pt; border-radius: 99px; margin-bottom: 5pt; }}
  .gb-card h3 {{ font-size: 10.2pt; font-weight: 700; color: #FFFFFF; margin-bottom: 4pt; }}
  .gb-card p {{ font-size: 7.8pt; line-height: 1.38; color: #CBD5E1; }}
  .art-strip {{ display: flex; gap: 0.12in; }}
  .art-tile {{ flex: 1; background: #0F172A; border: 1pt solid #334155; border-radius: 8pt; overflow: hidden; }}
  .art-tile img {{ width: 100%; height: 1.18in; object-fit: cover; object-position: center center; display: block; }}
  .art-cap {{ padding: 6pt 8pt; }}
  .art-cap strong {{ display: block; font-size: 8.2pt; color: #FFFFFF; }}
  .art-cap span {{ font-size: 7.0pt; color: #94A3B8; }}
  .gtrust {{ background: linear-gradient(90deg, #0F172A 0%, #162A4A 100%); border: 1pt solid #38BDF8; border-radius: 8pt; padding: 0.11in 0.16in; display: flex; justify-content: space-between; align-items: center; font-size: 8.2pt; font-weight: 600; }}
  .gdot {{ display: inline-block; width: 7.5pt; height: 7.5pt; border-radius: 50%; background: #10B981; margin-right: 6pt; }}
  .gfoot {{ position: absolute; left: 0.52in; right: 0.52in; bottom: 0.20in; border-top: 0.75pt solid #1E293B; padding-top: 7pt; display: flex; justify-content: space-between; font-size: 7.2pt; color: #94A3B8; }}
  .gp2-hero {{ position: relative; height: 1.25in; overflow: hidden; border-bottom: 2.5pt solid #10B981; }}
  .gp2-img {{ position: absolute; top: 0; left: 0; width: 100%; height: 100%; object-fit: cover; object-position: right center; }}
  .gp2-scrim {{ position: absolute; top: 0; left: 0; width: 100%; height: 100%; background: linear-gradient(90deg, #090F1A 0%, rgba(9, 15, 26, 0.97) 56%, rgba(9, 15, 26, 0.65) 82%, rgba(9, 15, 26, 0.42) 100%); }}
  .gp2-inner {{ position: relative; padding: 0.28in 0.52in; height: 100%; display: flex; justify-content: space-between; align-items: center; }}
  .gp2-title {{ font-size: 13.5pt; font-weight: 700; color: #FFFFFF; }}
  .gp2-sub {{ font-size: 7.8pt; color: #E2E8F0; margin-top: 2pt; }}
  .gp2-ver {{ font-size: 8.5pt; color: #38BDF8; font-weight: 700; background: rgba(9, 15, 26, 0.88); border: 0.75pt solid rgba(56, 189, 248, 0.55); padding: 3pt 9pt; border-radius: 99px; }}
  .gs-tbl {{ width: 100%; border-collapse: collapse; font-size: 8.0pt; background: #0F172A; border: 1pt solid #334155; }}
  .gs-tbl tr:nth-child(odd) {{ background: #131F35; }}
  .gs-tbl td {{ padding: 6.2pt 9pt; border-bottom: 0.6pt solid #1E293B; vertical-align: top; }}
  .gs-k {{ width: 25%; font-weight: 700; color: #38BDF8; }}
  .gs-v {{ color: #E2E8F0; line-height: 1.36; }}
  .g2col {{ display: flex; gap: 0.14in; }}
  .ghalf {{ flex: 1; }}
  .gcode {{ background: #0F172A; color: #E2E8F0; border: 1pt solid #334155; border-top: 2pt solid #38BDF8; border-radius: 7pt; padding: 0.12in 0.14in; font-size: 7.2pt; line-height: 1.48; }}
  .gcmp {{ width: 100%; border-collapse: collapse; font-size: 7.6pt; background: #0F172A; border: 1pt solid #334155; }}
  .gcmp th {{ background: #1E293B; color: #38BDF8; text-align: left; padding: 5.5pt 8pt; }}
  .gcmp td {{ padding: 5.2pt 8pt; border-bottom: 0.6pt solid #1E293B; color: #CBD5E1; }}
  .gok {{ color: #10B981; font-weight: 700; }}
  .gcta {{ position: relative; height: 1.54in; border-radius: 9pt; overflow: hidden; border: 1pt solid #38BDF8; }}
  .gcta-img {{ position: absolute; top: 0; left: 0; width: 100%; height: 100%; object-fit: cover; object-position: center 72%; }}
  .gcta-scrim {{ position: absolute; top: 0; left: 0; width: 100%; height: 100%; background: linear-gradient(90deg, rgba(9, 15, 26, 0.96) 0%, rgba(9, 15, 26, 0.92) 62%, rgba(9, 15, 26, 0.72) 100%); }}
  .gcta-inner {{ position: relative; padding: 0.18in 0.22in; height: 100%; display: flex; justify-content: space-between; align-items: center; gap: 0.22in; }}
  .gcta-copy {{ flex: 1; }}
  .gcta-copy h3 {{ font-size: 12pt; color: #FFFFFF; margin-bottom: 4pt; }}
  .gcta-copy p {{ font-size: 8.0pt; color: #E2E8F0; line-height: 1.42; }}
  .gcta-meta {{ margin-top: 7pt; font-size: 7.8pt; color: #7DD3FC; font-weight: 700; }}
  .gqr {{ width: 1.04in; height: 1.04in; flex-shrink: 0; background: #FFFFFF; padding: 0.05in; border-radius: 6pt; }}
</style></head><body>
<div class="gpage page-break">
  <div class="ghero"><img class="ghero-img" src="{art_hero}" alt="" /><div class="ghero-scrim"></div>
    <div class="ghero-inner">
      <div class="ghero-brand">{emb_lg}<div><div class="ghero-name">{esc(b["name"])}</div><div class="ghero-eye mono">{esc(s["eyebrow"])}</div></div></div>
      <div class="ghero-h1">{esc(s["headline"])}</div>
      <div class="ghero-lead">{esc(s["lead"])}</div>
    </div>
  </div>
  <div class="gbody">
    <div class="gm-row">{metrics_html}</div>
    <div><div class="gsec">Three Unified Surfaces</div><div class="gb-3">{surfaces_html}</div></div>
    <div><div class="gsec">Visual Modes &amp; Geospatial Capabilities</div>
      <div class="art-strip">
        <div class="art-tile"><img src="{art_swiss}" alt="" /><div class="art-cap"><strong>Open OGC Standards</strong><span>OGC API - Tiles &amp; EDR telemetry</span></div></div>
        <div class="art-tile"><img src="{art_day}" alt="" /><div class="art-cap"><strong>Daylight &amp; Colorblind CUD</strong><span>Okabe-Ito palette &amp; offline maps</span></div></div>
        <div class="art-tile"><img src="{art_auto}" alt="" /><div class="art-cap"><strong>Android Auto Horizon HUD</strong><span>Passive WEATHER coexistence</span></div></div>
      </div>
    </div>
    <div class="gtrust"><span><span class="gdot"></span>Zero Ad SDKs &bull; Zero Analytics &bull; On-Device GPS &bull; Android Keystore AES-GCM</span><span class="mono" style="color:#38BDF8;">{esc(b["website_display"])}</span></div>
  </div>
  <div class="gfoot"><span><strong>{esc(b["name"])}</strong> {esc(b["version"])} ({esc(b["app_id"])}) &bull; {esc(b["license"])}</span><span class="mono">{esc(b["support_email"])} &bull; Page 1 of 2</span></div>{_proof_overlay_html(proof_guides)}
</div>
<div class="gpage page-break">
  <div class="gp2-hero"><img class="gp2-img" src="{art_swiss}" alt="" /><div class="gp2-scrim"></div>
    <div class="gp2-inner">
      <div style="display:flex;align-items:center;gap:0.12in;">{emb_sm}<div><div class="gp2-title">{esc(b["name"])} Technical &amp; Operator Specifications</div><div class="gp2-sub">Open Standards Architecture, Starter Feeds, &amp; Privacy Guarantees</div></div></div>
      <div class="gp2-ver mono">{esc(b["version"])}</div>
    </div>
  </div>
  <div class="gbody">
    <div><div class="gsec">Architecture &amp; Capabilities Summary</div><table class="gs-tbl">{specs_rows}</table></div>
    <div class="g2col">
      <div class="ghalf"><div class="gsec">Open OGC Endpoint Patterns</div><div class="gcode mono"><div style="color:#38BDF8;font-weight:700;font-size:6.8pt;margin-bottom:3pt;">OGC API - TILES (WEBMERCATORQUAD)</div>GET /collections/{{id}}/tiles/WebMercatorQuad/{{z}}/{{y}}/{{x}}<br/><br/><div style="color:#38BDF8;font-weight:700;font-size:6.8pt;margin-bottom:3pt;">OGC API - EDR POINT IDENTIFY (CRS84)</div>GET /collections/{{id}}/position?coords=POINT(lon%20lat)&amp;f=json<br/><br/><div style="color:#38BDF8;font-weight:700;font-size:6.8pt;margin-bottom:3pt;">SIGNED CATALOG &amp; PORTABLE CONFIG</div>Ed25519 signature verification + sanitized QR / JSON import</div></div>
      <div class="ghalf"><div class="gsec">How GeoSweep Compares</div><table class="gcmp"><thead><tr><th>Capability</th><th>GeoSweep</th><th>Consumer Apps</th></tr></thead><tbody><tr><td>Ad &amp; Tracker SDKs</td><td class="gok">Zero (0)</td><td>Multiple</td></tr><tr><td>Custom OGC / Self-Hosted</td><td class="gok">Native</td><td>Locked-in</td></tr><tr><td>Android Auto Coexistence</td><td class="gok">Passive WEATHER</td><td>Limited / None</td></tr><tr><td>Offline Vector Basemaps</td><td class="gok">Persistent</td><td>Cache-only</td></tr><tr><td>Colorblind CUD Palette</td><td class="gok">Built-in</td><td>Rare</td></tr></tbody></table></div>
    </div>
    <div class="gcta"><img class="gcta-img" src="{art_auto}" alt="" /><div class="gcta-scrim"></div>
      <div class="gcta-inner">
        <div class="gcta-copy"><h3>Evaluate GeoSweep Today</h3><p>Explore operator documentation, live OGC starter feed directories, self-hosting recipes for <span class="mono">pygeoapi</span> over Tailscale, and signed GitHub Releases APK downloads.</p><div class="gcta-meta mono">Web: {esc(b["website_display"])} &nbsp;&bull;&nbsp; Email: {esc(b["support_email"])} &nbsp;&bull;&nbsp; Code: {esc(b["github_url"].replace("https://", ""))}</div></div>
        <div class="gqr">{qr_svg}</div>
      </div>
    </div>
  </div>
  <div class="gfoot"><span>Situational awareness only; not for life-safety or aviation navigation. &copy; 2026 GeoSweep</span><span class="mono">{esc(b["website_display"])} &bull; Page 2 of 2</span></div>{_proof_overlay_html(proof_guides)}
</div></body></html>"""


def build_conference_poster_html(
    cfg: _Config,
    crop_marks: bool,
    base_dir: Path,
    units: str = "imperial",
    proof_guides: bool = False,
) -> str:
    """Build the Night HUD conference poster HTML document.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.
    crop_marks : bool
        Include printer crop marks in the page style when enabled.
    base_dir : Path
        Directory used to locate the configured source artwork.
    units : str
        Range label system, either imperial or metric.
    proof_guides : bool
        Overlay trim and safe-area guides on proofs when enabled.

    Returns
    -------
    str
        Night poster layout with embedded imagery and QR destination.
    """
    b = cfg["brand"]
    s = cfg["slick_sheet"]
    c = cfg["contact_card"]
    cp = cfg["conference_poster"]
    w_in = float(cp.get("width_in", 18.0))
    h_in = float(cp.get("height_in", 24.0))
    bleed = float(cp.get("bleed_in", cfg["print_options"]["bleed_in"]))
    marks_css = "marks: crop;" if crop_marks else ""

    themes = cfg.get("graphic_themes", [])
    art_hero = (
        _artwork_data_uri(
            themes[0]["artwork"],
            base_dir,
            max_px=3000,
            quality=88,
            crop_box=themes[0].get("clean_crop"),
        )
        if len(themes) > 0
        else ""
    )
    art_swiss = (
        _artwork_data_uri(
            themes[1]["artwork"],
            base_dir,
            max_px=1800,
            quality=86,
            crop_box=themes[1].get("clean_crop"),
        )
        if len(themes) > 1
        else ""
    )
    art_day = (
        _artwork_data_uri(
            themes[2]["artwork"],
            base_dir,
            max_px=1600,
            quality=86,
            crop_box=themes[2].get("clean_crop"),
        )
        if len(themes) > 2
        else ""
    )
    art_auto = (
        _artwork_data_uri(
            themes[3]["artwork"],
            base_dir,
            max_px=2200,
            quality=88,
            crop_box=themes[3].get("clean_crop"),
        )
        if len(themes) > 3
        else ""
    )

    emb_xl = supercell_emblem_svg(size_px=96, uid="cp_emb")
    hud_xl = radar_hud_v2_svg(width=550, height=506, uid="cp_hud", units=units)
    qr_xl = make_qr_svg(cp["qr_url"], size_px="2.52in")

    metrics_cells = "".join(
        f'<td class="pm-td"><div class="pm-card"><div class="pm-val mono">{esc(_apply_units(m["value"], units))}</div><div class="pm-lbl">{esc(m["label"])}</div></div></td>'
        for m in s["metrics"]
    )
    surfaces_cells = "".join(
        f'<td class="ps-td"><div class="ps-card"><div class="ps-badge mono">{esc(sf["badge"])}</div><h3>{esc(sf["name"])}</h3><p>{esc(_apply_units(sf["desc"], units))}</p></div></td>'
        for sf in s["surfaces"]
    )

    return f"""<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"/><style>
  @page {{ size: {w_in:.2f}in {h_in:.2f}in; bleed: {bleed}in; margin: 0; {marks_css} }}
  {BASE_CSS} {_proof_overlay_css(proof_guides, 0.5)}
  .poster {{ width: {w_in:.2f}in; height: {h_in:.2f}in; position: relative; overflow: visible; background: #090F1A; color: #F8FAFC; }}
  .poster-bleed-bg {{ position: absolute; top: -{bleed}in; left: -{bleed}in; width: {w_in + 2 * bleed:.3f}in; height: {h_in + 2 * bleed:.3f}in; background: #090F1A; }}
  .top-bar {{ position: absolute; top: -{bleed}in; left: -{bleed}in; width: {w_in + 2 * bleed:.3f}in; height: {0.16 + bleed:.3f}in; background: linear-gradient(90deg, #0284C7 0%, #38BDF8 50%, #10B981 100%); }}
  .p-hero {{ position: relative; width: 100%; height: 7.45in; overflow: hidden; border-bottom: 4pt solid #38BDF8; }}
  .p-hero-img {{ position: absolute; top: 0; left: 0; width: 100%; height: 100%; object-fit: cover; object-position: right center; }}
  .p-hero-scrim {{ position: absolute; top: 0; left: 0; width: 100%; height: 100%; background: linear-gradient(90deg, #090F1A 0%, rgba(9, 15, 26, 0.96) 48%, rgba(9, 15, 26, 0.72) 74%, rgba(9, 15, 26, 0.48) 100%); }}
  .p-hero-tbl {{ position: relative; width: 100%; height: 7.45in; border-collapse: collapse; table-layout: fixed; }}
  .p-hero-tbl td {{ vertical-align: middle; }}
  .p-hero-left {{ width: 59%; padding: 0.55in 0.35in 0.45in 0.85in; }}
  .p-hero-right {{ width: 41%; padding: 0.55in 0.85in 0.45in 0.15in; text-align: right; }}
  .p-brand-tbl {{ border-collapse: collapse; margin-bottom: 0.30in; }}
  .p-brand-tbl td {{ vertical-align: middle; }}
  .p-brand-name {{ font-size: 44pt; font-weight: 700; letter-spacing: -0.025em; color: #FFFFFF; line-height: 1.05; }}
  .p-ver {{ display: inline-block; margin-left: 12pt; vertical-align: middle; font-size: 15pt; font-weight: 700; color: #38BDF8; background: rgba(56, 189, 248, 0.16); border: 1.5pt solid rgba(56, 189, 248, 0.55); padding: 3pt 12pt; border-radius: 99px; }}
  .p-eyebrow {{ font-size: 14.5pt; font-weight: 700; letter-spacing: 0.11em; color: #38BDF8; margin-top: 6pt; }}
  .p-h1 {{ font-size: 48pt; line-height: 1.08; font-weight: 700; letter-spacing: -0.025em; color: #FFFFFF; margin-bottom: 0.24in; }}
  .p-lead {{ font-size: 17.5pt; line-height: 1.44; color: #E2E8F0; }}
  .p-body {{ position: relative; padding: 0.46in 0.85in 0.30in 0.85in; }}
  .p-sec {{ font-size: 15pt; font-weight: 700; letter-spacing: 0.12em; text-transform: uppercase; color: #38BDF8; margin-bottom: 0.16in; }}
  .pm-tbl {{ border-collapse: separate; border-spacing: 0.22in 0; margin: 0 -0.22in 0.38in -0.22in; width: 16.74in; table-layout: fixed; }}
  .pm-td {{ vertical-align: top; }}
  .pm-card {{ background: #0F172A; border: 1.5pt solid #334155; border-top: 4.5pt solid #38BDF8; border-radius: 14pt; padding: 0.24in 0.18in; text-align: center; }}
  .pm-val {{ font-size: 29pt; font-weight: 700; color: #38BDF8; line-height: 1.1; }}
  .pm-lbl {{ font-size: 14pt; color: #CBD5E1; margin-top: 6pt; font-weight: 600; }}
  .ps-tbl {{ border-collapse: separate; border-spacing: 0.22in 0; margin: 0 -0.22in 0.38in -0.22in; width: 16.74in; table-layout: fixed; }}
  .ps-td {{ vertical-align: top; }}
  .ps-card {{ height: 3.65in; background: linear-gradient(160deg, #0F172A 0%, #16233A 100%); border: 1.5pt solid #334155; border-radius: 16pt; padding: 0.28in 0.26in; }}
  .ps-badge {{ display: inline-block; font-size: 12pt; font-weight: 700; color: #38BDF8; background: rgba(56, 189, 248, 0.15); border: 1pt solid rgba(56, 189, 248, 0.45); padding: 4pt 12pt; border-radius: 99px; margin-bottom: 11pt; }}
  .ps-card h3 {{ font-size: 20.5pt; font-weight: 700; color: #FFFFFF; margin-bottom: 9pt; }}
  .ps-card p {{ font-size: 14.5pt; line-height: 1.42; color: #CBD5E1; }}
  .p-mid-tbl {{ width: 100%; border-collapse: collapse; table-layout: fixed; margin-bottom: 0.40in; }}
  .p-mid-tbl td {{ vertical-align: top; }}
  .p-mid-left {{ width: 57%; padding-right: 0.26in; }}
  .p-mid-right {{ width: 43%; }}
  .p-tiles-tbl {{ border-collapse: separate; border-spacing: 0.16in 0; margin: 0 -0.16in; width: calc(100% + 0.32in); table-layout: fixed; }}
  .p-tile {{ background: #0F172A; border: 1.5pt solid #334155; border-radius: 14pt; overflow: hidden; }}
  .p-tile img {{ width: 100%; height: 2.35in; object-fit: cover; object-position: center center; display: block; }}
  .p-tile-cap {{ padding: 12pt 12pt 14pt 12pt; height: 1.25in; }}
  .p-tile-cap strong {{ display: block; font-size: 14.5pt; color: #FFFFFF; margin-bottom: 4pt; }}
  .p-tile-cap span {{ font-size: 12.2pt; color: #94A3B8; line-height: 1.32; }}
  .p-code {{ height: 3.63in; background: #0F172A; border: 1.5pt solid #334155; border-top: 4pt solid #10B981; border-radius: 14pt; padding: 0.24in 0.26in; }}
  .p-code-lbl {{ font-size: 11.8pt; font-weight: 700; color: #38BDF8; letter-spacing: 0.08em; margin-bottom: 4pt; }}
  .p-code-line {{ font-size: 12.0pt; color: #E2E8F0; line-height: 1.42; margin-bottom: 12pt; word-wrap: break-word; }}
  .p-privacy-pills {{ margin-top: 12pt; padding-top: 10pt; border-top: 1pt solid #1E293B; }}
  .p-privacy-pills span {{ display: inline-block; margin: 0 6pt 6pt 0; font-size: 11.5pt; font-weight: 700; color: #34D399; background: rgba(16, 185, 129, 0.14); border: 1pt solid rgba(16, 185, 129, 0.45); padding: 4pt 10pt; border-radius: 99px; }}
  .p-cta {{ position: relative; width: 100%; height: 3.85in; border-radius: 18pt; overflow: hidden; border: 2pt solid #38BDF8; }}
  .p-cta-img {{ position: absolute; top: 0; left: 0; width: 100%; height: 100%; object-fit: cover; object-position: center 70%; }}
  .p-cta-scrim {{ position: absolute; top: 0; left: 0; width: 100%; height: 100%; background: linear-gradient(90deg, rgba(9, 15, 26, 0.96) 0%, rgba(9, 15, 26, 0.92) 64%, rgba(9, 15, 26, 0.80) 100%); }}
  .p-cta-tbl {{ position: relative; width: 100%; height: 3.85in; border-collapse: collapse; table-layout: fixed; }}
  .p-cta-tbl td {{ vertical-align: middle; }}
  .p-cta-left {{ width: 76%; padding: 0.30in 0.35in 0.30in 0.48in; }}
  .p-cta-right {{ width: 24%; padding: 0.24in 0.44in 0.24in 0.10in; text-align: center; }}
  .p-cta-kicker {{ font-size: 13pt; font-weight: 700; color: #10B981; letter-spacing: 0.12em; text-transform: uppercase; margin-bottom: 8pt; }}
  .p-cta-left h2 {{ font-size: 31pt; font-weight: 700; color: #FFFFFF; margin-bottom: 10pt; line-height: 1.1; }}
  .p-cta-left p {{ font-size: 16pt; line-height: 1.42; color: #E2E8F0; margin-bottom: 14pt; }}
  .p-cta-meta {{ font-size: 15pt; font-weight: 700; color: #7DD3FC; }}
  .p-qr-plate {{ width: 2.76in; height: 2.76in; margin: 0 auto; background: #FFFFFF; padding: 0.12in; border-radius: 14pt; }}
  .p-qr-cap {{ font-size: 12pt; font-weight: 700; color: #F1F5F9; margin-top: 8pt; white-space: nowrap; }}
  .p-foot {{ position: absolute; left: 0.85in; right: 0.85in; bottom: 0.38in; border-top: 1.2pt solid #1E293B; padding-top: 11pt; display: flex; justify-content: space-between; align-items: center; font-size: 12pt; color: #94A3B8; }}
</style></head><body>
<div class="poster">
  <div class="poster-bleed-bg"></div><div class="top-bar"></div>
  <div class="p-hero"><img class="p-hero-img" src="{art_hero}" alt="" /><div class="p-hero-scrim"></div>
    <table class="p-hero-tbl"><tr>
      <td class="p-hero-left">
        <table class="p-brand-tbl"><tr><td style="padding-right:0.24in;">{emb_xl}</td><td><div><span class="p-brand-name">{esc(b["name"])}</span><span class="p-ver mono">{esc(b["version"])}</span></div><div class="p-eyebrow mono">{esc(cp["eyebrow"])}</div></td></tr></table>
        <div class="p-h1">{esc(cp["headline"])}</div>
        <div class="p-lead">{esc(_apply_units(cp["lead"], units))}</div>
      </td>
      <td class="p-hero-right">{hud_xl}</td>
    </tr></table>
  </div>
  <div class="p-body">
    <table class="pm-tbl"><tr>{metrics_cells}</tr></table>
    <div class="p-sec">Three Unified Operational Surfaces</div>
    <table class="ps-tbl"><tr>{surfaces_cells}</tr></table>
    <table class="p-mid-tbl"><tr>
      <td class="p-mid-left"><div class="p-sec">Visual Modes &amp; Field Capabilities</div>
        <table class="p-tiles-tbl"><tr>
          <td><div class="p-tile"><img src="{art_swiss}" alt="" /><div class="p-tile-cap"><strong>Open OGC Standards</strong><span>OGC API - Tiles &amp; EDR telemetry</span></div></div></td>
          <td><div class="p-tile"><img src="{art_day}" alt="" /><div class="p-tile-cap"><strong>Daylight &amp; CUD Mode</strong><span>Okabe-Ito colorblind-safe ramp</span></div></div></td>
          <td><div class="p-tile"><img src="{art_auto}" alt="" /><div class="p-tile-cap"><strong>Android Auto HUD</strong><span>Passive WEATHER coexistence</span></div></div></td>
        </tr></table>
      </td>
      <td class="p-mid-right"><div class="p-sec">Open Standards &amp; Privacy Architecture</div>
        <div class="p-code">
          <div class="p-code-lbl mono">OGC API - TILES (WEBMERCATORQUAD)</div>
          <div class="p-code-line mono">GET /collections/{{id}}/tiles/WebMercatorQuad/{{z}}/{{y}}/{{x}}</div>
          <div class="p-code-lbl mono">OGC API - EDR POINT IDENTIFY (CRS84)</div>
          <div class="p-code-line mono">GET /collections/{{id}}/position?coords=POINT(lon%20lat)&amp;f=json</div>
          <div class="p-code-lbl mono">OFFLINE &amp; SIGNED CATALOGS</div>
          <div class="p-code-line" style="margin-bottom:0;">Up to 8 persistent offline regions (256 MiB / 20,000 tiles), Ed25519 signed catalogs, and 3-strike Safe-Mode Recovery.</div>
          <div class="p-privacy-pills mono"><span>Zero Ad SDKs</span><span>On-Device GPS</span><span>Keystore AES-GCM</span></div>
        </div>
      </td>
    </tr></table>
    <div class="p-cta"><img class="p-cta-img" src="{art_auto}" alt="" /><div class="p-cta-scrim"></div>
      <table class="p-cta-tbl"><tr>
        <td class="p-cta-left"><div class="p-cta-kicker mono">GitHub Releases &bull; v1.0.1 &bull; Source-Available</div><h2>{esc(cp["cta_title"])}</h2><p>{esc(cp["cta_subtitle"])}</p><div class="p-cta-meta mono">Web: {esc(b["website_display"])} &nbsp;&bull;&nbsp; Email: {esc(b["support_email"])} &nbsp;&bull;&nbsp; Code: {esc(b["github_url"].replace("https://", ""))}</div></td>
        <td class="p-cta-right"><div class="p-qr-plate">{qr_xl}</div><div class="p-qr-cap mono">{esc(cp["qr_caption"])}</div></td>
      </tr></table>
    </div>
  </div>
  <div class="p-foot"><span>Situational awareness only; not a substitute for official NOAA/NWS warnings or life-safety alerts. {esc(b["attribution"])}.</span><span class="mono">{esc(c["name"])} &bull; {esc(b["license"])}</span></div>
  {_proof_overlay_html(proof_guides)}
</div></body></html>"""


def build_conference_poster_daylight_html(
    cfg: _Config,
    crop_marks: bool,
    base_dir: Path,
    units: str = "imperial",
    proof_guides: bool = False,
) -> str:
    """Build the Daylight conference poster HTML document.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.
    crop_marks : bool
        Include printer crop marks in the page style when enabled.
    base_dir : Path
        Directory used to locate the configured source artwork.
    units : str
        Range label system, either imperial or metric.
    proof_guides : bool
        Overlay trim and safe-area guides on proofs when enabled.

    Returns
    -------
    str
        Light poster layout sized from the conference poster settings.
    """
    b = cfg["brand"]
    s = cfg["slick_sheet"]
    c = cfg["contact_card"]
    cp = cfg["conference_poster"]
    w_in = float(cp.get("width_in", 18.0))
    h_in = float(cp.get("height_in", 24.0))
    bleed = float(cp.get("bleed_in", cfg["print_options"]["bleed_in"]))
    marks_css = "marks: crop;" if crop_marks else ""

    themes = cfg.get("graphic_themes", [])
    art_day = (
        _artwork_data_uri(
            themes[2]["artwork"],
            base_dir,
            max_px=3000,
            quality=88,
            crop_box=themes[2].get("clean_crop"),
        )
        if len(themes) > 2
        else ""
    )
    emb_xl = supercell_emblem_svg(size_px=94, uid="cpd_emb")
    hud_xl = radar_hud_v2_svg(width=530, height=488, uid="cpd_hud", units=units)
    qr_xl = make_qr_svg(cp["qr_url"], size_px="2.52in")

    metrics_cells = "".join(
        f'<td class="dm-td"><div class="dm-card"><div class="dm-val mono">{esc(_apply_units(m["value"], units))}</div><div class="dm-lbl">{esc(m["label"])}</div></div></td>'
        for m in s["metrics"]
    )
    surfaces_cells = "".join(
        f'<td class="ds-td"><div class="ds-card"><div class="ds-badge mono">{esc(sf["badge"])}</div><h3>{esc(sf["name"])}</h3><p>{esc(_apply_units(sf["desc"], units))}</p></div></td>'
        for sf in s["surfaces"]
    )
    cud_cells = "".join(
        f'<td style="text-align:center;"><div style="height:0.32in;border-radius:6pt;background:{hx};margin-bottom:6pt;"></div><div class="mono" style="font-size:12pt;font-weight:700;color:#0F172A;">{esc(hx)}</div><div style="font-size:11.5pt;color:#475569;">{esc(lbl)}</div></td>'
        for lbl, hx, _ in CUD_SWATCHES
    )

    return f"""<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"/><style>
  @page {{ size: {w_in:.2f}in {h_in:.2f}in; bleed: {bleed}in; margin: 0; {marks_css} }}
  {BASE_CSS} {_proof_overlay_css(proof_guides, 0.5)}
  .dposter {{ width: {w_in:.2f}in; height: {h_in:.2f}in; position: relative; overflow: visible; background: #FFFFFF; color: #0F172A; }}
  .dtop-bar {{ position: absolute; top: -{bleed}in; left: -{bleed}in; width: {w_in + 2 * bleed:.3f}in; height: {0.18 + bleed:.3f}in; background: linear-gradient(90deg, #0369A1 0%, #0284C7 55%, #10B981 100%); }}
  .d-hero {{ position: relative; width: 100%; height: 7.45in; overflow: hidden; border-bottom: 3.5pt solid #0369A1; background: #F8FAFC; }}
  .d-hero-img {{ position: absolute; top: 0; left: 0; width: 100%; height: 100%; object-fit: cover; object-position: center center; opacity: 0.24; }}
  .d-hero-scrim {{ position: absolute; top: 0; left: 0; width: 100%; height: 100%; background: linear-gradient(90deg, rgba(255,255,255,0.96) 0%, rgba(255,255,255,0.88) 54%, rgba(248,250,252,0.72) 100%); }}
  .d-hero-tbl {{ position: relative; width: 100%; height: 7.45in; border-collapse: collapse; table-layout: fixed; }}
  .d-hero-tbl td {{ vertical-align: middle; }}
  .d-hero-left {{ width: 59%; padding: 0.55in 0.35in 0.45in 0.85in; }}
  .d-hero-right {{ width: 41%; padding: 0.55in 0.85in 0.45in 0.15in; text-align: right; }}
  .d-brand-tbl {{ border-collapse: collapse; margin-bottom: 0.28in; }}
  .d-brand-tbl td {{ vertical-align: middle; }}
  .d-brand-name {{ font-size: 44pt; font-weight: 700; letter-spacing: -0.025em; color: #0F172A; line-height: 1.05; }}
  .d-ver {{ display: inline-block; margin-left: 12pt; vertical-align: middle; font-size: 15pt; font-weight: 700; color: #0369A1; background: #E0F2FE; border: 1.5pt solid #7DD3FC; padding: 3pt 12pt; border-radius: 99px; }}
  .d-eyebrow {{ font-size: 14.5pt; font-weight: 700; letter-spacing: 0.11em; color: #0369A1; margin-top: 6pt; }}
  .d-h1 {{ font-size: 48pt; line-height: 1.08; font-weight: 700; letter-spacing: -0.025em; color: #0F172A; margin-bottom: 0.24in; }}
  .d-lead {{ font-size: 17.5pt; line-height: 1.44; color: #334155; }}
  .d-body {{ position: relative; padding: 0.46in 0.85in 0.30in 0.85in; }}
  .d-sec {{ font-size: 14.5pt; font-weight: 700; letter-spacing: 0.12em; text-transform: uppercase; color: #0369A1; margin-bottom: 0.15in; }}
  .dm-tbl {{ border-collapse: separate; border-spacing: 0.22in 0; margin: 0 -0.22in 0.36in -0.22in; width: 16.74in; table-layout: fixed; }}
  .dm-card {{ background: #F8FAFC; border: 1.5pt solid #CBD5E1; border-top: 4.5pt solid #0369A1; border-radius: 14pt; padding: 0.24in 0.18in; text-align: center; }}
  .dm-val {{ font-size: 29pt; font-weight: 700; color: #0369A1; line-height: 1.1; }}
  .dm-lbl {{ font-size: 14pt; color: #334155; margin-top: 6pt; font-weight: 600; }}
  .ds-tbl {{ border-collapse: separate; border-spacing: 0.22in 0; margin: 0 -0.22in 0.36in -0.22in; width: 16.74in; table-layout: fixed; }}
  .ds-card {{ height: 3.60in; background: #FFFFFF; border: 1.5pt solid #CBD5E1; border-left: 5pt solid #0284C7; border-radius: 14pt; padding: 0.28in 0.26in; }}
  .ds-badge {{ display: inline-block; font-size: 12pt; font-weight: 700; color: #0369A1; background: #E0F2FE; border: 1pt solid #BAE6FD; padding: 4pt 12pt; border-radius: 99px; margin-bottom: 11pt; }}
  .ds-card h3 {{ font-size: 20.5pt; font-weight: 700; color: #0F172A; margin-bottom: 9pt; }}
  .ds-card p {{ font-size: 14.5pt; line-height: 1.42; color: #334155; }}
  .d-cud-box {{ background: #F8FAFC; border: 1.5pt solid #CBD5E1; border-radius: 14pt; padding: 0.26in 0.30in; margin-bottom: 0.36in; }}
  .d-cud-tbl {{ width: 100%; border-collapse: separate; border-spacing: 0.20in 0; table-layout: fixed; }}
  .d-code-tbl {{ width: 100%; border-collapse: collapse; table-layout: fixed; margin-bottom: 0.38in; }}
  .d-code-box {{ background: #090F1A; color: #E2E8F0; border-radius: 14pt; padding: 0.24in 0.30in; border-left: 5pt solid #38BDF8; }}
  .d-cta {{ width: 100%; height: 3.80in; background: #090F1A; color: #FFFFFF; border-radius: 18pt; border: 2.5pt solid #0284C7; }}
  .d-cta-tbl {{ width: 100%; height: 3.80in; border-collapse: collapse; table-layout: fixed; }}
  .d-cta-tbl td {{ vertical-align: middle; }}
  .d-cta-left {{ width: 76%; padding: 0.30in 0.35in 0.30in 0.48in; }}
  .d-cta-right {{ width: 24%; padding: 0.24in 0.44in 0.24in 0.10in; text-align: center; }}
  .d-qr-plate {{ width: 2.76in; height: 2.76in; margin: 0 auto; background: #FFFFFF; padding: 0.12in; border-radius: 14pt; }}
  .d-foot {{ position: absolute; left: 0.85in; right: 0.85in; bottom: 0.38in; border-top: 1.2pt solid #CBD5E1; padding-top: 11pt; display: flex; justify-content: space-between; align-items: center; font-size: 12pt; color: #475569; }}
</style></head><body>
<div class="dposter">
  <div class="dtop-bar"></div>
  <div class="d-hero"><img class="d-hero-img" src="{art_day}" alt="" /><div class="d-hero-scrim"></div>
    <table class="d-hero-tbl"><tr>
      <td class="d-hero-left">
        <table class="d-brand-tbl"><tr><td style="padding-right:0.24in;">{emb_xl}</td><td><div><span class="d-brand-name">{esc(b["name"])}</span><span class="d-ver mono">{esc(b["version"])} &bull; DAYLIGHT</span></div><div class="d-eyebrow mono">{esc(cp["eyebrow"])}</div></td></tr></table>
        <div class="d-h1">{esc(cp["headline"])}</div>
        <div class="d-lead">{esc(_apply_units(cp["lead"], units))}</div>
      </td>
      <td class="d-hero-right">{hud_xl}</td>
    </tr></table>
  </div>
  <div class="d-body">
    <table class="dm-tbl"><tr>{metrics_cells}</tr></table>
    <div class="d-sec">Three Unified Operational Surfaces</div>
    <table class="ds-tbl"><tr>{surfaces_cells}</tr></table>
    <div class="d-sec">Colorblind-Safe (Okabe-Ito CUD) Reflectivity Ramp &amp; Open OGC Standards</div>
    <div class="d-cud-box"><table class="d-cud-tbl"><tr>{cud_cells}</tr></table></div>
    <table class="d-code-tbl"><tr><td>
      <div class="d-code-box mono">
        <span style="color:#38BDF8;font-weight:700;font-size:12pt;">OGC API - TILES:</span> <span style="font-size:12.5pt;">GET /collections/{{id}}/tiles/WebMercatorQuad/{{z}}/{{y}}/{{x}}</span><br/>
        <span style="color:#10B981;font-weight:700;font-size:12pt;">OGC API - EDR:</span> <span style="font-size:12.5pt;">GET /collections/{{id}}/position?coords=POINT(lon%20lat)&amp;f=json</span>
      </div>
    </td></tr></table>
    <div class="d-cta"><table class="d-cta-tbl"><tr>
      <td class="d-cta-left">
        <div class="mono" style="font-size:13pt;font-weight:700;color:#10B981;letter-spacing:0.12em;text-transform:uppercase;margin-bottom:8pt;">Daylight Field Edition &bull; GitHub Releases &bull; Zero Ad SDKs</div>
        <h2 style="font-size:31pt;font-weight:700;color:#FFFFFF;margin-bottom:10pt;">{esc(cp["cta_title"])}</h2>
        <p style="font-size:16pt;line-height:1.42;color:#E2E8F0;margin-bottom:14pt;">{esc(cp["cta_subtitle"])}</p>
        <div class="mono" style="font-size:15pt;font-weight:700;color:#7DD3FC;">Web: {esc(b["website_display"])} &nbsp;&bull;&nbsp; Email: {esc(b["support_email"])} &nbsp;&bull;&nbsp; Code: {esc(b["github_url"].replace("https://", ""))}</div>
      </td>
      <td class="d-cta-right"><div class="d-qr-plate">{qr_xl}</div><div class="mono" style="font-size:12pt;font-weight:700;color:#F1F5F9;margin-top:8pt;">{esc(cp["qr_caption"])}</div></td>
    </tr></table></div>
  </div>
  <div class="d-foot"><span>Situational awareness only; not a substitute for official NOAA/NWS warnings or life-safety alerts. {esc(b["attribution"])}.</span><span class="mono">{esc(c["name"])} &bull; {esc(b["license"])}</span></div>
  {_proof_overlay_html(proof_guides)}
</div></body></html>"""


def build_tabletop_banner_html(
    cfg: _Config,
    crop_marks: bool,
    base_dir: Path,
    units: str = "imperial",
    proof_guides: bool = False,
) -> str:
    """Build the wide tabletop banner HTML document.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.
    crop_marks : bool
        Include printer crop marks in the page style when enabled.
    base_dir : Path
        Directory used to locate the configured source artwork.
    units : str
        Range label system, either imperial or metric.
    proof_guides : bool
        Overlay trim and safe-area guides on proofs when enabled.

    Returns
    -------
    str
        Wide banner layout with proof labels and a QR call to action.
    """
    b = cfg["brand"]
    c = cfg["contact_card"]
    tb = cfg["tabletop_banner"]
    w_in = float(tb.get("width_in", 32.0))
    h_in = float(tb.get("height_in", 18.0))
    bleed = float(tb.get("bleed_in", cfg["print_options"]["bleed_in"]))
    marks_css = "marks: crop;" if crop_marks else ""

    themes = cfg.get("graphic_themes", [])
    art_hero = (
        _artwork_data_uri(
            themes[0]["artwork"],
            base_dir,
            max_px=3200,
            quality=88,
            crop_box=themes[0].get("clean_crop"),
        )
        if len(themes) > 0
        else ""
    )
    art_swiss = (
        _artwork_data_uri(
            themes[1]["artwork"],
            base_dir,
            max_px=1400,
            quality=85,
            crop_box=themes[1].get("clean_crop"),
        )
        if len(themes) > 1
        else ""
    )
    art_day = (
        _artwork_data_uri(
            themes[2]["artwork"],
            base_dir,
            max_px=1400,
            quality=85,
            crop_box=themes[2].get("clean_crop"),
        )
        if len(themes) > 2
        else ""
    )
    art_auto = (
        _artwork_data_uri(
            themes[3]["artwork"],
            base_dir,
            max_px=1400,
            quality=85,
            crop_box=themes[3].get("clean_crop"),
        )
        if len(themes) > 3
        else ""
    )

    emb_tb = supercell_emblem_svg(size_px=116, uid="tb_emb")
    hud_tb = radar_hud_v2_svg(width=760, height=700, uid="tb_hud", units=units)
    qr_tb = make_qr_svg(tb["qr_url"], size_px="4.12in")
    pills_html = "".join(
        f"<span>{esc(_apply_units(pl, units))}</span>" for pl in tb.get("proof_pills", [])
    )

    return f"""<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"/><style>
  @page {{ size: {w_in:.2f}in {h_in:.2f}in; bleed: {bleed}in; margin: 0; {marks_css} }}
  {BASE_CSS} {_proof_overlay_css(proof_guides, 0.75)}
  .banner {{ width: {w_in:.2f}in; height: {h_in:.2f}in; position: relative; overflow: visible; background: #090F1A; color: #F8FAFC; }}
  .banner-bg-img {{ position: absolute; top: -{bleed}in; left: -{bleed}in; width: {w_in + 2 * bleed:.3f}in; height: {h_in + 2 * bleed:.3f}in; object-fit: cover; object-position: center center; display: block; }}
  .banner-scrim {{ position: absolute; top: -{bleed}in; left: -{bleed}in; width: {w_in + 2 * bleed:.3f}in; height: {h_in + 2 * bleed:.3f}in; background: linear-gradient(90deg, rgba(9, 15, 26, 0.96) 0%, rgba(9, 15, 26, 0.90) 40%, rgba(9, 15, 26, 0.78) 68%, rgba(9, 15, 26, 0.92) 100%); }}
  .banner-top-bar {{ position: absolute; top: -{bleed}in; left: -{bleed}in; width: {w_in + 2 * bleed:.3f}in; height: {0.20 + bleed:.3f}in; background: linear-gradient(90deg, #0284C7 0%, #38BDF8 50%, #10B981 100%); }}
  .banner-tbl {{ position: relative; width: 100%; height: 16.05in; border-collapse: collapse; table-layout: fixed; }}
  .banner-tbl > tbody > tr > td {{ vertical-align: middle; }}
  .b-left-td {{ width: 39%; padding: 0.95in 0.45in 0.45in 1.15in; }}
  .b-center-td {{ width: 37%; padding: 0.95in 0.35in 0.45in 0.25in; text-align: center; }}
  .b-right-td {{ width: 24%; padding: 0.95in 1.15in 0.45in 0.25in; }}
  .b-brand-tbl {{ border-collapse: collapse; margin-bottom: 0.38in; }}
  .b-brand-tbl td {{ vertical-align: middle; }}
  .b-name {{ font-size: 56pt; font-weight: 700; letter-spacing: -0.025em; color: #FFFFFF; line-height: 1.0; }}
  .b-ver {{ display: inline-block; margin-left: 14pt; vertical-align: middle; font-size: 17pt; font-weight: 700; color: #38BDF8; background: rgba(56, 189, 248, 0.16); border: 1.8pt solid rgba(56, 189, 248, 0.55); padding: 5pt 15pt; border-radius: 99px; }}
  .b-eye {{ font-size: 15.5pt; font-weight: 700; letter-spacing: 0.12em; color: #38BDF8; margin-top: 8pt; }}
  .b-h1 {{ font-size: 58pt; line-height: 1.06; font-weight: 700; letter-spacing: -0.025em; color: #FFFFFF; margin-bottom: 0.34in; }}
  .b-sub {{ font-size: 21pt; line-height: 1.44; color: #E2E8F0; margin-bottom: 0.42in; }}
  .b-pills span {{ display: inline-block; margin: 0 12pt 12pt 0; font-size: 15.5pt; font-weight: 700; color: #E0F2FE; background: rgba(15, 23, 42, 0.94); border: 1.8pt solid rgba(56, 189, 248, 0.55); padding: 8pt 18pt; border-radius: 99px; }}
  .b-hud-wrap {{ margin-bottom: 0.32in; text-align: center; }}
  .b-mini-tbl {{ width: 100%; border-collapse: separate; border-spacing: 0.18in 0; table-layout: fixed; }}
  .b-mini {{ background: rgba(15, 23, 42, 0.95); border: 1.5pt solid #334155; border-radius: 14pt; overflow: hidden; }}
  .b-mini img {{ width: 100%; height: 1.60in; object-fit: cover; display: block; }}
  .b-mini-cap {{ padding: 10pt 8pt; font-size: 12.5pt; font-weight: 700; color: #FFFFFF; text-align: center; }}
  .b-qr-card {{ width: 100%; background: rgba(15, 23, 42, 0.95); border: 2.2pt solid #38BDF8; border-radius: 24pt; padding: 0.48in 0.38in; text-align: center; }}
  .b-qr-kicker {{ font-size: 13.5pt; font-weight: 700; color: #10B981; letter-spacing: 0.12em; text-transform: uppercase; margin-bottom: 10pt; }}
  .b-qr-title {{ font-size: 27pt; font-weight: 700; color: #FFFFFF; margin-bottom: 10pt; line-height: 1.12; }}
  .b-qr-sub {{ font-size: 15pt; color: #CBD5E1; line-height: 1.38; margin-bottom: 0.34in; }}
  .b-qr-plate {{ width: 4.56in; height: 4.56in; margin: 0 auto 0.30in auto; background: #FFFFFF; padding: 0.22in; border-radius: 18pt; }}
  .b-qr-url {{ font-size: 18.5pt; font-weight: 700; color: #38BDF8; margin-bottom: 8pt; white-space: nowrap; }}
  .b-qr-email {{ font-size: 13.5pt; color: #94A3B8; white-space: nowrap; }}
  .banner-foot {{ position: absolute; left: 1.15in; right: 1.15in; bottom: 0.55in; border-top: 1.8pt solid rgba(56, 189, 248, 0.35); padding-top: 0.26in; display: flex; justify-content: space-between; align-items: center; font-size: 15pt; color: #CBD5E1; }}
  .b-live-dot {{ display: inline-block; width: 13pt; height: 13pt; border-radius: 50%; background: #10B981; margin-right: 10pt; vertical-align: middle; }}
</style></head><body>
<div class="banner">
  <img class="banner-bg-img" src="{art_hero}" alt="" /><div class="banner-scrim"></div><div class="banner-top-bar"></div>
  <table class="banner-tbl"><tbody><tr>
    <td class="b-left-td">
      <table class="b-brand-tbl"><tr><td style="padding-right:0.30in;">{emb_tb}</td><td><div><span class="b-name">{esc(b["name"])}</span><span class="b-ver mono">{esc(b["version"])}</span></div><div class="b-eye mono">{esc(tb["eyebrow"])}</div></td></tr></table>
      <div class="b-h1">{esc(tb["headline"])}</div>
      <div class="b-sub">{esc(_apply_units(tb["subheadline"], units))}</div>
      <div class="b-pills">{pills_html}</div>
    </td>
    <td class="b-center-td">
      <div class="b-hud-wrap">{hud_tb}</div>
      <table class="b-mini-tbl"><tr>
        <td><div class="b-mini"><img src="{art_swiss}" alt="" /><div class="b-mini-cap">OGC API - Tiles &amp; EDR</div></div></td>
        <td><div class="b-mini"><img src="{art_day}" alt="" /><div class="b-mini-cap">Daylight &amp; CUD Mode</div></div></td>
        <td><div class="b-mini"><img src="{art_auto}" alt="" /><div class="b-mini-cap">Android Auto HUD</div></div></td>
      </tr></table>
    </td>
    <td class="b-right-td">
      <div class="b-qr-card">
        <div class="b-qr-kicker mono">GitHub Releases &bull; v1.0.1</div>
        <div class="b-qr-title">{esc(tb["cta_title"])}</div>
        <div class="b-qr-sub">{esc(tb["cta_subtitle"])}</div>
        <div class="b-qr-plate">{qr_tb}</div>
        <div class="b-qr-url mono">{esc(b["website_display"])}/beta.html</div>
        <div class="b-qr-email mono">{esc(b["support_email"])} &bull; {esc(c["location"])}</div>
      </div>
    </td>
  </tr></tbody></table>
  <div class="banner-foot"><span><span class="b-live-dot"></span>Zero Ad SDKs &bull; Zero Analytics &bull; On-Device GPS &bull; Android Keystore AES-GCM &bull; {esc(b["license"])}</span><span class="mono" style="font-size:13.5pt;color:#94A3B8;">Situational awareness only &bull; {esc(b["attribution"])}</span></div>
  {_proof_overlay_html(proof_guides)}
</div></body></html>"""


def build_pullup_banner_html(
    cfg: _Config,
    crop_marks: bool,
    base_dir: Path,
    units: str = "imperial",
    proof_guides: bool = False,
) -> str:
    """Build the vertical retractable banner HTML document.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.
    crop_marks : bool
        Include printer crop marks in the page style when enabled.
    base_dir : Path
        Directory used to locate the configured source artwork.
    units : str
        Range label system, either imperial or metric.
    proof_guides : bool
        Overlay trim and safe-area guides on proofs when enabled.

    Returns
    -------
    str
        Portrait banner layout accounting for the retractable base.
    """
    b = cfg["brand"]
    s = cfg["slick_sheet"]
    pu = cfg["pullup_banner"]
    w_in = float(pu.get("width_in", 33.5))
    h_in = float(pu.get("height_in", 80.0))
    bleed = float(pu.get("bleed_in", cfg["print_options"]["bleed_in"]))
    marks_css = "marks: crop;" if crop_marks else ""

    themes = cfg.get("graphic_themes", [])
    art_hero = (
        _artwork_data_uri(
            themes[0]["artwork"],
            base_dir,
            max_px=3000,
            quality=86,
            crop_box=themes[0].get("clean_crop"),
        )
        if len(themes) > 0
        else ""
    )
    art_swiss = (
        _artwork_data_uri(
            themes[1]["artwork"],
            base_dir,
            max_px=1600,
            quality=85,
            crop_box=themes[1].get("clean_crop"),
        )
        if len(themes) > 1
        else ""
    )
    art_day = (
        _artwork_data_uri(
            themes[2]["artwork"],
            base_dir,
            max_px=1600,
            quality=85,
            crop_box=themes[2].get("clean_crop"),
        )
        if len(themes) > 2
        else ""
    )
    art_auto = (
        _artwork_data_uri(
            themes[3]["artwork"],
            base_dir,
            max_px=1600,
            quality=85,
            crop_box=themes[3].get("clean_crop"),
        )
        if len(themes) > 3
        else ""
    )

    emb = supercell_emblem_svg(size_px=240, uid="pu_emb")
    hud = radar_hud_v2_svg(width=1760, height=1620, uid="pu_hud", units=units)
    qr = make_qr_svg(pu["qr_url"], size_px="6.8in")

    surfaces_rows = "".join(
        f'<div class="pu-sf"><span class="pu-badge mono">{esc(sf["badge"])}</span><h3>{esc(sf["name"])}</h3><p>{esc(_apply_units(sf["desc"], units))}</p></div>'
        for sf in s["surfaces"]
    )

    return f"""<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"/><style>
  @page {{ size: {w_in:.2f}in {h_in:.2f}in; bleed: {bleed}in; margin: 0; {marks_css} }}
  {BASE_CSS} {_proof_overlay_css(proof_guides, 1.5)}
  .pullup {{ width: {w_in:.2f}in; height: {h_in:.2f}in; position: relative; overflow: visible; background: #090F1A; color: #F8FAFC; }}
  .pu-bleed {{ position: absolute; top: -{bleed}in; left: -{bleed}in; width: {w_in + 2 * bleed:.3f}in; height: {h_in + 2 * bleed:.3f}in; background: #090F1A; }}
  .pu-bg {{ position: absolute; top: -{bleed}in; left: -{bleed}in; width: {w_in + 2 * bleed:.3f}in; height: 28in; object-fit: cover; opacity: 0.34; }}
  .pu-scrim {{ position: absolute; top: -{bleed}in; left: -{bleed}in; width: {w_in + 2 * bleed:.3f}in; height: 30in; background: linear-gradient(180deg, rgba(9,15,26,0.65) 0%, rgba(9,15,26,0.92) 70%, #090F1A 100%); }}
  .pu-bar {{ position: absolute; top: -{bleed}in; left: -{bleed}in; width: {w_in + 2 * bleed:.3f}in; height: {0.42 + bleed:.3f}in; background: linear-gradient(90deg, #0284C7 0%, #38BDF8 50%, #10B981 100%); }}
  .pu-inner {{ position: relative; padding: 2.2in 2.0in 7.0in 2.0in; }}
  .pu-brand-tbl {{ border-collapse: collapse; margin: 0 auto 1.2in auto; }}
  .pu-brand-tbl td {{ vertical-align: middle; }}
  .pu-name {{ font-size: 112pt; font-weight: 700; color: #FFFFFF; letter-spacing: -0.025em; line-height: 1.0; }}
  .pu-eye {{ font-size: 28pt; font-weight: 700; color: #38BDF8; letter-spacing: 0.12em; margin-top: 14pt; }}
  .pu-h1 {{ font-size: 108pt; line-height: 1.06; font-weight: 700; color: #FFFFFF; text-align: center; margin-bottom: 0.65in; }}
  .pu-lead {{ font-size: 36pt; line-height: 1.42; color: #E2E8F0; text-align: center; margin: 0 auto 1.35in auto; max-width: 27in; }}
  .pu-hud {{ text-align: center; margin-bottom: 1.35in; }}
  .pu-tiles {{ width: 100%; border-collapse: separate; border-spacing: 0.45in 0; margin: 0 -0.45in 1.35in -0.45in; width: calc(100% + 0.90in); table-layout: fixed; }}
  .pu-tile {{ background: #0F172A; border: 2.5pt solid #334155; border-radius: 24pt; overflow: hidden; }}
  .pu-tile img {{ width: 100%; height: 4.0in; object-fit: cover; display: block; }}
  .pu-tile-cap {{ padding: 24pt; font-size: 26pt; font-weight: 700; color: #FFFFFF; text-align: center; }}
  .pu-sf {{ background: #0F172A; border: 2.5pt solid #334155; border-left: 10pt solid #38BDF8; border-radius: 24pt; padding: 0.65in 0.85in; margin-bottom: 0.55in; }}
  .pu-badge {{ display: inline-block; font-size: 22pt; font-weight: 700; color: #38BDF8; background: rgba(56,189,248,0.16); border: 1.8pt solid rgba(56,189,248,0.5); padding: 8pt 22pt; border-radius: 99px; margin-bottom: 18pt; }}
  .pu-sf h3 {{ font-size: 40pt; font-weight: 700; color: #FFFFFF; margin-bottom: 14pt; }}
  .pu-sf p {{ font-size: 27pt; line-height: 1.42; color: #CBD5E1; }}
  .pu-cta {{ background: linear-gradient(135deg, #0F172A 0%, #162A4A 100%); border: 4pt solid #38BDF8; border-radius: 32pt; padding: 0.85in 1.0in; margin-top: 0.85in; }}
  .pu-cta-tbl {{ width: 100%; border-collapse: collapse; table-layout: fixed; }}
  .pu-cta-tbl td {{ vertical-align: middle; }}
  .pu-qr-plate {{ width: 7.4in; height: 7.4in; background: #FFFFFF; padding: 0.30in; border-radius: 24pt; margin: 0 auto; }}
</style></head><body>
<div class="pullup">
  <div class="pu-bleed"></div>
  <img class="pu-bg" src="{art_hero}" alt="" /><div class="pu-scrim"></div><div class="pu-bar"></div>
  <div class="pu-inner">
    <table class="pu-brand-tbl"><tr><td style="padding-right:0.65in;">{emb}</td><td><div class="pu-name">{esc(b["name"])} <span class="mono" style="font-size:38pt;color:#38BDF8;">{esc(b["version"])}</span></div><div class="pu-eye mono">{esc(pu["eyebrow"])}</div></td></tr></table>
    <div class="pu-h1">{esc(pu["headline"])}</div>
    <div class="pu-lead">{esc(_apply_units(pu["lead"], units))}</div>
    <div class="pu-hud">{hud}</div>
    <table class="pu-tiles"><tr>
      <td><div class="pu-tile"><img src="{art_swiss}" alt="" /><div class="pu-tile-cap">OGC API - Tiles &amp; EDR</div></div></td>
      <td><div class="pu-tile"><img src="{art_day}" alt="" /><div class="pu-tile-cap">Daylight &amp; CUD Mode</div></div></td>
      <td><div class="pu-tile"><img src="{art_auto}" alt="" /><div class="pu-tile-cap">Android Auto HUD</div></div></td>
    </tr></table>
    {surfaces_rows}
    <div class="pu-cta"><table class="pu-cta-tbl"><tr>
      <td style="width:68%;padding-right:0.6in;">
        <div class="mono" style="font-size:26pt;font-weight:700;color:#10B981;letter-spacing:0.12em;margin-bottom:16pt;">GITHUB RELEASES &bull; ZERO AD SDKS</div>
        <div style="font-size:58pt;font-weight:700;color:#FFFFFF;line-height:1.08;margin-bottom:22pt;">{esc(pu["cta_title"])}</div>
        <div style="font-size:29pt;line-height:1.4;color:#E2E8F0;margin-bottom:26pt;">{esc(pu["cta_subtitle"])}</div>
        <div class="mono" style="font-size:32pt;font-weight:700;color:#38BDF8;">{esc(b["website_display"])}/beta.html</div>
      </td>
      <td style="width:32%;text-align:center;"><div class="pu-qr-plate">{qr}</div></td>
    </tr></table></div>
  </div>
  {_proof_overlay_html(proof_guides)}
</div></body></html>"""


def build_qr_standee_html(
    cfg: _Config,
    crop_marks: bool,
    base_dir: Path,
    units: str = "imperial",
    proof_guides: bool = False,
) -> str:
    """Build the two-sided tabletop QR standee HTML document.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.
    crop_marks : bool
        Include printer crop marks in the page style when enabled.
    base_dir : Path
        Directory used to locate the configured source artwork.
    units : str
        Range label system, either imperial or metric.
    proof_guides : bool
        Overlay trim and safe-area guides on proofs when enabled.

    Returns
    -------
    str
        Standee layout with the configured headline and scannable code.
    """
    b = cfg["brand"]
    qs = cfg["qr_standee"]
    w_in = float(qs.get("width_in", 5.0))
    h_in = float(qs.get("height_in", 7.0))
    bleed = float(qs.get("bleed_in", cfg["print_options"]["bleed_in"]))
    marks_css = "marks: crop;" if crop_marks else ""
    emb_n = supercell_emblem_svg(size_px=62, uid="qsn_e")
    emb_d = supercell_emblem_svg(size_px=62, uid="qsd_e")
    qr_svg = make_qr_svg(qs["qr_url"], size_px="2.45in")
    pills = "".join(f"<span>{esc(p)}</span>" for p in qs.get("pills", []))

    return f"""<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"/><style>
  @page {{ size: {w_in:.2f}in {h_in:.2f}in; bleed: {bleed}in; margin: 0; {marks_css} }}
  {BASE_CSS} {_proof_overlay_css(proof_guides, 0.25)}
  .st {{ width: {w_in:.2f}in; height: {h_in:.2f}in; position: relative; overflow: visible; text-align: center; padding: 0.42in 0.40in; }}
  .st-night {{ background: #090F1A; color: #F8FAFC; }}
  .st-night {{ background: #090F1A; color: #F8FAFC; }}
  .st-night-bg {{ position: absolute; top: -{bleed}in; left: -{bleed}in; width: {w_in + 2 * bleed:.3f}in; height: {h_in + 2 * bleed:.3f}in; background-color: #090F1A; background-image: radial-gradient(circle at 50% 24%, rgba(56,189,248,0.22) 0%, #090F1A 65%); }}
  .st-day {{ background: #FFFFFF; color: #0F172A; }}
  .st-bar {{ position: absolute; top: -{bleed}in; left: -{bleed}in; width: {w_in + 2 * bleed:.3f}in; height: {0.10 + bleed:.3f}in; background: linear-gradient(90deg, #0284C7 0%, #38BDF8 50%, #10B981 100%); }}
  .st-inner {{ position: relative; }}
  .st-brand {{ margin-bottom: 0.16in; }}
  .st-name {{ font-size: 24pt; font-weight: 700; margin-top: 6pt; }}
  .st-kick {{ font-size: 9pt; font-weight: 700; letter-spacing: 0.12em; color: #10B981; margin: 8pt 0 6pt 0; }}
  .st-h1 {{ font-size: 22pt; font-weight: 700; line-height: 1.12; margin-bottom: 8pt; }}
  .st-sub {{ font-size: 9.8pt; line-height: 1.4; margin: 0 auto 0.22in auto; max-width: 4.1in; }}
  .st-qr {{ width: 2.75in; height: 2.75in; margin: 0 auto 0.18in auto; background: #FFFFFF; padding: 0.15in; border-radius: 12pt; border: 2pt solid #38BDF8; }}
  .st-url {{ font-size: 12pt; font-weight: 700; color: #38BDF8; margin-bottom: 10pt; }}
  .st-pills span {{ display: inline-block; margin: 0 3pt; font-size: 7.5pt; font-weight: 700; padding: 3pt 9pt; border-radius: 99px; border: 0.8pt solid rgba(56,189,248,0.5); }}
</style></head><body>
<div class="st st-night page-break"><div class="st-night-bg"></div><div class="st-bar"></div>
  <div class="st-inner">
    <div class="st-brand">{emb_n}<div class="st-name" style="color:#FFFFFF;">{esc(b["name"])}</div></div>
    <div class="st-kick mono">{esc(qs["kicker"])}</div>
    <div class="st-h1" style="color:#FFFFFF;">{esc(qs["headline"])}</div>
    <div class="st-sub" style="color:#CBD5E1;">{esc(_apply_units(qs["subcopy"], units))}</div>
    <div class="st-qr">{qr_svg}</div>
    <div class="st-url mono">{esc(b["website_display"])}/beta.html</div>
    <div class="st-pills" style="color:#E0F2FE;">{pills}</div>
  </div>{_proof_overlay_html(proof_guides)}
</div>
<div class="st st-day page-break"><div class="st-bar"></div>
  <div class="st-inner">
    <div class="st-brand">{emb_d}<div class="st-name" style="color:#0F172A;">{esc(b["name"])}</div></div>
    <div class="st-kick mono" style="color:#047857;">{esc(qs["kicker"])}</div>
    <div class="st-h1" style="color:#0F172A;">{esc(qs["headline"])}</div>
    <div class="st-sub" style="color:#334155;">{esc(_apply_units(qs["subcopy"], units))}</div>
    <div class="st-qr" style="border-color:#0369A1;">{qr_svg}</div>
    <div class="st-url mono" style="color:#0369A1;">{esc(b["website_display"])}/beta.html</div>
    <div class="st-pills" style="color:#0369A1;">{pills}</div>
  </div>{_proof_overlay_html(proof_guides)}
</div></body></html>"""


def build_sticker_diecut_html(cfg: _Config, crop_marks: bool, proof_guides: bool = False) -> str:
    """Build the die-cut sticker and sheet artwork as printable HTML.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.
    crop_marks : bool
        Include printer crop marks in the page style when enabled.
    proof_guides : bool
        Overlay trim and safe-area guides on proofs when enabled.

    Returns
    -------
    str
        Sticker artwork with cutting and optional proof guides.
    """
    bleed = float(cfg["sticker"].get("bleed_in", 0.125))
    marks_css = "marks: crop;" if crop_marks else ""
    emb_single = supercell_emblem_svg(size_px=244, uid="stk1", rounded=True)
    emb_sheet = supercell_emblem_svg(size_px=220, uid="stk6", rounded=True)
    cells = "".join(
        f'<td class="stk-cell"><div class="stk-box">{emb_sheet}<div class="stk-cut"></div></div></td>'
        for _ in range(2)
    )
    rows = "".join(f"<tr>{cells}</tr>" for _ in range(3))

    return f"""<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"/><style>
  @page single {{ size: 3.0in 3.0in; bleed: {bleed}in; margin: 0; {marks_css} }}
  @page sheet {{ size: 8.5in 11.0in; margin: 0.65in 0.75in; }}
  {BASE_CSS}
  .p-single {{ page: single; width: 3.0in; height: 3.0in; position: relative; background: #FFFFFF; display: flex; align-items: center; justify-content: center; }}
  .cut-line {{ position: absolute; top: 0.14in; left: 0.14in; right: 0.14in; bottom: 0.14in; border: 0.75pt solid #EC008C; border-radius: 0.60in; }}
  .p-sheet {{ page: sheet; width: 7.0in; height: 9.7in; background: #FFFFFF; }}
  .sheet-hdr {{ font-size: 9pt; color: #475569; margin-bottom: 0.20in; display: flex; justify-content: space-between; }}
  .stk-tbl {{ width: 7.0in; border-collapse: separate; border-spacing: 0.26in 0.16in; margin: 0 auto; }}
  .stk-cell {{ text-align: center; vertical-align: middle; }}
  .stk-box {{ width: 2.66in; height: 2.66in; margin: 0 auto; position: relative; display: flex; align-items: center; justify-content: center; }}
  .stk-cut {{ position: absolute; top: 0.08in; left: 0.08in; right: 0.08in; bottom: 0.08in; border: 0.75pt dashed #EC008C; border-radius: 0.56in; }}
</style></head><body>
<div class="p-single">{emb_single}<div class="cut-line" title="CutContour"></div></div>
<div class="p-sheet">
  <div class="sheet-hdr mono"><span><strong>GeoSweep</strong> Supercell v2 — 6-Up Kiss-Cut Sticker Sheet (3&Prime; &times; 3&Prime;)</span><span style="color:#EC008C;">Magenta = CutContour Die-Line</span></div>
  <table class="stk-tbl">{rows}</table>
</div></body></html>"""


def build_table_runner_html(cfg: _Config, crop_marks: bool, proof_guides: bool = False) -> str:
    """Build the conference table runner HTML document.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.
    crop_marks : bool
        Include printer crop marks in the page style when enabled.
    proof_guides : bool
        Overlay trim and safe-area guides on proofs when enabled.

    Returns
    -------
    str
        Table runner layout with brand text and feature labels.
    """
    b = cfg["brand"]
    tr = cfg["table_runner"]
    w_in = float(tr.get("width_in", 30.0))
    h_in = float(tr.get("height_in", 24.0))
    bleed = float(tr.get("bleed_in", cfg["print_options"]["bleed_in"]))
    marks_css = "marks: crop;" if crop_marks else ""
    emb = supercell_emblem_svg(size_px=420, uid="tr_emb")
    pills = "".join(f"<span>{esc(p)}</span>" for p in tr.get("pills", []))

    return f"""<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"/><style>
  @page {{ size: {w_in:.2f}in {h_in:.2f}in; bleed: {bleed}in; margin: 0; {marks_css} }}
  {BASE_CSS} {_proof_overlay_css(proof_guides, 1.0)}
  .runner {{ width: {w_in:.2f}in; height: {h_in:.2f}in; position: relative; overflow: visible; background: #090F1A; color: #FFFFFF; text-align: center; }}
  .r-bg {{ position: absolute; top: -{bleed}in; left: -{bleed}in; width: {w_in + 2 * bleed:.3f}in; height: {h_in + 2 * bleed:.3f}in; background: radial-gradient(circle at 50% 44%, rgba(56,189,248,0.22) 0%, #090F1A 66%); }}
  .r-top {{ position: absolute; top: -{bleed}in; left: -{bleed}in; width: {w_in + 2 * bleed:.3f}in; height: {0.36 + bleed:.3f}in; background: linear-gradient(90deg, #0284C7 0%, #38BDF8 50%, #10B981 100%); }}
  .r-bot {{ position: absolute; bottom: -{bleed}in; left: -{bleed}in; width: {w_in + 2 * bleed:.3f}in; height: {0.36 + bleed:.3f}in; background: linear-gradient(90deg, #10B981 0%, #38BDF8 50%, #0284C7 100%); }}
  .r-tbl {{ position: relative; width: 100%; height: {h_in:.2f}in; border-collapse: collapse; }}
  .r-tbl td {{ vertical-align: middle; text-align: center; padding: 1.4in; }}
  .r-name {{ font-size: 118pt; font-weight: 700; letter-spacing: -0.025em; color: #FFFFFF; margin-top: 0.45in; line-height: 1.0; }}
  .r-tag {{ font-size: 38pt; color: #CBD5E1; margin: 0.35in 0 0.65in 0; }}
  .r-pills span {{ display: inline-block; margin: 0 12pt 12pt 0; font-size: 24pt; font-weight: 700; color: #E0F2FE; background: rgba(15,23,42,0.92); border: 2pt solid rgba(56,189,248,0.55); padding: 10pt 26pt; border-radius: 99px; }}
  .r-url {{ font-size: 46pt; font-weight: 700; color: #38BDF8; margin-top: 0.55in; }}
</style></head><body>
<div class="runner">
  <div class="r-bg"></div><div class="r-top"></div><div class="r-bot"></div>
  <table class="r-tbl"><tr><td>
    <div>{emb}</div>
    <div class="r-name">{esc(b["name"])}</div>
    <div class="r-tag">{esc(tr["tagline"])}</div>
    <div class="r-pills">{pills}</div>
    <div class="r-url mono">{esc(b["website_display"])}</div>
  </td></tr></table>
  {_proof_overlay_html(proof_guides)}
</div></body></html>"""


def build_trifold_brochure_html(
    cfg: _Config,
    crop_marks: bool,
    base_dir: Path,
    units: str = "imperial",
    proof_guides: bool = False,
) -> str:
    """Build the six-panel tri-fold brochure HTML document.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.
    crop_marks : bool
        Include printer crop marks in the page style when enabled.
    base_dir : Path
        Directory used to locate the configured source artwork.
    units : str
        Range label system, either imperial or metric.
    proof_guides : bool
        Overlay trim and safe-area guides on proofs when enabled.

    Returns
    -------
    str
        Outside and inside HTML panels in folding order.
    """
    b = cfg["brand"]
    s = cfg["slick_sheet"]
    c = cfg["contact_card"]
    tf = cfg["trifold_brochure"]
    bleed = float(tf.get("bleed_in", cfg["print_options"]["bleed_in"]))
    marks_css = "marks: crop;" if crop_marks else ""

    themes = cfg.get("graphic_themes", [])
    art_hero = (
        _artwork_data_uri(
            themes[0]["artwork"],
            base_dir,
            max_px=1800,
            quality=86,
            crop_box=themes[0].get("clean_crop"),
        )
        if len(themes) > 0
        else ""
    )
    emb = supercell_emblem_svg(size_px=52, uid="tf_emb")
    hud = radar_hud_v2_svg(width=260, height=239, uid="tf_hud", units=units)
    qr = make_qr_svg(tf["qr_url"], size_px="1.35in")

    surfaces_blocks = "".join(
        f'<div class="tf-card"><div class="tf-badge mono">{esc(sf["badge"])}</div><h4>{esc(sf["name"])}</h4><p>{esc(_apply_units(sf["desc"], units))}</p></div>'
        for sf in s["surfaces"]
    )
    specs_mini = "".join(
        f'<div class="tf-spec-row"><div class="tf-spec-k">{esc(k)}</div><div class="tf-spec-v">{esc(v)}</div></div>'
        for k, v in s["specs_table"][:6]
    )

    return f"""<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"/><style>
  @page {{ size: 11.0in 8.5in; bleed: {bleed}in; margin: 0; {marks_css} }}
  {BASE_CSS} {_proof_overlay_css(proof_guides, 0.25)}
  .tf-page {{ width: 11.0in; height: 8.48in; position: relative; overflow: hidden; background: #FFFFFF; color: #0F172A; }}
  .tf-grid {{ width: 11.0in; height: 8.48in; border-collapse: collapse; table-layout: fixed; }}
  .tf-grid td {{ vertical-align: top; width: 33.333%; height: 8.48in; position: relative; }}
  .tf-panel {{ padding: 0.34in 0.30in; height: 8.48in; }}
  .tf-divider {{ border-right: 0.6pt dashed #CBD5E1; }}
  .tf-cover {{ background: #090F1A; color: #F8FAFC; padding: 0.38in 0.32in; height: 8.48in; position: relative; overflow: hidden; }}
  .tf-cover-img {{ position: absolute; top: 0; left: 0; width: 100%; height: 100%; object-fit: cover; opacity: 0.28; }}
  .tf-cover-in {{ position: relative; }}
  .tf-kicker {{ font-size: 7.5pt; font-weight: 700; letter-spacing: 0.11em; text-transform: uppercase; color: #0369A1; margin-bottom: 6pt; }}
  .tf-h2 {{ font-size: 15pt; font-weight: 700; color: #0F172A; line-height: 1.18; margin-bottom: 10pt; }}
  .tf-p {{ font-size: 8.6pt; line-height: 1.46; color: #334155; margin-bottom: 10pt; }}
  .tf-code {{ background: #090F1A; color: #E2E8F0; border-radius: 7pt; padding: 9pt 10pt; font-size: 7.2pt; line-height: 1.48; margin-bottom: 10pt; border-left: 3pt solid #38BDF8; }}
  .tf-card {{ background: #F8FAFC; border: 0.8pt solid #CBD5E1; border-left: 3.5pt solid #0284C7; border-radius: 7pt; padding: 9pt 10pt; margin-bottom: 10pt; }}
  .tf-badge {{ display: inline-block; font-size: 6.8pt; font-weight: 700; color: #0369A1; background: #E0F2FE; padding: 2pt 7pt; border-radius: 99px; margin-bottom: 4pt; }}
  .tf-card h4 {{ font-size: 10pt; font-weight: 700; color: #0F172A; margin-bottom: 3pt; }}
  .tf-card p {{ font-size: 8.0pt; line-height: 1.40; color: #334155; }}
  .tf-spec {{ margin-bottom: 12pt; border-top: 0.6pt solid #CBD5E1; }}
  .tf-spec-row {{ display: flex; gap: 6pt; padding: 5pt 2pt; border-bottom: 0.5pt solid #E2E8F0; font-size: 7.5pt; line-height: 1.36; }}
  .tf-spec-k {{ width: 36%; flex-shrink: 0; font-weight: 700; color: #0F172A; }}
  .tf-spec-v {{ flex: 1; color: #334155; }}
  .tf-qr-box {{ background: #090F1A; color: #FFFFFF; border-radius: 10pt; padding: 14pt; text-align: center; margin: 14pt 0; border: 1.5pt solid #38BDF8; }}
  .tf-qr-plate {{ width: 1.55in; height: 1.55in; margin: 8pt auto; background: #FFFFFF; padding: 0.10in; border-radius: 8pt; }}
</style></head><body>

<!-- PAGE 1: OUTSIDE (Left: Inside Flap | Center: Back Cover | Right: Front Cover) -->
<div class="tf-page page-break">
  <table class="tf-grid"><tr>
    <td class="tf-divider"><div class="tf-panel">
      <div class="tf-kicker mono">SELF-HOSTING &amp; PRIVATE OGC</div>
      <div class="tf-h2">Bring Your Own pygeoapi or GeoServer</div>
      <p class="tf-p">GeoSweep connects directly to self-hosted OGC API - Tiles and OGC API - EDR servers over HTTPS or Tailscale MagicDNS—no proprietary cloud proxy required.</p>
      <div class="tf-code mono">
        <div style="color:#38BDF8;font-weight:700;">OGC API - TILES</div>
        GET /collections/{{id}}/tiles/WebMercatorQuad/{{z}}/{{y}}/{{x}}<br/><br/>
        <div style="color:#10B981;font-weight:700;">OGC API - EDR IDENTIFY</div>
        GET /collections/{{id}}/position?coords=POINT(lon%20lat)&amp;f=json
      </div>
      <div class="tf-card">
        <h4>Portable JSON &amp; QR Config</h4>
        <p>Export sanitized server presets (zero plaintext secrets) as JSON or QR codes. API tokens stay encrypted inside Android Keystore AES-GCM.</p>
      </div>
      <div class="tf-card" style="border-left-color:#10B981;">
        <h4>Fair-Use &amp; Safe-Mode Resilience</h4>
        <p>Per-host HTTP 429/502/503 Retry-After backoff (10 s default; 60 s after 3 IO failures), Ed25519 signed starter catalogs, and automatic 3-strike Safe-Mode Recovery.</p>
      </div>
    </div></td>

    <td class="tf-divider"><div class="tf-panel" style="background:#F8FAFC;">
      <div class="tf-kicker mono">INSTALL &amp; OPERATOR RESOURCES</div>
      <div class="tf-h2">Download GeoSweep v1.0.1</div>
      <p class="tf-p">Distributed as signed Android APKs via GitHub Releases (<span class="mono">sideload</span> flavor, continuous radar loop) with SHA-256 verification. Source code also includes the <span class="mono">play</span> flavor (park-gated car animation).</p>
      <div class="tf-qr-box">
        <div class="mono" style="font-size:8pt;color:#10B981;font-weight:700;letter-spacing:0.1em;">SCAN FOR APK &amp; DOCS</div>
        <div class="tf-qr-plate">{qr}</div>
        <div class="mono" style="font-size:9pt;color:#38BDF8;font-weight:700;">{esc(b["website_display"])}/beta.html</div>
      </div>
      <p class="tf-p mono" style="font-size:7.8pt;"><strong>Contact:</strong> {esc(c["name"])}<br/><strong>Email:</strong> {esc(b["support_email"])}<br/><strong>Web:</strong> {esc(b["website_display"])}<br/><strong>Code:</strong> {esc(b["github_url"].replace("https://", ""))}<br/><strong>License:</strong> {esc(b["license"])}</p>
      <p style="font-size:6.8pt;color:#64748B;line-height:1.38;border-top:0.5pt solid #CBD5E1;padding-top:7pt;">Situational awareness only; not a substitute for official NOAA/NWS warnings or life-safety alerts. {esc(b["attribution"])}.</p>
    </div></td>

    <td><div class="tf-cover">
      <img class="tf-cover-img" src="{art_hero}" alt="" />
      <div class="tf-cover-in">
        <div style="display:flex;align-items:center;gap:10pt;margin-bottom:0.24in;">{emb}<div><div style="font-size:21pt;font-weight:700;color:#FFFFFF;">{esc(b["name"])}</div><div class="mono" style="font-size:7.8pt;color:#38BDF8;font-weight:700;">{esc(b["version"])} &bull; {esc(b["app_id"])}</div></div></div>
        <div class="mono" style="font-size:7.6pt;font-weight:700;color:#10B981;letter-spacing:0.11em;margin-bottom:8pt;">{esc(tf["cover_eyebrow"])}</div>
        <div style="font-size:21pt;font-weight:700;line-height:1.12;color:#FFFFFF;margin-bottom:10pt;">{esc(tf["cover_headline"])}</div>
        <p style="font-size:8.8pt;line-height:1.45;color:#E2E8F0;margin-bottom:0.22in;">{esc(tf["cover_sub"])}</p>
        <div style="text-align:center;margin-bottom:0.22in;">{hud}</div>
        <div class="mono" style="font-size:8.4pt;font-weight:700;color:#38BDF8;text-align:center;border-top:0.6pt solid rgba(56,189,248,0.35);padding-top:8pt;">Zero Ad SDKs &bull; Open OGC &bull; {esc(b["website_display"])}</div>
      </div>
    </div></td>
  </tr></table>{_proof_overlay_html(proof_guides)}
</div>

<!-- PAGE 2: INSIDE (3 Balanced Panels) -->
<div class="tf-page">
  <table class="tf-grid"><tr>
    <td class="tf-divider"><div class="tf-panel">
      <div class="tf-kicker mono">THREE UNIFIED SURFACES</div>
      <div class="tf-h2">Phone, Widget, and Car Dash</div>
      {surfaces_blocks}
    </div></td>

    <td class="tf-divider"><div class="tf-panel">
      <div class="tf-kicker mono">TECHNICAL SPECIFICATIONS</div>
      <div class="tf-h2">Open Standards &amp; Offline Quotas</div>
      <div class="tf-spec">{specs_mini}</div>
      <div class="tf-card" style="border-left-color:#10B981;">
        <h4>Colorblind-Safe (Okabe-Ito CUD)</h4>
        <p>Built-in Color Universal Design radar ramp paired with distinct solid, dashed, and dotted geodesic range rings for high-contrast field legibility.</p>
      </div>
      <div class="tf-card">
        <h4>Local-First Privacy Guarantee</h4>
        <p>Zero ad SDKs, zero analytics SDKs, on-device GPS, and opt-in local RFC 8142 <span class="mono">.geojsonl</span> drive tracks excluded from cloud backup.</p>
      </div>
    </div></td>

    <td><div class="tf-panel" style="background:#F8FAFC;">
      <div class="tf-kicker mono">BUILT FOR OPERATORS</div>
      <div class="tf-h2">Who Uses GeoSweep?</div>
      {"".join(f'<div class="tf-card"><h4>{esc(a["title"])}</h4><p>{esc(a["body"])}</p></div>' for a in s["audiences"])}
      <div style="margin-top:14pt;background:#090F1A;color:#F8FAFC;border-radius:8pt;padding:10pt 12pt;">
        <div class="mono" style="font-size:7.5pt;color:#38BDF8;font-weight:700;margin-bottom:4pt;">STARTER PUBLIC FEEDS</div>
        <div style="font-size:7.8pt;line-height:1.45;color:#CBD5E1;">IEM NEXRAD N0Q (5-min UTC) &bull; NOAA GOES-East IR &bull; OpenFreeMap &amp; VersaTiles vector basemaps.</div>
      </div>
    </div></td>
  </tr></table>{_proof_overlay_html(proof_guides)}
</div></body></html>"""


def build_v24_extra_svgs(cfg: _Config, svg_dir: Path, units: str = "imperial") -> list[Path]:
    """Write SVG assets for the sticker, QR standee, and table runner.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.
    svg_dir : Path
        Directory for generated vector files.
    units : str
        Range label system, either imperial or metric.

    Returns
    -------
    list[Path]
        Paths to the additional booth graphics written to the SVG directory.
    """
    svg_dir.mkdir(parents=True, exist_ok=True)
    b = cfg["brand"]
    qs = cfg["qr_standee"]
    tr = cfg["table_runner"]
    extra: list[Path] = []

    def write_svg(name: str, content: str) -> None:
        """Save a standalone SVG and record its path for the catalog.

        Parameters
        ----------
        name : str
            Filename relative to the SVG output directory.
        content : str
            Complete SVG text to write as UTF-8.
        """
        path = svg_dir / name
        path.write_text(content, encoding="utf-8")
        extra.append(path)
        print(f"Generated SVG: {path} ({path.stat().st_size:,} bytes)")

    # 1. Die-Cut 3"x3" Sticker SVG with explicit CutContour die-line layer
    emb_s = supercell_emblem_svg(760, "stk_svg", True).replace("<svg ", '<svg x="70" y="70" ')
    write_svg(
        "GeoSweep_Sticker_DieCut_3x3_CutContour_v2.4.svg",
        f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 900 900" width="900" height="900">
  <title>GeoSweep Supercell v2 3x3 Die-Cut Vinyl Sticker with CutContour</title>
  <rect width="900" height="900" fill="none"/>
  <g id="Artwork">{emb_s}</g>
  <g id="CutContour">
    <rect x="40" y="40" width="820" height="820" rx="180" fill="none" stroke="#EC008C" stroke-width="4"/>
  </g>
</svg>""",
    )

    # 2. 5"x7" Tabletop QR Standee SVG
    emb_q = supercell_emblem_svg(160, "qst_svg", True).replace("<svg ", '<svg x="420" y="70" ')
    qr_q = make_qr_group_svg(qs["qr_url"], x=275, y=620, size=450)
    write_svg(
        "GeoSweep_Tabletop_QR_Standee_5x7_v2.4.svg",
        f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1000 1400" width="1000" height="1400">
  <defs>
    <linearGradient id="qs_bar" x1="0" y1="0" x2="1" y2="0"><stop offset="0%" stop-color="#0284C7"/><stop offset="50%" stop-color="#38BDF8"/><stop offset="100%" stop-color="#10B981"/></linearGradient>
  </defs>
  <rect width="1000" height="1400" fill="#090F1A"/>
  <rect width="1000" height="22" fill="url(#qs_bar)"/>
  {emb_q}
  <text x="500" y="295" text-anchor="middle" fill="#FFFFFF" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="68" font-weight="700">{esc(b["name"])}</text>
  <text x="500" y="360" text-anchor="middle" fill="#10B981" font-family="JetBrains Mono, Consolas, monospace" font-size="26" font-weight="700" letter-spacing="4">{esc(qs["kicker"])}</text>
  <text x="500" y="445" text-anchor="middle" fill="#FFFFFF" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="58" font-weight="700">{esc(qs["headline"])}</text>
  <text x="500" y="510" text-anchor="middle" fill="#CBD5E1" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="26">Live 6-hour radar, geodesic rings &amp; Android Auto</text>
  <rect x="245" y="590" width="510" height="510" rx="28" fill="#FFFFFF" stroke="#38BDF8" stroke-width="6"/>
  {qr_q}
  <text x="500" y="1185" text-anchor="middle" fill="#38BDF8" font-family="JetBrains Mono, Consolas, monospace" font-size="36" font-weight="700">{esc(b["website_display"])}/beta.html</text>
  <text x="500" y="1260" text-anchor="middle" fill="#94A3B8" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="24">Zero Ad SDKs • Open OGC Standards • Android 8.0+</text>
</svg>""",
    )

    # 3. Booth Table Runner Front Panel SVG
    emb_r = supercell_emblem_svg(320, "tr_svg", True).replace("<svg ", '<svg x="590" y="130" ')
    write_svg(
        "GeoSweep_Table_Runner_Front_v2.4.svg",
        f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1500 1200" width="1500" height="1200">
  <defs>
    <linearGradient id="tr_bar" x1="0" y1="0" x2="1" y2="0"><stop offset="0%" stop-color="#0284C7"/><stop offset="50%" stop-color="#38BDF8"/><stop offset="100%" stop-color="#10B981"/></linearGradient>
  </defs>
  <rect width="1500" height="1200" fill="#090F1A"/>
  <rect width="1500" height="24" fill="url(#tr_bar)"/>
  <rect y="1176" width="1500" height="24" fill="url(#tr_bar)"/>
  {emb_r}
  <text x="750" y="610" text-anchor="middle" fill="#FFFFFF" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="146" font-weight="700">{esc(b["name"])}</text>
  <text x="750" y="715" text-anchor="middle" fill="#CBD5E1" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="46">{esc(tr["tagline"])}</text>
  <text x="750" y="845" text-anchor="middle" fill="#E0F2FE" font-family="Inter, Roboto, Google Sans, Segoe UI, Arial, sans-serif" font-size="32" font-weight="700">Android Phone  •  Glance Widget  •  Android Auto  •  Zero Ad SDKs</text>
  <text x="750" y="1020" text-anchor="middle" fill="#38BDF8" font-family="JetBrains Mono, Consolas, monospace" font-size="64" font-weight="700">{esc(b["website_display"])}</text>
</svg>""",
    )
    return extra


def build_print_media_js() -> str:
    """Return the external JavaScript for the print media catalog.

    Returns
    -------
    str
        JavaScript source for theme selection and catalog interactions.
    """
    return """(function () {
  "use strict";
  var root = document.documentElement;
  var saved = null;
  try { saved = localStorage.getItem("geosweep-theme"); } catch (e) {}
  if (saved === "day") root.setAttribute("data-theme", "day");

  var themeBtn = document.getElementById("theme-toggle");
  if (themeBtn && !themeBtn.dataset.bound) {
    themeBtn.dataset.bound = "1";
    themeBtn.addEventListener("click", function () {
      var isDay = root.getAttribute("data-theme") === "day";
      if (isDay) {
        root.removeAttribute("data-theme");
        try { localStorage.setItem("geosweep-theme", "night"); } catch (e) {}
      } else {
        root.setAttribute("data-theme", "day");
        try { localStorage.setItem("geosweep-theme", "day"); } catch (e) {}
      }
    });
  }

  var menuBtn = document.getElementById("mobile-menu-toggle");
  var nav = document.getElementById("primary-nav");
  if (menuBtn && nav) {
    menuBtn.addEventListener("click", function () {
      var open = nav.classList.toggle("open");
      menuBtn.setAttribute("aria-expanded", open ? "true" : "false");
    });
  }

  var filterBtns = document.querySelectorAll(".filter-btn");
  var rows = document.querySelectorAll("#manifest-table tbody tr");
  var filterStatus = document.getElementById("filter-status");
  filterBtns.forEach(function (btn) {
    btn.addEventListener("click", function () {
      var target = btn.getAttribute("data-filter");
      filterBtns.forEach(function (b) { b.setAttribute("aria-pressed", b === btn ? "true" : "false"); });
      var visible = 0;
      rows.forEach(function (row) {
        var show = target === "all" || row.getAttribute("data-fmt") === target;
        row.style.display = show ? "" : "none";
        if (show) visible += 1;
      });
      if (filterStatus) {
        filterStatus.textContent = "Showing " + visible + " " + (target === "all" ? "verified assets." : target.toUpperCase() + " assets.");
      }
    });
  });

  var toast = document.getElementById("copy-toast");
  document.querySelectorAll("[data-copy]").forEach(function (el) {
    el.addEventListener("click", function () {
      var val = el.getAttribute("data-copy");
      if (navigator.clipboard && navigator.clipboard.writeText) {
        navigator.clipboard.writeText(val).catch(function () {});
      }
      var orig = el.textContent;
      if (el.classList.contains("copy-mini-btn") || el.classList.contains("code-copy-btn")) {
        el.textContent = "Copied";
        setTimeout(function () { el.textContent = orig; }, 1400);
      }
      if (toast) {
        toast.textContent = "Copied to clipboard: " + (val.length > 52 ? val.slice(0, 52) + "..." : val);
      }
    });
  });
})();
"""


def build_press_kit_snippet(cfg: _Config, pdf_count: int, svg_count: int, png_count: int) -> str:
    """Build the print media callout snippet for the press kit.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.
    pdf_count : int
        Number of PDF downloads listed for the build.
    svg_count : int
        Number of vector downloads listed for the build.
    png_count : int
        Number of raster previews listed for the build.

    Returns
    -------
    str
        HTML section linking the catalog and its downloadable manifest.
    """
    w = cfg["website_integration"]
    base_url = w["base_download_path"]
    return f"""<!-- Drop-in Print & Trade-Show Media Callout for site/press-kit.html -->
<section id="print-media-suite" class="section" aria-labelledby="pm-suite-heading">
  <div class="container">
    <div class="section-head">
      <div class="eyebrow tnum">PRINT, BOOTH &amp; PRESS COLLATERAL &bull; v2.4</div>
      <h2 id="pm-suite-heading">Print-Ready Brand, Handout &amp; Trade-Show Media Pack</h2>
      <p>Press-calibrated PDFs ({pdf_count}), editable vector SVGs ({svg_count}), and high-resolution PNG previews ({png_count}) covering postcards, 2-page slick sheets, 6-panel tri-fold brochures, Night/Daylight contact cards, 18&Prime;&times;24&Prime; posters, 16:9 tabletop &amp; 33.5&Prime;&times;80&Prime; pull-up banners, 5&Prime;&times;7&Prime; QR standees, die-cut CutContour stickers, and table runners.</p>
    </div>
    <div class="hero-actions">
      <a class="btn btn-primary" href="./print-media.html">Open Full Print Media Catalog &rarr;</a>
      <a class="btn btn-secondary" href="{esc(base_url)}GeoSweep_Print_Media_Pack_v2.4.zip" download>Download Complete Pack v2.4 (.zip)</a>
      <a class="btn btn-secondary" href="{esc(base_url)}print-media-manifest.json" download>SHA-256 Manifest (.json)</a>
    </div>
  </div>
</section>
"""


def build_v24_site_page(
    cfg: _Config,
    manifest: _Manifest,
    pdf_count: int,
    svg_count: int,
    png_count: int,
) -> str:
    """Build the current print media page with v2.4 assets and booth collateral.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.
    manifest : _Manifest
        Asset records, publication metadata, and file counts for this build.
    pdf_count : int
        Number of PDF downloads listed for the build.
    svg_count : int
        Number of vector downloads listed for the build.
    png_count : int
        Number of raster previews listed for the build.

    Returns
    -------
    str
        Catalog HTML with updated asset counts and graphic theme previews.
    """
    base_url = cfg["website_integration"]["base_download_path"]
    page = build_standalone_print_media_page(cfg, manifest)

    # 1. Enforce strict CSP (remove 'unsafe-inline' from script-src and replace inline <script> with external print-media.js)
    page = page.replace(
        "script-src 'self' 'unsafe-inline' https://static.cloudflareinsights.com;",
        "script-src 'self' https://static.cloudflareinsights.com;",
    )
    inline_start = page.find("  <script>\n    (function () {")
    inline_end = page.find("  </script>\n  <!-- Cloudflare Web Analytics -->")
    if inline_start != -1 and inline_end != -1:
        page = (
            page[:inline_start]
            + '  <script src="./print-media.js" defer></script>\n'
            + page[inline_end + len("  </script>\n") :]
        )

    # 2. Fix all v2 -> v2.4 links & hero metrics
    page = page.replace("GeoSweep_Print_Media_Pack_v2.zip", "GeoSweep_Print_Media_Pack_v2.4.zip")
    page = page.replace(
        "GeoSweep_Postcard_6x4_PrintReady_v2.pdf", "pdf/GeoSweep_Postcard_6x4_PrintReady_v2.4.pdf"
    )
    page = page.replace(
        "GeoSweep_SlickSheet_OnePager_8.5x11_v2.pdf",
        "pdf/GeoSweep_SlickSheet_OnePager_8.5x11_v2.4.pdf",
    )
    page = page.replace(
        "GeoSweep_ContactCards_3.5x2_PrintReady_v2.pdf",
        "pdf/GeoSweep_ContactCards_3.5x2_PrintReady_v2.4.pdf",
    )
    page = page.replace(
        "GeoSweep_ContactCards_10Up_LetterSheet_v2.pdf",
        "pdf/GeoSweep_ContactCards_10Up_LetterSheet_v2.4.pdf",
    )
    page = page.replace(
        "GeoSweep_Print_Brand_Guide_and_Specs_v2.pdf",
        "pdf/GeoSweep_Print_Brand_Guide_and_Specs_v2.4.pdf",
    )
    page = page.replace(
        '<div class="metric-val tnum">5</div><div class="metric-lbl">Press-Ready PDFs</div>',
        f'<div class="metric-val tnum">{pdf_count}</div><div class="metric-lbl">Press-Ready PDFs</div>',
    )
    page = page.replace(
        '<div class="metric-val tnum">7</div><div class="metric-lbl">Vector SVGs</div>',
        f'<div class="metric-val tnum">{svg_count}</div><div class="metric-lbl">Vector SVGs</div>',
    )
    page = page.replace(
        '<div class="metric-val tnum">10</div><div class="metric-lbl">300 DPI PNGs</div>',
        f'<div class="metric-val tnum">{png_count}</div><div class="metric-lbl">High-Res PNGs</div>',
    )
    page = page.replace("Print PDFs (5)", f"Print PDFs ({pdf_count})")
    page = page.replace("Vector SVGs (7)", f"Vector SVGs ({svg_count})")
    page = page.replace("300 DPI PNGs (10)", f"High-Res PNGs ({png_count})")

    # 3. Inject Trade-Show Booth, Swag & Visual Editions showcase right before Calibrated Brand Palette
    booth_cards = [
        (
            "18&Prime; &times; 24&Prime; Portrait",
            "Night HUD Conference Poster",
            "Full-bleed avionics trade-show poster with vector Night HUD instrument, KPI strip, OGC endpoints, and 2.76&Prime; GitHub Releases QR plate.",
            "png/GeoSweep_Conference_Poster_18x24_150dpi_v2.4.png",
            "GeoSweep_Conference_Poster_18x24_v2.4.pdf",
            None,
        ),
        (
            "18&Prime; &times; 24&Prime; Daylight",
            "Daylight &amp; CUD Conference Poster",
            "High-contrast white-background poster featuring GeoSweep&apos;s Daylight palette and Okabe-Ito Colorblind-Safe reflectivity ramp for bright halls and low-ink plotting.",
            "png/GeoSweep_Conference_Poster_Daylight_18x24_150dpi_v2.4.png",
            "GeoSweep_Conference_Poster_Daylight_18x24_v2.4.pdf",
            None,
        ),
        (
            "32&Prime; &times; 18&Prime; (16:9)",
            "16:9 Tabletop Booth Banner",
            "Widescreen 3-column booth banner with vector Night HUD, clean-crop mode strip, and distance-scannable 4.56&Prime; QR card. Scales to 48&Prime;&times;27&Prime;.",
            "png/GeoSweep_Tabletop_Banner_16x9_32x18_150dpi_v2.4.png",
            "GeoSweep_Tabletop_Banner_16x9_32x18_v2.4.pdf",
            None,
        ),
        (
            "33.5&Prime; &times; 80&Prime; Floor",
            "Retractable Pull-Up Standee",
            "Full-height floor standee with eye-level radar instrument, 3 surface blocks, giant chest-height QR plate, and a 6&Prime; roller-safe bottom leader.",
            "png/GeoSweep_PullUp_Banner_33.5x80_72dpi_v2.4.png",
            "GeoSweep_PullUp_Banner_33.5x80_v2.4.pdf",
            None,
        ),
        (
            "11&Prime; &times; 8.5&Prime; (6-Panel)",
            "Tri-Fold Operator Brochure",
            "Double-sided letter-fold leave-behind covering Phone HUD, Glance Widgets, Android Auto coexistence, self-hosting pygeoapi over Tailscale, and offline quotas.",
            "png/GeoSweep_Trifold_Brochure_Outside_300dpi_v2.4.png",
            "GeoSweep_Trifold_Brochure_8.5x11_v2.4.pdf",
            None,
        ),
        (
            "5&Prime; &times; 7&Prime; Counter Card",
            "Tabletop QR Standee (Night &amp; Day)",
            "Two-sided counter tent / acrylic frame insert focused on instant GitHub Releases APK download QR scanning.",
            "png/GeoSweep_Tabletop_QR_Standee_Night_300dpi_v2.4.png",
            "GeoSweep_Tabletop_QR_Standee_5x7_v2.4.pdf",
            "svg/GeoSweep_Tabletop_QR_Standee_5x7_v2.4.svg",
        ),
        (
            "3&Prime; &times; 3&Prime; + 6-Up Sheet",
            "Die-Cut Supercell v2 Vinyl Sticker",
            "Weatherproof matte vinyl sticker with magenta CutContour vector die-line plus a 6-up US Letter kiss-cut sheet.",
            "png/GeoSweep_Sticker_DieCut_3x3_300dpi_v2.4.png",
            "GeoSweep_Sticker_DieCut_3x3_v2.4.pdf",
            "svg/GeoSweep_Sticker_DieCut_3x3_CutContour_v2.4.svg",
        ),
        (
            "30&Prime; &times; 24&Prime; Drape",
            "Booth Table Runner Front Panel",
            "Centered Supercell v2 emblem, wordmark, proof pills, and geosweep.app URL for 6 ft or 8 ft conference table drapes.",
            "png/GeoSweep_Table_Runner_30x24_150dpi_v2.4.png",
            "GeoSweep_Table_Runner_30x24_v2.4.pdf",
            "svg/GeoSweep_Table_Runner_Front_v2.4.svg",
        ),
    ]

    booth_html = []
    for pill, title, desc, img_rel, pdf_name, svg_rel in booth_cards:
        svg_btn = (
            f'<a class="btn btn-secondary btn-sm" href="{esc(base_url)}{esc(svg_rel)}" download>Vector SVG</a>'
            if svg_rel
            else ""
        )
        booth_html.append(
            f'<article class="deliv-card" style="padding:0;overflow:hidden;">'
            f'<div style="background:#090F1A;border-bottom:1px solid var(--border);height:210px;display:flex;align-items:center;justify-content:center;overflow:hidden;">'
            f'<img src="{esc(base_url)}{esc(img_rel)}" alt="{esc(title)} preview" style="max-width:100%;max-height:100%;object-fit:contain;display:block;" loading="lazy" /></div>'
            f'<div style="padding:18px;display:flex;flex-direction:column;gap:10px;flex:1;justify-content:space-between;">'
            f'<div><div class="deliv-top"><span class="spec-pill tnum">{pill}</span><span class="fmt-list tnum">PDF &bull; PNG{" &bull; SVG" if svg_rel else ""}</span></div>'
            f'<h3 style="margin-top:8px;">{title}</h3><p style="margin-top:6px;">{desc}</p></div>'
            f'<div class="deliv-actions">'
            f'<a class="btn btn-primary btn-sm" href="{esc(base_url)}pdf/{esc(pdf_name)}" download>Print PDF</a>'
            f"{svg_btn}"
            f'<a class="btn btn-secondary btn-sm" href="{esc(base_url)}{esc(img_rel)}" download>Preview PNG</a>'
            f"</div></div></article>"
        )

    gallery_cards = []
    for theme in cfg.get("graphic_themes", []):
        art_file = Path(theme["artwork"]).name
        pdf_file = f"GeoSweep_Postcard_{theme['slug']}_6x4_v2.4.pdf"
        gallery_cards.append(
            f'<article class="deliv-card" style="padding:0;overflow:hidden;">'
            f'<img src="{esc(base_url)}artwork/{esc(art_file)}" alt="{esc(theme["title"])} — {esc(theme["subtitle"])}" style="width:100%;aspect-ratio:3/2;object-fit:cover;display:block;border-bottom:1px solid var(--border);" loading="lazy" />'
            f'<div style="padding:18px;display:flex;flex-direction:column;gap:10px;">'
            f'<div class="deliv-top"><span class="spec-pill tnum">6&Prime; &times; 4&Prime; Full Bleed</span><span class="fmt-list tnum">PDF &bull; 300+ DPI JPG</span></div>'
            f"<h3>{esc(theme['title'])}</h3>"
            f"<p>{esc(theme['subtitle'])}</p>"
            f'<div class="deliv-actions">'
            f'<a class="btn btn-primary btn-sm" href="{esc(base_url)}pdf/{esc(pdf_file)}" download>Postcard PDF</a>'
            f'<a class="btn btn-secondary btn-sm" href="{esc(base_url)}artwork/{esc(art_file)}" download>Full-Res Artwork</a>'
            f"</div></div></article>"
        )

    extra_sections = f"""
    <!-- TRADE-SHOW, BOOTH & SWAG COLLATERAL -->
    <section id="booth-swag" class="section">
      <div class="container">
        <div class="section-head">
          <div class="eyebrow tnum">Trade-Show, Conference &amp; Community Swag &bull; v2.4</div>
          <h2>Conference Displays, Brochures &amp; Swag</h2>
          <p>Large-format booth displays, 6-panel tri-fold brochures, counter QR standees, CutContour die-cut stickers, and table runners—calibrated for commercial printing with 0.125&Prime; full bleed and crop marks.</p>
        </div>
        <div class="deliverable-grid">{"".join(booth_html)}</div>
      </div>
    </section>

    <!-- GRAPHICS-HEAVY VISUAL EDITIONS -->
    <section id="graphics-editions" class="section">
      <div class="container">
        <div class="section-head">
          <div class="eyebrow tnum">Zero-Whitespace Visual Editions &bull; v2.4</div>
          <h2>Graphics-Heavy Postcards, Cards &amp; Dark Slick Sheet</h2>
          <p>Edge-to-edge themed visual editions with text-free cropped backgrounds, calibrated contrast halos, and symmetrically centered QR plates.</p>
        </div>
        <div class="deliverable-grid">{"".join(gallery_cards)}</div>
        <div class="contact-highlight" style="margin-top:20px;">
          <div>
            <h3 style="margin:0;font-size:1.05rem;">Graphics-Heavy Slick Sheet &amp; 4-Style Contact Cards</h3>
            <p style="margin:4px 0 0;font-size:0.86rem;color:var(--text-secondary);">Zero-whitespace Dark Avionics 2-page US Letter slick sheet and 8-page 4-style contact card pack.</p>
          </div>
          <div class="deliv-actions">
            <a class="btn btn-primary btn-sm" href="{esc(base_url)}GeoSweep_SlickSheet_GraphicsEdition_8.5x11_v2.4.pdf" download>Graphics Slick Sheet PDF</a>
            <a class="btn btn-secondary btn-sm" href="{esc(base_url)}GeoSweep_ContactCards_GraphicsEditions_3.5x2_v2.4.pdf" download>4-Style Contact Cards PDF</a>
          </div>
        </div>
      </div>
    </section>
"""
    page = page.replace(
        "<!-- CALIBRATED BRAND PALETTE -->",
        extra_sections + "\n    <!-- CALIBRATED BRAND PALETTE -->",
        1,
    )

    # 4. Expand HTML Print Specifications Table with all 7 new large-format / booth deliverables
    old_specs_tail = '<tr><td><strong>10-Up Office Sheet (Duplex)</strong></td><td class="tnum">8.5&Prime; &times; 11.0&Prime;</td><td class="tnum">No bleed (cut marks)</td><td class="tnum">0.45&Prime; / 0.75&Prime;</td><td>80–110 lb White Cardstock, 100% Actual Size, Flip on Long Edge duplexing.</td></tr>'
    new_specs_tail = (
        old_specs_tail
        + """
              <tr><td><strong>Tri-Fold Brochure (6-Panel)</strong></td><td class="tnum">11.0&Prime; &times; 8.5&Prime;</td><td class="tnum">11.25&Prime; &times; 8.75&Prime;</td><td class="tnum">10.5&Prime; &times; 8.0&Prime;</td><td>100 lb Matte/Gloss Text; standard letter C-fold (3.67&Prime; panels).</td></tr>
              <tr><td><strong>QR Counter Standee (Night &amp; Day)</strong></td><td class="tnum">5.0&Prime; &times; 7.0&Prime;</td><td class="tnum">5.25&Prime; &times; 7.25&Prime;</td><td class="tnum">4.5&Prime; &times; 6.5&Prime;</td><td>16 pt Matte Cover or 5&Prime;&times;7&Prime; acrylic counter frame.</td></tr>
              <tr><td><strong>Die-Cut Vinyl Sticker (+ 6-Up)</strong></td><td class="tnum">3.0&Prime; &times; 3.0&Prime;</td><td class="tnum">3.25&Prime; &times; 3.25&Prime;</td><td class="tnum">2.65&Prime; &times; 2.65&Prime;</td><td>Weatherproof matte vinyl with spot <code>CutContour</code> vector die-line.</td></tr>
              <tr><td><strong>Conference Posters (Night &amp; Daylight)</strong></td><td class="tnum">18.0&Prime; &times; 24.0&Prime;</td><td class="tnum">18.25&Prime; &times; 24.25&Prime;</td><td class="tnum">17.0&Prime; &times; 23.0&Prime;</td><td>100 lb Matte Poster or 10 mil Satin Photo; mount on 3/16&Prime; foam core.</td></tr>
              <tr><td><strong>Tabletop Banner (16:9 Widescreen)</strong></td><td class="tnum">32.0&Prime; &times; 18.0&Prime;</td><td class="tnum">32.25&Prime; &times; 18.25&Prime;</td><td class="tnum">30.5&Prime; &times; 16.5&Prime;</td><td>13 oz Matte Curl-Free Vinyl or Tension Fabric; scales to 48&Prime;&times;27&Prime;.</td></tr>
              <tr><td><strong>Retractable Pull-Up Standee</strong></td><td class="tnum">33.5&Prime; &times; 80.0&Prime;</td><td class="tnum">33.75&Prime; &times; 80.25&Prime;</td><td class="tnum">6&Prime; bottom leader</td><td>13 oz No-Curl Grey-Back Vinyl; bottom 6&Prime; reserved for roller clamp.</td></tr>
              <tr><td><strong>Booth Table Runner Front Panel</strong></td><td class="tnum">30.0&Prime; &times; 24.0&Prime;</td><td class="tnum">30.25&Prime; &times; 24.25&Prime;</td><td class="tnum">28.0&Prime; &times; 22.0&Prime;</td><td>Polyester twill dye-sublimation drape for 6 ft or 8 ft tables.</td></tr>"""
    )
    page = page.replace(old_specs_tail, new_specs_tail, 1)

    return page


# ---------------------------------------------------------------------------
# V2.4.1 ALL-IN-ONE CAPABILITIES: DOCS (.MD), --INIT-CONFIG, --ZIP, --CMYK
# ---------------------------------------------------------------------------

DEFAULT_CONFIG_V24: _Config = {
    "schema_version": "2.4.0",
    "brand": {
        "name": "GeoSweep",
        "tagline": "Live weather radar and storm distance rings—on your phone, home screen, and car dash.",
        "short_tagline": "Instrument-grade live radar & open OGC maps.",
        "version": "v1.0.1",
        "app_id": "app.geosweep",
        "license": "PolyForm Noncommercial 1.0.0",
        "website": "https://geosweep.app",
        "website_display": "geosweep.app",
        "beta_url": "https://geosweep.app/beta.html",
        "press_kit_url": "https://geosweep.app/press-kit.html",
        "print_media_url": "https://geosweep.app/print-media.html",
        "github_url": "https://github.com/BDMGEO/GeoSweep",
        "support_email": "support@geosweep.app",
        "security_email": "security@geosweep.app",
        "attribution": "Map data © OpenStreetMap contributors • NEXRAD & GOES-East via IEM",
    },
    "contact_card": {
        "name": "Bradley D. Macpherson",
        "title": "Creator & Geospatial Engineer",
        "organization": "GeoSweep",
        "email": "support@geosweep.app",
        "website": "geosweep.app",
        "github": "github.com/BDMGEO/GeoSweep",
        "location": "Delaware, USA",
        "qr_url": "https://geosweep.app/beta.html",
        "qr_label": "Scan for APK & Docs",
    },
    "postcard": {
        "eyebrow": "ANDROID PHONE • GLANCE WIDGET • ANDROID AUTO",
        "headline": "Live weather radar and storm distance rings.",
        "subheadline": "Track approaching storms with 6-hour radar playback, true 1 mi, 2.5 mi, and 5 mi geodesic range rings, and zero ad trackers—built on MapLibre Native and open OGC standards.",
        "proof_pills": ["Zero Ad SDKs", "6-Hour Playback", "OGC Open Standards"],
        "back_heading": "Built for Storm Trackers, Commuters, and GIS Operators",
        "back_bullets": [
            "Three Unified Surfaces: Native Android Night/Daylight HUD, responsive Jetpack Glance widgets (110×110 to 250×220 dp), and passive Android Auto coexistence alongside Google Maps or Waze.",
            "Open Geospatial Standards: Stream NOAA/IEM NEXRAD, GOES-East IR, or self-hosted OGC API - Tiles and OGC API - EDR servers over HTTPS or Tailscale MagicDNS.",
            "Field & Offline Resilient: Persistent offline vector basemaps (up to 8 regions / 256 MiB / 20,000 tiles), Colorblind-Safe (CUD) palette, and 3-strike Safe-Mode Recovery.",
            "Local-First Privacy: Zero ad or analytics SDKs, on-device GPS, Android Keystore AES-GCM credentials, and opt-in local RFC 8142 .geojsonl tracks.",
        ],
        "cta_title": "Download GeoSweep v1.0.1",
        "cta_subtitle": "Scan for GitHub Releases APK downloads, SHA-256 verification, and operator docs.",
        "qr_url": "https://geosweep.app/beta.html",
        "return_address": [
            "Bradley D. Macpherson • GeoSweep",
            "geosweep.app",
            "support@geosweep.app",
        ],
    },
    "slick_sheet": {
        "eyebrow": "NATIVE ANDROID • JETPACK GLANCE WIDGET • ANDROID AUTO",
        "headline": "Instrument-Grade Live Radar & Open OGC Mapping",
        "lead": "GeoSweep replaces ad-heavy consumer weather silos with a calm, local-first geospatial HUD built on MapLibre Native 13.8.1, OGC API - Tiles, and OGC API - EDR. Track approaching storms with 6-hour playback and true 1 mi, 2.5 mi, and 5 mi WGS84 distance rings—without sacrificing turn-by-turn navigation or privacy.",
        "metrics": [
            {"value": "3", "label": "Unified Surfaces"},
            {"value": "6 hr", "label": "IEM N0Q Playback"},
            {"value": "0", "label": "Ad / Tracker SDKs"},
            {"value": "1 / 2.5 / 5 mi", "label": "WGS84 Range Rings"},
        ],
        "surfaces": [
            {
                "name": "Android Mobile HUD",
                "badge": "MapLibre Native 13.8.1",
                "desc": "Full-bleed Night HUD and Daylight modes, 6-hour temporal scrubber with >= 10 min STALE alerts, explicit-only OGC API - EDR point identify, and Colorblind-Safe (Okabe-Ito CUD) reflectivity palettes.",
            },
            {
                "name": "Android Auto Coexistence",
                "badge": "Car App Library 1.7.0",
                "desc": "Passive WEATHER category (MapWithContentTemplate) runs side-by-side in Coolwalk without cancelling turn-by-turn routes in Google Maps or Waze. Dual flavors: sideload (continuous loop) and play source flavor (park-gated >= 0.5 m/s).",
            },
            {
                "name": "Jetpack Glance Widgets",
                "badge": "SizeMode.Responsive",
                "desc": "Full-bleed home-screen radar snapshots (110×110 to 250×220 dp) with interactive LIVE / PAUSED / STALE status pill, preview-map config, and offline fallback.",
            },
        ],
        "specs_table": [
            [
                "Tile Protocol",
                "OGC API - Tiles (WebMercatorQuad {z}/{y}/{x}) and IEM WMS-T 5-min UTC radar",
            ],
            [
                "Telemetry Protocol",
                "OGC API - EDR Point Identify (CRS84 POINT(lon lat), f=json / CoverageJSON)",
            ],
            ["Starter Basemaps", "OpenFreeMap vector primary with automatic VersaTiles failover"],
            [
                "Offline Basemaps",
                "Up to 8 saved regions, 256 MiB / 20,000 tiles cap, isolated from ephemeral radar cache",
            ],
            [
                "Security & Privacy",
                "Zero ad/analytics SDKs, Android Keystore AES-GCM auth, Ed25519 signed starter catalogs",
            ],
            [
                "Field Resilience",
                "HTTP 429/502/503 Fair-Use Backoff, redacted diagnostic logs, 3-strike Safe-Mode Recovery",
            ],
            [
                "Distribution Tracks",
                "GitHub Releases signed APK (sideload flavor, continuous radar); play source flavor (park-gated)",
            ],
            [
                "Platform & License",
                "Android 8.0+ (API 26–36) • Open-standards, source-available (PolyForm Noncommercial 1.0.0)",
            ],
        ],
        "audiences": [
            {
                "title": "Meteorologists & Storm Trackers",
                "body": "Scientific NEXRAD reflectivity and GOES-East IR imagery, exact UTC timestamps with STALE alerts, and antimeridian-safe WGS84 range rings.",
            },
            {
                "title": "GIS Engineers & Self-Hosters",
                "body": "Connect directly to self-hosted pygeoapi or GeoServer over HTTPS or Tailscale MagicDNS with Keystore-encrypted Bearer tokens and portable JSON/QR configuration.",
            },
            {
                "title": "Android Auto Commuters",
                "body": "Keep live radar visible on the vehicle dash while Google Maps or Waze guides your route, backed by persistent offline vector basemaps for rural dead zones.",
            },
        ],
        "qr_url": "https://geosweep.app",
    },
    "website_integration": {
        "base_download_path": "./assets/print-media/",
        "canonical_url": "https://geosweep.app/print-media.html",
        "cloudflare_beacon_token": "b8aab094006b4e148442457b24854258",
        "section_eyebrow": "PRINT & PRESS COLLATERAL",
        "section_title": "Print-Ready Brand & Marketing Media Pack",
        "section_lead": "Press-calibrated postcards, two-page product slick sheets, Night HUD and Daylight contact cards, and brand identity guides for conferences, GIS meetups, press coverage, and community handouts—available as 300 DPI print-ready PDFs, scalable vector SVGs, and high-resolution PNGs.",
    },
    "print_options": {
        "include_crop_marks": True,
        "bleed_in": 0.125,
        "png_dpi": 300,
        "large_format_png_dpi": 150,
        "pullup_png_dpi": 72,
        "units": "imperial",
    },
    "graphic_themes": [
        {
            "id": "01_avionics_radar",
            "slug": "01_Avionics_Radar",
            "title": "Avionics Radar Sweep",
            "subtitle": "Night HUD • 6-Band NEXRAD Supercell",
            "mode": "dark",
            "accent": "#38BDF8",
            "artwork": "artwork/GeoSweep_Graphic_01_Avionics_Radar_Sweep_3x2.jpg",
            "back_kicker": "GeoSweep • Avionics Night HUD",
            "back_heading": "Live Weather Radar & True Geodesic Storm Rings",
            "card_pills": ["6-Hour Playback", "1 / 2.5 / 5 mi Rings", "Zero Ad SDKs"],
            "clean_crop": [0.41, 0.03, 0.99, 0.87],
        },
        {
            "id": "02_swiss_topographic",
            "slug": "02_Swiss_Topographic",
            "title": "Swiss Technical Topographic",
            "subtitle": "OGC API - Tiles & OGC API - EDR",
            "mode": "dark",
            "accent": "#10B981",
            "artwork": "artwork/GeoSweep_Graphic_02_Swiss_Topographic_OGC_3x2.jpg",
            "back_kicker": "GeoSweep • Open Geospatial Standards",
            "back_heading": "Built for GIS Engineers, Storm Trackers, and Self-Hosters",
            "card_pills": ["OGC API - Tiles", "OGC API - EDR", "Self-Host Ready"],
            "clean_crop": [0.0, 0.0, 1.0, 0.68],
        },
        {
            "id": "03_daylight_cud",
            "slug": "03_Daylight_CUD",
            "title": "Daylight Cartographic CUD",
            "subtitle": "Colorblind-Safe (Okabe-Ito) • High-Contrast Print",
            "mode": "light",
            "accent": "#0369A1",
            "artwork": "artwork/GeoSweep_Graphic_03_Daylight_CUD_Cartographic_3x2.jpg",
            "back_kicker": "GeoSweep • Accessible Field Cartography",
            "back_heading": "Colorblind-Safe Palettes & Persistent Offline Basemaps",
            "card_pills": ["Colorblind CUD", "Offline Basemaps", "Zero Trackers"],
            "clean_crop": [0.0, 0.0, 1.0, 0.74],
        },
        {
            "id": "04_automotive_horizon",
            "slug": "04_Automotive_Horizon",
            "title": "Automotive Horizon HUD",
            "subtitle": "Phone • Glance Widget • Android Auto",
            "mode": "dark",
            "accent": "#38BDF8",
            "artwork": "artwork/GeoSweep_Graphic_04_Automotive_Horizon_HUD_3x2.jpg",
            "back_kicker": "GeoSweep • Three Unified Surfaces",
            "back_heading": "Passive Android Auto Coexistence Alongside Navigation",
            "card_pills": ["Phone HUD", "Glance Widget", "Android Auto"],
            "clean_crop": [0.0, 0.24, 1.0, 1.0],
        },
    ],
    "conference_poster": {
        "width_in": 18.0,
        "height_in": 24.0,
        "bleed_in": 0.125,
        "eyebrow": "ANDROID PHONE • GLANCE WIDGET • ANDROID AUTO",
        "headline": "Live Weather Radar & Geodesic Storm Rings.",
        "lead": "Calm, instrument-grade situational awareness built on MapLibre Native 13.8.1, OGC API - Tiles, and OGC API - EDR. Track approaching storms with 6-hour playback and true 1 mi, 2.5 mi, and 5 mi WGS84 range rings—with zero ad trackers.",
        "cta_title": "Scan to Download GeoSweep v1.0.1",
        "cta_subtitle": "Explore operator docs, live OGC starter feeds, self-hosting recipes for pygeoapi over Tailscale, and signed GitHub Releases APK downloads.",
        "qr_url": "https://geosweep.app/beta.html",
        "qr_caption": "geosweep.app/beta.html",
    },
    "tabletop_banner": {
        "width_in": 32.0,
        "height_in": 18.0,
        "bleed_in": 0.125,
        "eyebrow": "ANDROID PHONE • GLANCE WIDGET • ANDROID AUTO",
        "headline": "Live Weather Radar & Open OGC Mapping.",
        "subheadline": "6-hour NEXRAD playback, true 1 mi, 2.5 mi, and 5 mi WGS84 storm rings, persistent offline vector basemaps, and passive Android Auto coexistence—zero ad SDKs.",
        "proof_pills": [
            "Zero Ad SDKs",
            "6-Hour Playback",
            "1 / 2.5 / 5 mi Rings",
            "Colorblind-Safe CUD",
        ],
        "cta_title": "Download GeoSweep v1.0.1",
        "cta_subtitle": "Scan for docs, public OGC feeds, and signed GitHub Releases APK downloads.",
        "qr_url": "https://geosweep.app/beta.html",
    },
    "pullup_banner": {
        "width_in": 33.5,
        "height_in": 80.0,
        "bleed_in": 0.125,
        "bottom_safe_in": 6.0,
        "eyebrow": "ANDROID PHONE • GLANCE WIDGET • ANDROID AUTO",
        "headline": "Live Weather Radar & Open OGC Mapping.",
        "lead": "Instrument-grade situational awareness built on MapLibre Native 13.8.1, OGC API - Tiles, and OGC API - EDR—with zero ad trackers.",
        "cta_title": "Scan to Download GeoSweep v1.0.1",
        "cta_subtitle": "Docs, live OGC starter feeds, pygeoapi self-hosting recipes, and signed GitHub Releases APK downloads.",
        "qr_url": "https://geosweep.app/beta.html",
    },
    "qr_standee": {
        "width_in": 5.0,
        "height_in": 7.0,
        "bleed_in": 0.125,
        "kicker": "GITHUB RELEASES • v1.0.1",
        "headline": "Scan to Install GeoSweep",
        "subcopy": "Live 6-hour NEXRAD radar, true 1 / 2.5 / 5 mi storm rings, offline vector maps, and passive Android Auto coexistence.",
        "qr_url": "https://geosweep.app/beta.html",
        "pills": ["Zero Ad SDKs", "OGC Open Standards", "Android 8.0+"],
    },
    "table_runner": {
        "width_in": 30.0,
        "height_in": 24.0,
        "bleed_in": 0.125,
        "tagline": "Live Weather Radar & Open OGC Mapping",
        "pills": ["Android Phone", "Glance Widget", "Android Auto", "Zero Ad SDKs"],
    },
    "trifold_brochure": {
        "width_in": 11.0,
        "height_in": 8.5,
        "bleed_in": 0.125,
        "cover_eyebrow": "OPEN GEOSPATIAL RADAR",
        "cover_headline": "Live Weather Radar & Storm Distance Rings.",
        "cover_sub": "Instrument-grade situational awareness across your Android phone, home-screen widget, and car dash—with zero ad SDKs.",
        "qr_url": "https://geosweep.app/beta.html",
    },
    "sticker": {
        "size_in": 3.0,
        "bleed_in": 0.125,
        "label": "GeoSweep Supercell v2 Die-Cut Vinyl Sticker",
    },
}


def build_pack_guide_md(
    cfg: _Config,
    manifest: _Manifest,
    pdf_count: int,
    svg_count: int,
    png_count: int,
    art_count: int,
) -> str:
    """Build the Markdown guide for the generated print media pack.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.
    manifest : _Manifest
        Asset records, publication metadata, and file counts for this build.
    pdf_count : int
        Number of PDF downloads listed for the build.
    svg_count : int
        Number of vector downloads listed for the build.
    png_count : int
        Number of raster previews listed for the build.
    art_count : int
        Number of original artwork files included in the pack.

    Returns
    -------
    str
        Markdown inventory and production instructions for this pack.
    """
    b = cfg["brand"]
    units = manifest.get("units", "imperial")
    ring_desc = "2 km, 5 km, and 10 km" if units == "metric" else "1 mi, 2.5 mi, and 5 mi"
    cf_tok = cfg["website_integration"].get(
        "cloudflare_beacon_token", "b8aab094006b4e148442457b24854258"
    )
    return f"""# GeoSweep Print Media, Trade-Show & Website Catalog Pack (v2.4)

Complete, reproducible print collateral, booth display, swag, and strict-CSP website catalog suite for **{b["name"]}** (`{b["app_id"]}`, `{b["version"]}`)—generated from a single Python script (`generate_geosweep_print_pack_v2.4.py`) and JSON configuration (`print_pack_v2.4_config.json`).

* **Active Units:** `{units}` ({ring_desc} geodesic range rings)
* **Generated Timestamp (UTC):** `{manifest.get("updatedUtc", "")}`
* **Total Verified Catalog Assets:** {manifest.get("assetCount", 0)} ({pdf_count} PDFs, {svg_count} SVGs, {png_count} PNGs) + {art_count} source artwork JPGs

---

## 1. Complete Print & Booth Deliverables Inventory

### Press-Ready PDFs ({pdf_count} Files)

| Deliverable | Filename | Trim / Bleed | Pages | Recommended Stock & Finish |
| :--- | :--- | :--- | :---: | :--- |
| **Postcard (Classic HUD)** | `GeoSweep_Postcard_6x4_PrintReady_v2.4.pdf` | 6.0"×4.0" (+0.125") | 2 | 16 pt C1S (matte front, uncoated USPS-writable back) |
| **Postcards (4 Graphics Editions)** | `GeoSweep_Postcard_01..04_*_6x4_v2.4.pdf` | 6.0"×4.0" (+0.125") | 2 ea | 16 pt C1S (full-bleed edge-to-edge artwork fronts) |
| **Product Slick Sheet (Classic)** | `GeoSweep_SlickSheet_OnePager_8.5x11_v2.4.pdf` | 8.5"×11.0" (+0.125") | 2 | 100 lb Silk/Matte Text or 80 lb Matte Cover |
| **Product Slick Sheet (Dark Graphics)** | `GeoSweep_SlickSheet_GraphicsEdition_8.5x11_v2.4.pdf` | 8.5"×11.0" (+0.125") | 2 | 100 lb Matte Text (zero-whitespace dark avionics) |
| **Contact Cards (Night & Day)** | `GeoSweep_ContactCards_3.5x2_PrintReady_v2.4.pdf` | 3.5"×2.0" (+0.125") | 4 | 16–18 pt Soft-Touch Matte Cover |
| **Contact Cards (4-Style Graphics)** | `GeoSweep_ContactCards_GraphicsEditions_3.5x2_v2.4.pdf` | 3.5"×2.0" (+0.125") | 8 | 16–18 pt Soft-Touch Matte Cover |
| **10-Up Office Card Sheet** | `GeoSweep_ContactCards_10Up_LetterSheet_v2.4.pdf` | 8.5"×11.0" Duplex | 2 | 80–110 lb White Cardstock, 100% Actual Size, Flip Long Edge |
| **6-Panel Tri-Fold Brochure** | `GeoSweep_Trifold_Brochure_8.5x11_v2.4.pdf` | 11.0"×8.5" (+0.125") | 2 | 100 lb Matte/Gloss Text; standard letter C-fold |
| **Tabletop QR Counter Standee** | `GeoSweep_Tabletop_QR_Standee_5x7_v2.4.pdf` | 5.0"×7.0" (+0.125") | 2 | 16 pt Matte Cover or 5"×7" acrylic counter frame (Night & Day) |
| **Die-Cut Sticker + 6-Up Sheet** | `GeoSweep_Sticker_DieCut_3x3_v2.4.pdf` | 3.0"×3.0" / Letter | 2 | Weatherproof matte vinyl; magenta line = `CutContour` |
| **Conference Poster (Night HUD)** | `GeoSweep_Conference_Poster_18x24_v2.4.pdf` | 18.0"×24.0" (+0.125") | 1 | 100 lb Matte Poster or 10 mil Satin Photo on 3/16" foam core |
| **Conference Poster (Daylight CUD)** | `GeoSweep_Conference_Poster_Daylight_18x24_v2.4.pdf` | 18.0"×24.0" (+0.125") | 1 | Low-ink white-background poster for bright halls & plotters |
| **Tabletop Banner (16:9)** | `GeoSweep_Tabletop_Banner_16x9_32x18_v2.4.pdf` | 32.0"×18.0" (+0.125") | 1 | 13 oz Matte Curl-Free Vinyl or Tension Fabric (scales to 48"×27") |
| **Retractable Pull-Up Banner** | `GeoSweep_PullUp_Banner_33.5x80_v2.4.pdf` | 33.5"×80.0" (+0.125") | 1 | 13 oz No-Curl Grey-Back Vinyl (bottom 6" roller-safe leader) |
| **Booth Table Runner Front** | `GeoSweep_Table_Runner_30x24_v2.4.pdf` | 30.0"×24.0" (+0.125") | 1 | Polyester twill dye-sublimation drape (6 ft / 8 ft tables) |
| **Brand Guide & Print Specs** | `GeoSweep_Print_Brand_Guide_and_Specs_v2.4.pdf` | 8.5"×11.0" Letter | 2 | Internal/vendor reference (Supercell v2, 280% TAC CMYK, CUD) |

### Standalone Vector SVGs (`svg/`, {svg_count} Files)
Includes `GeoSweep_Emblem_Supercell_v2.svg`, `GeoSweep_HUD_Radar_Instrument_v2.svg`, Postcard Front/Back, Contact Cards (Night F/B & Day F), `GeoSweep_Sticker_DieCut_3x3_CutContour_v2.4.svg`, `GeoSweep_Tabletop_QR_Standee_5x7_v2.4.svg`, and `GeoSweep_Table_Runner_Front_v2.4.svg`.

### High-Resolution PNG Previews (`png/`, {png_count} Files)
300 DPI PNGs for handouts, cards, brochures, stickers, and standees; 150 DPI PNGs for 18"×24" posters, 32"×18" banner, and 30"×24" table runner; 72 DPI preview PNG for the 33.5"×80" pull-up standee.

---

## 2. Brand, Pre-Press & Web Guardrails
* **Calibrated Offset Ink Safety:** `SweepNavy950` (`#090F1A`) is calibrated to `C85 M70 Y50 K75` (**280% TAC**) to prevent ink setoff on commercial offset presses.
* **Colorblind Accessibility:** Full 6-band Okabe-Ito Color Universal Design (CUD) reflectivity ramp included in the Brand Guide and Daylight Conference Poster.
* **Strict CSP Web Catalog:** `print-media.html` loads `./print-media.js` externally with zero inline scripts and preserves exact 1 Cloudflare Web Analytics beacon (`{cf_tok}`).
* **Editorial Standards:** Exact `GeoSweep` camel-case, spaced hyphens (`OGC API - Tiles`, `OGC API - EDR`), Oxford commas, `{b["license"]}` license notice, and zero Play Store banned superlatives.
"""


def build_capabilities_and_instructions_md(cfg: _Config) -> str:
    """Build the generator capabilities and operator instructions document.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.

    Returns
    -------
    str
        Markdown reference for configuration, CLI usage, and output formats.
    """
    b = cfg["brand"]
    return f"""# GeoSweep Print Pack Generator — Capabilities & Operator Instructions (`generate_geosweep_print_pack_v2.4.py`)

`generate_geosweep_print_pack_v2.4.py` is a single-file, config-driven Python build pipeline that generates **every** GeoSweep print deliverable, trade-show display, vinyl sticker die-line, high-resolution PNG preview, strict-CSP website catalog, SHA-256 manifest, Markdown documentation guide, and distributable `.zip` archive in one command.

---

## 1. Full Script Capabilities

| Capability | Details |
| :--- | :--- |
| **19 Press-Ready PDFs** | Classic & 4 Graphics Postcards (6"×4"), Classic & Dark Graphics Slick Sheets (8.5"×11"), Classic & 4-Style Graphics Contact Cards (3.5"×2"), 10-Up Duplex Office Sheet, 6-Panel Tri-Fold Brochure (11"×8.5"), Night & Daylight 18"×24" Conference Posters, 16:9 Tabletop Banner (32"×18"), 33.5"×80" Retractable Pull-Up Banner (w/ 6" roller-safe bottom leader), 5"×7" Night & Daylight QR Counter Standee, 3"×3" Die-Cut Sticker (+ 6-Up Sheet w/ magenta `CutContour`), 30"×24" Table Runner Front, and 2-Page Brand Guide & Print Specs. |
| **10 Editable Vector SVGs** | Standalone Supercell v2 emblem, Night HUD radar instrument, Postcard Front/Back, Contact Cards (Night F/B & Day F), 3"×3" `CutContour` vinyl sticker, 5"×7" QR standee, and 30"×24" table runner front panel. |
| **23 High-Res PNG Previews** | Automatically rasterized from PDFs via `pdftoppm` (`300 DPI` for handouts/cards/brochure/stickers/standees, `150 DPI` for posters/banner/runner, `72 DPI` preview for 80" pull-up standee). |
| **Strict-CSP Website Catalog** | Generates `print-media.html`, external `print-media.js` (zero inline scripts), `print-media-manifest.json` (with SHA-256 checksums & exact byte sizes), and `press-kit-print-section-snippet.html`. |
| **Auto-Generated Markdown Docs** | Generates `PRINT_MEDIA_PACK_v2.4_GUIDE.md`, `PRINT_GENERATOR_CAPABILITIES_AND_INSTRUCTIONS.md`, and `00_SITE_AGENT_INTEGRATION_PROMPT.md` dynamically synchronized to the active config and build counts. |
| **Self-Bootstrapping Config (`--init-config`)** | Writes a complete default `print_pack_v2.4_config.json` if you want to start fresh or reset to baseline defaults. |
| **Self-Packaging Archives (`--zip` / `--split-zip-mb`)** | Builds the complete `GeoSweep_Print_Media_Pack_v2.4.zip` bundle (including the script, config, artwork, PDFs, SVGs, PNGs, web files, and Markdown docs) and optionally emits size-capped split ZIPs (e.g., `6 MB` per part for Drive/upload limits). |
| **Pre-Press QA Overlays (`--proof-guides`)** | Draws non-printing magenta trim lines and cyan safe-area dashed boxes on PDFs for fast visual QA before sending to a commercial printer. |
| **Imperial & Metric Units (`--units`)** | Switches geodesic range-ring labels and copy between Imperial (`1 mi, 2.5 mi, and 5 mi`) and Metric (`2 km, 5 km, and 10 km`) for international GIS / FOSS4G events. |
| **Optional Offset CMYK Export (`--cmyk`)** | Converts generated RGB PDFs into CMYK press PDFs inside `cmyk/` via Ghostscript (`gs`) when installed on `PATH`. |

---

## 2. Prerequisites & Installation

```bash
# Python 3.10+ packages
pip install weasyprint reportlab pillow

# System tools (Ubuntu / Debian)
sudo apt-get install -y poppler-utils          # Required for PNG export (pdftoppm)
sudo apt-get install -y ghostscript            # Optional: only needed for --cmyk export

# macOS (Homebrew)
brew install poppler pango ghostscript
```

### Required Directory Layout (For Graphics-Heavy & Booth Editions)
Keep the 4 background artwork images in an `artwork/` folder alongside your config file:
```text
your-folder/
├── generate_geosweep_print_pack_v2.4.py
├── print_pack_v2.4_config.json
└── artwork/
    ├── GeoSweep_Graphic_01_Avionics_Radar_Sweep_3x2.jpg
    ├── GeoSweep_Graphic_02_Swiss_Topographic_OGC_3x2.jpg
    ├── GeoSweep_Graphic_03_Daylight_CUD_Cartographic_3x2.jpg
    └── GeoSweep_Graphic_04_Automotive_Horizon_HUD_3x2.jpg
```

---

## 3. CLI Reference & Common Workflows

| Flag | Default | Description |
| :--- | :--- | :--- |
| `--config <path>` | `print_pack_v2.4_config.json` | Path to JSON configuration file. |
| `--init-config` | Off | Write a fresh default `print_pack_v2.4_config.json` (at `--config`) and exit. |
| `--out-dir <dir>` | `.` | Destination directory for all generated files. |
| `--formats <list>` | `pdf,svg,png,web,docs` | Comma-separated pipeline stages: `pdf`, `svg`, `png`, `web`, `docs`, `zip`. |
| `--zip` | Off | Build the complete `GeoSweep_Print_Media_Pack_v2.4.zip` archive in `--out-dir`. |
| `--split-zip-mb <float>` | Off | Also build size-capped split ZIP parts (e.g., `--split-zip-mb 6.0`) sharing the same root folder. |
| `--units <mode>` | Config (`imperial`) | `imperial` (`1 / 2.5 / 5 mi`) or `metric` (`2 / 5 / 10 km`). |
| `--no-crop-marks` | Off | Omit printer crop marks on PDFs (ideal for digital/web distribution). |
| `--proof-guides` | Off | Overlay magenta trim & cyan safe-area QA guides on PDFs. |
| `--dpi <int>` | `300` | Override PNG export DPI for standard deliverables. |
| `--cmyk` | Off | Convert generated PDFs into CMYK PDFs in `<out-dir>/cmyk/` via Ghostscript (`gs`). |

### Copy-Pasteable Recipes

```bash
# 1. Build EVERYTHING (all 19 PDFs, 10 SVGs, 23 PNGs, strict-CSP web catalog, 3 .md docs, and master .zip)
python3 generate_geosweep_print_pack_v2.4.py --config print_pack_v2.4_config.json --out-dir ./build --zip

# 2. Build everything + Drive-safe 6 MB split ZIPs
python3 generate_geosweep_print_pack_v2.4.py --config print_pack_v2.4_config.json --out-dir ./build --zip --split-zip-mb 6.0

# 3. Build an international Metric (2 / 5 / 10 km) edition for FOSS4G
python3 generate_geosweep_print_pack_v2.4.py --units metric --out-dir ./build_metric --zip

# 4. Generate pre-press QA proofs with magenta trim & cyan safe-zone overlays
python3 generate_geosweep_print_pack_v2.4.py --proof-guides --formats pdf --out-dir ./proofs

# 5. Export offset-ready CMYK PDFs (requires Ghostscript)
python3 generate_geosweep_print_pack_v2.4.py --formats pdf --cmyk --out-dir ./press_cmyk

# 6. Recreate a clean default config file from scratch
python3 generate_geosweep_print_pack_v2.4.py --init-config --config print_pack_v2.4_config.json
```

---

## 4. Customizing Copy, Contact Details & QR Codes

Edit `print_pack_v2.4_config.json` without touching Python code:
* **App Version & Links:** `brand.version` (`{b["version"]}`), `brand.website`, `brand.beta_url`, `brand.support_email`.
* **Contact Card Identity:** `contact_card.name`, `contact_card.title`, `contact_card.email`, `contact_card.location`, `contact_card.qr_url`.
* **Distribution Track Copy:** Update `postcard.cta_subtitle`, `conference_poster.cta_subtitle`, and `tabletop_banner.cta_subtitle` if switching from GitHub Releases sideload-only to another release track before ordering a bulk print run.
* **Artwork Text-Free Crops:** Each theme in `graphic_themes[]` has a `clean_crop` array `[x0, y0, x1, y1]` (normalized `0.0–1.0`) so embedded card/poster backgrounds never show baked-in artwork text.

---

## 5. Pre-Press QA Checklist Before Ordering Prints
1. Run with `--proof-guides --formats pdf` and confirm zero text or QR codes touch the cyan safe-area dashed line.
2. Scan every QR plate from your screen or a desktop test print to verify it opens `{b["beta_url"]}` cleanly.
3. For the **10-Up Contact Card Sheet**, print at **100% Actual Size** (disable *Fit to Page*) with duplex **Flip on Long Edge**.
4. For the **33.5"×80" Retractable Pull-Up Banner**, verify your vendor's stand uses a standard 6" bottom roller clamp.
5. For **Die-Cut Stickers**, send `svg/GeoSweep_Sticker_DieCut_3x3_CutContour_v2.4.svg` (or `GeoSweep_Sticker_DieCut_3x3_v2.4.pdf`) and confirm the magenta `CutContour` layer is treated as a non-printing cut path.
"""


def build_agent_integration_prompt_md(
    cfg: _Config, pdf_count: int, svg_count: int, png_count: int, art_count: int
) -> str:
    """Build the site integration handoff prompt for generated assets.

    Parameters
    ----------
    cfg : _Config
        Print pack configuration with brand text, links, and layout settings.
    pdf_count : int
        Number of PDF downloads listed for the build.
    svg_count : int
        Number of vector downloads listed for the build.
    png_count : int
        Number of raster previews listed for the build.
    art_count : int
        Number of original artwork files included in the pack.

    Returns
    -------
    str
        Markdown instructions for integrating the assets into the website.
    """
    cf_token = cfg["website_integration"].get(
        "cloudflare_beacon_token", "b8aab094006b4e148442457b24854258"
    )
    return f"""# Coding Agent Prompt — Integrate GeoSweep Print Media Pack v2.4 into `site/`

Unzip `GeoSweep_Print_Media_Pack_v2.4.zip` into a temporary folder (e.g., `./_staging_print_v2.4/`), then copy and paste the prompt below directly into Cursor, Claude Code, Windsurf, or Gemini CLI.

```markdown
You are a Principal Frontend, Web Security, and Accessibility Engineer integrating the **GeoSweep Print Media Pack v2.4** (PDFs, Vector SVGs, High-Res PNGs, Artwork, Strict-CSP Web Catalog, and SHA-256 Manifest) into the **GeoSweep static website (`site/` for `https://geosweep.app`)**.

### Strict Guardrails
1. **Website Scope Only:** Modify files strictly inside `site/` (and `tools/` only if `validate_site.py` needs awareness of `site/assets/print-media/`). Do **NOT** touch Android Kotlin code, Gradle files, or backend services.
2. **Strict CSP (Zero Inline Scripts):** `site/print-media.html` MUST load `./print-media.js` externally and MUST NOT contain any inline `<script>` blocks or `'unsafe-inline'` in `script-src`.
3. **Exact 1 Cloudflare Web Analytics Beacon:** Verify `site/print-media.html` contains **exact count = 1** of token `{cf_token}` immediately before `</body>` (matching the rest of `site/`).
4. **Design System & Brand Parity:** Keep GeoSweep's Night HUD (`#090F1A`, `#0F172A`, `#38BDF8`, `#0284C7`, `#10B981`) and Daylight (`[data-theme="day"]` `#F8FAFC`, `#FFFFFF`, `#0369A1`, `#0F172A`) tokens, WCAG AA contrast, `.tnum` tabular numerals, Oxford commas, `OGC API - Tiles`, `OGC API - EDR`, and zero banned superlatives.

---

### Step-by-Step Integration Tasks

#### Task 1 — Stage All Print Assets into `site/assets/print-media/`
From the unzipped `GeoSweep_Print_Media_Pack_v2.4/` package, copy:
1. All **{pdf_count} press-ready PDFs** (`*.pdf`) -> `site/assets/print-media/`
2. All **{svg_count} standalone vector SVGs** (`svg/*.svg`) -> `site/assets/print-media/svg/`
3. All **{png_count} high-resolution PNG previews** (`png/*.png`) -> `site/assets/print-media/png/`
4. All **{art_count} full-resolution artwork JPGs** (`artwork/*.jpg`) -> `site/assets/print-media/artwork/`
5. `print-media-manifest.json`, `generate_geosweep_print_pack_v2.4.py`, `print_pack_v2.4_config.json`, `PRINT_MEDIA_PACK_v2.4_GUIDE.md`, `PRINT_GENERATOR_CAPABILITIES_AND_INSTRUCTIONS.md`, and `GeoSweep_Print_Media_Pack_v2.4.zip` -> `site/assets/print-media/`

#### Task 2 — Install `site/print-media.html` & External `site/print-media.js`
1. Copy `print-media.html` -> `site/print-media.html` and `print-media.js` -> `site/print-media.js`.
2. Inspect `site/index.html` and `site/press-kit.html` to verify that `site/print-media.html` matches the exact current `<header>`, 4-column `<footer>`, favicon paths, and `<link rel="stylesheet" href="./styles.css" />` conventions of the live repo.
3. Confirm every thumbnail `<img>` and download `<a>` in `site/print-media.html` resolves cleanly to an existing file in `site/assets/print-media/` with zero 404s.
4. Polish visual alignment and responsive behavior at **Desktop (1280px+)** and **Mobile (375px–390px)** in both **Night HUD** and **Daylight** themes—ensuring preview cards have uniform heights, crisp borders, hover elevation, and zero horizontal page overflow.

#### Task 3 — Wire Navigation, `press-kit.html`, `sitemap.xml`, and `llms.txt`
1. **`site/press-kit.html`:** Insert the callout section from `press-kit-print-section-snippet.html` (linking to `./print-media.html`, `./assets/print-media/GeoSweep_Print_Media_Pack_v2.4.zip`, and `./assets/print-media/print-media-manifest.json`).
2. **Site-Wide Footer / Nav:** Add a `Print Media` link (`./print-media.html` on root pages, `../print-media.html` in `docs/` and `open/`, `/print-media.html` in `404.html`) under the **Resources** column of the 4-column footer across all content pages if not already present.
3. **`site/sitemap.xml`:** Add `<url><loc>https://geosweep.app/print-media.html</loc><lastmod>2026-12-09</lastmod></url>`.
4. **`site/llms.txt`:** Add `- [Print Media & Booth Collateral Pack](https://geosweep.app/print-media.html): Press-ready PDFs, vector SVGs, 300 DPI PNGs, HEX/CMYK brand guide, and SHA-256 manifest.`

#### Task 4 — Automated Verification & QA Report
Run and verify all checks before finishing:
```bash
python tools/validate_site.py
```
1. Confirm **0 inline `<script>` tags** (excluding `application/ld+json`) in `site/print-media.html`.
2. Confirm **exact count = 1** of Cloudflare Web Analytics token `{cf_token}` in `site/print-media.html`.
3. Verify every `href` and `src` inside `site/print-media.html` and every `path` in `site/assets/print-media/print-media-manifest.json` points to an existing file under `site/`.
4. Verify interactive format filter buttons (`All`, `PDF`, `SVG`, `PNG`), Day/Night theme toggle, and click-to-copy buttons (HEX/CMYK swatches, SHA-256 checksums, CLI block) work with zero console errors or CSP violations.
5. Output a concise summary of modified/added files and verification results.
```
"""


def convert_pdfs_to_cmyk(pdf_paths: Mapping[str, Path], cmyk_dir: Path) -> list[Path]:
    """Convert existing PDFs to CMYK when Ghostscript is available.

    Parameters
    ----------
    pdf_paths : Mapping[str, Path]
        Source PDF paths indexed by layout identifier.
    cmyk_dir : Path
        Directory for color-converted PDF copies.

    Returns
    -------
    list[Path]
        Converted PDF paths, or an empty list if Ghostscript is unavailable.

    Raises
    ------
    subprocess.CalledProcessError
        The selected converter exits unsuccessfully.
    """
    gs = shutil.which("gs")
    if not gs:
        print("WARNING: Ghostscript (gs) not found on PATH; skipping --cmyk conversion.")
        return []
    cmyk_dir.mkdir(parents=True, exist_ok=True)
    out_files: list[Path] = []
    for path in pdf_paths.values():
        if not path.exists():
            continue
        dst = cmyk_dir / path.name.replace(".pdf", "_CMYK.pdf")
        subprocess.run(
            [
                gs,
                "-dSAFER",
                "-dBATCH",
                "-dNOPAUSE",
                "-dNOCACHE",
                "-sDEVICE=pdfwrite",
                "-sColorConversionStrategy=CMYK",
                "-dProcessColorModel=/DeviceCMYK",
                f"-sOutputFile={dst}",
                str(path),
            ],
            check=True,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
        out_files.append(dst)
        print(f"Generated CMYK PDF: {dst} ({dst.stat().st_size:,} bytes)")
    return out_files


def package_v24_zips(
    out_dir: Path,
    cfg_path: Path,
    base_dir: Path,
    pdf_paths: Mapping[str, Path],
    svg_paths: Sequence[Path],
    png_paths: Sequence[Path],
    doc_paths: Sequence[Path],
    web_paths: Sequence[Path],
    split_mb: float | None = None,
) -> list[Path]:
    """Package generated assets into a master ZIP and optional split archives.

    Parameters
    ----------
    out_dir : Path
        Destination directory for this build.
    cfg_path : Path
        Configuration file to include at the archive root.
    base_dir : Path
        Directory used to locate the configured source artwork.
    pdf_paths : Mapping[str, Path]
        Source PDF paths indexed by layout identifier.
    svg_paths : Sequence[Path]
        Generated vector assets in catalog order.
    png_paths : Sequence[Path]
        Raster preview files in catalog order.
    doc_paths : Sequence[Path]
        Operator documents to add at the archive root.
    web_paths : Sequence[Path]
        Catalog and integration files to add at the archive root.
    split_mb : float | None
        Target compressed payload size per additional ZIP in MiB. A single file may
        exceed it.

    Returns
    -------
    list[Path]
        Master archive path followed by any requested split volumes.
    """
    root_prefix = "GeoSweep_Print_Media_Pack_v2.4"
    script_self = Path(__file__).resolve()
    art_candidates = (
        sorted((base_dir / "artwork").glob("*.jpg"))
        if (base_dir / "artwork").exists()
        else sorted(Path("artwork").glob("*.jpg"))
    )

    bundle_pairs: list[tuple[Path, str]] = []
    seen_arcs: set[str] = set()

    def add_pair(src: Path, arc: str) -> None:
        """Queue an existing file once per destination name in the archive.

        Parameters
        ----------
        src : Path
            Local file to include if it exists.
        arc : str
            Path to reserve inside the ZIP file.
        """
        if src.exists() and arc not in seen_arcs:
            seen_arcs.add(arc)
            bundle_pairs.append((src, arc))

    add_pair(script_self, f"{root_prefix}/{script_self.name}")
    add_pair(cfg_path, f"{root_prefix}/{cfg_path.name}")
    for p in doc_paths:
        add_pair(p, f"{root_prefix}/{p.name}")
    for p in web_paths:
        add_pair(p, f"{root_prefix}/{p.name}")
    for p in pdf_paths.values():
        add_pair(p, f"{root_prefix}/pdf/{p.name}")
    for p in svg_paths:
        add_pair(p, f"{root_prefix}/svg/{p.name}")
    for p in png_paths:
        add_pair(p, f"{root_prefix}/png/{p.name}")
    for p in art_candidates:
        add_pair(p, f"{root_prefix}/artwork/{p.name}")

    created: list[Path] = []
    master_zip = out_dir / "GeoSweep_Print_Media_Pack_v2.4.zip"
    with zipfile.ZipFile(master_zip, "w", zipfile.ZIP_DEFLATED) as zf:
        for src, arc in bundle_pairs:
            zf.write(src, arcname=arc)
    created.append(master_zip)
    print(
        f"Generated Master ZIP: {master_zip} ({master_zip.stat().st_size / (1024 * 1024):.2f} MB, {len(bundle_pairs)} files)"
    )

    if split_mb and split_mb > 0:
        max_bytes = int(split_mb * 1024 * 1024)
        with zipfile.ZipFile(master_zip, "r") as zf:
            infos = sorted(zf.infolist(), key=lambda x: x.compress_size, reverse=True)
            bins: list[_ZipPart] = []
            for info in infos:
                placed = False
                for b_item in bins:
                    if b_item["sz"] + info.compress_size <= max_bytes:
                        b_item["items"].append(info)
                        b_item["sz"] += info.compress_size
                        placed = True
                        break
                if not placed:
                    bins.append({"items": [info], "sz": info.compress_size})
            for idx_b, b_item in enumerate(bins, start=1):
                part_path = (
                    out_dir / f"GeoSweep_Print_Media_Pack_v2.4_SplitPart{idx_b}_of_{len(bins)}.zip"
                )
                with zipfile.ZipFile(part_path, "w", zipfile.ZIP_DEFLATED) as pzf:
                    for info in b_item["items"]:
                        pzf.writestr(info.filename, zf.read(info.filename))
                created.append(part_path)
                print(
                    f"Generated Split ZIP: {part_path} ({part_path.stat().st_size / (1024 * 1024):.2f} MB, {len(b_item['items'])} files)"
                )

    return created


def main_v24() -> None:
    """Parse CLI options and generate the configured v2.4 print media pack."""
    parser = argparse.ArgumentParser(
        description="Generate the complete GeoSweep Print Media Pack v2.4 (PDFs, SVGs, PNGs, Strict-CSP Web Catalog, Markdown Docs, and ZIP)."
    )
    parser.add_argument(
        "--config", default="print_pack_v2.4_config.json", help="Path to JSON configuration file."
    )
    parser.add_argument(
        "--init-config",
        action="store_true",
        help="Write a default print_pack_v2.4_config.json and exit.",
    )
    parser.add_argument("--out-dir", default=".", help="Output directory for generated assets.")
    parser.add_argument(
        "--no-crop-marks", action="store_true", help="Omit printer crop marks on PDFs."
    )
    parser.add_argument(
        "--proof-guides",
        action="store_true",
        help="Overlay magenta trim & cyan safe-area QA guides on PDFs.",
    )
    parser.add_argument(
        "--units",
        choices=["imperial", "metric"],
        default=None,
        help="Range ring units: imperial (1/2.5/5 mi) or metric (2/5/10 km).",
    )
    parser.add_argument(
        "--formats",
        default="pdf,svg,png,web,docs",
        help="Comma-separated formats: pdf,svg,png,web,docs,zip",
    )
    parser.add_argument(
        "--dpi", type=int, default=None, help="Override standard PNG export DPI (default: 300)."
    )
    parser.add_argument(
        "--zip",
        action="store_true",
        help="Build the complete GeoSweep_Print_Media_Pack_v2.4.zip archive in --out-dir.",
    )
    parser.add_argument(
        "--split-zip-mb",
        type=float,
        default=None,
        help="Also emit size-capped split ZIP parts (e.g. 6.0 for 6 MB max per part).",
    )
    parser.add_argument(
        "--cmyk",
        action="store_true",
        help="Convert generated PDFs to CMYK in <out-dir>/cmyk/ using Ghostscript (gs).",
    )
    args = parser.parse_args()

    cfg_path = Path(args.config)
    if args.init_config:
        cfg_path.parent.mkdir(parents=True, exist_ok=True)
        cfg_path.write_text(json.dumps(DEFAULT_CONFIG_V24, indent=2) + "\n", encoding="utf-8")
        print(f"Initialized default config: {cfg_path}")
        return

    if not cfg_path.exists():
        print(f"Config {cfg_path} not found; writing default v2.4 config...")
        cfg_path.parent.mkdir(parents=True, exist_ok=True)
        cfg_path.write_text(json.dumps(DEFAULT_CONFIG_V24, indent=2) + "\n", encoding="utf-8")

    cfg: _Config = json.loads(cfg_path.read_text(encoding="utf-8"))
    base_dir = cfg_path.resolve().parent
    opts: _PrintOptions = cfg.get("print_options", {})
    crop_marks = False if args.no_crop_marks else bool(opts.get("include_crop_marks", True))
    dpi = args.dpi or int(opts.get("png_dpi", 300))
    lf_dpi = int(opts.get("large_format_png_dpi", 150))
    pu_dpi = int(opts.get("pullup_png_dpi", 72))
    units = args.units or str(opts.get("units", "imperial"))
    proof = bool(args.proof_guides)
    formats = {f.strip().lower() for f in args.formats.split(",") if f.strip()}
    want_zip = bool(args.zip) or ("zip" in formats) or (args.split_zip_mb is not None)
    out_dir = Path(args.out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)

    pdf_paths: dict[str, Path] = {}
    svg_paths: list[Path] = []
    png_paths: list[Path] = []
    web_paths: list[Path] = []
    doc_paths: list[Path] = []
    manifest: _Manifest = {
        "product": cfg["brand"]["name"],
        "version": cfg["brand"]["version"],
        "packVersion": cfg["schema_version"],
        "units": units,
        "updatedUtc": datetime.now(UTC).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "license": cfg["brand"]["license"],
        "assetCount": 0,
        "assets": [],
    }

    if "pdf" in formats or "png" in formats:
        pdf_dir = out_dir / "pdf"
        pdf_paths["postcard"] = render_pdf(
            build_postcard_v2_html(cfg, crop_marks),
            pdf_dir / "GeoSweep_Postcard_6x4_PrintReady_v2.4.pdf",
        )
        pdf_paths["slicksheet"] = render_pdf(
            build_slick_sheet_v2_html(cfg, crop_marks),
            pdf_dir / "GeoSweep_SlickSheet_OnePager_8.5x11_v2.4.pdf",
        )
        pdf_paths["cards"] = render_pdf(
            build_contact_cards_v2_html(cfg, crop_marks),
            pdf_dir / "GeoSweep_ContactCards_3.5x2_PrintReady_v2.4.pdf",
        )
        pdf_paths["cards10up"] = render_pdf(
            build_contact_cards_10up_v2_html(cfg),
            pdf_dir / "GeoSweep_ContactCards_10Up_LetterSheet_v2.4.pdf",
        )
        pdf_paths["brandguide"] = render_pdf(
            build_brand_guide_v2_html(cfg),
            pdf_dir / "GeoSweep_Print_Brand_Guide_and_Specs_v2.4.pdf",
        )

        for theme in cfg.get("graphic_themes", []):
            key = f"gpostcard_{theme['id']}"
            pdf_paths[key] = render_pdf(
                build_graphic_postcard_html(cfg, theme, crop_marks, base_dir, proof_guides=proof),
                pdf_dir / f"GeoSweep_Postcard_{theme['slug']}_6x4_v2.4.pdf",
            )

        pdf_paths["gcards"] = render_pdf(
            build_graphic_contact_cards_html(cfg, crop_marks, base_dir, proof_guides=proof),
            pdf_dir / "GeoSweep_ContactCards_GraphicsEditions_3.5x2_v2.4.pdf",
        )
        pdf_paths["gslicksheet"] = render_pdf(
            build_graphic_slick_sheet_html(cfg, crop_marks, base_dir, proof_guides=proof),
            pdf_dir / "GeoSweep_SlickSheet_GraphicsEdition_8.5x11_v2.4.pdf",
        )
        pdf_paths["poster_night"] = render_pdf(
            build_conference_poster_html(
                cfg, crop_marks, base_dir, units=units, proof_guides=proof
            ),
            pdf_dir / "GeoSweep_Conference_Poster_18x24_v2.4.pdf",
        )
        pdf_paths["poster_day"] = render_pdf(
            build_conference_poster_daylight_html(
                cfg, crop_marks, base_dir, units=units, proof_guides=proof
            ),
            pdf_dir / "GeoSweep_Conference_Poster_Daylight_18x24_v2.4.pdf",
        )
        pdf_paths["banner"] = render_pdf(
            build_tabletop_banner_html(cfg, crop_marks, base_dir, units=units, proof_guides=proof),
            pdf_dir / "GeoSweep_Tabletop_Banner_16x9_32x18_v2.4.pdf",
        )
        pdf_paths["pullup"] = render_pdf(
            build_pullup_banner_html(cfg, crop_marks, base_dir, units=units, proof_guides=proof),
            pdf_dir / "GeoSweep_PullUp_Banner_33.5x80_v2.4.pdf",
        )
        pdf_paths["qrstandee"] = render_pdf(
            build_qr_standee_html(cfg, crop_marks, base_dir, units=units, proof_guides=proof),
            pdf_dir / "GeoSweep_Tabletop_QR_Standee_5x7_v2.4.pdf",
        )
        pdf_paths["sticker"] = render_pdf(
            build_sticker_diecut_html(cfg, crop_marks, proof_guides=proof),
            pdf_dir / "GeoSweep_Sticker_DieCut_3x3_v2.4.pdf",
        )
        pdf_paths["runner"] = render_pdf(
            build_table_runner_html(cfg, crop_marks, proof_guides=proof),
            pdf_dir / "GeoSweep_Table_Runner_30x24_v2.4.pdf",
        )
        pdf_paths["trifold"] = render_pdf(
            build_trifold_brochure_html(cfg, crop_marks, base_dir, units=units, proof_guides=proof),
            pdf_dir / "GeoSweep_Trifold_Brochure_8.5x11_v2.4.pdf",
        )

        if args.cmyk:
            convert_pdfs_to_cmyk(pdf_paths, out_dir / "cmyk")

    if "svg" in formats:
        svg_paths = build_standalone_svgs(cfg, out_dir / "svg")
        svg_paths.extend(build_v24_extra_svgs(cfg, out_dir / "svg", units=units))

    if "png" in formats:
        png_paths = render_pngs_from_pdfs(pdf_paths, out_dir / "png", dpi=dpi)
        pdftoppm = shutil.which("pdftoppm")
        if pdftoppm:
            png_dir = out_dir / "png"
            extra_renders = [
                (
                    "gslicksheet",
                    dpi,
                    [
                        "GeoSweep_SlickSheet_Graphics_Page1_300dpi_v2.4.png",
                        "GeoSweep_SlickSheet_Graphics_Page2_300dpi_v2.4.png",
                    ],
                ),
                (
                    "poster_night",
                    lf_dpi,
                    [f"GeoSweep_Conference_Poster_18x24_{lf_dpi}dpi_v2.4.png"],
                ),
                (
                    "poster_day",
                    lf_dpi,
                    [f"GeoSweep_Conference_Poster_Daylight_18x24_{lf_dpi}dpi_v2.4.png"],
                ),
                ("banner", lf_dpi, [f"GeoSweep_Tabletop_Banner_16x9_32x18_{lf_dpi}dpi_v2.4.png"]),
                ("pullup", pu_dpi, [f"GeoSweep_PullUp_Banner_33.5x80_{pu_dpi}dpi_v2.4.png"]),
                (
                    "qrstandee",
                    dpi,
                    [
                        f"GeoSweep_Tabletop_QR_Standee_Night_{dpi}dpi_v2.4.png",
                        f"GeoSweep_Tabletop_QR_Standee_Daylight_{dpi}dpi_v2.4.png",
                    ],
                ),
                (
                    "sticker",
                    dpi,
                    [
                        f"GeoSweep_Sticker_DieCut_3x3_{dpi}dpi_v2.4.png",
                        f"GeoSweep_Sticker_6Up_Sheet_{dpi}dpi_v2.4.png",
                    ],
                ),
                ("runner", lf_dpi, [f"GeoSweep_Table_Runner_30x24_{lf_dpi}dpi_v2.4.png"]),
                (
                    "trifold",
                    dpi,
                    [
                        f"GeoSweep_Trifold_Brochure_Outside_{dpi}dpi_v2.4.png",
                        f"GeoSweep_Trifold_Brochure_Inside_{dpi}dpi_v2.4.png",
                    ],
                ),
            ]
            for key, r_dpi, names in extra_renders:
                if pdf_paths.get(key):
                    tmp_p = png_dir / f"_tmp_{key}"
                    subprocess.run(
                        [pdftoppm, "-png", "-r", str(r_dpi), str(pdf_paths[key]), str(tmp_p)],
                        check=True,
                    )
                    for idx_r, raw in enumerate(sorted(png_dir.glob(f"_tmp_{key}-*.png"))):
                        if idx_r < len(names):
                            target = png_dir / names[idx_r]
                            raw.replace(target)
                            png_paths.append(target)
                            print(f"Generated PNG: {target} ({target.stat().st_size:,} bytes)")
                        else:
                            raw.unlink()

    if "web" in formats:
        b = cfg["brand"]  # noqa: F841 - retain the existing required-key lookup
        w = cfg["website_integration"]
        base_url = w["base_download_path"]
        dim_map = {
            "poster_night": '18.0" × 24.0" (w/ 0.125" bleed)',
            "poster_day": '18.0" × 24.0" Daylight (w/ 0.125" bleed)',
            "banner": '32.0" × 18.0" 16:9 (w/ 0.125" bleed)',
            "pullup": '33.5" × 80.0" Pull-Up (w/ 6" leader)',
            "qrstandee": '5.0" × 7.0" (w/ 0.125" bleed)',
            "sticker": '3.0" × 3.0" Die-Cut + 6-Up Sheet',
            "runner": '30.0" × 24.0" Front Panel',
            "trifold": '11.0" × 8.5" 6-Panel Tri-Fold',
            "cards10up": '8.5" × 11" US Letter Duplex',
            "brandguide": '8.5" × 11" US Letter (2 pp)',
        }
        entries: list[_Asset] = []
        for k, path in pdf_paths.items():
            if path.exists():
                sz, digest = file_metadata(path)
                entries.append(
                    {
                        "filename": path.name,
                        "path": f"{base_url}pdf/{path.name}",
                        "format": "PDF",
                        "title": path.stem.replace("_", " "),
                        "dimensions": dim_map.get(k, 'Press-Ready PDF (0.125" bleed)'),
                        "sizeBytes": sz,
                        "sizeHuman": f"{sz / 1024:.1f} KB"
                        if sz < 1024 * 1024
                        else f"{sz / (1024 * 1024):.2f} MB",
                        "sha256": digest,
                        "alt": f"GeoSweep print-ready PDF: {path.stem.replace('_', ' ')}.",
                    }
                )
        for path in svg_paths:
            sz, digest = file_metadata(path)
            entries.append(
                {
                    "filename": path.name,
                    "path": f"{base_url}svg/{path.name}",
                    "format": "SVG",
                    "title": path.stem.replace("_", " "),
                    "dimensions": "Scalable Vector",
                    "sizeBytes": sz,
                    "sizeHuman": f"{sz / 1024:.1f} KB",
                    "sha256": digest,
                    "alt": f"GeoSweep scalable vector graphic: {path.stem.replace('_', ' ')}.",
                }
            )
        for path in png_paths:
            sz, digest = file_metadata(path)
            p_dpi = (
                pu_dpi
                if "PullUp" in path.name
                else (
                    lf_dpi if any(t in path.name for t in ("Poster", "Banner", "Runner")) else dpi
                )
            )
            entries.append(
                {
                    "filename": path.name,
                    "path": f"{base_url}png/{path.name}",
                    "format": "PNG",
                    "title": path.stem.replace("_", " "),
                    "dimensions": f"{p_dpi} DPI",
                    "sizeBytes": sz,
                    "sizeHuman": f"{sz / 1024:.1f} KB"
                    if sz < 1024 * 1024
                    else f"{sz / (1024 * 1024):.2f} MB",
                    "sha256": digest,
                    "alt": f"GeoSweep {p_dpi} DPI preview: {path.stem.replace('_', ' ')}.",
                }
            )

        manifest["assetCount"] = len(entries)
        manifest["assets"] = entries

        m_path = out_dir / "print-media-manifest.json"
        m_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
        web_paths.append(m_path)
        print(f"Generated Manifest: {m_path} ({len(entries)} assets)")

        js_path = out_dir / "print-media.js"
        js_path.write_text(build_print_media_js(), encoding="utf-8")
        web_paths.append(js_path)
        print(f"Generated External JS: {js_path}")

        html_out = build_v24_site_page(
            cfg, manifest, len(pdf_paths), len(svg_paths), len(png_paths)
        )
        h_path = out_dir / "print-media.html"
        h_path.write_text(html_out, encoding="utf-8")
        web_paths.append(h_path)
        print(f"Generated Strict-CSP Page: {h_path} ({len(html_out):,} bytes)")

        sn_path = out_dir / "press-kit-print-section-snippet.html"
        sn_path.write_text(
            build_press_kit_snippet(cfg, len(pdf_paths), len(svg_paths), len(png_paths)),
            encoding="utf-8",
        )
        web_paths.append(sn_path)
        print(f"Generated Press-Kit Snippet: {sn_path}")

    if "docs" in formats:
        art_cnt = (
            len(list((base_dir / "artwork").glob("*.jpg")))
            if (base_dir / "artwork").exists()
            else 4
        )
        guide_p = out_dir / "PRINT_MEDIA_PACK_v2.4_GUIDE.md"
        guide_p.write_text(
            build_pack_guide_md(
                cfg, manifest, len(pdf_paths), len(svg_paths), len(png_paths), art_cnt
            ),
            encoding="utf-8",
        )
        doc_paths.append(guide_p)
        print(f"Generated Guide MD: {guide_p} ({guide_p.stat().st_size:,} bytes)")

        cap_p = out_dir / "PRINT_GENERATOR_CAPABILITIES_AND_INSTRUCTIONS.md"
        cap_p.write_text(build_capabilities_and_instructions_md(cfg), encoding="utf-8")
        doc_paths.append(cap_p)
        print(f"Generated Capabilities MD: {cap_p} ({cap_p.stat().st_size:,} bytes)")

        prompt_p = out_dir / "00_SITE_AGENT_INTEGRATION_PROMPT.md"
        prompt_p.write_text(
            build_agent_integration_prompt_md(
                cfg, len(pdf_paths), len(svg_paths), len(png_paths), art_cnt
            ),
            encoding="utf-8",
        )
        doc_paths.append(prompt_p)
        print(f"Generated Agent Prompt MD: {prompt_p} ({prompt_p.stat().st_size:,} bytes)")

    if want_zip:
        package_v24_zips(
            out_dir=out_dir,
            cfg_path=cfg_path,
            base_dir=base_dir,
            pdf_paths=pdf_paths,
            svg_paths=svg_paths,
            png_paths=png_paths,
            doc_paths=doc_paths,
            web_paths=web_paths,
            split_mb=args.split_zip_mb,
        )


if __name__ == "__main__":
    main_v24()
