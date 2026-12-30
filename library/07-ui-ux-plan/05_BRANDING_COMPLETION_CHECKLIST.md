# GeoSweep Branding & UI/UX Completion Checklist

**Package:** `library/07-ui-ux-plan/` | **App:** `app.geosweep` (`v1.0.0`) | **Updated:** 2026-12-07

> **Historical snapshot (2026-12-07):** This checklist records the `v1.0.0` branding review baseline prior to `v1.0.1` and commit `f0df4aa` (which resolved the `site/press-kit.html` sync and `ANIMATED_LOGO_USAGE_AND_INSTRUCTIONS.md` filename drift). Use [`app/build.gradle.kts`](../../app/build.gradle.kts), [`docs/implementation-status.md`](../../docs/implementation-status.md), and [`site/`](../../site/) as current truth.

---

## 1. Brand Marks & Clear-Space Rules
- [x] Supercell v2 6-band stepped reflectivity (`#4ADE80`, `#16A34A`, `#FACC15`, `#F97316`, `#EF4444`, `#B91C1C`) verified in `ic_launcher_foreground.xml` within `66 × 66 dp` adaptive safe zone.
- [x] Clear-space rules (`0.5×` compact UI / `1.0×` hero & print) documented in [02_SUPERCELL_V2_BRAND_AND_TOKEN_SPEC.md](./02_SUPERCELL_V2_BRAND_AND_TOKEN_SPEC.md).
- [x] **Static-only** mark enforcement verified for Jetpack Glance (`GeoMapAppWidget` + `widget_preview_geosweep.xml`) and Android Auto (`GeoCarAppService` + `CarPalette.kt`).
- [x] Animated WebP (`res/raw/geosweep_logo_animated.webp`) restricted to in-app non-driving surfaces with reduced-motion respect.
- [ ] **Site Sync:** Update inline navbar SVG in `site/press-kit.html` (currently 3-band) to match the 6-band Supercell v2 SVG in `site/index.html`.

## 2. Color & Typography Tokens
- [x] Night HUD tokens (`#090F1A`, `#0F172A`, `#38BDF8`, `#10B981`, `#F59E0B`) verified in `Color.kt`, `widget_preview_geosweep.xml`, and live captures (`01`, `02`, `03`, `05`, `06`, `07`, `09`).
- [x] Daylight tokens (`#F8FAFC`, `#FFFFFF`, `#0369A1`, `#0284C7` / reconciled `#1D78C1` draft, `#D97706`) verified in `Color.kt` and live capture (`08_hud_daylight_portrait.png`).
- [x] Dynamic wallpaper color deliberately disabled in `Theme.kt` to preserve radar/map contrast.
- [x] Tabular numerals (`fontFeatureSettings = "tnum"` in `Type.kt`, `.tnum` in `site/styles.css`) verified on timestamps, coordinates, telemetry, and diagnostics counters.

## 3. Real Screenshots & Visual Asset Replacement
- [x] Replaced pre-implementation concept mockups (`Android.jpg`, `Android-Landscape.jpg`, `Android-Auto-HUD.jpg`) with 10 real `GeoAuto_API_35` captures in `screenshots/`.
- [x] Verified concentric `1 / 2.5 / 5 mi` range rings, layer controls, point identify, settings, offline basemaps, diagnostics, Night/Daylight themes, and landscape safe insets in real screenshots.
- [ ] **Play Export Prep:** Convert `screenshots/*.png` to 24-bit RGB (no alpha) before uploading to Google Play Console.

## 4. Store, Press Kit & Website Alignment
- [x] Audited `site/`, `01-brand-and-icons/`, `02-animated-logos/`, `05-launch-seo-and-legal/`, and `06-marketing-and-promo/` against `docs/implementation-status.md`.
- [x] Reconciled Play Store title, short description, screenshot captions, `< 140`-char alt texts, and safety disclaimers in [04_SCREENSHOT_AND_STORE_COPY_SPEC.md](./04_SCREENSHOT_AND_STORE_COPY_SPEC.md).
- [ ] **Site Sync:** Update `site/press-kit.html` fact sheet (`v0.1.0-draft` → `1.0.0`, `com.geoauto.app` → `app.geosweep`, `targetSdk 35` → `36`, `MapLibre 11.5.2` → `11.8.0`, `Car App 1.4.0` → `1.7.0`, canonical URLs → `https://geosweep.app/press-kit.html`).
- [ ] **Doc Sync:** Align `library/02-animated-logos/ANIMATED_LOGO_USAGE_AND_INSTRUCTIONS.md` filenames to `geosweep-supercell-v2-animated-*`.

## 5. Remaining External & Hardware Gates (Outside Branding Package)
- [ ] **Android Auto DHU (`U-21`):** Capture real `1280 × 720` / `1920 × 1080` DHU screenshot on Play-enabled emulator or physical head unit with full `com.google.android.projection.gearhead`.
- [ ] **Glance Widget Launcher Capture:** Capture real multi-size launcher widget screenshot after physical launcher resize QA.
- [ ] **Live `geosweep.app` Deploy & Play Console:** Publish `site/`, update `assetlinks.json` SHA-256, and upload signed `.aab` + 24-bit screenshots.
