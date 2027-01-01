#!/usr/bin/env python3
"""
GeoSweep Supercell v2 brand asset generator.

Builds the complete production asset suite from the approved GeoSweep v2
stepped NEXRAD supercell emblem (larger 9:00-side footprint, 6 crisp stepped
reflectivity bands: Light Green -> Rich Green -> Yellow -> Vivid Orange ->
Bright Red -> Deep Crimson Core).

Outputs:
  1. geosweep-supercell-v2-icon-512x512.png
  2. geosweep-supercell-v2-adaptive-fg-432x432.png
  3. geosweep-supercell-v2-splash-icon-288dp.png
  4. geosweep-supercell-v2-mask-preview.png
  5. geosweep-supercell-v2-feature-graphic-1024x500.png
  6. geosweep-supercell-v2-icon-512x512.svg
  7. geosweep-supercell-v2-animated-512x512.webp
  8. geosweep-supercell-v2-animated-512x512.gif
  9. geosweep-supercell-v2-animated-256x256.gif
 10. geosweep-supercell-v2-animated-preview-strip.png

Dependencies:
  pip install pillow numpy

Usage:
  python generate_supercell_v2_suite.py --out ./supercell-v2-suite --frames 72 --fps 24
"""

import argparse
from collections.abc import Callable
import math
import os
import xml.etree.ElementTree as ET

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
    c_inner: tuple[int, int, int] = (22, 42, 74),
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


def build_static_rings_layer(w: int, h: int, cx: float, cy: float, outer_r: float) -> Image.Image:
    """Build the static outer, middle, and inner range rings.

    Parameters
    ----------
    w : int
        Width in pixels or normalized diagram units.
    h : int
        Height in pixels or normalized diagram units.
    cx : float
        Horizontal center coordinate in pixels.
    cy : float
        Vertical center coordinate in pixels.
    outer_r : float
        Outer radar radius in pixels.

    Returns
    -------
    Image.Image
        Transparent RGBA image containing the three static range rings.
    """
    r3, r2, r1 = outer_r, outer_r * 0.67, outer_r * 0.36
    layer = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer, "RGBA")
    draw_dashed_circle(
        d, cx, cy, r3, (56, 189, 248, 135), max(2, int(outer_r * 0.032)), dash_deg=10, gap_deg=7
    )
    draw_dashed_circle(
        d, cx, cy, r2, (56, 189, 248, 200), max(2, int(outer_r * 0.036)), dash_deg=12, gap_deg=7
    )
    d.ellipse(
        [cx - r1, cy - r1, cx + r1, cy + r1],
        outline=(56, 189, 248, 235),
        width=max(2, int(outer_r * 0.036)),
    )
    return layer


def build_stepped_supercell_layer(
    w: int,
    h: int,
    radar_cx: float,
    radar_cy: float,
    outer_r: float,
    storm_cx: float,
    storm_cy: float,
    scale: float = 1.28,
    sweep_deg: float | None = None,
    global_alpha: float = 1.0,
    rotation_deg: float = -34.0,
    evolution_phase: float = 0.0,
    clip_to_radar: bool = True,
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
    sweep_deg : float | None
        Radar sweep bearing in degrees.
    global_alpha : float
        Opacity multiplier for the storm layer.
    rotation_deg : float
        Storm rotation angle in degrees.
    evolution_phase : float
        Storm evolution progress from zero to one.
    clip_to_radar : bool
        Fade storm pixels at the circular radar boundary when true.

    Returns
    -------
    Image.Image
        RGBA image containing the stepped reflectivity field.
    """
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)

    s = outer_r * scale
    lx = (xx - storm_cx) / s
    ly = (yy - storm_cy) / s

    ang = math.radians(rotation_deg)
    ca, sa = math.cos(ang), math.sin(ang)
    rx = lx * ca - ly * sa
    ry = lx * sa + ly * ca

    # Progress through a storm's life cycle instead of oscillating the whole
    # echo: the core pulses, the leading flank spreads, and the rear hook and
    # notch deform as precipitation develops. Progress zero is the baseline.
    development = float(np.clip(evolution_phase, 0.0, 1.0))
    core_pulse = math.sin(math.pi * development)
    phase = 2.0 * math.pi * development

    core_x = 0.115 * (1.0 + 0.10 * core_pulse)
    core_y = 0.095 * (1.0 - 0.08 * core_pulse)
    f_core = (
        1.12
        * (1.0 + 0.18 * core_pulse)
        * np.exp(
            -0.5
            * (
                ((rx + 0.03 - 0.025 * development) / core_x) ** 2
                + ((ry - 0.01 + 0.015 * development) / core_y) ** 2
            )
        )
    )

    ffd_x = 0.23 * (1.0 + 0.30 * development)
    ffd_y = 0.14 * (1.0 + 0.12 * development)
    f_ffd = (
        0.78
        * (1.0 + 0.12 * core_pulse)
        * np.exp(
            -0.5
            * (
                ((rx - 0.16 - 0.07 * development) / ffd_x) ** 2
                + ((ry + 0.06 + 0.025 * development) / ffd_y) ** 2
            )
        )
    )

    shield_x = 0.35 * (1.0 + 0.24 * development)
    shield_y = 0.23 * (1.0 + 0.16 * development)
    f_shield = (
        0.52
        * (1.0 + 0.08 * core_pulse)
        * np.exp(
            -0.5
            * (
                ((rx - 0.18 + 0.06 * development) / shield_x) ** 2
                + ((ry + 0.03 + 0.035 * development) / shield_y) ** 2
            )
        )
    )

    hook_x = 0.08 * (1.0 + 0.32 * development)
    hook_y = 0.09 * (1.0 + 0.14 * development)
    f_hook = (
        0.72
        * (1.0 + 0.18 * core_pulse)
        * np.exp(
            -0.5
            * (
                ((rx + 0.18 + 0.035 * development) / hook_x) ** 2
                + ((ry - 0.16 - 0.05 * development) / hook_y) ** 2
            )
        )
    )
    tip_x = 0.068 * (1.0 + 0.22 * development)
    tip_y = 0.058 * (1.0 + 0.18 * development)
    f_hook_tip = (
        0.56
        * (1.0 + 0.20 * core_pulse)
        * np.exp(
            -0.5
            * (
                ((rx + 0.10 + 0.045 * development) / tip_x) ** 2
                + ((ry - 0.23 - 0.07 * development) / tip_y) ** 2
            )
        )
    )
    notch_x = 0.068 * (1.0 + 0.35 * development)
    notch_y = 0.068 * (1.0 + 0.20 * development)
    f_notch = (
        0.46
        * (1.0 + 0.22 * development)
        * np.exp(
            -0.5
            * (
                ((rx + 0.01 + 0.035 * development) / notch_x) ** 2
                + ((ry - 0.18 - 0.045 * development) / notch_y) ** 2
            )
        )
    )

    # Embedded cells pulse along the leading edge as the storm advances.
    cell_a_x = 0.34 + 0.10 * development
    cell_a_y = -0.03 - 0.06 * development
    cell_a = (
        0.62
        * development
        * np.exp(-0.5 * (((rx - cell_a_x) / 0.09) ** 2 + ((ry - cell_a_y) / 0.075) ** 2))
    )
    cell_b_x = -0.29 + 0.12 * development
    cell_b_y = 0.22 + 0.04 * development
    cell_b = (
        0.42
        * development
        * np.exp(-0.5 * (((rx - cell_b_x) / 0.075) ** 2 + ((ry - cell_b_y) / 0.065) ** 2))
    )

    main_echo = f_core + f_ffd + f_shield + f_hook + f_hook_tip + cell_a + cell_b - f_notch
    dissipation = float(np.clip((development - 0.30) / 0.35, 0.0, 1.0))
    dissipation = dissipation * dissipation * (3.0 - 2.0 * dissipation)
    fragment_ramp = float(np.clip((development - 0.32) / 0.22, 0.0, 1.0))
    fragment_ramp = fragment_ramp * fragment_ramp * (3.0 - 2.0 * fragment_ramp)
    fragment_decay = float(np.clip((development - 0.82) / 0.18, 0.0, 1.0))
    fragment_decay = fragment_decay * fragment_decay * (3.0 - 2.0 * fragment_decay)
    fragment_strength = fragment_ramp * (1.0 - fragment_decay)
    fragment_size = 1.0 - 0.48 * dissipation

    # As the broad echo breaks apart, smaller convective returns separate,
    # drift forward, and shrink. They are zero in the baseline frame.
    fragment_a = (
        0.74
        * fragment_strength
        * np.exp(
            -0.5
            * (
                ((rx - (0.25 + 0.45 * development)) / (0.052 * fragment_size)) ** 2
                + ((ry + 0.12 + 0.18 * development) / (0.048 * fragment_size)) ** 2
            )
        )
    )
    fragment_b = (
        0.62
        * fragment_strength
        * np.exp(
            -0.5
            * (
                ((rx + 0.10 + 0.20 * development) / (0.046 * fragment_size)) ** 2
                + ((ry - 0.28 - 0.35 * development) / (0.042 * fragment_size)) ** 2
            )
        )
    )
    fragment_c = (
        0.48
        * fragment_strength
        * np.exp(
            -0.5
            * (
                ((rx + 0.25 + 0.30 * development) / (0.038 * fragment_size)) ** 2
                + ((ry + 0.25 + 0.20 * development) / (0.035 * fragment_size)) ** 2
            )
        )
    )

    texture = 0.035 * np.sin(rx * 16.0 + ry * 8.0 + phase) * np.cos(
        ry * 14.0 - rx * 6.0 - phase * 0.7
    ) + 0.075 * development * np.sin(rx * 31.0 + ry * 19.0 + phase * 1.3) * np.cos(
        ry * 27.0 - rx * 22.0 - phase
    )
    breakup_holes = (
        0.30
        * dissipation
        * np.maximum(0.0, np.sin(rx * 22.0 + phase) * np.cos(ry * 19.0 - phase * 0.8))
    )
    field = np.clip(
        main_echo * (1.0 - 0.88 * dissipation)
        + fragment_a
        + fragment_b
        + fragment_c
        + texture
        - breakup_holes,
        0.0,
        1.6,
    )

    bands = [
        (0.22, 74, 222, 128, 195),  # Bright Light Green
        (0.38, 22, 163, 74, 232),  # Rich Radar Green
        (0.56, 250, 204, 21, 245),  # Bright Yellow
        (0.74, 249, 115, 22, 250),  # Vivid Orange
        (0.94, 239, 68, 68, 255),  # Bright Red
        (1.16, 185, 28, 28, 255),  # Deep Crimson Core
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

    boost = np.ones((h, w), dtype=np.float32)
    if sweep_deg is not None:
        pix_ang = (np.degrees(np.arctan2(yy - radar_cy, xx - radar_cx)) + 90.0) % 360.0
        lag = (sweep_deg - pix_ang) % 360.0
        boost = 1.0 + 0.18 * np.exp(-lag / 55.0)

    dist_center = np.hypot(xx - radar_cx, yy - radar_cy)
    if clip_to_radar:
        radial_mask = np.clip((outer_r * 0.99 - dist_center) / max(3.0, outer_r * 0.025), 0.0, 1.0)
    else:
        edge_distance = np.minimum.reduce([xx, yy, w - 1 - xx, h - 1 - yy])
        radial_mask = np.clip(edge_distance / 10.0, 0.0, 1.0)

    rgba[:, :, :3] = np.clip(rgba[:, :, :3] * boost[:, :, None], 0, 255)
    rgba[:, :, 3] = np.clip(rgba[:, :, 3] * radial_mask * global_alpha, 0, 255)

    return Image.fromarray(rgba.astype(np.uint8), mode="RGBA")


def pointer_bearing_at(t: float) -> float:
    """Calculate the animated pointer bearing for a normalized time.

    Parameters
    ----------
    t : float
        Normalized animation time from zero to one.

    Returns
    -------
    float
        Pointer bearing in degrees, normalized from zero through 360.
    """
    return (
        25.0 * math.sin(2.0 * math.pi * t)
        + 85.0 * math.sin(2.0 * math.pi * t - 0.8)
        + 45.0 * math.sin(4.0 * math.pi * t + 0.4)
        + 360.0
    ) % 360.0


def render_supercell_v2(
    base_img: Image.Image,
    static_rings: Image.Image,
    cx: float,
    cy: float,
    outer_r: float,
    sweep_deg: float,
    pointer_deg: float,
    storm_cx: float,
    storm_cy: float,
    storm_scale: float = 1.28,
    storm_alpha: float = 1.0,
    pulse_phase: float = 0.0,
    apply_sweep_boost: bool = False,
    storm_rotation_deg: float = -34.0,
    storm_evolution_phase: float = 0.0,
    clip_storm_to_radar: bool = True,
) -> Image.Image:
    """Composite the storm, sweep, rings, halo, and location pointer.

    Parameters
    ----------
    base_img : Image.Image
        Base image receiving the rendered layers.
    static_rings : Image.Image
        Pre-rendered static range ring layer.
    cx : float
        Horizontal center coordinate in pixels.
    cy : float
        Vertical center coordinate in pixels.
    outer_r : float
        Outer radar radius in pixels.
    sweep_deg : float
        Radar sweep bearing in degrees.
    pointer_deg : float
        Pointer rotation angle in degrees.
    storm_cx : float
        Horizontal center of the storm field in pixels.
    storm_cy : float
        Vertical center of the storm field in pixels.
    storm_scale : float
        Scale factor applied to the storm field.
    storm_alpha : float
        Opacity multiplier applied to the storm field.
    pulse_phase : float
        Normalized phase of the location halo pulse.
    apply_sweep_boost : bool
        Brighten returns near the sweep bearing when true.
    storm_rotation_deg : float
        Rotation angle applied to the storm field.
    storm_evolution_phase : float
        Storm evolution progress from zero to one.
    clip_storm_to_radar : bool
        Clip storm pixels to the radar circle when true.

    Returns
    -------
    Image.Image
        Composited RGBA frame of the animated emblem.
    """
    w, h = base_img.size
    img = base_img.copy()

    storm_layer = build_stepped_supercell_layer(
        w,
        h,
        cx,
        cy,
        outer_r,
        storm_cx,
        storm_cy,
        scale=storm_scale,
        sweep_deg=sweep_deg if apply_sweep_boost else None,
        global_alpha=storm_alpha,
        rotation_deg=storm_rotation_deg,
        evolution_phase=storm_evolution_phase,
        clip_to_radar=clip_storm_to_radar,
    )
    img = Image.alpha_composite(img, storm_layer)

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
    img = Image.alpha_composite(img, static_rings)

    bx_end, by_end = polar_to_cartesian(cx, cy, outer_r, sweep_deg)

    def _beam(d: ImageDraw.ImageDraw) -> None:
        """Draw the leading radar beam.

        Parameters
        ----------
        d : ImageDraw.ImageDraw
            Pillow drawing context receiving the overlay elements.
        """
        d.line(
            [(cx, cy), (bx_end, by_end)],
            fill=(125, 211, 252, 245),
            width=max(3, int(outer_r * 0.040)),
        )

    img = composite_layer(img, _beam)

    pulse = 0.5 + 0.5 * math.sin(4.0 * math.pi * pulse_phase)
    halo_r = outer_r * (0.23 + 0.04 * pulse)
    halo_alpha = int(62 + 30 * (1.0 - pulse))

    def _halo(d: ImageDraw.ImageDraw) -> None:
        """Draw the pulsing location halo.

        Parameters
        ----------
        d : ImageDraw.ImageDraw
            Pillow drawing context receiving the overlay elements.
        """
        d.ellipse(
            [cx - halo_r, cy - halo_r, cx + halo_r, cy + halo_r], fill=(56, 189, 248, halo_alpha)
        )

    img = composite_layer(img, _halo)

    def _puck(d: ImageDraw.ImageDraw) -> None:
        """Draw the location pointer and center puck.

        Parameters
        ----------
        d : ImageDraw.ImageDraw
            Pillow drawing context receiving the overlay elements.
        """
        rad = math.radians(pointer_deg)
        cos_a, sin_a = math.cos(rad), math.sin(rad)

        def rot(dx: float, dy: float) -> tuple[float, float]:
            """Rotate an offset and translate it around the emblem center.

            Parameters
            ----------
            dx : float
                Horizontal offset from the image center.
            dy : float
                Vertical offset from the image center.

            Returns
            -------
            tuple[float, float]
                Pair of translated image coordinates.
            """
            return (cx + dx * cos_a - dy * sin_a, cy + dx * sin_a + dy * cos_a)

        pts = [
            rot(0.0, -outer_r * 0.45),
            rot(outer_r * 0.15, -outer_r * 0.20),
            rot(0.0, -outer_r * 0.26),
            rot(-outer_r * 0.15, -outer_r * 0.20),
        ]
        stroke_w = max(2, int(outer_r * 0.036))
        d.polygon(pts, fill=(2, 132, 199, 255))
        for idx in range(len(pts)):
            d.line([pts[idx], pts[(idx + 1) % len(pts)]], fill=(255, 255, 255, 255), width=stroke_w)

        dot_r = outer_r * 0.135
        dot_stroke = max(3, int(outer_r * 0.045))
        d.ellipse(
            [cx - dot_r, cy - dot_r, cx + dot_r, cy + dot_r],
            fill=(2, 132, 199, 255),
            outline=(255, 255, 255, 255),
            width=dot_stroke,
        )

    return composite_layer(img, _puck)


def generate_stepped_svg(out_path: str) -> None:
    """Validate and write the static stepped emblem SVG.

    Parameters
    ----------
    out_path : str
        Destination path for the generated file.
    """
    cx = cy = 256.0
    r3 = 189.44
    r2 = r3 * 0.67
    r1 = r3 * 0.36
    x0, y0 = polar_to_cartesian(cx, cy, r3, 0.0)
    x1, y1 = polar_to_cartesian(cx, cy, r3, 68.0)
    gx0, gy0 = polar_to_cartesian(cx, cy, r3 * 0.72, 66.0)
    gx1, gy1 = polar_to_cartesian(cx, cy, r3 * 0.85, 0.0)
    circ3 = 2.0 * math.pi * r3
    circ2 = 2.0 * math.pi * r2

    svg = f"""<?xml version="1.0" encoding="UTF-8"?>
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512" width="512" height="512">
  <defs>
    <radialGradient id="bgGrad" cx="50%" cy="50%" r="70%">
      <stop offset="0%" stop-color="#162A4A"/>
      <stop offset="100%" stop-color="#090F1A"/>
    </radialGradient>
    <linearGradient id="sweepGrad" gradientUnits="userSpaceOnUse" x1="{gx0:.2f}" y1="{gy0:.2f}" x2="{gx1:.2f}" y2="{gy1:.2f}">
      <stop offset="0%" stop-color="#38BDF8" stop-opacity="0.54"/>
      <stop offset="55%" stop-color="#38BDF8" stop-opacity="0.20"/>
      <stop offset="100%" stop-color="#38BDF8" stop-opacity="0.00"/>
    </linearGradient>
    <clipPath id="radarClip">
      <circle cx="256" cy="256" r="{r3:.2f}"/>
    </clipPath>
  </defs>

  <rect width="512" height="512" fill="url(#bgGrad)"/>

  <!-- Approved stepped NEXRAD supercell (6 crisp bands, elevated toward 9:00 side) -->
  <g clip-path="url(#radarClip)">
    <path d="M 80,318 C 66,258 104,198 164,196 C 216,194 278,236 318,292 C 344,328 326,386 276,396 C 228,406 184,386 154,360 C 138,346 126,356 108,354 C 90,352 84,334 80,318 Z" fill="#4ADE80" fill-opacity="0.80"/>
    <path d="M 92,312 C 80,262 114,212 166,210 C 212,208 266,246 298,294 C 318,324 302,370 262,378 C 222,386 184,366 156,344 C 142,332 130,342 114,340 C 98,338 96,326 92,312 Z" fill="#16A34A" fill-opacity="0.92"/>
    <path d="M 102,306 C 94,268 124,226 168,224 C 208,222 252,256 276,296 C 290,320 278,352 246,358 C 214,364 182,346 158,328 C 144,318 134,328 120,326 C 108,324 106,316 102,306 Z" fill="#FACC15" fill-opacity="0.96"/>
    <path d="M 110,302 C 104,272 132,238 170,236 C 204,234 240,264 260,296 C 270,314 260,338 234,342 C 208,346 180,332 158,316 C 146,308 136,316 124,314 C 114,312 112,308 110,302 Z" fill="#F97316" fill-opacity="0.98"/>
    <path d="M 118,298 C 114,276 138,248 170,248 C 198,248 228,272 244,296 C 252,310 244,328 222,330 C 200,332 178,320 158,308 C 146,300 138,308 128,306 C 122,304 120,302 118,298 Z" fill="#EF4444"/>
    <path d="M 128,294 C 126,278 144,258 170,258 C 192,258 214,276 226,294 C 232,304 226,316 208,318 C 190,320 172,310 156,300 C 146,294 138,300 132,298 C 129,297 128,296 128,294 Z" fill="#B91C1C"/>
  </g>

  <!-- Radar sweep wedge (upper-right) -->
  <path d="M {cx:.2f},{cy:.2f} L {x0:.2f},{y0:.2f} A {r3:.2f},{r3:.2f} 0 0,1 {x1:.2f},{y1:.2f} Z" fill="url(#sweepGrad)"/>

  <!-- Concentric range rings -->
  <circle cx="256" cy="256" r="{r3:.2f}" fill="none" stroke="#38BDF8" stroke-width="6.0" stroke-opacity="0.52" stroke-dasharray="{circ3 / 22 * 0.58:.2f} {circ3 / 22 * 0.42:.2f}" stroke-linecap="round"/>
  <circle cx="256" cy="256" r="{r2:.2f}" fill="none" stroke="#38BDF8" stroke-width="6.8" stroke-opacity="0.78" stroke-dasharray="{circ2 / 18 * 0.62:.2f} {circ2 / 18 * 0.38:.2f}" stroke-linecap="round"/>
  <circle cx="256" cy="256" r="{r1:.2f}" fill="none" stroke="#38BDF8" stroke-width="6.8" stroke-opacity="0.92"/>

  <!-- Leading radar beam at 68 deg -->
  <line x1="256" y1="256" x2="{x1:.2f}" y2="{y1:.2f}" stroke="#7DD3FC" stroke-width="7.8" stroke-linecap="round"/>

  <!-- Location halo, north arrow & blue GPS dot -->
  <circle cx="256" cy="256" r="46" fill="#38BDF8" fill-opacity="0.28"/>
  <polygon points="256,171 284,218 256,207 228,218" fill="#0284C7" stroke="#FFFFFF" stroke-width="6.8" stroke-linejoin="round"/>
  <circle cx="256" cy="256" r="25.5" fill="#0284C7" stroke="#FFFFFF" stroke-width="8.5"/>
</svg>
"""
    ET.fromstring(svg)  # noqa: S314 -- validate only this internally generated SVG string.
    with open(out_path, "w", encoding="utf-8") as f:
        f.write(svg)


def apply_circle_mask(im: Image.Image) -> Image.Image:
    """Apply a circular alpha mask to an image.

    Parameters
    ----------
    im : Image.Image
        Image receiving the alpha mask.

    Returns
    -------
    Image.Image
        New RGBA image with transparency outside the circular mask.
    """
    m = Image.new("L", im.size, 0)
    ImageDraw.Draw(m).ellipse([0, 0, im.size[0] - 1, im.size[1] - 1], fill=255)
    out = Image.new("RGBA", im.size, (0, 0, 0, 0))
    out.paste(im, (0, 0), m)
    return out


def apply_rounded_mask(im: Image.Image, radius: int) -> Image.Image:
    """Apply a rounded-rectangle alpha mask to an image.

    Parameters
    ----------
    im : Image.Image
        Image receiving the alpha mask.
    radius : int
        Rounded corner radius in pixels.

    Returns
    -------
    Image.Image
        New RGBA image with transparency outside the rounded-rectangle mask.
    """
    m = Image.new("L", im.size, 0)
    ImageDraw.Draw(m).rounded_rectangle(
        [0, 0, im.size[0] - 1, im.size[1] - 1], radius=radius, fill=255
    )
    out = Image.new("RGBA", im.size, (0, 0, 0, 0))
    out.paste(im, (0, 0), m)
    return out


def main() -> None:
    """Parse CLI options and write the Supercell v2 brand assets."""
    parser = argparse.ArgumentParser(
        description="Generate approved GeoSweep Supercell v2 asset suite."
    )
    parser.add_argument("--out", default="./supercell-v2-suite", help="Output directory")
    parser.add_argument("--frames", type=int, default=72, help="Animation frames (default 72)")
    parser.add_argument("--fps", type=int, default=24, help="Animation FPS (default 24)")
    args = parser.parse_args()
    os.makedirs(args.out, exist_ok=True)

    # 1. Static 512x512 App Icon (2x supersampled)
    S = 1024
    r_s = S * 0.37
    bg_s = make_radial_bg(S, S)
    rings_s = build_static_rings_layer(S, S, S / 2, S / 2, r_s)
    icon_hi = render_supercell_v2(
        bg_s,
        rings_s,
        S / 2,
        S / 2,
        r_s,
        sweep_deg=68.0,
        pointer_deg=0.0,
        storm_cx=S / 2 - r_s * 0.44,
        storm_cy=S / 2 + r_s * 0.14,
        storm_scale=1.28,
        storm_alpha=1.0,
    )
    p_icon_512 = os.path.join(args.out, "geosweep-supercell-v2-icon-512x512.png")
    icon_hi.resize((512, 512), Image.Resampling.LANCZOS).save(p_icon_512, format="PNG")

    # 2. Static 432x432 Adaptive Icon Foreground (within 66/108 safe zone)
    AF = 864
    r_af = AF * (27.5 / 108.0)
    fg_empty = Image.new("RGBA", (AF, AF), (0, 0, 0, 0))
    rings_af = build_static_rings_layer(AF, AF, AF / 2, AF / 2, r_af)
    fg_hi = render_supercell_v2(
        fg_empty,
        rings_af,
        AF / 2,
        AF / 2,
        r_af,
        sweep_deg=68.0,
        pointer_deg=0.0,
        storm_cx=AF / 2 - r_af * 0.44,
        storm_cy=AF / 2 + r_af * 0.14,
        storm_scale=1.28,
        storm_alpha=1.0,
    )
    fg_432 = fg_hi.resize((432, 432), Image.Resampling.LANCZOS)
    p_fg_432 = os.path.join(args.out, "geosweep-supercell-v2-adaptive-fg-432x432.png")
    fg_432.save(p_fg_432, format="PNG")

    # 3. Android 12-16+ Splash Screen Icon (1152x1152 = 288dp @ xxxhdpi, emblem inside 160dp safe circle)
    SP = 1152
    r_sp = SP * (72.0 / 288.0)
    sp_empty = Image.new("RGBA", (SP, SP), (0, 0, 0, 0))
    rings_sp = build_static_rings_layer(SP, SP, SP / 2, SP / 2, r_sp)
    sp_img = render_supercell_v2(
        sp_empty,
        rings_sp,
        SP / 2,
        SP / 2,
        r_sp,
        sweep_deg=68.0,
        pointer_deg=0.0,
        storm_cx=SP / 2 - r_sp * 0.44,
        storm_cy=SP / 2 + r_sp * 0.14,
        storm_scale=1.28,
        storm_alpha=1.0,
    )
    p_splash = os.path.join(args.out, "geosweep-supercell-v2-splash-icon-288dp.png")
    sp_img.save(p_splash, format="PNG")

    # 4. Adaptive Mask Preview Proof Sheet
    bg_432 = make_radial_bg(432, 432)
    comp_adaptive = Image.alpha_composite(bg_432, fg_432)
    crop_m = int(432 * (18.0 / 108.0))
    vis_200 = comp_adaptive.crop((crop_m, crop_m, 432 - crop_m, 432 - crop_m)).resize(
        (200, 200), Image.Resampling.LANCZOS
    )

    proof = Image.new("RGB", (980, 360), (15, 23, 42))
    pdraw = ImageDraw.Draw(proof)
    f_hdr = load_font(24, bold=True)
    f_lbl = load_font(20, bold=True)
    pdraw.text(
        (40, 22),
        "GeoSweep Supercell v2 — Adaptive Launcher Mask Preview",
        font=f_hdr,
        fill=(248, 250, 252),
    )
    masks = [
        ("Pixel (Circle)", apply_circle_mask(vis_200)),
        ("One UI (Squircle)", apply_rounded_mask(vis_200, radius=68)),
        ("Play / Android Auto", apply_rounded_mask(vis_200, radius=44)),
    ]
    for idx, (label, pim) in enumerate(masks):
        px = 70 + idx * 310
        py = 82
        proof.paste(pim, (px, py), pim)
        bb = pdraw.textbbox((0, 0), label, font=f_lbl)
        tw = bb[2] - bb[0]
        pdraw.text((px + (200 - tw) // 2, py + 216), label, font=f_lbl, fill=(203, 213, 225))
    p_mask = os.path.join(args.out, "geosweep-supercell-v2-mask-preview.png")
    proof.save(p_mask, format="PNG")

    # 5. Feature Graphic (1024x500, 24-bit RGB PNG NO ALPHA, 2x supersampled)
    FW, FH = 2048, 1000
    banner = make_radial_bg(
        FW, FH, cx_ratio=0.26, cy_ratio=0.50, c_inner=(22, 45, 78), c_outer=(9, 15, 26)
    )

    def _grid(d: ImageDraw.ImageDraw) -> None:
        """Draw the cyan grid lines.

        Parameters
        ----------
        d : ImageDraw.ImageDraw
            Pillow drawing context receiving the overlay elements.
        """
        for gx in range(0, FW, 128):
            d.line([(gx, 0), (gx, FH)], fill=(56, 189, 248, 18), width=2)
        for gy in range(0, FH, 128):
            d.line([(0, gy), (FW, gy)], fill=(56, 189, 248, 18), width=2)

    banner = composite_layer(banner, _grid)
    emblem_cx, emblem_cy, emblem_r = 480.0, 500.0, 285.0
    rings_b = build_static_rings_layer(FW, FH, emblem_cx, emblem_cy, emblem_r)
    banner = render_supercell_v2(
        banner,
        rings_b,
        emblem_cx,
        emblem_cy,
        emblem_r,
        sweep_deg=68.0,
        pointer_deg=0.0,
        storm_cx=emblem_cx - emblem_r * 0.44,
        storm_cy=emblem_cy + emblem_r * 0.14,
        storm_scale=1.28,
        storm_alpha=1.0,
    )

    f_title = load_font(156, bold=True)
    f_sub = load_font(54, bold=False)
    f_pill = load_font(34, bold=True)
    f_axis = load_font(30, bold=True)

    card_x0, card_y0, card_x1, card_y1 = 870, 560, 1740, 735
    tx0, tx1, ty = card_x0 + 36, card_x1 - 36, card_y0 + 112
    dot_x = tx0 + int((tx1 - tx0) * 0.78)

    def _banner_ui(d: ImageDraw.ImageDraw) -> None:
        """Draw the title, subtitle, and playback controls in the banner.

        Parameters
        ----------
        d : ImageDraw.ImageDraw
            Pillow drawing context receiving the overlay elements.
        """
        d.text((864, 245), "GeoSweep", font=f_title, fill=(248, 250, 252, 255))
        d.text((870, 442), "Real-Time Earth Observation", font=f_sub, fill=(56, 189, 248, 255))
        d.rounded_rectangle(
            [card_x0, card_y0, card_x1, card_y1],
            radius=24,
            fill=(15, 23, 42, 232),
            outline=(51, 65, 85, 255),
            width=3,
        )
        d.text(
            (card_x0 + 34, card_y0 + 26),
            "RADAR  •  CLOUDS  •  OGC EDR",
            font=f_pill,
            fill=(226, 232, 240, 255),
        )
        d.rounded_rectangle(
            [card_x1 - 166, card_y0 + 20, card_x1 - 28, card_y0 + 68],
            radius=18,
            fill=(16, 185, 129, 46),
            outline=(16, 185, 129, 170),
            width=2,
        )
        d.ellipse(
            [card_x1 - 148, card_y0 + 36, card_x1 - 132, card_y0 + 52], fill=(52, 211, 153, 255)
        )
        d.text((card_x1 - 120, card_y0 + 27), "LIVE", font=f_axis, fill=(52, 211, 153, 255))
        d.line([(tx0, ty), (tx1, ty)], fill=(51, 65, 85, 255), width=10)
        d.line([(tx0, ty), (dot_x, ty)], fill=(56, 189, 248, 255), width=10)
        d.text((tx0, ty + 18), "-6h", font=f_axis, fill=(148, 163, 184, 255))
        d.text((tx1 - 70, ty + 18), "Now", font=f_axis, fill=(148, 163, 184, 255))

    banner = composite_layer(banner, _banner_ui)
    banner = composite_layer(
        banner,
        lambda d: d.ellipse([dot_x - 24, ty - 24, dot_x + 24, ty + 24], fill=(56, 189, 248, 75)),
    )
    banner = composite_layer(
        banner,
        lambda d: d.ellipse(
            [dot_x - 13, ty - 13, dot_x + 13, ty + 13],
            fill=(56, 189, 248, 255),
            outline=(255, 255, 255, 255),
            width=4,
        ),
    )

    p_banner = os.path.join(args.out, "geosweep-supercell-v2-feature-graphic-1024x500.png")
    banner.resize((1024, 500), Image.Resampling.LANCZOS).convert("RGB").save(p_banner, format="PNG")

    # 6. Static Stepped SVG
    p_svg = os.path.join(args.out, "geosweep-supercell-v2-icon-512x512.svg")
    generate_stepped_svg(p_svg)

    # 7. Animated Moving-Supercell Suite (512x512 WebP, 512x512 GIF, 256x256 GIF, 6-Frame Strip)
    R = 512
    r_a = R * 0.37
    bg_a = make_radial_bg(R, R)
    rings_a = build_static_rings_layer(R, R, R / 2, R / 2, r_a)

    # Start on the static icon, then advect the echo northeast and dissipate it
    # completely to leave a clear radar display at the end of the sequence.
    baseline_x = R / 2 - r_a * 0.44
    baseline_y = R / 2 + r_a * 0.14
    baseline_frame = icon_hi.resize((R, R), Image.Resampling.LANCZOS).convert("RGB")

    frames_rgb = []
    frames_256 = []
    sample_indices = [round((args.frames - 1) * step / 5.0) for step in range(6)]
    sample_frames = []

    for i in range(args.frames):
        t = i / float(max(1, args.frames - 1))
        sweep_deg = (68.0 + t * 360.0) % 360.0
        pointer_deg = (pointer_bearing_at(t) - pointer_bearing_at(0.0)) % 360.0

        travel = t**1.8
        sx = baseline_x + r_a * 2.0 * travel
        sy = baseline_y - r_a * 1.6 * travel
        breakup = min(1.0, max(0.0, (t - 0.30) / 0.55))
        breakup = breakup * breakup * (3.0 - 2.0 * breakup)
        storm_scale = 1.28 + 0.12 * math.sin(math.pi * travel) - 0.68 * breakup
        storm_rotation = -34.0
        fade = min(1.0, max(0.0, (t - 0.92) / 0.08))
        fade = fade * fade * (3.0 - 2.0 * fade)
        storm_alpha = 1.0 - fade

        frame = render_supercell_v2(
            bg_a,
            rings_a,
            R / 2,
            R / 2,
            r_a,
            sweep_deg=sweep_deg,
            pointer_deg=pointer_deg,
            storm_cx=sx,
            storm_cy=sy,
            storm_scale=storm_scale,
            storm_alpha=storm_alpha,
            pulse_phase=t,
            apply_sweep_boost=True,
            storm_rotation_deg=storm_rotation,
            storm_evolution_phase=t,
            clip_storm_to_radar=False,
        )
        rgb = frame.convert("RGB")
        if t == 0.0:
            rgb = baseline_frame.copy()
        frames_rgb.append(rgb)
        frames_256.append(rgb.resize((256, 256), Image.Resampling.LANCZOS))
        if i in sample_indices:
            sample_frames.append(
                (i, sweep_deg, pointer_deg, rgb.resize((200, 200), Image.Resampling.LANCZOS))
            )

    duration_ms = int(round(1000.0 / args.fps))

    p_webp = os.path.join(args.out, "geosweep-supercell-v2-animated-512x512.webp")
    frames_rgb[0].save(
        p_webp,
        format="WEBP",
        save_all=True,
        append_images=frames_rgb[1:],
        duration=duration_ms,
        loop=0,
        quality=88,
        method=4,
    )

    p_gif512 = os.path.join(args.out, "geosweep-supercell-v2-animated-512x512.gif")
    frames_rgb[0].save(
        p_gif512,
        save_all=True,
        append_images=frames_rgb[1:],
        duration=duration_ms,
        loop=0,
        optimize=True,
    )

    p_gif256 = os.path.join(args.out, "geosweep-supercell-v2-animated-256x256.gif")
    frames_256_p = [f.quantize(colors=128, method=Image.Quantize.MEDIANCUT) for f in frames_256]
    frames_256_p[0].save(
        p_gif256,
        save_all=True,
        append_images=frames_256_p[1:],
        duration=duration_ms,
        loop=0,
        optimize=True,
    )

    strip = Image.new("RGB", (1340, 290), (15, 23, 42))
    sdraw = ImageDraw.Draw(strip)
    f_shdr = load_font(22, bold=True)
    f_slbl = load_font(15, bold=False)
    sdraw.text(
        (24, 14),
        "GeoSweep Supercell v2 Animated Logo — Moving Stepped Supercell + Radar Sweep",
        font=f_shdr,
        fill=(248, 250, 252),
    )
    for idx, (_f_idx, sw, pt, thumb) in enumerate(sample_frames):
        px = 24 + idx * 218
        py = 52
        strip.paste(thumb, (px, py))
        lbl = f"Sweep {sw:03.0f}°  •  Ptr {pt:03.0f}°"
        bb = sdraw.textbbox((0, 0), lbl, font=f_slbl)
        tw = bb[2] - bb[0]
        sdraw.text((px + (200 - tw) // 2, py + 208), lbl, font=f_slbl, fill=(148, 163, 184))
    p_strip = os.path.join(args.out, "geosweep-supercell-v2-animated-preview-strip.png")
    strip.save(p_strip, format="PNG")

    for p in [
        p_icon_512,
        p_fg_432,
        p_splash,
        p_mask,
        p_banner,
        p_svg,
        p_webp,
        p_gif512,
        p_gif256,
        p_strip,
    ]:
        print(f"Created {os.path.basename(p)}: {os.path.getsize(p):,} bytes")


if __name__ == "__main__":
    main()
