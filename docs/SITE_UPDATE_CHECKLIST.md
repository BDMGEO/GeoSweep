# GeoSweep Website Modernization — Live 52-Item Execution Checklist

> **Historical snapshot.** Current automated site counts are enforced by `python tools/validate_site.py` (see `docs/implementation-status.md`).
>
> **Legend:** `[ ]` Not Started | `[~]` In Progress | `[x]` Completed & Verified | `[!]` Blocked on External Asset

## Phase 1 — P0 Critical Launch, AI, Security & Parity Blockers (7 Items)
- [x] **GSW-001** — Deploy `site/llms.txt`, `tools/build_llms_corpus.py`, and generated `site/llms-full.txt` *(Deployed `site/llms.txt` & `tools/build_llms_corpus.py`; generated `site/llms-full.txt` and 7 `/docs/*.md` mirrors)*
- [!] **GSW-002** — Populate Play App Signing + upload SHA-256 fingerprints in `site/.well-known/assetlinks.json` *(Blocked on external Play Console enrollment: repo owner must verify/replace `sha256_cert_fingerprints` with Play App Signing + upload certificate SHA-256 from Play Console -> Setup -> App signing)*
- [x] **GSW-003** — Unify all canonical/OG/Twitter URLs to `https://geosweep.app/` and verify `privacy/index.html` & `terms/index.html` stubs *(Verified 0 non-`geosweep.app` canonical/OG/Twitter URLs across all 24 HTML files and verified both redirect stubs)*
- [x] **GSW-004** — Reconcile cross-page specs (`MapLibre 11.8.0`, `Car App 1.7.0`, `targetSdk 36`, `STALE >= 10 min` in `app.js` & `radar-playback.html`, zero `RoutingInfo` claims) *(Updated `site/app.js` and `site/docs/radar-playback.html` to `>= 10 min`)*
- [x] **GSW-023** — Deploy `site/_headers` and add strict CSP `<meta>` tag to all HTML `<head>` blocks *(Deployed `site/_headers` and added CSP `<meta>` to all 22 content HTML files)*
- [x] **GSW-024** — Route primary hero & `/open/` CTAs to `beta.html` (replacing raw `mailto:`) with APK SHA-256 verification commands *(Verified `index.html` & `open/index.html` primary CTAs route to `beta.html`; added both `play` and `sideload` APK verification commands in `site/beta.html`)*
- [x] **GSW-038** — Integrate `play` vs. `sideload` (`ENFORCE_CAR_PARK_GATE`) flavor matrix & Android Auto *Unknown sources* guide into `beta.html` & `docs/android-auto-and-offline.html` *(Added `#distribution-flavors` matrix to `site/beta.html` and `site/docs/android-auto-and-offline.html`)*

## Phase 2 — P1 Documentation Parity, Science, AI/GEO, Interactive Core & CI (18 Items)
- [x] **GSW-005** — Deploy updated `site/robots.txt`, generate `/docs/*.md` mirrors, and add `<link rel="alternate" type="text/markdown">` to all `docs/*.html` *(Deployed `site/robots.txt`, generated 10 `/docs/*.md` mirrors, added `<link rel="alternate" type="text/markdown">` to all 10 `docs/*.html`)*
- [x] **GSW-006** — Add `DataCatalog` JSON-LD (`catalog.html`), `HowTo` JSON-LD (`beta.html`, `docs/self-hosting.html`), `TechArticle`/`BreadcrumbList` on new docs, and `<lastmod>` in `sitemap.xml` *(Added JSON-LD schemas and updated `site/sitemap.xml` with `<lastmod>2026-12-09</lastmod>` across all 25 URLs)*
- [x] **GSW-007** — Deploy `site/docs/diagnostics-and-recovery.html` and add to sidebar navigation across all `docs/*.html` *(Deployed `site/docs/diagnostics-and-recovery.html` and updated `<aside class="doc-nav">` across all 10 docs pages)*
- [x] **GSW-008** — Ensure `docs/widget-and-hud.html` & `privacy.html` cover CUD palette, FTUE/Denied-GPS, and `.geojsonl` drive tracks in full detail *(Added `#ftue-and-drive-tracks` to `site/docs/widget-and-hud.html`; verified `site/privacy.html` covers all 3)*
- [x] **GSW-009** — Deploy `site/docs/portable-config.html` and merge offline storage quotas table into `docs/android-auto-and-offline.html` *(Deployed `site/docs/portable-config.html` and merged `#offline-quotas` table into `site/docs/android-auto-and-offline.html`)*
- [x] **GSW-010** — Document or scaffold Astro + Tailwind CSS layout consolidation plan (eliminating 15-page navbar/footer duplication) *(Documented in `tools/ASTRO_MIGRATION_PLAN.md`)*
- [x] **GSW-011** — Integrate lazy-loaded `site/hero-map.js` interactive MapLibre GL JS radar hero into `index.html` *(Deployed `site/hero-map.js` and wired `#hero-maplibre-stage` + `#launch-live-radar-btn` in `site/index.html`)*
- [!] **GSW-012** — Replace debug/IOException screenshots (`06`, `07`, `14`, `15`) and add real Android Auto DHU & Glance widget captures *(Blocked on physical hardware capture: repo owner must record clean release screenshots on device + real Android Auto DHU 1280x720 and Glance widget captures)*
- [x] **GSW-025** — Pin exact CDN versions and add Subresource Integrity (`integrity` + `crossorigin="anonymous"`) to external scripts *(Pinned `maplibre-gl@4.7.1` CSS & JS in `site/hero-map.js` with verified `sha384-...` SRI hashes and `crossOrigin="anonymous"`)*
- [x] **GSW-026** — Wire Imperial (`mi`) / Metric (`km`) toggle in hero/OGC demos & highlight global/non-CONUS feeds *(Wired `#unit-toggle-btn` in `site/index.html` + `site/hero-map.js` and highlighted GOES-East and MSC GeoMet global feeds in `#ogc`)*
- [x] **GSW-027** — Upgrade screenshot gallery to AVIF/WebP `<picture>` elements with explicit `width`/`height`, `decoding="async"`, and `fetchpriority="high"` on LCP *(Generated 16 `.webp` screenshots in `site/assets/screenshots/` and upgraded `site/index.html` gallery to `<picture>` with `decoding="async"`, explicit dimensions, and `fetchpriority="high"` on LCP)*
- [x] **GSW-028** — Deploy `.github/workflows/site-ci.yml` *(Deployed `.github/workflows/site-ci.yml`)*
- [x] **GSW-029** — Wire `site/snippets/open-intent-deeplink.js` into `site/open/index.html` for Android `intent://` deep-linking *(Copied `site/open/open-intent-deeplink.js` and wired `#open-in-app-btn` + `#deep-link-status` in `site/open/index.html`)*
- [x] **GSW-039** — Deploy `site/docs/science-and-accuracy.html` and link from `docs/radar-playback.html` and `llms.txt` *(Deployed `site/docs/science-and-accuracy.html` and linked from `site/docs/radar-playback.html` and `site/llms.txt`)*
- [x] **GSW-040** — Verify `_headers` CDN `Cache-Control` rules and HTTP `429` tile-error circuit breaker in `hero-map.js` *(Verified immutable `/assets/*` and `/schemas/*` `Cache-Control` in `site/_headers` and `status === 429` / `tileErrors >= 5` circuit breaker in `site/hero-map.js`)*
- [x] **GSW-041** — Add `aria-live="polite"` screen-reader announcements to the 72-frame scrubber, surface switcher, and copy buttons in `index.html` & `app.js` *(Added `#hud-sr-announcer` in `site/index.html` and `announceHud()` in `site/app.js`)*
- [!] **GSW-044** — Add self-hosted muted `<video>` (WebM/MP4 + WebVTT captions) to `index.html` *(Blocked on video recording: repo owner must supply a 30s WebM/MP4 demo video + `.vtt` caption track)*
- [x] **GSW-046** — Replace any "license undecided" copy with **PolyForm Noncommercial 1.0.0** summary in `notices.html`, `about.html`, and `press-kit.html` *(Verified 0 `"license undecided"` matches and PolyForm Noncommercial 1.0.0 summaries across `notices.html`, `about.html`, and `press-kit.html`)*

## Phase 3 — P2 Interactive Tools, Accessibility, Offline PWA & Trust (18 Items)
- [x] **GSW-013** — Upgrade `#ogc` into interactive OGC/EDR Query Builder with live URL preview and client-side QR generator *(Added `#ogc-builder-base`, `#ogc-builder-collection`, `#ogc-builder-coords`, and `#ogc-qr-btn` PortableConfig v1 JSON generator in `site/index.html` + `site/app.js`)*
- [x] **GSW-014** — Add static Pagefind (`Cmd+K`) docs search and verify copy buttons on all `docs/` code blocks *(Added `Cmd/Ctrl+K` & `#docs-search-btn` modal search across all 10 docs pages in `site/app.js` and verified `.code-copy-btn`)*
- [x] **GSW-015** — Verify accessible `<dialog>` lightbox and add Classic NEXRAD vs. Colorblind (CUD) visual comparator *(Verified `<dialog>` lightbox in `site/app.js` and added `#cud-compare-toggle` comparator in `site/index.html`)*
- [x] **GSW-016** — Verify `[data-theme="day"]` WCAG AA contrast (`>= 4.5:1`) on all pills/badges and wire `#theme-toggle` + `app.js` on `open/index.html` *(Verified `#065F46` Daylight badge contrast in `site/styles.css` and wired `../app.js` in `site/open/index.html`)*
- [x] **GSW-017** — Confirm `.doc-article section` padding fix and compact mobile drawer `< 880px` *(Verified in `site/styles.css`)*
- [x] **GSW-018** — Deploy `site/status.html` and verify `.well-known/security.txt` (RFC 9116) *(Deployed `site/status.html` and verified `site/.well-known/security.txt`)*
- [x] **GSW-019** — Scrub internal emulator QA logs (`emulator-5554`, `AndroidAutoStubPrebuilt`) and `OLED flagships` copy from consumer pages *(Verified 0 occurrences across `site/`)*
- [x] **GSW-030** — Deploy `site/sw.js` and register it in `app.js` for offline-first docs caching *(Deployed `site/sw.js` and registered via `navigator.serviceWorker.register` in `site/app.js`)*
- [x] **GSW-031** — Deploy `site/changelog.xml` and add `<link rel="alternate" type="application/atom+xml" href="./changelog.xml">` *(Deployed `site/changelog.xml` and added `<link rel="alternate" type="application/atom+xml">` across all 26 content HTML pages)*
- [x] **GSW-032** — Verify Playwright zero-cookie / zero-third-party-tracker check in `.github/workflows/site-ci.yml` *(Verified Playwright `cookies.length === 0` step in `.github/workflows/site-ci.yml`)*
- [x] **GSW-033** — Confirm explicit upstream attribution & fair-use compliance block (OSM, OpenFreeMap, VersaTiles, IEM, NOAA, NASA) on `catalog.html` & `notices.html` *(Added explicit attribution & fair-use block on `site/catalog.html` and verified `site/notices.html`)*
- [x] **GSW-034** — Add non-CONUS quick-test callout on `beta.html` & `support.html` and `hreflang="en"` scaffolding *(Added "Testing Outside CONUS?" callouts to `site/beta.html` & `site/support.html` and `<link rel="alternate" hreflang="en">` across all 26 content HTML pages)*
- [x] **GSW-042** — Merge `@media (forced-colors: active)` and `@media (prefers-reduced-transparency: reduce)` from `accessibility-and-print.css` into `styles.css` *(Merged into `site/styles.css`)*
- [x] **GSW-043** — Deploy `site/assets/icons.svg` and replace duplicated inline 32 px navbar SVGs with `<use href="...#geosweep-mark-v2">` *(Deployed `site/assets/icons.svg` and consolidated all 26 content HTML pages onto `<use href="...assets/icons.svg#geosweep-mark-v2">`)*
- [x] **GSW-045** — Add Coolwalk Split-Screen Coexistence diagram (Google Maps/Waze + GeoSweep) to `index.html` & `features.html` *(Added inline SVG Coolwalk coexistence diagrams to `site/index.html` and `site/features.html`)*
- [x] **GSW-047** — Integrate `site/snippets/redacted-log-inspector.html` into `site/support.html` *(Integrated `#log-inspector` into `site/support.html` with CSP-compliant handler in `site/app.js`)*
- [x] **GSW-049** — Generate tailored 1200×630 Open Graph cards per core page (`features`, `catalog`, `compare`, `beta`, `docs`) *(Generated 5 per-page 1200x630 PNGs in `site/og-*.png` and wired `og:image` / `twitter:image`)*
- [x] **GSW-051** — Verify Cloudflare Web Analytics CI guard (exact `1` beacon per content HTML page, zero orphaned comments) *(Verified exact count = 1 on all 26 content HTML pages)*

## Phase 4 — P3 Machine-Readable Schemas, Print & DX Polish (9 Items)
- [x] **GSW-020** — Deploy `site/schemas/portable-config.v1.schema.json` and link from `docs/portable-config.html` and `llms.txt` *(Deployed and linked)*
- [x] **GSW-021** — Confirm 6-band Supercell v2 emblem, `og:image:alt`, and OG/Twitter tags across all pages including legal/notices *(Added OG/Twitter tags to the 3 new docs; verified `og:image:alt` & `twitter:card` on all 26 content HTML pages)*
- [x] **GSW-022** — Verify root-relative `/` assets in `404.html`, delete `CNAME.example` if present, and prune unused CSS *(Verified root-relative `/` assets including `/changelog.xml` in `site/404.html`; `CNAME.example` absent)*
- [x] **GSW-035** — Merge `@media print` rules from `accessibility-and-print.css` into `styles.css` *(Merged into `site/styles.css`)*
- [x] **GSW-036** — Add "Edit this page on GitHub" and "Report a docs issue" footer bar to every `docs/*.html` article *(Added `.doc-edit-bar` to all 10 `site/docs/*.html` pages)*
- [x] **GSW-037** — Add GitHub Discussions / community feedback links to `beta.html`, `support.html`, and `about.html` *(Added GitHub Discussions links to all 3 pages)*
- [x] **GSW-048** — Document quarterly SPF/DKIM/DMARC verification check for `support@geosweep.app` & `security@geosweep.app` in `security.html` *(Added Section 6 email authentication runbook to `site/security.html`)*
- [x] **GSW-050** — Deploy `tools/build_press_kit_manifest.py` + `site/press-kit.json` so `press-kit.html` displays accurate ZIP size and SHA-256 *(Deployed, executed, and updated `site/press-kit.html` with `4.19 MB`, exact SHA-256, and `./press-kit.json` link)*
- [x] **GSW-052** — Verify all primary download/beta CTAs route cleanly through `beta.html` for cookie-free Cloudflare funnel tracking *(Verified primary CTAs on `index.html` and `open/index.html` route through `beta.html`)*
