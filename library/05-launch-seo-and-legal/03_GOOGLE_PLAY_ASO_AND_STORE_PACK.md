# GeoSweep — Google Play ASO & Store Listing Pack (2026–2027)

Google Play does **not** use a hidden keyword field. Search indexing relies primarily on the **30-character App Title**, **80-character Short Description**, **4,000-character Full Description**, and **Category + up to 5 Store Tags**.

---

## 1. App Title Options (Strict 30-Character Limit)

| Option | Exact String | Char Count | Target Search Intent |
| :--- | :--- | :---: | :--- |
| **#1 Recommended** | `GeoSweep: Live Radar & OGC Map` | **30 / 30** | Captures both general radar searches and technical OGC searches. |
| **#2 Weather-First** | `GeoSweep: Radar & Cloud Maps` | **28 / 30** | Cleanest plain-English title for storm trackers and drivers. |
| **#3 Auto-First** | `GeoSweep: Radar for Auto & Map` | **30 / 30** | Maximizes ranking for `"radar Android Auto"` queries. |
| **#4 Minimal Brand** | `GeoSweep` | **8 / 30** | Cleanest brand look, but leaves 22 high-weight search characters unused. |

---

## 2. Short Description Options (Strict 80-Character Limit)
*(Rule: Do NOT duplicate this exact sentence verbatim inside the Full Description.)*

* **Primary (77 / 80 chars):**
  `Live radar, cloud, & Earth observation maps for phone, widget, & Android Auto`
* **Alternate A (76 / 80 chars):**
  `Live OGC radar, satellite, & cloud maps on your phone, widget, & car display`
* **Alternate B (77 / 80 chars):**
  `6-hour radar playback, OGC API Tiles & EDR telemetry on Android & Android Auto`

---

## 3. Full Description (Google Play — Ready to Paste, Zero Duplication)
*(Approx. 2,550 characters — well within the 4,000-character limit, policy-clean, and naturally structured around high-intent keywords.)*

```text
GeoSweep brings open-standards weather radar, satellite cloud properties, and environmental telemetry to your smartphone, home screen, and vehicle dashboard.

Powered by MapLibre Native and built directly on OGC API - Tiles and OGC API - Environmental Data Retrieval (EDR), GeoSweep gives meteorologists, storm trackers, GIS developers, and data-minded drivers direct access to live Earth observation layers—without ad trackers or locked-in weather silos.

STREAM OPEN GEOSPATIAL FEEDS
• Connect to public, agency, or self-hosted OGC API - Tiles endpoints (WebMercatorQuad) to overlay weather radar, satellite cloud composites, radiation properties, and custom vector or raster layers.
• Discover available layers dynamically via /collections with adjustable opacity and z-ordering.
• Store optional API keys or Bearer tokens securely on-device using Android Keystore.

6-HOUR TEMPORAL PLAYBACK
• Animate radar reflectivity, storm cells, and cloud decks over the past 6 hours with flicker-free layer transitions.
• Read frame timing at a glance using the bottom-left date stamp and moving-dot timeline chart (-6h to Now).
• Spot upstream feed delays immediately with automatic STALE lag warnings.

TAP-TO-IDENTIFY OGC EDR TELEMETRY
• Tap any point on the map—or press Identify on Android Auto—to query live CoverageJSON environmental values including temperature, wind, precipitation, and vertical levels.
• Toggle effortlessly between Imperial and Metric units.

DESIGNED FOR ANDROID AUTO
• View live geospatial overlays on your head unit using the Android for Cars Navigation template.
• Runs passively alongside Google Maps or Waze so checking radar never cancels your active turn-by-turn route.
• Supports Coolwalk split-screen resizing, pan/zoom controls, and automatic Day/Night basemap switching.

PRECISION LOCATION & GEODESIC RANGE RINGS
• Track your live position with a blue location dot and directional heading arrow that fuses device compass orientation (when stationary) with GPS travel course (when driving).
• Judge storm proximity accurately at any zoom level with true geodesic concentric rings at 1 mi, 2.5 mi, and 5 mi.

OFFLINE MAPS & INTERACTIVE HOME-SCREEN WIDGET
• Pre-download basemaps and static OGC reference layers by viewport and zoom range to stay oriented through rural cellular dead zones.
• Place a resizable Jetpack Glance map widget of any grid size on your home screen with pan/zoom buttons, GPS follow toggle, and 1-tap EDR point identify.

DIAGNOSTICS & PORTABILITY
• Inspect active network transport (5G, Wi-Fi, VPN/Tailscale, Offline), HTTP latency, metered-network guardrails, and per-layer cache hit rates.
• Export and import your OGC servers, layer presets, and preferences as portable JSON.

Safety Notice: Never interact with your phone while driving. Radar and satellite feeds may lag real-time conditions and are not a substitute for official government weather warnings.
```

---

## 4. Category, Store Tags, & Contact Metadata
* **Primary Category:** `Weather` *(Alternate: `Maps & Navigation` — `Weather` generally has stronger intent for radar & cloud searches)*
* **Recommended Play Store Tags (Select up to 5):**
  1. `Weather`
  2. `Radar`
  3. `Maps`
  4. `Navigation`
  5. `Tools`
* **Developer Website:** `https://geosweep.app`
* **Support Email:** `support@geosweep.app`
* **Privacy Policy URL:** `https://geosweep.app/privacy`

---

## 5. Screenshot Captions & Accessible Alt-Text Pack
*(Upload 24-bit PNG or JPEG with NO alpha and NO device frames. Capture `1080 × 1920` portrait phone frames and `1920 × 1080` landscape / generic Android Auto DHU frames.)*

| Slot | Surface | Short Overlay Headline (3–5 Words) | Sub-Caption | Play Console Alt Text (< 140 chars) |
| :---: | :--- | :--- | :--- | :--- |
| **1** | Phone (Dark) | **Live Radar & Cloud Maps** | Stream OGC API - Tiles with 1, 2.5 & 5 mi range rings | Dark mode map showing live weather radar over concentric 1, 2.5, and 5 mile range rings with a blue GPS heading arrow. |
| **2** | Android Auto (DHU) | **Radar on Your Dash** | Coexists with Google Maps & Waze navigation | Generic Android Auto display showing GeoSweep live radar overlay with Identify and Play 6h action buttons. |
| **3** | Phone (Playback) | **6-Hour Storm Playback** | Flicker-free loop with -6h to Now timeline | Map playing a 6-hour radar loop with a bottom-left date stamp and moving-dot timeline indicator. |
| **4** | Phone (EDR) | **Tap for Live Telemetry** | Query OGC API - EDR CoverageJSON values anywhere | Phone map with bottom telemetry card displaying live temperature, wind speed, and precipitation from OGC EDR. |
| **5** | Phone Home Screen | **Resizable Live Map Widget** | Pan, zoom, & identify right from your home screen | Android home screen showing a resized GeoSweep live radar widget with directional pan, zoom, and Identify buttons. |
| **6** | Phone (Offline/Stats) | **Offline Maps & Diagnostics** | Cache basemaps and track 5G, VPN, & cache hit rates | Offline map region download sheet and network diagnostics showing active transport, latency, and per-layer cache size. |

---

## 6. Release Notes ("What's New") Template (Max 500 Chars)
```text
GeoSweep v1.0.0 — Initial Release
• Real-time OGC API - Tiles (WebMercatorQuad) radar & cloud overlays
• Flicker-free 6-hour temporal playback with -6h to Now timeline & STALE lag alerts
• OGC API - EDR CoverageJSON point telemetry
• Android Auto passive overlay support (coexists with Google Maps & Waze)
• Blue GPS puck, compass/course heading arrow, & 1 / 2.5 / 5 mi geodesic range rings
• Offline basemap caching & resizable Jetpack Glance home-screen widget
```

---

## 7. Custom Store Listing Concepts (Optional Growth)
Google Play allows keyword- or country-targeted Custom Store Listings:
1. **GIS & Self-Hoster Listing:** Emphasizes `OGC API - Tiles`, `OGC API - EDR`, `pygeoapi`, `MapLibre Native`, `Tailscale/VPN`, and JSON config portability.
2. **Android Auto Storm-Tracker Listing:** Leads with Android Auto DHU screenshot first, highlighting passive coexistence with Google Maps/Waze, 6-hour radar loops, and offline highway maps.
