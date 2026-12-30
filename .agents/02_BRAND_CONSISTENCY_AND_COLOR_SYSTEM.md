# GeoSweep — Brand Mark, HUD Layout & Print Judgment Guardrail

> **Enforced by code (do not duplicate token tables here):**
> - Android colors, `tnum`, `48.dp` touch target, and WCAG AA `>= 4.5:1` contrast (including `GeoSweepLightColorScheme.error`): `app/src/main/java/com/geoauto/app/ui/theme/Color.kt` + `GeoSweepThemeTest.kt`
> - Web CSS WCAG AA contrast: `python tools/checks/check_contrast.py`

## Supercell v2 Mark Governance
- Use only the unified **6-band Supercell v2** mark (`rx = 22%`, radial `#162A4A -> #090F1A`, `#38BDF8` sweep wedge + `#7DD3FC` leading ray, 3 concentric rings with outer dashed, center `#0284C7` puck/chevron). On `geosweep.app`, reuse `<symbol id="geosweep-mark-v2">` from `site/assets/icons.svg`.
- Retire the legacy 3-band storm icon. Keep `>= 0.25x` diameter clear space on all sides and `>= 24 dp` minimum digital size.
- Light/daylight/white paper surfaces must show the emblem inside the rounded navy tile or Mono Dark (`#0F172A`).
- **Motion:** Static variants only on Android Auto and Glance widgets. Web/promo animations must honor `@media (prefers-reduced-motion: reduce)`.

## Visual & Accessibility Judgment
- **Typography:** `Inter`, `Roboto`, or `Google Sans` (never `DejaVu Sans` / `Liberation Sans` in exported graphics); `JetBrains Mono` / `Liberation Mono` with `tnum` on all changing metrics/coords/timestamps.
- **Semantic Color Intent:** `#10B981` / `#059669` for `LIVE`/verified (never radar green `#16A34A`); `#F59E0B` / `#D97706` for `STALE >= 10m`, HTTP 429 backoff, and Safe-Mode; `#38BDF8` / `#0369A1` for range rings and focus. Pair Okabe-Ito CUD palette with solid (`1 mi`), dashed (`2.5 mi`), and dotted (`5 mi`) rings.
- **HUD Layout:** Unobstructed center map; top-center freshness pill in `safeDrawing`; left rail (`+`/`-`, Locate Me); right rail (Layers, Range Rings, detached crosshair Identify aligned with Locate Me); bottom bar (Play/Pause, gesture-excluded scrubber, `1x` + Settings gear). Crosshair glyph (not magnifying glass) in both themes.
- **Support `1.5x–2.0x` font scale** without clipping; preserve `:focus-visible`, `prefers-reduced-motion`, `prefers-reduced-transparency`, `forced-colors`, and `@media print` in CSS.

## Store, Web & Commercial Print Specs
- Never ship conceptual v1.1 diagrams (`geosweep-protocol-compatibility-matrix`, `geosweep-georecipe-card`, `geosweep-edr-corridor-4d`, `geosweep-architecture-di-flow`) or `-debug` / `IOException` screenshots.
- Store/social dimensions: Icon `512x512` PNG RGBA `<= 1 MB`; Feature Graphic `1024x500` RGB; Phone `1080x1920` / `1920x1080` RGB (no device frames); Auto DHU `1280x720` (no OEM bezels); LiveOps text-free; OG `1200x630` + `og:image:alt`.
- Print: `0.125"` full bleed; matte/silk laminate (`16–18 pt`) for dark `#090F1A` fronts, uncoated/satin for Daylight/postcard backs; QR codes `>= 0.8" x 0.8"` on pure `#FFFFFF` with 2-module quiet zone.
