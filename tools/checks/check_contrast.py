#!/usr/bin/env python3
"""Compute WCAG 2.x contrast ratios for token pairs and same-rule color/background pairs in site CSS."""

from pathlib import Path
import re
import sys

SITE = Path(__file__).resolve().parent.parent.parent / "site"


def lum(h: str) -> float:
    """Compute relative luminance from a hexadecimal CSS color.

    Parameters
    ----------
    h : str
        Three or six hexadecimal digits with an optional leading hash.

    Returns
    -------
    float
        Weighted linear RGB luminance.

    Raises
    ------
    ValueError
        The color has an unsupported length or invalid hexadecimal digits.
    """
    h = h.lstrip("#")
    if len(h) == 3:
        h = "".join(c * 2 for c in h)
    if len(h) != 6:
        raise ValueError(f"Unsupported CSS color: #{h}")
    rgb = [channel / 255 for channel in bytes.fromhex(h)]

    def f(c: float) -> float:
        return c / 12.92 if c <= 0.03928 else ((c + 0.055) / 1.055) ** 2.4

    r, g, b = map(f, rgb)
    return 0.2126 * r + 0.7152 * g + 0.0722 * b


def ratio(a: str, b: str) -> float:
    """Calculate the contrast ratio of two hexadecimal colors.

    Parameters
    ----------
    a : str
        First CSS color.
    b : str
        Second CSS color.

    Returns
    -------
    float
        Ratio of the lighter adjusted luminance to the darker one.

    Raises
    ------
    ValueError
        Either color cannot be parsed.
    """
    la, lb = lum(a), lum(b)
    if la < lb:
        la, lb = lb, la
    return (la + 0.05) / (lb + 0.05)


def tokens(css: str, scope: str) -> dict[str, str]:
    """Extract hexadecimal custom properties from the first matching CSS block.

    Parameters
    ----------
    css : str
        Stylesheet source.
    scope : str
        Literal selector preceding the desired rule block.

    Returns
    -------
    dict[str, str]
        Custom property names and hash-prefixed color values, or an empty mapping if the
        selector is absent.
    """
    m = re.search(re.escape(scope) + r"\s*\{(.*?)\}", css, re.S)
    return dict(re.findall(r"(--[\w-]+):\s*(#[0-9A-Fa-f]{3,6})\s*;", m.group(1))) if m else {}


def main() -> int:
    """Report theme token and same-rule CSS contrast below 4.5 to one.

    Returns
    -------
    int
        One if any checked pair fails, otherwise zero.
    """
    css = (SITE / "styles.css").read_text(encoding="utf8")
    night = tokens(css, ":root")
    day = {**night, **tokens(css, '[data-theme="day"]')}
    bgs = {
        "night": {
            "canvas": night.get("--bg-canvas", "#090F1A"),
            "card": "#0F172A",
            "elevated": night["--slate-800"],
        },
        "day": {"canvas": "#F8FAFC", "card": "#FFFFFF", "elevated": "#E2E8F0"},
    }
    fails = 0
    for name, toks in (("night", night), ("day", day)):
        for tk in (
            "--text-primary",
            "--text-secondary",
            "--text-muted",
            "--text-body",
            "--link-color",
            "--live-text",
            "--error-red",
            "--accent-sweep",
            "--stale-amber",
        ):
            v = toks.get(tk)
            if not v or not v.startswith("#"):
                v = {
                    "--link-color": toks.get("--cyan-400"),
                    "--accent-sweep": toks.get("--cyan-400"),
                }.get(tk)
            if not v:
                continue
            for bn, bv in bgs[name].items():
                r = ratio(v, bv)
                flag = "" if r >= 4.5 else "  <-- FAIL"
                fails += r < 4.5
                print(f"[{name}] {tk} {v} on {bn} {bv}: {r:.2f}{flag}")
    print("\n== same-rule color/background pairs ==")
    for fn in ("styles.css", "print-media.css"):
        text = (SITE / fn).read_text(encoding="utf8")
        for sel, body in re.findall(
            r"([^{}]+)\{([^{}]*)\}", re.sub(r"/\*.*?\*/", "", text, flags=re.S)
        ):
            fg = re.search(r"(?<![-\w])color:\s*(#[0-9A-Fa-f]{6})", body)
            bg = re.search(r"background(?:-color)?:\s*(?:[^;]*?)?(#[0-9A-Fa-f]{6})\s*[;\s]", body)
            rg = re.search(
                r"background(?:-color)?:\s*rgba\((\d+),\s*(\d+),\s*(\d+),\s*([\d.]+)\)", body
            )
            bg_color = bg.group(1) if bg else None
            if fg and rg and not bg_color:
                day_rule = "data-theme" in sel
                base = (255, 255, 255) if day_rule else (15, 23, 42)
                a = float(rg.group(4))
                mix = tuple(round(a * int(rg.group(i + 1)) + (1 - a) * base[i]) for i in range(3))
                bg_color = "#{:02X}{:02X}{:02X}".format(*mix)
            if fg and bg_color:
                r = ratio(fg.group(1), bg_color)
                flag = "" if r >= 4.5 else "  <-- FAIL"
                fails += r < 4.5
                if flag or "-v" in sys.argv:
                    print(f"{fn}: {sel.strip()[:70]!r} {fg.group(1)} on {bg_color}: {r:.2f}{flag}")
    print(f"\nfailures (<4.5:1): {fails}")
    return 1 if fails else 0


if __name__ == "__main__":
    raise SystemExit(main())
