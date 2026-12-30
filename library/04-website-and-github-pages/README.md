# GeoSweep Web Graphics Generator (`geosweep.app`)

Source generator for **GeoSweep** web, Open Graph, social, favicon, and PWA raster assets.

> **Canonical live website & assets:** The production static site and live raster assets (`og-image-1200x630.png`, `favicon.ico`, `favicon-32x32.png`, `apple-touch-icon-180x180.png`, `icon-192x192.png`, `icon-512x512.png`) live in [`site/`](../../site/) and are validated and deployed by [`.github/workflows/deploy-pages.yml`](../../.github/workflows/deploy-pages.yml) to `https://geosweep.app/`. See [`docs/components/github-pages-website.md`](../../docs/components/github-pages-website.md) for the live site architecture, strict CSP, zero-cookie policy, and validation workflow.

Earlier standalone prototype HTML/CSS/workflow files and duplicate raster copies matching `site/` have been removed. [`tools/builders/build_press_kit.py`](../../tools/builders/build_press_kit.py) now packages `site/og-image-1200x630.png` directly into `site/press-kit.zip`.

## What Remains Here
- `generate_web_and_social_graphics.py` — Regenerates the Open Graph card (`1200×630`), GitHub social preview (`1280×640`), social header banner (`1500×500`), favicons (`favicon.ico`, `favicon-32x32.png`, `apple-touch-icon-180x180.png`), and PWA icons (`icon-192x192.png`, `icon-512x512.png`) from the approved Supercell v2 mark.

## Regenerating Assets
```bash
python generate_web_and_social_graphics.py --out ./web-and-social-graphics
```
(The default `./web-and-social-graphics/*.png` output folder is gitignored.)
