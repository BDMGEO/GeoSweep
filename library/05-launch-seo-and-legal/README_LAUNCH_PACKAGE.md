# GeoSweep — Launch, SEO, Editorial, & Play Compliance Package

This folder is the complete editorial, discoverability (ASO/SEO), multi-channel launch, legal, and Google Play 2026–2027 compliance package for **GeoSweep** (`app.geosweep` / `https://geosweep.app`). Every document is written to be implemented directly without rewriting.

---

## 1. Package Inventory

| File | Purpose | Primary Owner / Consumer |
| :--- | :--- | :--- |
| **`01_EDITORIAL_STYLE_GUIDE.md`** | Brand voice, tone pillars, capitalization, technical glossary, banned Play trigger words, and in-app UI microcopy standards across Phone, Android Auto, and Glance Widget. | Product / Engineering / Coding Agents |
| **`02_MESSAGING_AND_TALKING_POINTS.md`** | Core value propositions, 25/50/150-word boilerplates, audience messaging matrix (Meteorologists, GIS/Self-Hosters, Android Auto Drivers), and objection-handling Q&A. | Marketing / Community / Press |
| **`03_GOOGLE_PLAY_ASO_AND_STORE_PACK.md`** | 30-char title options, 80-char short descriptions, non-duplicated 4,000-char full description, 5 Play tags, 6-frame screenshot captions + alt text, release notes template, and Custom Store Listing blueprints. | Google Play Console |
| **`04_WEB_SEO_AND_METADATA_PACK.md`** | Keyword cluster map, page meta templates, Open Graph / X Card tags, `JSON-LD` (`MobileApplication` + `FAQPage`) schema, `/.well-known/assetlinks.json` guide, `.app` HSTS checklist, and 5 SEO content pillar outlines. | `geosweep.app` Web / Docs |
| **`05_MULTI_CHANNEL_LAUNCH_POSTS_AND_PRESS_KIT.md`** | Platform-native launch drafts (Show HN, LinkedIn, 5-part X/Bluesky/Mastodon thread, `r/gis`, `r/meteorology`, `r/AndroidAuto`, `r/selfhosted`), GitHub Release Notes, 1-page Fact Sheet, and FAQ Bank. | Launch / Community Distribution |
| **`06_GOOGLE_PLAY_COMPLIANCE_AND_CLOSED_TESTING.md`** | Android 16 (API 36) Gradle migration checklist, Jan 27, 2027 `ACCESS_FINE_LOCATION` Play declaration template, 12-tester / 14-day Closed Testing kit + feedback survey + Production questionnaire, Trader Status & `.aab` guide, and Android Auto Form Factor opt-in + DHU review video guide. | Release Engineering / Play Console |
| **`07_PRIVACY_POLICY.md`** | Ready-to-host Privacy Policy (`https://geosweep.app/privacy`) mapped 1:1 to Google Play Data Safety declarations. | Legal / Play Console / Web |
| **`08_TERMS_OF_USE_AND_SAFETY_DISCLAIMER.md`** | Ready-to-host Terms of Use (`https://geosweep.app/terms`), driving-safety disclaimer, meteorological latency disclaimer, and in-app first-run safety modal copy. | Legal / In-App Onboarding |
| **`09_THIRD_PARTY_NOTICES.md`** | Open-source attribution and license notices (MapLibre Native BSD-2-Clause, OkHttp, AndroidX/Compose/Glance/Car App Library, Coil, OGC & basemap attributions). | In-App About Screen / Repo |
| **`10_PROTOCOL_COMPATIBILITY_AND_ROADMAP.md`** | Source-reconciled current protocol support, capability claim boundaries, differentiator proposals, and unresolved product policy decisions. | Engineering / Product / Launch Copy |
| **Web, Social, & Favicon Assets** | Generator script lives in [`library/04-website-and-github-pages/`](../04-website-and-github-pages/README.md) (`generate_web_and_social_graphics.py`). Social banners (`github-social-preview-1280x640.png`, `social-header-banner-1500x500.png`) live in this folder. Live `og-image-1200x630.png`, favicons, PWA icons, `site.webmanifest`, `.well-known/assetlinks.json`, and `<head>` metadata live in [`site/`](../../site/). | Web / GitHub / Social Profiles |

---

## 2. Recommended Implementation Order

Before using feature descriptions or protocol claims in the materials below, reconcile them with [`10_PROTOCOL_COMPATIBILITY_AND_ROADMAP.md`](10_PROTOCOL_COMPATIBILITY_AND_ROADMAP.md) and the current app verification record. Proposed features and storyboard frames are not proof of implementation.

1. **Before Final Android Build (Engineering):**
   - Apply **Section 1 of `06_GOOGLE_PLAY_COMPLIANCE_AND_CLOSED_TESTING.md`**: bump `compileSdk = 36` and `targetSdk = 36` in `app/build.gradle.kts`, configure `bundleRelease` signing, and verify `POST_NOTIFICATIONS` + two-step background location flow.
   - Adopt the UI microcopy strings from **`01_EDITORIAL_STYLE_GUIDE.md`** (offline badge, stale-data lag badge, `CarToast` phrasing) and wire the first-run driving/weather safety notice from **`08_TERMS_OF_USE_AND_SAFETY_DISCLAIMER.md`** and open-source notices from **`09_THIRD_PARTY_NOTICES.md`** into the in-app About screen.
2. **Web & Domain Setup (`geosweep.app`):**
   - The live static site is maintained in [`site/`](../../site/) and deployed via [`.github/workflows/deploy-pages.yml`](../../.github/workflows/deploy-pages.yml) (HTTPS/HSTS mandatory on `.app` TLDs).
   - Live `<head>` tags, favicons, `site.webmanifest`, `og-image-1200x630.png`, `privacy.html`, `terms.html`, and `.well-known/assetlinks.json` (single local release keystore SHA-256 fingerprint for the sideload-only track) are hosted directly from `site/`.
   - Validate changes with `python tools/checks/validate_site.py`, `python tools/checks/check_contrast.py`, and `python tools/checks/validate_repo_policy.py`.
3. **Google Play Console Submission:**
   - Complete Trader Status declaration and opt in to the **Android Auto** form factor.
   - Paste store metadata from **`03_GOOGLE_PLAY_ASO_AND_STORE_PACK.md`** and the `ACCESS_FINE_LOCATION` justification from **`06_GOOGLE_PLAY_COMPLIANCE_AND_CLOSED_TESTING.md`**.
   - Upload signed `.aab` (`./gradlew bundleRelease`), capture generic emulator screenshots + short DHU Android Auto demo video, and run the 12-tester / 14-day closed test (if on a personal Play account created after Nov 13, 2023).
4. **Public / Community Launch:**
   - Upload `github-social-preview-1280x640.png` to your GitHub repo settings and `social-header-banner-1500x500.png` to social profiles.
   - Publish platform-native launch posts from **`05_MULTI_CHANNEL_LAUNCH_POSTS_AND_PRESS_KIT.md`** and schedule the 5 technical SEO articles from **`04_WEB_SEO_AND_METADATA_PACK.md`**.
