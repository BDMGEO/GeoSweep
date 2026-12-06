#!/usr/bin/env python3
"""
================================================================================
GeoSweep Audit & Differentiators Visual Generator (v2 — Agent-Documented)
================================================================================
PURPOSE:
  Programmatically computes all 4 GeoSweep architecture, geospatial
  differentiator, protocol compatibility, and GeoRecipe diagrams from a single
  source of truth in FOUR production output styles:
    1. High-DPI PNG  — 2x supersampled via Pillow + NumPy, Lanczos downsampled
                       to crisp 1x RGB PNG for GitHub READMEs & slides.
    2. Vector SVG    — Validated XML 1.1 (`xml.etree.ElementTree.fromstring`)
                       for infinite resolution scaling on geosweep.app.
    3. Optimized WebP— 24-bit WebP (quality=92, method=6) for fast web delivery.
    4. Web Components— Zero-dependency Shadow DOM Custom Elements bundle
                       (`geosweep-visual-components.js` + `geosweep-visuals-demo.html`)
                       ready to drop into any HTML page or Astro/Hugo/GitHub Pages site.

ARCHITECTURE FOR AGENTS MODIFYING THIS SCRIPT:
  - Color Palette Constants (`C_*`): Synced 1:1 with `Color.kt` (GeoSweep Dark
    Instrument System: Navy #090F1A, Slate #0F172A, Cyan #38BDF8, Green #10B981,
    Amber #F59E0B, Red #EF4444).
  - Alpha Compositing Rule: Pillow's `ImageDraw.Draw(img, "RGBA")` does NOT
    alpha-blend translucent fills properly onto opaque RGB/RGBA canvases when
    reusing a single draw handle. Always use `composite(img, draw_fn)` for
    translucent polygons, status pills, or glowing overlays!
  - Dual-Target Rendering: Every `build_*_visual()` function draws to BOTH the
    2x Pillow canvas (`d.*`) and the SVG XML string list (`svg.append(...)`)
    simultaneously so PNG, WebP, SVG, and Shadow DOM Web Components stay 100%
    visually synchronized.

DEPENDENCIES:
  pip install pillow numpy

USAGE:
  python generate_audit_and_feature_visuals.py --out ./visual-assets
================================================================================
"""


import argparse
import html
import math
import os
import xml.etree.ElementTree as ET
import numpy as np
from PIL import Image, ImageDraw, ImageFont


C_NAVY_950 = "#090F1A"
C_SLATE_900 = "#0F172A"
C_SLATE_800 = "#1E293B"
C_BORDER = "#334155"
C_CYAN = "#38BDF8"
C_BLUE = "#0284C7"
C_GREEN = "#10B981"
C_AMBER = "#F59E0B"
C_RED = "#EF4444"
C_TEXT = "#F8FAFC"
C_MUTED = "#94A3B8"


def hex_rgba(h: str, a: int = 255) -> tuple[int, int, int, int]:
    h = h.lstrip("#")
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), a)


def load_font(size: int, bold: bool = False):
    candidates = [
        "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf" if bold else "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
        "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf" if bold else "/usr/share/fonts/truetype/liberation/LiberationSans-Regular.ttf",
    ]
    for p in candidates:
        if os.path.exists(p):
            return ImageFont.truetype(p, size)
    return ImageFont.load_default()



# Helper: Alpha-composite a translucent overlay cleanly onto the 2x RGBA canvas
def composite(base: Image.Image, draw_fn) -> Image.Image:
    ov = Image.new("RGBA", base.size, (0, 0, 0, 0))
    draw_fn(ImageDraw.Draw(ov, "RGBA"))
    return Image.alpha_composite(base, ov)

def make_bg(w: int, h: int) -> Image.Image:
    y, x = np.ogrid[:h, :w]
    cx, cy = w * 0.25, h * 0.2
    max_r = math.hypot(w, h)
    dist = np.clip(np.sqrt((x - cx) ** 2 + (y - cy) ** 2) / max_r, 0.0, 1.0)
    c0, c1 = (20, 36, 62), (9, 15, 26)
    arr = np.zeros((h, w, 4), dtype=np.uint8)
    for ch in range(3):
        arr[:, :, ch] = (c0[ch] * (1 - dist) + c1[ch] * dist).astype(np.uint8)
    arr[:, :, 3] = 255
    img = Image.fromarray(arr, mode="RGBA")
    overlay = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(overlay, "RGBA")
    step = 64
    for gx in range(0, w, step):
        d.line([(gx, 0), (gx, h)], fill=(56, 189, 248, 12), width=1)
    for gy in range(0, h, step):
        d.line([(0, gy), (w, gy)], fill=(56, 189, 248, 12), width=1)
    return Image.alpha_composite(img, overlay)


def svg_header(w: int, h: int, title: str) -> list[str]:
    lines = [
        '<?xml version="1.0" encoding="UTF-8"?>',
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} {h}" width="{w}" height="{h}" role="img" aria-label="{html.escape(title)}">',
        '  <defs>',
        '    <radialGradient id="bgGrad" cx="25%" cy="20%" r="85%">',
        '      <stop offset="0%" stop-color="#14243E"/>',
        '      <stop offset="100%" stop-color="#090F1A"/>',
        '    </radialGradient>',
        '    <marker id="arrowCyan" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">',
        '      <path d="M 0 1 L 10 5 L 0 9 z" fill="#38BDF8"/>',
        '    </marker>',
        '    <marker id="arrowGreen" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">',
        '      <path d="M 0 1 L 10 5 L 0 9 z" fill="#10B981"/>',
        '    </marker>',
        '    <marker id="arrowAmber" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">',
        '      <path d="M 0 1 L 10 5 L 0 9 z" fill="#F59E0B"/>',
        '    </marker>',
        '  </defs>',
        f'  <rect width="{w}" height="{h}" fill="url(#bgGrad)"/>',
        '  <g stroke="#38BDF8" stroke-opacity="0.06" stroke-width="1">',
    ]
    for gx in range(0, w + 1, 64):
        lines.append(f'    <line x1="{gx}" y1="0" x2="{gx}" y2="{h}"/>')
    for gy in range(0, h + 1, 64):
        lines.append(f'    <line x1="0" y1="{gy}" x2="{w}" y2="{gy}"/>')
    lines.append('  </g>')
    return lines


def save_png_webp(img_2x: Image.Image, out_dir: str, stem: str, w: int, h: int):
    final = img_2x.resize((w, h), Image.LANCZOS).convert("RGB")
    p_png = os.path.join(out_dir, f"{stem}.png")
    p_webp = os.path.join(out_dir, f"{stem}.webp")
    final.save(p_png, format="PNG", optimize=True)
    final.save(p_webp, format="WEBP", quality=92, method=6)
    return p_png, p_webp


def save_svg(svg_text: str, out_dir: str, stem: str) -> str:
    ET.fromstring(svg_text)
    p_svg = os.path.join(out_dir, f"{stem}.svg")
    with open(p_svg, "w", encoding="utf-8") as f:
        f.write(svg_text)
    return p_svg


# Diagram 1 (1200x680): Unified DI Seam (AppServicesContainer) + Split StateFlows
def build_architecture_visual(out_dir: str) -> str:
    W, H = 1200, 680
    S = 2
    img = make_bg(W * S, H * S)
    d = ImageDraw.Draw(img, "RGBA")

    f_title = load_font(28 * S, bold=True)
    f_sub = load_font(15 * S, bold=False)
    f_box_t = load_font(16 * S, bold=True)
    f_box_b = load_font(13 * S, bold=False)

    d.text((40 * S, 28 * S), "GeoSweep v1.0 — Unified DI & Split-Stream Architecture", font=f_title, fill=hex_rgba(C_TEXT))
    d.text((40 * S, 68 * S), "Eliminates OkHttpClient leaks, MapView lifecycle bugs & Android Auto invalidate() storms", font=f_sub, fill=hex_rgba(C_CYAN))

    boxes = [
        (40, 120, 320, 150, "AppServicesContainer (DI)", [
            "• Single Shared OkHttpClient",
            "• HttpRequestUtil.setOkHttpClient()",
            "• AuthInterceptor + NetworkMonitor",
            "• Injectable Clock & LocationSource"
        ], C_CYAN),
        (40, 310, 320, 150, "Tiered Storage Engine", [
            "• Tier 1: files/basemaps/*.pmtiles",
            "• Tier 1: MapLibre OfflineManager",
            "• Tier 2: cache/ogc-tiles/ (LRU)",
            "• Zero Network Leaks in Offline Mode"
        ], C_BLUE),
        (40, 500, 320, 130, "Local Geospatial Core", [
            "• OgcEdrCorridorClient (CRS84)",
            "• LocalGeofenceEngine (Zero Cloud)",
            "• FieldCoordinateFormatter"
        ], C_GREEN),
        (430, 190, 310, 290, "LiveGeoRepository", [
            "Split Reactive StateFlows:",
            "",
            "1. High-Freq Stream (2s GPS)",
            "   -> lat, lon, bearing, speed",
            "   -> Direct to MapLibre Surface",
            "",
            "2. Low-Freq Template Stream",
            "   -> distinctUntilChanged()",
            "   -> EDR summary, status badge",
            "   -> Safe Screen.invalidate()"
        ], C_AMBER),
        (810, 120, 350, 150, "Phone UI (Jetpack Compose)", [
            "• MapViewLifecycleHost",
            "• DisposableEffect + LifecycleObserver",
            "• 6-Hour Playback & Swipe Curtain",
            "• GeoRecipe QR Import / Export"
        ], C_CYAN),
        (810, 305, 350, 165, "Android Auto (CarAppService)", [
            "• BuildConfig.DEBUG HostValidator",
            "• NavigationTemplate (Passive Mode)",
            "• Presentation Surface (stableArea)",
            "• MapActionStrip + CarToast (No Misuse)"
        ], C_GREEN),
        (810, 505, 350, 125, "Glance Home Widget", [
            "• Resizable Viewport Snapshot",
            "• WorkManager Background Sync",
            "• Geodesic 1 / 2.5 / 5 mi Rings"
        ], C_BLUE),
    ]

    svg = svg_header(W, H, "GeoSweep Unified DI and Split-Stream Architecture")
    svg.append(f'  <text x="40" y="54" fill="{C_TEXT}" font-family="DejaVu Sans, sans-serif" font-size="28" font-weight="700">GeoSweep v1.0 — Unified DI &amp; Split-Stream Architecture</text>')
    svg.append(f'  <text x="40" y="84" fill="{C_CYAN}" font-family="DejaVu Sans, sans-serif" font-size="15">Eliminates OkHttpClient leaks, MapView lifecycle bugs &amp; Android Auto invalidate() storms</text>')

    arrows = [
        (360, 195, 430, 250, C_CYAN, "arrowCyan"),
        (360, 385, 430, 350, C_CYAN, "arrowCyan"),
        (360, 565, 430, 440, C_GREEN, "arrowGreen"),
        (740, 270, 810, 195, C_CYAN, "arrowCyan"),
        (740, 345, 810, 385, C_GREEN, "arrowGreen"),
        (740, 430, 810, 565, C_AMBER, "arrowAmber"),
    ]
    for x1, y1, x2, y2, col, m_id in arrows:
        d.line([(x1 * S, y1 * S), (x2 * S, y2 * S)], fill=hex_rgba(col, 220), width=3 * S)
        ang = math.atan2(y2 - y1, x2 - x1)
        ah = 10 * S
        p1 = (x2 * S - ah * math.cos(ang - 0.45), y2 * S - ah * math.sin(ang - 0.45))
        p2 = (x2 * S - ah * math.cos(ang + 0.45), y2 * S - ah * math.sin(ang + 0.45))
        d.polygon([(x2 * S, y2 * S), p1, p2], fill=hex_rgba(col, 240))
        svg.append(f'  <line x1="{x1}" y1="{y1}" x2="{x2 - 4}" y2="{y2}" stroke="{col}" stroke-width="2.5" marker-end="url(#{m_id})"/>')

    for bx, by, bw, bh, title, lines, accent in boxes:
        d.rounded_rectangle([bx * S, by * S, (bx + bw) * S, (by + bh) * S],
                            radius=12 * S, fill=hex_rgba(C_SLATE_900, 238),
                            outline=hex_rgba(accent, 190), width=2 * S)
        d.rounded_rectangle([bx * S, by * S, (bx + bw) * S, (by + 34) * S],
                            radius=12 * S, fill=hex_rgba(accent, 38))
        d.text(((bx + 14) * S, (by + 9) * S), title, font=f_box_t, fill=hex_rgba(C_TEXT))

        svg.append(f'  <rect x="{bx}" y="{by}" width="{bw}" height="{bh}" rx="12" fill="{C_SLATE_900}" fill-opacity="0.94" stroke="{accent}" stroke-width="1.8"/>')
        svg.append(f'  <rect x="{bx}" y="{by}" width="{bw}" height="34" rx="12" fill="{accent}" fill-opacity="0.16"/>')
        svg.append(f'  <text x="{bx + 14}" y="{by + 22}" fill="{C_TEXT}" font-family="DejaVu Sans, sans-serif" font-size="15" font-weight="700">{html.escape(title)}</text>')

        cy = by + 46
        for ln in lines:
            if ln:
                col = C_AMBER if ln.startswith(("1.", "2.")) else C_MUTED
                if ln.startswith("Split Reactive"):
                    col = C_TEXT
                d.text(((bx + 14) * S, cy * S), ln, font=f_box_b, fill=hex_rgba(col))
                svg.append(f'  <text x="{bx + 14}" y="{cy + 12}" fill="{col}" font-family="DejaVu Sans, sans-serif" font-size="12.5">{html.escape(ln)}</text>')
            cy += 21

    svg.append('</svg>')
    svg_text = "\n".join(svg) + "\n"
    save_png_webp(img, out_dir, "geosweep-architecture-di-flow", W, H)
    save_svg(svg_text, out_dir, "geosweep-architecture-di-flow")
    return svg_text


# Diagram 2 (1200x620): OGC API - EDR Corridor-Ahead WKT LINESTRING + 4D Z-Levels + Local Geofence
def build_edr_corridor_visual(out_dir: str) -> str:
    W, H = 1200, 620
    S = 2
    img = make_bg(W * S, H * S)
    d = ImageDraw.Draw(img, "RGBA")

    f_title = load_font(28 * S, bold=True)
    f_sub = load_font(15 * S, bold=False)
    f_h = load_font(16 * S, bold=True)
    f_b = load_font(13 * S, bold=False)

    d.text((40 * S, 28 * S), "GeoSweep Differentiator — OGC API - EDR Corridor-Ahead & 4D", font=f_title, fill=hex_rgba(C_TEXT))
    d.text((40 * S, 68 * S), "Projects a 5–25 mi WKT LINESTRING along driving heading + vertical Z-level & local geofence alerts", font=f_sub, fill=hex_rgba(C_CYAN))

    svg = svg_header(W, H, "GeoSweep OGC API EDR Corridor-Ahead and 4D Query")
    svg.append(f'  <text x="40" y="54" fill="{C_TEXT}" font-family="DejaVu Sans, sans-serif" font-size="28" font-weight="700">GeoSweep Differentiator — OGC API - EDR Corridor-Ahead &amp; 4D</text>')
    svg.append(f'  <text x="40" y="84" fill="{C_CYAN}" font-family="DejaVu Sans, sans-serif" font-size="15">Projects a 5–25 mi WKT LINESTRING along driving heading + vertical Z-level &amp; local geofence alerts</text>')

    mx, my, mw, mh = 40, 115, 650, 465
    d.rounded_rectangle([mx * S, my * S, (mx + mw) * S, (my + mh) * S], radius=14 * S,
                        fill=hex_rgba("#0B1628", 245), outline=hex_rgba(C_BORDER), width=2 * S)
    svg.append(f'  <rect x="{mx}" y="{my}" width="{mw}" height="{mh}" rx="14" fill="#0B1628" stroke="{C_BORDER}" stroke-width="2"/>')

    vx, vy = 165, 455
    for r, lbl in [(55, "1 mi"), (115, "2.5 mi"), (190, "5 mi")]:
        d.ellipse([(vx - r) * S, (vy - r) * S, (vx + r) * S, (vy + r) * S],
                  outline=hex_rgba(C_CYAN, 110), width=2 * S)
        svg.append(f'  <circle cx="{vx}" cy="{vy}" r="{r}" fill="none" stroke="{C_CYAN}" stroke-opacity="0.42" stroke-width="1.6" stroke-dasharray="6 4"/>')
        d.text(((vx + r - 34) * S, (vy + 6) * S), lbl, font=f_b, fill=hex_rgba(C_CYAN, 180))
        svg.append(f'  <text x="{vx + r - 34}" y="{vy + 18}" fill="{C_CYAN}" fill-opacity="0.72" font-family="DejaVu Sans, sans-serif" font-size="11">{lbl}</text>')

    corr_pts = [(148, 435), (182, 475), (565, 225), (525, 175)]
    img = composite(img, lambda ov: ov.polygon([(x * S, y * S) for x, y in corr_pts], fill=hex_rgba(C_CYAN, 48), outline=hex_rgba(C_CYAN, 210)))
    pts_str = " ".join(f"{x},{y}" for x, y in corr_pts)
    svg.append(f'  <polygon points="{pts_str}" fill="{C_CYAN}" fill-opacity="0.18" stroke="{C_CYAN}" stroke-width="1.8" stroke-dasharray="8 4"/>')

    warn_pts = [(410, 210), (540, 185), (610, 260), (495, 330), (395, 280)]
    img = composite(img, lambda ov: ov.polygon([(x * S, y * S) for x, y in warn_pts], fill=hex_rgba(C_AMBER, 68), outline=hex_rgba(C_AMBER, 240)))
    w_str = " ".join(f"{x},{y}" for x, y in warn_pts)
    svg.append(f'  <polygon points="{w_str}" fill="{C_AMBER}" fill-opacity="0.28" stroke="{C_AMBER}" stroke-width="2.2"/>')

    d = ImageDraw.Draw(img, "RGBA")
    d.line([(vx * S, vy * S), (545 * S, 200 * S)], fill=hex_rgba(C_CYAN, 240), width=3 * S)
    svg.append(f'  <line x1="{vx}" y1="{vy}" x2="545" y2="200" stroke="{C_CYAN}" stroke-width="3" marker-end="url(#arrowCyan)"/>')
    d.text((424 * S, 248 * S), "SVR T-STORM POLYGON", font=f_b, fill=hex_rgba("#FEF3C7"))
    svg.append(f'  <text x="430" y="262" fill="{C_AMBER}" font-family="DejaVu Sans, sans-serif" font-size="12" font-weight="700">SVR T-STORM POLYGON</text>')

    d.ellipse([(vx - 11) * S, (vy - 11) * S, (vx + 11) * S, (vy + 11) * S],
              fill=hex_rgba(C_BLUE), outline=hex_rgba("#FFFFFF"), width=3 * S)
    svg.append(f'  <circle cx="{vx}" cy="{vy}" r="11" fill="{C_BLUE}" stroke="#FFFFFF" stroke-width="3"/>')
    d.text((70 * S, 132 * S), "CORRIDOR QUERY: 15 mi Ahead • Bearing 048°", font=f_h, fill=hex_rgba(C_TEXT))
    svg.append(f'  <text x="70" y="148" fill="{C_TEXT}" font-family="DejaVu Sans, sans-serif" font-size="15" font-weight="700">CORRIDOR QUERY: 15 mi Ahead • Bearing 048°</text>')

    cards = [
        (725, 115, 435, 145, "1. OGC API - EDR Corridor Request", [
            "GET /collections/hrrr-wind/corridor",
            "coords=LINESTRING(-75.56 39.07, -75.34 39.22)",
            "corridor-width=4&width-units=mi&z=850",
            "f=CoverageJSON  (Strictly CRS84 lon,lat)"
        ], C_CYAN),
        (725, 280, 435, 135, "2. 4D Vertical Level (Z) & Time (T)", [
            "Active Levels: Surface (2m) | 850 hPa | 500 hPa",
            "Peak Wind Along Corridor: 46 kt @ +9.2 mi",
            "Freezing Level: 9,400 ft  •  Valid: 13:20 UTC"
        ], C_BLUE),
        (725, 435, 435, 145, "3. Zero-Cloud On-Device Geofence Alert", [
            "Android Auto CarToast (Local Geometry Math):",
            "\"Severe T-Storm Warning 3.2 mi ahead (048°)\"",
            "• Point-in-Polygon + Haversine Distance",
            "• Zero Telemetry Sent to External Servers"
        ], C_AMBER),
    ]
    for cx, cy, cw, ch, title, lines, col in cards:
        d.rounded_rectangle([cx * S, cy * S, (cx + cw) * S, (cy + ch) * S], radius=12 * S,
                            fill=hex_rgba(C_SLATE_900, 240), outline=hex_rgba(col, 190), width=2 * S)
        d.text(((cx + 16) * S, (cy + 12) * S), title, font=f_h, fill=hex_rgba(col))
        svg.append(f'  <rect x="{cx}" y="{cy}" width="{cw}" height="{ch}" rx="12" fill="{C_SLATE_900}" stroke="{col}" stroke-width="1.8"/>')
        svg.append(f'  <text x="{cx + 16}" y="{cy + 27}" fill="{col}" font-family="DejaVu Sans, sans-serif" font-size="15" font-weight="700">{html.escape(title)}</text>')
        ly = cy + 44
        for ln in lines:
            d.text(((cx + 16) * S, ly * S), ln, font=f_b, fill=hex_rgba(C_TEXT if ln.startswith('"') else C_MUTED))
            svg.append(f'  <text x="{cx + 16}" y="{ly + 12}" fill="{C_TEXT if ln.startswith(chr(34)) else C_MUTED}" font-family="DejaVu Sans, sans-serif" font-size="12.5">{html.escape(ln)}</text>')
            ly += 22

    svg.append('</svg>')
    svg_text = "\n".join(svg) + "\n"
    save_png_webp(img, out_dir, "geosweep-edr-corridor-4d", W, H)
    save_svg(svg_text, out_dir, "geosweep-edr-corridor-4d")
    return svg_text


# Diagram 3 (1200x580): Open Geospatial Protocol & Server Compatibility Matrix (v1.0 vs v1.1)
def build_protocol_matrix_visual(out_dir: str) -> str:
    W, H = 1200, 580
    S = 2
    img = make_bg(W * S, H * S)
    d = ImageDraw.Draw(img, "RGBA")

    f_title = load_font(26 * S, bold=True)
    f_sub = load_font(14 * S, bold=False)
    f_th = load_font(14 * S, bold=True)
    f_td = load_font(13 * S, bold=False)
    f_pill = load_font(12 * S, bold=True)

    d.text((40 * S, 26 * S), "GeoSweep — Open Geospatial Protocol & Server Compatibility", font=f_title, fill=hex_rgba(C_TEXT))
    d.text((40 * S, 62 * S), "Clear expectations for r/gis, r/selfhosted & custom server operators (v1.0 vs v1.1)", font=f_sub, fill=hex_rgba(C_CYAN))

    svg = svg_header(W, H, "GeoSweep Protocol Compatibility Matrix")
    svg.append(f'  <text x="40" y="50" fill="{C_TEXT}" font-family="DejaVu Sans, sans-serif" font-size="26" font-weight="700">GeoSweep — Open Geospatial Protocol &amp; Server Compatibility</text>')
    svg.append(f'  <text x="40" y="76" fill="{C_CYAN}" font-family="DejaVu Sans, sans-serif" font-size="14">Clear expectations for r/gis, r/selfhosted &amp; custom server operators (v1.0 vs v1.1)</text>')

    rows = [
        ("OGC API - Tiles", "v1.0 NATIVE", C_GREEN, "WebMercatorQuad ({z}/{y}/{x}) • pygeoapi, GeoServer, pg_tileserv"),
        ("OGC API - EDR", "v1.0 NATIVE", C_GREEN, "/position & /corridor • CoverageJSON • Strictly CRS84 POINT(lon lat)"),
        ("PMTiles (v3)", "v1.0 NATIVE", C_GREEN, "MapLibre 11.7+ pmtiles:// • Single-file offline & S3/CDN basemaps"),
        ("GeoJSON / OGC Features", "v1.0 NATIVE", C_GREEN, "Live warning polygons & local on-device geofencing"),
        ("STAC API + COG (TiTiler)", "v1.1 ROADMAP", C_CYAN, "Viewport search + dynamic colormap & band-math raster tiles"),
        ("FlatGeobuf (.fgb)", "v1.1 ROADMAP", C_CYAN, "HTTP range-request bbox streaming for large vector datasets"),
        ("WMS 1.3.0 / WMTS", "PARTIAL", C_AMBER, "Supported via XYZ/WebMercator tile template & GetLegendGraphic"),
        ("Proprietary Esri REST", "NOT PLANNED", C_RED, "Use open OGC API or GeoJSON export bridge instead"),
    ]

    tx, ty, tw = 40, 102, 1120
    d.rounded_rectangle([tx * S, ty * S, (tx + tw) * S, (ty + 40) * S], radius=8 * S, fill=hex_rgba(C_SLATE_800))
    d.text((60 * S, (ty + 11) * S), "PROTOCOL / FORMAT", font=f_th, fill=hex_rgba(C_TEXT))
    d.text((330 * S, (ty + 11) * S), "STATUS", font=f_th, fill=hex_rgba(C_TEXT))
    d.text((510 * S, (ty + 11) * S), "IMPLEMENTATION NOTES & TESTED SERVERS", font=f_th, fill=hex_rgba(C_TEXT))

    svg.append(f'  <rect x="{tx}" y="{ty}" width="{tw}" height="40" rx="8" fill="{C_SLATE_800}"/>')
    svg.append(f'  <text x="60" y="{ty + 25}" fill="{C_TEXT}" font-family="DejaVu Sans, sans-serif" font-size="13.5" font-weight="700">PROTOCOL / FORMAT</text>')
    svg.append(f'  <text x="330" y="{ty + 25}" fill="{C_TEXT}" font-family="DejaVu Sans, sans-serif" font-size="13.5" font-weight="700">STATUS</text>')
    svg.append(f'  <text x="510" y="{ty + 25}" fill="{C_TEXT}" font-family="DejaVu Sans, sans-serif" font-size="13.5" font-weight="700">IMPLEMENTATION NOTES &amp; TESTED SERVERS</text>')

    ry = ty + 48
    for idx, (proto, status, col, note) in enumerate(rows):
        bg = C_SLATE_900 if idx % 2 == 0 else "#131F35"
        d.rounded_rectangle([tx * S, ry * S, (tx + tw) * S, (ry + 46) * S], radius=6 * S, fill=hex_rgba(bg, 235))
        d.text((60 * S, (ry + 14) * S), proto, font=f_th, fill=hex_rgba(C_TEXT))
        img = composite(img, lambda ov, _ry=ry, _col=col: ov.rounded_rectangle(
            [326 * S, (_ry + 10) * S, 468 * S, (_ry + 36) * S], radius=12 * S,
            fill=hex_rgba(_col, 42), outline=hex_rgba(_col, 210), width=2 * S))
        d = ImageDraw.Draw(img, "RGBA")
        d.text((342 * S, (ry + 15) * S), status, font=f_pill, fill=hex_rgba(col))
        d.text((510 * S, (ry + 14) * S), note, font=f_td, fill=hex_rgba(C_MUTED))

        svg.append(f'  <rect x="{tx}" y="{ry}" width="{tw}" height="46" rx="6" fill="{bg}" fill-opacity="0.92"/>')
        svg.append(f'  <text x="60" y="{ry + 28}" fill="{C_TEXT}" font-family="DejaVu Sans, sans-serif" font-size="13.5" font-weight="700">{html.escape(proto)}</text>')
        svg.append(f'  <rect x="326" y="{ry + 10}" width="142" height="26" rx="12" fill="{col}" fill-opacity="0.16" stroke="{col}" stroke-width="1.2"/>')
        svg.append(f'  <text x="342" y="{ry + 27}" fill="{col}" font-family="DejaVu Sans, sans-serif" font-size="11.5" font-weight="700">{html.escape(status)}</text>')
        svg.append(f'  <text x="510" y="{ry + 28}" fill="{C_MUTED}" font-family="DejaVu Sans, sans-serif" font-size="13">{html.escape(note)}</text>')
        ry += 52

    svg.append('</svg>')
    svg_text = "\n".join(svg) + "\n"
    save_png_webp(img, out_dir, "geosweep-protocol-compatibility-matrix", W, H)
    save_svg(svg_text, out_dir, "geosweep-protocol-compatibility-matrix")
    return svg_text


# Diagram 4 (1000x480): GeoRecipe 1-Tap Preset Card with Colorbar Legend & Deterministic QR Preview
def build_georecipe_card_visual(out_dir: str) -> str:
    W, H = 1000, 480
    S = 2
    img = make_bg(W * S, H * S)
    d = ImageDraw.Draw(img, "RGBA")

    f_title = load_font(26 * S, bold=True)
    f_sub = load_font(15 * S, bold=False)
    f_h = load_font(16 * S, bold=True)
    f_b = load_font(13 * S, bold=False)
    f_mono = load_font(12 * S, bold=False)

    d.rounded_rectangle([30 * S, 30 * S, (W - 30) * S, (H - 30) * S], radius=18 * S,
                        fill=hex_rgba(C_SLATE_900, 240), outline=hex_rgba(C_CYAN, 170), width=2 * S)
    d.text((62 * S, 56 * S), "GeoRecipe — 1-Tap Preset Sharing", font=f_title, fill=hex_rgba(C_TEXT))
    d.text((62 * S, 94 * S), "Share complete OGC layer stacks, legends & range rings via QR or deep link (zero secrets)", font=f_sub, fill=hex_rgba(C_CYAN))

    svg = svg_header(W, H, "GeoSweep GeoRecipe 1-Tap Preset Card")
    svg.append(f'  <rect x="30" y="30" width="{W - 60}" height="{H - 60}" rx="18" fill="{C_SLATE_900}" fill-opacity="0.95" stroke="{C_CYAN}" stroke-width="2"/>')
    svg.append(f'  <text x="62" y="80" fill="{C_TEXT}" font-family="DejaVu Sans, sans-serif" font-size="26" font-weight="700">GeoRecipe — 1-Tap Preset Sharing</text>')
    svg.append(f'  <text x="62" y="108" fill="{C_CYAN}" font-family="DejaVu Sans, sans-serif" font-size="14.5">Share complete OGC layer stacks, legends &amp; range rings via QR or deep link (zero secrets)</text>')

    items = [
        ("Preset Name:", "NOAA MRMS + GOES-East Convective Stack"),
        ("Layers (3):", "1. MRMS Reflectivity (10m temporal) • 2. GOES IR • 3. NWS Polygons"),
        ("EDR Endpoint:", "pygeoapi /collections/hrrr-surface/corridor (CRS84)"),
        ("Legend Stops:", "20 dBZ (#4ADE80) → 40 dBZ (#FACC15) → 55+ dBZ (#EF4444)"),
        ("Deep Link:", "geosweep://import?url=https://geosweep.app/presets/mrms.json"),
        ("Security:", "API keys & Bearer tokens automatically stripped before export"),
    ]
    iy = 148
    for k, v in items:
        d.text((62 * S, iy * S), k, font=f_h, fill=hex_rgba(C_TEXT))
        d.text((205 * S, (iy + 2) * S), v, font=f_b, fill=hex_rgba(C_MUTED))
        svg.append(f'  <text x="62" y="{iy + 14}" fill="{C_TEXT}" font-family="DejaVu Sans, sans-serif" font-size="14" font-weight="700">{html.escape(k)}</text>')
        svg.append(f'  <text x="205" y="{iy + 14}" fill="{C_MUTED}" font-family="DejaVu Sans, sans-serif" font-size="13">{html.escape(v)}</text>')
        iy += 36

    lx, ly, lw, lh = 62, 378, 560, 22
    stops = ["#4ADE80", "#16A34A", "#FACC15", "#F97316", "#EF4444", "#B91C1C"]
    seg_w = lw / len(stops)
    for i, col in enumerate(stops):
        x0 = lx + i * seg_w
        d.rectangle([x0 * S, ly * S, (x0 + seg_w) * S, (ly + lh) * S], fill=hex_rgba(col))
        svg.append(f'  <rect x="{x0:.1f}" y="{ly}" width="{seg_w:.1f}" height="{lh}" fill="{col}"/>')
    d.text((lx * S, (ly + 28) * S), "15 dBZ        25 dBZ        35 dBZ        45 dBZ        55 dBZ        65+ dBZ", font=f_mono, fill=hex_rgba(C_MUTED))
    svg.append(f'  <text x="{lx}" y="{ly + 38}" fill="{C_MUTED}" font-family="DejaVu Sans, sans-serif" font-size="11.5">15 dBZ          25 dBZ          35 dBZ          45 dBZ          55 dBZ          65+ dBZ</text>')

    qx, qy, qsize = 735, 148, 200
    d.rounded_rectangle([(qx - 14) * S, (qy - 14) * S, (qx + qsize + 14) * S, (qy + qsize + 14) * S],
                        radius=14 * S, fill=hex_rgba("#FFFFFF"))
    svg.append(f'  <rect x="{qx - 14}" y="{qy - 14}" width="{qsize + 28}" height="{qsize + 28}" rx="14" fill="#FFFFFF"/>')

    cells = 15
    cell_px = qsize / cells
    for r in range(cells):
        for c in range(cells):
            in_tl = r < 5 and c < 5
            in_tr = r < 5 and c >= cells - 5
            in_bl = r >= cells - 5 and c < 5
            draw_cell = False
            if in_tl or in_tr or in_bl:
                lr = r if r < 5 else r - (cells - 5)
                lc = c if c < 5 else c - (cells - 5)
                if lr in (0, 4) or lc in (0, 4) or (lr == 2 and lc == 2):
                    draw_cell = True
            else:
                draw_cell = ((r * 7 + c * 13 + r * c) % 3 == 0)
            if draw_cell:
                cx0, cy0 = qx + c * cell_px, qy + r * cell_px
                d.rectangle([cx0 * S, cy0 * S, (cx0 + cell_px - 1) * S, (cy0 + cell_px - 1) * S], fill=hex_rgba(C_NAVY_950))
                svg.append(f'  <rect x="{cx0:.1f}" y="{cy0:.1f}" width="{cell_px - 0.8:.1f}" height="{cell_px - 0.8:.1f}" fill="{C_NAVY_950}"/>')

    d.text((735 * S, 376 * S), "Scan to Import in GeoSweep", font=f_b, fill=hex_rgba(C_CYAN))
    svg.append(f'  <text x="735" y="392" fill="{C_CYAN}" font-family="DejaVu Sans, sans-serif" font-size="13" font-weight="700">Scan to Import in GeoSweep</text>')

    svg.append('</svg>')
    svg_text = "\n".join(svg) + "\n"
    save_png_webp(img, out_dir, "geosweep-georecipe-card", W, H)
    save_svg(svg_text, out_dir, "geosweep-georecipe-card")
    return svg_text


# Output Style 4: Wraps all 4 validated SVGs into zero-dependency Shadow DOM Web Components
def build_web_components(out_dir: str, svgs: dict[str, str]):
    def strip_xml_decl(s: str) -> str:
        lines = [ln for ln in s.splitlines() if not ln.strip().startswith("<?xml")]
        return "\n".join(lines).replace("`", "\\`").replace("${", "\\${")

    js_code = (
        "/**\n"
        " * GeoSweep Reusable Web Components (Shadow DOM, Zero Dependencies)\n"
        " * Drop-in custom elements for https://geosweep.app/ and documentation:\n"
        " *   <geosweep-architecture-diagram></geosweep-architecture-diagram>\n"
        " *   <geosweep-edr-corridor></geosweep-edr-corridor>\n"
        " *   <geosweep-protocol-matrix></geosweep-protocol-matrix>\n"
        " *   <geosweep-recipe-card></geosweep-recipe-card>\n"
        " */\n"
        "(function () {\n"
        "  const TEMPLATES = {\n"
        '    "geosweep-architecture-diagram": `' + strip_xml_decl(svgs["arch"]) + '`,\n'
        '    "geosweep-edr-corridor": `' + strip_xml_decl(svgs["edr"]) + '`,\n'
        '    "geosweep-protocol-matrix": `' + strip_xml_decl(svgs["proto"]) + '`,\n'
        '    "geosweep-recipe-card": `' + strip_xml_decl(svgs["recipe"]) + '`\n'
        "  };\n\n"
        "  Object.entries(TEMPLATES).forEach(([tagName, svgMarkup]) => {\n"
        "    if (customElements.get(tagName)) return;\n"
        "    class GeoSweepVisualElement extends HTMLElement {\n"
        "      connectedCallback() {\n"
        '        const shadow = this.attachShadow({ mode: "open" });\n'
        '        const maxWidth = this.getAttribute("max-width") || "100%";\n'
        '        const caption = this.getAttribute("caption") || "";\n'
        "        shadow.innerHTML = `\n"
        "          <style>\n"
        "            :host {\n"
        "              display: block;\n"
        "              max-width: ${maxWidth};\n"
        "              margin: 1.25rem auto;\n"
        '              font-family: system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;\n'
        "            }\n"
        "            figure {\n"
        "              margin: 0;\n"
        "              background: #090F1A;\n"
        "              border: 1px solid #334155;\n"
        "              border-radius: 14px;\n"
        "              overflow: hidden;\n"
        "              box-shadow: 0 12px 32px rgba(0, 0, 0, 0.35);\n"
        "            }\n"
        "            .svg-wrap svg { display: block; width: 100%; height: auto; }\n"
        "            figcaption {\n"
        "              padding: 0.75rem 1rem;\n"
        "              font-size: 0.875rem;\n"
        "              color: #94A3B8;\n"
        "              background: #0F172A;\n"
        "              border-top: 1px solid #1E293B;\n"
        "            }\n"
        "          </style>\n"
        "          <figure>\n"
        '            <div class="svg-wrap">${svgMarkup}</div>\n'
        '            ${caption ? `<figcaption>${caption}</figcaption>` : ""}\n'
        "          </figure>\n"
        "        `;\n"
        "      }\n"
        "    }\n"
        "    customElements.define(tagName, GeoSweepVisualElement);\n"
        "  });\n"
        "})();\n"
    )
    with open(os.path.join(out_dir, "geosweep-visual-components.js"), "w", encoding="utf-8") as f:
        f.write(js_code)

    demo_html = """<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>GeoSweep — Visual Components &amp; Multi-Format Showcase</title>
  <style>
    body { margin: 0; padding: 2rem 1.25rem; background: #060A12; color: #F8FAFC; font-family: system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; line-height: 1.5; }
    main { max-width: 1120px; margin: 0 auto; }
    p.lead { color: #38BDF8; margin-top: 0; margin-bottom: 2rem; }
    h2 { margin-top: 2.5rem; border-bottom: 1px solid #1E293B; padding-bottom: 0.4rem; }
    code { background: #1E293B; padding: 0.15rem 0.4rem; border-radius: 6px; color: #7DD3FC; }
  </style>
</head>
<body>
  <main>
    <h1>GeoSweep — Architecture &amp; Differentiator Visual Components</h1>
    <p class="lead">Rendered via zero-dependency Shadow DOM Web Components (<code>geosweep-visual-components.js</code>). Matching PNG, SVG, and WebP masters live alongside this file.</p>
    <h2>1. Unified DI &amp; Split-Stream Architecture</h2>
    <geosweep-architecture-diagram caption="Figure 1: AppServicesContainer DI seam + split high/low-frequency StateFlows for Android Auto stability."></geosweep-architecture-diagram>
    <h2>2. OGC API - EDR Corridor-Ahead &amp; 4D Vertical Queries</h2>
    <geosweep-edr-corridor caption="Figure 2: Heading-projected WKT LINESTRING corridor query with zero-cloud local geofencing."></geosweep-edr-corridor>
    <h2>3. Protocol &amp; Server Compatibility Matrix</h2>
    <geosweep-protocol-matrix caption="Figure 3: Open geospatial protocol matrix for geosweep.app and GitHub README."></geosweep-protocol-matrix>
    <h2>4. GeoRecipe 1-Tap Preset Card</h2>
    <geosweep-recipe-card caption="Figure 4: Shareable, secret-stripped OGC layer stack with explicit color-ramp legend metadata."></geosweep-recipe-card>
  </main>
  <script src="./geosweep-visual-components.js"></script>
</body>
</html>
"""
    with open(os.path.join(out_dir, "geosweep-visuals-demo.html"), "w", encoding="utf-8") as f:
        f.write(demo_html)


def main():
    parser = argparse.ArgumentParser(description="Generate GeoSweep PNG, SVG, WebP, and Web Component visuals.")
    parser.add_argument("--out", default="./visual-assets", help="Output directory")
    args = parser.parse_args()
    os.makedirs(args.out, exist_ok=True)

    svgs = {
        "arch": build_architecture_visual(args.out),
        "edr": build_edr_corridor_visual(args.out),
        "proto": build_protocol_matrix_visual(args.out),
        "recipe": build_georecipe_card_visual(args.out),
    }
    build_web_components(args.out, svgs)

    for fn in sorted(os.listdir(args.out)):
        fp = os.path.join(args.out, fn)
        if os.path.isfile(fp):
            print(f"Generated {fn}: {os.path.getsize(fp):,} bytes")


if __name__ == "__main__":
    main()
