# GitHub Pages website (`site/`)

**Status: Static site structure, strict CSP, `/llms.txt` corpus, validator ([`tools/checks/validate_site.py`](../../tools/checks/validate_site.py)), and deployment workflow ([`.github/workflows/deploy-pages.yml`](../../.github/workflows/deploy-pages.yml)) active for `https://geosweep.app/` and locally validated.**

## Directory layout and why `site/` is separate from `docs/`

Repository Markdown documentation under `docs/` follows [docs/AGENTS.md](../AGENTS.md) and remains focused on engineering architecture, development setup, and verification status. The publishable static website lives in [`site/`](../../site/) so GitHub Actions uploads only web assets without exposing Markdown engineering notes, Android source, or build configuration.

| Path | Purpose |
| --- | --- |
| `site/index.html`, `features.html`, `compare.html`, `catalog.html`, `status.html`, `changelog.html`, `beta.html`, `press-kit.html`, `print-media.html`, `support.html`, `about.html`, `security.html`, `legal.html`, `privacy.html`, `terms.html`, `notices.html`, `404.html` | Landing, capability, comparison, public feeds, feed status, changelog, install/releases guide, press kit, print media pack, support/FAQ, about, security, naming/licensing disambiguation, privacy, terms, third-party notices, and fallback pages |
| `site/docs/index.html`, `ogc-setup.html`, `edr-telemetry.html`, `radar-playback.html`, `android-auto-and-offline.html`, `widget-and-hud.html`, `self-hosting.html`, `diagnostics-and-recovery.html`, `portable-config.html`, `science-and-accuracy.html` | Public web documentation hub (9 operator guides + docs index, each with `.md` mirrors) |
| `site/open/index.html`, `open-intent-deeplink.js`, `privacy/index.html`, `terms/index.html` | Deep-link Android fallback handler and clean URL redirect stubs |
| `site/llms.txt`, `llms-full.txt`, `schemas/portable-config.v1.schema.json`, `changelog.xml`, `press-kit.json` | Machine-readable GEO/LLM corpus, PortableConfig v1 JSON Schema, Atom release feed, and press-kit manifest |
| `site/styles.css`, `app.js`, `hero-map.js`, `status.js`, `print-media.js`, `redirect.js` | Single-source stylesheet (Night HUD + Daylight tokens) and externalized CSP-compliant JS modules |
| `site/assets/` | Approved `GeoSweep` SVG lockups, Supercell v2 static/animated marks, QR badge, clear-space guide, and social graphics |
| `site/press-kit.zip` | Downloadable press kit bundle built deterministically by [`tools/builders/build_press_kit.py`](../../tools/builders/build_press_kit.py) |
| `site/favicon.ico`, `favicon-32x32.png`, `apple-touch-icon-180x180.png`, `icon-192x192.png`, `icon-512x512.png`, `og-image-1200x630.png` | Browser, PWA, and Open Graph icon/social assets |
| `site/site.webmanifest`, `robots.txt`, `sitemap.xml`, `CNAME`, `_headers` | PWA manifest, crawl directives, sitemap (`https://geosweep.app/`), custom domain `geosweep.app`, and security/cache headers |
| `site/.nojekyll` | Disables Jekyll processing so dot-directories such as `.well-known/` are served |
| `site/.well-known/assetlinks.json`, `.well-known/security.txt` | Android App Links association (`app.geosweep`, populated SHA-256 fingerprints) and RFC 9116 security contact |

## Design tokens, CSP, and path conventions

- **Branding token source:** Web colors in `site/styles.css` match [`Color.kt`](../../app/src/main/java/com/geoauto/app/ui/theme/Color.kt): `SweepNavy950` (`#090F1A`), `SweepSlate900` (`#0F172A`), `SweepSlate800` (`#1E293B`), `SweepBorder` (`#334155`), `SweepCyan400` (`#38BDF8`), `Cyan300` (`#7DD3FC`), `SweepBlue600` (`#0284C7`), `SweepTextPrimary` (`#F8FAFC`), `SweepTextSecondary` (`#94A3B8`), `StatusLiveGreen` (`#10B981`), `StatusStaleAmber` (`#F59E0B`), and `StatusErrorRed` (`#EF4444`).
- **Strict CSP & zero-cookie policy:** All HTML pages and `site/_headers` enforce strict CSP with zero inline executable `<script>` blocks and exactly one cookie-free Cloudflare Web Analytics beacon per content page. `https://edr.geosweep.app` is omitted from `site/` `connect-src` until the Worker is live and probed.
- **Relative paths (`./` and `../`):** Pages at `site/` root use `./` references, and nested pages (`site/docs/`, `site/open/`) use `../` references (`404.html` uses root-relative `/` paths so broken nested routes style cleanly).
- **App Links (`assetlinks.json`):** `site/.nojekyll` ensures `.well-known/assetlinks.json` is served with HTTP 200 and populated SHA-256 fingerprints for `app.geosweep`.

## Run the website locally

The static website in [`site/`](../../site/) has no build step and can be served directly over HTTP on Windows.

### Option 1: Launch from VS Code

1. Open the **Run and Debug** view (`Ctrl+Shift+D`).
2. Select **Site: Launch local web server (Edge)** or **Site: Launch local web server (Chrome)**.
3. Press **F5** (or click **Start Debugging**).

This runs the **Site: Start local web server** background task from [`.vscode/tasks.json`](../../.vscode/tasks.json) (`python -u -m http.server 8000` in `site/`) and opens `http://localhost:8000` in your browser.

To run only the server without launching a browser, open the Command Palette (`Ctrl+Shift+P`), run **Tasks: Run Task**, and choose **Site: Start local web server**.

To stop the background server task, open **Terminal** -> **Terminate Task...** (`Ctrl+Shift+P` -> **Tasks: Terminate Task**) and select **Site: Start local web server**.

### Option 2: Run from PowerShell

From a PowerShell terminal in the repository root:

```powershell
cd .\site
python -m http.server 8000
```

Then open **http://localhost:8000** in your browser. Press `Ctrl+C` in the terminal to stop the server.

> **Note:** Serving over `http://localhost:8000` is recommended over opening `site/index.html` via `file://` so relative paths, `site.webmanifest`, and local assets resolve properly.

## Validation and deployment

- **LLM corpus & validator:** [`tools/builders/build_llms_corpus.py`](../../tools/builders/build_llms_corpus.py) generates clean GFM-table `site/docs/*.md` mirrors and `site/llms-full.txt`. [`tools/checks/validate_site.py`](../../tools/checks/validate_site.py) verifies all 85 required site artifacts, CSP/beacon hygiene, zero inline executable `<script>` blocks, `https://geosweep.app/`-only `sitemap.xml` URLs, expanded banned-term checks, duplicate config hygiene under `library/`, and relative Markdown links across root docs and `docs/**/*.md`.
- **GitHub Actions workflow:** [`.github/workflows/deploy-pages.yml`](../../.github/workflows/deploy-pages.yml) validates via `python3 tools/run_checks.py` and deploys `site/` to `https://geosweep.app/`.

## Verification state

- Implemented and locally validated: `site/` pages, `legal.html` disambiguation, `@graph` JSON-LD, `tools/builders/build_llms_corpus.py`, and `tools/checks/validate_site.py` (`required_files=85`, `html_files=30`, `sitemap_urls=27`, `errors=0`).
- Live external verification (`https://geosweep.app/` TLS responses and Digital Asset Links API) remains gated on live DNS/hosting propagation.
