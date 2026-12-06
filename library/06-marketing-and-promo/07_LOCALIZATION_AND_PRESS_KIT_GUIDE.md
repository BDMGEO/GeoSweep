# GeoSweep — Localization Priority Brief & Self-Serve Press Kit Guide

## 1. Priority Locales for International Expansion
Because OGC standards (`pygeoapi`, INSPIRE/EU Earth observation, Environment Canada, JMA/Japan) and Android Auto adoption are strong outside the US, localize in this order once `en-US` is stable:

| Priority | Locale | Rationale | First Strings to Localize |
| :---: | :--- | :--- | :--- |
| **1** | **`en-CA` & `en-GB`** | Immediate lift with minimal effort (Metric units default: `km`, `°C`, `km/h`; `1.5 / 4 / 8 km` ring labels; UK/CA spelling). | Play Title, Short Description, Metric unit defaults. |
| **2** | **`de-DE`** | Large GIS, OpenStreetMap, DWD weather radar, and Android Auto enthusiast base across DACH. | Play Title, Short/Long Description, Screenshot Captions 1–4. |
| **3** | **`fr-FR`** | Strong OGC / Copernicus / Météo-France developer and weather community. | Play Title, Short/Long Description, Screenshot Captions 1–4. |
| **4** | **`ja-JP`** | High mobile weather-radar engagement and technical mapping audience. | Play Title, Short Description, opening 4 screenshots. |

---

## 2. Self-Serve Media & Press Kit (`geosweep-press-kit.zip`) Assembly Checklist
Host a single public download link (`https://geosweep.app/press-kit.zip`) in your website footer so bloggers, newsletters, and reviewers can cover GeoSweep immediately without emailing for files:

1. `logos/` — Copy `geosweep-lockup-horizontal-dark.png/.svg`, `geosweep-lockup-horizontal-light.png/.svg`, `geosweep-lockup-stacked-dark.png/.svg`, and `geosweep-supercell-v2-icon-512x512.png`.
2. `animated/` — Copy `geosweep-supercell-v2-animated-512x512.gif` and `geosweep-supercell-v2-animated-512x512.webp`.
3. `screenshots/` — Add your 6 clean `1080 × 1920` phone/widget screenshots and 2 generic `1280 × 720` Android Auto DHU screenshots (24-bit PNG, no device frames).
4. `docs/` — Include `FACT_SHEET.md` (from `05_MULTI_CHANNEL_LAUNCH_POSTS_AND_PRESS_KIT.md`), `06_BRAND_CLEARSPACE_AND_CMYK_PRINT_SPEC.md`, and `geosweep-brand-clearspace-guide.png`.
