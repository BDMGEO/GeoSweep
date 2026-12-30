# GeoSweep — Web SEO, Structured Data, & Technical Metadata Pack (`geosweep.app`)

## 1. Keyword Cluster Map

| Intent Tier | Target Keyword Cluster | Primary Page / Asset |
| :--- | :--- | :--- |
| **Core Head Terms** | `real-time weather radar Android Auto`, `OGC API - Tiles Android app`, `MapLibre radar app`, `Earth observation mobile app` | Home (`https://geosweep.app/`) |
| **Technical Long-Tail** | `OGC API - EDR CoverageJSON viewer Android`, `pygeoapi mobile client`, `WebMercatorQuad offline tile viewer`, `self-hosted weather radar Android` | OGC Setup Guide (`https://geosweep.app/docs/ogc-setup.html`) |
| **Problem / Use-Case** | `weather radar app that works alongside Google Maps Android Auto`, `offline radar basemap rural dead zones`, `Android home screen live radar widget resizable`, `map with 1 2.5 5 mile range rings Android` | Features Page & Blog Articles |

---

## 2. Page-by-Page Meta Tag Templates

| Page URL | `<title>` (50–60 chars) | `<meta name="description">` (140–155 chars) | Primary `<h1>` |
| :--- | :--- | :--- | :--- |
| `https://geosweep.app/` | `GeoSweep — Live Radar, Clouds, & OGC Maps for Android Auto` *(58)* | `Stream real-time weather radar, satellite cloud properties, and open OGC API - Tiles & EDR telemetry across Android, widgets, and Android Auto.` *(142)* | `Real-Time Earth Observation on Phone, Widget, and Dash` |
| `https://geosweep.app/features.html` | `GeoSweep Features — 6-Hour Playback, Range Rings, & Offline` *(59)* | `Explore flicker-free 6-hour radar loops, geodesic 1/2.5/5 mi range rings, offline MapLibre basemaps, and Android Auto coexistence.` *(130)* | `Built for Live Atmospheric & Geospatial Situational Awareness` |
| `https://geosweep.app/docs/ogc-setup.html` | `Connect OGC API - Tiles & EDR to GeoSweep \| Setup Guide` *(55)* | `Step-by-step guide to connecting pygeoapi, NOAA/NWS, IEM, or self-hosted OGC API - Tiles (WebMercatorQuad) and EDR endpoints to GeoSweep.` *(136)* | `Connecting OGC API - Tiles & EDR Servers` |
| `https://geosweep.app/privacy.html` | `Privacy Policy — GeoSweep` *(25)* | `How GeoSweep handles on-device GPS location, encrypted OGC credentials, and zero third-party ad tracking.` *(105)* | `GeoSweep Privacy Policy` |
| `https://geosweep.app/terms.html` | `Terms of Use & Driving Safety — GeoSweep` *(40)* | `Terms of use, driving safety guidelines, and real-time weather/radar latency disclaimers for GeoSweep.` *(102)* | `Terms of Use & Safety Disclaimer` |

---

## 3. Canonical `<head>` HTML, Open Graph, & `JSON-LD`
Live production `<head>` metadata (favicons, PWA manifest, Open Graph `1200×630` tags with `og:image:alt`, X Card `summary_large_image`, strict CSP `<meta>`, and `@graph` JSON-LD) is maintained directly in [`site/`](../../site/) (`site/index.html`, `site/features.html`, `site/docs/*.html`, etc.) and checked by `python tools/checks/validate_site.py`. The earlier standalone `seo-head-snippet.html` prototype has been removed as superseded.

---

## 4. `.app` Domain HSTS & Android App Links (`assetlinks.json`) Checklist
1. **Mandatory HTTPS on `.app`:** The `.app` top-level domain is on the browser HSTS preload list—every URL (`https://geosweep.app/`, `https://geosweep.app/privacy.html`, `https://geosweep.app/.well-known/assetlinks.json`) **must** serve valid TLS/HTTPS.
2. **Maintain `site/.well-known/assetlinks.json`:**
   - For the active GitHub Releases sideload-only track, populate **only** the single local release keystore SHA-256 fingerprint (`keytool -list -v -keystore <release-keystore> -alias <alias>`). Never commit placeholder strings or fabricated fingerprints.
   - Host at `https://geosweep.app/.well-known/assetlinks.json` with `Content-Type: application/json` and HTTP `200 OK` (no redirects). `site/.nojekyll` ensures `.well-known/` is served by GitHub Pages.
   - Verify with: `https://digitalassetlinks.googleapis.com/v1/statements:list?source.web.site=https://geosweep.app&relation=delegate_permission/common.handle_all_urls`

---

## 5. Five High-Value SEO Content Pillars (Organic Discovery)
Publishing these 5 concise technical guides on `geosweep.app/docs/` targets developers, storm trackers, and Android Auto users searching for exact solutions:
1. **"How to Stream Self-Hosted `pygeoapi` OGC API - Tiles to Android Auto"** — Covers `{z}/{y}/{x}` (`WebMercatorQuad`), Tailscale VPN routing, and encrypted Bearer auth.
2. **"Why Most Radar Apps Cancel Google Maps on Android Auto (and How GeoSweep Coexists)"** — Explains `MapWithContentTemplate` (`WEATHER` category) passive viewing without calling `navigationStarted()`.
3. **"Offline MapLibre Basemaps for Rural Storm Tracking"** — Explains separating `OFFLINE_CACHEABLE` basemaps/static layers from `REALTIME_NETWORK_ONLY` radar feeds.
4. **"Querying OGC API - EDR `CoverageJSON` Point Telemetry from Mobile & Car Displays"** — Explains `CRS84` `POINT(lon lat)`, unit conversion, and vertical `z` levels.
5. **"Building Flicker-Free 6-Hour Weather Radar Playback in MapLibre Native"** — Technical deep dive into preloaded `RasterLayer` opacity swapping and stale-feed lag detection.
