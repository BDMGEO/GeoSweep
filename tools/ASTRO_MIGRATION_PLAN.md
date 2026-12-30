# GeoSweep Static Site — Astro + Tailwind CSS Consolidation Plan (GSW-010)

## Goal
Eliminate 15+ page HTML boilerplate duplication (navbar, mobile drawer, footer, CSP `<meta>`, Cloudflare beacon, and doc sidebar) while preserving zero-JS static HTML output on GitHub Pages (`site/`).

## Proposed Architecture
1. **Source Workspace (`site-src/`):**
   - `src/layouts/BaseLayout.astro`: Shared `<head>` (CSP `<meta>`, canonical/OG/Twitter tags, `icons.svg` sprite `<use>`, Cloudflare Web Analytics beacon), `<header class="site-header">`, and `<footer class="site-footer">`.
   - `src/layouts/DocLayout.astro`: Shared breadcrumb + 10-page `<aside class="doc-nav">` sidebar + `<article class="doc-article">` + GitHub edit bar.
   - `src/pages/*.astro` & `src/pages/docs/*.astro`: Page content only.
2. **Design Token Preservation:**
   - Map GeoSweep Night HUD (`#090F1A`, `#0F172A`, `#1E293B`, `#38BDF8`) and Daylight (`#F8FAFC`, `#FFFFFF`, `#0369A1`) CSS custom properties into Tailwind v4 `@theme` tokens, keeping `.tnum` (`font-variant-numeric: tabular-nums`).
3. **Static Build Output:**
   - `astro build --outDir ../site` emits flat `.html` files + `sitemap.xml` + `tools/build_llms_corpus.py` Markdown mirrors with zero client framework runtime.
4. **CI Gate:**
   - Extend `.github/workflows/android-ci.yml` and `.github/workflows/deploy-pages.yml` to run `npm run build` in `site-src/` before `python3 tools/run_checks.py` (which invokes `tools/validate_site.py`).
