#!/usr/bin/env python3
"""
GeoSweep web and social graphics generator.

Generates all missing web, social, Open Graph, GitHub, and PWA favicon assets
using the approved GeoSweep Supercell v2 stepped NEXRAD emblem.

Outputs:
  1. og-image-1200x630.png               (Open Graph / link preview card, 24-bit RGB)
  2. github-social-preview-1280x640.png  (GitHub repo social preview, 24-bit RGB)
  3. social-header-banner-1500x500.png   (X / LinkedIn / Mastodon banner, 24-bit RGB)
  4. favicon-32x32.png                   (Browser tab favicon)
  5. apple-touch-icon-180x180.png        (iOS / Safari home-screen bookmark icon)
  6. icon-192x192.png                    (PWA standard icon)
  7. icon-512x512.png                    (PWA high-res icon)
  8. favicon.ico                         (Multi-resolution 16x16, 32x32, 48x48 ICO)

Dependencies:
  pip install pillow numpy

Usage:
  python generate_web_and_social_graphics.py --out ./web-and-social-graphics
"""

import argparse
from collections.abc import Callable
import math
import os

import numpy as np
from PIL import Image, ImageDraw, ImageFont


def load_font(size: int, bold: bool = False) -> ImageFont.FreeTypeFont | ImageFont.ImageFont:
    """Load a platform font at the requested size.

    Parameters
    ----------
    size : int
        Requested font size in pixels.
    bold : bool
        Select the bold font face when true.

    Returns
    -------
    ImageFont.FreeTypeFont | ImageFont.ImageFont
        Font selected from the available system faces, or Pillow's built-in default.
    """
    candidates = (
        [
            "/usr/share/fonts/truetype/inter/Inter-Bold.ttf",
            "/usr/share/fonts/truetype/roboto/Roboto-Bold.ttf",
            r"C:\Windows\Fonts\segoeuib.ttf",
            r"C:\Windows\Fonts\arialbd.ttf",
        ]
        if bold
        else [
            "/usr/share/fonts/truetype/inter/Inter-Regular.ttf",
            "/usr/share/fonts/truetype/roboto/Roboto-Regular.ttf",
            r"C:\Windows\Fonts\segoeui.ttf",
            r"C:\Windows\Fonts\arial.ttf",
        ]
    )
    for path in candidates:
        if os.path.exists(path):
            return ImageFont.truetype(path, size)
    return ImageFont.load_default()


def polar_to_cartesian(cx: float, cy: float, r: float, angle_deg: float) -> tuple[float, float]:
    """Convert a bearing and radius to image coordinates.

    Parameters
    ----------
    cx : float
        Horizontal center coordinate in pixels.
    cy : float
        Vertical center coordinate in pixels.
    r : float
        Circle radius in pixels.
    angle_deg : float
        Bearing in degrees clockwise from north.

    Returns
    -------
    tuple[float, float]
        A pair containing the calculated horizontal and vertical coordinates.
    """
    rad = math.radians(angle_deg - 90.0)
    return cx + r * math.cos(rad), cy + r * math.sin(rad)


def make_radial_bg(
    w: int,
    h: int,
    cx_ratio: float = 0.5,
    cy_ratio: float = 0.5,
    c_inner: tuple[int, int, int] = (22, 45, 78),
    c_outer: tuple[int, int, int] = (9, 15, 26),
) -> Image.Image:
    """Create a radial background image with an RGBA gradient.

    Parameters
    ----------
    w : int
        Width in pixels or normalized diagram units.
    h : int
        Height in pixels or normalized diagram units.
    cx_ratio : float
        Gradient center position as a fraction of image width.
    cy_ratio : float
        Gradient center position as a fraction of image height.
    c_inner : tuple[int, int, int]
        RGB color at the center of the radial gradient.
    c_outer : tuple[int, int, int]
        RGB color at the outer edge of the radial gradient.

    Returns
    -------
    Image.Image
        RGBA image containing the radial color gradient.
    """
    y, x = np.ogrid[:h, :w]
    cx, cy = w * cx_ratio, h * cy_ratio
    max_r = math.hypot(max(cx, w - cx), max(cy, h - cy))
    dist = np.clip(np.hypot(x - cx, y - cy) / max_r, 0.0, 1.0)
    t = dist**1.15
    arr = np.zeros((h, w, 4), dtype=np.uint8)
    for ch in range(3):
        arr[:, :, ch] = (c_inner[ch] * (1.0 - t) + c_outer[ch] * t).astype(np.uint8)
    arr[:, :, 3] = 255
    return Image.fromarray(arr, mode="RGBA")


def composite_layer(
    base_img: Image.Image, draw_fn: Callable[[ImageDraw.ImageDraw], None]
) -> Image.Image:
    """Draw a callback onto a transparent overlay and composite it over the base image.

    Parameters
    ----------
    base_img : Image.Image
        Base image receiving the rendered layers.
    draw_fn : Callable[[ImageDraw.ImageDraw], None]
        Callback that draws into a transparent RGBA overlay.

    Returns
    -------
    Image.Image
        New image with the drawing callback composited over the base image.
    """
    overlay = Image.new("RGBA", base_img.size, (0, 0, 0, 0))
    draw = ImageDraw.Draw(overlay, "RGBA")
    draw_fn(draw)
    return Image.alpha_composite(base_img, overlay)


def draw_dashed_circle(
    draw: ImageDraw.ImageDraw,
    cx: float,
    cy: float,
    r: float,
    color: tuple[int, ...],
    width: int,
    dash_deg: float = 10,
    gap_deg: float = 7,
) -> None:
    """Draw a circle from separated arc segments.

    Parameters
    ----------
    draw : ImageDraw.ImageDraw
        Pillow drawing context used to render or measure text.
    cx : float
        Horizontal center coordinate in pixels.
    cy : float
        Vertical center coordinate in pixels.
    r : float
        Circle radius in pixels.
    color : tuple[int, ...]
        Hexadecimal color string used for the arrow.
    width : int
        Stroke width in pixels.
    dash_deg : float
        Angular length of each arc segment in degrees.
    gap_deg : float
        Angular gap between arc segments in degrees.
    """
    bbox = [cx - r, cy - r, cx + r, cy + r]
    angle: float = 0.0
    while angle < 360:
        end_angle = min(angle + dash_deg, 360)
        draw.arc(bbox, start=angle, end=end_angle, fill=color, width=width)
        angle += dash_deg + gap_deg


def draw_grid(img: Image.Image, step: int = 96) -> Image.Image:
    """Overlay evenly spaced cyan grid lines on the image.

    Parameters
    ----------
    img : Image.Image
        Image to decorate with grid lines or timeline controls.
    step : int
        Distance between adjacent grid lines in pixels.

    Returns
    -------
    Image.Image
        New image with cyan grid lines composited over the input.
    """
    w, h = img.size

    def _g(d: ImageDraw.ImageDraw) -> None:
        """Draw evenly spaced grid lines on the overlay.

        Parameters
        ----------
        d : ImageDraw.ImageDraw
            Pillow drawing context receiving the overlay elements.
        """
        for gx in range(0, w, step):
            d.line([(gx, 0), (gx, h)], fill=(56, 189, 248, 16), width=2)
        for gy in range(0, h, step):
            d.line([(0, gy), (w, gy)], fill=(56, 189, 248, 16), width=2)

    return composite_layer(img, _g)


def build_stepped_supercell_layer(
    w: int,
    h: int,
    radar_cx: float,
    radar_cy: float,
    outer_r: float,
    storm_cx: float,
    storm_cy: float,
    scale: float = 1.28,
) -> Image.Image:
    """Render the stepped supercell reflectivity field into an RGBA image.

    Parameters
    ----------
    w : int
        Width in pixels or normalized diagram units.
    h : int
        Height in pixels or normalized diagram units.
    radar_cx : float
        Horizontal center of the radar circle in pixels.
    radar_cy : float
        Vertical center of the radar circle in pixels.
    outer_r : float
        Outer radar radius in pixels.
    storm_cx : float
        Horizontal center of the storm field in pixels.
    storm_cy : float
        Vertical center of the storm field in pixels.
    scale : float
        Scale factor applied to the storm field.

    Returns
    -------
    Image.Image
        RGBA image containing the stepped reflectivity field.
    """
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    s = outer_r * scale
    lx = (xx - storm_cx) / s
    ly = (yy - storm_cy) / s

    ang = math.radians(-34.0)
    ca, sa = math.cos(ang), math.sin(ang)
    rx = lx * ca - ly * sa
    ry = lx * sa + ly * ca

    f_core = 1.12 * np.exp(-((rx + 0.03) ** 2 / (2 * 0.115**2) + (ry - 0.01) ** 2 / (2 * 0.095**2)))
    f_ffd = 0.78 * np.exp(-((rx - 0.16) ** 2 / (2 * 0.23**2) + (ry + 0.06) ** 2 / (2 * 0.14**2)))
    f_shield = 0.52 * np.exp(-((rx - 0.18) ** 2 / (2 * 0.35**2) + (ry + 0.03) ** 2 / (2 * 0.23**2)))
    f_hook = 0.72 * np.exp(-((rx + 0.18) ** 2 / (2 * 0.08**2) + (ry - 0.16) ** 2 / (2 * 0.09**2)))
    f_hook_tip = 0.56 * np.exp(
        -((rx + 0.10) ** 2 / (2 * 0.068**2) + (ry - 0.23) ** 2 / (2 * 0.058**2))
    )
    f_notch = 0.46 * np.exp(
        -((rx + 0.01) ** 2 / (2 * 0.068**2) + (ry - 0.18) ** 2 / (2 * 0.068**2))
    )

    ripple = 0.035 * np.sin(rx * 16.0 + ry * 8.0) * np.cos(ry * 14.0 - rx * 6.0)
    field = np.clip(f_core + f_ffd + f_shield + f_hook + f_hook_tip - f_notch + ripple, 0.0, 1.6)

    bands = [
        (0.22, 74, 222, 128, 195),
        (0.38, 22, 163, 74, 232),
        (0.56, 250, 204, 21, 245),
        (0.74, 249, 115, 22, 250),
        (0.94, 239, 68, 68, 255),
        (1.16, 185, 28, 28, 255),
    ]

    rgba = np.zeros((h, w, 4), dtype=np.float32)
    edge = 0.014
    for idx, (thresh, r, g, b, a) in enumerate(bands):
        t = np.clip((field - (thresh - edge)) / (2.0 * edge), 0.0, 1.0)
        t = t * t * (3.0 - 2.0 * t)
        if idx == 0:
            rgba[:, :, 0] = r
            rgba[:, :, 1] = g
            rgba[:, :, 2] = b
            rgba[:, :, 3] = a * t
        else:
            rgba[:, :, 0] = rgba[:, :, 0] * (1.0 - t) + r * t
            rgba[:, :, 1] = rgba[:, :, 1] * (1.0 - t) + g * t
            rgba[:, :, 2] = rgba[:, :, 2] * (1.0 - t) + b * t
            rgba[:, :, 3] = rgba[:, :, 3] * (1.0 - t) + a * t

    dist_center = np.hypot(xx - radar_cx, yy - radar_cy)
    radial_mask = np.clip((outer_r * 0.99 - dist_center) / max(3.0, outer_r * 0.025), 0.0, 1.0)
    rgba[:, :, 3] = np.clip(rgba[:, :, 3] * radial_mask, 0, 255)
    return Image.fromarray(rgba.astype(np.uint8), mode="RGBA")


def draw_emblem_on(base_img: Image.Image, cx: float, cy: float, outer_r: float) -> Image.Image:
    """Composite the Supercell v2 radar emblem over the base image.

    Parameters
    ----------
    base_img : Image.Image
        Base image receiving the rendered layers.
    cx : float
        Horizontal center coordinate in pixels.
    cy : float
        Vertical center coordinate in pixels.
    outer_r : float
        Outer radar radius in pixels.

    Returns
    -------
    Image.Image
        New image with the radar emblem composited over the base image.
    """
    w, h = base_img.size
    img = base_img.copy()
    storm = build_stepped_supercell_layer(
        w,
        h,
        cx,
        cy,
        outer_r,
        storm_cx=cx - outer_r * 0.44,
        storm_cy=cy + outer_r * 0.14,
        scale=1.28,
    )
    img = Image.alpha_composite(img, storm)

    sweep_deg = 68.0
    trail_deg = 70.0
    steps = 56

    def _wedge(d: ImageDraw.ImageDraw) -> None:
        """Draw the translucent radar sweep wedge.

        Parameters
        ----------
        d : ImageDraw.ImageDraw
            Pillow drawing context receiving the overlay elements.
        """
        bbox = [cx - outer_r, cy - outer_r, cx + outer_r, cy + outer_r]
        for i in range(steps):
            frac = i / float(steps)
            a_lead = (sweep_deg - 90.0) - frac * trail_deg
            a_tail = (sweep_deg - 90.0) - (frac + 1.0 / steps) * trail_deg - 0.6
            alpha = int(142 * ((1.0 - frac) ** 1.65))
            d.pieslice(bbox, start=a_tail, end=a_lead, fill=(56, 189, 248, alpha))

    img = composite_layer(img, _wedge)

    def _rings(d: ImageDraw.ImageDraw) -> None:
        """Draw the concentric range rings and leading beam.

        Parameters
        ----------
        d : ImageDraw.ImageDraw
            Pillow drawing context receiving the overlay elements.
        """
        r3, r2, r1 = outer_r, outer_r * 0.67, outer_r * 0.36
        draw_dashed_circle(d, cx, cy, r3, (56, 189, 248, 135), max(2, int(outer_r * 0.032)), 10, 7)
        draw_dashed_circle(d, cx, cy, r2, (56, 189, 248, 200), max(2, int(outer_r * 0.036)), 12, 7)
        d.ellipse(
            [cx - r1, cy - r1, cx + r1, cy + r1],
            outline=(56, 189, 248, 235),
            width=max(2, int(outer_r * 0.036)),
        )
        bx, by = polar_to_cartesian(cx, cy, outer_r, sweep_deg)
        d.line([(cx, cy), (bx, by)], fill=(125, 211, 252, 245), width=max(3, int(outer_r * 0.040)))

    img = composite_layer(img, _rings)

    img = composite_layer(
        img,
        lambda d: d.ellipse(
            [cx - outer_r * 0.24, cy - outer_r * 0.24, cx + outer_r * 0.24, cy + outer_r * 0.24],
            fill=(56, 189, 248, 72),
        ),
    )

    def _puck(d: ImageDraw.ImageDraw) -> None:
        """Draw the location pointer and center puck.

        Parameters
        ----------
        d : ImageDraw.ImageDraw
            Pillow drawing context receiving the overlay elements.
        """
        pts = [
            (cx, cy - outer_r * 0.45),
            (cx + outer_r * 0.15, cy - outer_r * 0.20),
            (cx, cy - outer_r * 0.26),
            (cx - outer_r * 0.15, cy - outer_r * 0.20),
        ]
        sw = max(2, int(outer_r * 0.036))
        d.polygon(pts, fill=(2, 132, 199, 255))
        for i in range(len(pts)):
            d.line([pts[i], pts[(i + 1) % len(pts)]], fill=(255, 255, 255, 255), width=sw)
        dr = outer_r * 0.135
        ds = max(3, int(outer_r * 0.045))
        d.ellipse(
            [cx - dr, cy - dr, cx + dr, cy + dr],
            fill=(2, 132, 199, 255),
            outline=(255, 255, 255, 255),
            width=ds,
        )

    return composite_layer(img, _puck)


def draw_timeline_card(
    img: Image.Image, x0: int, y0: int, x1: int, y1: int, header: str
) -> Image.Image:
    """Draw the header, LIVE status, and playback timeline onto the card.

    Parameters
    ----------
    img : Image.Image
        Image to decorate with grid lines or timeline controls.
    x0 : int
        Left edge coordinate in pixels.
    y0 : int
        Top edge coordinate in pixels.
    x1 : int
        Starting horizontal coordinate in diagram units.
    y1 : int
        Starting vertical coordinate in diagram units.
    header : str
        Timeline heading text.

    Returns
    -------
    Image.Image
        Image with the playback controls composited over the base image.
    """
    f_pill = load_font(int((y1 - y0) * 0.20), bold=True)
    f_axis = load_font(int((y1 - y0) * 0.175), bold=True)
    tx0, tx1 = x0 + 36, x1 - 36
    ty = y0 + int((y1 - y0) * 0.64)
    dot_x = tx0 + int((tx1 - tx0) * 0.78)

    def _ui(d: ImageDraw.ImageDraw) -> None:
        """Draw the timeline pill and playback controls.

        Parameters
        ----------
        d : ImageDraw.ImageDraw
            Pillow drawing context receiving the overlay elements.
        """
        d.rounded_rectangle(
            [x0, y0, x1, y1], radius=24, fill=(15, 23, 42, 234), outline=(51, 65, 85, 255), width=3
        )
        d.text((x0 + 34, y0 + 24), header, font=f_pill, fill=(226, 232, 240, 255))
        # LIVE pill
        pw = 136
        d.rounded_rectangle(
            [x1 - pw - 28, y0 + 20, x1 - 28, y0 + 66],
            radius=18,
            fill=(16, 185, 129, 46),
            outline=(16, 185, 129, 170),
            width=2,
        )
        d.ellipse([x1 - pw - 12, y0 + 35, x1 - pw + 4, y0 + 51], fill=(52, 211, 153, 255))
        d.text((x1 - pw + 14, y0 + 26), "LIVE", font=f_axis, fill=(52, 211, 153, 255))
        d.line([(tx0, ty), (tx1, ty)], fill=(51, 65, 85, 255), width=10)
        d.line([(tx0, ty), (dot_x, ty)], fill=(56, 189, 248, 255), width=10)
        d.text((tx0, ty + 16), "-6h", font=f_axis, fill=(148, 163, 184, 255))
        d.text((tx1 - 68, ty + 16), "Now", font=f_axis, fill=(148, 163, 184, 255))

    img = composite_layer(img, _ui)
    img = composite_layer(
        img,
        lambda d: d.ellipse([dot_x - 24, ty - 24, dot_x + 24, ty + 24], fill=(56, 189, 248, 75)),
    )
    img = composite_layer(
        img,
        lambda d: d.ellipse(
            [dot_x - 13, ty - 13, dot_x + 13, ty + 13],
            fill=(56, 189, 248, 255),
            outline=(255, 255, 255, 255),
            width=4,
        ),
    )
    return img


def fit_font(
    draw: ImageDraw.ImageDraw,
    text: str,
    max_width: int,
    start_size: int,
    bold: bool = False,
    min_size: int = 16,
) -> ImageFont.FreeTypeFont | ImageFont.ImageFont:
    """Select the largest candidate font that fits within the width.

    Parameters
    ----------
    draw : ImageDraw.ImageDraw
        Pillow drawing context used to render or measure text.
    text : str
        UTF-8 text to encode or measure.
    max_width : int
        Maximum allowed text width in pixels.
    start_size : int
        Initial font size in pixels.
    bold : bool
        Select the bold font face when true.
    min_size : int
        Smallest font size to try.

    Returns
    -------
    ImageFont.FreeTypeFont | ImageFont.ImageFont
        Largest candidate font that fits, or the minimum-size fallback.
    """
    size = start_size
    while size >= min_size:
        f = load_font(size, bold=bold)
        bb = draw.textbbox((0, 0), text, font=f)
        if (bb[2] - bb[0]) <= max_width:
            return f
        size -= 2
    return load_font(min_size, bold=bold)


def generate_card(
    out_path: str,
    w: int,
    h: int,
    subtitle: str,
    footer_badge: str,
    card_header: str = "RADAR  •  CLOUDS  •  OGC EDR",
) -> None:
    # 2x supersampled render with strict right-margin bounding-box fit
    """Render and save a 2x supersampled web or social card.

    Parameters
    ----------
    out_path : str
        Destination path for the generated file.
    w : int
        Width in pixels or normalized diagram units.
    h : int
        Height in pixels or normalized diagram units.
    subtitle : str
        Optional secondary label text.
    footer_badge : str
        Footer copy shown below the card title.
    card_header : str
        Heading shown inside the playback timeline.
    """
    W, H = w * 2, h * 2
    img = make_radial_bg(W, H, cx_ratio=0.24, cy_ratio=0.50)
    img = draw_grid(img, step=128)

    emblem_r = min(H * 0.31, W * 0.14)
    emblem_cx = W * 0.21
    emblem_cy = H * 0.50
    img = draw_emblem_on(img, emblem_cx, emblem_cy, emblem_r)

    tx = int(W * 0.39)
    card_x1 = int(W * 0.92)
    max_text_w = card_x1 - (tx + 4)

    probe = ImageDraw.Draw(Image.new("RGBA", (10, 10)))
    f_title = fit_font(probe, "GeoSweep", max_text_w, int(H * 0.145), bold=True)
    f_sub = fit_font(probe, subtitle, max_text_w, int(H * 0.048), bold=False)
    f_foot = fit_font(probe, footer_badge, max_text_w, int(H * 0.031), bold=True)

    title_y = int(H * 0.20)
    sub_y = int(H * 0.39)
    card_y0 = int(H * 0.50)
    card_y1 = int(H * 0.67)

    def _text(d: ImageDraw.ImageDraw) -> None:
        """Draw the card title, subtitle, and footer copy.

        Parameters
        ----------
        d : ImageDraw.ImageDraw
            Pillow drawing context receiving the overlay elements.
        """
        d.text((tx, title_y), "GeoSweep", font=f_title, fill=(248, 250, 252, 255))
        d.text((tx + 4, sub_y), subtitle, font=f_sub, fill=(56, 189, 248, 255))
        d.text((tx + 4, int(H * 0.74)), footer_badge, font=f_foot, fill=(148, 163, 184, 255))

    img = composite_layer(img, _text)
    img = draw_timeline_card(img, tx + 4, card_y0, card_x1, card_y1, header=card_header)

    img.resize((w, h), Image.Resampling.LANCZOS).convert("RGB").save(out_path, format="PNG")


def main() -> None:
    """Parse CLI options and write web and social assets."""
    parser = argparse.ArgumentParser(
        description="Generate GeoSweep web, social, and favicon graphics."
    )
    parser.add_argument("--out", default="./web-and-social-graphics", help="Output directory")
    args = parser.parse_args()
    os.makedirs(args.out, exist_ok=True)

    # 1. Open Graph 1200x630
    p_og = os.path.join(args.out, "og-image-1200x630.png")
    generate_card(
        p_og,
        1200,
        630,
        subtitle="Real-Time Earth Observation for Android & Auto",
        footer_badge="geosweep.app  •  MapLibre Native  •  6-Hour Playback  •  Offline Maps",
    )

    # 2. GitHub Social Preview 1280x640
    p_gh = os.path.join(args.out, "github-social-preview-1280x640.png")
    generate_card(
        p_gh,
        1280,
        640,
        subtitle="Open-Standards Radar, Clouds, & OGC Telemetry",
        footer_badge="Kotlin  •  Jetpack Compose  •  MapLibre  •  Android Auto  •  Glance Widget",
        card_header="OGC API - TILES  •  OGC API - EDR",
    )

    # 3. Social Header Banner 1500x500 (X / LinkedIn / Mastodon)
    W, H = 3000, 1000
    banner = make_radial_bg(W, H, cx_ratio=0.30, cy_ratio=0.50)
    banner = draw_grid(banner, step=128)
    banner = draw_emblem_on(banner, cx=860.0, cy=500.0, outer_r=285.0)

    f_bt = load_font(154, bold=True)
    f_bs = load_font(54, bold=False)
    f_bf = load_font(36, bold=True)

    def _btxt(d: ImageDraw.ImageDraw) -> None:
        """Draw the social banner copy.

        Parameters
        ----------
        d : ImageDraw.ImageDraw
            Pillow drawing context receiving the overlay elements.
        """
        d.text((1280, 260), "GeoSweep", font=f_bt, fill=(248, 250, 252, 255))
        d.text(
            (1286, 452),
            "Real-Time Earth Observation on Phone, Widget, & Dash",
            font=f_bs,
            fill=(56, 189, 248, 255),
        )
        d.text(
            (1286, 558),
            "OGC API - Tiles   •   OGC API - EDR   •   6-Hour Radar Playback   •   geosweep.app",
            font=f_bf,
            fill=(148, 163, 184, 255),
        )

    banner = composite_layer(banner, _btxt)
    p_soc = os.path.join(args.out, "social-header-banner-1500x500.png")
    banner.resize((1500, 500), Image.Resampling.LANCZOS).convert("RGB").save(p_soc, format="PNG")

    # 4. Master square icon at 1024x1024 for Favicons & PWA icons
    S = 1024
    sq = make_radial_bg(S, S)
    sq = draw_emblem_on(sq, S / 2, S / 2, S * 0.39)

    p_512 = os.path.join(args.out, "icon-512x512.png")
    p_192 = os.path.join(args.out, "icon-192x192.png")
    p_180 = os.path.join(args.out, "apple-touch-icon-180x180.png")
    p_32 = os.path.join(args.out, "favicon-32x32.png")
    p_ico = os.path.join(args.out, "favicon.ico")

    sq.resize((512, 512), Image.Resampling.LANCZOS).save(p_512, format="PNG")
    sq.resize((192, 192), Image.Resampling.LANCZOS).save(p_192, format="PNG")
    sq.resize((180, 180), Image.Resampling.LANCZOS).convert("RGB").save(p_180, format="PNG")
    sq.resize((32, 32), Image.Resampling.LANCZOS).save(p_32, format="PNG")
    sq.save(p_ico, format="ICO", sizes=[(16, 16), (32, 32), (48, 48)])

    for p in [p_og, p_gh, p_soc, p_512, p_192, p_180, p_32, p_ico]:
        print(f"Created {os.path.basename(p)}: {os.path.getsize(p):,} bytes")


if __name__ == "__main__":
    main()
