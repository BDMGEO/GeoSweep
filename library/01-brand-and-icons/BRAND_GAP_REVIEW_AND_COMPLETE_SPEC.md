# GeoSweep — Deep Image Audit, Styling Plan & Naming/Documentation Gap Review (v2)

## 1. Root-Cause Audit of Why the v1 Images Failed

| Asset | What Went Wrong in v1 | Root Cause | Fix Applied in v2 |
| :--- | :--- | :--- | :--- |
| **`geosweep-app-icon-full-512.svg`**<br>**`geosweep-app-icon-adaptive-bg.svg`**<br>**`geosweep-app-icon-monochrome.svg`** | Drive preview returned `"could not be opened"` and Google Play Console rejects raw SVG uploads. | Drive's inline previewer and Google Play Console expect raster **PNG** (for store listings) and **Android VectorDrawable XML** (for app resources), not raw SVG. | Rendered 4× supersampled, anti-aliased **PNG** masters (`geosweep-play-icon-512x512.png`, `geosweep-adaptive-fg-432x432.png`, `geosweep-adaptive-bg-432x432.png`, `geosweep-monochrome-432x432.png`) + native Android VectorDrawable XMLs (`ic_launcher_*.xml`). |
| **`geosweep-feature-graphic-1024x500.svg`** | Right-side text (`Android Auto`) clipped off the edge; exported as SVG instead of flat 24-bit PNG. | Third text line (`x=458`, `22px`) exceeded `1024px` width, and Google Play rejects 32-bit transparent PNGs or SVGs for the `1024 × 500` Feature Graphic. | Re-designed and rendered at 2× (`2048 × 1000`) downscaled to exact **`1024 × 500` 24-bit RGB PNG (no alpha)** (`geosweep-feature-graphic-1024x500.png`), with verified bounding boxes inside the central safe area, large headline + single concise subtitle, and a crisp `-6h -> Now` `LIVE` timeline emblem. |
| **`geosweep-app-icon-adaptive-fg.svg`** | Thin strokes (`1.4px`) and small wedge rasterized poorly without mask verification. | No visual proof across Pixel circular, One UI squircle, and Material You monochrome masks. | Thickened vector geometry strictly within the `66 × 66 dp` safe circle and generated **`geosweep-icon-mask-preview.png`** verifying all 4 launcher masks side by side. |

---

## 2. Gaps Found in Styling Plan, Naming & Documentation (10 Gaps Closed)

| Gap ID | Area | What Was Missing in v1 | Resolution Included in v2 |
| :--- | :--- | :--- | :--- |
| **B-01** | **Android 12–16+ Splash Screen** | No splash screen icon or `windowSplashScreenBackground` spec. | Added `geosweep-splash-icon-288dp.png` (`1152 × 1152 px` @ xxxhdpi, emblem inside `160 dp` inner safe circle) on `#090F1A` background for `androidx.core:core-splashscreen`. |
| **B-02** | **Complete Compose Theme Tokens** | Only `Color.kt` existed—missing `Type.kt`, `Shape.kt`, and `Theme.kt`. | Added `design-tokens/Type.kt` (enforcing `fontFeatureSettings = "tnum"` tabular numerals on live telemetry), `Shape.kt` (`8dp / 12dp / 16dp`), and `Theme.kt` (explicitly disabling wallpaper Dynamic Color on map HUDs so radar contrast stays predictable). |
| **B-03** | **Android Auto `CarColor` Contrast** | No `CarColor.createCustom(light, dark)` palette; invalid colors silently fall back to gray on head units. | Added `design-tokens/CarPalette.kt` with contrast-safe Day/Night pairs (`NavigationCardBackground`, `IdentifyAccent`, `StaleWarning`). |
| **B-04** | **Ready-to-Use Android Vector XMLs** | Only SVGs were provided—missing `mipmap-anydpi-v26/ic_launcher.xml`, `ic_stat_geosweep.xml` (24dp notification), and Android Auto `ActionStrip` icons. | Generated all 8 production Android XMLs under `android-res/drawable/` and `android-res/mipmap-anydpi-v26/`. |
| **B-05** | **Radar / Satellite Color Harmony Rules** | Cyan range rings (`#38BDF8`) can blend into light-rain reflectivity (cyan/blue dBZ) or bright daylight basemaps. | Added **Map Overlay Contrast Rules** (Section 3 below): use desaturated basemaps, add dark halos (`#0F172A`) behind range ring labels, and optionally toggle rings to high-contrast white/slate when radar opacity > 60%. |
| **B-06** | **Google Play 2026 Asset Compliance** | v1 conflated 32-bit vs. 24-bit PNG rules and omitted required Play Console alt text (< 140 chars) and screenshot specs. | Updated spec below: **App Icon** = `512 × 512` 32-bit PNG (full opaque square, <= 1024 KB); **Feature Graphic** = `1024 × 500` **24-bit PNG (NO alpha)** or JPEG; **Screenshots** = 24-bit PNG/JPEG (no alpha, no device frames, min 2 / recommended 4+ at `1080 × 1920` portrait + `1920 × 1080` landscape). |
| **B-07** | **Android Auto Play Review Readiness** | Submitting an Android Auto `NAVIGATION` app to Google Play requires a screen-recorded demo video and reviewer test instructions. | Documented in Section 4 below (not needed for personal ADB sideloading, required if ever published publicly). |
| **B-08** | **Legal, Domain & Handle Protection** | No checklist for domain registration, GitHub handle conflict (`@GeoSweep`), or USPTO Class 9 trademark screening. | Added Section 5 below (noting unrelated drilling-fluid *GeoSweep HD/LQ* sits in Nice Class 1 chemicals, separate from Class 9 mobile software, and recommending `geosweep.app` + `geosweep-android` repo naming). |
| **B-09** | **`applicationId` Lock-In Warning** | Changing `applicationId` (`com.geoauto.app` -> `app.geosweep`) after installing wipes local offline caches and saved OGC endpoints. | Documented migration sequence: export Config JSON first (F-16), switch `applicationId` once before broad personal use, and sign with persistent `release.jks`. |
| **B-10** | **Open-Source & Data Attribution** | Missing required attribution copy for MapLibre Native (BSD-2-Clause), OpenStreetMap / basemaps, and NOAA/NASA/OGC data providers. | Added ready-to-paste **About & Attribution** text in Section 6 below. |

---

## 3. MapLibre Base-Style & Data-Overlay Color Harmony Rules
1. **Desaturated Basemaps:** Keep both Day and Night basemaps low-saturation (slate/cool-gray roads and landcover) so meteorological color ramps (NWS reflectivity greens/yellows/reds/magentas, IR cloud brightness temperatures) carry all visual chroma.
2. **Range Ring Legibility Over Radar:** Use dashed `#38BDF8` rings at `0.85` opacity with a dark `#0F172A` text halo (`1.5dp`) on `1 mi`, `2.5 mi`, and `5 mi` badges. When heavy cyan/blue light-rain returns are active, allow toggling ring color to neutral `#F8FAFC` (Night) / `#0F172A` (Day).
3. **Colorbar Legend Contrast:** Place raster legends inside a `SweepSlate900` (`92%` alpha) pill with `1dp` `SweepBorder` outline and tabular-numeral min/max ticks.

---

## 4. Google Play 2026 Store Listing & Compliance Checklist (If Publishing Publicly)
- **App Icon:** `geosweep-play-icon-512x512.png` (`512 × 512`, full opaque square, <= 1024 KB).
- **Feature Graphic:** `geosweep-feature-graphic-1024x500.png` (`1024 × 500`, **24-bit RGB PNG, no alpha**).
  - **Recommended Alt Text (126 chars):** `GeoSweep radar sweep emblem with concentric range rings next to the GeoSweep title and a live six-hour Earth observation timeline.`
- **Screenshots:** 24-bit PNG or JPEG (no alpha, no phone mockups/device frames). Minimum 2 phone screenshots (`1080 × 1920` portrait); at least 4 screenshots including one `1920 × 1080` landscape for Play Store featuring.
- **Category & Contact:** Category: **Weather** (or **Maps & Navigation**). Support email: `support@geosweep.app`. Privacy Policy URL: `https://geosweep.app/privacy`.
- **Android Auto Review Note:** If publishing to Google Play with Android Auto enabled, Google requires a short screen-recorded video (DHU or head unit) demonstrating driver-safe `NavigationTemplate` operation and compliance with Car App Quality Guidelines.

---

## 5. Naming, Domain & Trademark Checklist
- **Primary Domain:** Register **`geosweep.app`** at a registrar (e.g., Cloudflare Registrar or Porkbun) to confirm availability and lock in reverse-domain ownership (`app.geosweep`).
- **Secondary `.com`:** `geosweep.com` is optional (aftermarket listing ~$1,888 USD as of late 2026—not necessary if using `.app`).
- **GitHub / Code Hosting:** Because `@GeoSweep` exists as a user handle, use **`geosweep-android`** or **`geosweep-app`** for repository/organization naming.
- **Trademark Note:** Run a USPTO TESS search in **International Class 9** (downloadable mobile software) before any public/commercial launch. The unrelated drilling-fluid product (*GeoSweep HD/LQ*) falls under industrial chemicals (Class 1), not mobile software.

---

## 6. In-App "About & Open-Source Attribution" Copy
```text
GeoSweep — Real-Time Earth Observation
Powered by MapLibre Native for Android (BSD-2-Clause License).
Built on open geospatial standards: OGC API - Tiles and OGC API - Environmental Data Retrieval (EDR).
Basemap & environmental data attributions apply per user-configured server (e.g., © OpenStreetMap contributors, NOAA/NWS, NASA Earthdata / SatCORPS / POWER).
```
