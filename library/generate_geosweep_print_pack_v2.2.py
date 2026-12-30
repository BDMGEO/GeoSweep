#!/usr/bin/env python3
"""
GeoSweep Print Media Pack Generator — Version 2.1 (Avionics HUD + Standalone Web Page)
======================================================================================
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
  python3 generate_geosweep_print_pack_v2.py
  python3 generate_geosweep_print_pack_v2.py --config print_pack_v2_config.json --out-dir ./output
  python3 generate_geosweep_print_pack_v2.py --no-crop-marks --formats pdf,svg,png,web
"""

from __future__ import annotations

import argparse
from datetime import datetime, timezone
import hashlib
import html
import json
import os
from pathlib import Path
import shutil
import subprocess
from typing import Any

import weasyprint
from reportlab.graphics.barcode import qr as rl_qr


# ---------------------------------------------------------------------------
# Brand Tokens (Calibrated Screen HEX & Press CMYK)
# ---------------------------------------------------------------------------
BRAND_SWATCHES = [
    ("SweepNavy950", "#090F1A", "C92 M80 Y56 K78", "Primary Night HUD canvas & dark print background", "#F8FAFC"),
    ("SweepSlate900", "#0F172A", "C88 M74 Y46 K65", "Elevated HUD glass cards & daylight primary text", "#F8FAFC"),
    ("SweepSlate800", "#1E293B", "C82 M65 Y40 K50", "Secondary dark containers & telemetry panels", "#F8FAFC"),
    ("SweepBorder700", "#334155", "C72 M54 Y36 K30", "1 pt structural hairlines & glass card edges", "#F8FAFC"),
    ("SweepCyan400", "#38BDF8", "C68 M10 Y0 K0", "Radar sweep beam, WGS84 rings, & dark-mode glow", "#090F1A"),
    ("SweepBlue600", "#0284C7", "C88 M35 Y0 K0", "Primary action fills, heading chevron, & GPS puck", "#FFFFFF"),
    ("DayActionBlue", "#0369A1", "C92 M45 Y5 K10", "WCAG AA daylight links, labels, & light badges", "#FFFFFF"),
    ("StatusLiveGreen", "#10B981", "C76 M0 Y58 K0", "LIVE telemetry indicator & zero-tracker badges", "#090F1A"),
    ("StatusWarnAmber", "#F59E0B", "C0 M42 Y96 K0", "STALE >=10m badge, HTTP 429 backoff, & Safe-Mode", "#090F1A"),
    ("Radar Green", "#16A34A", "C82 M10 Y90 K2", "Classic NEXRAD reflectivity (light-moderate dBZ)", "#FFFFFF"),
    ("Radar Yellow", "#FACC15", "C2 M16 Y95 K0", "Classic NEXRAD reflectivity (moderate-heavy dBZ)", "#090F1A"),
    ("Radar Orange", "#F97316", "C0 M66 Y95 K0", "Classic NEXRAD reflectivity (heavy dBZ)", "#090F1A"),
    ("Supercell Red", "#EF4444", "C0 M84 Y76 K0", "Classic NEXRAD supercell core (severe dBZ)", "#FFFFFF"),
]

CUD_SWATCHES = [
    ("CUD Light", "#38BDF8", "Sky Blue"),
    ("CUD Mod", "#0072B2", "Deep Blue"),
    ("CUD Mod-Hvy", "#F0E442", "Yellow"),
    ("CUD Heavy", "#E69F00", "Amber"),
    ("CUD Severe", "#CC79A7", "Magenta"),
    ("CUD Extreme", "#E11D48", "Crimson"),
]


def esc(text: Any) -> str:
    return html.escape(str(text), quote=True)


def make_qr_svg(data: str, size_px: int = 120, fg: str = "#090F1A", bg: str = "#FFFFFF") -> str:
    """Generate a crisp, standards-compliant, scannable vector SVG QR code."""
    widget = rl_qr.QrCodeWidget(data, barLevel="M")
    widget.qr.make()
    matrix = widget.qr.modules
    n = len(matrix)
    quiet = 2
    total = n + quiet * 2
    rects = [
        f'<rect x="{c + quiet}" y="{r + quiet}" width="1" height="1" fill="{fg}"/>'
        for r, row in enumerate(matrix)
        for c, val in enumerate(row)
        if val
    ]
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {total} {total}" '
        f'width="{size_px}" height="{size_px}" shape-rendering="crispEdges">'
        f'<rect width="{total}" height="{total}" fill="{bg}"/>'
        f'{"".join(rects)}</svg>'
    )


def make_qr_group_svg(data: str, x: float, y: float, size: float, fg: str = "#090F1A", bg: str = "#FFFFFF") -> str:
    """Embeddable <g> QR code for standalone vector SVG documents."""
    widget = rl_qr.QrCodeWidget(data, barLevel="M")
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
        f'{"".join(rects)}</g>'
    )


def supercell_emblem_svg(size_px: int = 64, uid: str = "gs", rounded: bool = True) -> str:
    """Official GeoSweep 6-Band Supercell v2 vector emblem."""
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


def radar_hud_v2_svg(width: int = 235, height: int = 216, uid: str = "hud2") -> str:
    """Flashy avionics Night HUD preview matching the approved GeoSweep UI layout."""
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
    <text x="144" y="95" fill="#7DD3FC" font-family="DejaVu Sans Mono, monospace" font-size="7.2" font-weight="bold">1 mi</text>
    <text x="144" y="65" fill="#7DD3FC" font-family="DejaVu Sans Mono, monospace" font-size="7.2" font-weight="bold">2.5 mi</text>
    <text x="144" y="36" fill="#7DD3FC" font-family="DejaVu Sans Mono, monospace" font-size="7.2" font-weight="bold">5 mi</text>
    <polygon points="140,101 148,115 140,111.5 132,115" fill="#0284C7" stroke="#FFFFFF" stroke-width="1.6" stroke-linejoin="round"/>
    <circle cx="140" cy="120" r="6" fill="#0284C7" stroke="#FFFFFF" stroke-width="2.2"/>
    <rect x="81" y="10" width="118" height="21" rx="10.5" fill="#0F172A" fill-opacity="0.92" stroke="#38BDF8" stroke-opacity="0.45" stroke-width="1"/>
    <circle cx="94" cy="20.5" r="3.6" fill="#10B981"/>
    <text x="103" y="23.5" fill="#F8FAFC" font-family="DejaVu Sans Mono, monospace" font-size="8.2" font-weight="bold">LIVE 19:55 UTC</text>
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
    <text x="48" y="238" fill="#94A3B8" font-family="DejaVu Sans Mono, monospace" font-size="6.8">-6h</text>
    <text x="104" y="238" fill="#94A3B8" font-family="DejaVu Sans Mono, monospace" font-size="6.8">-3h</text>
    <text x="158" y="238" fill="#94A3B8" font-family="DejaVu Sans Mono, monospace" font-size="6.8">-1h</text>
    <text x="206" y="238" fill="#F8FAFC" font-family="DejaVu Sans Mono, monospace" font-size="6.8" font-weight="bold">Now</text>
    <rect x="234" y="211" width="26" height="13" rx="4" fill="#1E293B" stroke="#38BDF8" stroke-opacity="0.5" stroke-width="0.8"/>
    <text x="247" y="220" text-anchor="middle" fill="#38BDF8" font-family="DejaVu Sans Mono, monospace" font-size="7" font-weight="bold">1x</text>
    <circle cx="247" cy="235" r="4.2" fill="none" stroke="#94A3B8" stroke-width="1.3" stroke-dasharray="2 1.2"/>
    <circle cx="247" cy="235" r="1.5" fill="#94A3B8"/>
  </g>
  <rect x="2" y="2" width="276" height="254" rx="18" fill="none" stroke="url(#{uid}_border)" stroke-width="1.6"/>
</svg>"""


BASE_CSS = """
  * { box-sizing: border-box; margin: 0; padding: 0; }
  html, body {
    margin: 0; padding: 0;
    font-family: 'Google Sans', 'Liberation Sans', 'DejaVu Sans', sans-serif;
    -webkit-print-color-adjust: exact;
    print-color-adjust: exact;
    font-variant-numeric: tabular-nums;
  }
  .mono {
    font-family: 'Liberation Mono', 'DejaVu Sans Mono', monospace;
    font-variant-numeric: tabular-nums;
  }
  .page-break { break-after: page; page-break-after: always; }
  .page-break:last-child { break-after: auto; page-break-after: auto; }
"""


# ---------------------------------------------------------------------------
# 1. Postcard v2 (6" x 4" + 0.125" bleed, exact 2 pages)
# ---------------------------------------------------------------------------
def build_postcard_v2_html(cfg: dict[str, Any], crop_marks: bool) -> str:
    b = cfg["brand"]
    p = cfg["postcard"]
    bleed = cfg["print_options"]["bleed_in"]
    marks_css = "marks: crop;" if crop_marks else ""
    qr_svg = make_qr_svg(p["qr_url"], size_px=72)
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
    position: absolute; inset: 0;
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
  .qr-card {{ width: 100%; border-collapse: collapse; background: #0F172A; color: #F8FAFC; border-radius: 6pt; margin-bottom: 0.14in; border: 0.75pt solid #334155; }}
  .qr-card td {{ vertical-align: middle; padding: 0.08in; }}
  .qr-card td.qr-td {{ width: 0.92in; padding-right: 0.04in; }}
  .qr-plate {{ display: inline-block; width: 0.84in; height: 0.84in; background: #FFFFFF; padding: 2.5pt; border-radius: 3.5pt; line-height: 0; }}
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
      <table class="qr-card"><tr>
        <td class="qr-td"><div class="qr-plate">{qr_svg}</div></td>
        <td class="qr-copy">
          <h4>{esc(p["cta_title"])}</h4>
          <p>{esc(p["cta_subtitle"])}</p>
          <div class="qr-url mono">{esc(b["website_display"])}/beta.html</div>
        </td>
      </tr></table>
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
def build_slick_sheet_v2_html(cfg: dict[str, Any], crop_marks: bool) -> str:
    b = cfg["brand"]
    s = cfg["slick_sheet"]
    bleed = cfg["print_options"]["bleed_in"]
    marks_css = "marks: crop;" if crop_marks else ""
    emblem_lg = supercell_emblem_svg(size_px=46, uid="ss2_h")
    emblem_sm = supercell_emblem_svg(size_px=28, uid="ss2_p2")
    hud_svg = radar_hud_v2_svg(width=232, height=214, uid="ss2_hud")
    qr_svg = make_qr_svg(s["qr_url"], size_px=84)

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
  .hero-grid-bg {{ position: absolute; inset: 0; background-image: linear-gradient(rgba(56, 189, 248, 0.045) 1px, transparent 1px), linear-gradient(90deg, rgba(56, 189, 248, 0.045) 1px, transparent 1px); background-size: 0.38in 0.38in; }}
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
  .qr-wrap {{ background: #FFFFFF; padding: 4.5pt; border-radius: 6pt; line-height: 0; }}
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
        <p>Explore full operator documentation, live OGC starter feed directories, self-hosting recipes for <span class="mono">pygeoapi</span> over Tailscale, and Android Closed Beta installation options.</p>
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
  .card-grid-bg { position: absolute; inset: 0; background-image: linear-gradient(rgba(56, 189, 248, 0.05) 1px, transparent 1px), linear-gradient(90deg, rgba(56, 189, 248, 0.05) 1px, transparent 1px); background-size: 0.28in 0.28in; }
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
  .nb-right { position: absolute; top: 0.26in; right: 0.22in; width: 0.96in; text-align: center; }
  .qr-plate-sm { display: inline-block; background: #FFFFFF; padding: 3.5pt; border-radius: 5pt; line-height: 0; }
  .qr-cap { font-size: 5.6pt; color: #94A3B8; margin-top: 4pt; }

  .card-day-front { background: #FFFFFF; color: #0F172A; }
  .rail-day { position: absolute; top: 0; bottom: 0; left: 0; width: 0.075in; background: linear-gradient(180deg, #0369A1 0%, #0284C7 58%, #10B981 100%); }
  .df-brand { font-size: 13pt; font-weight: 700; letter-spacing: -0.02em; color: #0F172A; }
  .df-app { font-size: 6.4pt; color: #0369A1; font-weight: 700; }
  .df-name { font-size: 11.2pt; font-weight: 700; color: #0F172A; }
  .df-role { font-size: 7.5pt; color: #475569; margin-top: 1.5pt; }
  .df-foot { position: absolute; bottom: 0.16in; left: 0.25in; right: 0.20in; border-top: 0.6pt solid #CBD5E1; padding-top: 5pt; font-size: 6.6pt; line-height: 1.48; color: #334155; }
  .lbl-d { color: #0369A1; font-weight: 700; margin-right: 3pt; }
"""


def _card_pair_html(cfg: dict[str, Any], theme: str, uid: str) -> tuple[str, str]:
    b = cfg["brand"]
    c = cfg["contact_card"]
    qr_svg = make_qr_svg(c["qr_url"], size_px=68)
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


def build_contact_cards_v2_html(cfg: dict[str, Any], crop_marks: bool) -> str:
    bleed = cfg["print_options"]["bleed_in"]
    marks_css = "marks: crop;" if crop_marks else ""
    nf, nb = _card_pair_html(cfg, "night", "cc2_n")
    df, db = _card_pair_html(cfg, "day", "cc2_d")
    return f"""<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"/><style>
  @page {{ size: 3.5in 2.0in; bleed: {bleed}in; margin: 0; {marks_css} }}
  {BASE_CSS} {CARD_CSS_V2}
</style></head><body>{nf}{nb}{df}{db}</body></html>"""


def build_contact_cards_10up_v2_html(cfg: dict[str, Any]) -> str:
    nf, nb = _card_pair_html(cfg, "night", "u10_2")
    nf_slot = nf.replace(" page-break", "")
    nb_slot = nb.replace(" page-break", "")
    rows_f = "".join(f'<tr><td class="slot">{nf_slot}</td><td class="slot">{nf_slot}</td></tr>' for _ in range(5))
    rows_b = "".join(f'<tr><td class="slot">{nb_slot}</td><td class="slot">{nb_slot}</td></tr>' for _ in range(5))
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
def build_brand_guide_v2_html(cfg: dict[str, Any]) -> str:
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
  .sw-chip {{ height: 21pt; display: flex; align-items: center; padding: 0 7pt; font-size: 7.2pt; font-weight: 700; font-family: 'Liberation Mono', monospace; }}
  .sw-meta {{ padding: 4.5pt 6.5pt; }}
  .sw-name {{ font-size: 7.5pt; font-weight: 700; color: #0F172A; }}
  .sw-cmyk {{ font-size: 6.3pt; color: #0369A1; margin: 1pt 0; }}
  .sw-use {{ font-size: 6.1pt; color: #475569; line-height: 1.26; }}
  .cud-strip {{ display: flex; gap: 8pt; background: #F8FAFC; border: 0.75pt solid #CBD5E1; border-radius: 7pt; padding: 7pt 10pt; align-items: center; }}
  .cud-stop {{ flex: 1; text-align: center; }}
  .cud-dot {{ height: 12pt; border-radius: 3pt; margin-bottom: 3pt; }}
  .spec-tbl {{ width: 100%; border-collapse: collapse; font-size: 7.6pt; }}
  .spec-tbl th {{ background: #0F172A; color: #FFFFFF; text-align: left; padding: 5.5pt 7pt; }}
  .spec-tbl td {{ padding: 5.5pt 7pt; border-bottom: 0.6pt solid #E2E8F0; color: #334155; vertical-align: top; }}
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
    <div><h1>{esc(b["name"])} Print Brand Guide &amp; Color Calibration (v2)</h1><p>Supercell v2 Emblem Rules, HEX/CMYK Press Swatches, &amp; Colorblind-Safe (CUD) Reference</p></div>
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
          <tr><td><strong>10-Up Office Sheet</strong><br/>(Duplex Letter)</td><td class="mono">8.5" &times; 11.0"</td><td class="mono">No bleed (cut marks)</td><td class="mono">0.45" / 0.75"</td><td>80–110 lb White Cardstock, 100% Actual Size (disable Fit to Page), duplex Flip on Long Edge.</td></tr>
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
        python3 generate_geosweep_print_pack_v2.py --config print_pack_v2_config.json --out-dir ./output<br/><br/>
        # Export digital/web PDFs without printer crop marks<br/>
        python3 generate_geosweep_print_pack_v2.py --no-crop-marks --formats pdf,svg,png,web
      </div>
    </div>
  </div>
  <div class="footer"><span><strong>{esc(b["name"])}</strong> {esc(b["version"])} &bull; {esc(b["support_email"])}</span><span class="mono">Page 2 of 2</span></div>
</div>
</body></html>"""


# ---------------------------------------------------------------------------
# 5. Standalone Vector SVG Generators
# ---------------------------------------------------------------------------
def build_standalone_svgs(cfg: dict[str, Any], svg_dir: Path) -> list[Path]:
    svg_dir.mkdir(parents=True, exist_ok=True)
    b = cfg["brand"]
    c = cfg["contact_card"]
    p = cfg["postcard"]
    written: list[Path] = []

    def write_svg(name: str, content: str) -> None:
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
  <text x="214" y="106" fill="#FFFFFF" font-family="Google Sans, Liberation Sans, sans-serif" font-size="52" font-weight="700">{esc(b["name"])}</text>
  <text x="216" y="142" fill="#38BDF8" font-family="Liberation Mono, monospace" font-size="24" font-weight="700">{esc(b["app_id"])} • {esc(b["version"])}</text>
  <text x="76" y="295" fill="#FFFFFF" font-family="Google Sans, Liberation Sans, sans-serif" font-size="44" font-weight="700">{esc(c["name"])}</text>
  <text x="76" y="340" fill="#94A3B8" font-family="Google Sans, Liberation Sans, sans-serif" font-size="29">{esc(c["title"])}</text>
  <line x1="76" y1="436" x2="974" y2="436" stroke="#38BDF8" stroke-opacity="0.32" stroke-width="2"/>
  <text x="76" y="486" fill="#CBD5E1" font-family="Liberation Mono, monospace" font-size="26"><tspan fill="#38BDF8" font-weight="700">E </tspan>{esc(c["email"])}</text>
  <text x="76" y="534" fill="#CBD5E1" font-family="Liberation Mono, monospace" font-size="26"><tspan fill="#38BDF8" font-weight="700">W </tspan>{esc(c["website"])}  •  {esc(c["location"])}</text>
</svg>""",
    )

    emb_b = supercell_emblem_svg(96, "ccnb_e", True).replace("<svg ", '<svg x="66" y="64" ')
    qr_g = make_qr_group_svg(c["qr_url"], x=710, y=108, size=252)
    write_svg(
        "GeoSweep_ContactCard_Night_Back_v2.svg",
        f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1050 600" width="1050" height="600">
  <defs><linearGradient id="nb_bar" x1="0" y1="0" x2="1" y2="0"><stop offset="0%" stop-color="#0284C7"/><stop offset="55%" stop-color="#38BDF8"/><stop offset="100%" stop-color="#10B981"/></linearGradient></defs>
  <rect width="1050" height="600" fill="#0F172A"/><rect width="1050" height="16" fill="url(#nb_bar)"/>
  {emb_b}
  <text x="184" y="128" fill="#FFFFFF" font-family="Google Sans, Liberation Sans, sans-serif" font-size="48" font-weight="700">{esc(b["name"])}</text>
  <text x="66" y="226" fill="#CBD5E1" font-family="Google Sans, Liberation Sans, sans-serif" font-size="30">{esc(b["short_tagline"])}</text>
  <rect x="66" y="274" width="136" height="44" rx="22" fill="#1E293B" stroke="#38BDF8" stroke-opacity="0.45" stroke-width="2"/>
  <text x="134" y="304" text-anchor="middle" fill="#38BDF8" font-family="Google Sans, sans-serif" font-size="22" font-weight="700">Phone</text>
  <rect x="218" y="274" width="146" height="44" rx="22" fill="#1E293B" stroke="#38BDF8" stroke-opacity="0.45" stroke-width="2"/>
  <text x="291" y="304" text-anchor="middle" fill="#38BDF8" font-family="Google Sans, sans-serif" font-size="22" font-weight="700">Widget</text>
  <rect x="380" y="274" width="218" height="44" rx="22" fill="#1E293B" stroke="#38BDF8" stroke-opacity="0.45" stroke-width="2"/>
  <text x="489" y="304" text-anchor="middle" fill="#38BDF8" font-family="Google Sans, sans-serif" font-size="22" font-weight="700">Android Auto</text>
  <text x="66" y="528" fill="#10B981" font-family="Liberation Mono, monospace" font-size="30" font-weight="700">{esc(c["website"])}</text>
  <rect x="694" y="92" width="284" height="284" rx="18" fill="#FFFFFF"/>{qr_g}
  <text x="836" y="424" text-anchor="middle" fill="#94A3B8" font-family="Liberation Mono, monospace" font-size="22">{esc(c["qr_label"])}</text>
</svg>""",
    )

    emb_d = supercell_emblem_svg(112, "ccdf_e", True).replace("<svg ", '<svg x="74" y="54" ')
    write_svg(
        "GeoSweep_ContactCard_Day_Front_v2.svg",
        f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1050 600" width="1050" height="600">
  <defs><linearGradient id="df_rail" x1="0" y1="0" x2="0" y2="1"><stop offset="0%" stop-color="#0369A1"/><stop offset="58%" stop-color="#0284C7"/><stop offset="100%" stop-color="#10B981"/></linearGradient></defs>
  <rect width="1050" height="600" fill="#FFFFFF"/><rect width="24" height="600" fill="url(#df_rail)"/>
  {emb_d}
  <text x="214" y="106" fill="#0F172A" font-family="Google Sans, Liberation Sans, sans-serif" font-size="52" font-weight="700">{esc(b["name"])}</text>
  <text x="216" y="142" fill="#0369A1" font-family="Liberation Mono, monospace" font-size="24" font-weight="700">{esc(b["app_id"])} • {esc(b["version"])}</text>
  <text x="76" y="295" fill="#0F172A" font-family="Google Sans, Liberation Sans, sans-serif" font-size="44" font-weight="700">{esc(c["name"])}</text>
  <text x="76" y="340" fill="#475569" font-family="Google Sans, Liberation Sans, sans-serif" font-size="29">{esc(c["title"])}</text>
  <line x1="76" y1="436" x2="974" y2="436" stroke="#CBD5E1" stroke-width="2"/>
  <text x="76" y="486" fill="#334155" font-family="Liberation Mono, monospace" font-size="26"><tspan fill="#0369A1" font-weight="700">E </tspan>{esc(c["email"])}</text>
  <text x="76" y="534" fill="#334155" font-family="Liberation Mono, monospace" font-size="26"><tspan fill="#0369A1" font-weight="700">W </tspan>{esc(c["website"])}  •  {esc(c["location"])}</text>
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
  <text x="168" y="114" fill="#FFFFFF" font-family="Google Sans, Liberation Sans, sans-serif" font-size="44" font-weight="700">{esc(b["name"])}</text>
  <text x="392" y="110" fill="#38BDF8" font-family="Liberation Mono, monospace" font-size="20" font-weight="700">{esc(b["version"])}</text>
  <text x="64" y="204" fill="#38BDF8" font-family="Liberation Mono, monospace" font-size="17" font-weight="700" letter-spacing="2">{esc(p["eyebrow"])}</text>
  <text x="64" y="274" fill="#FFFFFF" font-family="Google Sans, Liberation Sans, sans-serif" font-size="48" font-weight="700">Live weather radar and</text>
  <text x="64" y="330" fill="#FFFFFF" font-family="Google Sans, Liberation Sans, sans-serif" font-size="48" font-weight="700">storm distance rings.</text>
  <text x="64" y="394" fill="#CBD5E1" font-family="Google Sans, Liberation Sans, sans-serif" font-size="22">Track approaching storms with 6-hour playback,</text>
  <text x="64" y="426" fill="#CBD5E1" font-family="Google Sans, Liberation Sans, sans-serif" font-size="22">true 1 mi, 2.5 mi, and 5 mi geodesic rings, and</text>
  <text x="64" y="458" fill="#CBD5E1" font-family="Google Sans, Liberation Sans, sans-serif" font-size="22">zero ad trackers—built on open OGC standards.</text>
  <rect x="64" y="510" width="168" height="44" rx="22" fill="#0F172A" stroke="#38BDF8" stroke-opacity="0.5" stroke-width="1.8"/>
  <text x="148" y="539" text-anchor="middle" fill="#E0F2FE" font-family="Google Sans, sans-serif" font-size="18" font-weight="700">Zero Ad SDKs</text>
  <rect x="246" y="510" width="194" height="44" rx="22" fill="#0F172A" stroke="#38BDF8" stroke-opacity="0.5" stroke-width="1.8"/>
  <text x="343" y="539" text-anchor="middle" fill="#E0F2FE" font-family="Google Sans, sans-serif" font-size="18" font-weight="700">6-Hour Playback</text>
  <rect x="64" y="568" width="234" height="44" rx="22" fill="#0F172A" stroke="#38BDF8" stroke-opacity="0.5" stroke-width="1.8"/>
  <text x="181" y="597" text-anchor="middle" fill="#E0F2FE" font-family="Google Sans, sans-serif" font-size="18" font-weight="700">OGC Open Standards</text>
  {hud_p}
  <line x1="64" y1="714" x2="1136" y2="714" stroke="#38BDF8" stroke-opacity="0.28" stroke-width="1.5"/>
  <circle cx="74" cy="752" r="7" fill="#10B981"/>
  <text x="92" y="759" fill="#94A3B8" font-family="Google Sans, sans-serif" font-size="20">Zero Ad SDKs • Open OGC Standards • Local-First GPS</text>
  <text x="1136" y="759" text-anchor="end" fill="#38BDF8" font-family="Liberation Mono, monospace" font-size="24" font-weight="700">{esc(b["website_display"])}</text>
</svg>""",
    )

    qr_pb = make_qr_group_svg(p["qr_url"], x=712, y=282, size=146)
    write_svg(
        "GeoSweep_Postcard_Back_v2.svg",
        f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1200 800" width="1200" height="800">
  <defs><linearGradient id="pb_bar" x1="0" y1="0" x2="1" y2="0"><stop offset="0%" stop-color="#0369A1"/><stop offset="60%" stop-color="#0284C7"/><stop offset="100%" stop-color="#10B981"/></linearGradient></defs>
  <rect width="1200" height="800" fill="#FFFFFF"/><rect width="1200" height="12" fill="url(#pb_bar)"/>
  <line x1="650" y1="56" x2="650" y2="744" stroke="#CBD5E1" stroke-width="2"/>
  <text x="56" y="88" fill="#0369A1" font-family="Google Sans, sans-serif" font-size="16" font-weight="700" letter-spacing="2">GEOSWEEP • OPEN GEOSPATIAL RADAR</text>
  <text x="56" y="132" fill="#0F172A" font-family="Google Sans, sans-serif" font-size="28" font-weight="700">Built for Storm Trackers, Commuters,</text>
  <text x="56" y="166" fill="#0F172A" font-family="Google Sans, sans-serif" font-size="28" font-weight="700">and GIS Operators</text>
  <text x="56" y="232" fill="#334155" font-family="Google Sans, sans-serif" font-size="19"><tspan fill="#0284C7" font-weight="700">▸ </tspan>Phone HUD, Glance Widgets (4×2 &amp; 2×2), &amp; Android Auto</text>
  <text x="56" y="286" fill="#334155" font-family="Google Sans, sans-serif" font-size="19"><tspan fill="#0284C7" font-weight="700">▸ </tspan>Stream NOAA NEXRAD, GOES-East IR, &amp; custom OGC</text>
  <text x="56" y="340" fill="#334155" font-family="Google Sans, sans-serif" font-size="19"><tspan fill="#0284C7" font-weight="700">▸ </tspan>Persistent offline basemaps &amp; Colorblind-Safe (CUD)</text>
  <text x="56" y="394" fill="#334155" font-family="Google Sans, sans-serif" font-size="19"><tspan fill="#0284C7" font-weight="700">▸ </tspan>Zero ad SDKs, Keystore AES-GCM, &amp; local .geojsonl</text>
  <line x1="56" y1="670" x2="612" y2="670" stroke="#E2E8F0" stroke-width="1.5"/>
  <text x="56" y="704" fill="#64748B" font-family="Google Sans, sans-serif" font-size="14">Situational awareness only; not for official NOAA/NWS warnings.</text>
  <text x="56" y="726" fill="#64748B" font-family="Google Sans, sans-serif" font-size="14">{esc(b["attribution"])}</text>
  <text x="692" y="92" fill="#475569" font-family="Google Sans, sans-serif" font-size="17">{esc(p["return_address"][0])}</text>
  <text x="692" y="118" fill="#475569" font-family="Liberation Mono, monospace" font-size="16">{esc(p["return_address"][1])}</text>
  <text x="692" y="144" fill="#475569" font-family="Liberation Mono, monospace" font-size="16">{esc(p["return_address"][2])}</text>
  <rect x="996" y="64" width="144" height="160" rx="8" fill="none" stroke="#94A3B8" stroke-width="2" stroke-dasharray="8 6"/>
  <text x="1068" y="140" text-anchor="middle" fill="#64748B" font-family="Google Sans, sans-serif" font-size="14">PLACE</text>
  <text x="1068" y="160" text-anchor="middle" fill="#64748B" font-family="Google Sans, sans-serif" font-size="14">STAMP HERE</text>
  <rect x="692" y="264" width="448" height="184" rx="14" fill="#0F172A"/>
  <rect x="706" y="276" width="158" height="158" rx="8" fill="#FFFFFF"/>{qr_pb}
  <text x="884" y="318" fill="#FFFFFF" font-family="Google Sans, sans-serif" font-size="20" font-weight="700">{esc(p["cta_title"])}</text>
  <text x="884" y="348" fill="#CBD5E1" font-family="Google Sans, sans-serif" font-size="15">Scan for docs, OGC feeds,</text>
  <text x="884" y="370" fill="#CBD5E1" font-family="Google Sans, sans-serif" font-size="15">&amp; Android beta options.</text>
  <text x="884" y="410" fill="#38BDF8" font-family="Liberation Mono, monospace" font-size="16" font-weight="700">geosweep.app/beta.html</text>
  <line x1="692" y1="554" x2="1140" y2="554" stroke="#CBD5E1" stroke-width="2"/>
  <line x1="692" y1="628" x2="1140" y2="628" stroke="#CBD5E1" stroke-width="2"/>
  <line x1="692" y1="702" x2="1140" y2="702" stroke="#CBD5E1" stroke-width="2"/>
</svg>""",
    )
    return written


# ---------------------------------------------------------------------------
# 6. High-Resolution 300 DPI PNG Renderer (via pdftoppm)
# ---------------------------------------------------------------------------
def render_pngs_from_pdfs(pdf_paths: dict[str, Path], png_dir: Path, dpi: int = 300) -> list[Path]:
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
def build_standalone_print_media_page(cfg: dict[str, Any], manifest: dict[str, Any]) -> str:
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
        <a class="btn btn-primary btn-sm" href="./beta.html">Join Beta</a>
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
              <p style="margin-top:6px;">Full-bleed Night HUD radar front showcasing 1 mi, 2.5 mi, and 5 mi geodesic rings, paired with a USPS First-Class mailable Daylight back and scannable Closed Beta QR code.</p>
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
          <p>All copy, contact details, version numbers, and QR destinations live in <a href="{esc(base_url)}print_pack_v2_config.json" download><code>print_pack_v2_config.json</code></a>. Edit the JSON and run <a href="{esc(base_url)}generate_geosweep_print_pack_v2.py" download><code>generate_geosweep_print_pack_v2.py</code></a> to rebuild every PDF, SVG, 300 DPI PNG, manifest, and this standalone page.</p>
        </div>

        <div class="code-card">
          <button type="button" class="code-copy-btn" data-copy="pip install weasyprint reportlab&#10;python3 generate_geosweep_print_pack_v2.py --config print_pack_v2_config.json --out-dir ./output">Copy CLI</button>
          <pre class="tnum"># 1. Install Python dependencies (plus poppler-utils for pdftoppm PNG export)
pip install weasyprint reportlab

# 2. Regenerate all PDFs, SVGs, 300 DPI PNGs, SHA-256 manifest, and print-media.html
python3 generate_geosweep_print_pack_v2.py --config print_pack_v2_config.json --out-dir ./output

# 3. Optional: export web/digital PDFs without printer crop marks
python3 generate_geosweep_print_pack_v2.py --no-crop-marks --formats pdf,svg,png,web</pre>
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
            <li><a href="./beta.html">Closed Beta</a></li>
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
    with path.open("rb") as stream:
        size = os.fstat(stream.fileno()).st_size
        return size, hashlib.file_digest(stream, "sha256").hexdigest()


def build_web_integration_assets(
    cfg: dict[str, Any],
    out_dir: Path,
    pdf_paths: dict[str, Path],
    svg_paths: list[Path],
    png_paths: list[Path],
) -> None:
    b = cfg["brand"]
    w = cfg["website_integration"]
    base_url = w["base_download_path"]

    def file_entry(path: Path, rel_group: str, fmt: str, title: str, dims: str, alt: str) -> dict[str, Any]:
        size_bytes, digest = file_metadata(path)
        return {
            "filename": path.name,
            "path": f"{base_url}{rel_group}{path.name}",
            "format": fmt,
            "title": title,
            "dimensions": dims,
            "sizeBytes": size_bytes,
            "sizeHuman": f"{size_bytes / 1024:.1f} KB" if size_bytes < 1024 * 1024 else f"{size_bytes / (1024 * 1024):.2f} MB",
            "sha256": digest,
            "alt": alt[:140],
        }

    entries: list[dict[str, Any]] = []
    pdf_meta = {
        "postcard": ("6\" × 4\" Postcard (Print-Ready)", "6.25\" × 4.25\" (w/ 0.125\" bleed)", "GeoSweep Night HUD postcard front and USPS-mailable back with QR code."),
        "slicksheet": ("Product Slick Sheet / One-Pager", "8.5\" × 11\" US Letter (2 pages)", "GeoSweep two-page product one-pager and technical OGC specification sheet."),
        "cards": ("Contact Cards (Night & Day Editions)", "3.5\" × 2.0\" (w/ 0.125\" bleed)", "GeoSweep Night HUD and Daylight business contact cards with scannable QR codes."),
        "cards10up": ("Contact Cards 10-Up Office Sheet", "8.5\" × 11\" US Letter (Duplex)", "GeoSweep 10-up duplex letter sheet of contact cards with hairline cut marks."),
        "brandguide": ("Print Brand Guide & Color Specs", "8.5\" × 11\" US Letter (2 pages)", "GeoSweep Supercell v2 clear-space rules, HEX/CMYK swatches, and CUD palette."),
    }
    for k, path in pdf_paths.items():
        if path.exists():
            title, dims, alt = pdf_meta[k]
            entries.append(file_entry(path, "", "PDF", title, dims, alt))
    for path in svg_paths:
        entries.append(file_entry(path, "svg/", "SVG", path.stem.replace("_", " "), "Scalable Vector", f"GeoSweep scalable vector graphic: {path.stem.replace('_', ' ')}."))
    for path in png_paths:
        entries.append(file_entry(path, "png/", "PNG", path.stem.replace("_", " "), f"{cfg['print_options']['png_dpi']} DPI", f"GeoSweep high-resolution preview: {path.stem.replace('_', ' ')}."))

    manifest = {
        "product": b["name"],
        "version": b["version"],
        "packVersion": cfg["schema_version"],
        "updatedUtc": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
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
    output_path.parent.mkdir(parents=True, exist_ok=True)
    weasyprint.HTML(string=html_str).write_pdf(str(output_path))
    print(f"Generated PDF: {output_path} ({output_path.stat().st_size:,} bytes)")
    return output_path


def main() -> None:
    parser = argparse.ArgumentParser(description="Generate GeoSweep Print Media Pack v2.1 (PDF, SVG, PNG, Standalone Web Page).")
    parser.add_argument("--config", default="print_pack_v2_config.json", help="Path to JSON configuration file.")
    parser.add_argument("--out-dir", default=".", help="Output directory for generated assets.")
    parser.add_argument("--no-crop-marks", action="store_true", help="Omit printer crop marks on PDFs.")
    parser.add_argument("--formats", default="pdf,svg,png,web", help="Comma-separated formats: pdf,svg,png,web")
    parser.add_argument("--dpi", type=int, default=None, help="Override PNG export DPI (default from config: 300).")
    args = parser.parse_args()

    cfg = json.loads(Path(args.config).read_text(encoding="utf-8"))
    crop_marks = False if args.no_crop_marks else bool(cfg.get("print_options", {}).get("include_crop_marks", True))
    dpi = args.dpi or int(cfg.get("print_options", {}).get("png_dpi", 300))
    formats = {f.strip().lower() for f in args.formats.split(",") if f.strip()}
    out_dir = Path(args.out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)

    pdf_paths: dict[str, Path] = {}
    svg_paths: list[Path] = []
    png_paths: list[Path] = []

    if "pdf" in formats or "png" in formats:
        pdf_paths["postcard"] = render_pdf(build_postcard_v2_html(cfg, crop_marks), out_dir / "GeoSweep_Postcard_6x4_PrintReady_v2.pdf")
        pdf_paths["slicksheet"] = render_pdf(build_slick_sheet_v2_html(cfg, crop_marks), out_dir / "GeoSweep_SlickSheet_OnePager_8.5x11_v2.pdf")
        pdf_paths["cards"] = render_pdf(build_contact_cards_v2_html(cfg, crop_marks), out_dir / "GeoSweep_ContactCards_3.5x2_PrintReady_v2.pdf")
        pdf_paths["cards10up"] = render_pdf(build_contact_cards_10up_v2_html(cfg), out_dir / "GeoSweep_ContactCards_10Up_LetterSheet_v2.pdf")
        pdf_paths["brandguide"] = render_pdf(build_brand_guide_v2_html(cfg), out_dir / "GeoSweep_Print_Brand_Guide_and_Specs_v2.pdf")

    if "svg" in formats:
        svg_paths = build_standalone_svgs(cfg, out_dir / "svg")

    if "png" in formats:
        png_paths = render_pngs_from_pdfs(pdf_paths, out_dir / "png", dpi=dpi)

    if "web" in formats:
        build_web_integration_assets(cfg, out_dir, pdf_paths, svg_paths, png_paths)




# ---------------------------------------------------------------------------
# V2.2 GRAPHICS-HEAVY PRINT EDITIONS (Full-Bleed Artwork Integration)
# ---------------------------------------------------------------------------
import base64


def _artwork_data_uri(rel_path: str, base_dir: Path) -> str:
    """Resolve artwork path and encode as base64 data URI for lossless WeasyPrint embedding."""
    candidates = [base_dir / rel_path, Path(rel_path), Path("artwork") / Path(rel_path).name]
    for p in candidates:
        if p.exists():
            ext = p.suffix.lower().lstrip(".")
            mime = "image/jpeg" if ext in ("jpg", "jpeg") else f"image/{ext or 'png'}"
            b64 = base64.b64encode(p.read_bytes()).decode("ascii")
            return f"data:{mime};base64,{b64}"
    return ""


def build_graphic_postcard_html(cfg: dict[str, Any], theme: dict[str, Any], crop_marks: bool, base_dir: Path) -> str:
    """Full-bleed 6" x 4" (+0.125" bleed) Graphics-Heavy Postcard: Edge-to-Edge Artwork Front + Matched Mailable Back."""
    b = cfg["brand"]
    p = cfg["postcard"]
    bleed = cfg["print_options"]["bleed_in"]
    marks_css = "marks: crop;" if crop_marks else ""
    img_uri = _artwork_data_uri(theme["artwork"], base_dir)
    qr_svg = make_qr_svg(p["qr_url"], size_px=72)
    bullets_html = "".join(f"<li>{esc(x)}</li>" for x in p["back_bullets"])
    ret_html = "<br/>".join(esc(x) for x in p["return_address"])
    accent = theme.get("accent", "#38BDF8")

    return f"""<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"/><style>
  @page {{ size: 6in 4in; bleed: {bleed}in; margin: 0; {marks_css} }}
  {BASE_CSS}
  .pc-page {{ width: 6in; height: 4in; position: relative; overflow: visible; }}
  .pc-art-front {{
    width: 6in; height: 4in; position: relative; background: #090F1A;
  }}
  .full-bleed-img {{
    position: absolute;
    top: -{bleed}in; left: -{bleed}in;
    width: {6.0 + 2 * bleed:.3f}in;
    height: {4.0 + 2 * bleed:.3f}in;
    object-fit: cover;
    display: block;
  }}
  .pc-back {{
    width: 6in; height: 4in; position: relative; overflow: hidden;
    background: #FFFFFF; color: #0F172A; padding: 0.22in 0.24in;
  }}
  .back-accent {{
    position: absolute; top: 0; left: 0; right: 0; height: 0.055in;
    background: linear-gradient(90deg, {accent} 0%, #0284C7 55%, #10B981 100%);
  }}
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
  .mail-top {{ display: flex; justify-content: space-between; align-items: flex-start; margin-bottom: 0.12in; }}
  .ret-addr {{ font-size: 6.3pt; line-height: 1.35; color: #475569; }}
  .stamp-box {{ width: 0.68in; height: 0.76in; border: 0.75pt dashed #94A3B8; border-radius: 3pt; display: flex; flex-direction: column; align-items: center; justify-content: center; text-align: center; font-size: 5.6pt; line-height: 1.35; color: #64748B; text-transform: uppercase; letter-spacing: 0.06em; }}
  .qr-card {{ width: 100%; border-collapse: collapse; background: #0F172A; color: #F8FAFC; border-radius: 6pt; margin-bottom: 0.14in; border: 0.75pt solid #334155; }}
  .qr-card td {{ vertical-align: middle; padding: 0.08in; }}
  .qr-card td.qr-td {{ width: 0.92in; padding-right: 0.04in; }}
  .qr-plate {{ display: inline-block; width: 0.84in; height: 0.84in; background: #FFFFFF; padding: 2.5pt; border-radius: 3.5pt; line-height: 0; }}
  .qr-copy h4 {{ font-size: 7.8pt; font-weight: 700; color: #FFFFFF; margin-bottom: 2pt; }}
  .qr-copy p {{ font-size: 6.1pt; line-height: 1.3; color: #CBD5E1; }}
  .qr-url {{ font-size: 6.4pt; font-weight: 700; color: #38BDF8; margin-top: 3pt; }}
  .addr-line {{ border-bottom: 0.75pt solid #CBD5E1; height: 0.24in; }}
</style></head><body>

<div class="pc-art-front page-break">
  <img class="full-bleed-img" src="{img_uri}" alt="{esc(theme['title'])}" />
</div>

<div class="pc-back page-break">
  <div class="back-accent"></div>
  <table class="back-table"><tr>
    <td class="back-left">
      <div class="back-kicker">{esc(theme["back_kicker"])}</div>
      <div class="back-h2">{esc(theme["back_heading"])}</div>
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
      <table class="qr-card"><tr>
        <td class="qr-td"><div class="qr-plate">{qr_svg}</div></td>
        <td class="qr-copy">
          <h4>{esc(p["cta_title"])}</h4>
          <p>{esc(p["cta_subtitle"])}</p>
          <div class="qr-url mono">{esc(b["website_display"])}/beta.html</div>
        </td>
      </tr></table>
      <div class="addr-line"></div>
      <div class="addr-line"></div>
      <div class="addr-line"></div>
    </td>
  </tr></table>
</div>
</body></html>"""


def build_graphic_contact_cards_html(cfg: dict[str, Any], crop_marks: bool, base_dir: Path) -> str:
    """8-page 3.5" x 2.0" (+0.125" bleed) Graphics-Heavy Contact Card Suite (4 visual styles x Front & Back)."""
    b = cfg["brand"]
    c = cfg["contact_card"]
    bleed = cfg["print_options"]["bleed_in"]
    marks_css = "marks: crop;" if crop_marks else ""
    qr_svg = make_qr_svg(c["qr_url"], size_px=64)

    pages: list[str] = []
    for idx, theme in enumerate(cfg.get("graphic_themes", [])):
        img_uri = _artwork_data_uri(theme["artwork"], base_dir)
        emb = supercell_emblem_svg(size_px=30, uid=f"gcc_{idx}")
        is_light = theme.get("mode") == "light"
        panel_bg = "rgba(255, 255, 255, 0.90)" if is_light else "rgba(9, 15, 26, 0.84)"
        panel_border = "rgba(3, 105, 161, 0.45)" if is_light else "rgba(56, 189, 248, 0.45)"
        txt_main = "#0F172A" if is_light else "#FFFFFF"
        txt_sub = "#475569" if is_light else "#CBD5E1"
        lbl_col = "#0369A1" if is_light else "#38BDF8"
        pills = "".join(f'<span>{esc(pl)}</span>' for pl in theme.get("card_pills", []))

        # FRONT: Full-bleed artwork + sleek frosted contact card panel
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
  </div>
</div>""")

        # BACK: Full-bleed artwork + right-side dark glass QR plate & pills
        pages.append(f"""<div class="gcard page-break">
  <img class="gcard-bg" src="{img_uri}" alt="" />
  <div class="gback-scrim"></div>
  <div class="gback-left">
    <div class="gb-title">{esc(theme["title"])}</div>
    <div class="gb-sub">{esc(b["short_tagline"])}</div>
    <div class="gb-pills">{pills}</div>
    <div class="gb-url mono">{esc(c["website"])}</div>
  </div>
  <div class="gback-qr">
    <div class="qr-plate-xs">{qr_svg}</div>
    <div class="qr-cap-xs mono">{esc(c["qr_label"])}</div>
  </div>
</div>""")

    return f"""<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"/><style>
  @page {{ size: 3.5in 2.0in; bleed: {bleed}in; margin: 0; {marks_css} }}
  {BASE_CSS}
  .gcard {{ width: 3.5in; height: 2.0in; position: relative; overflow: visible; background: #090F1A; }}
  .gcard-bg {{
    position: absolute; top: -{bleed}in; left: -{bleed}in;
    width: {3.5 + 2 * bleed:.3f}in; height: {2.0 + 2 * bleed:.3f}in;
    object-fit: cover; display: block;
  }}
  .gcard-panel {{
    position: absolute; top: 0.14in; left: 0.16in; bottom: 0.14in; width: 2.48in;
    border: 0.8pt solid; border-radius: 8pt; padding: 0.13in 0.15in;
  }}
  .gp-head {{ display: flex; align-items: center; gap: 0.08in; margin-bottom: 0.08in; }}
  .gp-brand {{ font-size: 11.5pt; font-weight: 700; letter-spacing: -0.02em; }}
  .gp-app {{ font-size: 5.8pt; font-weight: 700; }}
  .gp-name {{ font-size: 10.6pt; font-weight: 700; margin-top: 2pt; }}
  .gp-role {{ font-size: 7.0pt; margin-top: 1pt; }}
  .gp-foot {{
    position: absolute; left: 0.15in; right: 0.15in; bottom: 0.11in;
    border-top: 0.5pt solid; padding-top: 4pt; font-size: 6.1pt; line-height: 1.45;
  }}
  .gback-scrim {{
    position: absolute; inset: 0;
    background: linear-gradient(90deg, rgba(9, 15, 26, 0.86) 0%, rgba(9, 15, 26, 0.72) 60%, rgba(9, 15, 26, 0.88) 100%);
  }}
  .gback-left {{ position: absolute; top: 0.18in; left: 0.20in; bottom: 0.16in; width: 2.02in; color: #FFFFFF; }}
  .gb-title {{ font-size: 9.8pt; font-weight: 700; color: #FFFFFF; margin-bottom: 3pt; }}
  .gb-sub {{ font-size: 7.0pt; line-height: 1.35; color: #CBD5E1; margin-bottom: 7pt; }}
  .gb-pills {{ display: flex; flex-wrap: wrap; gap: 3pt; }}
  .gb-pills span {{
    font-size: 5.6pt; font-weight: 700; color: #38BDF8;
    background: rgba(15, 23, 42, 0.88); border: 0.5pt solid rgba(56, 189, 248, 0.45);
    padding: 1.5pt 5pt; border-radius: 99px;
  }}
  .gb-url {{ position: absolute; bottom: 0; left: 0; font-size: 7.2pt; font-weight: 700; color: #10B981; }}
  .gback-qr {{ position: absolute; top: 0.26in; right: 0.18in; width: 0.94in; text-align: center; }}
  .qr-plate-xs {{ display: inline-block; background: #FFFFFF; padding: 3.5pt; border-radius: 5pt; line-height: 0; }}
  .qr-cap-xs {{ font-size: 5.5pt; color: #E2E8F0; margin-top: 4pt; }}
</style></head><body>{"".join(pages)}</body></html>"""


def build_graphic_slick_sheet_html(cfg: dict[str, Any], crop_marks: bool, base_dir: Path) -> str:
    """Zero-whitespace Dark Avionics Graphics-Heavy 2-Page US Letter Slick Sheet."""
    b = cfg["brand"]
    s = cfg["slick_sheet"]
    bleed = cfg["print_options"]["bleed_in"]
    marks_css = "marks: crop;" if crop_marks else ""
    themes = cfg.get("graphic_themes", [])
    art_hero = _artwork_data_uri(themes[0]["artwork"], base_dir) if len(themes) > 0 else ""
    art_swiss = _artwork_data_uri(themes[1]["artwork"], base_dir) if len(themes) > 1 else ""
    art_day = _artwork_data_uri(themes[2]["artwork"], base_dir) if len(themes) > 2 else ""
    art_auto = _artwork_data_uri(themes[3]["artwork"], base_dir) if len(themes) > 3 else ""

    emb_lg = supercell_emblem_svg(size_px=44, uid="gss_h")
    emb_sm = supercell_emblem_svg(size_px=28, uid="gss_p2")
    qr_svg = make_qr_svg(s["qr_url"], size_px=82)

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
  {BASE_CSS}
  .gpage {{
    width: 8.5in; height: 11in; position: relative; overflow: hidden;
    background: #090F1A; color: #F8FAFC;
  }}
  /* Full-bleed Artwork Hero Banner */
  .ghero {{
    position: relative; height: 3.35in; overflow: hidden;
    border-bottom: 2.5pt solid #38BDF8;
  }}
  .ghero-img {{ position: absolute; inset: 0; width: 100%; height: 100%; object-fit: cover; object-position: right center; }}
  .ghero-img-radar {{ transform: scale(1.22); transform-origin: 88% 52%; }}
  .ghero-scrim {{
    position: absolute; inset: 0;
    background: linear-gradient(90deg, rgba(9, 15, 26, 0.98) 0%, rgba(9, 15, 26, 0.94) 48%, rgba(9, 15, 26, 0.28) 100%);
  }}
  .ghero-inner {{ position: relative; padding: 0.42in 0.52in; width: 5.55in; }}
  .ghero-brand {{ display: flex; align-items: center; gap: 0.12in; margin-bottom: 0.14in; }}
  .ghero-name {{ font-size: 20pt; font-weight: 700; color: #FFFFFF; }}
  .ghero-eye {{ font-size: 7.2pt; font-weight: 700; letter-spacing: 0.11em; color: #38BDF8; }}
  .ghero-h1 {{ font-size: 21pt; line-height: 1.12; font-weight: 700; color: #FFFFFF; margin-bottom: 0.10in; }}
  .ghero-lead {{ font-size: 9.0pt; line-height: 1.44; color: #E2E8F0; }}

  .gbody {{ padding: 0.24in 0.52in; display: flex; flex-direction: column; gap: 0.18in; }}
  .gm-row {{ display: flex; gap: 0.12in; }}
  .gm-card {{
    flex: 1; background: #0F172A; border: 1pt solid #334155; border-top: 2.5pt solid #38BDF8;
    border-radius: 8pt; padding: 0.10in; text-align: center;
  }}
  .gm-val {{ font-size: 13.5pt; font-weight: 700; color: #38BDF8; }}
  .gm-lbl {{ font-size: 7.4pt; color: #CBD5E1; margin-top: 2pt; font-weight: 600; }}

  .gsec {{ font-size: 8.0pt; font-weight: 700; letter-spacing: 0.10em; text-transform: uppercase; color: #38BDF8; margin-bottom: 0.08in; }}
  .gb-3 {{ display: flex; gap: 0.12in; }}
  .gb-card {{
    flex: 1; background: #0F172A; border: 1pt solid #334155; border-radius: 9pt; padding: 0.13in;
  }}
  .gb-badge {{
    display: inline-block; font-size: 6.5pt; font-weight: 700; color: #38BDF8;
    background: rgba(56, 189, 248, 0.15); border: 0.6pt solid rgba(56, 189, 248, 0.4);
    padding: 2pt 6pt; border-radius: 99px; margin-bottom: 5pt;
  }}
  .gb-card h3 {{ font-size: 10.2pt; font-weight: 700; color: #FFFFFF; margin-bottom: 4pt; }}
  .gb-card p {{ font-size: 7.8pt; line-height: 1.38; color: #CBD5E1; }}

  /* Visual Style Showcase Strip (eliminates whitespace!) */
  .art-strip {{ display: flex; gap: 0.12in; }}
  .art-tile {{
    flex: 1; background: #0F172A; border: 1pt solid #334155; border-radius: 8pt; overflow: hidden;
  }}
  .art-tile img {{ width: 100%; height: 1.18in; object-fit: cover; object-position: 85% 22%; display: block; }}
  .art-cap {{ padding: 6pt 8pt; }}
  .art-cap strong {{ display: block; font-size: 8.2pt; color: #FFFFFF; }}
  .art-cap span {{ font-size: 7.0pt; color: #94A3B8; }}

  .gtrust {{
    background: linear-gradient(90deg, #0F172A 0%, #162A4A 100%);
    border: 1pt solid #38BDF8; border-radius: 8pt; padding: 0.11in 0.16in;
    display: flex; justify-content: space-between; align-items: center; font-size: 8.2pt; font-weight: 600;
  }}
  .gdot {{ display: inline-block; width: 7.5pt; height: 7.5pt; border-radius: 50%; background: #10B981; margin-right: 6pt; }}
  .gfoot {{
    position: absolute; left: 0.52in; right: 0.52in; bottom: 0.20in;
    border-top: 0.75pt solid #1E293B; padding-top: 7pt;
    display: flex; justify-content: space-between; font-size: 7.2pt; color: #94A3B8;
  }}

  /* PAGE 2: Dark Technical Spec Sheet */
  .gp2-hero {{
    position: relative; height: 1.25in; overflow: hidden; border-bottom: 2.5pt solid #10B981;
  }}
  .gp2-scrim {{
    position: absolute; inset: 0;
    background: linear-gradient(90deg, rgba(9, 15, 26, 0.96) 0%, rgba(9, 15, 26, 0.88) 62%, rgba(9, 15, 26, 0.62) 100%);
  }}
  .gp2-inner {{
    position: relative; padding: 0.28in 0.52in;
    display: flex; justify-content: space-between; align-items: center;
  }}
  .gs-tbl {{ width: 100%; border-collapse: collapse; font-size: 8.0pt; background: #0F172A; border: 1pt solid #334155; }}
  .gs-tbl tr:nth-child(odd) {{ background: #131F35; }}
  .gs-tbl td {{ padding: 6.2pt 9pt; border-bottom: 0.6pt solid #1E293B; vertical-align: top; }}
  .gs-k {{ width: 25%; font-weight: 700; color: #38BDF8; }}
  .gs-v {{ color: #E2E8F0; line-height: 1.36; }}

  .g2col {{ display: flex; gap: 0.14in; }}
  .ghalf {{ flex: 1; }}
  .gcode {{
    background: #0F172A; color: #E2E8F0; border: 1pt solid #334155; border-top: 2pt solid #38BDF8;
    border-radius: 7pt; padding: 0.12in 0.14in; font-size: 7.2pt; line-height: 1.48;
  }}
  .gcmp {{ width: 100%; border-collapse: collapse; font-size: 7.6pt; background: #0F172A; border: 1pt solid #334155; }}
  .gcmp th {{ background: #1E293B; color: #38BDF8; text-align: left; padding: 5.5pt 8pt; }}
  .gcmp td {{ padding: 5.2pt 8pt; border-bottom: 0.6pt solid #1E293B; color: #CBD5E1; }}
  .gok {{ color: #10B981; font-weight: 700; }}

  .gcta {{
    position: relative; height: 1.50in; border-radius: 9pt; overflow: hidden; border: 1pt solid #38BDF8;
  }}
  .gcta-scrim {{
    position: absolute; inset: 0;
    background: linear-gradient(90deg, rgba(9, 15, 26, 0.95) 0%, rgba(9, 15, 26, 0.88) 65%, rgba(9, 15, 26, 0.92) 100%);
  }}
  .gcta-inner {{
    position: relative; padding: 0.16in 0.20in; height: 100%;
    display: flex; justify-content: space-between; align-items: center; gap: 0.20in;
  }}
  .gcta-inner h3 {{ font-size: 12pt; color: #FFFFFF; margin-bottom: 4pt; }}
  .gcta-inner p {{ font-size: 8.0pt; color: #CBD5E1; line-height: 1.4; }}
  .gcta-meta {{ margin-top: 6pt; font-size: 7.8pt; color: #38BDF8; font-weight: 700; }}
  .gqr {{ background: #FFFFFF; padding: 4.5pt; border-radius: 6pt; line-height: 0; }}
</style></head><body>

<div class="gpage page-break">
  <div class="ghero">
    <img class="ghero-img ghero-img-radar" src="{art_hero}" alt="" />
    <div class="ghero-scrim"></div>
    <div class="ghero-inner">
      <div class="ghero-brand">{emb_lg}<div><div class="ghero-name">{esc(b["name"])}</div><div class="ghero-eye mono">{esc(s["eyebrow"])}</div></div></div>
      <div class="ghero-h1">{esc(s["headline"])}</div>
      <div class="ghero-lead">{esc(s["lead"])}</div>
    </div>
  </div>
  <div class="gbody">
    <div class="gm-row">{metrics_html}</div>
    <div><div class="gsec">Three Unified Surfaces</div><div class="gb-3">{surfaces_html}</div></div>
    <div>
      <div class="gsec">Visual Modes &amp; Geospatial Capabilities</div>
      <div class="art-strip">
        <div class="art-tile"><img src="{art_swiss}" alt="" /><div class="art-cap"><strong>Open OGC Standards</strong><span>OGC API - Tiles &amp; EDR telemetry</span></div></div>
        <div class="art-tile"><img src="{art_day}" alt="" /><div class="art-cap"><strong>Daylight &amp; Colorblind CUD</strong><span>Okabe-Ito palette &amp; offline maps</span></div></div>
        <div class="art-tile"><img src="{art_auto}" style="object-position: center 78%;" alt="" /><div class="art-cap"><strong>Android Auto Horizon HUD</strong><span>Passive WEATHER coexistence</span></div></div>
      </div>
    </div>
    <div class="gtrust">
      <span><span class="gdot"></span>Zero Ad SDKs &bull; Zero Analytics &bull; On-Device GPS &bull; Android Keystore AES-GCM</span>
      <span class="mono" style="color:#38BDF8;">{esc(b["website_display"])}</span>
    </div>
  </div>
  <div class="gfoot">
    <span><strong>{esc(b["name"])}</strong> {esc(b["version"])} ({esc(b["app_id"])}) &bull; {esc(b["license"])}</span>
    <span class="mono">{esc(b["support_email"])} &bull; Page 1 of 2</span>
  </div>
</div>

<div class="gpage page-break">
  <div class="gp2-hero">
    <img class="ghero-img" src="{art_swiss}" alt="" />
    <div class="gp2-scrim"></div>
    <div class="gp2-inner">
      <div style="display:flex;align-items:center;gap:0.12in;">
        {emb_sm}
        <div>
          <div style="font-size:13.5pt;font-weight:700;color:#FFFFFF;">{esc(b["name"])} Technical &amp; Operator Specifications</div>
          <div style="font-size:7.8pt;color:#CBD5E1;">Open Standards Architecture, Starter Feeds, &amp; Privacy Guarantees</div>
        </div>
      </div>
      <div class="mono" style="font-size:8.5pt;color:#38BDF8;font-weight:700;">{esc(b["version"])}</div>
    </div>
  </div>
  <div class="gbody">
    <div><div class="gsec">Architecture &amp; Capabilities Summary</div><table class="gs-tbl">{specs_rows}</table></div>
    <div class="g2col">
      <div class="ghalf">
        <div class="gsec">Open OGC Endpoint Patterns</div>
        <div class="gcode mono">
          <div style="color:#38BDF8;font-weight:700;font-size:6.8pt;margin-bottom:3pt;">OGC API - TILES (WEBMERCATORQUAD)</div>
          GET /collections/{{id}}/tiles/WebMercatorQuad/{{z}}/{{y}}/{{x}}<br/><br/>
          <div style="color:#38BDF8;font-weight:700;font-size:6.8pt;margin-bottom:3pt;">OGC API - EDR POINT IDENTIFY (CRS84)</div>
          GET /collections/{{id}}/position?coords=POINT(lon%20lat)&amp;f=json<br/><br/>
          <div style="color:#38BDF8;font-weight:700;font-size:6.8pt;margin-bottom:3pt;">SIGNED CATALOG &amp; PORTABLE CONFIG</div>
          Ed25519 signature verification + sanitized QR / JSON import
        </div>
      </div>
      <div class="ghalf">
        <div class="gsec">How GeoSweep Compares</div>
        <table class="gcmp">
          <thead><tr><th>Capability</th><th>GeoSweep</th><th>Consumer Apps</th></tr></thead>
          <tbody>
            <tr><td>Ad &amp; Tracker SDKs</td><td class="gok">Zero (0)</td><td>Multiple</td></tr>
            <tr><td>Custom OGC / Self-Hosted</td><td class="gok">Native</td><td>Locked-in</td></tr>
            <tr><td>Android Auto Coexistence</td><td class="gok">Passive WEATHER</td><td>Limited / None</td></tr>
            <tr><td>Offline Vector Basemaps</td><td class="gok">Persistent</td><td>Cache-only</td></tr>
            <tr><td>Colorblind CUD Palette</td><td class="gok">Built-in</td><td>Rare</td></tr>
          </tbody>
        </table>
      </div>
    </div>
    <div class="gcta">
      <img class="ghero-img" src="{art_auto}" alt="" />
      <div class="gcta-scrim"></div>
      <div class="gcta-inner">
        <div>
          <h3>Evaluate GeoSweep Today</h3>
          <p>Explore operator documentation, live OGC starter feed directories, self-hosting recipes for <span class="mono">pygeoapi</span> over Tailscale, and Android Closed Beta installation options.</p>
          <div class="gcta-meta mono">Web: {esc(b["website_display"])} &nbsp;&bull;&nbsp; Email: {esc(b["support_email"])} &nbsp;&bull;&nbsp; Code: {esc(b["github_url"].replace("https://", ""))}</div>
        </div>
        <div class="gqr">{qr_svg}</div>
      </div>
    </div>
  </div>
  <div class="gfoot">
    <span>Situational awareness only; not for life-safety or aviation navigation. &copy; 2026 GeoSweep</span>
    <span class="mono">{esc(b["website_display"])} &bull; Page 2 of 2</span>
  </div>
</div>
</body></html>"""


def main_v22() -> None:
    parser = argparse.ArgumentParser(description="Generate GeoSweep Print Media Pack v2.2 (Classic + Graphics-Heavy Editions).")
    parser.add_argument("--config", default="print_pack_v2.2_config.json", help="Path to JSON configuration file.")
    parser.add_argument("--out-dir", default=".", help="Output directory for generated assets.")
    parser.add_argument("--no-crop-marks", action="store_true", help="Omit printer crop marks on PDFs.")
    parser.add_argument("--formats", default="pdf,svg,png,web", help="Comma-separated formats: pdf,svg,png,web")
    parser.add_argument("--dpi", type=int, default=None, help="Override PNG export DPI (default from config: 300).")
    args = parser.parse_args()

    cfg_path = Path(args.config)
    cfg = json.loads(cfg_path.read_text(encoding="utf-8"))
    base_dir = cfg_path.resolve().parent
    crop_marks = False if args.no_crop_marks else bool(cfg.get("print_options", {}).get("include_crop_marks", True))
    dpi = args.dpi or int(cfg.get("print_options", {}).get("png_dpi", 300))
    formats = {f.strip().lower() for f in args.formats.split(",") if f.strip()}
    out_dir = Path(args.out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)

    pdf_paths: dict[str, Path] = {}
    svg_paths: list[Path] = []
    png_paths: list[Path] = []

    if "pdf" in formats or "png" in formats:
        # Classic v2.1 Suite
        pdf_paths["postcard"] = render_pdf(build_postcard_v2_html(cfg, crop_marks), out_dir / "GeoSweep_Postcard_6x4_PrintReady_v2.pdf")
        pdf_paths["slicksheet"] = render_pdf(build_slick_sheet_v2_html(cfg, crop_marks), out_dir / "GeoSweep_SlickSheet_OnePager_8.5x11_v2.pdf")
        pdf_paths["cards"] = render_pdf(build_contact_cards_v2_html(cfg, crop_marks), out_dir / "GeoSweep_ContactCards_3.5x2_PrintReady_v2.pdf")
        pdf_paths["cards10up"] = render_pdf(build_contact_cards_10up_v2_html(cfg), out_dir / "GeoSweep_ContactCards_10Up_LetterSheet_v2.pdf")
        pdf_paths["brandguide"] = render_pdf(build_brand_guide_v2_html(cfg), out_dir / "GeoSweep_Print_Brand_Guide_and_Specs_v2.pdf")

        # V2.2 Graphics-Heavy Editions
        for theme in cfg.get("graphic_themes", []):
            key = f"gpostcard_{theme['id']}"
            fname = f"GeoSweep_Postcard_{theme['slug']}_6x4_v2.2.pdf"
            pdf_paths[key] = render_pdf(build_graphic_postcard_html(cfg, theme, crop_marks, base_dir), out_dir / fname)

        pdf_paths["gcards"] = render_pdf(
            build_graphic_contact_cards_html(cfg, crop_marks, base_dir),
            out_dir / "GeoSweep_ContactCards_GraphicsEditions_3.5x2_v2.2.pdf",
        )
        pdf_paths["gslicksheet"] = render_pdf(
            build_graphic_slick_sheet_html(cfg, crop_marks, base_dir),
            out_dir / "GeoSweep_SlickSheet_GraphicsEdition_8.5x11_v2.2.pdf",
        )

    if "svg" in formats:
        svg_paths = build_standalone_svgs(cfg, out_dir / "svg")

    if "png" in formats:
        png_paths = render_pngs_from_pdfs(pdf_paths, out_dir / "png", dpi=dpi)
        # Also render 300 DPI PNGs of the Graphics-Heavy Slick Sheet
        pdftoppm = shutil.which("pdftoppm")
        if pdftoppm and pdf_paths.get("gslicksheet"):
            png_dir = out_dir / "png"
            tmp_p = png_dir / "_tmp_gslick"
            subprocess.run([pdftoppm, "-png", "-r", str(dpi), str(pdf_paths["gslicksheet"]), str(tmp_p)], check=True)
            for idx, raw in enumerate(sorted(png_dir.glob("_tmp_gslick-*.png"))):
                lbl = ["Page1_GraphicsExecutive", "Page2_GraphicsTechSpec"][idx] if idx < 2 else f"Page{idx+1}"
                target = png_dir / f"GeoSweep_SlickSheet_Graphics_{lbl}_{dpi}dpi_v2.2.png"
                raw.replace(target)
                png_paths.append(target)
                print(f"Generated PNG: {target} ({target.stat().st_size:,} bytes)")

    if "web" in formats:
        # Build enriched manifest including all v2.2 PDFs
        b = cfg["brand"]
        w = cfg["website_integration"]
        base_url = w["base_download_path"]
        entries: list[dict[str, Any]] = []
        for k, path in pdf_paths.items():
            if path.exists():
                sz, digest = file_metadata(path)
                entries.append({
                    "filename": path.name,
                    "path": f"{base_url}{path.name}",
                    "format": "PDF",
                    "title": path.stem.replace("_", " "),
                    "dimensions": "Press-Ready PDF (0.125\" bleed)" if "10Up" not in path.name and "Brand_Guide" not in path.name else "8.5\" × 11\" US Letter",
                    "sizeBytes": sz,
                    "sizeHuman": f"{sz / 1024:.1f} KB" if sz < 1024 * 1024 else f"{sz / (1024 * 1024):.2f} MB",
                    "sha256": digest,
                    "alt": f"GeoSweep print-ready PDF: {path.stem.replace('_', ' ')}.",
                })
        for path in svg_paths:
            sz, digest = file_metadata(path)
            entries.append({
                "filename": path.name,
                "path": f"{base_url}svg/{path.name}",
                "format": "SVG",
                "title": path.stem.replace("_", " "),
                "dimensions": "Scalable Vector",
                "sizeBytes": sz,
                "sizeHuman": f"{sz / 1024:.1f} KB",
                "sha256": digest,
                "alt": f"GeoSweep scalable vector graphic: {path.stem.replace('_', ' ')}.",
            })
        for path in png_paths:
            sz, digest = file_metadata(path)
            entries.append({
                "filename": path.name,
                "path": f"{base_url}png/{path.name}",
                "format": "PNG",
                "title": path.stem.replace("_", " "),
                "dimensions": f"{dpi} DPI",
                "sizeBytes": sz,
                "sizeHuman": f"{sz / 1024:.1f} KB" if sz < 1024 * 1024 else f"{sz / (1024 * 1024):.2f} MB",
                "sha256": digest,
                "alt": f"GeoSweep 300 DPI preview: {path.stem.replace('_', ' ')}.",
            })

        manifest = {
            "product": b["name"],
            "version": b["version"],
            "packVersion": cfg["schema_version"],
            "updatedUtc": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
            "license": b["license"],
            "assetCount": len(entries),
            "assets": entries,
        }
        (out_dir / "print-media-manifest.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
        print(f"Generated Manifest: {out_dir / 'print-media-manifest.json'} ({len(entries)} assets)")

        # Generate standalone print-media.html and inject the Graphics-Heavy Editions gallery block
        standalone = build_standalone_print_media_page(cfg, manifest)
        gallery_cards = []
        for theme in cfg.get("graphic_themes", []):
            art_file = Path(theme["artwork"]).name
            pdf_file = f"GeoSweep_Postcard_{theme['slug']}_6x4_v2.2.pdf"
            gallery_cards.append(
                f'<article class="deliv-card" style="padding:0;overflow:hidden;">'
                f'<img src="{esc(base_url)}artwork/{esc(art_file)}" alt="{esc(theme["title"])} — {esc(theme["subtitle"])}" style="width:100%;aspect-ratio:3/2;object-fit:cover;display:block;border-bottom:1px solid var(--border);" loading="lazy" />'
                f'<div style="padding:18px;display:flex;flex-direction:column;gap:10px;">'
                f'<div class="deliv-top"><span class="spec-pill tnum">6&Prime; &times; 4&Prime; Full Bleed</span><span class="fmt-list tnum">PDF &bull; 400 DPI JPG</span></div>'
                f'<h3>{esc(theme["title"])}</h3>'
                f'<p>{esc(theme["subtitle"])}</p>'
                f'<div class="deliv-actions">'
                f'<a class="btn btn-primary btn-sm" href="{esc(base_url)}{esc(pdf_file)}" download>Postcard PDF</a>'
                f'<a class="btn btn-secondary btn-sm" href="{esc(base_url)}artwork/{esc(art_file)}" download>Full-Res Artwork</a>'
                f'</div></div></article>'
            )

        graphics_section = f"""
    <!-- GRAPHICS-HEAVY PRINT EDITIONS -->
    <section id="graphics-editions" class="section">
      <div class="container">
        <div class="section-head">
          <div class="eyebrow tnum">Zero-Whitespace Visual Editions &bull; v2.2</div>
          <h2>Graphics-Heavy Print Editions (4 Brand Styles)</h2>
          <p>Edge-to-edge 3:2 visual editions built for maximum visual impact at GIS conferences, storm-spotter meetups, and tabletop displays—available as individual 6&Prime;&times;4&Prime; postcards, an 8-page contact card suite, and a dark avionics 2-page slick sheet.</p>
        </div>
        <div class="deliverable-grid">{"".join(gallery_cards)}</div>
        <div class="contact-highlight" style="margin-top:20px;">
          <div>
            <h3 style="margin:0;font-size:1.05rem;">Graphics-Heavy Slick Sheet &amp; Contact Card Suite</h3>
            <p style="margin:4px 0 0;font-size:0.86rem;color:var(--text-secondary);">Full-bleed dark avionics 2-page slick sheet and 8-page contact card press deck featuring all 4 visual styles personalized for {esc(cfg["contact_card"]["name"])}.</p>
          </div>
          <div class="deliv-actions">
            <a class="btn btn-primary btn-sm" href="{esc(base_url)}GeoSweep_SlickSheet_GraphicsEdition_8.5x11_v2.2.pdf" download>Graphics Slick Sheet PDF</a>
            <a class="btn btn-secondary btn-sm" href="{esc(base_url)}GeoSweep_ContactCards_GraphicsEditions_3.5x2_v2.2.pdf" download>4-Style Contact Cards PDF</a>
          </div>
        </div>
      </div>
    </section>
"""
        standalone = standalone.replace("<!-- CALIBRATED BRAND PALETTE -->", graphics_section + "\n    <!-- CALIBRATED BRAND PALETTE -->", 1)
        standalone = standalone.replace("GeoSweep_Print_Media_Pack_v2.zip", "GeoSweep_Print_Media_Pack_v2.2.zip")
        standalone = standalone.replace("Print PDFs (5)", f"Print PDFs ({len(pdf_paths)})")
        standalone = standalone.replace("300 DPI PNGs (10)", f"300 DPI PNGs ({len(png_paths)})")
        standalone = standalone.replace("generate_geosweep_print_pack_v2.py", "generate_geosweep_print_pack_v2.2.py")
        standalone = standalone.replace("print_pack_v2_config.json", "print_pack_v2.2_config.json")
        (out_dir / "print-media.html").write_text(standalone, encoding="utf-8")
        print(f"Generated Standalone Page: {out_dir / 'print-media.html'} ({(out_dir / 'print-media.html').stat().st_size:,} bytes)")


if __name__ == "__main__":
    main_v22()
