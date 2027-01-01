#!/usr/bin/env python3
"""Build GeoSweep web-browsable brand assets and deterministic site/press-kit.zip."""

from __future__ import annotations

from pathlib import Path
import shutil
import zipfile

ROOT = Path(__file__).resolve().parent.parent.parent
LIBRARY = ROOT / "library"
SITE = ROOT / "site"
SITE_ASSETS = SITE / "assets"
PRESS_KIT_ZIP = SITE / "press-kit.zip"

FIXED_ZIP_TIME = (2026, 12, 6, 0, 0, 0)

WEB_ASSETS: list[tuple[Path, str]] = [
    (
        LIBRARY / "02-animated-logos" / "geosweep-supercell-v2-animated-256x256.gif",
        "geosweep-supercell-v2-animated-256x256.gif",
    ),
    (
        LIBRARY / "02-animated-logos" / "geosweep-supercell-v2-animated-512x512.webp",
        "geosweep-supercell-v2-animated-512x512.webp",
    ),
    (
        LIBRARY / "01-brand-and-icons" / "geosweep-lockup-horizontal-dark.svg",
        "geosweep-lockup-horizontal-dark.svg",
    ),
    (
        LIBRARY / "01-brand-and-icons" / "geosweep-lockup-horizontal-light.svg",
        "geosweep-lockup-horizontal-light.svg",
    ),
    (
        LIBRARY
        / "06-marketing-and-promo"
        / "graphics"
        / "geosweep-lockup-horizontal-mono-dark.svg",
        "geosweep-lockup-horizontal-mono-dark.svg",
    ),
    (
        LIBRARY
        / "06-marketing-and-promo"
        / "graphics"
        / "geosweep-lockup-horizontal-mono-white.svg",
        "geosweep-lockup-horizontal-mono-white.svg",
    ),
    (
        LIBRARY / "06-marketing-and-promo" / "graphics" / "geosweep-lockup-stacked-dark.svg",
        "geosweep-lockup-stacked-dark.svg",
    ),
    (
        LIBRARY / "06-marketing-and-promo" / "graphics" / "geosweep-lockup-stacked-light.svg",
        "geosweep-lockup-stacked-light.svg",
    ),
    (
        LIBRARY / "06-marketing-and-promo" / "geosweep-qr-code.svg",
        "geosweep-qr-code.svg",
    ),
    (
        LIBRARY / "01-brand-and-icons" / "geosweep-brand-clearspace-guide.png",
        "geosweep-brand-clearspace-guide.png",
    ),
    (
        LIBRARY / "05-launch-seo-and-legal" / "github-social-preview-1280x640.png",
        "github-social-preview-1280x640.png",
    ),
    (
        LIBRARY / "05-launch-seo-and-legal" / "social-header-banner-1500x500.png",
        "social-header-banner-1500x500.png",
    ),
]

ZIP_FILES: list[tuple[Path, str]] = [
    # logos/
    (
        LIBRARY / "01-brand-and-icons" / "geosweep-lockup-horizontal-dark.png",
        "logos/geosweep-lockup-horizontal-dark.png",
    ),
    (
        LIBRARY / "01-brand-and-icons" / "geosweep-lockup-horizontal-dark.svg",
        "logos/geosweep-lockup-horizontal-dark.svg",
    ),
    (
        LIBRARY / "01-brand-and-icons" / "geosweep-lockup-horizontal-light.png",
        "logos/geosweep-lockup-horizontal-light.png",
    ),
    (
        LIBRARY / "01-brand-and-icons" / "geosweep-lockup-horizontal-light.svg",
        "logos/geosweep-lockup-horizontal-light.svg",
    ),
    (
        LIBRARY / "01-brand-and-icons" / "geosweep-lockup-horizontal-mono-dark.png",
        "logos/geosweep-lockup-horizontal-mono-dark.png",
    ),
    (
        LIBRARY
        / "06-marketing-and-promo"
        / "graphics"
        / "geosweep-lockup-horizontal-mono-dark.svg",
        "logos/geosweep-lockup-horizontal-mono-dark.svg",
    ),
    (
        LIBRARY / "01-brand-and-icons" / "geosweep-lockup-horizontal-mono-white.png",
        "logos/geosweep-lockup-horizontal-mono-white.png",
    ),
    (
        LIBRARY
        / "06-marketing-and-promo"
        / "graphics"
        / "geosweep-lockup-horizontal-mono-white.svg",
        "logos/geosweep-lockup-horizontal-mono-white.svg",
    ),
    (
        LIBRARY / "01-brand-and-icons" / "geosweep-lockup-stacked-dark.png",
        "logos/geosweep-lockup-stacked-dark.png",
    ),
    (
        LIBRARY / "06-marketing-and-promo" / "graphics" / "geosweep-lockup-stacked-dark.svg",
        "logos/geosweep-lockup-stacked-dark.svg",
    ),
    (
        LIBRARY / "01-brand-and-icons" / "geosweep-lockup-stacked-light.png",
        "logos/geosweep-lockup-stacked-light.png",
    ),
    (
        LIBRARY / "06-marketing-and-promo" / "graphics" / "geosweep-lockup-stacked-light.svg",
        "logos/geosweep-lockup-stacked-light.svg",
    ),
    (
        LIBRARY / "01-brand-and-icons" / "geosweep-supercell-v2-icon-512x512.png",
        "logos/geosweep-supercell-v2-icon-512x512.png",
    ),
    (
        LIBRARY / "01-brand-and-icons" / "geosweep-supercell-v2-icon-512x512.svg",
        "logos/geosweep-supercell-v2-icon-512x512.svg",
    ),
    # animated/
    (
        LIBRARY / "02-animated-logos" / "geosweep-supercell-v2-animated-512x512.gif",
        "animated/geosweep-supercell-v2-animated-512x512.gif",
    ),
    (
        LIBRARY / "02-animated-logos" / "geosweep-supercell-v2-animated-512x512.webp",
        "animated/geosweep-supercell-v2-animated-512x512.webp",
    ),
    (
        LIBRARY / "02-animated-logos" / "geosweep-supercell-v2-animated-256x256.gif",
        "animated/geosweep-supercell-v2-animated-256x256.gif",
    ),
    (
        LIBRARY / "02-animated-logos" / "geosweep-supercell-v2-animated-preview-strip.png",
        "animated/geosweep-supercell-v2-animated-preview-strip.png",
    ),
    # social-and-qr/
    (SITE / "og-image-1200x630.png", "social-and-qr/og-image-1200x630.png"),
    (
        LIBRARY / "05-launch-seo-and-legal" / "github-social-preview-1280x640.png",
        "social-and-qr/github-social-preview-1280x640.png",
    ),
    (
        LIBRARY / "05-launch-seo-and-legal" / "social-header-banner-1500x500.png",
        "social-and-qr/social-header-banner-1500x500.png",
    ),
    (
        LIBRARY / "06-marketing-and-promo" / "geosweep-qr-code.svg",
        "social-and-qr/geosweep-qr-code.svg",
    ),
    (
        LIBRARY / "06-marketing-and-promo" / "geosweep-qr-code-dark-1024x1024.png",
        "social-and-qr/geosweep-qr-code-dark-1024x1024.png",
    ),
    (
        LIBRARY / "06-marketing-and-promo" / "geosweep-qr-code-light-1024x1024.png",
        "social-and-qr/geosweep-qr-code-light-1024x1024.png",
    ),
    # docs/
    (
        LIBRARY / "01-brand-and-icons" / "06_BRAND_CLEARSPACE_AND_CMYK_PRINT_SPEC.md",
        "docs/BRAND_CLEARSPACE_AND_CMYK_PRINT_SPEC.md",
    ),
    (
        LIBRARY / "01-brand-and-icons" / "geosweep-brand-clearspace-guide.png",
        "docs/geosweep-brand-clearspace-guide.png",
    ),
]

FACT_SHEET_MD = """# GeoSweep — Media Fact Sheet & Boilerplates

## Fact Sheet

| Attribute | Details |
| :--- | :--- |
| **Product Name** | **GeoSweep** |
| **Tagline** | *Real-time Earth observation on your phone, home screen, and dash.* |
| **Current Build Baseline** | `v1.1.2` (`app.geosweep`, `versionCode = 10102`; GitHub Releases signed `sideload` APK; `.debug` suffix for side-by-side debug builds) |
| **Project Website** | `https://geosweep.app/` |
| **Platforms** | Browser map at https://geosweep.app/app/, Android 8.0+ (API 26–36, `targetSdk = 36`), Android Auto (`androidx.car.app.category.WEATHER` / `MapWithContentTemplate`, `play` & `sideload` flavors), Responsive Jetpack Glance Home-Screen Widget (`SizeMode.Responsive`, `110×110` to `250×220 dp`) |
| **Core Standards** | `OGC API - Tiles` (`WebMercatorQuad`, `{z}/{y}/{x}`), `OGC API - Environmental Data Retrieval (EDR)` (`CRS84` `POINT(lon lat)`, `f=json`, `CoverageJSON`), GeoJSON |
| **Tech Stack** | Kotlin, Jetpack Compose (BOM `2026.12.00`), Material 3, MapLibre Native `13.9.0` (16 KB ELF aligned), Android for Cars App Library `1.8.0`, Jetpack Glance `1.2.0`, WorkManager `2.12.0`, DataStore `1.3.0`, Android platform location and GNSS diagnostics, OkHttp `5.5.1`, Kotlin Coroutines `1.11.0` |
| **Privacy & Security** | On-device GPS/sensor processing; zero third-party ad or analytics SDKs; Android Keystore (AES-GCM) local credential and configuration encryption; opt-in `.geojsonl` drive tracks off by default |
| **Licensing & Distribution** | **Open-Standards, Source-Available (PolyForm Noncommercial 1.0.0)** for GeoSweep application source code (`LICENSE`); built on open OGC standards and permissive open-source Android libraries (`THIRD_PARTY_NOTICES.md`). Commercial licensing available via `support@geosweep.app`; GeoSweep name and Supercell v2 brand assets are **All Rights Reserved**. |
| **Press & Support Contact** | `support@geosweep.app` |

---

## Boilerplates

### 25-Word Boilerplate
GeoSweep is a native Android and Android Auto mapping instrument for real-time weather radar, satellite cloud properties, 6-hour playback, and open OGC API telemetry.

### 50-Word Boilerplate
Built on MapLibre Native and open geospatial standards (`OGC API - Tiles` and `OGC API - EDR`), GeoSweep brings real-time weather radar, satellite cloud composites, 6-hour playback, geodesic `1 mi, 2.5 mi, and 5 mi` range rings, offline basemap tools, and a resizable home-screen widget to Android smartphones and Android Auto—without ad trackers.

### 150-Word Boilerplate
GeoSweep is a native Kotlin and Jetpack Compose Android application designed for real-time Earth observation and atmospheric situational awareness across three unified surfaces: smartphone, responsive Jetpack Glance home-screen widget (`SizeMode.Responsive`, `110×110` to `250×220 dp`), and Android Auto head unit. Unlike consumer weather apps tied to a single proprietary feed, GeoSweep connects directly to public or self-hosted `OGC API - Tiles` (`WebMercatorQuad`) and `OGC API - Environmental Data Retrieval` (`CRS84`, `CoverageJSON`) endpoints. Users can animate up to 6 hours of radar or spatial overlays with preloaded layer opacity swaps, inspect frame timing with a bottom-left `-6h → Now` timeline and `STALE` feed-lag indicator, track their live position with hybrid compass/GPS heading fusion and true geodesic `1 mi, 2.5 mi, and 5 mi` range rings, and store private server tokens locally using Android Keystore (AES-GCM). On Android Auto, GeoSweep operates as a passive overlay viewer alongside Google Maps or Waze without cancelling active turn-by-turn routes.
"""

SCREENSHOTS_README = """GeoSweep Press Kit — Screenshots Directory
==========================================

Capture real device/emulator screenshots directly from verified builds before
publishing store or press screenshots. Never fabricate UI screenshots from
concept artwork or roadmap mockups.

Recommended captures (see library/06-marketing-and-promo/08_DEMO_CAPTURE_GUIDE.md):
- Phone HUD (1080 x 1920, 24-bit PNG, no device frames):
  1. Dark-mode map with OGC radar/satellite overlay and 1 / 2.5 / 5 mi range rings
  2. 6-hour temporal playback with -6h -> Now timeline and date stamp
  3. OGC API - EDR CoverageJSON point telemetry card (from verified endpoint)
  4. Resizable Jetpack Glance home-screen widget on launcher
  5. Offline Maps & Network/Cache Diagnostics sheets
- Android Auto (1280 x 720 or 1920 x 1080 generic DHU, no OEM car logos):
  6. Passive MapWithContentTemplate (WEATHER category) overlay coexisting alongside turn-by-turn navigation
"""


def _write_bytes_to_zip(zf: zipfile.ZipFile, arcname: str, data: bytes) -> None:
    """Add a deflated archive entry with fixed time and permissions.

    Parameters
    ----------
    zf : zipfile.ZipFile
        Open ZIP archive to update.
    arcname : str
        Entry name relative to the archive root.
    data : bytes
        Uncompressed file contents.
    """
    info = zipfile.ZipInfo(filename=arcname, date_time=FIXED_ZIP_TIME)
    info.compress_type = zipfile.ZIP_DEFLATED
    info.external_attr = 0o644 << 16
    zf.writestr(info, data, compress_type=zipfile.ZIP_DEFLATED)


def main() -> int:
    """Copy public assets and rebuild the press archive in stable entry order.

    Returns
    -------
    int
        One if any source is missing or the resulting ZIP exceeds 25 MiB, otherwise zero.
    """
    SITE_ASSETS.mkdir(parents=True, exist_ok=True)

    missing: list[Path] = []
    for src, _ in WEB_ASSETS:
        if not src.is_file():
            missing.append(src)
    for src, _ in ZIP_FILES:
        if not src.is_file():
            missing.append(src)
    if missing:
        for path in missing:
            print(f"MISSING SOURCE: {path}")
        return 1

    for src, dest_name in WEB_ASSETS:
        dest = SITE_ASSETS / dest_name
        shutil.copy2(src, dest)
        print(f"Copied asset -> {dest.relative_to(ROOT)} ({dest.stat().st_size} bytes)")

    with zipfile.ZipFile(
        PRESS_KIT_ZIP, mode="w", compression=zipfile.ZIP_DEFLATED, compresslevel=9
    ) as zf:
        for src, arcname in sorted(ZIP_FILES, key=lambda item: item[1]):
            _write_bytes_to_zip(zf, arcname, src.read_bytes())
        _write_bytes_to_zip(zf, "docs/FACT_SHEET.md", FACT_SHEET_MD.encode("utf-8"))
        _write_bytes_to_zip(zf, "screenshots/README.txt", SCREENSHOTS_README.encode("utf-8"))

    size_bytes = PRESS_KIT_ZIP.stat().st_size
    size_mb = size_bytes / (1024 * 1024)
    print(f"Built {PRESS_KIT_ZIP.relative_to(ROOT)} ({size_bytes} bytes / {size_mb:.2f} MiB)")
    if size_mb > 25.0:
        print("ERROR: press-kit.zip exceeds 25 MiB threshold")
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
