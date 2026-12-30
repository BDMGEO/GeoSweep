# GeoSweep Cost & Scaling Runbook (v1.0–v1.1)

This runbook documents infrastructure cost-scaling thresholds for **GeoSweep** (`app.geosweep`) and separates **v1.0 shipping capabilities** from **v1.1 differentiator roadmap items**.

---

## 1. v1.0 Baseline vs. v1.1 Differentiator Roadmap

**Authority boundary:** Only features verified in [`implementation-status.md`](../implementation-status.md) belong in v1.0 store listings and marketing copy. The v1.1 differentiators below are roadmap proposals only and must **not** be advertised as active v1.0 features:

| Capability | Target Version | Engineering & Cost Considerations |
| :--- | :---: | :--- |
| **OGC API - Tiles (`WebMercatorQuad` `{z}/{y}/{x}`), OGC API - EDR (`POINT(lon lat)`, `f=json`), IEM N0Q 6h playback, Glance Widget, Passive Android Auto** | **v1.0** | Zero GeoSweep-hosted backend required at launch if pointing to public/user-configured endpoints; optional Cloudflare Worker EDR bridge if needed for reliable default Identify. |
| **PMTiles (`pmtiles://`)** | **v1.1 (Roadmap)** | Requires MapLibre `pmtiles://` version validation, local storage/eviction limits, and Cloudflare R2 object hosting for self-hosted basemap archives. |
| **GeoRecipe Shareable Presets (`geosweep://preset`)** | **v1.1 (Roadmap)** | Requires strict schema versioning, origin/URL validation, credential-parameter stripping, and user import confirmation UI. |
| **OGC API - EDR `/corridor` & 4D (`z` / `datetime`)** | **v1.1 (Roadmap)** | Requires compatible upstream EDR provider validation (`LINESTRING(lon lat, ...)`, width units, vertical `z` levels) before enabling in UI. |
| **Local Hazard Polygon Geofencing & Multi-Layer Sync / Swipe Curtain** | **v1.1 (Roadmap)** | Requires edge-distance geometry (not nearest-vertex only), antimeridian handling, expiry/staleness checks, and bounded VRAM preloading. |

---

## 2. Infrastructure Cost & Traffic Scaling Tiers

GeoSweep is designed to launch with near-zero recurring backend cost while preserving explicit traffic triggers so viral spikes (e.g., `Show HN`, `r/AndroidAuto`, severe-weather events) do not hit free-tier rate limits or surprise bills.

| Tier | Traffic Trigger Threshold | Infrastructure Stack & Action | Estimated Cost |
| :--- | :--- | :--- | :--- |
| **Tier 0 (Launch / Indie)** | `< 70,000` EDR requests/day and `< 10,000` widget refreshes/day | GitHub Pages (`geosweep.app` static site, Privacy, Terms, App Links) + Cloudflare DNS / Registrar + OpenFreeMap primary / VersaTiles failover basemaps + optional Cloudflare Worker Free Tier (100k req/day cap) for NWS-to-EDR bridge | **`$0/mo`** (+ `~$8–$14/yr` domain registration) |
| **Tier 1 (Hardened Small-Scale)** | `>= 70,000` EDR requests/day **or** `> 10,000` widget refreshes/day | Upgrade Cloudflare Workers Paid (`$5/mo` for 10M requests) with aggressive edge caching (`Cache-Control` 60–300 s); deploy self-hosted Protomaps `.pmtiles` basemap archive on Cloudflare R2 (`$0.015/GB` storage, zero egress fees) to eliminate external widget/basemap tile rate-limit risk | **`~$5–$10/mo`** |
| **Tier 2 (Commercial / Pro Tier)** | Monetization / Pro tier launch, enterprise OGC relay, or SLA commitments | Form LLC, migrate Google Play Developer account to Organization (D-U-N-S), enable commercial tile/EDR SLA or dedicated `pygeoapi` container hosting with WAF & monitoring | **`$20–$30+/mo`** (+ state LLC filing fees) |

---

## 3. Cost-Control & Fair-Use Guardrails in the Client

1. **Client-Side Rate-Limit Protection**. `FairUseBackoffInterceptor` honors `Retry-After` on HTTP `429`, `502`, and `503`. See [tile request handling](../architecture.md#temporal-playback-and-tile-requests) for cooldown and cache behavior.
2. **Bounded Offline & Disk Caches:** `OfflineCacheLimits` caps offline downloads at **8 regions**, **256 MiB**, and **20,000 estimated tiles**, while OkHttp uses a bounded **250 MiB** tile disk cache (`SharedOkHttpFactory`).
3. **Ephemeral vs. Persistent Policy:** Dynamic radar and EDR feeds remain `REALTIME_NETWORK_ONLY` so users never cache and re-poll obsolete storm frames across offline regions.
4. **Widget Refresh Discipline:** `WidgetSnapshotWorker` uses periodic updates with `NetworkType.CONNECTED` constraints so offline devices do not wake up or queue futile tile requests.
