# Licensing, Monetization, AAOS Boundary & Closed-Testing Plan

## 1. Open-Source vs. Monetization Clarity (Decide Before Launch)
Your launch copy emphasizes open standards, zero trackers, and community presets. State your licensing model explicitly in `README.md`, `LICENSE`, and `geosweep.app`:

| Model | Best If... | Community Reception |
| :--- | :--- | :--- |
| **Apache-2.0 or GPLv3 (Fully Open Source)** | You want maximum trust on `r/gis`, `r/selfhosted`, and Hacker News, plus community PRs for OGC/STAC adapters. Monetize optionally via Play Store paid convenience build or GitHub Sponsors. | Highest trust; zero friction. |
| **Source-Available / Open Core** | You want to keep the core app free & zero-tracker while reserving advanced features (e.g., multi-layer swipe curtain, unlimited offline PMTiles packs, or team GeoRecipe sync) for a one-time Supporter IAP. | Strong if clearly stated upfront on day one. |

**Recommendation:** Publish `:core-ogc` (OGC Tiles/EDR/GeoRecipe parsers) as **Apache-2.0** immediately, and declare the full app license clearly in the README before your Show HN / Reddit launch.

---

## 2. Android Auto vs. Android Automotive OS (AAOS) Boundary
* **v1.0 Scope Decision:** **Strictly Android Auto (Projected)** — phone connected via USB or Wireless Android Auto to a vehicle head unit.
* **Why Defer AAOS ("Google Built-In") to v1.2+:**
  * AAOS requires a separate Play Console form-factor release track and cannot assume a companion phone exists for offline region downloads, QR GeoRecipe scanning, or OGC server URL entry.
  * Deferring AAOS avoids premature review overhead while delivering full value to every S22 Ultra / Pixel driver today.

---

## 3. 14-Day Closed Test Recruiting Plan (Android Auto Focus)
Personal Play Console accounts require **12 opted-in testers for 14 consecutive days**.
* **Target Pool:** Recruit **16–18 testers** (buffer for dropouts), including **at least 5 testers with Android Auto vehicles or willing to run the Desktop Head Unit (DHU)**.
* **Where to Recruit:** `r/AndroidAuto` beta thread, `r/meteorology` / storm-chaser Discords, and `r/selfhosted` / `r/gis` volunteers.
* **Structured Checkpoints:**
  * Day 1: Install + verify live starter catalog + passive coexistence with Google Maps.
  * Day 5: Test 6-hour playback + Coolwalk split-screen + Day/Night auto-switch.
  * Day 10: Test Airplane Mode offline basemap cutover + Glance widget resize on One UI / Pixel Launcher.
  * Day 14: Collect 3-question feedback form for Google Play's Production Access questionnaire.
