# Coding Agent Prompt — Integrate GeoSweep Print Media Pack v2.4 into `site/`

Unzip `GeoSweep_Print_Media_Pack_v2.4.zip` into a temporary folder (e.g., `./_staging_print_v2.4/`), then copy and paste the prompt below directly into Cursor, Claude Code, Windsurf, or Gemini CLI.

```markdown
You are a Principal Frontend, Web Security, and Accessibility Engineer integrating the **GeoSweep Print Media Pack v2.4** (PDFs, Vector SVGs, High-Res PNGs, Artwork, Strict-CSP Web Catalog, and SHA-256 Manifest) into the **GeoSweep static website (`site/` for `https://geosweep.app`)**.

### Strict Guardrails
1. **Website Scope Only:** Modify files strictly inside `site/` (and `tools/` only if `validate_site.py` needs awareness of `site/assets/print-media/`). Do **NOT** touch Android Kotlin code, Gradle files, or backend services.
2. **Strict CSP (Zero Inline Scripts):** `site/print-media.html` MUST load `./print-media.js` externally and MUST NOT contain any inline `<script>` blocks or `'unsafe-inline'` in `script-src`.
3. **Exact 1 Cloudflare Web Analytics Beacon:** Verify `site/print-media.html` contains **exact count = 1** of token `b8aab094006b4e148442457b24854258` immediately before `</body>` (matching the rest of `site/`).
4. **Design System & Brand Parity:** Keep GeoSweep's Night HUD (`#090F1A`, `#0F172A`, `#38BDF8`, `#0284C7`, `#10B981`) and Daylight (`[data-theme="day"]` `#F8FAFC`, `#FFFFFF`, `#0369A1`, `#0F172A`) tokens, WCAG AA contrast, `.tnum` tabular numerals, Oxford commas, `OGC API - Tiles`, `OGC API - EDR`, and zero banned superlatives.

---

### Step-by-Step Integration Tasks

#### Task 1 — Stage All Print Assets into `site/assets/print-media/`
From the unzipped `GeoSweep_Print_Media_Pack_v2.4/` package, copy:
1. All **19 press-ready PDFs** (`*.pdf`) -> `site/assets/print-media/`
2. All **10 standalone vector SVGs** (`svg/*.svg`) -> `site/assets/print-media/svg/`
3. All **23 high-resolution PNG previews** (`png/*.png`) -> `site/assets/print-media/png/`
4. All **4 full-resolution artwork JPGs** (`artwork/*.jpg`) -> `site/assets/print-media/artwork/`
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
2. Confirm **exact count = 1** of Cloudflare Web Analytics token `b8aab094006b4e148442457b24854258` in `site/print-media.html`.
3. Verify every `href` and `src` inside `site/print-media.html` and every `path` in `site/assets/print-media/print-media-manifest.json` points to an existing file under `site/`.
4. Verify interactive format filter buttons (`All`, `PDF`, `SVG`, `PNG`), Day/Night theme toggle, and click-to-copy buttons (HEX/CMYK swatches, SHA-256 checksums, CLI block) work with zero console errors or CSP violations.
5. Output a concise summary of modified/added files and verification results.
```
