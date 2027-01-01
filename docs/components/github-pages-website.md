# GitHub Pages website (`site/`)

**Status: Static site structure, repository CSP configuration, `/llms.txt` corpus, validator ([`tools/checks/validate_site.py`](../../tools/checks/validate_site.py)), and deployment workflow ([`.github/workflows/deploy-pages.yml`](../../.github/workflows/deploy-pages.yml)) active for `https://geosweep.app/`; the public site and `/app/` browser app are live.**

## Directory layout and why `site/` is separate from `docs/`

Repository Markdown documentation under `docs/` follows [docs/AGENTS.md](../AGENTS.md) and remains focused on engineering architecture, development setup, and verification status. The publishable static website lives in [`site/`](../../site/) so GitHub Actions uploads only web assets without exposing Markdown engineering notes, Android source, or build configuration.

| Path | Purpose |
| --- | --- |
| `site/index.html`, `features.html`, `compare.html`, `catalog.html`, `status.html`, `changelog.html`, `beta.html`, `press-kit.html`, `print-media.html`, `support.html`, `about.html`, `security.html`, `legal.html`, `privacy.html`, `terms.html`, `notices.html`, `404.html` | Landing, capability, comparison, public feeds, feed status, changelog, install/releases guide, press kit, print media pack, support/FAQ, about, security, naming/licensing disambiguation, privacy, terms, third-party notices, and fallback pages |
| `site/docs/index.html`, `ogc-setup.html`, `edr-telemetry.html`, `radar-playback.html`, `android-auto-and-offline.html`, `widget-and-hud.html`, `self-hosting.html`, `diagnostics-and-recovery.html`, `ci-cd.html`, `coverage-and-testing.html`, `portable-config.html`, `science-and-accuracy.html`, `browser-app.html` | Public web documentation hub (12 operator guides + docs index, each with `.md` mirrors) |
| `site/app/` | No-download browser web app, static assets, service worker, and vendored MapLibre GL JS runtime |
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
- **Strict CSP & zero-cookie policy:** The repository defines CSP in `site/_headers` and validates content pages with zero inline executable `<script>` blocks and exactly one cookie-free Cloudflare Web Analytics beacon per content page. The retired EDR bridge is not in `site/` `connect-src`.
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

- **LLM corpus & validator:** [`tools/builders/build_llms_corpus.py`](../../tools/builders/build_llms_corpus.py) generates clean GFM-table `site/docs/*.md` mirrors and `site/llms-full.txt`. [`tools/checks/validate_site.py`](../../tools/checks/validate_site.py) verifies all 133 required site artifacts, CSP/beacon hygiene, zero inline executable `<script>` blocks, `https://geosweep.app/`-only `sitemap.xml` URLs, expanded banned-term checks, duplicate config hygiene under `library/`, and relative Markdown links across root docs and `docs/**/*.md`.
- **GitHub Actions workflow:** [`.github/workflows/deploy-pages.yml`](../../.github/workflows/deploy-pages.yml) validates via `python3 tools/run_checks.py` and deploys `site/` to `https://geosweep.app/`.

## Verification state

- Implemented and locally validated: `site/` pages, `legal.html` disambiguation, `@graph` JSON-LD, `tools/builders/build_llms_corpus.py`, and `tools/checks/validate_site.py` (`required_files=133`, `html_files=34`, `sitemap_urls=30`, `errors=0`).
- Live deployment is confirmed at `https://geosweep.app/` and `https://geosweep.app/app/`; sampled site, XML, and Markdown endpoints returned HTTP 200. A January 1, 2027 live-header check found HSTS, `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`, `Permissions-Policy`, and CSP missing. HTTPS is live, but response-header configuration remains unresolved. Cross-browser behavior and browser permission/persistence flows remain pending QA-33. Android App Links API and physical-device checks remain separate external verification gates.

## Production Response Headers

[!] Blocked on External Asset ? GitHub Pages serves the site but ignores `site/_headers`. The HTML includes a CSP and a referrer policy. These cannot set HSTS, MIME sniffing protection, or framing restrictions. Keep the status open until the live probes pass.

1. In the geosweep.app DNS zone, verify the website record is [proxied through Cloudflare](https://developers.cloudflare.com/dns/proxy-status/) and that the Pages origin serves a valid certificate. Preserve mail and domain-verification records.
2. Configure [response header rules](https://developers.cloudflare.com/rules/transform/response-header-modification/) for the exact website hostname. Use **Set** for the six security headers in the [default policy](../../site/_headers). Check that all affected subdomains support HTTPS before enabling the configured HSTS subdomain policy.
3. Apply the homepage CSP override to `/` and `/index.html` for the opt-in preview. Apply the browser policy to `/app/` and its descendants, allowing same-origin geolocation and HTTPS provider connections. Use one effective CSP per response. Multiple policies combine restrictively.
4. Run the [live checklist](../checklists/live-qa-checklist.md), including the homepage header probe, preview, browser permission flow, and custom service requests. Confirm App Links and the security contact file remain reachable. Revert the affected edge rule if it breaks these checks.

The sitemap includes the browser map and guide. The Android deep-link fallback at `/open/` remains accessible to users and is excluded from indexing.
