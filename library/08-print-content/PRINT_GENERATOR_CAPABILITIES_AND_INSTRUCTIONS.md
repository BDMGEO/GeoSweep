# GeoSweep Print Pack Generator — Capabilities & Operator Instructions (`generate_geosweep_print_pack_v2.4.py`)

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
* **App Version & Links:** `brand.version` (`v1.0.0`), `brand.website`, `brand.beta_url`, `brand.support_email`.
* **Contact Card Identity:** `contact_card.name`, `contact_card.title`, `contact_card.email`, `contact_card.location`, `contact_card.qr_url`.
* **Distribution Track Copy:** Update `postcard.cta_subtitle`, `conference_poster.cta_subtitle`, and `tabletop_banner.cta_subtitle` if switching from dual-track (Play + GitHub) to GitHub Releases sideload-only before ordering a bulk print run.
* **Artwork Text-Free Crops:** Each theme in `graphic_themes[]` has a `clean_crop` array `[x0, y0, x1, y1]` (normalized `0.0–1.0`) so embedded card/poster backgrounds never show baked-in artwork text.

---

## 5. Pre-Press QA Checklist Before Ordering Prints
1. Run with `--proof-guides --formats pdf` and confirm zero text or QR codes touch the cyan safe-area dashed line.
2. Scan every QR plate from your screen or a desktop test print to verify it opens `https://geosweep.app/beta.html` cleanly.
3. For the **10-Up Contact Card Sheet**, print at **100% Actual Size** (disable *Fit to Page*) with duplex **Flip on Long Edge**.
4. For the **33.5"×80" Retractable Pull-Up Banner**, verify your vendor's stand uses a standard 6" bottom roller clamp.
5. For **Die-Cut Stickers**, send `svg/GeoSweep_Sticker_DieCut_3x3_CutContour_v2.4.svg` (or `GeoSweep_Sticker_DieCut_3x3_v2.4.pdf`) and confirm the magenta `CutContour` layer is treated as a non-printing cut path.
