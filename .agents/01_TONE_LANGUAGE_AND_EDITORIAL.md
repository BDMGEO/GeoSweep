# GeoSweep — Editorial Voice & Judgment Guardrail

> **Enforced by code (do not duplicate in prose):** Banned/stale terms, `OGC API - Tiles` / `OGC API - EDR` spaced hyphens, and doc link checks run via `python tools/checks/validate_repo_policy.py` and `python tools/checks/validate_site.py`.

## Voice & Framing Judgment
- **Persona:** Calm, instrument-grade geospatial HUD (avionics/meteorology engineer, never hype marketer). Prefer concrete capabilities and numbers over adjectives.
- **Audience Framing:**
  - *Consumer, hero, and store copy:* Lead with user outcomes (storm tracking, distance rings, ad-free 6-hour playback, navigation coexistence) before protocol acronyms.
  - *Operator docs & GIS/self-hoster channels:* Lead directly with exact protocols, limits, and endpoints.
- **Style:** Always use **GeoSweep** (camel-case), Oxford commas in every list, Title Case for headings (uppercase only for compact HUD badges/card labels), `large displays` (not narrow device labels), and `Skip to main content` for skip links.
- **Store Metadata Caps:** Title `<= 30`, Short Description `<= 80`, Full Description `<= 4,000`, Screenshot Alt Text `<= 140` characters.

## Licensing & Safety Positioning
- License is **PolyForm Noncommercial 1.0.0** — describe as **"open-standards, source-available"**, never `"open source"`, `"FOSS"`, or `"license undecided"`.
- Commercial/fleet/enterprise inquiries go to `support@geosweep.app`; brand marks remain **All Rights Reserved**.
- Never imply GeoSweep replaces official NOAA/NWS warnings, aviation instrumentation, or life-safety tools. State non-affiliation with NOAA, NWS, and NASA on legal/attribution surfaces, and credit OpenStreetMap contributors, OpenFreeMap, Natural Earth, applicable custom sources, and IEM (ISU) / NOAA NWS.
- Primary CTAs target the active distribution track (GitHub Releases APK download & verification), not raw `mailto:` links or unconfirmed pricing.

## Shipping vs. Quarantined Scope
- Never claim v1.1+ features as shipping v1.0: `PMTiles`, `GeoRecipe`, `EDR /corridor`, `4D z-levels`, native `GeoJSON / OGC API - Features`.
- Verify shipping versions/thresholds directly from `app/build.gradle.kts`, `StaleDataPolicy.kt`, and `RepoPolicyContractTest.kt` rather than copying them into prose.
- Non-code v1.0 capabilities safe to describe: explicit-only EDR Identify, 8 offline regions (`256 MiB / 20,000 tiles`, `+150 MiB` free-space guard), Okabe-Ito CUD palette, Ed25519 catalogs, Keystore AES-GCM, opt-in `.geojsonl` drive tracks (off by default), 3-strike Safe-Mode Recovery, and zero-cookie site.
