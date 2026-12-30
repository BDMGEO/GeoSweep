# GeoSweep — Web Security, CSP & Zero-Cookie Judgment Guardrail

> **Enforced by `tools/checks/validate_site.py`, `tools/checks/check_contrast.py`, and `tools/checks/validate_repo_policy.py`:** Required files, zero inline executable `<script>`, CSP/`_headers` checks, exact-1 Cloudflare beacon (`b8aab094006b4e148442457b24854258`), `https://geosweep.app/` canonicals, sitemap/links, banned/stale terms, and CSS WCAG AA contrast. Run `python tools/builders/build_llms_corpus.py` after docs edits.

## Scope Boundary
Modify files **only** under `site/`, `tools/`, and `.github/workflows/deploy-pages.yml` / `.github/workflows/android-ci.yml` when working on web tasks.

## Judgment Rules Not Fully Checked Statically
- **Zero-Cookie Guarantee:** Never embed YouTube `<iframe>` players, ad pixels, tracking font CDNs, or cookie-writing scripts. Confirm `ctx.cookies().length === 0` during browser verification.
- **Safe Client-Side Utilities:**
  - `site/open/index.html`: validate `lat`, `lon`, and `preset` with strict allowlist regex before building `intent://geosweep.app/open...`; reject credentials/userinfo.
  - `support.html`: keep the diagnostic log scrubber 100% client-side in memory (zero network transmission), redacting `Authorization`, `X-API-Key`, and query-string secrets.
- **Theme Persistence & 404 Routing:** Every content page (including `site/open/index.html`) loads `app.js` and `#theme-toggle`. `site/404.html` must use root-relative `/` paths so broken nested URLs still render styled.
- **Offline PWA (`site/sw.js`):** Cache only same-origin `GET` requests for core assets/docs; prune old caches on `activate`; never cache telemetry.
- **No Fabricated Fingerprints:** `site/.well-known/assetlinks.json` must contain only real release keystore SHA-256 fingerprints.
