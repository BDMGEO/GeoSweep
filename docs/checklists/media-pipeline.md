# Media & Asset Pipeline

Workflow and hygiene rules for images, screenshots, SVG icons, and downloadable press-kit assets in **GeoSweep** (`app.geosweep`).

Related docs: [GitHub Pages website (`site/`)](../components/github-pages-website.md), [Screenshot sanitization checklist](screenshot-sanitization-checklist.md), and [tools/README.md](../../tools/README.md).

## 1. Format & Prohibited Files

- **Allowed committed raster formats:** **PNG** (UI captures, icons, `og-image-1200x630.png`) and **WebP** (compressed marketing/photo assets where alpha or lossless text edges are not degraded).
- **Allowed vector format:** **SVG** (clean, minified, no embedded scripts or raster blobs unless explicitly required).
- **Prohibited raw camera / source formats in Git:** `.dng`, `.cr2`, `.cr3`, `.nef`, `.arw`, `.raf`, `.orf`, `.rw2`, `.heic` originals, unflattened `.psd`/`.xcf` scratch dumps, and uncompressed `.bmp`/`.tiff` screenshots.
- Store working captures and unredacted drafts outside the repo or in a gitignored directory before sanitization.

## 2. Sizing & Compression Guidelines

| Asset Type | Recommended Dimensions / Format | Notes |
| --- | --- | --- |
| Open Graph social card | `1200x630` PNG (`site/og-image-1200x630.png`) | Keep critical text inside safe margins; verify legibility on light and dark unfurl cards |
| Web inline screenshots | Max width `1200px`–`1600px`, PNG or WebP | Always supply explicit `width`/`height` attributes to prevent layout shift (CLS) |
| App / brand icons | Clean vector SVG + required raster exports | Follow [`.agents/02_BRAND_CONSISTENCY_AND_COLOR_SYSTEM.md`](../../.agents/02_BRAND_CONSISTENCY_AND_COLOR_SYSTEM.md) |
| Press-kit archive | `site/press-kit.zip` + `site/press-kit.json` | Generated deterministically by `tools/builders/build_press_kit.py` and `build_press_kit_manifest.py` |

## 3. Metadata Stripping & SVG Hygiene

- Strip all EXIF, GPS, XMP, and device serial metadata from PNG/WebP assets before committing (see [screenshot-sanitization-checklist.md](screenshot-sanitization-checklist.md)).
- Strip editor metadata (`inkscape:*`, `sodipodi:*`, XML comments, unused `<defs>`, hidden layers) from SVGs.
- Run the SVG icon hygiene check from the repo root:

```powershell
node tools/checks/check_icons.mjs
```

- Do not include `<script>`, inline event handlers (`onload=`, `onclick=`), or external `<image href="https://...">` references inside committed SVGs.

## 4. Capture & Canonical Storage Locations

- **Raw / temporary device captures:** Keep under gitignored paths (such as `verification-reports/<timestamp>/`) while running `tools/android/verify_hardware_and_dhu.ps1`.
- **Canonical brand & print source suites:** `library/` (for example `library/01-brand-and-icons/`, `library/04-website-and-github-pages/`, `library/06-marketing-and-promo/`).
- **Published web assets:** `site/assets/` (canonical subset copied from `library/` by `tools/builders/build_press_kit.py`). Never duplicate unsynced variants across `library/` and `site/`.
- **No media dumps in `docs/`:** Keep `docs/` restricted to maintained Markdown plus `docs/QA_TEST_MATRIX.csv`.

## 5. Rebuild & Verification Pipeline

After updating brand assets, icons, or press-kit contents:

```powershell
# 1. Check SVG icon metadata and hygiene
node tools/checks/check_icons.mjs

# 2. Rebuild site press-kit zip and manifest (when brand/press assets change)
python tools/builders/build_press_kit.py
python tools/builders/build_press_kit_manifest.py

# 3. Validate site assets, press-kit SHA-256 parity, CSP, and links
python tools/checks/validate_site.py
python tools/checks/validate_repo_policy.py
```

- [ ] Verify `git status` shows no stray temporary captures, raw camera files, or unstripped exports.
- [ ] Verify `site/press-kit.json` size and SHA-256 match `site/press-kit.zip` (enforced by `validate_site.py`).
