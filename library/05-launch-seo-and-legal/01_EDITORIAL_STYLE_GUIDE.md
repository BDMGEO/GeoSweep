# GeoSweep — Editorial Style Guide (Voice, Tone, Terminology, & UI Microcopy)

## 1. Brand Voice & Tone Pillars
GeoSweep is an **instrument-grade geospatial HUD** built by a geographer and software engineer. Every word in the app, store listing, website, and documentation should sound like a reliable scientific instrument—not a consumer ad-driven weather app.

| Pillar | What It Sounds Like | What It Avoids |
| :--- | :--- | :--- |
| **Instrument-Grade** | Precise, calm, factual, specific (`"6-hour radar playback with 10-minute frames"`, `"1 mi, 2.5 mi, and 5 mi geodesic rings"`). | Hype, exclamation-heavy marketing (`"Amazing!"`, `"Revolutionary!"`, `"Ultimate weather experience!"`). |
| **Standards-First** | Uses accurate open-geospatial terminology (`OGC API - Tiles`, `OGC API - EDR`, `CoverageJSON`, `WebMercatorQuad`, `CRS84`) without gatekeeping. | Vague buzzwords (`"AI-powered weather magic"`, `"proprietary cloud engine"`). |
| **Driver-Conscious** | Short, scannable, high-contrast labels readable in under 2 seconds on a vehicle head unit or compact phone screen. | Dense paragraphs, multi-clause error dialogs, or cluttered menus. |
| **Transparent & Private** | Direct about data latency, offline limitations, and on-device location usage. | Hidden caveats, inflated accuracy promises, or vague privacy legalese. |

---

## 2. Capitalization, Spelling, & Technical Glossary

| Term | Correct Form | Incorrect Forms (Never Use) | Usage Notes |
| :--- | :--- | :--- | :--- |
| **Brand Name** | `GeoSweep` | `Geosweep`, `Geo Sweep`, `GEOSWEEP` (in prose) | Always camelCase, one word. |
| **Domain** | `geosweep.app` | `GeoSweep.app` (in URLs) | Lowercase in links and technical docs. |
| **Android Package** | `app.geosweep` | `app.GeoSweep` | Strictly lowercase. |
| **OGC Tile Standard** | `OGC API - Tiles` | `OGC Tiles API`, `OGC-API Tiles` | Match official OGC naming with spaced hyphen. |
| **OGC Telemetry Standard** | `OGC API - EDR` (or `OGC API - Environmental Data Retrieval` on first mention) | `EDR API`, `OGC-EDR` | Spell out on first mention in long-form docs/store copy. |
| **Tile Matrix Set** | `WebMercatorQuad` (`EPSG:3857`) | `Web Mercator Quad` | Keep code-accurate casing in technical copy. |
| **Coordinate Reference** | `CRS84` (`POINT(lon lat)`) | `CRS-84`, `POINT(lat lon)` | Always show longitude first in WKT examples. |
| **Payload Format** | `CoverageJSON` | `Coverage JSON`, `CovJSON` | Official OGC/W3C casing. |
| **Map Engine** | `MapLibre Native` | `Maplibre`, `Map Libre` | Capitalize `M` and `L`. |
| **Car Platform** | `Android Auto` | `AndroidAuto`, `Android auto` | Two words, title case. |
| **Range Rings** | `1 mi, 2.5 mi, and 5 mi` | `1, 2 1/2, 5 MI` | Use decimal `2.5` and lowercase `mi` (or `km` when Metric is selected). |
| **Temporal Window** | `6-hour` (adjective), `6 hours` (noun), `-6h → Now` (UI axis) | `6 hr.`, `six-hr` | Hyphenate compound adjective (`6-hour playback`). |
| **Oxford Comma (Serial Comma)** | `A, B, and C` / `A, B, & C` | `A, B and C` / `A, B & C` | Always include the Oxford comma in series of three or more items across docs, UI, web, and graphics. |

---

## 3. Banned Words & Google Play Policy Triggers
Never use the following in your Google Play title, short description, long description, or screenshot captions (they violate Google Play's Metadata Policy or undermine scientific credibility):
* **Superlatives & Ranking Claims:** `#1`, `Best`, `Top`, `Leading`, `Most Accurate`, `Unbeatable`
* **Promotional / Pricing Triggers:** `Free`, `No Cost`, `Download Now`, `Sale`, `Limited Time`
* **Hyperbolic Buzzwords:** `Revolutionary`, `Game-Changing`, `AI-Powered`, `Next-Gen`, `Guaranteed`
* **All-Caps Shouting:** Avoid full-sentence ALL CAPS (reserve uppercase strictly for short status badges like `LIVE`, `STALE`, `GPS`, `VPN`, `OGC`, `EDR`).

---

## 4. In-App UI Microcopy Standards

### 4A. Status Badges & HUD Pills (Max 1–3 Words)
| State | Exact UI Copy | Visual Token |
| :--- | :--- | :--- |
| Active real-time frame | `LIVE` | `StatusLiveGreen` (`#10B981`) |
| Upstream feed lagging > 25 min | `STALE (-32m)` | `StatusStaleAmber` (`#F59E0B`) |
| Offline with cached basemap | `Offline • Cached` | `SweepTextSecondary` / Amber dot |
| Metered cellular guard active | `5G • Metered` | `StatusStaleAmber` |
| Active VPN / Tailscale route | `VPN • 42 ms` | `SweepCyan400` (`#38BDF8`) |
| Heading source active | `GPS` or `CMP` | Compact pill next to compass button |

### 4B. Android Auto `NavigationTemplate` & `CarToast` Copy (Readable in < 2 Seconds)
* **Info Strip (Normal):** `Radar 2:40 PM • 5G`
* **Info Strip (Offline):** `Offline • Cached Map`
* **Info Strip (Stale Feed):** `Radar Stale (-35m)`
* **ActionStrip Buttons:** `Identify`, `Play 6h` / `Pause`, `Recenter`
* **Threshold Alert `CarToast`:** `Heavy Precip Ahead • 52 dBZ` (never more than 5 words)

### 4C. Error & Empty States (Actionable, Calm, Never Blaming)
* **EDR Query Timeout:** `"EDR server timed out. Tap to retry."`
* **No Data at Tapped Point:** `"No observations reported at this location."`
* **Offline EDR Attempt:** `"Offline — EDR point identify requires network access."`
* **Invalid OGC Server URL:** `"Could not reach /collections. Check the URL and auth headers."`
* **Missing Location Permission:** `"Enable location to show your position, heading arrow, and 1 / 2.5 / 5 mi range rings."`

---

## 5. Pre-Publish Writing Review Checklist
1. Is `GeoSweep` capitalized consistently across every heading, paragraph, and alt-text string?
2. Are coordinates, timestamps, and units formatted cleanly (`39.0707, -75.5602`, `Dec 5 • 2:40 PM`, `mph` / `°F` or `m/s` / `°C`)?
3. Does every sentence state a concrete capability rather than florid adjectives?
4. Are all Google Play policy trigger words (`Free`, `Best`, `#1`, `Download now`) absent?
5. Is the driving-safety / weather-latency caveat present wherever public users are invited to install the app?
