# GitHub Pages website (`site/`)

**Status: static site structure, validator ([`tools/validate_site.py`](../../tools/validate_site.py)), and deployment workflow ([`.github/workflows/deploy-pages.yml`](../../.github/workflows/deploy-pages.yml)) merged to `main` and locally validated; live GitHub Pages deployment is pending repository Pages configuration.**

## Directory layout and why `site/` is separate from `docs/`

Repository Markdown documentation under `docs/` follows [docs/AGENTS.md](../AGENTS.md) and remains focused on engineering architecture, development setup, and verification status. The publishable static website lives in [`site/`](../../site/) so GitHub Actions uploads only web assets without exposing Markdown engineering notes, Android source, or build configuration.

| Path | Purpose |
| --- | --- |
| `site/index.html`, `features.html`, `press-kit.html`, `support.html`, `privacy.html`, `terms.html`, `notices.html`, `404.html` | Landing, capability, press-kit, support/FAQ, privacy, terms, third-party notices, and fallback pages |
| `site/docs/index.html`, `ogc-setup.html`, `edr-telemetry.html`, `radar-playback.html`, `android-auto-and-offline.html` | Public web documentation guides |
| `site/styles.css` | Self-contained stylesheet with zero external CDN, font, or script requests |
| `site/assets/` | Approved `GeoSweep` SVG lockups, Supercell v2 static/animated marks, QR badge, clear-space guide, and social graphics |
| `site/press-kit.zip` | Downloadable press kit bundle built deterministically by [`tools/build_press_kit.py`](../../tools/build_press_kit.py) |
| `site/favicon.ico`, `favicon-32x32.png`, `apple-touch-icon-180x180.png`, `icon-192x192.png`, `icon-512x512.png`, `og-image-1200x630.png` | Browser, PWA, and Open Graph icon/social assets |
| `site/site.webmanifest`, `robots.txt`, `sitemap.xml`, `CNAME.example` | PWA manifest, crawl directives, sitemap, and custom-domain template |
| `site/.nojekyll` | Disables Jekyll processing so dot-directories such as `.well-known/` are served |
| `site/.well-known/assetlinks.json` | Android App Links association template |

## Design tokens and path conventions

- **Branding token source:** Web colors in `site/styles.css` match [`Color.kt`](../../app/src/main/java/com/geoauto/app/ui/theme/Color.kt): `SweepNavy950` (`#090F1A`), `SweepSlate900` (`#0F172A`), `SweepSlate800` (`#1E293B`), `SweepBorder` (`#334155`), `SweepCyan400` (`#38BDF8`), `Cyan300` (`#7DD3FC`), `SweepBlue600` (`#0284C7`), `SweepTextPrimary` (`#F8FAFC`), `SweepTextSecondary` (`#94A3B8`), `StatusLiveGreen` (`#10B981`), `StatusStaleAmber` (`#F59E0B`), and `StatusErrorRed` (`#EF4444`).
- **Relative paths (`./` and `../`):** Pages at the `site/` root use `./` references, and pages under `site/docs/` use `../` references. Root-relative `/` paths are prohibited so the same bundle works both under the project subpath (`https://bdmgeo.github.io/GeoSweep/`) and at a custom domain root (`https://geosweep.app/`).
- **App Links (`assetlinks.json`):** `site/.nojekyll` ensures GitHub Pages serves `site/.well-known/assetlinks.json` with HTTP 200. Both `assetlinks.json` and [`app/build.gradle.kts`](../../app/build.gradle.kts) target `app.geosweep` (with `PENDING_*` SHA-256 certificate fingerprints in `assetlinks.json` until Play App Signing enrollment). Replace the placeholder fingerprints with your Play App Signing + upload certificate SHA-256 fingerprints before enabling Android App Links verification.

## Validation and deployment

- **Validator & press-kit builder:** [`tools/build_press_kit.py`](../../tools/build_press_kit.py) populates `site/assets/` and deterministically packages `site/press-kit.zip` (`logos/`, `animated/`, `social-and-qr/`, `docs/`, `screenshots/README.txt`). [`tools/validate_site.py`](../../tools/validate_site.py) uses Python 3 standard library modules only to verify required files under `site/`, `site/press-kit.zip` integrity, `<title>`, `<meta name="description">`, `"GeoSweep"` text, non-empty relative `href`/`src` attributes without leading `/`, `<script type="application/ld+json">` blocks, `site.webmanifest` icons, `.well-known/assetlinks.json`, `sitemap.xml` `<loc>` targets, banned or inaccurate terms (`EncryptedSharedPreferences`, `f=covjson`, `AI-Powered`, `Revolutionary`, `Download Now`), and relative Markdown links across [`README.md`](../../README.md), [`PRIVACY.md`](../../PRIVACY.md), [`THIRD_PARTY_NOTICES.md`](../../THIRD_PARTY_NOTICES.md), [`SECURITY.md`](../../SECURITY.md), and `docs/**/*.md`.
- **GitHub Actions workflow:** [`.github/workflows/deploy-pages.yml`](../../.github/workflows/deploy-pages.yml) triggers on pushes to `main` touching `site/**`, `tools/build_press_kit.py`, `tools/validate_site.py`, or `.github/workflows/deploy-pages.yml`, plus `workflow_dispatch`. Its `validate` job runs `python3 tools/validate_site.py`, and its `deploy` job uploads `site/` with `actions/upload-pages-artifact@v3` and publishes via `actions/deploy-pages@v4` to the `github-pages` environment.

## Local preview and custom-domain cutover

Run local validation and static preview from the repository root:

```powershell
python tools/validate_site.py
python -m http.server --directory site 8080
```

When switching from `https://bdmgeo.github.io/GeoSweep/` to `https://geosweep.app/`, update canonical `<link>`, Open Graph/Twitter `og:url`/`og:image` metadata, `robots.txt` sitemap URL, `sitemap.xml` `<loc>` entries, and `CNAME`, then configure DNS and HTTPS in GitHub repository settings. See [remaining manual steps](../manual-steps.md#5-live-geosweepapp-https-deployment-email--analytics-u-25) for the full checklist.

## Verification state

- Implemented: `site/` asset/config structure, `tools/build_press_kit.py`, `site/press-kit.zip`, `tools/validate_site.py`, and `.github/workflows/deploy-pages.yml`.
- Local verification: `python tools/validate_site.py` passed (`required_files=42`, `html_files=24`, `sitemap_urls=21`, `markdown_files=26`, `markdown_relative_links=259`, `errors=0`, including `site/press-kit.zip` CRC/contents check), and local `python -m http.server` smoke tests returned HTTP 200 across the HTML pages, `press-kit.zip`, `styles.css`, `site.webmanifest`, `.well-known/assetlinks.json`, `robots.txt`, `sitemap.xml`, `og-image-1200x630.png`, and `site/assets/*`.
- Outstanding: enable GitHub Pages (**Settings → Pages → Source: GitHub Actions**), trigger `workflow_dispatch` if needed, and verify the live workflow run and published URL.
