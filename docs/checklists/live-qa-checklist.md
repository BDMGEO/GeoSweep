# Live QA Checklist (`https://geosweep.app/`)

Post-deploy verification checklist for the **GeoSweep** public website after `.github/workflows/deploy-pages.yml` finishes publishing to `https://geosweep.app/`.

> **Note:** Run these checks against the **live production URL** after deployment. Local/offline CI validates static files but cannot verify edge redirects, CDN headers, or social unfurls. The January 1, 2027 live-header check returned HTTP 200 but found HSTS, `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`, `Permissions-Policy`, and CSP missing; those checks remain open.

## 1. HTTPS, Redirects & Security Headers

- [ ] `http://geosweep.app/` redirects cleanly (`301`/`308`) to `https://geosweep.app/`.
- [ ] `https://geosweep.app/` serves a valid TLS certificate with no mixed-content warnings in browser DevTools.
- [ ] Run the live security header checker from the repo root:

```powershell
python tools/checks/check_live_headers.py https://geosweep.app/
```

- [ ] Confirm expected headers are present and accurate: `Content-Security-Policy` (no unsafe inline scripts), `Strict-Transport-Security`, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy`, and `Permissions-Policy`.
- [ ] Zero console errors, CSP violation warnings, or unexpected third-party requests/cookies in DevTools Network tab.

## 2. Canonical URLs, Metadata & Social Unfurls

- [ ] `<link rel="canonical">` resolves to `https://geosweep.app/` (or the exact canonical subpage URL).
- [ ] Open Graph (`og:title`, `og:description`, `og:image`, `og:url`) and Twitter Card tags resolve to absolute `https://geosweep.app/...` URLs.
- [ ] Preview `https://geosweep.app/og-image-1200x630.png` returns HTTP `200`, `image/png`, and renders crisp text/contrast.
- [ ] Copy matches repository truth boundaries: **PolyForm Noncommercial 1.0.0**, **"open-standards, source-available"** (never `"open source"`), sideload-only Android v1.1.1 plus the no-download browser web app, spaced hyphens (`OGC API - Tiles`, `OGC API - EDR`).

## 3. Discovery, Corpus & Press Kit Endpoints

Verify each endpoint returns HTTP `200` with valid content type and current version metadata:

- [ ] `https://geosweep.app/robots.txt`
- [ ] `https://geosweep.app/.well-known/security.txt` (RFC 9116 contact and expiry)
- [ ] `https://geosweep.app/sitemap.xml` (all `<loc>` entries use `https://geosweep.app/` and resolve `200`)
- [ ] `https://geosweep.app/changelog.xml`
- [ ] Every `site/docs/*.md` mirror, including `https://geosweep.app/docs/browser-app.md` and `https://geosweep.app/docs/ogc-setup.md`
- [ ] Confirm the sitemap includes `/app/` and `/docs/browser-app.html`. After deployment, submit it in Google Search Console and Bing Webmaster Tools and request refreshed indexing for stale pages.
- [ ] `https://geosweep.app/llms.txt` and `https://geosweep.app/llms-full.txt`
- [ ] `https://geosweep.app/press-kit.json` (byte size and SHA-256 match the live `press-kit.zip`)
- [ ] `https://geosweep.app/press-kit.zip` (downloads cleanly and extracts without errors)
- [ ] `https://geosweep.app/.well-known/assetlinks.json` (if present/updated, matches active signing certificate SHA-256)

## 4. Offline & Service Worker Sanity

- [ ] `https://geosweep.app/sw.js` serves the documentation worker. Confirm its cache excludes telemetry.
- [ ] `https://geosweep.app/app/sw.js` loads and the browser app registers the service worker with zero errors in DevTools -> Application -> Service Workers.
- [ ] Hard refresh (`Ctrl+Shift+R`) picks up newly deployed CSS/JS/HTML without stale-cache breakage.
- [ ] Toggle **Offline** in DevTools Network tab and reload: expected offline fallback or cached shell behaves cleanly without unhandled console exceptions.

## 5. Responsive Viewport & Interactive Smoke Test

- [ ] Desktop (`1440x900`) and mobile (`390x844` / `320px` min-width) viewports render with zero horizontal overflow.
- [ ] Primary navigation links, docs pages (`site/docs/`), download/GitHub Release links, and legal links (`PRIVACY`, `SECURITY`, `LICENSE`) resolve without `404`.
- [ ] Night HUD / Daylight contrast remains readable on mobile brightness and `prefers-reduced-motion: reduce`.
- [ ] Run keyboard-only tab pass from skip link through footer (see [a11y-checklist.md](a11y-checklist.md)).

## 6. Post-Check Sign-Off

- [ ] Record deployment commit SHA, verification timestamp (UTC), and any live warnings found.
- [ ] Do not mark checks passed if skipped or blocked by network/CDN propagation; note the exact reason and re-verify after propagation.
