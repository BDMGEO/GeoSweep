#!/usr/bin/env python3
"""
GeoSweep marketing graphics generator.

Generates all High & Medium priority marketing graphics using the approved
GeoSweep Supercell v2 stepped NEXRAD emblem and calibrated Material 3 palette.

Includes a built-in ISO/IEC 18004 pure-Python QR Code encoder (Version 3-H)
for https://geosweep.app so zero external QR packages are required.

Dependencies:
  pip install pillow numpy

Usage:
  python generate_marketing_expansion_graphics.py --out ./graphics
"""

import argparse
from collections.abc import Callable
import math
import os
import xml.etree.ElementTree as ET

import numpy as np
from PIL import Image, ImageDraw, ImageFont


# ---------------------------------------------------------------------------
# Pure-Python ISO/IEC 18004 QR Code Generator (Version 3-H, 29x29, <=24 bytes)
# ---------------------------------------------------------------------------
def _gf_init() -> tuple[list[int], list[int]]:
    """Build the GF(256) exponent and logarithm lookup tables.

    Returns
    -------
    tuple[list[int], list[int]]
        Pair containing the GF(256) exponent table and logarithm table.
    """
    exp = [0] * 512
    log = [0] * 256
    x = 1
    for i in range(255):
        exp[i] = x
        log[x] = i
        x <<= 1
        if x & 0x100:
            x ^= 0x11D
    for i in range(255, 512):
        exp[i] = exp[i - 255]
    return exp, log


_GF_EXP, _GF_LOG = _gf_init()


def _gf_mul(a: int, b: int) -> int:
    """Multiply two values in GF(256).

    Parameters
    ----------
    a : int
        First GF(256) value.
    b : int
        Second GF(256) value.

    Returns
    -------
    int
        GF(256) product of the input values.
    """
    if a == 0 or b == 0:
        return 0
    return _GF_EXP[_GF_LOG[a] + _GF_LOG[b]]


def _rs_generator_poly(degree: int) -> list[int]:
    """Build the Reed-Solomon generator polynomial for the requested degree.

    Parameters
    ----------
    degree : int
        Degree of the generator polynomial.

    Returns
    -------
    list[int]
        Reed-Solomon generator coefficient sequence.
    """
    poly = [1]
    for i in range(degree):
        next_poly = [0] * (len(poly) + 1)
        factor = _GF_EXP[i]
        for j, coeff in enumerate(poly):
            next_poly[j] ^= coeff
            next_poly[j + 1] ^= _gf_mul(coeff, factor)
        poly = next_poly
    return poly


def _rs_encode(data: list[int], ec_len: int) -> list[int]:
    """Calculate error-correction codewords for the input data.

    Parameters
    ----------
    data : list[int]
        Input data codewords for Reed-Solomon encoding.
    ec_len : int
        Number of error-correction codewords to append.

    Returns
    -------
    list[int]
        Error-correction codewords for the supplied data.
    """
    gen = _rs_generator_poly(ec_len)
    rem = data + [0] * ec_len
    for i in range(len(data)):
        coef = rem[i]
        if coef != 0:
            for j in range(1, len(gen)):
                rem[i + j] ^= _gf_mul(gen[j], coef)
    return rem[len(data) :]


def _format_bits_h(mask_id: int) -> int:
    """Calculate the QR format information bits for one mask.

    Parameters
    ----------
    mask_id : int
        QR mask pattern index from zero through seven.

    Returns
    -------
    int
        Fifteen QR format bits for the supplied mask.
    """
    data = (0b10 << 3) | mask_id
    rem = data << 10
    gen = 0b10100110111
    for bit in range(14, 9, -1):
        if rem & (1 << bit):
            rem ^= gen << (bit - 10)
    return ((data << 10) | rem) ^ 0b101010000010010


def encode_qr_v3_h(text: str) -> list[list[int]]:
    """Encode UTF-8 text as a Version 3-H QR matrix.

    Parameters
    ----------
    text : str
        UTF-8 text to encode or measure.

    Returns
    -------
    list[list[int]]
        29 by 29 matrix containing light and dark QR modules.

    Raises
    ------
    ValueError
        If the UTF-8 input exceeds the encoder capacity of 24 bytes.
    """
    raw = text.encode("utf-8")
    if len(raw) > 24:
        raise ValueError("Version 3-H supports up to 24 bytes.")

    bits = []

    def push(val: int, n: int) -> None:
        """Append the requested bits to the QR payload.

        Parameters
        ----------
        val : int
            Integer module value to write.
        n : int
            Number of bits to append from the value.
        """
        for b in range(n - 1, -1, -1):
            bits.append((val >> b) & 1)

    push(0b0100, 4)
    push(len(raw), 8)
    for byte in raw:
        push(byte, 8)
    for _ in range(min(4, 208 - len(bits))):
        bits.append(0)
    while len(bits) % 8 != 0:
        bits.append(0)
    data_cw = []
    for i in range(0, len(bits), 8):
        v = 0
        for b in bits[i : i + 8]:
            v = (v << 1) | b
        data_cw.append(v)
    pad_bytes = [0xEC, 0x11]
    p_idx = 0
    while len(data_cw) < 26:
        data_cw.append(pad_bytes[p_idx % 2])
        p_idx += 1

    b1, b2 = data_cw[:13], data_cw[13:26]
    ec1, ec2 = _rs_encode(b1, 22), _rs_encode(b2, 22)

    codewords = []
    for i in range(13):
        codewords.append(b1[i])
        codewords.append(b2[i])
    for i in range(22):
        codewords.append(ec1[i])
        codewords.append(ec2[i])

    stream = []
    for cw in codewords:
        for b in range(7, -1, -1):
            stream.append((cw >> b) & 1)
    stream.extend([0] * 7)

    N = 29
    mat = [[-1] * N for _ in range(N)]
    is_func = [[False] * N for _ in range(N)]

    def set_func(r: int, c: int, val: int) -> None:
        """Set a QR module and mark it as a function module.

        Parameters
        ----------
        r : int
            Circle radius in pixels.
        c : int
            QR matrix column index.
        val : int
            Integer module value to write.
        """
        if 0 <= r < N and 0 <= c < N:
            mat[r][c] = val
            is_func[r][c] = True

    def place_finder(r0: int, c0: int) -> None:
        """Place one QR finder pattern and its separator.

        Parameters
        ----------
        r0 : int
            Top row of the QR finder pattern.
        c0 : int
            Left column of the QR finder pattern.
        """
        for dr in range(-1, 8):
            for dc in range(-1, 8):
                r, c = r0 + dr, c0 + dc
                if 0 <= r < N and 0 <= c < N:
                    if 0 <= dr <= 6 and 0 <= dc <= 6:
                        on = dr in (0, 6) or dc in (0, 6) or (2 <= dr <= 4 and 2 <= dc <= 4)
                        set_func(r, c, 1 if on else 0)
                    else:
                        set_func(r, c, 0)

    place_finder(0, 0)
    place_finder(0, N - 7)
    place_finder(N - 7, 0)

    for dr in range(-2, 3):
        for dc in range(-2, 3):
            on = abs(dr) == 2 or abs(dc) == 2 or (dr == 0 and dc == 0)
            set_func(22 + dr, 22 + dc, 1 if on else 0)

    for i in range(8, N - 8):
        val = 1 if i % 2 == 0 else 0
        set_func(6, i, val)
        set_func(i, 6, val)

    set_func(N - 8, 8, 1)

    for i in range(9):
        if i != 6:
            is_func[8][i] = True
            is_func[i][8] = True
    for i in range(8):
        is_func[8][N - 1 - i] = True
        is_func[N - 1 - i][8] = True

    idx = 0
    col = N - 1
    upward = True
    while col > 0:
        if col == 6:
            col -= 1
        rows = range(N - 1, -1, -1) if upward else range(N)
        for r in rows:
            for dc in (0, -1):
                c = col + dc
                if not is_func[r][c]:
                    mat[r][c] = stream[idx] if idx < len(stream) else 0
                    idx += 1
        col -= 2
        upward = not upward

    def mask_cond(m: int, r: int, c: int) -> bool:
        """Evaluate the selected QR mask at one matrix coordinate.

        Parameters
        ----------
        m : int
            QR mask pattern index.
        r : int
            Circle radius in pixels.
        c : int
            QR matrix column index.

        Returns
        -------
        bool
            True when the selected mask condition matches the matrix coordinate.
        """
        if m == 0:
            return (r + c) % 2 == 0
        if m == 1:
            return r % 2 == 0
        if m == 2:
            return c % 3 == 0
        if m == 3:
            return (r + c) % 3 == 0
        if m == 4:
            return ((r // 2) + (c // 3)) % 2 == 0
        if m == 5:
            return ((r * c) % 2) + ((r * c) % 3) == 0
        if m == 6:
            return (((r * c) % 2) + ((r * c) % 3)) % 2 == 0
        return (((r + c) % 2) + ((r * c) % 3)) % 2 == 0

    best_mat: list[list[int]] = mat
    best_pen = 10**9
    for m in range(8):
        cand = [row[:] for row in mat]
        for r in range(N):
            for c in range(N):
                if not is_func[r][c] and mask_cond(m, r, c):
                    cand[r][c] ^= 1
        fmt = _format_bits_h(m)
        f_bits = [(fmt >> i) & 1 for i in range(15)]
        coords_a = [
            (8, 0),
            (8, 1),
            (8, 2),
            (8, 3),
            (8, 4),
            (8, 5),
            (8, 7),
            (8, 8),
            (7, 8),
            (5, 8),
            (4, 8),
            (3, 8),
            (2, 8),
            (1, 8),
            (0, 8),
        ]
        coords_b = [
            (N - 1, 8),
            (N - 2, 8),
            (N - 3, 8),
            (N - 4, 8),
            (N - 5, 8),
            (N - 6, 8),
            (N - 7, 8),
            (8, N - 8),
            (8, N - 7),
            (8, N - 6),
            (8, N - 5),
            (8, N - 4),
            (8, N - 3),
            (8, N - 2),
            (8, N - 1),
        ]
        for k in range(15):
            r1, c1 = coords_a[k]
            r2, c2 = coords_b[k]
            cand[r1][c1] = f_bits[14 - k]
            cand[r2][c2] = f_bits[14 - k]

        pen = 0
        for r in range(N):
            run = 1
            for c in range(1, N):
                if cand[r][c] == cand[r][c - 1]:
                    run += 1
                    if run == 5:
                        pen += 3
                    elif run > 5:
                        pen += 1
                else:
                    run = 1
        for c in range(N):
            run = 1
            for r in range(1, N):
                if cand[r][c] == cand[r - 1][c]:
                    run += 1
                    if run == 5:
                        pen += 3
                    elif run > 5:
                        pen += 1
                else:
                    run = 1
        for r in range(N - 1):
            for c in range(N - 1):
                s = cand[r][c] + cand[r][c + 1] + cand[r + 1][c] + cand[r + 1][c + 1]
                if s in (0, 4):
                    pen += 3
        dark = sum(sum(row) for row in cand)
        pen += abs(int(dark * 100 / (N * N)) - 50) * 2
        if pen < best_pen:
            best_pen = pen
            best_mat = cand

    return best_mat


# ---------------------------------------------------------------------------
# Core GeoSweep Supercell v2 Drawing Primitives
# ---------------------------------------------------------------------------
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


def draw_grid(img: Image.Image, step: int = 96, alpha: int = 16) -> Image.Image:
    """Overlay evenly spaced cyan grid lines on the image.

    Parameters
    ----------
    img : Image.Image
        Image to decorate with grid lines or timeline controls.
    step : int
        Distance between adjacent grid lines in pixels.
    alpha : int
        Alpha channel for the grid line color.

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
            d.line([(gx, 0), (gx, h)], fill=(56, 189, 248, alpha), width=2)
        for gy in range(0, h, step):
            d.line([(0, gy), (w, gy)], fill=(56, 189, 248, alpha), width=2)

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
    clip_to_circle: bool = True,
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
    clip_to_circle : bool
        Clip storm pixels to the radar circle when true.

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

    if clip_to_circle:
        dist_center = np.hypot(xx - radar_cx, yy - radar_cy)
        radial_mask = np.clip((outer_r * 0.99 - dist_center) / max(3.0, outer_r * 0.025), 0.0, 1.0)
        rgba[:, :, 3] = np.clip(rgba[:, :, 3] * radial_mask, 0, 255)
    return Image.fromarray(rgba.astype(np.uint8), mode="RGBA")


def draw_emblem_on(
    base_img: Image.Image,
    cx: float,
    cy: float,
    outer_r: float,
    with_badge_bg: bool = False,
    mono_color: tuple[int, ...] | None = None,
) -> Image.Image:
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
    with_badge_bg : bool
        Draw the emblem inside a rounded navy tile when true.
    mono_color : tuple[int, ...] | None
        Optional RGB color for the monochrome emblem.

    Returns
    -------
    Image.Image
        New image with the radar emblem composited over the base image.
    """
    w, h = base_img.size
    img = base_img.copy()

    if mono_color is not None:
        r3, r2 = outer_r, outer_r * 0.67

        def _mono(d: ImageDraw.ImageDraw) -> None:
            """Draw the monochrome emblem.

            Parameters
            ----------
            d : ImageDraw.ImageDraw
                Pillow drawing context receiving the overlay elements.
            """
            col = (mono_color[0], mono_color[1], mono_color[2], 255)
            w_s = max(2, int(outer_r * 0.068))
            draw_dashed_circle(d, cx, cy, r3, col, w_s, 14, 10)
            d.ellipse([cx - r2, cy - r2, cx + r2, cy + r2], outline=col, width=w_s)
            bx, by = polar_to_cartesian(cx, cy, r3, 68.0)
            d.line([(cx, cy), (bx, by)], fill=col, width=max(2, int(outer_r * 0.072)))
            pts = [
                (cx, cy - outer_r * 0.48),
                (cx + outer_r * 0.17, cy - outer_r * 0.22),
                (cx, cy - outer_r * 0.28),
                (cx - outer_r * 0.17, cy - outer_r * 0.22),
            ]
            d.polygon(pts, fill=col)
            dr = outer_r * 0.16
            d.ellipse([cx - dr, cy - dr, cx + dr, cy + dr], fill=col)

        return composite_layer(img, _mono)

    if with_badge_bg:
        pad = outer_r * 1.26
        rad = int(pad * 0.44)

        def _tile(d: ImageDraw.ImageDraw) -> None:
            """Draw the emblem inside its rounded background tile.

            Parameters
            ----------
            d : ImageDraw.ImageDraw
                Pillow drawing context receiving the overlay elements.
            """
            d.rounded_rectangle(
                [cx - pad, cy - pad, cx + pad, cy + pad], radius=rad, fill=(13, 25, 44, 255)
            )

        img = composite_layer(img, _tile)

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


# ---------------------------------------------------------------------------
# 1. Logo Lockups (PNG + SVG)
# ---------------------------------------------------------------------------
def build_lockup_svg(layout: str, theme: str) -> str:
    """Build an SVG logo lockup for the selected layout and theme.

    Parameters
    ----------
    layout : str
        Lockup arrangement, such as horizontal or stacked.
    theme : str
        Lockup color theme, such as dark or light.

    Returns
    -------
    str
        SVG document string for the selected lockup.
    """
    is_mono = theme.startswith("mono-")
    text_color = "#F8FAFC" if theme in ("dark", "mono-white") else "#0F172A"
    sub_color = "#38BDF8" if theme == "dark" else ("#0369A1" if theme == "light" else text_color)

    if layout == "horizontal":
        W, H = 960, 260
        icx, icy, ir = 130, 130, 88
        tx, ty, sub_y = 262, 146, 188
        anchor = "start"
    else:
        W, H = 560, 560
        icx, icy, ir = 280, 195, 132
        tx, ty, sub_y = 280, 422, 468
        anchor = "middle"

    scale = ir / 189.44
    if is_mono:
        c = "#FFFFFF" if theme == "mono-white" else "#0F172A"
        icon_xml = "\n".join(
            [
                f'  <g transform="translate({icx},{icy}) scale({scale:.4f}) translate(-256,-256)">',
                f'    <circle cx="256" cy="256" r="189.44" fill="none" stroke="{c}" stroke-width="13" stroke-dasharray="36 24" stroke-linecap="round"/>',
                f'    <circle cx="256" cy="256" r="126.92" fill="none" stroke="{c}" stroke-width="13"/>',
                f'    <line x1="256" y1="256" x2="431.65" y2="185.03" stroke="{c}" stroke-width="14" stroke-linecap="round"/>',
                f'    <polygon points="256,165 288,216 256,204 224,216" fill="{c}"/>',
                f'    <circle cx="256" cy="256" r="30" fill="{c}"/>',
                "  </g>",
            ]
        )
    else:
        icon_xml = "\n".join(
            [
                f'  <g transform="translate({icx},{icy}) scale({scale:.4f}) translate(-256,-256)">',
                '    <rect x="14" y="14" width="484" height="484" rx="108" fill="url(#lBg)"/>',
                '    <g clip-path="url(#lClip)">',
                '      <path d="M 80,318 C 66,258 104,198 164,196 C 216,194 278,236 318,292 C 344,328 326,386 276,396 C 228,406 184,386 154,360 C 138,346 126,356 108,354 C 90,352 84,334 80,318 Z" fill="#4ADE80" fill-opacity="0.82"/>',
                '      <path d="M 92,312 C 80,262 114,212 166,210 C 212,208 266,246 298,294 C 318,324 302,370 262,378 C 222,386 184,366 156,344 Z" fill="#16A34A" fill-opacity="0.92"/>',
                '      <path d="M 102,306 C 94,268 124,226 168,224 C 208,222 252,256 276,296 C 290,320 278,352 246,358 Z" fill="#FACC15"/>',
                '      <path d="M 110,302 C 104,272 132,238 170,236 C 204,234 240,264 260,296 C 270,314 260,338 234,342 Z" fill="#F97316"/>',
                '      <path d="M 118,298 C 114,276 138,248 170,248 C 198,248 228,272 244,296 C 252,310 244,328 222,330 Z" fill="#EF4444"/>',
                '      <path d="M 128,294 C 126,278 144,258 170,258 C 192,258 214,276 226,294 C 232,304 226,316 208,318 Z" fill="#B91C1C"/>',
                "    </g>",
                '    <path d="M 256,256 L 256,66.56 A 189.44,189.44 0 0,1 431.65,185.03 Z" fill="url(#lSweep)"/>',
                '    <circle cx="256" cy="256" r="189.44" fill="none" stroke="#38BDF8" stroke-width="6.5" stroke-opacity="0.55" stroke-dasharray="31.38 22.72" stroke-linecap="round"/>',
                '    <circle cx="256" cy="256" r="126.92" fill="none" stroke="#38BDF8" stroke-width="7.2" stroke-opacity="0.80" stroke-dasharray="27.47 16.83" stroke-linecap="round"/>',
                '    <circle cx="256" cy="256" r="68.20" fill="none" stroke="#38BDF8" stroke-width="7.2" stroke-opacity="0.92"/>',
                '    <line x1="256" y1="256" x2="431.65" y2="185.03" stroke="#7DD3FC" stroke-width="8" stroke-linecap="round"/>',
                '    <circle cx="256" cy="256" r="46" fill="#38BDF8" fill-opacity="0.28"/>',
                '    <polygon points="256,171 284,218 256,207 228,218" fill="#0284C7" stroke="#FFFFFF" stroke-width="7" stroke-linejoin="round"/>',
                '    <circle cx="256" cy="256" r="25.5" fill="#0284C7" stroke="#FFFFFF" stroke-width="8.5"/>',
                "  </g>",
            ]
        )

    fs_main = 116 if layout == "horizontal" else 88
    fs_sub = 26 if layout == "horizontal" else 24
    sub_x = tx + (4 if layout == "horizontal" else 0)
    svg = (
        "\n".join(
            [
                '<?xml version="1.0" encoding="UTF-8"?>',
                f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} {H}" width="{W}" height="{H}">',
                "  <defs>",
                '    <radialGradient id="lBg" cx="50%" cy="50%" r="70%"><stop offset="0%" stop-color="#162A4A"/><stop offset="100%" stop-color="#090F1A"/></radialGradient>',
                '    <linearGradient id="lSweep" gradientUnits="userSpaceOnUse" x1="380" y1="200" x2="256" y2="95"><stop offset="0%" stop-color="#38BDF8" stop-opacity="0.56"/><stop offset="55%" stop-color="#38BDF8" stop-opacity="0.20"/><stop offset="100%" stop-color="#38BDF8" stop-opacity="0.00"/></linearGradient>',
                '    <clipPath id="lClip"><circle cx="256" cy="256" r="189.44"/></clipPath>',
                "  </defs>",
                icon_xml,
                f'  <text x="{tx}" y="{ty}" text-anchor="{anchor}" fill="{text_color}" font-family="Inter, Roboto, \'Google Sans\', \'Segoe UI\', Arial, sans-serif" font-size="{fs_main}" font-weight="700" letter-spacing="-2">GeoSweep</text>',
                f'  <text x="{sub_x}" y="{sub_y}" text-anchor="{anchor}" fill="{sub_color}" font-family="Inter, Roboto, \'Google Sans\', \'Segoe UI\', Arial, sans-serif" font-size="{fs_sub}" font-weight="600" letter-spacing="1.2">REAL-TIME EARTH OBSERVATION</text>',
                "</svg>",
            ]
        )
        + "\n"
    )
    ET.fromstring(svg)  # noqa: S314 -- validates only this internally generated SVG string.
    return svg


def render_lockup_png(out_path: str, layout: str, theme: str) -> None:
    """Render and save a PNG logo lockup for the selected layout and theme.

    Parameters
    ----------
    out_path : str
        Destination path for the generated file.
    layout : str
        Lockup arrangement, such as horizontal or stacked.
    theme : str
        Lockup color theme, such as dark or light.
    """
    if layout == "horizontal":
        W, H = 1920, 520
        icx, icy, ir = 260.0, 260.0, 160.0
    else:
        W, H = 1120, 1120
        icx, icy, ir = 560.0, 390.0, 240.0

    img = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    mono_col = (
        (255, 255, 255)
        if theme == "mono-white"
        else ((15, 23, 42) if theme == "mono-dark" else None)
    )
    img = draw_emblem_on(img, icx, icy, ir, with_badge_bg=(mono_col is None), mono_color=mono_col)

    txt_col = (248, 250, 252, 255) if theme in ("dark", "mono-white") else (15, 23, 42, 255)
    sub_col = (
        (56, 189, 248, 255)
        if theme == "dark"
        else ((3, 105, 161, 255) if theme == "light" else txt_col)
    )

    def _txt(d: ImageDraw.ImageDraw) -> None:
        """Draw the image layer in this callback.

        Parameters
        ----------
        d : ImageDraw.ImageDraw
            Pillow drawing context receiving the overlay elements.
        """
        if layout == "horizontal":
            f1 = load_font(224, bold=True)
            f2 = load_font(48, bold=True)
            d.text((520, 108), "GeoSweep", font=f1, fill=txt_col)
            d.text((528, 362), "REAL-TIME EARTH OBSERVATION", font=f2, fill=sub_col)
        else:
            f1 = load_font(172, bold=True)
            f2 = load_font(42, bold=True)
            bb1 = d.textbbox((0, 0), "GeoSweep", font=f1)
            d.text(((W - (bb1[2] - bb1[0])) // 2, 710), "GeoSweep", font=f1, fill=txt_col)
            sub = "REAL-TIME EARTH OBSERVATION"
            bb2 = d.textbbox((0, 0), sub, font=f2)
            d.text(((W - (bb2[2] - bb2[0])) // 2, 922), sub, font=f2, fill=sub_col)

    img = composite_layer(img, _txt)
    img.resize((W // 2, H // 2), Image.Resampling.LANCZOS).save(out_path, format="PNG")


# ---------------------------------------------------------------------------
# 2. Text-Free Google Play LiveOps Art (1920x1080 & 1080x1080 — ZERO text/logos)
# ---------------------------------------------------------------------------
def render_liveops_art(out_path: str, w: int, h: int) -> None:
    """Render and save text-free promotional radar artwork.

    Parameters
    ----------
    out_path : str
        Destination path for the generated file.
    w : int
        Width in pixels or normalized diagram units.
    h : int
        Height in pixels or normalized diagram units.
    """
    img = make_radial_bg(
        w, h, cx_ratio=0.45, cy_ratio=0.52, c_inner=(22, 48, 82), c_outer=(8, 14, 24)
    )
    img = draw_grid(img, step=72, alpha=20)

    cx, cy = w * 0.56, h * 0.52
    max_r = min(w, h) * 0.44
    storm1 = build_stepped_supercell_layer(
        w, h, cx, cy, max_r, cx - max_r * 0.52, cy + max_r * 0.14, scale=1.45, clip_to_circle=False
    )
    storm2 = build_stepped_supercell_layer(
        w, h, cx, cy, max_r, cx + max_r * 0.36, cy - max_r * 0.30, scale=0.88, clip_to_circle=False
    )
    img = Image.alpha_composite(img, storm1)
    img = Image.alpha_composite(img, storm2)

    sweep_deg = 52.0
    trail_deg = 85.0
    steps = 64

    def _sweep(d: ImageDraw.ImageDraw) -> None:
        """Draw the image layer in this callback.

        Parameters
        ----------
        d : ImageDraw.ImageDraw
            Pillow drawing context receiving the overlay elements.
        """
        bbox = [cx - max_r * 1.15, cy - max_r * 1.15, cx + max_r * 1.15, cy + max_r * 1.15]
        for i in range(steps):
            frac = i / float(steps)
            a_lead = (sweep_deg - 90.0) - frac * trail_deg
            a_tail = (sweep_deg - 90.0) - (frac + 1.0 / steps) * trail_deg - 0.6
            alpha = int(115 * ((1.0 - frac) ** 1.7))
            d.pieslice(bbox, start=a_tail, end=a_lead, fill=(56, 189, 248, alpha))

    img = composite_layer(img, _sweep)

    def _rings(d: ImageDraw.ImageDraw) -> None:
        """Draw the concentric range rings and leading beam.

        Parameters
        ----------
        d : ImageDraw.ImageDraw
            Pillow drawing context receiving the overlay elements.
        """
        for frac, op, dash in [(1.10, 90, True), (0.76, 145, True), (0.42, 190, False)]:
            r = max_r * frac
            if dash:
                draw_dashed_circle(d, cx, cy, r, (56, 189, 248, op), 4, 10, 7)
            else:
                d.ellipse([cx - r, cy - r, cx + r, cy + r], outline=(56, 189, 248, op), width=4)
        bx, by = polar_to_cartesian(cx, cy, max_r * 1.10, sweep_deg)
        d.line([(cx, cy), (bx, by)], fill=(125, 211, 252, 220), width=5)
        d.ellipse([cx - 26, cy - 26, cx + 26, cy + 26], fill=(56, 189, 248, 65))
        d.ellipse(
            [cx - 12, cy - 12, cx + 12, cy + 12],
            fill=(2, 132, 199, 255),
            outline=(255, 255, 255, 255),
            width=4,
        )

    img = composite_layer(img, _rings)
    img.convert("RGB").save(out_path, format="PNG", optimize=True)


# ---------------------------------------------------------------------------
# 3. Product Hunt Gallery Cards (1270x760), YouTube (1280x720) & Social Cards
# ---------------------------------------------------------------------------
def draw_timeline_pill(
    img: Image.Image, x0: int, y0: int, x1: int, y1: int, header: str
) -> Image.Image:
    """Draw a heading, LIVE status, and playback timeline.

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
        Image with the playback timeline pill composited over the input.
    """
    h_box = y1 - y0
    f_pill = load_font(int(h_box * 0.21), bold=True)
    f_axis = load_font(int(h_box * 0.18), bold=True)
    tx0, tx1 = x0 + 34, x1 - 34
    ty = y0 + int(h_box * 0.64)
    dot_x = tx0 + int((tx1 - tx0) * 0.78)

    def _ui(d: ImageDraw.ImageDraw) -> None:
        """Draw the timeline pill and playback controls.

        Parameters
        ----------
        d : ImageDraw.ImageDraw
            Pillow drawing context receiving the overlay elements.
        """
        d.rounded_rectangle(
            [x0, y0, x1, y1], radius=22, fill=(15, 23, 42, 236), outline=(51, 65, 85, 255), width=3
        )
        d.text((x0 + 32, y0 + int(h_box * 0.14)), header, font=f_pill, fill=(226, 232, 240, 255))
        live_bb = d.textbbox((0, 0), "LIVE", font=f_axis)
        live_tw = live_bb[2] - live_bb[0]
        live_th = live_bb[3] - live_bb[1]
        pw = live_tw + 54
        py0 = y0 + int(h_box * 0.11)
        py1 = y0 + int(h_box * 0.39)
        pyc = (py0 + py1) // 2
        px0 = x1 - pw - 26
        px1 = x1 - 26
        d.rounded_rectangle(
            [px0, py0, px1, py1],
            radius=16,
            fill=(16, 185, 129, 46),
            outline=(16, 185, 129, 175),
            width=2,
        )
        r_dot = max(6, int(h_box * 0.042))
        d.ellipse(
            [px0 + 16, pyc - r_dot, px0 + 16 + 2 * r_dot, pyc + r_dot], fill=(52, 211, 153, 255)
        )
        d.text(
            (px0 + 26 + 2 * r_dot, pyc - live_th // 2 - 4),
            "LIVE",
            font=f_axis,
            fill=(52, 211, 153, 255),
        )
        d.line([(tx0, ty), (tx1, ty)], fill=(51, 65, 85, 255), width=8)
        d.line([(tx0, ty), (dot_x, ty)], fill=(56, 189, 248, 255), width=8)
        d.text((tx0, ty + 14), "-6h", font=f_axis, fill=(148, 163, 184, 255))
        now_bb = d.textbbox((0, 0), "Now", font=f_axis)
        now_tw = now_bb[2] - now_bb[0]
        d.text((tx1 - now_tw, ty + 14), "Now", font=f_axis, fill=(148, 163, 184, 255))

    img = composite_layer(img, _ui)
    img = composite_layer(
        img,
        lambda d: d.ellipse([dot_x - 20, ty - 20, dot_x + 20, ty + 20], fill=(56, 189, 248, 75)),
    )
    return composite_layer(
        img,
        lambda d: d.ellipse(
            [dot_x - 11, ty - 11, dot_x + 11, ty + 11],
            fill=(56, 189, 248, 255),
            outline=(255, 255, 255, 255),
            width=3,
        ),
    )


def render_ph_gallery_hero(out_path: str) -> None:
    """Render and save the Product Hunt hero graphic.

    Parameters
    ----------
    out_path : str
        Destination path for the generated file.
    """
    W, H = 2540, 1520
    img = draw_grid(make_radial_bg(W, H, 0.24, 0.50), step=128)
    img = draw_emblem_on(img, W * 0.22, H * 0.50, 390.0)
    tx, rx = int(W * 0.41), int(W * 0.92)
    max_w = rx - tx
    probe = ImageDraw.Draw(Image.new("RGBA", (10, 10)))
    f_ey = load_font(34, bold=True)
    f_t = fit_font(probe, "GeoSweep", max_w, 210, bold=True)
    f_s = fit_font(probe, "Real-Time Radar, Clouds, & OGC Telemetry", max_w, 64, bold=False)
    f_b = fit_font(
        probe,
        "Phone  •  Resizable Widget  •  Android Auto  •  Zero Ads",
        max_w,
        42,
        bold=True,
    )

    def _txt(d: ImageDraw.ImageDraw) -> None:
        """Draw the image layer in this callback.

        Parameters
        ----------
        d : ImageDraw.ImageDraw
            Pillow drawing context receiving the overlay elements.
        """
        ey_txt = "OPEN-STANDARDS EARTH OBS"
        ey_bb = d.textbbox((0, 0), ey_txt, font=f_ey)
        ey_w = (ey_bb[2] - ey_bb[0]) + 56
        d.rounded_rectangle(
            [tx, 270, tx + ey_w, 336],
            radius=33,
            fill=(16, 185, 129, 34),
            outline=(16, 185, 129, 150),
            width=2,
        )
        d.text((tx + 28, 283), ey_txt, font=f_ey, fill=(52, 211, 153, 255))
        d.text((tx, 376), "GeoSweep", font=f_t, fill=(248, 250, 252, 255))
        d.text(
            (tx + 4, 626),
            "Real-Time Radar, Clouds, & OGC Telemetry",
            font=f_s,
            fill=(56, 189, 248, 255),
        )
        d.text(
            (tx + 4, 1090),
            "Phone  •  Resizable Widget  •  Android Auto  •  Zero Ads",
            font=f_b,
            fill=(148, 163, 184, 255),
        )

    img = composite_layer(img, _txt)
    img = draw_timeline_pill(img, tx + 4, 758, rx, 988, "RADAR  •  CLOUDS  •  OGC EDR")
    img.resize((1270, 760), Image.Resampling.LANCZOS).convert("RGB").save(out_path, format="PNG")


def render_ph_gallery_cards(
    out_path: str, title: str, subtitle: str, cards: list[tuple[str, str, str]]
) -> None:
    """Render and save the three-card Product Hunt feature graphic.

    Parameters
    ----------
    out_path : str
        Destination path for the generated file.
    title : str
        Primary label text.
    subtitle : str
        Optional secondary label text.
    cards : list[tuple[str, str, str]]
        Three title, body, and tag strings for each card.
    """
    W, H = 2540, 1520
    img = draw_grid(make_radial_bg(W, H, 0.50, 0.20), step=128)
    img = draw_emblem_on(img, 175.0, 175.0, 76.0, with_badge_bg=True)
    probe = ImageDraw.Draw(Image.new("RGBA", (10, 10)))
    f_t = fit_font(probe, title, 2100, 104, bold=True)
    f_s = fit_font(probe, subtitle, 2100, 48, bold=False)
    f_ct = load_font(50, bold=True)
    f_cb = load_font(34, bold=False)
    f_tg = load_font(28, bold=True)

    def _ui(d: ImageDraw.ImageDraw) -> None:
        """Draw the timeline pill and playback controls.

        Parameters
        ----------
        d : ImageDraw.ImageDraw
            Pillow drawing context receiving the overlay elements.
        """
        d.text((310, 104), title, font=f_t, fill=(248, 250, 252, 255))
        d.text((312, 226), subtitle, font=f_s, fill=(56, 189, 248, 255))
        cw = 720
        gap = 60
        start_x = (W - (3 * cw + 2 * gap)) // 2
        y0, y1 = 410, 1340
        for idx, (ctitle, cbody, ctag) in enumerate(cards):
            x0 = start_x + idx * (cw + gap)
            x1 = x0 + cw
            d.rounded_rectangle(
                [x0, y0, x1, y1],
                radius=32,
                fill=(15, 23, 42, 238),
                outline=(51, 65, 85, 255),
                width=3,
            )
            d.rounded_rectangle(
                [x0 + 44, y0 + 48, x0 + 180, y0 + 62], radius=7, fill=(56, 189, 248, 255)
            )
            d.text((x0 + 44, y0 + 96), ctitle, font=f_ct, fill=(248, 250, 252, 255))
            words = cbody.split()
            lines, cur = [], ""
            for w_tok in words:
                test = (cur + " " + w_tok).strip()
                if d.textbbox((0, 0), test, font=f_cb)[2] <= cw - 88:
                    cur = test
                else:
                    lines.append(cur)
                    cur = w_tok
            if cur:
                lines.append(cur)
            ly = y0 + 196
            for ln in lines:
                d.text((x0 + 44, ly), ln, font=f_cb, fill=(148, 163, 184, 255))
                ly += 52
            d.rounded_rectangle(
                [x0 + 44, y1 - 110, x1 - 44, y1 - 46],
                radius=16,
                fill=(30, 41, 59, 255),
                outline=(51, 65, 85, 255),
                width=2,
            )
            d.text((x0 + 68, y1 - 94), ctag, font=f_tg, fill=(125, 211, 252, 255))

    img = composite_layer(img, _ui)
    img.resize((1270, 760), Image.Resampling.LANCZOS).convert("RGB").save(out_path, format="PNG")


def render_youtube_thumb(out_path: str) -> None:
    """Render and save the YouTube promotional thumbnail.

    Parameters
    ----------
    out_path : str
        Destination path for the generated file.
    """
    W, H = 2560, 1440
    img = draw_grid(make_radial_bg(W, H, 0.25, 0.50), step=128)
    img = draw_emblem_on(img, W * 0.23, H * 0.50, 405.0)
    tx = int(W * 0.43)
    f_t = load_font(196, bold=True)
    f_l1 = load_font(92, bold=True)
    f_l2 = load_font(64, bold=True)

    def _txt(d: ImageDraw.ImageDraw) -> None:
        """Draw the image layer in this callback.

        Parameters
        ----------
        d : ImageDraw.ImageDraw
            Pillow drawing context receiving the overlay elements.
        """
        d.text((tx, 250), "GeoSweep", font=f_t, fill=(248, 250, 252, 255))
        d.text((tx + 6, 495), "LIVE RADAR", font=f_l1, fill=(56, 189, 248, 255))
        d.text((tx + 6, 610), "ON ANDROID AUTO", font=f_l1, fill=(248, 250, 252, 255))
        yt_txt = "OGC API  •  6h LOOP"
        yt_bb = d.textbbox((0, 0), yt_txt, font=f_l2)
        yt_w = (yt_bb[2] - yt_bb[0]) + 80
        d.rounded_rectangle(
            [tx + 6, 760, tx + 6 + yt_w, 868],
            radius=22,
            fill=(16, 185, 129, 44),
            outline=(16, 185, 129, 190),
            width=4,
        )
        d.text((tx + 46, 780), yt_txt, font=f_l2, fill=(52, 211, 153, 255))

    img = composite_layer(img, _txt)
    img.resize((1280, 720), Image.Resampling.LANCZOS).convert("RGB").save(out_path, format="PNG")


def render_social_card(out_path: str, w: int, h: int) -> None:
    """Render and save a social media card at the requested dimensions.

    Parameters
    ----------
    out_path : str
        Destination path for the generated file.
    w : int
        Width in pixels or normalized diagram units.
    h : int
        Height in pixels or normalized diagram units.
    """
    W, H = w * 2, h * 2
    img = draw_grid(make_radial_bg(W, H, 0.50, 0.34), step=128)
    emblem_r = W * 0.255
    img = draw_emblem_on(img, W * 0.50, H * 0.33, emblem_r)
    probe = ImageDraw.Draw(Image.new("RGBA", (10, 10)))
    f_t = fit_font(probe, "GeoSweep", int(W * 0.84), 210, bold=True)
    sub = "Real-Time Radar, Clouds, & OGC Telemetry"
    f_s = fit_font(probe, sub, int(W * 0.86), 66, bold=False)
    foot = "Phone  •  Widget  •  Android Auto  •  geosweep.app"
    f_f = fit_font(probe, foot, int(W * 0.86), 46, bold=True)

    ty = int(H * 0.57)
    sy = int(H * 0.68)
    cy0 = int(H * 0.75)
    cy1 = int(H * 0.86)

    def _txt(d: ImageDraw.ImageDraw) -> None:
        """Draw the image layer in this callback.

        Parameters
        ----------
        d : ImageDraw.ImageDraw
            Pillow drawing context receiving the overlay elements.
        """
        bb1 = d.textbbox((0, 0), "GeoSweep", font=f_t)
        d.text(((W - (bb1[2] - bb1[0])) // 2, ty), "GeoSweep", font=f_t, fill=(248, 250, 252, 255))
        bb2 = d.textbbox((0, 0), sub, font=f_s)
        d.text(((W - (bb2[2] - bb2[0])) // 2, sy), sub, font=f_s, fill=(56, 189, 248, 255))
        bb3 = d.textbbox((0, 0), foot, font=f_f)
        d.text(
            ((W - (bb3[2] - bb3[0])) // 2, int(H * 0.90)), foot, font=f_f, fill=(148, 163, 184, 255)
        )

    img = composite_layer(img, _txt)
    img = draw_timeline_pill(
        img, int(W * 0.12), cy0, int(W * 0.88), cy1, "RADAR  •  CLOUDS  •  OGC EDR"
    )
    img.resize((w, h), Image.Resampling.LANCZOS).convert("RGB").save(out_path, format="PNG")


# ---------------------------------------------------------------------------
# 4. Branded QR Codes (Dark PNG, Light PNG, & Pure Vector SVG)
# ---------------------------------------------------------------------------
def render_qr_assets(out_dir: str, url: str = "https://geosweep.app") -> str:
    """Encode the URL and save vector, dark, and light QR assets.

    Parameters
    ----------
    out_dir : str
        Directory where generated files are written.
    url : str
        URL encoded into the QR assets.

    Returns
    -------
    str
        Path to the generated vector SVG QR asset.
    """
    mat = encode_qr_v3_h(url)
    N = len(mat)

    qz = 4
    mod = 16
    svg_size = (N + 2 * qz) * mod
    rects = [
        '<?xml version="1.0" encoding="UTF-8"?>',
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {svg_size} {svg_size}" width="{svg_size}" height="{svg_size}">',
        f'  <rect width="{svg_size}" height="{svg_size}" fill="#FFFFFF"/>',
        '  <g fill="#090F1A">',
    ]
    for r in range(N):
        for c in range(N):
            if mat[r][c]:
                rects.append(
                    f'    <rect x="{(c + qz) * mod}" y="{(r + qz) * mod}" width="{mod}" height="{mod}"/>'
                )
    rects.extend(["  </g>", "</svg>"])
    svg_str = "\n".join(rects) + "\n"
    ET.fromstring(svg_str)  # noqa: S314 -- validate only this internally generated SVG string.
    p_svg = os.path.join(out_dir, "geosweep-qr-code.svg")
    with open(p_svg, "w", encoding="utf-8") as f:
        f.write(svg_str)

    for theme in ("dark", "light"):
        S = 1024
        if theme == "dark":
            card = make_radial_bg(S, S, 0.5, 0.25)
            txt_c = (248, 250, 252, 255)
            sub_c = (56, 189, 248, 255)
        else:
            card = Image.new("RGBA", (S, S), (248, 250, 252, 255))
            txt_c = (15, 23, 42, 255)
            sub_c = (3, 105, 161, 255)

        card = draw_emblem_on(card, 276.0, 118.0, 48.0, with_badge_bg=True)
        f_h = load_font(76, bold=True)
        f_u = load_font(38, bold=True)

        def _hdr(d: ImageDraw.ImageDraw) -> None:  # Callback runs immediately in this loop.
            """Draw the brand name and URL header.

            Parameters
            ----------
            d : ImageDraw.ImageDraw
                Pillow drawing context receiving the overlay elements.
            """
            d.text((356, 70), "GeoSweep", font=f_h, fill=txt_c)  # noqa: B023
            bb = d.textbbox((0, 0), url, font=f_u)  # noqa: B023
            d.text(((S - (bb[2] - bb[0])) // 2, 922), url, font=f_u, fill=sub_c)  # noqa: B023

        card = composite_layer(card, _hdr)

        plate_x0, plate_y0, plate_size = 179, 214, 666

        def _qr(d: ImageDraw.ImageDraw) -> None:  # Callback runs immediately in this loop.
            """Draw the QR plate and dark modules.

            Parameters
            ----------
            d : ImageDraw.ImageDraw
                Pillow drawing context receiving the overlay elements.
            """
            d.rounded_rectangle(
                [plate_x0, plate_y0, plate_x0 + plate_size, plate_y0 + plate_size],  # noqa: B023
                radius=28,
                fill=(255, 255, 255, 255),
                outline=(51, 65, 85, 180) if theme == "dark" else (203, 213, 225, 255),  # noqa: B023
                width=3,
            )
            cell = 18
            qr_px = N * cell
            ox = plate_x0 + (plate_size - qr_px) // 2  # noqa: B023
            oy = plate_y0 + (plate_size - qr_px) // 2  # noqa: B023
            for r in range(N):
                for c in range(N):
                    if mat[r][c]:
                        x0 = ox + c * cell
                        y0 = oy + r * cell
                        d.rectangle([x0, y0, x0 + cell - 1, y0 + cell - 1], fill=(9, 15, 26, 255))

        card = composite_layer(card, _qr)
        out_p = os.path.join(out_dir, f"geosweep-qr-code-{theme}-1024x1024.png")
        card.convert("RGB").save(out_p, format="PNG")
    return p_svg


# ---------------------------------------------------------------------------
# 5. Visual Brand Clear-Space & Do/Don't Reference Sheet (1600x900)
# ---------------------------------------------------------------------------
def render_clearspace_guide(out_path: str) -> None:
    """Render and save the brand clear-space and palette reference sheet.

    Parameters
    ----------
    out_path : str
        Destination path for the generated file.
    """
    W, H = 1600, 900
    img = make_radial_bg(W, H, 0.5, 0.2)
    f_hdr = load_font(38, bold=True)
    f_sub = load_font(22, bold=False)
    f_sec = load_font(26, bold=True)
    f_lbl = load_font(20, bold=False)
    f_sw = load_font(18, bold=True)

    def _hdr(d: ImageDraw.ImageDraw) -> None:  # Callback runs immediately in this loop.
        """Draw the brand name and URL header.

        Parameters
        ----------
        d : ImageDraw.ImageDraw
            Pillow drawing context receiving the overlay elements.
        """
        d.text(
            (56, 38),
            "GeoSweep — Brand Clear-Space, Swatches, & Usage Reference",
            font=f_hdr,
            fill=(248, 250, 252, 255),
        )
        d.text(
            (56, 90),
            "Minimum clear space = 0.25x emblem diameter on all sides  •  Minimum digital icon = 24dp  •  Never stretch, recolor, or crop rings",
            font=f_sub,
            fill=(148, 163, 184, 255),
        )

    img = composite_layer(img, _hdr)

    img = draw_emblem_on(img, 360.0, 390.0, 145.0, with_badge_bg=True)

    def _cs(d: ImageDraw.ImageDraw) -> None:
        """Draw the clear-space boundaries and labels.

        Parameters
        ----------
        d : ImageDraw.ImageDraw
            Pillow drawing context receiving the overlay elements.
        """
        bx0, by0, bx1, by1 = 177, 207, 543, 573
        cx0, cy0, cx1, cy1 = 112, 142, 608, 638
        d.rectangle([cx0, cy0, cx1, cy1], outline=(56, 189, 248, 200), width=2)
        d.rectangle([bx0, by0, bx1, by1], outline=(148, 163, 184, 160), width=1)
        d.text(
            (cx0 + 8, cy0 + 8),
            "Clear Space: 0.25x (Keep Free of Text/UI)",
            font=f_sw,
            fill=(56, 189, 248, 255),
        )
        d.text((112, 656), "Primary Mark + Safe Clear Zone", font=f_sec, fill=(248, 250, 252, 255))
        d.text(
            (112, 694),
            "Dark BG: Full-color emblem or Mono White",
            font=f_lbl,
            fill=(148, 163, 184, 255),
        )
        d.text(
            (112, 724),
            "Light BG: Rounded Navy Tile or Mono Dark (#0F172A)",
            font=f_lbl,
            fill=(148, 163, 184, 255),
        )

    img = composite_layer(img, _cs)

    swatches = [
        ("SweepNavy950", "#090F1A", "C85 M70 Y50 K75", (9, 15, 26)),
        ("SweepSlate900", "#0F172A", "C88 M74 Y46 K65", (15, 23, 42)),
        ("SweepCyan400", "#38BDF8", "C68 M10 Y0 K0", (56, 189, 248)),
        ("SweepBlue600", "#0284C7", "C88 M35 Y0 K0", (2, 132, 199)),
        ("Radar Green", "#16A34A", "C82 M10 Y90 K2", (22, 163, 74)),
        ("Radar Yellow", "#FACC15", "C2 M16 Y95 K0", (250, 204, 21)),
        ("Radar Orange", "#F97316", "C0 M66 Y95 K0", (249, 115, 22)),
        ("Supercell Red", "#EF4444", "C0 M84 Y76 K0", (239, 68, 68)),
    ]

    def _sw(d: ImageDraw.ImageDraw) -> None:
        """Draw the calibrated color swatches and usage notes.

        Parameters
        ----------
        d : ImageDraw.ImageDraw
            Pillow drawing context receiving the overlay elements.
        """
        d.text(
            (700, 152),
            "Calibrated Screen (HEX) & Print (CMYK) Swatches",
            font=f_sec,
            fill=(248, 250, 252, 255),
        )
        for idx, (name, hx, cmyk, rgb) in enumerate(swatches):
            col = idx % 2
            row = idx // 2
            sx = 700 + col * 430
            sy = 206 + row * 124
            d.rounded_rectangle(
                [sx, sy, sx + 404, sy + 104],
                radius=14,
                fill=(15, 23, 42, 230),
                outline=(51, 65, 85, 255),
                width=2,
            )
            d.rounded_rectangle(
                [sx + 14, sy + 14, sx + 90, sy + 90],
                radius=10,
                fill=(rgb[0], rgb[1], rgb[2], 255),
                outline=(255, 255, 255, 90),
                width=1,
            )
            d.text((sx + 108, sy + 16), name, font=f_sw, fill=(248, 250, 252, 255))
            d.text((sx + 108, sy + 44), f"HEX {hx}", font=f_lbl, fill=(56, 189, 248, 255))
            d.text((sx + 108, sy + 70), cmyk, font=f_lbl, fill=(148, 163, 184, 255))

        d.rounded_rectangle(
            [700, 718, 1534, 838],
            radius=14,
            fill=(15, 23, 42, 230),
            outline=(51, 65, 85, 255),
            width=2,
        )
        do_txt = "DO:  Use Supercell v2 emblem, tabular numerals (tnum), and >= 4.5:1 HUD contrast."
        dont_txt = (
            "DON'T:  Stretch ratio, add drop shadows to mono icons, or put text on LiveOps art."
        )
        f_do = fit_font(d, do_txt, 786, 20, bold=False, min_size=14)
        f_dont = fit_font(d, dont_txt, 786, 20, bold=False, min_size=14)
        d.text((724, 736), do_txt, font=f_do, fill=(52, 211, 153, 255))
        d.text((724, 780), dont_txt, font=f_dont, fill=(248, 113, 113, 255))

    img = composite_layer(img, _sw)
    img.convert("RGB").save(out_path, format="PNG")


def main() -> None:
    """Parse CLI options and write marketing graphics and QR assets."""
    parser = argparse.ArgumentParser(description="Generate GeoSweep Marketing Expansion Graphics.")
    parser.add_argument("--out", default="./graphics", help="Output directory")
    args = parser.parse_args()
    os.makedirs(args.out, exist_ok=True)

    lockups = [
        ("horizontal", "dark"),
        ("horizontal", "light"),
        ("horizontal", "mono-white"),
        ("horizontal", "mono-dark"),
        ("stacked", "dark"),
        ("stacked", "light"),
    ]
    for layout, theme in lockups:
        stem = f"geosweep-lockup-{layout}-{theme}"
        render_lockup_png(os.path.join(args.out, f"{stem}.png"), layout, theme)
        svg_txt = build_lockup_svg(layout, theme)
        with open(os.path.join(args.out, f"{stem}.svg"), "w", encoding="utf-8") as f:
            f.write(svg_txt)

    render_liveops_art(os.path.join(args.out, "play-liveops-1920x1080.png"), 1920, 1080)
    render_liveops_art(os.path.join(args.out, "play-liveops-1080x1080.png"), 1080, 1080)

    sq = draw_emblem_on(make_radial_bg(480, 480), 240, 240, 480 * 0.39)
    sq.resize((240, 240), Image.Resampling.LANCZOS).convert("RGB").save(
        os.path.join(args.out, "producthunt-thumbnail-240x240.png"), format="PNG"
    )
    render_ph_gallery_hero(os.path.join(args.out, "producthunt-gallery-01-hero-1270x760.png"))
    render_ph_gallery_cards(
        os.path.join(args.out, "producthunt-gallery-02-surfaces-1270x760.png"),
        "One Geospatial Engine. Three Surfaces.",
        "Synchronized radar, cloud layers, and 1 / 2.5 / 5 mi range rings everywhere you travel.",
        [
            (
                "Android Phone",
                "Full MapLibre Native + Jetpack Compose HUD with flicker-free 6-hour playback, STALE lag alerts, and offline basemaps.",
                "API 26–36 • Material 3",
            ),
            (
                "Android Auto",
                "Passive WEATHER viewer (MapWithContentTemplate) that coexists alongside Google Maps and Waze without cancelling active routes.",
                "Coolwalk • Auto Day/Night",
            ),
            (
                "Glance Widget",
                "Full-bleed home-screen radar snapshot with interactive LIVE / PAUSED status pill, preview-map setup, and offline fallback.",
                "SizeMode.Responsive • Static",
            ),
        ],
    )
    render_ph_gallery_cards(
        os.path.join(args.out, "producthunt-gallery-03-ogc-standards-1270x760.png"),
        "Built on Open OGC Standards. Zero Ad Trackers.",
        "Point GeoSweep at public NOAA/IEM feeds or your own self-hosted pygeoapi server.",
        [
            (
                "OGC API - Tiles",
                "Native WebMercatorQuad {z}/{y}/{x} streaming with dynamic /collections discovery, adjustable opacity, and z-ordering.",
                "Raster & Vector Tiles",
            ),
            (
                "OGC API - EDR",
                "Tap anywhere or press Identify on the dash to query CRS84 POINT(lon lat) CoverageJSON observations with units.",
                "Temperature • Wind • Rain",
            ),
            (
                "Private & Portable",
                "Optional API keys stay encrypted in Android Keystore. Export and import server presets as portable JSON.",
                "Tailscale Ready • No Ads",
            ),
        ],
    )

    render_youtube_thumb(os.path.join(args.out, "youtube-promo-thumbnail-1280x720.png"))
    render_social_card(os.path.join(args.out, "social-card-square-1080x1080.png"), 1080, 1080)
    render_social_card(os.path.join(args.out, "social-card-portrait-1080x1350.png"), 1080, 1350)
    render_qr_assets(args.out, url="https://geosweep.app")
    render_clearspace_guide(os.path.join(args.out, "geosweep-brand-clearspace-guide.png"))

    for fn in sorted(os.listdir(args.out)):
        fp = os.path.join(args.out, fn)
        print(f"{fn}: {os.path.getsize(fp):,} bytes")


if __name__ == "__main__":
    main()
